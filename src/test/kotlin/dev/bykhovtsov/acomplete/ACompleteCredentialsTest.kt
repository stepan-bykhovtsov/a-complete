package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.settings.ACompleteCredentials
import dev.bykhovtsov.acomplete.settings.ACompleteSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ACompleteCredentialsTest {

    @Test
    fun testCredentialsGetSetHasAndLegacyMigration() {
        val env = TestPlatformFakes.FakeAppEnvironment().install()
        try {
            assertFalse(ACompleteCredentials.hasApiKey())
            assertNull(ACompleteCredentials.getApiKey())

            ACompleteCredentials.setApiKey("  sk-openrouter-123  ")
            assertTrue(ACompleteCredentials.hasApiKey())
            assertEquals("sk-openrouter-123", ACompleteCredentials.getApiKey())

            ACompleteCredentials.setApiKey("   ")
            assertFalse(ACompleteCredentials.hasApiKey())
            assertNull(ACompleteCredentials.getApiKey())

            ACompleteCredentials.setApiKey("sk-keep")
            ACompleteCredentials.setApiKey(null)
            assertFalse(ACompleteCredentials.hasApiKey())

            // Legacy migration from ACompleteSettings.State.apiKey into PasswordSafe
            val settings = ACompleteSettings()
            val legacyState = ACompleteSettings.State(apiKey = "sk-legacy-migrated")
            settings.loadState(legacyState)
            assertEquals("", settings.state.apiKey)
            assertEquals("sk-legacy-migrated", ACompleteCredentials.getApiKey())

            // When PasswordSafe already has a key, migration clears legacy field without overwriting
            val anotherLegacy = ACompleteSettings.State(apiKey = "sk-old-unused")
            settings.loadState(anotherLegacy)
            assertEquals("", settings.state.apiKey)
            assertEquals("sk-legacy-migrated", ACompleteCredentials.getApiKey())
        } finally {
            env.tearDown()
        }
    }
}
