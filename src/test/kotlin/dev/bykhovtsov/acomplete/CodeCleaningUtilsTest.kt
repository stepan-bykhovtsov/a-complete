package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.util.CodeCleaningUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class CodeCleaningUtilsTest {

    @Test
    fun testStripMarkdownWithLanguageHeader() {
        val input = """
            |```kotlin
            |fun hello(): String {
            |    return "world"
            |}
            |```
        """.trimMargin()

        val expected = """
            |fun hello(): String {
            |    return "world"
            |}
        """.trimMargin()

        val actual = CodeCleaningUtils.cleanGeneratedCode(input)
        assertEquals(expected, actual)
    }

    @Test
    fun testStripMarkdownWithoutLanguageHeader() {
        val input = """
            |```
            |val x = 42
            |```
        """.trimMargin()

        val expected = "val x = 42"
        val actual = CodeCleaningUtils.cleanGeneratedCode(input)
        assertEquals(expected, actual)
    }

    @Test
    fun testCleanRawCodeWithoutMarkdown() {
        val input = "val greeting = \"hello world\""
        val actual = CodeCleaningUtils.cleanGeneratedCode(input)
        assertEquals(input, actual)
    }

    @Test
    fun testEmptyInput() {
        assertEquals("", CodeCleaningUtils.cleanGeneratedCode(""))
        assertEquals("", CodeCleaningUtils.cleanGeneratedCode("   "))
        assertEquals("", CodeCleaningUtils.cleanGeneratedCode("\n\t  \r\n"))
    }

    @Test
    fun testCleanGeneratedCodeEdgeCases() {
        // Text surrounding fenced block extracts only code inside fence
        val withProse = "Here is code:\n```kotlin\nval x = 1   \n```\nDone!"
        assertEquals("val x = 1", CodeCleaningUtils.cleanGeneratedCode(withProse))

        // CRLF inside fenced block
        val crlf = "```java\r\nint x = 1;\r\nint y = 2;\r\n```"
        assertEquals("int x = 1;\r\nint y = 2;", CodeCleaningUtils.cleanGeneratedCode(crlf))

        // Case 2: starts and ends with ``` without newline before closing ```
        val noNewlineBeforeClose = "```kotlin\nval a = 1   ```"
        assertEquals("val a = 1", CodeCleaningUtils.cleanGeneratedCode(noNewlineBeforeClose))

        // Case 2 empty content falls through, single-line ```code``` has no newline -> returns rawText
        assertEquals("```val x = 1```", CodeCleaningUtils.cleanGeneratedCode("```val x = 1```"))

        // Case 3: unclosed opening fence
        val unclosed = "```python\ndef foo():\n    return 1   "
        assertEquals("def foo():\n    return 1", CodeCleaningUtils.cleanGeneratedCode(unclosed))

        // Case 3 without newline falls through to Case 4
        assertEquals("```val x = 1", CodeCleaningUtils.cleanGeneratedCode("```val x = 1"))

        // Empty fenced block falls through to Case 3
        assertEquals("   \n```", CodeCleaningUtils.cleanGeneratedCode("```kotlin\n   \n```"))

        // Raw code preserves leading indentation
        assertEquals("    val indented = true", CodeCleaningUtils.cleanGeneratedCode("    val indented = true"))
    }

    @Test
    fun testApplyIndentationEdgeCases() {
        assertEquals("", CodeCleaningUtils.applyIndentation("", "    "))
        assertEquals("val x = 1", CodeCleaningUtils.applyIndentation("val x = 1", ""))

        // Single line with smaller existing indent gets trimmed and base-indented
        assertEquals("    val x = 1", CodeCleaningUtils.applyIndentation("  val x = 1", "    "))
        // Single line with deeper indent starting with baseIndentation keeps extra indent
        assertEquals("      val x = 1", CodeCleaningUtils.applyIndentation("      val x = 1", "    "))

        // Multi-line with blank lines and non-zero common indentation
        val codeWithBlankAndCommonIndent = "  if (ok) {\n   \n      run()\n  }"
        val expected = "    if (ok) {\n\n        run()\n    }"
        assertEquals(expected, CodeCleaningUtils.applyIndentation(codeWithBlankAndCommonIndent, "    "))

        // Multi-line where all lines are blank
        assertEquals("\n", CodeCleaningUtils.applyIndentation("   \n  ", "    "))
    }

    @Test
    fun testApplyIndentationSingleLine() {
        val code = "val result = 42"
        val indent = "    "
        val actual = CodeCleaningUtils.applyIndentation(code, indent)
        assertEquals("    val result = 42", actual)
    }

    @Test
    fun testApplyIndentationAlreadyIndentedSingleLine() {
        val code = "    val result = 42"
        val indent = "    "
        val actual = CodeCleaningUtils.applyIndentation(code, indent)
        assertEquals("    val result = 42", actual)
    }

    @Test
    fun testApplyIndentationMultiLineRelative() {
        val code = """
            |if (condition) {
            |    doSomething()
            |}
        """.trimMargin()

        val indent = "        " // 8 spaces
        val actual = CodeCleaningUtils.applyIndentation(code, indent)

        val expected = """
            |        if (condition) {
            |            doSomething()
            |        }
        """.trimMargin()

        assertEquals(expected, actual)
    }
}
