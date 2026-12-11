package com.answerai.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.answerai.service.AssistantState
import com.answerai.service.Phase
import com.answerai.service.StageStatus
import com.answerai.ui.MainViewModel
import com.answerai.ui.components.Hint
import com.answerai.ui.components.SectionCard
import com.answerai.ui.components.StatusRow
import com.answerai.ui.components.Tone
import com.answerai.ui.components.formatDuration
import com.answerai.ui.components.label
import com.answerai.ui.theme.Success
import com.answerai.ui.theme.Warning

@Composable
fun AssistantScreen(viewModel: MainViewModel, modifier: Modifier, onRefresh: () -> Unit) {
    val state by viewModel.assistant.collectAsState()

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Assistant", style = MaterialTheme.typography.headlineMedium)

        SectionCard(title = "Pipeline") {
            StatusRow("Screen capture", stageText(state.capture, state.running, "Idle", "Capturing", "Active", "Failed"), tone(state.capture))
            StatusRow("OCR recognition", stageText(state.ocr, state.running, "Idle", "Reading text", "Text recognized", "Failed"), tone(state.ocr))
            StatusRow("AI processing", stageText(state.ai, state.running, "Idle", "Waiting for Gemini", "Answered", "Failed"), tone(state.ai))
            if (state.phase == Phase.ERROR && state.message != null) {
                Text(state.message!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }

        SectionCard(title = "Last detected question") {
            val question = state.result?.question ?: state.detectedQuestion
            if (question == null) {
                Hint("Nothing detected yet.")
            } else {
                Text(question.question, style = MaterialTheme.typography.bodyLarge)
                question.options.forEachIndexed { i, it ->
                    Text("${i + 1}. ${it.text}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                question.language?.let { Hint("Language: $it") }
            }
        }

        SectionCard(title = "Last answer") {
            val result = state.result
            if (result == null) {
                Hint("No answer yet.")
            } else {
                val answer = result.answer
                if (answer.isUncertain) {
                    Text("Not sure about this question", color = Warning, fontWeight = FontWeight.Bold)
                } else {
                    Text(
                        answer.answer,
                        style = MaterialTheme.typography.titleLarge, color = Success, fontWeight = FontWeight.Bold,
                    )
                }
                Hint("Confidence: ${answer.confidence.label()}")
                Hint("Processing time: ${formatDuration(result.processingMs)}" + if (result.fromCache) " (cached)" else "")
                Hint("Capture ${result.captureMs} ms · OCR ${result.ocrMs} ms · AI ${result.aiMs} ms")
                answer.option?.let { opt ->
                    val index = result.question.options.indexOfFirst { it.label == opt }
                    if (index >= 0) Hint("Option ${index + 1} of ${result.question.options.size}")
                }
                if (answer.explanation.isNotBlank()) Text(answer.explanation, style = MaterialTheme.typography.bodyMedium)
                state.actionMessage?.let { Hint("Auto-answer: $it") }
            }
        }

        Button(onClick = onRefresh, enabled = state.running && !state.isBusy, modifier = Modifier.fillMaxWidth()) {
            Text("Analyze screen now")
        }
        if (!state.running) Hint("Start the assistant from the Home tab first.")
    }
}

private fun tone(status: StageStatus) = when (status) {
    StageStatus.IDLE -> Tone.NEUTRAL
    StageStatus.ACTIVE -> Tone.ACTIVE
    StageStatus.OK -> Tone.OK
    StageStatus.ERROR -> Tone.ERROR
}

private fun stageText(status: StageStatus, running: Boolean, idle: String, active: String, ok: String, error: String) =
    if (!running && status == StageStatus.IDLE) "Not running" else when (status) {
        StageStatus.IDLE -> idle
        StageStatus.ACTIVE -> active
        StageStatus.OK -> ok
        StageStatus.ERROR -> error
    }
