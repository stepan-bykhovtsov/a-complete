package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.util.EditorContextExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorContextExtractorTest {

    @Test
    fun testExtractContextFromCaretLineAndSelection() {
        val env = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            val root = TestPlatformFakes.FakeVirtualFile("proj", directory = true)
            val helperKt = root.addFile("helper.kt", "fun help() = 1")
            val mainKt = root.addFile("Main.kt", "")
            val text = "fun demo() {\n\t  // use @file:helper.kt\n    val x = 1\n}"
            val doc = TestPlatformFakes.fakeDocument(text)
            env.fileDocumentManager.register(mainKt, doc)
            val project = TestPlatformFakes.fakeProject(root)

            // Caret on line 1 ("	  // use @file:helper.kt")
            val caretOffset = text.indexOf("// use") + 2
            val editor = TestPlatformFakes.fakeEditor(doc, project, caretOffset = caretOffset)
            val ctx = EditorContextExtractor.extractContext(editor)

            assertEquals("// use @file:helper.kt", ctx.prompt)
            assertEquals("\t  ", ctx.baseIndentation)
            assertEquals(text.indexOf("\n    val x"), ctx.insertionOffset)
            assertEquals(text, ctx.surroundingCode)
            assertEquals("Main.kt", ctx.fileName)
            assertEquals("kt", ctx.fileExtension)
            assertTrue(ctx.includedHeaders.isEmpty())
            assertEquals(1, ctx.mentionedFiles.size)
            assertEquals("helper.kt", ctx.mentionedFiles[0].relativePath)
            assertEquals(helperKt, ctx.mentionedFiles[0].virtualFile)

            // Selection mode
            val selStart = text.indexOf("val x")
            val selEnd = selStart + "val x = 1".length
            val selEditor = TestPlatformFakes.fakeEditor(
                doc,
                project,
                caretOffset = selStart,
                selectionStart = selStart,
                selectionEnd = selEnd
            )
            val selCtx = EditorContextExtractor.extractContext(selEditor)
            assertEquals("val x = 1", selCtx.prompt)
            assertEquals("    ", selCtx.baseIndentation)
            assertEquals(selEnd, selCtx.insertionOffset)
            assertTrue(selCtx.mentionedFiles.isEmpty())
        } finally {
            env.tearDown()
        }
    }

    @Test
    fun testExtractContextWithCFileHeadersAndNullProjectOrFile() {
        val env = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            val root = TestPlatformFakes.FakeVirtualFile("cproj", directory = true)
            root.addFile("defs.h", "#define VAL 7")
            val mainC = root.addFile("main.c", "")
            val cText = "#include \"defs.h\"\nint main() {\n    // return VAL\n}"
            val cDoc = TestPlatformFakes.fakeDocument(cText)
            env.fileDocumentManager.register(mainC, cDoc)
            val project = TestPlatformFakes.fakeProject(root)

            val editor = TestPlatformFakes.fakeEditor(cDoc, project, caretOffset = cText.indexOf("// return"))
            val ctx = EditorContextExtractor.extractContext(editor, project)
            assertEquals("main.c", ctx.fileName)
            assertEquals("c", ctx.fileExtension)
            assertEquals(1, ctx.includedHeaders.size)
            assertEquals("defs.h", ctx.includedHeaders[0].includePath)

            // Null project and unregistered document fallback
            val plainDoc = TestPlatformFakes.fakeDocument("  // hello")
            val orphanEditor = TestPlatformFakes.fakeEditor(plainDoc, project = null, caretOffset = 3)
            val orphanCtx = EditorContextExtractor.extractContext(orphanEditor, project = null)
            assertEquals("SourceFile", orphanCtx.fileName)
            assertEquals("", orphanCtx.fileExtension)
            assertEquals("  ", orphanCtx.baseIndentation)
            assertEquals("// hello", orphanCtx.prompt)
            assertTrue(orphanCtx.includedHeaders.isEmpty())
            assertTrue(orphanCtx.mentionedFiles.isEmpty())
        } finally {
            env.tearDown()
        }
    }
}
