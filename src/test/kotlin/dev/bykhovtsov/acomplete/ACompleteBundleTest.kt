package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.util.ACompleteBundle
import org.junit.Assert.assertEquals
import org.junit.Test

class ACompleteBundleTest {

    @Test
    fun testBundleMessages() {
        assertEquals("A-Complete Error", ACompleteBundle.message("notification.error.title"))
        assertEquals(
            "Referenced file not found in project: foo/bar.kt",
            ACompleteBundle.message("action.error.file.not.found", "foo/bar.kt")
        )
    }
}
