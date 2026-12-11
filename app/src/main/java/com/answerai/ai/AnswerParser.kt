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
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(raw: String, question: ParsedQuestion): AiAnswer {
        val obj = extractObject(raw) ?: throw AiException.BadResponse("not JSON")

        fun str(key: String): String = (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        var answer = str("answer")
        var option = str("option").trim().trimEnd('.', ')').uppercase().ifEmpty { null }
        var confidence = Confidence.parse(str("confidence"))
        val explanation = str("explanation")

        if (question.options.isNotEmpty()) {
            // The answer text is what the model actually means; letters are easy for it to mix up.
            val byText = matchOptionText(answer, question)
            val byLabel = option?.let { label -> question.options.firstOrNull { it.label == label } }
            when {
                byText != null -> {
                    option = byText.label
                    answer = byText.text
                }
                byLabel != null && answer.isBlank() -> {
                    answer = byLabel.text
                }
                else -> {
                    // Not one of the detected options (OCR may have missed some): keep the answer, flag it.
                    option = null
                    if (answer.isNotBlank() && confidence != Confidence.UNCERTAIN) confidence = Confidence.LOW
                }
            }
        } else {
            option = null
        }

        if (answer.isBlank()) confidence = Confidence.UNCERTAIN
        return AiAnswer(answer, option, confidence, explanation)
    }

    /** Exact match after normalization, else the single option that is clearly closest (>= 0.85). */
    private fun matchOptionText(answer: String, question: ParsedQuestion): com.answerai.data.AnswerOption? {
        if (answer.isBlank()) return null
        val normalized = TextSimilarity.normalize(answer)
        question.options.firstOrNull { TextSimilarity.normalize(it.text) == normalized }?.let { return it }
        val scored = question.options.map { it to TextSimilarity.ratio(it.text, answer) }.sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return null
        val second = scored.getOrNull(1)?.second ?: 0.0
        return if (best.second >= 0.85 && best.second - second >= 0.1) best.first else null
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
