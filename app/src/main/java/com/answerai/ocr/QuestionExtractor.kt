package com.answerai.ocr

import com.answerai.data.AnswerOption
import com.answerai.data.Box
import com.answerai.data.ParsedQuestion
import com.answerai.utils.LanguageDetector
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

sealed interface Extraction {
    data class Found(val question: ParsedQuestion) : Extraction
    data class NotFound(val reason: String) : Extraction
}

/**
 * Heuristic question/option extraction from OCR lines. Pure Kotlin, no Android dependencies.
 *
 * Strategy:
 *  1. Drop status-bar text, our own overlay, and common UI chrome (buttons, URLs, ads, clocks).
 *  2. Group lines into visual blocks (small vertical gaps and similar text height).
 *  3. The question is the block with the largest text, preferring blocks that end with "?".
 *  4. Blocks below the question are the options; blocks above are context.
 */
class QuestionExtractor {

    private data class Block(val lines: List<OcrLine>) {
        val text: String = lines.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
        val top: Int = lines.minOf { it.box.top }
        val bottom: Int = lines.maxOf { it.box.bottom }
        val avgLineHeight: Double = lines.map { it.box.height }.average()
    }

    fun extract(ocr: OcrResult, ignore: Box? = null): Extraction {
        if (ocr.lines.isEmpty()) return Extraction.NotFound("No text on screen")

        val statusBarBottom = (ocr.height * STATUS_BAR_FRACTION).toInt()
        val lines = ocr.lines
            .filter { it.box.centerY > statusBarBottom }
            .filter { ignore == null || !ignore.containsCenterOf(it.box) }
            .filterNot { isNoise(it.text) }
            .sortedBy { it.box.top }
        if (lines.isEmpty()) return Extraction.NotFound("Only interface text found")

        val blocks = groupIntoBlocks(lines).filter { it.text.any(Char::isLetterOrDigit) }
        if (blocks.isEmpty()) return Extraction.NotFound("No readable text")

        val questionBlock = pickQuestion(blocks, ocr.height)
            ?: return Extraction.NotFound("No question found")
        val questionText = questionBlock.text
        val looksLikeQuestion = questionText.trimEnd().endsWith("?") || questionText.trimEnd().endsWith("？")
        // Open-ended questions often have only the question and an empty input field, so accept a
        // shorter question when it clearly reads as one (ends with a question mark).
        val minLetters = if (looksLikeQuestion) MIN_OPEN_QUESTION_LETTERS else MIN_QUESTION_LETTERS
        if (questionText.count { it.isLetter() } < minLetters) {
            return Extraction.NotFound("Question looks incomplete")
        }

        val options = blocks
            .filter { it !== questionBlock && it.top >= questionBlock.bottom - questionBlock.avgLineHeight / 2 }
            .map { stripMarker(it.text) }
            .filter { it.isNotBlank() && it.length <= MAX_OPTION_CHARS }
            .distinct()
            .take(MAX_OPTIONS)
            .mapIndexed { i, text -> AnswerOption(('A' + i).toString(), text) }

        val context = blocks
            .filter { it !== questionBlock && it.bottom <= questionBlock.top + questionBlock.avgLineHeight / 2 }
            .joinToString(" | ") { it.text }
            .take(MAX_CONTEXT_CHARS)

        val language = LanguageDetector.detect(questionText + " " + options.joinToString(" ") { it.text })
        return Extraction.Found(ParsedQuestion(questionText, options, context, language))
    }

    private fun groupIntoBlocks(lines: List<OcrLine>): List<Block> {
        val blocks = mutableListOf<MutableList<OcrLine>>()
        for (line in lines) {
            val current = blocks.lastOrNull()
            val prev = current?.last()
            if (prev != null && belongsTogether(prev, line)) current.add(line) else blocks.add(mutableListOf(line))
        }
        return blocks.map { Block(it) }
    }

    private fun belongsTogether(prev: OcrLine, line: OcrLine): Boolean {
        val gap = line.box.top - prev.box.bottom
        val h = max(prev.box.height, line.box.height).coerceAtLeast(1)
        val ratio = prev.box.height.toDouble().coerceAtLeast(1.0) / line.box.height.coerceAtLeast(1)
        val similarSize = ratio in (1 / SIZE_RATIO)..SIZE_RATIO
        // Lines side by side (same row) are separate widgets, not a wrapped paragraph.
        val sameRow = min(prev.box.bottom, line.box.bottom) - max(prev.box.top, line.box.top) > h / 2
        return !sameRow && gap <= h * MAX_GAP_FACTOR && similarSize
    }

    private fun pickQuestion(blocks: List<Block>, screenHeight: Int): Block? {
        val candidates = blocks.filter { it.text.count(Char::isLetter) >= MIN_QUESTION_LETTERS }
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { block ->
            var score = block.avgLineHeight * sqrt(min(block.text.length, 140).toDouble())
            if (block.text.trimEnd().endsWith("?") || block.text.trimEnd().endsWith("？")) score *= 1.6
            // Questions sit in the upper part of the screen.
            if (block.top < screenHeight * 0.6) score *= 1.15
            score
        }
    }

    private fun stripMarker(text: String): String =
        text.replace(MARKER, "").trim()

    private fun isNoise(text: String): Boolean {
        val t = text.trim()
        if (t.length <= 1) return true
        if (NOISE_EXACT.contains(t.lowercase().trimEnd('.', '!'))) return true
        return NOISE_PATTERNS.any { it.containsMatchIn(t) }
    }

    private companion object {
        const val STATUS_BAR_FRACTION = 0.04
        const val MIN_QUESTION_LETTERS = 6
        const val MIN_OPEN_QUESTION_LETTERS = 3
        const val MAX_OPTIONS = 10
        const val MAX_OPTION_CHARS = 250
        const val MAX_CONTEXT_CHARS = 200
        const val SIZE_RATIO = 1.5
        const val MAX_GAP_FACTOR = 0.8

        val MARKER = Regex("^[\\(\\[]?([A-Za-z]|\\d{1,2})[\\)\\]\\.:]\\s+")

        val NOISE_EXACT = setOf(
            "submit", "next", "vote", "back", "skip", "send", "continue", "ok", "cancel", "close", "menu",
            "share", "done", "start", "join", "reply", "ad", "ads", "advertisement", "sponsored", "install",
            "open", "learn more", "sign in", "log in", "login", "powered by mentimeter", "mentimeter",
            "menti", "menti.com", "results", "leaderboard", "submit vote", "next question", "answer",
            "your answer", "waiting", "skip ad",
        )

        val NOISE_PATTERNS = listOf(
            Regex("https?://", RegexOption.IGNORE_CASE),
            Regex("\\bwww\\.", RegexOption.IGNORE_CASE),
            Regex("\\b[\\w-]+\\.(com|org|net|io|app)\\b", RegexOption.IGNORE_CASE),
            Regex("^\\d{1,2}[:.]\\d{2}(\\s?[AaPp][Mm])?$"), // clock
            Regex("^\\d{1,3}\\s?%$"), // battery / progress
            Regex("^\\d+\\s?(/|of)\\s?\\d+$"), // 3/10
            Regex("\\b(enter|use) (the )?code\\b", RegexOption.IGNORE_CASE),
            Regex("^go to\\b", RegexOption.IGNORE_CASE),
        )
    }
}
