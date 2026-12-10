package com.answerai.ocr

import com.answerai.data.Box
import com.answerai.ocr.Extraction.Found
import com.answerai.ocr.Extraction.NotFound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionExtractorTest {
    private val extractor = QuestionExtractor()
    private val w = 720
    private val h = 1600

    private fun line(text: String, top: Int, height: Int = 40, left: Int = 40) =
        OcrLine(text, Box(left, top, left + text.length * 14, top + height))

    private fun ocr(vararg lines: OcrLine) = OcrResult(lines.toList(), w, h)

    @Test
    fun `extracts large question and option cards, ignoring chrome`() {
        val result = extractor.extract(
            ocr(
                line("12:45", 10, 24),
                line("menti.com", 90, 30),
                line("What is the capital", 300, 70),
                line("of Australia?", 380, 70),
                line("Sydney", 600),
                line("Canberra", 720),
                line("Melbourne", 840),
                line("Submit", 1400, 50),
            ),
        )
        require(result is Found)
        assertEquals("What is the capital of Australia?", result.question.question)
        assertEquals(listOf("Sydney", "Canberra", "Melbourne"), result.question.options.map { it.text })
        assertEquals(listOf("A", "B", "C"), result.question.options.map { it.label })
    }

    @Test
    fun `strips option markers`() {
        val result = extractor.extract(
            ocr(
                line("Which planet is known as the Red Planet?", 300, 60),
                line("A. Venus", 500),
                line("B) Mars", 620),
                line("(C) Jupiter", 740),
            ),
        )
        require(result is Found)
        assertEquals(listOf("Venus", "Mars", "Jupiter"), result.question.options.map { it.text })
    }

    @Test
    fun `question without options is still found`() {
        val result = extractor.extract(ocr(line("Who wrote Hamlet?", 300, 60)))
        require(result is Found)
        assertTrue(result.question.options.isEmpty())
        assertEquals("Who wrote Hamlet?", result.question.question)
    }

    @Test
    fun `text inside overlay area is ignored`() {
        val overlay = Box(0, 1000, 700, 1500)
        val result = extractor.extract(
            ocr(
                line("What is 2 + 2 equal to?", 300, 60),
                line("Four", 500),
                line("AI Answer: Four", 1100),
            ),
            ignore = overlay,
        )
        require(result is Found)
        assertEquals(listOf("Four"), result.question.options.map { it.text })
    }

    @Test
    fun `empty or interface only screens are not questions`() {
        assertTrue(extractor.extract(ocr()) is NotFound)
        assertTrue(extractor.extract(ocr(line("Submit", 800), line("Next", 900))) is NotFound)
    }

    @Test
    fun `very short text is incomplete`() {
        assertTrue(extractor.extract(ocr(line("Hi", 300, 60))) is NotFound)
    }

    @Test
    fun `status bar text is dropped`() {
        val result = extractor.extract(
            ocr(line("Battery saver is on", 10, 30), line("Which gas do plants absorb?", 300, 60), line("Oxygen", 500), line("Carbon dioxide", 620)),
        )
        require(result is Found)
        assertEquals("Which gas do plants absorb?", result.question.question)
    }
}
