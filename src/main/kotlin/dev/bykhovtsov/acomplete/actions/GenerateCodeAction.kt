package dev.bykhovtsov.acomplete.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ScrollType
import dev.bykhovtsov.acomplete.service.ACompleteService
import dev.bykhovtsov.acomplete.settings.ACompleteCredentials
import dev.bykhovtsov.acomplete.settings.ACompleteSettings
import dev.bykhovtsov.acomplete.stealth.StealthSessionManager
import dev.bykhovtsov.acomplete.util.ACompleteBundle
import dev.bykhovtsov.acomplete.util.EditorContextExtractor

class GenerateCodeAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        val editor = e.getData(CommonDataKeys.EDITOR)
        val isWritable = editor?.document?.isWritable == true
        e.presentation.isEnabledAndVisible = (project != null && editor != null && isWritable)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val document = editor.document
        val stealthManager = StealthSessionManager.instance

        if (stealthManager.flushStealthBufferIfActive(project, editor)) {
            return
        }
        stealthManager.cancelSession(editor)

        val feedbackMode = ACompleteSettings.instance.state.normalFeedbackMode

        if (!ACompleteCredentials.hasApiKey()) {
            stealthManager.reportValidationFailure(
                project = project,
                feedbackMode = feedbackMode,
                isStealth = false,
                isMissingApiKey = true,
                errorMessage = ACompleteBundle.message("action.error.missing.key")
            )
            return
        }

        val context = try {
            EditorContextExtractor.extractContext(editor, project)
        } catch (ex: Exception) {
            stealthManager.reportValidationFailure(
                project = project,
                feedbackMode = feedbackMode,
                isStealth = false,
                isMissingApiKey = false,
                errorMessage = ex.message ?: "Failed to extract context"
            )
            return
        }

        if (context.prompt.isBlank()) {
            stealthManager.reportValidationFailure(
                project = project,
                feedbackMode = feedbackMode,
                isStealth = false,
                isMissingApiKey = false,
                errorMessage = ACompleteBundle.message("action.error.empty.prompt")
            )
            return
        }

        val rangeMarker = document.createRangeMarker(context.insertionOffset, context.insertionOffset).apply {
            isGreedyToRight = true
        }

        stealthManager.runGenerationWithFeedback(
            project = project,
            feedbackMode = feedbackMode,
            isStealth = false,
            work = { indicator ->
                ACompleteService.instance.generateCode(context, indicator)
            },
            onSuccessOnEdt = { generatedCode ->
                val textToInsert = if (generatedCode.startsWith("\n")) generatedCode else "\n$generatedCode"
                try {
                    if (project.isDisposed || editor.isDisposed || !rangeMarker.isValid) {
                        return@runGenerationWithFeedback
                    }

                    WriteCommandAction.runWriteCommandAction(
                        project,
                        ACompleteBundle.message("action.command.name"),
                        "AComplete",
                        Runnable {
                            if (editor.isDisposed || !rangeMarker.isValid) return@Runnable
                            val safeOffset = rangeMarker.startOffset.coerceAtMost(document.textLength)
                            document.insertString(safeOffset, textToInsert)
                            if (ACompleteSettings.instance.state.moveCaretAfterFinished) {
                                val endOffset = (safeOffset + textToInsert.length).coerceAtMost(document.textLength)
                                editor.caretModel.moveToOffset(endOffset)
                                editor.scrollingModel.scrollToCaret(ScrollType.RELATIVE)
                            }
                        }
                    )
                } finally {
                    if (rangeMarker.isValid) {
                        rangeMarker.dispose()
                    }
                }
            },
            onFailureOrCancelOnEdt = {
                if (rangeMarker.isValid) {
                    rangeMarker.dispose()
                }
            }
        )
    }
}
