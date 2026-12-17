package dev.bykhovtsov.acomplete.stealth

import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile

class StealthTypedHandler : TypedHandlerDelegate() {

    override fun beforeCharTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile,
        fileType: FileType
    ): Result {
        return if (StealthSessionManager.instance.handleStealthTypedChar(editor, project)) {
            Result.STOP
        } else {
            Result.CONTINUE
        }
    }
}
