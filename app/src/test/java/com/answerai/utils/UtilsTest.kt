package com.answerai.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilsTest {
    @Test
    fun `similarity ignores case and punctuation`() {
        assertEquals(1.0, TextSimilarity.ratio("Hello, World!", "hello world"), 0.0)
        assertTrue(TextSimilarity.ratio("capital of Australia", "capital of Austral1a") > 0.9)
        assertTrue(TextSimilarity.ratio("apples", "oranges") < 0.5)
    }

    @Test
    fun `language detection`() {
        assertEquals("en", LanguageDetector.detect("What is the capital of Australia?"))
        assertEquals("es", LanguageDetector.detect("¿Cuál es la capital de Australia?"))
        assertEquals("de", LanguageDetector.detect("Welche Stadt ist die Hauptstadt von Australien?"))
        assertEquals("ru", LanguageDetector.detect("Какая столица Австралии?"))
        assertNull(LanguageDetector.detect("12345"))
    }

    @Test
    fun `frame hash distance`() {
        val a = IntArray(FrameHasher.GRID_W * FrameHasher.GRID_H) { (it * 7) % 255 }
        val same = FrameHasher.fromLuma(a)
        assertEquals(0, FrameHasher.distance(same, FrameHasher.fromLuma(a.copyOf())))

        val inverted = IntArray(a.size) { 255 - a[it] }
        assertTrue(FrameHasher.distance(same, FrameHasher.fromLuma(inverted)) > FrameHasher.CHANGE_THRESHOLD)

        val tweaked = a.copyOf().also { it[5] = 255; it[6] = 0 }
        assertTrue(FrameHasher.distance(same, FrameHasher.fromLuma(tweaked)) <= FrameHasher.CHANGE_THRESHOLD)
    }
}
