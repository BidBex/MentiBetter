package com.answerai.data

import com.answerai.utils.TextSimilarity

/** Axis-aligned rectangle in pixel coordinates (independent of android.graphics.Rect so it is unit-testable). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    fun containsCenterOf(other: Box): Boolean =
        other.centerX in left..right && other.centerY in top..bottom
}

/**
 * One answer option found on screen, labelled A, B, C... in reading order. The label is internal
 * (Mentimeter shows no letters). [box] is the option's position in the captured frame.
 */
data class AnswerOption(val label: String, val text: String, val box: Box? = null)

/** Question and options extracted from a screenshot. */
data class ParsedQuestion(
    val question: String,
    val options: List<AnswerOption>,
    /** All recognized screen text, top to bottom. Lets the AI recover options the heuristics missed. */
    val context: String = "",
    val language: String? = null,
    /** Position of a Submit / Send / Vote button in the captured frame, when OCR saw one. */
    val submitBox: Box? = null,
) {
    /** True when both questions are the same, tolerating small OCR jitter. */
    fun isSameAs(other: ParsedQuestion): Boolean {
        if (TextSimilarity.ratio(question, other.question) < SAME_QUESTION_THRESHOLD) return false
        if (options.size != other.options.size) return false
        return options.indices.all {
            TextSimilarity.ratio(options[it].text, other.options[it].text) >= SAME_OPTION_THRESHOLD
        }
    }

    private companion object {
        const val SAME_QUESTION_THRESHOLD = 0.9
        const val SAME_OPTION_THRESHOLD = 0.85
    }
}

enum class Confidence {
    HIGH, MEDIUM, LOW, UNCERTAIN;

    companion object {
        fun parse(value: String?): Confidence = when (value?.trim()?.lowercase()) {
            "high" -> HIGH
            "medium", "med" -> MEDIUM
            "low" -> LOW
            else -> UNCERTAIN
        }
    }
}

/** Parsed model output. */
data class AiAnswer(
    val answer: String,
    /** Option letter (A, B, ...) when the question is multiple choice. */
    val option: String?,
    val confidence: Confidence,
    val explanation: String,
) {
    val isUncertain: Boolean get() = confidence == Confidence.UNCERTAIN || answer.isBlank()
}

data class AnswerResult(
    val question: ParsedQuestion,
    val answer: AiAnswer,
    val processingMs: Long,
    val fromCache: Boolean,
    val captureMs: Long = 0,
    val ocrMs: Long = 0,
    val aiMs: Long = 0,
)
