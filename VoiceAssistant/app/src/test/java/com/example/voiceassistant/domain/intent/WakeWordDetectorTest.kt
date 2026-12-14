package com.example.voiceassistant.domain.intent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordDetectorTest {

    @Test
    fun `detects English wake word with no trailing command`() {
        val result = WakeWordDetector.detect("Hey Naina")
        assertTrue(result.matched)
        assertEquals("", result.trailingCommand)
    }

    @Test
    fun `detects English wake word with trailing offline command`() {
        val result = WakeWordDetector.detect("Hey Naina, open camera")
        assertTrue(result.matched)
        assertEquals("open camera", result.trailingCommand)
    }

    @Test
    fun `detects Hindi wake word with trailing command`() {
        val result = WakeWordDetector.detect("हे नैना कैमरा खोलो")
        assertTrue(result.matched)
        assertEquals("कैमरा खोलो", result.trailingCommand)
    }

    @Test
    fun `ignores regular commands without wake word`() {
        val result = WakeWordDetector.detect("Open YouTube")
        assertFalse(result.matched)
        assertEquals("", result.trailingCommand)
    }
}
