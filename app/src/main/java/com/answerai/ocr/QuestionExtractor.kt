package com.answerai.ocr

import com.answerai.data.AnswerOption
import com.answerai.data.Box
import com.answerai.data.ParsedQuestion
import com.answerai.utils.LanguageDetector
import kotlin.math.abs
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
 *  1. Drop status bar / navigation bar text, our own overlay and common UI chrome.
 *  2. Merge pieces on the same row (e.g. a radio circle read as "O" and the option "2").
 *  3. Group rows into visual blocks (small vertical gap, similar text size, horizontal overlap).
 *  4. The question is the block with the largest text, preferring text ending in "?".
 *  5. Options are the blocks below it that line up with at least one other block
 *     (same left edge). This drops stray text like a browser's tab counter.
 */
class QuestionExtractor {

    private data class Row(val text: String, val box: Box)

    private class Block(val rows: List<Row>) {
        val text: String = rows.joinToString(" ") { it.text }.replace(WHITESPACE, " ").trim()
        val top: Int = rows.minOf { it.box.top }
        val bottom: Int = rows.maxOf { it.box.bottom }
        val left: Int = rows.minOf { it.box.left }
        val avgLineHeight: Double = rows.map { it.box.height }.average()
        val box: Box = Box(left, top, rows.maxOf { it.box.right }, bottom)
    }

    fun extract(ocr: OcrResult, ignore: Box? = null): Extraction {
        if (ocr.lines.isEmpty()) return Extraction.NotFound("No text on screen")

        val submitBox = ocr.lines
            .filter { ignore == null || !ignore.containsCenterOf(it.box) }
            .lastOrNull { it.text.trim().lowercase().trimEnd('.', '!') in SUBMIT_WORDS }
            ?.box

        val topLimit = (ocr.height * STATUS_BAR_FRACTION).toInt()
        val bottomLimit = (ocr.height * (1 - NAV_BAR_FRACTION)).toInt()
        val lines = ocr.lines
            .filter { it.box.centerY in (topLimit + 1) until bottomLimit }
            .filter { ignore == null || !ignore.containsCenterOf(it.box) }
            .filterNot { isNoise(it.text) }

        val rows = mergeRows(lines)
            .map { it.copy(text = it.text.replace(LEADING_SYMBOLS, "").trim()) }
            .filter { row -> row.text.any(Char::isLetterOrDigit) && row.text !in RADIO_GLYPHS }
            .sortedBy { it.box.top }
        if (rows.isEmpty()) return Extraction.NotFound("Only interface text found")

        val blocks = groupIntoBlocks(rows)
        val questionBlock = pickQuestion(blocks, ocr.height)
            ?: return Extraction.NotFound("No question found")
        val questionText = questionBlock.text

        val below = blocks.filter {
            it !== questionBlock && it.top >= questionBlock.bottom - questionBlock.avgLineHeight / 2 &&
                it.text.length <= MAX_OPTION_CHARS
        }
        val options = alignedOptions(below, ocr.width)
            .map { stripMarker(it.text) to it.box }
            .filter { it.first.isNotBlank() }
            .distinctBy { it.first }
            .take(MAX_OPTIONS)
            .mapIndexed { i, (text, box) -> AnswerOption(('A' + i).toString(), text, box) }

        val screenText = rows.joinToString("\n") { it.text }.take(MAX_SCREEN_TEXT_CHARS)
        val language = LanguageDetector.detect(questionText + " " + options.joinToString(" ") { it.text })
        return Extraction.Found(ParsedQuestion(questionText, options, screenText, language, submitBox))
    }

    /** Joins OCR lines that sit on the same row and are close together horizontally. */
    private fun mergeRows(lines: List<OcrLine>): List<Row> {
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (line in lines.sortedBy { it.box.left }) {
            val target = rows.firstOrNull { row -> row.any { sameRowAndClose(it, line) } }
            if (target != null) target.add(line) else rows.add(mutableListOf(line))
        }
        return rows.map { parts ->
            val sorted = parts.sortedBy { it.box.left }
            Row(
                text = sorted.joinToString(" ") { it.text },
                box = Box(
                    sorted.minOf { it.box.left }, sorted.minOf { it.box.top },
                    sorted.maxOf { it.box.right }, sorted.maxOf { it.box.bottom },
                ),
            )
        }
    }

    private fun sameRowAndClose(a: OcrLine, b: OcrLine): Boolean {
        val h = max(a.box.height, b.box.height).coerceAtLeast(1)
        val minH = min(a.box.height, b.box.height).coerceAtLeast(1)
        val verticalOverlap = min(a.box.bottom, b.box.bottom) - max(a.box.top, b.box.top)
        if (verticalOverlap < minH / 2) return false
        val gap = max(a.box.left, b.box.left) - min(a.box.right, b.box.right)
        return gap <= h * ROW_MERGE_GAP_FACTOR
    }

    private fun groupIntoBlocks(rows: List<Row>): List<Block> {
        val blocks = mutableListOf<MutableList<Row>>()
        for (row in rows) {
            val current = blocks.lastOrNull()
            val prev = current?.last()
            if (prev != null && belongsTogether(prev, row)) current.add(row) else blocks.add(mutableListOf(row))
        }
        return blocks.map { Block(it) }
    }

    private fun belongsTogether(prev: Row, row: Row): Boolean {
        val gap = row.box.top - prev.box.bottom
        val h = max(prev.box.height, row.box.height).coerceAtLeast(1)
        val ratio = prev.box.height.toDouble().coerceAtLeast(1.0) / row.box.height.coerceAtLeast(1)
        val similarSize = ratio in (1 / SIZE_RATIO)..SIZE_RATIO
        val sameRow = min(prev.box.bottom, row.box.bottom) - max(prev.box.top, row.box.top) > h / 2
        val horizontalOverlap = min(prev.box.right, row.box.right) - max(prev.box.left, row.box.left) > 0
        return !sameRow && horizontalOverlap && gap <= h * MAX_GAP_FACTOR && similarSize
    }

    private fun pickQuestion(blocks: List<Block>, screenHeight: Int): Block? {
        val candidates = blocks.filter { it.text.count(Char::isLetter) >= MIN_QUESTION_LETTERS }
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { block ->
            var score = block.avgLineHeight * sqrt(min(block.text.length, 140).toDouble())
            val end = block.text.trimEnd()
            if (end.endsWith("?") || end.endsWith("？")) score *= 1.6
            if (block.top < screenHeight * 0.6) score *= 1.15
            score
        }
    }

    /** Keeps blocks that share a left edge with another block (option lists and grids are aligned). */
    private fun alignedOptions(blocks: List<Block>, width: Int): List<Block> {
        if (blocks.size <= 1) return blocks
        val tolerance = width * ALIGN_TOLERANCE
        val aligned = blocks.filter { b -> blocks.count { abs(it.left - b.left) <= tolerance } >= 2 }
        return (aligned.ifEmpty { blocks }).sortedWith(compareBy({ it.top }, { it.left }))
    }

    private fun stripMarker(text: String): String =
        text.replace(RADIO_PREFIX, "").replace(MARKER, "").trim()

    private fun isNoise(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        if (t.length == 1 && !t[0].isLetterOrDigit()) return true
        if (NOISE_EXACT.contains(t.lowercase().trimEnd('.', '!'))) return true
        return NOISE_PATTERNS.any { it.containsMatchIn(t) }
    }

    private companion object {
        const val STATUS_BAR_FRACTION = 0.04
        const val NAV_BAR_FRACTION = 0.03
        const val MIN_QUESTION_LETTERS = 6
        const val MAX_OPTIONS = 10
        const val MAX_OPTION_CHARS = 250
        const val MAX_SCREEN_TEXT_CHARS = 1200
        const val SIZE_RATIO = 1.5
        const val MAX_GAP_FACTOR = 0.8
        const val ROW_MERGE_GAP_FACTOR = 2.5
        const val ALIGN_TOLERANCE = 0.06

        val WHITESPACE = Regex("\\s+")
        val LEADING_SYMBOLS = Regex("^[^\\p{L}\\p{N}(\\[]+")
        val MARKER = Regex("^[\\(\\[]?([A-Za-z]|\\d{1,2})[\\)\\]\\.:]\\s+")
        /** Radio buttons / checkboxes that OCR reads as a letter in front of the option text. */
        val RADIO_PREFIX = Regex("^[oO○◯●◉□☐]\\s+(?=\\S)")
        val RADIO_GLYPHS = setOf("o", "O", "○", "◯", "●", "◉", "□", "☐")

        /** Submit buttons in common quiz UI languages. */
        val SUBMIT_WORDS = setOf(
            "submit", "send", "vote", "submit vote", "submit answer", "enviar", "votar", "envoyer", "voter",
            "valider", "absenden", "senden", "abstimmen", "invia", "vota", "verzenden", "stemmen", "versturen",
            "wyślij", "głosuj", "gönder", "oy ver", "отправить", "submeter",
        )

        val NOISE_EXACT = setOf(
            "submit", "next", "vote", "back", "skip", "send", "continue", "ok", "cancel", "close", "menu",
            "share", "done", "start", "join", "reply", "ad", "ads", "advertisement", "sponsored", "install",
            "open", "learn more", "sign in", "log in", "login", "powered by mentimeter", "mentimeter",
            "menti", "menti.com", "results", "leaderboard", "submit vote", "next question", "answer",
            "your answer", "waiting", "skip ad", "report abuse", "terms", "privacy", "create your own",
            "create your own menti", "cookie settings", "cookies", "accept", "accept all",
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
