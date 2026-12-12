package com.answerai.ai

import com.answerai.data.AnswerOption
import com.answerai.data.Confidence
import com.answerai.data.ParsedQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `option letter wins over mismatching text`() {
        val a = AnswerParser.parse("""{"answer":"Sydney","option":"b","confidence":"medium","explanation":""}""", mc)
        assertEquals("Canberra", a.answer)
        assertEquals("B", a.option)
    }

    @Test
    fun `matches option by text when letter is missing`() {
        val a = AnswerParser.parse("""{"answer":"melbourne","option":"","confidence":"low","explanation":""}""", mc)
        assertEquals("C", a.option)
    }

    @Test
    fun `off answer with no matching option keeps the model text instead of giving up`() {
        // "Perth" is not one of the options and is not close to any, so there is no option letter,
        // but we keep the model's answer rather than forcing "uncertain".
        val a = AnswerParser.parse("""{"answer":"Perth","option":"","confidence":"high","explanation":""}""", mc)
        assertNull(a.option)
        assertEquals("Perth", a.answer)
        assertFalse(a.isUncertain)
    }

    @Test
    fun `fuzzy matches option text despite OCR jitter`() {
        // Option text stored as "Canberra"; model answers a slightly different form.
        val a = AnswerParser.parse("""{"answer":"Canberra ","option":"","confidence":"high","explanation":""}""", mc)
        assertEquals("B", a.option)
        assertEquals("Canberra", a.answer)
        assertFalse(a.isUncertain)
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
