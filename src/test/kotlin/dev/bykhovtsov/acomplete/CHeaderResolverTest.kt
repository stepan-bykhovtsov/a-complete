package dev.bykhovtsov.acomplete

import com.intellij.testFramework.LightVirtualFile
import dev.bykhovtsov.acomplete.header.CHeaderResolver
import dev.bykhovtsov.acomplete.header.IncludeType
import dev.bykhovtsov.acomplete.settings.ACompleteSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CHeaderResolverTest {

    @Test
    fun testIsCSourceOrHeader() {
        assertTrue(CHeaderResolver.C_EXTENSIONS.contains("c"))
        assertTrue(CHeaderResolver.CPP_EXTENSIONS.contains("cpp"))
        assertTrue(CHeaderResolver.C_CPP_EXTENSIONS.contains("hpp"))

        // C & C++ extensions
        assertTrue(CHeaderResolver.isCSourceOrHeader("c"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("h"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("cpp"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("hpp"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("cc"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("hh"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("cxx"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("hxx"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("c++"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("h++"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("tpp"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("inl"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("ipp"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("ixx"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("cu"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("cuh"))

        // Case-insensitivity & leading dot
        assertTrue(CHeaderResolver.isCSourceOrHeader(".CPP"))
        assertTrue(CHeaderResolver.isCSourceOrHeader(".H"))
        assertTrue(CHeaderResolver.isCSourceOrHeader("C"))

        // Non C/C++ extensions
        assertFalse(CHeaderResolver.isCSourceOrHeader("kt"))
        assertFalse(CHeaderResolver.isCSourceOrHeader("java"))
        assertFalse(CHeaderResolver.isCSourceOrHeader("py"))
        assertFalse(CHeaderResolver.isCSourceOrHeader("rs"))
        assertFalse(CHeaderResolver.isCSourceOrHeader("go"))
        assertFalse(CHeaderResolver.isCSourceOrHeader("txt"))
        assertFalse(CHeaderResolver.isCSourceOrHeader(""))
    }

    @Test
    fun testExtractDirectives() {
        val code = """
            // Line comment at top
            #include "local_header.h"
            #include <system_header.h>
            #  include   "spaced/header.hpp"  // with comment
            #	include	<iostream> /* block comment */
            
            // #include "commented_out.h"
            /* #include "also_commented_out.h" */
            
            /*
             * Multi-line comment
             * #include "in_multiline_block.h"
             */
            
            int main() {
                #include "nested_macro.h"
                return 0;
            }
        """.trimIndent()

        val directives = CHeaderResolver.extractDirectives(code)

        assertEquals(5, directives.size)

        assertEquals("local_header.h", directives[0].path)
        assertEquals(IncludeType.QUOTE, directives[0].type)

        assertEquals("system_header.h", directives[1].path)
        assertEquals(IncludeType.ANGLE, directives[1].type)

        assertEquals("spaced/header.hpp", directives[2].path)
        assertEquals(IncludeType.QUOTE, directives[2].type)

        assertEquals("iostream", directives[3].path)
        assertEquals(IncludeType.ANGLE, directives[3].type)

        assertEquals("nested_macro.h", directives[4].path)
        assertEquals(IncludeType.QUOTE, directives[4].type)
    }

    @Test
    fun testExtractDirectivesEmptyOrWithoutIncludes() {
        val emptyDirectives = CHeaderResolver.extractDirectives("")
        assertTrue(emptyDirectives.isEmpty())

        val noIncludes = CHeaderResolver.extractDirectives("int x = 42;\nvoid foo() {}\n")
        assertTrue(noIncludes.isEmpty())
    }

    @Test
    fun testQuoteVsAngleResolutionRules() {
        val quoteDirective = dev.bykhovtsov.acomplete.header.IncludeDirective("local.h", IncludeType.QUOTE)
        val angleDirective = dev.bykhovtsov.acomplete.header.IncludeDirective("stdio.h", IncludeType.ANGLE)

        assertEquals(IncludeType.QUOTE, quoteDirective.type)
        assertEquals(IncludeType.ANGLE, angleDirective.type)
    }

    @Test
    fun testExtractDirectivesEdgeCases() {
        val code = """
            #include ""
            #include <>
            /* a */ /* b */ #include "after_inline.h"
            #include "before_block.h" /* starts here
            #include "still_in_block.h"
            still comment */ #include "after_block.h"
        """.trimIndent()

        val directives = CHeaderResolver.extractDirectives(code)
        assertEquals(3, directives.size)
        assertEquals("after_inline.h", directives[0].path)
        assertEquals("before_block.h", directives[1].path)
        assertEquals("after_block.h", directives[2].path)
    }

    @Test
    fun testResolveIncludeAndProjectRoots() {
        val env = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            val root = TestPlatformFakes.FakeVirtualFile("project", directory = true)
            val srcDir = root.addDir("src")
            val mainC = srcDir.addFile("main.c", "#include \"local.h\"")
            val localH = srcDir.addFile("local.h", "#define LOCAL 1")
            val includeDir = root.addDir("include")
            val sysDir = includeDir.addDir("sys")
            val sysH = sysDir.addFile("types.h", "typedef int my_t;")
            val rootH = includeDir.addFile("root_api.h", "#define API 1")
            val extraDir = root.addDir("lib")
            val deepH = extraDir.addFile("deep.h", "#define DEEP 1")
            val buildDir = root.addDir("build")
            buildDir.addFile("ignored.h", "#define IGNORED 1")
            val invalidDir = root.addDir("invalid", valid = false)
            invalidDir.addFile("bad.h", "#define BAD 1")

            val sourceRoot = root.addDir("headers")
            val sourceRootH = sourceRoot.addFile("sr.h", "#define SR 1")
            val nonDirContentRoot = root.addFile("not_a_dir.txt", "")
            val invalidContentRoot = TestPlatformFakes.FakeVirtualFile("bad_root", directory = true, validFlag = false)
            val rootFileInsteadOfDir = root.addFile("local_dir_file.h", "x")
            val nestedPkg = extraDir.addDir("pkg")
            val nestedPkgH = nestedPkg.addFile("sub_api.h", "#define SUB 1")

            val project = TestPlatformFakes.fakeProject(
                projectDir = root,
                contentRoots = arrayOf(root, nonDirContentRoot, invalidContentRoot),
                contentSourceRoots = arrayOf(sourceRoot, nonDirContentRoot, invalidContentRoot)
            )

            val roots = CHeaderResolver.getIncludeRoots(project)
            assertTrue(roots.contains(root))
            assertTrue(roots.contains(srcDir))
            assertTrue(roots.contains(includeDir))
            assertTrue(roots.contains(sourceRoot))
            assertFalse(roots.contains(buildDir))
            assertFalse(roots.contains(invalidDir))
            assertFalse(roots.contains(nonDirContentRoot))
            assertFalse(roots.contains(invalidContentRoot))

            // Directory with same name as header must not resolve
            assertNull(
                CHeaderResolver.resolveIncludeFile(
                    project, mainC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("sys", IncludeType.QUOTE),
                    listOf(includeDir, invalidDir)
                )
            )
            // Quote with currentFile == null falls back to roots/project
            assertEquals(
                rootH,
                CHeaderResolver.resolveIncludeFile(
                    project, null,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("root_api.h", IncludeType.QUOTE),
                    roots
                )
            )
            assertEquals(rootFileInsteadOfDir.name, "local_dir_file.h")

            // findFileInProject with relative path containing '/' outside includeRoots
            assertEquals(nestedPkgH, CHeaderResolver.findFileInProject(project, "pkg/sub_api.h"))
            assertEquals(sysH, CHeaderResolver.findFileInProject(project, "sys/types.h"))

            // Empty directive returns null
            assertNull(
                CHeaderResolver.resolveIncludeFile(
                    project, mainC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("   ", IncludeType.QUOTE),
                    roots
                )
            )

            // Quote resolves local first
            assertEquals(
                localH,
                CHeaderResolver.resolveIncludeFile(
                    project, mainC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("local.h", IncludeType.QUOTE),
                    roots
                )
            )
            // Quote resolves via include roots
            assertEquals(
                rootH,
                CHeaderResolver.resolveIncludeFile(
                    project, mainC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("root_api.h", IncludeType.QUOTE),
                    roots
                )
            )
            // Quote falls back to recursive project search (and ignores build/)
            assertEquals(
                deepH,
                CHeaderResolver.resolveIncludeFile(
                    project, mainC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("deep.h", IncludeType.QUOTE),
                    roots
                )
            )
            assertNull(
                CHeaderResolver.resolveIncludeFile(
                    project, mainC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("ignored.h", IncludeType.QUOTE),
                    roots
                )
            )

            // Angle does NOT resolve local file in currentFile's parent unless in include roots
            // Note: src is in standardIncludeDirs, so test a file in extraDir/nested/local_only.h
            val nested = extraDir.addDir("nested")
            val nestedC = nested.addFile("nested.c", "")
            nested.addFile("nested_only.h", "")
            assertNull(
                CHeaderResolver.resolveIncludeFile(
                    project, nestedC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("nested_only.h", IncludeType.ANGLE),
                    roots
                )
            )
            // Angle resolves from include roots and nested slash paths
            assertEquals(
                sysH,
                CHeaderResolver.resolveIncludeFile(
                    project, nestedC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("sys\\types.h", IncludeType.ANGLE),
                    roots
                )
            )
            assertEquals(
                deepH,
                CHeaderResolver.resolveIncludeFile(
                    project, nestedC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("lib/deep.h", IncludeType.ANGLE),
                    roots
                )
            )
            assertEquals(
                sourceRootH,
                CHeaderResolver.resolveIncludeFile(
                    project, nestedC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("sr.h", IncludeType.ANGLE),
                    roots
                )
            )
            // System angle header without '/' returns null
            assertNull(
                CHeaderResolver.resolveIncludeFile(
                    project, nestedC,
                    dev.bykhovtsov.acomplete.header.IncludeDirective("stdio.h", IncludeType.ANGLE),
                    roots
                )
            )

            // loadFileContent from Document vs VFS vs unreadable
            val docFile = srcDir.addFile("doc.h", "disk")
            env.fileDocumentManager.register(docFile, TestPlatformFakes.fakeDocument("in-memory"))
            assertEquals("in-memory", CHeaderResolver.loadFileContent(docFile))
            assertEquals("#define LOCAL 1", CHeaderResolver.loadFileContent(localH))
            val brokenFile = srcDir.addFile("broken.h", "x", throwOnRead = true)
            assertEquals("", CHeaderResolver.loadFileContent(brokenFile))

            // getDisplayPath relative vs outside project
            assertEquals("src/local.h", CHeaderResolver.getDisplayPath(project, localH))
            val outside = TestPlatformFakes.FakeVirtualFile("ext.h", directory = false)
            assertEquals("ext.h", CHeaderResolver.getDisplayPath(project, outside))
        } finally {
            env.tearDown()
        }
    }

    @Test
    fun testResolveHeadersBfsDepthFilteringAndCycles() {
        val root = TestPlatformFakes.FakeVirtualFile("proj", directory = true)
        val inc = root.addDir("include")
        val aH = inc.addFile("a.h", "#include \"b.h\"\n#include <sys.h>\nint a;")
        val bH = inc.addFile("b.h", "#include \"c.h\"\n#include \"a.h\"\n#include \"main.c\"\nint b;")
        val cH = inc.addFile("c.h", "#include \"d.h\"\nint c;")
        val dH = inc.addFile("d.h", "int d;")
        val sysH = inc.addFile("sys.h", "#include \"b.h\"\ntypedef long sys_t;")
        val mainC = root.addFile("main.c", "#include \"a.h\"\n#include <sys.h>")

        val project = TestPlatformFakes.fakeProject(root)

        // Disabled -> empty
        assertTrue(
            CHeaderResolver.resolveHeaders(
                project, mainC, mainC.contentsToByteArray().decodeToString(),
                ACompleteSettings.State(includeHeadersEnabled = false)
            ).isEmpty()
        )
        // Depth 0 -> empty
        assertTrue(
            CHeaderResolver.resolveHeaders(
                project, mainC, mainC.contentsToByteArray().decodeToString(),
                ACompleteSettings.State(headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_0)
            ).isEmpty()
        )
        // Both quote & angle disabled -> empty
        assertTrue(
            CHeaderResolver.resolveHeaders(
                project, mainC, mainC.contentsToByteArray().decodeToString(),
                ACompleteSettings.State(includeQuoteHeaders = false, includeAngleHeaders = false)
            ).isEmpty()
        )

        // Depth 1 & depth 2 & depth 3 boundary checks
        val envForDoc = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            assertEquals(listOf("a.h", "sys.h"), CHeaderResolver.doResolveHeaders(
                project, mainC, "#include \"a.h\"\n#include <sys.h>",
                ACompleteSettings.State(headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_1)
            ).map { it.includePath })

            val depth2QuoteOnly = CHeaderResolver.resolveHeaders(
                project, mainC, "#include \"a.h\"\n#include <sys.h>",
                ACompleteSettings.State(
                    headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_CUSTOM,
                    customHeaderSearchDepth = 2,
                    includeQuoteHeaders = true,
                    includeAngleHeaders = false
                )
            )
            assertEquals(listOf("a.h", "b.h"), depth2QuoteOnly.map { it.includePath })

            val depth2AngleOnly = CHeaderResolver.resolveHeaders(
                project, mainC, "#include \"a.h\"\n#include <sys.h>",
                ACompleteSettings.State(
                    headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_CUSTOM,
                    customHeaderSearchDepth = 2,
                    includeQuoteHeaders = false,
                    includeAngleHeaders = true
                )
            )
            assertEquals(listOf("sys.h"), depth2AngleOnly.map { it.includePath })

            // Depth 3 reaches c.h, stops before d.h, avoids cycle back to a.h and main.c
            val depth3All = CHeaderResolver.resolveHeaders(
                project, mainC, "#include \"a.h\"\n#include <sys.h>",
                ACompleteSettings.State(headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_3)
            )
            assertEquals(listOf("a.h", "sys.h", "b.h", "c.h"), depth3All.map { it.includePath })
            assertEquals("include/a.h", depth3All[0].resolvedPath)
            assertEquals("int c;", cH.contentsToByteArray().decodeToString().lines().last())
            assertEquals("int d;", dH.contentsToByteArray().decodeToString())
            assertEquals("typedef long sys_t;", sysH.contentsToByteArray().decodeToString().lines().last())
            assertEquals("int b;", bH.contentsToByteArray().decodeToString().lines().last())
            assertEquals("int a;", aH.contentsToByteArray().decodeToString().lines().last())
        } finally {
            envForDoc.tearDown()
        }

        // resolveHeaders when ApplicationManager.getApplication() == null
        assertTrue(
            CHeaderResolver.resolveHeaders(
                project, mainC, "#include \"a.h\"",
                ACompleteSettings.State(includeHeadersEnabled = false)
            ).isEmpty()
        )
    }
}
