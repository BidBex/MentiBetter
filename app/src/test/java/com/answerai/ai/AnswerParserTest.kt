package com.answerai.ai

import com.answerai.data.AnswerOption
import com.answerai.data.Confidence
import com.answerai.data.ParsedQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AnswerParserTest {
    private val mc = ParsedQuestion(
        "What is the capital of Australia?",
        listOf(AnswerOption("A", "Sydney"), AnswerOption("B", "Canberra"), AnswerOption("C", "Melbourne")),
    )
    private val open = ParsedQuestion("Who wrote Hamlet?", emptyList())

    @Test
    fun `parses the documented example`() {
        val a = AnswerParser.parse(
            """{"answer":"Canberra","option":"B","confidence":"high","explanation":"Canberra is the capital of Australia."}""",
            mc,
        )
        assertEquals("Canberra", a.answer)
        assertEquals("B", a.option)
        assertEquals(Confidence.HIGH, a.confidence)
        assertEquals("Canberra is the capital of Australia.", a.explanation)
    }

    @Test
    fun `answer text wins over a mismatching letter`() {
        val a = AnswerParser.parse("""{"answer":"Canberra","option":"C","confidence":"high","explanation":""}""", mc)
        assertEquals("Canberra", a.answer)
        assertEquals("B", a.option)
    }

    @Test
    fun `letter is used when the answer text is empty`() {
        val a = AnswerParser.parse("""{"answer":"","option":"c","confidence":"high","explanation":""}""", mc)
        assertEquals("Melbourne", a.answer)
        assertEquals("C", a.option)
    }

    @Test
    fun `close OCR variant of an option is matched`() {
        val a = AnswerParser.parse("""{"answer":"Canbera","option":"A","confidence":"high","explanation":""}""", mc)
        assertEquals("B", a.option)
        assertEquals("Canberra", a.answer)
    }

    @Test
    fun `matches option by text when letter is missing`() {
        val a = AnswerParser.parse("""{"answer":"melbourne","option":"","confidence":"low","explanation":""}""", mc)
        assertEquals("C", a.option)
    }

    @Test
    fun `answer that is not a detected option is kept with low confidence`() {
        val a = AnswerParser.parse("""{"answer":"Perth","option":"","confidence":"high","explanation":""}""", mc)
        assertEquals("Perth", a.answer)
        assertNull(a.option)
        assertEquals(Confidence.LOW, a.confidence)
    }

    @Test
    fun `empty answer is uncertain`() {
        val a = AnswerParser.parse("""{"answer":"","option":"","confidence":"high","explanation":"unclear"}""", open)
        assertTrue(a.isUncertain)
    }

    @Test
    fun `tolerates code fences and surrounding text`() {
        val a = AnswerParser.parse("```json\n{\"answer\":\"Shakespeare\",\"option\":\"\",\"confidence\":\"high\",\"explanation\":\"\"}\n```", open)
        assertEquals("Shakespeare", a.answer)
        assertNull(a.option)
    }

    @Test
    fun `non json is rejected`() {
        try {
            AnswerParser.parse("I think it is Canberra", mc)
            fail("expected exception")
        } catch (e: AiException.BadResponse) {
            // expected
        }
    }
}
