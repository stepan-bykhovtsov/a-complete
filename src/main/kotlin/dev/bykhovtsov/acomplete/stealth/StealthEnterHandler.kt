package dev.bykhovtsov.acomplete.stealth

import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.actionSystem.EditorActionHandler
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiFile

class StealthEnterHandler : EnterHandlerDelegate {

    override fun preprocessEnter(
        file: PsiFile,
        editor: Editor,
        caretOffset: Ref<Int>,
        caretAdvance: Ref<Int>,
        dataContext: DataContext,
        originalHandler: EditorActionHandler?
    ): EnterHandlerDelegate.Result {
        val project = editor.project ?: return EnterHandlerDelegate.Result.Continue
        return if (StealthSessionManager.instance.handleStealthTypedChar(editor, project)) {
            caretOffset.set(editor.caretModel.offset)
            EnterHandlerDelegate.Result.Stop
        } else {
            EnterHandlerDelegate.Result.Continue
        }
    }

    override fun postProcessEnter(
        file: PsiFile,
        editor: Editor,
        dataContext: DataContext
    ): EnterHandlerDelegate.Result = EnterHandlerDelegate.Result.Continue
}
