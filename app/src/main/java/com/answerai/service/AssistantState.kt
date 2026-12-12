package com.answerai.service

import com.answerai.data.AnswerResult
import com.answerai.data.ParsedQuestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Phase { STOPPED, IDLE, CAPTURING, READING, THINKING, DONE, ERROR }

enum class StageStatus { IDLE, ACTIVE, OK, ERROR }

/** Result of the last "type the answer into the field" request. */
enum class TypingStatus {
    IDLE,
    TYPING,
    DONE,
    /** The accessibility service is not enabled. */
    SERVICE_OFF,
    /** No editable field was found on screen. */
    NO_FIELD,
    /** There is no confident answer to type. */
    NOTHING_TO_TYPE,
}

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
    /** Outcome of the last auto-type request. */
    val typing: TypingStatus = TypingStatus.IDLE,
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
