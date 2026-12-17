package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.settings.PromptCommentHandling
import dev.bykhovtsov.acomplete.stealth.StealthPromptPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StealthPromptPlannerTest {

    @Test
    fun testManualDeletePlanDoesNotDeleteAndKeepsLeadingNewlineBehavior() {
        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = PromptCommentHandling.MANUAL_DELETE,
            hasSelection = false,
            selectionStart = 20,
            selectionEnd = 20,
            startLineStart = 10,
            endLineEnd = 25,
            prefixOnStartLine = "    ",
            suffixOnEndLine = "",
            defaultInsertionOffset = 25
        )

        assertFalse(plan.hasDeletion)
        assertEquals(25, plan.deleteStart)
        assertEquals(25, plan.deleteEnd)
        assertEquals(25, plan.insertionOffset)
        assertFalse(plan.stripLeadingNewlines)

        assertEquals(
            "\n    println(\"hi\")",
            StealthPromptPlanner.formatStealthBufferText("    println(\"hi\")", plan, "    ")
        )
        assertEquals(
            "\n    println(\"hi\")",
            StealthPromptPlanner.formatStealthBufferText("\r\n    println(\"hi\")", plan, "    ")
        )
    }

    @Test
    fun testAutoDeleteSingleLineDeletesFullLineContent() {
        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = PromptCommentHandling.AUTO_DELETE,
            hasSelection = false,
            selectionStart = 22,
            selectionEnd = 22,
            startLineStart = 12,
            endLineEnd = 30,
            prefixOnStartLine = "    // todo",
            suffixOnEndLine = "",
            defaultInsertionOffset = 30
        )

        assertTrue(plan.hasDeletion)
        assertEquals(12, plan.deleteStart)
        assertEquals(30, plan.deleteEnd)
        assertEquals(12, plan.insertionOffset)
        assertTrue(plan.stripLeadingNewlines)
        assertEquals("", plan.leadingIndentationAlreadyPresent)

        val formatted = StealthPromptPlanner.formatStealthBufferText("\n\n    val x = 1\n    val y = 2", plan, "    ")
        assertEquals("    val x = 1\n    val y = 2", formatted)
    }

    @Test
    fun testAutoDeleteSelectionCoveringWholeLineContentExpandsToLineBounds() {
        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = PromptCommentHandling.AUTO_DELETE,
            hasSelection = true,
            selectionStart = 16,
            selectionEnd = 30,
            startLineStart = 12,
            endLineEnd = 30,
            prefixOnStartLine = "    ",
            suffixOnEndLine = "",
            defaultInsertionOffset = 30
        )

        assertEquals(12, plan.deleteStart)
        assertEquals(30, plan.deleteEnd)
        assertEquals(12, plan.insertionOffset)
        assertEquals("", plan.leadingIndentationAlreadyPresent)
    }

    @Test
    fun testAutoDeletePartialSelectionWithExistingPrefixWhitespaceAvoidsDoubleIndent() {
        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = PromptCommentHandling.AUTO_DELETE,
            hasSelection = true,
            selectionStart = 16,
            selectionEnd = 28,
            startLineStart = 12,
            endLineEnd = 35,
            prefixOnStartLine = "    ",
            suffixOnEndLine = " // tail",
            defaultInsertionOffset = 28
        )

        assertEquals(16, plan.deleteStart)
        assertEquals(28, plan.deleteEnd)
        assertEquals(16, plan.insertionOffset)
        assertEquals("    ", plan.leadingIndentationAlreadyPresent)

        val formatted = StealthPromptPlanner.formatStealthBufferText("    foo()\n    bar()", plan, "    ")
        assertEquals("foo()\n    bar()", formatted)
    }

    @Test
    fun testAutoDeleteInlineSelectionAfterCodeStripsBaseIndentationFromFirstLine() {
        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = PromptCommentHandling.AUTO_DELETE,
            hasSelection = true,
            selectionStart = 24,
            selectionEnd = 35,
            startLineStart = 12,
            endLineEnd = 35,
            prefixOnStartLine = "    val x = ",
            suffixOnEndLine = "",
            defaultInsertionOffset = 35
        )

        assertEquals(24, plan.deleteStart)
        assertEquals(35, plan.deleteEnd)
        assertEquals("    val x = ", plan.leadingIndentationAlreadyPresent)

        val formatted = StealthPromptPlanner.formatStealthBufferText("\n    42", plan, "    ")
        assertEquals("42", formatted)
    }

    @Test
    fun testFormatStealthBufferTextAllBlankLinesReturnsEmptyForAutoDelete() {
        val plan = StealthPromptPlanner.planPromptPreparation(
            handling = PromptCommentHandling.AUTO_DELETE,
            hasSelection = false,
            selectionStart = 0,
            selectionEnd = 0,
            startLineStart = 0,
            endLineEnd = 10,
            prefixOnStartLine = "",
            suffixOnEndLine = "",
            defaultInsertionOffset = 10
        )

        assertEquals("", StealthPromptPlanner.formatStealthBufferText("\n  \n\t\n", plan, ""))
    }
}
