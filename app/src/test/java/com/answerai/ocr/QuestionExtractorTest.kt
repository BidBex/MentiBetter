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

class MentimeterLayoutTest {
    private val extractor = QuestionExtractor()

    private fun at(text: String, left: Int, top: Int, right: Int, bottom: Int) = OcrLine(text, Box(left, top, right, bottom))

    /** Mirrors the user's screenshot (720x1600 capture of form.menti.com in Chrome). */
    private val screen = OcrResult(
        listOf(
            at("00:42", 30, 15, 110, 45),
            at("form.menti.com...", 260, 110, 520, 150),
            at("Menti", 260, 185, 500, 240),
            at("How many legs do 2", 105, 515, 590, 570),
            at("*", 630, 510, 650, 530),
            at("horses have?", 105, 580, 420, 635),
            at("O", 145, 755, 185, 795),
            at("2", 215, 760, 235, 790),
            at("O", 145, 905, 185, 945),
            at("4", 215, 910, 235, 940),
            at("O", 145, 1055, 185, 1095),
            at("8", 215, 1060, 235, 1090),
            at("O 10", 145, 1205, 260, 1245),
            at("+", 345, 1400, 375, 1430),
            at("34", 590, 1400, 620, 1430),
        ),
        720, 1600,
    )

    @Test
    fun `reads question and single character options, ignores radios and tab counter`() {
        val result = extractor.extract(screen)
        require(result is Extraction.Found)
        assertEquals("How many legs do 2 horses have?", result.question.question)
        assertEquals(listOf("2", "4", "8", "10"), result.question.options.map { it.text })
        assertTrue(result.question.context.contains("horses have?"))
        // Option positions are kept so the right one can be tapped.
        val eight = result.question.options[2].box!!
        assertTrue(eight.centerY in 1060..1095)
    }

    @Test
    fun `submit button position is detected`() {
        val withSubmit = OcrResult(screen.lines + at("Submit", 290, 1300, 430, 1340), 720, 1600)
        val result = extractor.extract(withSubmit)
        require(result is Extraction.Found)
        assertEquals(1320, result.question.submitBox!!.centerY)
        assertEquals(listOf("2", "4", "8", "10"), result.question.options.map { it.text })
    }

    @Test
    fun `two column grid keeps all options`() {
        val result = extractor.extract(
            OcrResult(
                listOf(
                    at("Which of these is a mammal?", 40, 300, 680, 360),
                    at("Shark", 60, 600, 200, 640),
                    at("Dolphin", 400, 600, 560, 640),
                    at("Trout", 60, 800, 200, 840),
                    at("Eel", 400, 800, 480, 840),
                ),
                720, 1600,
            ),
        )
        require(result is Extraction.Found)
        assertEquals(listOf("Shark", "Dolphin", "Trout", "Eel"), result.question.options.map { it.text })
    }
}
