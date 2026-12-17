package dev.bykhovtsov.acomplete.stealth

import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.editor.actionSystem.ActionPlan
import com.intellij.openapi.editor.actionSystem.TypedActionHandler
import com.intellij.openapi.editor.actionSystem.TypedActionHandlerEx

class StealthTypedActionHandler(
    private val originalHandler: TypedActionHandler
) : TypedActionHandlerEx {

    override fun beforeExecute(
        editor: Editor,
        charTyped: Char,
        context: DataContext,
        plan: ActionPlan
    ) {
        val nextChar = StealthSessionManager.instance.peekNextStealthChar(editor)
        if (nextChar != null) {
            if (nextChar != '\n' && editor.isInsertMode) {
                val offset = plan.caretOffset
                plan.replace(offset, offset, nextChar.toString())
            }
            return
        }
        if (originalHandler is TypedActionHandlerEx) {
            originalHandler.beforeExecute(editor, charTyped, context, plan)
        }
    }

    override fun execute(editor: Editor, charTyped: Char, dataContext: DataContext) {
        if (EditorModificationUtil.checkModificationAllowed(editor)) {
            val project = CommonDataKeys.PROJECT.getData(dataContext) ?: editor.project
            if (project != null && StealthSessionManager.instance.handleStealthTypedChar(editor, project)) {
                return
            }
        }
        originalHandler.execute(editor, charTyped, dataContext)
    }
}
