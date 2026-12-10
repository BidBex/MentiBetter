package com.answerai.ai

import com.answerai.data.AiAnswer
import com.answerai.data.ParsedQuestion
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Gemini REST client (generateContent with JSON-schema constrained output).
 *
 * The base URL is configurable, so the same class can talk to a backend proxy that mirrors the
 * Gemini REST surface. The API key is sent in the `x-goog-api-key` header, never in the URL.
 */
class GeminiAnswerEngine(
    client: OkHttpClient = defaultClient(),
) : AnswerEngine {

    private val client = client.newBuilder()
        .callTimeout(REQUEST_TIMEOUT_S, TimeUnit.SECONDS)
        .build()

    /** Thinking level that the model accepted last time (null = send no thinking config). */
    private val thinkingByModel = java.util.concurrent.ConcurrentHashMap<String, String>()

    override suspend fun answer(question: ParsedQuestion, config: AiConfig): AiAnswer {
        if (config.apiKey.isBlank()) throw AiException.MissingApiKey()
        val model = modelPath(config.model)
        val known = thinkingByModel[model]
        val levels = if (known != null) listOf(known) else THINKING_LEVELS
        var lastError: AiException? = null
        for (level in levels) {
            try {
                val answer = send(question, config, model, level.ifEmpty { null })
                thinkingByModel[model] = level
                return answer
            } catch (e: AiException.Api) {
                // Model does not accept this thinking level: try the next lighter option.
                if (e.code == 400 && e.message?.contains("think", ignoreCase = true) == true) {
                    lastError = e
                    continue
                }
                throw e
            }
        }
        throw lastError ?: AiException.BadResponse("no usable configuration")
    }

    private suspend fun send(question: ParsedQuestion, config: AiConfig, model: String, thinkingLevel: String?): AiAnswer {
        val body = buildRequestBody(question, config, thinkingLevel)
        val request = Request.Builder()
            .url("${config.baseUrl.trimEnd('/')}/models/$model:generateContent")
            .header("x-goog-api-key", config.apiKey)
            .post(body.toRequestBody(JSON_MEDIA))
            .build()
        val text = execute(request) { responseBody -> extractText(responseBody) }
        return AnswerParser.parse(text, question)
    }

    override suspend fun warmUp(config: AiConfig) {
        if (config.apiKey.isBlank()) return
        runCatchingAi {
            val request = Request.Builder()
                .url("${config.baseUrl.trimEnd('/')}/models?pageSize=1")
                .header("x-goog-api-key", config.apiKey)
                .get()
                .build()
            execute(request) { }
        }
    }

    override suspend fun checkConnection(config: AiConfig): Result<Unit> = runCatchingAi {
        if (config.apiKey.isBlank()) throw AiException.MissingApiKey()
        val request = Request.Builder()
            .url("${config.baseUrl.trimEnd('/')}/models?pageSize=1")
            .header("x-goog-api-key", config.apiKey)
            .get()
            .build()
        execute(request) { }
    }

    override suspend fun listModels(config: AiConfig): Result<List<String>> = runCatchingAi {
        if (config.apiKey.isBlank()) throw AiException.MissingApiKey()
        val models = mutableListOf<String>()
        var pageToken: String? = null
        var pages = 0
        do {
            val url = "${config.baseUrl.trimEnd('/')}/models?pageSize=100" +
                (pageToken?.let { "&pageToken=$it" } ?: "")
            val request = Request.Builder().url(url).header("x-goog-api-key", config.apiKey).get().build()
            pageToken = execute(request) { body ->
                val root = JSON.parseToJsonElement(body).jsonObject
                (root["models"] as? JsonArray)?.forEach { element ->
                    val model = element.jsonObject
                    val methods = (model["supportedGenerationMethods"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    val name = (model["name"] as? JsonPrimitive)?.contentOrNull
                    if (name != null && (methods == null || "generateContent" in methods)) {
                        models += name.removePrefix("models/")
                    }
                }
                (root["nextPageToken"] as? JsonPrimitive)?.contentOrNull
            }
            pages++
        } while (pageToken != null && pages < 5)
        models.filter { it.startsWith("gemini") }.sorted()
    }

    // ---- internals ----

    private fun modelPath(model: String): String = model.trim().removePrefix("models/")

    internal fun buildRequestBody(question: ParsedQuestion, config: AiConfig, thinkingLevel: String? = "minimal"): String {
        val root = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { add(buildJsonObject { put("text", PromptBuilder.SYSTEM_INSTRUCTION) }) }
            }
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put("text", PromptBuilder.buildUserPrompt(question, config.answerLanguage))
                        })
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("temperature", 0)
                put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                put("responseMimeType", "application/json")
                put("responseSchema", responseSchema())
                if (thinkingLevel != null) {
                    putJsonObject("thinkingConfig") { put("thinkingLevel", thinkingLevel) }
                }
            }
        }
        return root.toString()
    }

    private fun responseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("answer") { put("type", "STRING") }
            putJsonObject("option") { put("type", "STRING") }
            putJsonObject("confidence") {
                put("type", "STRING")
                put("enum", buildJsonArray {
                    listOf("high", "medium", "low", "uncertain").forEach { add(JsonPrimitive(it)) }
                })
            }
            putJsonObject("explanation") { put("type", "STRING") }
        }
        put("required", buildJsonArray {
            listOf("answer", "option", "confidence", "explanation").forEach { add(JsonPrimitive(it)) }
        })
        put("propertyOrdering", buildJsonArray {
            listOf("answer", "option", "confidence", "explanation").forEach { add(JsonPrimitive(it)) }
        })
    }

    private fun extractText(responseBody: String): String {
        val root = try {
            JSON.parseToJsonElement(responseBody).jsonObject
        } catch (e: Exception) {
            throw AiException.BadResponse("invalid envelope")
        }
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
        if (candidate == null) {
            val block = ((root["promptFeedback"] as? JsonObject)?.get("blockReason") as? JsonPrimitive)?.contentOrNull
            throw AiException.BadResponse(if (block != null) "blocked: $block" else "no candidates")
        }
        val parts = (candidate["content"] as? JsonObject)?.get("parts") as? JsonArray
        val text = parts?.mapNotNull { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull }
            ?.joinToString("")
        if (text.isNullOrBlank()) throw AiException.BadResponse("empty")
        return text
    }

    private suspend fun <T> execute(request: Request, handle: (String) -> T): T {
        val response = try {
            client.newCall(request).await()
        } catch (e: SocketTimeoutException) {
            throw AiException.Timeout()
        } catch (e: IOException) {
            if (e.message?.contains("timeout", ignoreCase = true) == true) throw AiException.Timeout()
            throw AiException.Network(e)
        }
        response.use {
            val text = try {
                it.body.string()
            } catch (e: IOException) {
                throw AiException.Network(e)
            }
            if (it.isSuccessful) return handle(text)
            throw mapError(it.code, it.header("Retry-After"), text)
        }
    }

    private fun mapError(code: Int, retryAfterHeader: String?, body: String): AiException {
        val message = runCatching {
            ((JSON.parseToJsonElement(body).jsonObject["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
        }.getOrNull()
        return when (code) {
            429 -> AiException.RateLimited(retryAfterHeader?.toLongOrNull()?.times(1000))
            401, 403 -> AiException.Unauthorized()
            400 -> if (message?.contains("API key", ignoreCase = true) == true) AiException.Unauthorized()
            else AiException.Api(code, (message ?: "bad request").take(120))
            else -> AiException.Api(code, (message ?: "request failed").take(120))
        }
    }

    private inline fun <T> runCatchingAi(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val JSON = Json { ignoreUnknownKeys = true }
        private const val REQUEST_TIMEOUT_S = 12L
        private const val MAX_OUTPUT_TOKENS = 1024

        /** Fastest first. "" means: send no thinking config and use the model default. */
        private val THINKING_LEVELS = listOf("minimal", "low", "")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response)
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
