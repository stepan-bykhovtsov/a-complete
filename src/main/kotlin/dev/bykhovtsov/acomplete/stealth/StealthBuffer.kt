package dev.bykhovtsov.acomplete.stealth

/**
 * Pure character-by-character buffer for stealth typing.
 * Normalizes line endings to '\n' so every character matches IntelliJ Document offsets 1:1.
 */
class StealthBuffer(rawText: String) {

    val text: String = normalizeLineEndings(rawText)

    var index: Int = 0
        private set

    val length: Int
        get() = text.length

    val remainingCount: Int
        get() = (text.length - index).coerceAtLeast(0)

    val isExhausted: Boolean
        get() = index >= text.length

    val hasRemaining: Boolean
        get() = index < text.length

    fun peekNext(): Char? = if (index < text.length) text[index] else null

    fun consumeNext(): Char? {
        if (index >= text.length) return null
        return text[index++]
    }

    fun consumeRemaining(): String {
        if (index >= text.length) return ""
        val remaining = text.substring(index)
        index = text.length
        return remaining
    }

    fun stepBack(count: Int = 1): Int {
        if (count <= 0 || index == 0) return 0
        val stepped = minOf(count, index)
        index -= stepped
        return stepped
    }

    fun alreadyTypedSuffix(count: Int): String {
        if (count <= 0 || index == 0) return ""
        val start = (index - count).coerceAtLeast(0)
        return text.substring(start, index)
    }

    companion object {
        fun normalizeLineEndings(input: String): String =
            input.replace("\r\n", "\n").replace("\r", "\n")
    }
}
