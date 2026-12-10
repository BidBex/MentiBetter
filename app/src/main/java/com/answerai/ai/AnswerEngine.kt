package com.answerai.ai

import com.answerai.data.AiAnswer
import com.answerai.data.ParsedQuestion

/**
 * Abstraction over the AI backend. [GeminiAnswerEngine] calls the Gemini REST API directly;
 * a backend-proxied implementation can be dropped in later without touching the pipeline or UI.
 */
interface AnswerEngine {
    /** @throws AiException on failure. */
    suspend fun answer(question: ParsedQuestion, config: AiConfig): AiAnswer

    /** Opens the connection (DNS + TLS) ahead of time so the next answer request is faster. */
    suspend fun warmUp(config: AiConfig) {}

    /** Cheap request that validates key and endpoint. */
    suspend fun checkConnection(config: AiConfig): Result<Unit>

    /** Model ids that support generateContent. */
    suspend fun listModels(config: AiConfig): Result<List<String>>
}
