package dev.bykhovtsov.acomplete.stealth

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.editor.ScrollType
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.util.concurrency.AppExecutorUtil
import dev.bykhovtsov.acomplete.notification.ACompleteNotifier
import dev.bykhovtsov.acomplete.service.ACompleteService
import dev.bykhovtsov.acomplete.settings.ACompleteCredentials
import dev.bykhovtsov.acomplete.settings.ACompleteSettings
import dev.bykhovtsov.acomplete.settings.VisualFeedbackMode
import dev.bykhovtsov.acomplete.util.ACompleteBundle
import dev.bykhovtsov.acomplete.util.EditorContext
import dev.bykhovtsov.acomplete.util.EditorContextExtractor
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

@Service(Service.Level.APP)
class StealthSessionManager : Disposable {

    private class EditorSession(
        val project: Project,
        val editor: Editor,
        val document: Document,
        var originMarker: RangeMarker,
        var insertionMarker: RangeMarker
    ) : Disposable {
        val core = StealthSessionCore()
        var indicator: ProgressIndicator? = null
        var isInternalEdit = false
        var originBeforeChange = 0
        var trackedBeforeChange = 0

        inline fun runInternalEdit(block: () -> Unit) {
            isInternalEdit = true
            try {
                block()
            } finally {
                isInternalEdit = false
            }
        }

        fun replaceInsertionMarker(newOffset: Int, targetDocument: Document = document) {
            val safe = newOffset.coerceIn(0, targetDocument.textLength)
            if (insertionMarker.isValid) {
                insertionMarker.dispose()
            }
            insertionMarker = targetDocument.createRangeMarker(safe, safe).apply {
                isGreedyToRight = false
            }
        }

        fun reanchorMarkers(newOffset: Int, targetDocument: Document = document) {
            val safe = newOffset.coerceIn(0, targetDocument.textLength)
            if (originMarker.isValid) originMarker.dispose()
            originMarker = targetDocument.createRangeMarker(safe, safe).apply {
                isGreedyToRight = false
            }
            replaceInsertionMarker(safe, targetDocument)
        }

        override fun dispose() {
            indicator?.cancel()
            indicator = null
            if (originMarker.isValid) originMarker.dispose()
            if (insertionMarker.isValid) insertionMarker.dispose()
        }
    }

    private val lock = Any()
    private val sessions = IdentityHashMap<Editor, EditorSession>()
    private val normalGeneratingProjects = Collections.newSetFromMap(IdentityHashMap<Project, Boolean>())
    private val normalErrorProjects = Collections.newSetFromMap(IdentityHashMap<Project, Boolean>())
    private val stealthErrorProjects = Collections.newSetFromMap(IdentityHashMap<Project, Boolean>())
    private val statusListeners = CopyOnWriteArrayList<(Project?) -> Unit>()

    @Volatile
    var isBypassed: Boolean = false
        private set

    init {
        val app = ApplicationManager.getApplication()
        if (app != null && !app.isUnitTestMode) {
            EditorFactory.getInstance().addEditorFactoryListener(object : EditorFactoryListener {
                override fun editorReleased(event: EditorFactoryEvent) {
                    cancelSession(event.editor)
                }
            }, this)
        }
    }

    fun addStatusListener(parentDisposable: Disposable, listener: (Project?) -> Unit) {
        statusListeners.add(listener)
        Disposer.register(parentDisposable) {
            statusListeners.remove(listener)
        }
    }

    private fun notifyStatusChanged(project: Project?) {
        for (listener in statusListeners) {
            listener(project)
        }
    }

    fun setBypassed(bypassed: Boolean, project: Project? = null) {
        synchronized(lock) {
            isBypassed = bypassed
            for (session in sessions.values) {
                session.core.setBypassed(bypassed)
            }
        }
        notifyStatusChanged(project)
    }

    fun hasActiveSession(editor: Editor): Boolean = synchronized(lock) {
        sessions[editor]?.core?.hasActiveSession == true
    }

    fun cancelSession(editor: Editor): Boolean {
        var cancelledProject: Project? = null
        val removed = synchronized(lock) {
            val session = sessions.remove(editor) ?: return false
            cancelledProject = session.project
            val wasActive = session.core.cancel()
            Disposer.dispose(session)
            wasActive
        }
        if (removed) {
            notifyStatusChanged(cancelledProject)
        }
        return removed
    }

    fun startOrCancelStealth(project: Project, editor: Editor) {
        if (hasActiveSession(editor)) {
            cancelSession(editor)
            return
        }

        val settings = ACompleteSettings.instance.state
        val feedbackMode = settings.stealthFeedbackMode

        if (!ACompleteCredentials.hasApiKey()) {
            reportValidationFailure(
                project = project,
                feedbackMode = feedbackMode,
                isStealth = true,
                isMissingApiKey = true,
                errorMessage = ACompleteBundle.message("action.error.missing.key")
            )
            return
        }

        val context = try {
            EditorContextExtractor.extractContext(editor, project)
        } catch (ex: Exception) {
            reportValidationFailure(
                project = project,
                feedbackMode = feedbackMode,
                isStealth = true,
                isMissingApiKey = false,
                errorMessage = ex.message ?: "Failed to extract context"
            )
            return
        }

        if (context.prompt.isBlank()) {
            reportValidationFailure(
                project = project,
                feedbackMode = feedbackMode,
                isStealth = true,
                isMissingApiKey = false,
                errorMessage = ACompleteBundle.message("action.error.empty.prompt")
            )
            return
        }

        val document = editor.document
        val selectionModel = editor.selectionModel
        val hasSelection = selectionModel.hasSelection()
        val selectionStart = if (hasSelection) selectionModel.selectionStart else editor.caretModel.offset
        val selectionEnd = if (hasSelection) selectionModel.selectionEnd else editor.caretModel.offset
        val startLine = document.getLineNumber(selectionStart)
        val endLine = document.getLineNumber(selectionEnd)
        val startLineStart = document.getLineStartOffset(startLine)
        val endLineEnd = document.getLineEndOffset(endLine)
        val prefixOnStartLine = document.getText(TextRange(startLineStart, selectionStart))
        val suffixOnEndLine = document.getText(TextRange(selectionEnd, endLineEnd))

        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = settings.stealthPromptHandling,
            hasSelection = hasSelection,
            selectionStart = selectionStart,
            selectionEnd = selectionEnd,
            startLineStart = startLineStart,
            endLineEnd = endLineEnd,
            prefixOnStartLine = prefixOnStartLine,
            suffixOnEndLine = suffixOnEndLine,
            defaultInsertionOffset = context.insertionOffset
        )

        if (plan.hasDeletion) {
            WriteCommandAction.runWriteCommandAction(
                project,
                ACompleteBundle.message("action.command.name"),
                "AComplete",
                Runnable {
                    if (editor.isDisposed) return@Runnable
                    val safeStart = plan.deleteStart.coerceIn(0, document.textLength)
                    val safeEnd = plan.deleteEnd.coerceIn(safeStart, document.textLength)
                    document.deleteString(safeStart, safeEnd)
                    editor.selectionModel.removeSelection()
                    editor.caretModel.moveToOffset(plan.insertionOffset.coerceIn(0, document.textLength))
                }
            )
        }

        val session = createAndAttachSession(project, editor, plan.insertionOffset)

        runGenerationWithFeedback(
            project = project,
            feedbackMode = feedbackMode,
            isStealth = true,
            onIndicatorCreated = { indicator ->
                synchronized(lock) {
                    if (sessions[editor] === session) {
                        session.indicator = indicator
                    } else {
                        indicator.cancel()
                    }
                }
            },
            work = { indicator ->
                val generatedCode = ACompleteService.instance.generateCode(context, indicator)
                StealthPromptPlanner.formatStealthBufferText(generatedCode, plan, context.baseIndentation)
            },
            onSuccessOnEdt = { bufferText ->
                completeSessionGeneration(editor, session, bufferText)
            },
            onFailureOrCancelOnEdt = {
                synchronized(lock) {
                    if (sessions[editor] === session) {
                        sessions.remove(editor)
                        session.core.cancel()
                        Disposer.dispose(session)
                    }
                }
                notifyStatusChanged(project)
            }
        )
    }

    internal fun installReadySessionForTest(
        project: Project,
        editor: Editor,
        initialOffset: Int,
        bufferText: String
    ) {
        val session = createAndAttachSession(project, editor, initialOffset)
        completeSessionGeneration(editor, session, bufferText)
    }

    private fun completeSessionGeneration(
        editor: Editor,
        session: EditorSession,
        bufferText: String
    ) {
        synchronized(lock) {
            if (sessions[editor] !== session || editor.isDisposed || !session.insertionMarker.isValid) {
                if (sessions[editor] === session) {
                    sessions.remove(editor)
                    Disposer.dispose(session)
                }
                return
            }
            val currentOffset = session.insertionMarker.startOffset.coerceIn(0, session.document.textLength)
            val ready = session.core.onGenerationReady(bufferText, currentOffset)
            if (!ready) {
                sessions.remove(editor)
                Disposer.dispose(session)
            }
        }
        notifyStatusChanged(session.project)
    }

    private fun createAndAttachSession(
        project: Project,
        editor: Editor,
        rawInitialOffset: Int
    ): EditorSession {
        val document = editor.document
        val initialOffset = rawInitialOffset.coerceIn(0, document.textLength)
        val originMarker = document.createRangeMarker(initialOffset, initialOffset).apply { isGreedyToRight = false }
        val insertionMarker = document.createRangeMarker(initialOffset, initialOffset).apply { isGreedyToRight = false }
        val session = EditorSession(project, editor, document, originMarker, insertionMarker)

        session.core.startGeneration(initialOffset)
        session.core.setBypassed(isBypassed)

        document.addDocumentListener(object : DocumentListener {
            override fun beforeDocumentChange(event: DocumentEvent) {
                if (session.isInternalEdit) return
                session.originBeforeChange =
                    if (session.originMarker.isValid) session.originMarker.startOffset else session.core.originOffset
                session.trackedBeforeChange =
                    if (session.insertionMarker.isValid) session.insertionMarker.startOffset else session.core.trackedOffset
            }

            override fun documentChanged(event: DocumentEvent) {
                if (session.isInternalEdit) return
                synchronized(lock) {
                    if (sessions[editor] !== session) return
                    if (!session.originMarker.isValid || !session.insertionMarker.isValid) {
                        if (session.core.typedCount == 0 && event.oldLength > 0) {
                            val reanchored = event.offset.coerceIn(0, event.document.textLength)
                            session.reanchorMarkers(reanchored, event.document)
                            session.core.syncOffsets(reanchored, reanchored)
                        } else {
                            sessions.remove(editor)
                            session.core.cancel()
                            Disposer.dispose(session)
                            notifyStatusChanged(project)
                            return
                        }
                    }

                    if (session.core.isBypassed && event.offset == session.trackedBeforeChange && event.newLength > 0) {
                        val newPos = (event.offset + event.newLength).coerceAtMost(event.document.textLength)
                        session.replaceInsertionMarker(newPos, event.document)
                    } else if (event.oldLength > 0 && event.newLength == 0) {
                        session.core.onExternalDeletion(
                            changeOffset = event.offset,
                            deletedLength = event.oldLength,
                            originBefore = session.originBeforeChange,
                            trackedBefore = session.trackedBeforeChange
                        )
                    }

                    session.core.syncOffsets(session.originMarker.startOffset, session.insertionMarker.startOffset)
                }
                notifyStatusChanged(project)
            }
        }, session)

        synchronized(lock) {
            sessions.put(editor, session)?.let { previous ->
                previous.core.cancel()
                Disposer.dispose(previous)
            }
            stealthErrorProjects.remove(project)
        }
        notifyStatusChanged(project)
        return session
    }

    fun peekNextStealthChar(editor: Editor): Char? {
        if (editor.isDisposed || editor.isViewer || !editor.document.isWritable) return null
        return synchronized(lock) {
            val current = sessions[editor] ?: return null
            if (!current.originMarker.isValid || !current.insertionMarker.isValid) {
                return null
            }
            current.core.syncOffsets(current.originMarker.startOffset, current.insertionMarker.startOffset)
            current.core.peekStealthChar(
                caretOffset = editor.caretModel.offset,
                hasSelection = editor.selectionModel.hasSelection()
            )
        }
    }

    fun handleStealthTypedChar(editor: Editor, project: Project): Boolean {
        if (editor.isDisposed || editor.isViewer || !editor.document.isWritable) return false
        val action: StealthTypeAction
        val session: EditorSession
        synchronized(lock) {
            val current = sessions[editor] ?: return false
            if (!current.originMarker.isValid || !current.insertionMarker.isValid) {
                sessions.remove(editor)
                current.core.cancel()
                Disposer.dispose(current)
                notifyStatusChanged(project)
                return false
            }
            current.core.syncOffsets(current.originMarker.startOffset, current.insertionMarker.startOffset)
            action = current.core.nextStealthChar(
                caretOffset = editor.caretModel.offset,
                hasSelection = editor.selectionModel.hasSelection()
            ) ?: return false
            session = current
        }

        val insertAction = {
            if (!editor.isDisposed) {
                val doc = editor.document
                session.runInternalEdit {
                    val safeOffset = action.insertAtOffset.coerceIn(0, doc.textLength)
                    doc.insertString(safeOffset, action.charToInsert.toString())
                    val newOffset = (safeOffset + 1).coerceAtMost(doc.textLength)
                    session.replaceInsertionMarker(newOffset, doc)
                    session.core.syncOffsets(session.originMarker.startOffset, newOffset)
                    editor.caretModel.moveToOffset(newOffset)
                    editor.scrollingModel.scrollToCaret(ScrollType.RELATIVE)
                }
            }
        }

        if (ApplicationManager.getApplication().isWriteAccessAllowed) {
            insertAction()
        } else {
            WriteCommandAction.runWriteCommandAction(
                project,
                ACompleteBundle.message("action.command.name"),
                "AComplete",
                Runnable { insertAction() }
            )
        }

        if (action.sessionCompleted) {
            synchronized(lock) {
                if (sessions[editor] === session) {
                    sessions.remove(editor)
                    Disposer.dispose(session)
                }
            }
        }
        notifyStatusChanged(project)
        return true
    }

    fun flushStealthBufferIfActive(project: Project, editor: Editor): Boolean {
        val session: EditorSession
        val flushAction: StealthFlushAction
        synchronized(lock) {
            val current = sessions[editor] ?: return false
            if (!current.core.hasRemainingBuffer) return false
            if (!current.originMarker.isValid || !current.insertionMarker.isValid) {
                sessions.remove(editor)
                current.core.cancel()
                Disposer.dispose(current)
                notifyStatusChanged(project)
                return false
            }
            current.core.syncOffsets(current.originMarker.startOffset, current.insertionMarker.startOffset)
            flushAction = current.core.flushRemaining() ?: return false
            session = current
            sessions.remove(editor)
        }

        val wasCaretAtMarker = editor.caretModel.offset == flushAction.insertAtOffset
        WriteCommandAction.runWriteCommandAction(
            project,
            ACompleteBundle.message("action.command.name"),
            "AComplete",
            Runnable {
                if (editor.isDisposed) return@Runnable
                session.runInternalEdit {
                    val doc = editor.document
                    val safeOffset = flushAction.insertAtOffset.coerceIn(0, doc.textLength)
                    doc.insertString(safeOffset, flushAction.remainingText)
                    if (wasCaretAtMarker || ACompleteSettings.instance.state.moveCaretAfterFinished) {
                        val endOffset = (safeOffset + flushAction.remainingText.length).coerceAtMost(doc.textLength)
                        editor.caretModel.moveToOffset(endOffset)
                        editor.scrollingModel.scrollToCaret(ScrollType.RELATIVE)
                    }
                }
            }
        )
        Disposer.dispose(session)
        notifyStatusChanged(project)
        return true
    }

    fun reportValidationFailure(
        project: Project,
        feedbackMode: VisualFeedbackMode,
        isStealth: Boolean,
        isMissingApiKey: Boolean,
        errorMessage: String
    ) {
        when (feedbackMode) {
            VisualFeedbackMode.PROGRESS_BAR -> {
                if (isMissingApiKey) {
                    ACompleteNotifier.notifyMissingApiKey(project)
                } else {
                    ACompleteNotifier.notifyError(project, errorMessage)
                }
            }
            VisualFeedbackMode.STATUS_BAR -> triggerStatusBarError(project, isStealth)
            VisualFeedbackMode.SILENT -> Unit
        }
    }

    fun <T> runGenerationWithFeedback(
        project: Project,
        feedbackMode: VisualFeedbackMode,
        isStealth: Boolean,
        onIndicatorCreated: ((ProgressIndicator) -> Unit)? = null,
        work: (ProgressIndicator) -> T,
        onSuccessOnEdt: (T) -> Unit,
        onFailureOrCancelOnEdt: () -> Unit = {}
    ) {
        when (feedbackMode) {
            VisualFeedbackMode.PROGRESS_BAR -> {
                ProgressManager.getInstance().run(object : Task.Backgroundable(
                    project,
                    ACompleteBundle.message("action.generating.title"),
                    true
                ) {
                    override fun run(indicator: ProgressIndicator) {
                        onIndicatorCreated?.invoke(indicator)
                        try {
                            indicator.checkCanceled()
                            val result = work(indicator)
                            indicator.checkCanceled()
                            ApplicationManager.getApplication().invokeLater({
                                if (!project.isDisposed) {
                                    onSuccessOnEdt(result)
                                }
                            }, ModalityState.defaultModalityState())
                        } catch (ex: ProcessCanceledException) {
                            invokeLaterSafe(project, onFailureOrCancelOnEdt)
                            throw ex
                        } catch (ex: Exception) {
                            invokeLaterSafe(project, onFailureOrCancelOnEdt)
                            ACompleteNotifier.notifyError(project, ex.message ?: "Code generation failed")
                        }
                    }
                })
            }

            VisualFeedbackMode.SILENT, VisualFeedbackMode.STATUS_BAR -> {
                if (feedbackMode == VisualFeedbackMode.STATUS_BAR && !isStealth) {
                    synchronized(lock) {
                        normalErrorProjects.remove(project)
                        normalGeneratingProjects.add(project)
                    }
                    notifyStatusChanged(project)
                }

                ApplicationManager.getApplication().executeOnPooledThread {
                    val indicator = EmptyProgressIndicator()
                    onIndicatorCreated?.invoke(indicator)
                    try {
                        indicator.checkCanceled()
                        val result = work(indicator)
                        indicator.checkCanceled()
                        if (!isStealth) {
                            synchronized(lock) { normalGeneratingProjects.remove(project) }
                        }
                        ApplicationManager.getApplication().invokeLater({
                            if (!project.isDisposed) {
                                onSuccessOnEdt(result)
                            }
                            notifyStatusChanged(project)
                        }, ModalityState.defaultModalityState())
                    } catch (_: ProcessCanceledException) {
                        if (!isStealth) {
                            synchronized(lock) { normalGeneratingProjects.remove(project) }
                        }
                        invokeLaterSafe(project) {
                            onFailureOrCancelOnEdt()
                            notifyStatusChanged(project)
                        }
                    } catch (_: Exception) {
                        if (!isStealth) {
                            synchronized(lock) { normalGeneratingProjects.remove(project) }
                        }
                        if (feedbackMode == VisualFeedbackMode.STATUS_BAR) {
                            triggerStatusBarError(project, isStealth)
                        }
                        invokeLaterSafe(project) {
                            onFailureOrCancelOnEdt()
                            notifyStatusChanged(project)
                        }
                    }
                }
            }
        }
    }

    private fun invokeLaterSafe(project: Project, block: () -> Unit) {
        ApplicationManager.getApplication().invokeLater({
            if (!project.isDisposed) {
                block()
            }
        }, ModalityState.defaultModalityState())
    }

    private fun triggerStatusBarError(project: Project, isStealth: Boolean) {
        synchronized(lock) {
            if (isStealth) stealthErrorProjects.add(project) else normalErrorProjects.add(project)
        }
        notifyStatusChanged(project)
        AppExecutorUtil.getAppScheduledExecutorService().schedule({
            synchronized(lock) {
                if (isStealth) stealthErrorProjects.remove(project) else normalErrorProjects.remove(project)
            }
            if (!project.isDisposed) {
                notifyStatusChanged(project)
            }
        }, 4, TimeUnit.SECONDS)
    }

    fun getStatusBarText(project: Project): String {
        val selectedEditor = if (!project.isDisposed) {
            FileEditorManager.getInstance(project).selectedTextEditor
        } else {
            null
        }
        val snapshot = synchronized(lock) {
            val session = (selectedEditor?.let { sessions[it] })
                ?: sessions.values.firstOrNull { it.project === project }
            StealthStatusSnapshot(
                normalGenerating = normalGeneratingProjects.contains(project),
                normalError = normalErrorProjects.contains(project),
                stealthPhase = session?.core?.phase ?: StealthSessionPhase.IDLE,
                remainingChars = session?.core?.remainingCount ?: 0,
                isBypassed = isBypassed,
                stealthError = stealthErrorProjects.contains(project)
            )
        }
        val settings = ACompleteSettings.instance.state
        return StealthSessionCore.formatStatusBarText(
            snapshot = snapshot,
            normalMode = settings.normalFeedbackMode,
            stealthMode = settings.stealthFeedbackMode
        )
    }

    override fun dispose() {
        synchronized(lock) {
            for (session in sessions.values) {
                session.core.cancel()
                Disposer.dispose(session)
            }
            sessions.clear()
            normalGeneratingProjects.clear()
            normalErrorProjects.clear()
            stealthErrorProjects.clear()
        }
        statusListeners.clear()
    }

    companion object {
        val instance: StealthSessionManager
            get() = ApplicationManager.getApplication().getService(StealthSessionManager::class.java)
    }
}
