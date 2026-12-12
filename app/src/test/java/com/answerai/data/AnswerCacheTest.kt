package com.answerai.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerCacheTest {
    private fun q(text: String, vararg options: String) =
        ParsedQuestion(text, options.mapIndexed { i, o -> AnswerOption(('A' + i).toString(), o) })

    private fun a(text: String) = AiAnswer(text, null, Confidence.HIGH, "")

    @Test
    fun `hit despite small OCR differences`() {
        val cache = AnswerCache()
        cache.put(q("What is the capital of Australia?", "Sydney", "Canberra"), a("Canberra"))
        assertNotNull(cache.get(q("What is the capital of Australla?", "Sydney", "Canberra")))
    }

    @Test
    fun `different question misses`() {
        val cache = AnswerCache()
        cache.put(q("What is the capital of Australia?", "Sydney", "Canberra"), a("Canberra"))
        assertNull(cache.get(q("What is the capital of France?", "Paris", "Lyon")))
        assertNull(cache.get(q("What is the capital of Australia?", "Sydney", "Canberra", "Perth")))
    }

    @Test
    fun `uncertain answers are cached so the same question is not re-asked`() {
        val cache = AnswerCache()
        cache.put(q("Who wrote this obscure line?"), AiAnswer("", null, Confidence.UNCERTAIN, ""))
        assertEquals(1, cache.size)
        assertNotNull(cache.get(q("Who wrote this obscure line?")))
    }

    @Test
    fun `invalidate removes an entry so it is asked again`() {
        val cache = AnswerCache()
        cache.put(q("What is the capital of Australia?", "Sydney", "Canberra"), a("Canberra"))
        cache.invalidate(q("What is the capital of Australia?", "Sydney", "Canberra"))
        assertNull(cache.get(q("What is the capital of Australia?", "Sydney", "Canberra")))
    }

    @Test
    fun `evicts least recently used`() {
        val cache = AnswerCache(capacity = 2)
        cache.put(q("First question about whales here"), a("1"))
        cache.put(q("Second query concerning planets"), a("2"))
        cache.get(q("First question about whales here")) // touch first
        cache.put(q("Third inquiry regarding volcanoes"), a("3"))
        assertNotNull(cache.get(q("First question about whales here")))
        assertNull(cache.get(q("Second query concerning planets")))
    }
}
