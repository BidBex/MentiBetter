package com.answerai.ai

/** Everything the engine needs for one request. Kept separate from UI settings so a backend can replace it. */
data class AiConfig(
    val apiKey: String,
    val baseUrl: String,
    val model: String,
    /** "auto" or a language code / name the answer should be written in. */
    val answerLanguage: String = "auto",
)

/** Failures the UI can explain to the user in one short line. */
sealed class AiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class MissingApiKey : AiException("Add your Gemini API key in Settings.")
    class Network(cause: Throwable? = null) : AiException("No connection to Gemini. Check your internet.", cause)
    class Timeout : AiException("Gemini took too long to answer.")
    class RateLimited(val retryAfterMs: Long?) :
        AiException("Rate limit reached. Try again in ${((retryAfterMs ?: 5_000L) / 1000).coerceAtLeast(1)}s.")
    class Unauthorized : AiException("Gemini rejected the API key.")
    class Api(val code: Int, detail: String) : AiException("Gemini error $code: $detail")
    class BadResponse(detail: String) : AiException("Unreadable AI response ($detail).")

    /** Worth an automatic retry. */
    val isTransient: Boolean
        get() = this is Network || this is Timeout || (this is Api && code >= 500)
}
