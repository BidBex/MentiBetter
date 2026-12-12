package com.answerai.ai

import com.answerai.data.AiAnswer
import com.answerai.data.Confidence
import com.answerai.data.ParsedQuestion
import com.answerai.utils.TextSimilarity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** Turns the model's JSON text into an [AiAnswer], reconciling the option letter and answer text. */
object AnswerParser {
    /** How close the model's answer text must be to an option (0..1) to count as that option. */
    private const val OPTION_MATCH_THRESHOLD = 0.7

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(raw: String, question: ParsedQuestion): AiAnswer {
        val obj = extractObject(raw) ?: throw AiException.BadResponse("not JSON")

        fun str(key: String): String = (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        var answer = str("answer")
        var option = str("option").trim().trimEnd('.', ')').uppercase().ifEmpty { null }
        var confidence = Confidence.parse(str("confidence"))
        val explanation = str("explanation")

        if (question.options.isNotEmpty()) {
            val byLabel = option?.let { label -> question.options.firstOrNull { it.label == label } }
            if (byLabel != null) {
                // The letter is authoritative; keep answer text consistent with it.
                answer = byLabel.text
            } else {
                // Letter missing or invalid: match the answer text to an option. OCR and marker
                // stripping make the stored option text drift, so match fuzzily instead of exactly
                // and fall back to the closest option rather than giving up with "uncertain".
                val best = question.options
                    .map { it to TextSimilarity.ratio(it.text, answer) }
                    .maxByOrNull { it.second }
                if (best != null && best.second >= OPTION_MATCH_THRESHOLD) {
                    option = best.first.label
                    answer = best.first.text
                } else {
                    option = null
                    // Keep the model's answer text; only mark uncertain if there is nothing to show.
                    if (answer.isBlank()) confidence = Confidence.UNCERTAIN
                }
            }
        } else {
            option = null
        }

        if (answer.isBlank()) confidence = Confidence.UNCERTAIN
        return AiAnswer(answer, option, confidence, explanation)
    }

    private fun extractObject(raw: String): JsonObject? {
        val trimmed = raw.trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(trimmed.substring(start, end + 1)).jsonObject }.getOrNull()
    }
}
