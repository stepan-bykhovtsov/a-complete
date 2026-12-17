package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.mention.FileMentionResolver
import dev.bykhovtsov.acomplete.mention.MentionedFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FileMentionResolverTest {

    @Test
    fun testExtractSingleMention() {
        val text = "// please refactor using @file:src/main/App.kt"
        val mentions = FileMentionResolver.extractMentionPaths(text)

        assertEquals(1, mentions.size)
        assertEquals("src/main/App.kt", mentions["@file:src/main/App.kt"])
    }

    @Test
    fun testExtractMultipleMentions() {
        val text = "// combine @file:models/User.kt with @file:assets/diagram.png and @file:docs/spec.pdf"
        val mentions = FileMentionResolver.extractMentionPaths(text)

        assertEquals(3, mentions.size)
        assertEquals("models/User.kt", mentions["@file:models/User.kt"])
        assertEquals("assets/diagram.png", mentions["@file:assets/diagram.png"])
        assertEquals("docs/spec.pdf", mentions["@file:docs/spec.pdf"])
    }

    @Test
    fun testExtractQuotedMentionWithSpaces() {
        val text = "// look at @file:\"my folder/my file.txt\" for reference"
        val mentions = FileMentionResolver.extractMentionPaths(text)

        assertEquals(1, mentions.size)
        assertEquals("my folder/my file.txt", mentions["@file:\"my folder/my file.txt\""])
    }

    @Test
    fun testExtractMentionWithTrailingPunctuation() {
        val textWithComma = "// TODO: Add text from @file:screenshot.png, removing comments"
        val mentionsComma = FileMentionResolver.extractMentionPaths(textWithComma)
        assertEquals(1, mentionsComma.size)
        assertEquals("screenshot.png", mentionsComma["@file:screenshot.png"])

        val textWithPeriod = "// Please review @file:spec.pdf."
        val mentionsPeriod = FileMentionResolver.extractMentionPaths(textWithPeriod)
        assertEquals("spec.pdf", mentionsPeriod["@file:spec.pdf"])

        val textWithParen = "// See (@file:diagram.png) for details"
        val mentionsParen = FileMentionResolver.extractMentionPaths(textWithParen)
        assertEquals("diagram.png", mentionsParen["@file:diagram.png"])

        val textWithSemi = "// load @file:data.json; process next"
        val mentionsSemi = FileMentionResolver.extractMentionPaths(textWithSemi)
        assertEquals("data.json", mentionsSemi["@file:data.json"])

        val textWithComplex = "// Compare (@file:a.png) and (@file:b.png), then merge"
        val mentionsComplex = FileMentionResolver.extractMentionPaths(textWithComplex)
        assertEquals(2, mentionsComplex.size)
        assertEquals("a.png", mentionsComplex["@file:a.png"])
        assertEquals("b.png", mentionsComplex["@file:b.png"])
    }

    @Test
    fun testIgnoresNonMentionText() {
        val text = "Contact support@example.com or user@domain.org for info"
        val mentions = FileMentionResolver.extractMentionPaths(text)

        assertTrue(mentions.isEmpty())
    }

    @Test
    fun testDetermineFileType() {
        assertEquals(MentionedFileType.PDF, FileMentionResolver.determineFileType("pdf"))
        assertEquals(MentionedFileType.PDF, FileMentionResolver.determineFileType(".PDF"))

        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("png"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("jpg"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("jpeg"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("gif"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("webp"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("svg"))

        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("kt", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("java", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("py", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("c", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("h", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("json", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("md", isBinary = false))
        assertEquals(MentionedFileType.TEXT, FileMentionResolver.determineFileType("txt", isBinary = false))

        assertEquals(MentionedFileType.UNSUPPORTED, FileMentionResolver.determineFileType("exe", isBinary = true))
        assertEquals(MentionedFileType.UNSUPPORTED, FileMentionResolver.determineFileType("zip", isBinary = true))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("bmp"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("ico"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("tiff"))
        assertEquals(MentionedFileType.IMAGE, FileMentionResolver.determineFileType("tif"))

        assertTrue(FileMentionResolver.extractMentionPaths("   ").isEmpty())
        assertTrue(FileMentionResolver.extractMentionPaths("// @file:...").isEmpty())
        assertEquals("image/png", FileMentionResolver.IMAGE_EXTENSIONS["png"])
        assertEquals("demo", FileMentionResolver.runReadActionSafely { "demo" })
    }

    @Test
    fun testResolveMentionsNullOrBlank() {
        val root = TestPlatformFakes.FakeVirtualFile("proj", directory = true)
        val project = TestPlatformFakes.fakeProject(root)
        assertTrue(FileMentionResolver.resolveMentions("// @file:a.txt", null).isEmpty())
        assertTrue(FileMentionResolver.resolveMentions("   ", project).isEmpty())
        assertTrue(FileMentionResolver.resolveMentions("// @file:a.txt", TestPlatformFakes.fakeProject(null)).isEmpty())
    }

    @Test
    fun testResolveMentionsTextImagePdfAndSecondary() {
        val env = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            env.readAccessAllowed = false

            val root = TestPlatformFakes.FakeVirtualFile("proj", directory = true)
            val src = root.addDir("src")
            val appKt = src.addFile("App.kt", "disk content")
            env.fileDocumentManager.register(appKt, TestPlatformFakes.fakeDocument("open editor content"))

            val spacedDir = root.addDir("my docs")
            spacedDir.addFile("notes.txt", "note body")

            val assets = root.addDir("assets")
            assets.addBinaryFile("pic.png", byteArrayOf(1, 2, 3))
            assets.addBinaryFile("spec.pdf", byteArrayOf(4, 5, 6))
            assets.addBinaryFile("bin.exe", byteArrayOf(7, 8), fileType = TestPlatformFakes.binaryFileType())

            val extraRoot = TestPlatformFakes.FakeVirtualFile("extra", directory = true)
            extraRoot.addFile("in_root.txt", "from content root")
            val subNoExtDir = root.addDir("sub")
            subNoExtDir.addFile("Makefile", "all:")

            val project = TestPlatformFakes.fakeProject(
                projectDir = root,
                contentRoots = arrayOf(root, extraRoot)
            )

            val resolved = FileMentionResolver.resolveMentions(
                "// use @file:src/App.kt, @file:\"my docs/notes.txt\" @file:\"my docs/notes.txt,\" @file:assets/pic.png @file:assets/spec.pdf @in_root.txt @sub/Makefile @ignored.txt @nodot",
                project
            )

            assertEquals(7, resolved.size)
            assertEquals(MentionedFileType.TEXT, resolved[0].type)
            assertEquals("open editor content", resolved[0].textContent)
            assertEquals("src/App.kt", resolved[0].relativePath)

            assertEquals(MentionedFileType.TEXT, resolved[1].type)
            assertEquals("note body", resolved[1].textContent)

            assertEquals(MentionedFileType.TEXT, resolved[2].type)
            assertEquals("note body", resolved[2].textContent)

            assertEquals(MentionedFileType.IMAGE, resolved[3].type)
            assertEquals("image/png", resolved[3].mimeType)
            assertEquals("data:image/png;base64,AQID", resolved[3].base64DataUrl)

            assertEquals(MentionedFileType.PDF, resolved[4].type)
            assertEquals("application/pdf", resolved[4].mimeType)
            assertEquals("data:application/pdf;base64,BAUG", resolved[4].base64DataUrl)

            assertEquals(MentionedFileType.TEXT, resolved[5].type)
            assertEquals("from content root", resolved[5].textContent)

            assertEquals(MentionedFileType.TEXT, resolved[6].type)
            assertEquals("all:", resolved[6].textContent)

            // Missing @file: throws
            try {
                FileMentionResolver.resolveMentions("// @file:missing.kt", project)
                fail("Expected IllegalArgumentException for missing file")
            } catch (ex: IllegalArgumentException) {
                assertTrue(ex.message!!.contains("missing.kt"))
            }

            // Directory @file: throws
            try {
                FileMentionResolver.resolveMentions("// @file:src", project)
                fail("Expected IllegalArgumentException for directory")
            } catch (ex: IllegalArgumentException) {
                assertTrue(ex.message!!.contains("src"))
            }

            // Binary unsupported file throws
            try {
                FileMentionResolver.resolveMentions("// @file:assets/bin.exe", project)
                fail("Expected IllegalArgumentException for binary file")
            } catch (ex: IllegalArgumentException) {
                assertTrue(ex.message!!.contains("bin.exe"))
            }
        } finally {
            env.tearDown()
        }
    }
}
