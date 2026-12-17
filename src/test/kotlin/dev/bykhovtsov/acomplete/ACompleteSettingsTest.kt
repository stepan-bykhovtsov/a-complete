package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.settings.ACompleteSettings
import dev.bykhovtsov.acomplete.settings.PromptCommentHandling
import dev.bykhovtsov.acomplete.settings.VisualFeedbackMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ACompleteSettingsTest {

    @Test
    fun testDefaultStateValues() {
        val state = ACompleteSettings.State()

        assertEquals("~anthropic/claude-haiku-latest", state.model)
        assertEquals("https://openrouter.ai/api/v1", state.apiBaseUrl)
        assertEquals(60, state.timeoutSeconds)
        assertEquals("", state.apiKey)
        assertTrue(state.includeHeadersEnabled)
        assertEquals(ACompleteSettings.DEPTH_PRESET_3, state.headerSearchDepthPreset)
        assertEquals(5, state.customHeaderSearchDepth)
        assertTrue(state.includeQuoteHeaders)
        assertTrue(state.includeAngleHeaders)
        assertFalse(state.moveCaretAfterFinished)
        assertEquals(VisualFeedbackMode.PROGRESS_BAR, state.normalFeedbackMode)
        assertEquals(VisualFeedbackMode.SILENT, state.stealthFeedbackMode)
        assertEquals(PromptCommentHandling.MANUAL_DELETE, state.stealthPromptHandling)
    }

    @Test
    fun testStealthAndFeedbackSettingsUpdate() {
        val state = ACompleteSettings.State()
        state.normalFeedbackMode = VisualFeedbackMode.STATUS_BAR
        state.stealthFeedbackMode = VisualFeedbackMode.PROGRESS_BAR
        state.stealthPromptHandling = PromptCommentHandling.AUTO_DELETE

        assertEquals(VisualFeedbackMode.STATUS_BAR, state.normalFeedbackMode)
        assertEquals(VisualFeedbackMode.PROGRESS_BAR, state.stealthFeedbackMode)
        assertEquals(PromptCommentHandling.AUTO_DELETE, state.stealthPromptHandling)
    }

    @Test
    fun testHeaderDepthCalculation() {
        val state = ACompleteSettings.State()

        // Default: preset 3
        assertEquals(3, state.getEffectiveDepth())

        // Depth 0 (Off) and case/whitespace normalization
        state.headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_0
        assertEquals(0, state.getEffectiveDepth())
        state.headerSearchDepthPreset = "  OFF  "
        assertEquals(0, state.getEffectiveDepth())

        // Depth 1
        state.headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_1
        assertEquals(1, state.getEffectiveDepth())

        // Depth inf / entire / unlimited
        state.headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_INF
        assertEquals(Int.MAX_VALUE, state.getEffectiveDepth())
        state.headerSearchDepthPreset = "ENTIRE"
        assertEquals(Int.MAX_VALUE, state.getEffectiveDepth())
        state.headerSearchDepthPreset = "Unlimited"
        assertEquals(Int.MAX_VALUE, state.getEffectiveDepth())

        // Depth custom and coercion to >= 1
        state.headerSearchDepthPreset = ACompleteSettings.DEPTH_PRESET_CUSTOM
        state.customHeaderSearchDepth = 7
        assertEquals(7, state.getEffectiveDepth())
        state.customHeaderSearchDepth = 0
        assertEquals(1, state.getEffectiveDepth())
        state.customHeaderSearchDepth = -3
        assertEquals(1, state.getEffectiveDepth())

        // Numeric preset and invalid preset fallback
        state.headerSearchDepthPreset = "4"
        assertEquals(4, state.getEffectiveDepth())
        state.headerSearchDepthPreset = "-2"
        assertEquals(0, state.getEffectiveDepth())
        state.headerSearchDepthPreset = "unknown"
        assertEquals(3, state.getEffectiveDepth())

        // When feature is disabled, effective depth is always 0
        state.includeHeadersEnabled = false
        assertEquals(0, state.getEffectiveDepth())
    }

    @Test
    fun testCachedModelsState() {
        val state = ACompleteSettings.State()
        assertTrue(state.cachedModels.isEmpty())

        state.cachedModels = listOf("model-1", "model-2")
        assertEquals(2, state.cachedModels.size)
        assertEquals("model-1", state.cachedModels[0])
    }

    @Test
    fun testSettingsPersistenceAndPresets() {
        val settings = ACompleteSettings()
        assertEquals(ACompleteSettings.DEFAULT_MODEL, settings.state.model)

        val newState = ACompleteSettings.State(
            model = "openai/gpt-4o",
            apiBaseUrl = "https://custom.api/v1",
            timeoutSeconds = 30,
            includeHeadersEnabled = false,
            includeQuoteHeaders = false,
            includeAngleHeaders = false,
            moveCaretAfterFinished = true
        )
        settings.loadState(newState)
        assertSame(newState, settings.state)
        assertFalse(settings.state.includeHeadersEnabled)
        assertFalse(settings.state.includeQuoteHeaders)
        assertFalse(settings.state.includeAngleHeaders)
        assertTrue(settings.state.moveCaretAfterFinished)

        assertArrayEquals(
            arrayOf(
                ACompleteSettings.DEPTH_PRESET_0,
                ACompleteSettings.DEPTH_PRESET_1,
                ACompleteSettings.DEPTH_PRESET_3,
                ACompleteSettings.DEPTH_PRESET_INF,
                ACompleteSettings.DEPTH_PRESET_CUSTOM
            ),
            ACompleteSettings.DEPTH_PRESETS
        )
        assertNotNull(ACompleteSettings.instance)
    }
}
