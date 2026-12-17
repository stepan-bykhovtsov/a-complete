package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.settings.VisualFeedbackMode
import dev.bykhovtsov.acomplete.stealth.StealthSessionCore
import dev.bykhovtsov.acomplete.stealth.StealthSessionPhase
import dev.bykhovtsov.acomplete.stealth.StealthStatusSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StealthSessionCoreTest {

    @Test
    fun testInitialStateAndCancelFromIdle() {
        val core = StealthSessionCore()
        assertEquals(StealthSessionPhase.IDLE, core.phase)
        assertFalse(core.hasActiveSession)
        assertFalse(core.hasRemainingBuffer)
        assertEquals(0, core.remainingCount)
        assertEquals(0, core.typedCount)
        assertFalse(core.isBypassed)
        assertFalse(core.cancel())
        assertNull(core.flushRemaining())
    }

    @Test
    fun testStartGenerationAndCancel() {
        val core = StealthSessionCore()
        core.startGeneration(-5)
        assertEquals(StealthSessionPhase.GENERATING, core.phase)
        assertEquals(0, core.originOffset)
        assertEquals(0, core.trackedOffset)
        assertTrue(core.hasActiveSession)
        assertFalse(core.hasRemainingBuffer)
        assertFalse(core.shouldInterceptTyping(0, hasSelection = false))
        assertNull(core.nextStealthChar(0, hasSelection = false))
        assertNull(core.flushRemaining())

        assertTrue(core.cancel())
        assertEquals(StealthSessionPhase.IDLE, core.phase)
        assertFalse(core.hasActiveSession)
    }

    @Test
    fun testOnGenerationReadyWithEmptyTextResetsToIdle() {
        val core = StealthSessionCore()
        core.startGeneration(10)
        assertFalse(core.onGenerationReady(""))
        assertEquals(StealthSessionPhase.IDLE, core.phase)
        assertFalse(core.hasActiveSession)
    }

    @Test
    fun testStealthTypingGuardsAndFullCompletion() {
        val core = StealthSessionCore()
        core.startGeneration(10)
        assertTrue(core.onGenerationReady("ab\nc", insertionOffset = 12))
        assertEquals(StealthSessionPhase.READY, core.phase)
        assertEquals(12, core.originOffset)
        assertEquals(12, core.trackedOffset)
        assertEquals(4, core.remainingCount)
        assertTrue(core.hasRemainingBuffer)

        // Wrong caret position or active selection -> do not intercept
        assertFalse(core.shouldInterceptTyping(11, hasSelection = false))
        assertFalse(core.shouldInterceptTyping(13, hasSelection = false))
        assertFalse(core.shouldInterceptTyping(12, hasSelection = true))
        assertNull(core.peekStealthChar(11, hasSelection = false))
        assertNull(core.peekStealthChar(12, hasSelection = true))
        assertNull(core.nextStealthChar(11, hasSelection = false))
        assertNull(core.nextStealthChar(12, hasSelection = true))

        // Bypass enabled -> do not intercept
        core.setBypassed(true)
        assertFalse(core.shouldInterceptTyping(12, hasSelection = false))
        assertNull(core.peekStealthChar(12, hasSelection = false))
        assertNull(core.nextStealthChar(12, hasSelection = false))

        // Resume -> auto-typing works (peek does not advance buffer)
        core.setBypassed(false)
        assertTrue(core.shouldInterceptTyping(12, hasSelection = false))
        assertEquals('a', core.peekStealthChar(12, hasSelection = false))
        assertEquals(0, core.typedCount)
        assertEquals(4, core.remainingCount)

        val step1 = core.nextStealthChar(12, hasSelection = false)!!
        assertEquals('a', step1.charToInsert)
        assertEquals(12, step1.insertAtOffset)
        assertEquals(13, step1.newTrackedOffset)
        assertFalse(step1.sessionCompleted)
        assertEquals(1, core.typedCount)
        assertEquals(3, core.remainingCount)

        val step2 = core.nextStealthChar(13, hasSelection = false)!!
        assertEquals('b', step2.charToInsert)
        assertFalse(step2.sessionCompleted)

        val step3 = core.nextStealthChar(14, hasSelection = false)!!
        assertEquals('\n', step3.charToInsert)
        assertFalse(step3.sessionCompleted)

        val step4 = core.nextStealthChar(15, hasSelection = false)!!
        assertEquals('c', step4.charToInsert)
        assertEquals(15, step4.insertAtOffset)
        assertEquals(16, step4.newTrackedOffset)
        assertTrue(step4.sessionCompleted)

        assertEquals(StealthSessionPhase.IDLE, core.phase)
        assertFalse(core.hasActiveSession)
        assertFalse(core.hasRemainingBuffer)
        assertEquals(0, core.remainingCount)
        assertEquals(0, core.typedCount)
    }

    @Test
    fun testFlushRemainingClearsSession() {
        val core = StealthSessionCore()
        core.startGeneration(5)
        assertTrue(core.onGenerationReady("hello"))
        val step1 = core.nextStealthChar(5, hasSelection = false)
        assertNotNull(step1)

        val flush = core.flushRemaining()!!
        assertEquals("ello", flush.remainingText)
        assertEquals(6, flush.insertAtOffset)
        assertEquals(10, core.trackedOffset)
        assertEquals(StealthSessionPhase.IDLE, core.phase)
        assertFalse(core.hasActiveSession)
        assertNull(core.flushRemaining())
    }

    @Test
    fun testExternalDeletionStepsBackOnlyInsideStealthPrefix() {
        val core = StealthSessionCore()
        core.startGeneration(20)
        core.onGenerationReady("abcdef")
        core.nextStealthChar(20, false)
        core.nextStealthChar(21, false)
        core.nextStealthChar(22, false)
        // origin = 20, tracked = 23, buffer index = 3, remaining = 3
        assertEquals(3, core.typedCount)

        // Backspace 1 char at end of stealth prefix (22..23)
        assertEquals(1, core.onExternalDeletion(22, 1, originBefore = 20, trackedBefore = 23))
        assertEquals(2, core.typedCount)
        core.syncOffsets(20, 22)

        // Deleting earlier in the file (5..8) does NOT step back buffer
        assertEquals(0, core.onExternalDeletion(5, 3, originBefore = 20, trackedBefore = 22))
        assertEquals(2, core.typedCount)

        // Deleting spanning across origin (18..22) steps back only 2 chars (20..22)
        assertEquals(2, core.onExternalDeletion(18, 4, originBefore = 20, trackedBefore = 22))
        assertEquals(0, core.typedCount)

        // Deleting while bypassed does NOT step back buffer
        core.syncOffsets(18, 18)
        core.nextStealthChar(18, false)
        core.setBypassed(true)
        assertEquals(0, core.onExternalDeletion(18, 1, originBefore = 18, trackedBefore = 19))
        assertEquals(1, core.typedCount)

        // Deleting <= 0 length returns 0
        core.setBypassed(false)
        assertEquals(0, core.onExternalDeletion(18, 0, originBefore = 18, trackedBefore = 19))
    }

    @Test
    fun testStatusBarFormattingAcrossModes() {
        // SILENT stealth mode hides everything stealth-related
        val stealthGenerating = StealthStatusSnapshot(stealthPhase = StealthSessionPhase.GENERATING)
        assertEquals(
            "",
            StealthSessionCore.formatStatusBarText(
                stealthGenerating,
                normalMode = VisualFeedbackMode.PROGRESS_BAR,
                stealthMode = VisualFeedbackMode.SILENT
            )
        )

        // STATUS_BAR stealth mode states
        assertEquals(
            "AC: Generating...",
            StealthSessionCore.formatStatusBarText(
                stealthGenerating,
                normalMode = VisualFeedbackMode.PROGRESS_BAR,
                stealthMode = VisualFeedbackMode.STATUS_BAR
            )
        )
        assertEquals(
            "AC: Stealth (42)",
            StealthSessionCore.formatStatusBarText(
                StealthStatusSnapshot(stealthPhase = StealthSessionPhase.READY, remainingChars = 42, isBypassed = false),
                normalMode = VisualFeedbackMode.SILENT,
                stealthMode = VisualFeedbackMode.STATUS_BAR
            )
        )
        assertEquals(
            "AC: Paused (42)",
            StealthSessionCore.formatStatusBarText(
                StealthStatusSnapshot(stealthPhase = StealthSessionPhase.READY, remainingChars = 42, isBypassed = true),
                normalMode = VisualFeedbackMode.SILENT,
                stealthMode = VisualFeedbackMode.STATUS_BAR
            )
        )
        assertEquals(
            "AC: Paused",
            StealthSessionCore.formatStatusBarText(
                StealthStatusSnapshot(stealthPhase = StealthSessionPhase.IDLE, isBypassed = true),
                normalMode = VisualFeedbackMode.SILENT,
                stealthMode = VisualFeedbackMode.STATUS_BAR
            )
        )
        assertEquals(
            "AC: Error",
            StealthSessionCore.formatStatusBarText(
                StealthStatusSnapshot(stealthPhase = StealthSessionPhase.IDLE, stealthError = true),
                normalMode = VisualFeedbackMode.SILENT,
                stealthMode = VisualFeedbackMode.STATUS_BAR
            )
        )

        // STATUS_BAR normal mode states
        assertEquals(
            "AC: Generating...",
            StealthSessionCore.formatStatusBarText(
                StealthStatusSnapshot(normalGenerating = true),
                normalMode = VisualFeedbackMode.STATUS_BAR,
                stealthMode = VisualFeedbackMode.SILENT
            )
        )
        assertEquals(
            "AC: Error",
            StealthSessionCore.formatStatusBarText(
                StealthStatusSnapshot(normalError = true),
                normalMode = VisualFeedbackMode.STATUS_BAR,
                stealthMode = VisualFeedbackMode.SILENT
            )
        )
    }
}
