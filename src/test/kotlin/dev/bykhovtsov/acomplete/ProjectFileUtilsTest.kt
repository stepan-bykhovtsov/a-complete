package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.mention.ProjectFileUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectFileUtilsTest {

    @Test
    fun testListProjectFilesEmptyWhenNoProjectDir() {
        val project = TestPlatformFakes.fakeProject(projectDir = null)
        assertTrue(ProjectFileUtils.listProjectFiles(project).isEmpty())
    }

    @Test
    fun testListProjectFilesFiltersAndSorts() {
        val root = TestPlatformFakes.FakeVirtualFile("proj", directory = true)
        root.addFile("z.txt", "z")
        root.addFile("A.txt", "a")
        val src = root.addDir("src")
        src.addFile("Main.kt", "fun main() {}")
        val deep = src.addDir("sub")
        deep.addFile("Helper.kt", "class Helper")

        // Ignored / hidden / invalid / excluded
        root.addDir(".git").addFile("config", "")
        root.addDir(".hidden").addFile("secret.txt", "")
        root.addDir("build").addFile("out.jar", "")
        root.addDir("node_modules").addFile("pkg.json", "")
        val excludedDir = root.addDir("excluded_dir")
        excludedDir.addFile("skip1.txt", "")
        val excludedFile = root.addFile("skip2.txt", "")
        root.addFile("invalid.txt", "", valid = false)

        val project = TestPlatformFakes.fakeProject(
            projectDir = root,
            excludedFiles = setOf(excludedDir, excludedFile)
        )

        val files = ProjectFileUtils.listProjectFiles(project)
        assertEquals(listOf("A.txt", "z.txt", "src/Main.kt", "src/sub/Helper.kt"), files.map { it.relativePath })
        assertNotNull(files[0].virtualFile)
    }

    @Test
    fun testListProjectFilesRespectsMaxFiles() {
        val root = TestPlatformFakes.FakeVirtualFile("proj", directory = true)
        root.addFile("a.txt", "1")
        root.addFile("b.txt", "2")
        root.addFile("c.txt", "3")
        val project = TestPlatformFakes.fakeProject(projectDir = root)

        val limited = ProjectFileUtils.listProjectFiles(project, maxFiles = 2)
        assertEquals(2, limited.size)
    }
}
