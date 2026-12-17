package dev.bykhovtsov.acomplete

import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.bykhovtsov.acomplete.stealth.StealthSessionManager

class StealthPlatformIntegrationTest : BasePlatformTestCase() {

    override fun tearDown() {
        try {
            StealthSessionManager.instance.setBypassed(false, project)
            StealthSessionManager.instance.cancelSession(myFixture.editor)
        } finally {
            super.tearDown()
        }
    }

    fun testStealthTypingWithLeadingNewlineAndRandomKeysInRealEditor() {
        myFixture.configureByText("Main.java", "// write hello<caret>\n")
        val manager = StealthSessionManager.instance
        val editor = myFixture.editor
        val initialOffset = editor.caretModel.offset

        manager.installReadySessionForTest(project, editor, initialOffset, "\nint x = 42;")
        assertTrue(manager.hasActiveSession(editor))

        myFixture.type('a')
        assertEquals("// write hello\n\n", editor.document.text)
        assertEquals(initialOffset + 1, editor.caretModel.offset)

        myFixture.type("bcdefghijkl")
        assertEquals("// write hello\nint x = 42;\n", editor.document.text)
        assertFalse(manager.hasActiveSession(editor))

        // After completion, normal typing resumes
        myFixture.type('Z')
        assertEquals("// write hello\nint x = 42;Z\n", editor.document.text)
    }

    fun testStealthTypingWorksWhenElfLockFreeTypingEnabled() {
        myFixture.configureByText("Main.java", "// write hello<caret>\n")
        val manager = StealthSessionManager.instance
        val editor = myFixture.editor
        val initialOffset = editor.caretModel.offset

        manager.installReadySessionForTest(project, editor, initialOffset, "\nint x = 1;")

        val regValue = com.intellij.openapi.util.registry.Registry.get("editor.lockfree.typing.enabled")
        val prev = regValue.asBoolean()
        regValue.setValue(true)
        try {
            myFixture.type('a')
            myFixture.type('b')
            myFixture.type('c')
        } finally {
            regValue.setValue(prev)
        }

        assertEquals("// write hello\nin\n", editor.document.text)
        assertEquals(initialOffset + 3, editor.caretModel.offset)
    }

    fun testStealthTypingInCFileAtEndOfCommentLine() {
        myFixture.configureByText("main.c", "// Write bubble sort<caret>")
        val manager = StealthSessionManager.instance
        val editor = myFixture.editor
        val initialOffset = editor.caretModel.offset

        manager.installReadySessionForTest(project, editor, initialOffset, "\nvoid bubbleSort() {}")

        myFixture.type('a')
        assertEquals("// Write bubble sort\n", editor.document.text)
        assertEquals(initialOffset + 1, editor.caretModel.offset)

        myFixture.type('a')
        assertEquals("// Write bubble sort\nv", editor.document.text)
        assertEquals(initialOffset + 2, editor.caretModel.offset)

        myFixture.type("bbbb")
        assertEquals("// Write bubble sort\nvoid ", editor.document.text)

        // Backspace inside stealth prefix steps buffer back and re-types cleanly
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_BACKSPACE)
        assertEquals("// Write bubble sort\nvoid", editor.document.text)
        myFixture.type('x')
        assertEquals("// Write bubble sort\nvoid ", editor.document.text)

        // Flush remaining buffer to end
        assertTrue(manager.flushStealthBufferIfActive(project, editor))
        assertEquals("// Write bubble sort\nvoid bubbleSort() {}", editor.document.text)
        assertFalse(manager.hasActiveSession(editor))
    }

    fun testStealthSurvivesDeleteLineInManualModeAndImmediateActionPlanUsesStealthChar() {
        myFixture.configureByText("main.c", "int main() {\n    // sort array<caret>\n    return 0;\n}")
        val manager = StealthSessionManager.instance
        val editor = myFixture.editor
        val initialOffset = editor.caretModel.offset

        manager.installReadySessionForTest(project, editor, initialOffset, "    int x = 1;")

        // Delete entire prompt line with Ctrl+Y (Delete Line) before typing, then place caret at that line start
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_DELETE_LINE)
        assertTrue(manager.hasActiveSession(editor))
        editor.caretModel.moveToOffset("int main() {\n".length)

        // Verify TypedAction.beforeActionPerformed (ActionPlan) paints stealth char, not raw keystroke
        val dataContext = com.intellij.ide.DataManager.getInstance().getDataContext(editor.component)
        val recordedReplacements = mutableListOf<String>()
        val plan = object : com.intellij.openapi.editor.actionSystem.ActionPlan {
            override fun getText(): CharSequence = editor.document.charsSequence
            override fun replace(begin: Int, end: Int, s: String) {
                recordedReplacements.add(s)
            }
            override fun getCaretOffset(): Int = editor.caretModel.offset
            override fun setCaretOffset(offset: Int) {}
        }
        com.intellij.openapi.editor.actionSystem.TypedAction.getInstance()
            .beforeActionPerformed(editor, 'z', dataContext, plan)
        assertEquals(listOf(" "), recordedReplacements)
        assertEquals("int main() {\n    return 0;\n}", editor.document.text)

        myFixture.type("abcdefghijklmn")
        assertEquals("int main() {\n    int x = 1;    return 0;\n}", editor.document.text)
    }

    fun testStealthTypingCaretMoveBypassAndEnterInRealEditor() {
        myFixture.configureByText("Main.java", "class A {\n    <caret>\n}")
        val manager = StealthSessionManager.instance
        val editor = myFixture.editor
        val markerOffset = editor.caretModel.offset

        manager.installReadySessionForTest(project, editor, markerOffset, "int a = 1;\nint b = 2;")

        // Type 3 chars -> "int"
        myFixture.type("xyz")
        assertEquals("class A {\n    int\n}", editor.document.text)
        assertEquals(markerOffset + 3, editor.caretModel.offset)

        // Move caret elsewhere and type normally
        editor.caretModel.moveToOffset(0)
        myFixture.type("// ")
        assertEquals("// class A {\n    int\n}", editor.document.text)
        // Return to the end of "int" (shifted by 3 due to "// ")
        editor.caretModel.moveToOffset(markerOffset + 3 + 3)

        // Bypass -> types normally at tracked spot
        manager.setBypassed(true, project)
        myFixture.type('Q')
        assertEquals("// class A {\n    intQ\n}", editor.document.text)

        // Resume -> next char from stealth buffer (' ')
        manager.setBypassed(false, project)
        myFixture.type('w')
        assertEquals("// class A {\n    intQ \n}", editor.document.text)

        // Enter should also emit from stealth buffer when active
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_ENTER)
        assertEquals("// class A {\n    intQ a\n}", editor.document.text)
    }
}
