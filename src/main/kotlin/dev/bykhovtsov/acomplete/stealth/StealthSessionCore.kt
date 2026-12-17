package dev.bykhovtsov.acomplete.stealth

import dev.bykhovtsov.acomplete.settings.VisualFeedbackMode

enum class StealthSessionPhase {
    IDLE,
    GENERATING,
    READY
}

data class StealthTypeAction(
    val charToInsert: Char,
    val insertAtOffset: Int,
    val newTrackedOffset: Int,
    val sessionCompleted: Boolean
)

data class StealthFlushAction(
    val remainingText: String,
    val insertAtOffset: Int
)

data class StealthStatusSnapshot(
    val normalGenerating: Boolean = false,
    val normalError: Boolean = false,
    val stealthPhase: StealthSessionPhase = StealthSessionPhase.IDLE,
    val remainingChars: Int = 0,
    val isBypassed: Boolean = false,
    val stealthError: Boolean = false
)

/**
 * Pure state machine for an editor's stealth session.
 * Decoupled from IntelliJ Editor/Document/RangeMarker so all transitions and guards are unit-testable.
 */
class StealthSessionCore {

    var phase: StealthSessionPhase = StealthSessionPhase.IDLE
        private set

    var originOffset: Int = 0
        private set

    var trackedOffset: Int = 0
        private set

    var isBypassed: Boolean = false
        private set

    private var buffer: StealthBuffer? = null

    val hasActiveSession: Boolean
        get() = phase != StealthSessionPhase.IDLE

    val hasRemainingBuffer: Boolean
        get() = phase == StealthSessionPhase.READY && (buffer?.hasRemaining == true)

    val remainingCount: Int
        get() = if (phase == StealthSessionPhase.READY) (buffer?.remainingCount ?: 0) else 0

    val typedCount: Int
        get() = if (phase == StealthSessionPhase.READY) (buffer?.index ?: 0) else 0

    fun startGeneration(initialOffset: Int) {
        val safeOffset = initialOffset.coerceAtLeast(0)
        phase = StealthSessionPhase.GENERATING
        originOffset = safeOffset
        trackedOffset = safeOffset
        buffer = null
    }

    fun onGenerationReady(bufferText: String, insertionOffset: Int? = null): Boolean {
        val newBuffer = StealthBuffer(bufferText)
        if (newBuffer.isExhausted) {
            phase = StealthSessionPhase.IDLE
            buffer = null
            return false
        }
        if (insertionOffset != null) {
            val safeOffset = insertionOffset.coerceAtLeast(0)
            originOffset = safeOffset
            trackedOffset = safeOffset
        }
        buffer = newBuffer
        phase = StealthSessionPhase.READY
        return true
    }

    fun cancel(): Boolean {
        if (phase == StealthSessionPhase.IDLE) return false
        phase = StealthSessionPhase.IDLE
        buffer = null
        return true
    }

    fun setBypassed(bypassed: Boolean) {
        isBypassed = bypassed
    }

    fun syncOffsets(newOriginOffset: Int, newTrackedOffset: Int) {
        val safeOrigin = newOriginOffset.coerceAtLeast(0)
        originOffset = safeOrigin
        trackedOffset = newTrackedOffset.coerceAtLeast(safeOrigin)
    }

    fun shouldInterceptTyping(caretOffset: Int, hasSelection: Boolean): Boolean {
        if (phase != StealthSessionPhase.READY) return false
        if (isBypassed) return false
        if (hasSelection) return false
        if (caretOffset != trackedOffset) return false
        return buffer?.hasRemaining == true
    }

    fun peekStealthChar(caretOffset: Int, hasSelection: Boolean): Char? {
        if (!shouldInterceptTyping(caretOffset, hasSelection)) return null
        return buffer?.peekNext()
    }

    fun nextStealthChar(caretOffset: Int, hasSelection: Boolean): StealthTypeAction? {
        if (!shouldInterceptTyping(caretOffset, hasSelection)) return null
        val currentBuffer = buffer ?: return null
        val ch = currentBuffer.consumeNext() ?: return null
        val insertAt = trackedOffset
        val nextOffset = insertAt + 1
        trackedOffset = nextOffset
        val completed = currentBuffer.isExhausted
        if (completed) {
            phase = StealthSessionPhase.IDLE
            buffer = null
        }
        return StealthTypeAction(
            charToInsert = ch,
            insertAtOffset = insertAt,
            newTrackedOffset = nextOffset,
            sessionCompleted = completed
        )
    }

    fun flushRemaining(): StealthFlushAction? {
        if (phase != StealthSessionPhase.READY) return null
        val currentBuffer = buffer ?: return null
        val remaining = currentBuffer.consumeRemaining()
        phase = StealthSessionPhase.IDLE
        buffer = null
        if (remaining.isEmpty()) return null
        val insertAt = trackedOffset
        trackedOffset = insertAt + remaining.length
        return StealthFlushAction(
            remainingText = remaining,
            insertAtOffset = insertAt
        )
    }

    fun onExternalDeletion(
        changeOffset: Int,
        deletedLength: Int,
        originBefore: Int,
        trackedBefore: Int
    ): Int {
        if (phase != StealthSessionPhase.READY || isBypassed || deletedLength <= 0) return 0
        val currentBuffer = buffer ?: return 0
        val overlapEnd = minOf(trackedBefore, changeOffset + deletedLength)
        val overlapStart = maxOf(originBefore, changeOffset)
        if (overlapEnd == trackedBefore && overlapEnd > overlapStart) {
            return currentBuffer.stepBack(overlapEnd - overlapStart)
        }
        return 0
    }

    companion object {
        fun formatStatusBarText(
            snapshot: StealthStatusSnapshot,
            normalMode: VisualFeedbackMode,
            stealthMode: VisualFeedbackMode
        ): String {
            if (stealthMode == VisualFeedbackMode.STATUS_BAR) {
                when (snapshot.stealthPhase) {
                    StealthSessionPhase.GENERATING -> return "AC: Generating..."
                    StealthSessionPhase.READY -> {
                        return if (snapshot.isBypassed) {
                            "AC: Paused (${snapshot.remainingChars})"
                        } else {
                            "AC: Stealth (${snapshot.remainingChars})"
                        }
                    }
                    StealthSessionPhase.IDLE -> {
                        if (snapshot.stealthError) return "AC: Error"
                        if (snapshot.isBypassed) return "AC: Paused"
                    }
                }
            }

            if (normalMode == VisualFeedbackMode.STATUS_BAR) {
                if (snapshot.normalGenerating) return "AC: Generating..."
                if (snapshot.normalError) return "AC: Error"
            }

            return ""
        }
    }
}
