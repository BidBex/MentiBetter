package com.answerai.ai

import com.answerai.data.AnswerOption
import com.answerai.data.Confidence
import com.answerai.data.ParsedQuestion
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GeminiAnswerEngineTest {
    private lateinit var server: MockWebServer
    private val engine = GeminiAnswerEngine()
    private val question = ParsedQuestion(
        "What is the capital of Australia?",
        listOf(AnswerOption("A", "Sydney"), AnswerOption("B", "Canberra")),
        language = "en",
    )

    private fun config() = AiConfig("test-key", server.url("/v1beta").toString(), "gemini-test")

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun envelope(inner: String): String {
        val escaped = inner.replace("\\", "\\\\").replace("\"", "\\\"")
        return """{"candidates":[{"content":{"parts":[{"text":"$escaped"}]}}]}"""
    }

    @Test
    fun `sends key in header and structured request, parses answer`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                envelope("""{"answer":"Canberra","option":"B","confidence":"high","explanation":"Capital."}"""),
            ),
        )
        val answer = engine.answer(question, config())
        assertEquals("Canberra", answer.answer)
        assertEquals(Confidence.HIGH, answer.confidence)

        val request = server.takeRequest()
        assertEquals("/v1beta/models/gemini-test:generateContent", request.path)
        assertEquals("test-key", request.getHeader("x-goog-api-key"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("responseSchema"))
        assertTrue(body.contains("application/json"))
        assertTrue(body.contains("B. Canberra"))
        assertTrue(!request.path!!.contains("test-key"))
    }

    @Test
    fun `maps 429 to rate limited with retry after`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "7").setBody("""{"error":{"message":"quota"}}"""))
        try {
            engine.answer(question, config())
            fail("expected exception")
        } catch (e: AiException.RateLimited) {
            assertEquals(7000L, e.retryAfterMs)
        }
    }

    @Test
    fun `maps 403 to unauthorized`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"message":"denied"}}"""))
        try {
            engine.answer(question, config())
            fail("expected exception")
        } catch (e: AiException.Unauthorized) {
            // expected
        }
    }

    @Test
    fun `server errors are transient`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"busy"}}"""))
        try {
            engine.answer(question, config())
            fail("expected exception")
        } catch (e: AiException) {
            assertTrue(e.isTransient)
        }
    }

    @Test
    fun `missing key fails before any request`() = runTest {
        try {
            engine.answer(question, config().copy(apiKey = ""))
            fail("expected exception")
        } catch (e: AiException.MissingApiKey) {
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `lists only generateContent gemini models`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"models":[
                    {"name":"models/gemini-a","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/embedding-1","supportedGenerationMethods":["embedContent"]},
                    {"name":"models/gemini-embed","supportedGenerationMethods":["embedContent"]}
                ]}""",
            ),
        )
        assertEquals(listOf("gemini-a"), engine.listModels(config()).getOrThrow())
    }

    @Test
    fun `requests minimal thinking first`() = runTest {
        server.enqueue(MockResponse().setBody(envelope("""{"answer":"Canberra","option":"B","confidence":"high","explanation":""}""")))
        engine.answer(question, config())
        assertTrue(server.takeRequest().body.readUtf8().contains("\"thinkingLevel\":\"minimal\""))
    }

    @Test
    fun `falls back to a supported thinking level and remembers it`() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"thinking_level MINIMAL is not supported"}}"""))
        server.enqueue(MockResponse().setBody(envelope("""{"answer":"Canberra","option":"B","confidence":"high","explanation":""}""")))
        server.enqueue(MockResponse().setBody(envelope("""{"answer":"Canberra","option":"B","confidence":"high","explanation":""}""")))
        assertEquals("B", engine.answer(question, config()).option)
        assertTrue(server.takeRequest().body.readUtf8().contains("minimal"))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"thinkingLevel\":\"low\""))
        engine.answer(question, config())
        assertTrue(server.takeRequest().body.readUtf8().contains("\"thinkingLevel\":\"low\""))
    }
}
