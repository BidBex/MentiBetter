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

    private fun sample(luma: IntArray, masked: BooleanArray = BooleanArray(luma.size)) = FrameSample(luma, masked)

    @Test
    fun `frame sample distance`() {
        val size = FrameHasher.GRID_W * FrameHasher.GRID_H
        val a = IntArray(size) { (it * 37) % 255 }
        assertEquals(0, sample(a).distanceTo(sample(a.copyOf())))

        val inverted = IntArray(size) { 255 - a[it] }
        assertTrue(sample(a).distanceTo(sample(inverted)) > FrameHasher.CHANGE_THRESHOLD)

        val tweaked = a.copyOf().also { it[100] = 255; it[101] = 0 }
        assertTrue(sample(a).distanceTo(sample(tweaked)) <= FrameHasher.CHANGE_THRESHOLD)
    }

    @Test
    fun `masked cells in either sample are ignored`() {
        val size = FrameHasher.GRID_W * FrameHasher.GRID_H
        val a = IntArray(size) { (it * 37) % 255 }
        val inverted = IntArray(size) { 255 - a[it] }
        val allMasked = BooleanArray(size) { true }
        assertEquals(0, sample(a).distanceTo(sample(inverted, allMasked)))
    }

    @Test
    fun `mask covers status bar row and overlay box`() {
        val mask = FrameHasher.mask(330, 320, com.answerai.data.Box(0, 160, 330, 320))
        assertTrue(mask[0])
        assertTrue(!mask[FrameHasher.GRID_W * 5 + 3])
        assertTrue(mask[FrameHasher.GRID_W * 20 + 3])
    }
}
