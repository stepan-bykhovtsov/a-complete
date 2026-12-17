package dev.bykhovtsov.acomplete

import dev.bykhovtsov.acomplete.stealth.StealthBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StealthBufferTest {

    @Test
    fun testEmptyBuffer() {
        val buffer = StealthBuffer("")
        assertEquals(0, buffer.length)
        assertEquals(0, buffer.index)
        assertEquals(0, buffer.remainingCount)
        assertTrue(buffer.isExhausted)
        assertFalse(buffer.hasRemaining)
        assertNull(buffer.peekNext())
        assertNull(buffer.consumeNext())
        assertEquals("", buffer.consumeRemaining())
        assertEquals(0, buffer.stepBack(1))
        assertEquals("", buffer.alreadyTypedSuffix(1))
    }

    @Test
    fun testLineEndingNormalization() {
        val buffer = StealthBuffer("a\r\nb\rc\n")
        assertEquals("a\nb\nc\n", buffer.text)
        assertEquals(6, buffer.length)
    }

    @Test
    fun testSequentialConsumptionIncludingWhitespaceAndNewlines() {
        val buffer = StealthBuffer("\n\t  x")
        assertEquals(5, buffer.length)
        assertTrue(buffer.hasRemaining)
        assertFalse(buffer.isExhausted)

        assertEquals('\n', buffer.peekNext())
        assertEquals('\n', buffer.consumeNext())
        assertEquals(1, buffer.index)
        assertEquals(4, buffer.remainingCount)

        assertEquals('\t', buffer.consumeNext())
        assertEquals(' ', buffer.consumeNext())
        assertEquals(' ', buffer.consumeNext())
        assertEquals('x', buffer.consumeNext())

        assertTrue(buffer.isExhausted)
        assertFalse(buffer.hasRemaining)
        assertEquals(0, buffer.remainingCount)
        assertNull(buffer.peekNext())
        assertNull(buffer.consumeNext())
    }

    @Test
    fun testConsumeRemaining() {
        val buffer = StealthBuffer("abcdef")
        assertEquals('a', buffer.consumeNext())
        assertEquals('b', buffer.consumeNext())
        assertEquals("cdef", buffer.consumeRemaining())
        assertTrue(buffer.isExhausted)
        assertEquals(0, buffer.remainingCount)
        assertEquals("", buffer.consumeRemaining())
    }

    @Test
    fun testStepBackAndAlreadyTypedSuffix() {
        val buffer = StealthBuffer("hello")
        assertEquals(0, buffer.stepBack(0))
        assertEquals(0, buffer.stepBack(-2))
        assertEquals("", buffer.alreadyTypedSuffix(0))
        assertEquals("", buffer.alreadyTypedSuffix(-1))

        assertEquals('h', buffer.consumeNext())
        assertEquals('e', buffer.consumeNext())
        assertEquals('l', buffer.consumeNext())

        assertEquals("el", buffer.alreadyTypedSuffix(2))
        assertEquals("hel", buffer.alreadyTypedSuffix(10))

        assertEquals(1, buffer.stepBack(1))
        assertEquals(2, buffer.index)
        assertEquals('l', buffer.peekNext())

        assertEquals(2, buffer.stepBack(5))
        assertEquals(0, buffer.index)
        assertEquals('h', buffer.peekNext())
        assertEquals(0, buffer.stepBack(1))
    }
}
