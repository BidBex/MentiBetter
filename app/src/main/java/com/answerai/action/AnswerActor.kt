package com.answerai.action

import android.view.accessibility.AccessibilityNodeInfo
import com.answerai.data.AiAnswer
import com.answerai.data.Box
import com.answerai.data.ParsedQuestion
import com.answerai.utils.TextSimilarity
import kotlinx.coroutines.delay

/** Result of trying to fill in an answer, shown as one short line in the overlay. */
sealed class ActionResult(val message: String) {
    class Done(message: String) : ActionResult(message)
    class Failed(message: String) : ActionResult(message)
}

/**
 * Fills in an answer in the app on screen through [AnswerAccessibilityService]:
 *  - multiple choice: clicks the node whose text equals the chosen option, falling back to a tap
 *    at the position where OCR saw the option;
 *  - open question: sets the text of the input field;
 *  - optionally presses the Submit / Send / Vote button.
 *
 * @param toScreen converts a box from captured-frame pixels to real screen pixels.
 * @param withOverlayHidden runs a block while our overlay ignores touches (for coordinate taps).
 */
class AnswerActor(
    private val toScreen: (Box) -> Box,
    private val withOverlayHidden: suspend (suspend () -> Boolean) -> Boolean,
) {

    suspend fun fill(question: ParsedQuestion, answer: AiAnswer, submit: Boolean): ActionResult {
        val service = AnswerAccessibilityService.instance
            ?: return ActionResult.Failed("Turn on AnswerAI auto-answer in Accessibility settings.")
        if (answer.isUncertain || answer.answer.isBlank()) return ActionResult.Failed("No answer to fill in.")

        val filled = if (question.options.isNotEmpty()) {
            selectOption(service, question, answer)
        } else {
            typeAnswer(service, answer.answer)
        }
        if (filled is ActionResult.Failed || !submit) return filled

        // Buttons usually enable only after an option is selected / text entered.
        repeat(SUBMIT_ATTEMPTS) { attempt ->
            delay(if (attempt == 0) FIRST_SUBMIT_DELAY_MS else SUBMIT_RETRY_DELAY_MS)
            if (pressSubmit(service, question)) return ActionResult.Done("Submitted")
        }
        return ActionResult.Failed("Answer filled in, but no Submit button found.")
    }

    private suspend fun selectOption(service: AnswerAccessibilityService, question: ParsedQuestion, answer: AiAnswer): ActionResult {
        val option = question.options.firstOrNull { it.label == answer.option }
            ?: question.options.firstOrNull { TextSimilarity.normalize(it.text) == TextSimilarity.normalize(answer.answer) }
            ?: return ActionResult.Failed("The answer is not one of the options on screen.")
        val target = TextSimilarity.normalize(option.text)
        val expected = option.box?.let(toScreen)

        val node = service.appRoots().asSequence()
            .flatMap { findNodes(it) { n -> TextSimilarity.normalize(labelOf(n)) == target } }
            .sortedBy { n -> expected?.let { distance(service.boundsOf(n).centerX(), service.boundsOf(n).centerY(), it) } ?: 0 }
            .firstOrNull()

        if (node != null && service.click(node)) return ActionResult.Done("Selected")

        val point = node?.let { service.boundsOf(it) }?.let { it.exactCenterX() to it.exactCenterY() }
            ?: expected?.let { it.centerX.toFloat() to it.centerY.toFloat() }
            ?: return ActionResult.Failed("Could not find the option to tap.")
        val tapped = withOverlayHidden { service.tap(point.first, point.second) }
        return if (tapped) ActionResult.Done("Selected") else ActionResult.Failed("Tap on the option was blocked.")
    }

    private fun typeAnswer(service: AnswerAccessibilityService, text: String): ActionResult {
        val field = service.appRoots().asSequence()
            .flatMap { findNodes(it) { n -> n.isEditable && n.isEnabled } }
            .sortedByDescending { it.isFocused }
            .firstOrNull()
            ?: return ActionResult.Failed("No text box found to type the answer.")
        return if (service.setText(field, text)) ActionResult.Done("Typed") else ActionResult.Failed("Could not type into the text box.")
    }

    private suspend fun pressSubmit(service: AnswerAccessibilityService, question: ParsedQuestion): Boolean {
        val button = service.appRoots().asSequence()
            .flatMap { findNodes(it) { n -> labelOf(n).trim().lowercase().trimEnd('.', '!') in SUBMIT_LABELS } }
            .firstOrNull { it.isEnabled }
        if (button != null && service.click(button)) return true
        val box = question.submitBox?.let(toScreen) ?: return false
        return withOverlayHidden { service.tap(box.centerX.toFloat(), box.centerY.toFloat()) }
    }

    private fun labelOf(node: AccessibilityNodeInfo): String =
        (node.text?.toString()?.takeIf { it.isNotBlank() } ?: node.contentDescription?.toString()).orEmpty()

    private fun distance(x: Int, y: Int, box: Box): Int =
        kotlin.math.abs(x - box.centerX) + kotlin.math.abs(y - box.centerY)

    /** Depth-first search of the node tree, bounded to keep it fast on huge web pages. */
    private fun findNodes(root: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): Sequence<AccessibilityNodeInfo> = sequence {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var visited = 0
        while (stack.isNotEmpty() && visited < MAX_NODES) {
            val node = stack.removeLast()
            visited++
            if (node.isVisibleToUser && match(node)) yield(node)
            for (i in node.childCount - 1 downTo 0) node.getChild(i)?.let { stack.addLast(it) }
        }
    }

    private companion object {
        const val MAX_NODES = 4000
        const val SUBMIT_ATTEMPTS = 4
        const val FIRST_SUBMIT_DELAY_MS = 150L
        const val SUBMIT_RETRY_DELAY_MS = 250L

        val SUBMIT_LABELS = setOf(
            "submit", "send", "vote", "submit vote", "submit answer", "enviar", "votar", "envoyer", "voter",
            "valider", "absenden", "senden", "abstimmen", "invia", "vota", "verzenden", "stemmen", "versturen",
            "wyślij", "głosuj", "gönder", "oy ver", "отправить", "submeter",
        )
    }
}
