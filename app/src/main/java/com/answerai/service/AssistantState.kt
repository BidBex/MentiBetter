package com.answerai.service

import com.answerai.data.AnswerResult
import com.answerai.data.ParsedQuestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Phase { STOPPED, IDLE, CAPTURING, READING, THINKING, DONE, ERROR }

enum class StageStatus { IDLE, ACTIVE, OK, ERROR }

data class AssistantState(
    val running: Boolean = false,
    val phase: Phase = Phase.STOPPED,
    val capture: StageStatus = StageStatus.IDLE,
    val ocr: StageStatus = StageStatus.IDLE,
    val ai: StageStatus = StageStatus.IDLE,
    /** Last question the OCR step found, even if the AI has not answered yet. */
    val detectedQuestion: ParsedQuestion? = null,
    val result: AnswerResult? = null,
    /** Short user-facing hint or error, shown with a retry action when [phase] is ERROR. */
    val message: String? = null,
    /** Outcome of the last auto-answer / fill action ("Submitted", or why it failed). */
    val actionMessage: String? = null,
    val actionBusy: Boolean = false,
) {
    val isBusy: Boolean get() = phase == Phase.CAPTURING || phase == Phase.READING || phase == Phase.THINKING
}

/** Process-wide observable state shared by the service, overlay and app screens. */
class AssistantRuntime {
    private val _state = MutableStateFlow(AssistantState())
    val state: StateFlow<AssistantState> = _state.asStateFlow()

    fun update(transform: (AssistantState) -> AssistantState) = _state.update(transform)

    fun reset() {
        _state.value = AssistantState()
    }
}
