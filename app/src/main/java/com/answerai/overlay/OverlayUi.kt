package com.answerai.overlay

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.answerai.data.QuestionKind
import com.answerai.service.AssistantState
import com.answerai.service.Phase
import com.answerai.service.TypingStatus
import com.answerai.settings.AppSettings
import com.answerai.ui.components.formatDuration
import com.answerai.ui.components.label
import com.answerai.ui.theme.AnswerAITheme
import com.answerai.ui.theme.Accent
import com.answerai.ui.theme.Danger
import com.answerai.ui.theme.Success
import com.answerai.ui.theme.Warning

private val PanelColor = Color(0xFF10131A)

class OverlayActions(
    val onExpand: () -> Unit,
    val onMinimize: () -> Unit,
    val onRefresh: () -> Unit,
    val onClose: () -> Unit,
    val onTypeAnswer: () -> Unit,
)

@Composable
fun OverlayRoot(state: AssistantState, settings: AppSettings, expanded: Boolean, actions: OverlayActions) {
    AnswerAITheme {
        if (expanded) {
            OverlayPanel(state, settings, actions)
        } else {
            OverlayBubble(state, settings, actions)
        }
    }
}

@Composable
private fun OverlayBubble(state: AssistantState, settings: AppSettings, actions: OverlayActions) {
    val answer = state.result?.answer
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(PanelColor.copy(alpha = settings.overlayOpacity))
            .border(BorderStroke(1.5.dp, statusColor(state)), CircleShape)
            .clickable(onClick = actions.onExpand)
            .semantics { contentDescription = "AnswerAI bubble. Tap to expand." },
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.isBusy -> CircularProgressIndicator(
                modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp, color = Accent,
            )
            state.phase == Phase.DONE && answer != null && !answer.isUncertain ->
                Text(
                    answer.option ?: "✓",
                    color = Success, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                )
            state.phase == Phase.ERROR -> Text("!", color = Danger, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            else -> Text("AI", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OverlayPanel(state: AssistantState, settings: AppSettings, actions: OverlayActions) {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val panelWidth = settings.overlaySize.widthDp.coerceAtMost(screenWidthDp - 24)
    Column(
        modifier = Modifier
            .width(panelWidth.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(PanelColor.copy(alpha = settings.overlayOpacity))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .animateContentSize(),
    ) {
        Header(state, settings, actions)
        Spacer(Modifier.height(8.dp))
        Body(state, settings, actions)
    }
}

@Composable
private fun Header(state: AssistantState, settings: AppSettings, actions: OverlayActions) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor(state)))
        Spacer(Modifier.width(8.dp))
        Text("AnswerAI", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (settings.manualRefresh) {
            HeaderIcon(Icons.Default.Refresh, "Analyze screen again", actions.onRefresh)
        }
        HeaderIcon(Icons.Default.KeyboardArrowDown, "Minimize", actions.onMinimize)
        HeaderIcon(Icons.Default.Close, "Close assistant", actions.onClose)
    }
}

@Composable
private fun HeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(start = 4.dp)
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Body(state: AssistantState, settings: AppSettings, actions: OverlayActions) {
    when {
        state.isBusy -> BusyBody(state)
        state.phase == Phase.ERROR -> ErrorBody(state.message ?: "Something went wrong.", actions.onRefresh)
        state.phase == Phase.DONE && state.result != null -> AnswerBody(state, settings, actions)
        else -> Text(
            state.message ?: if (settings.autoDetect) "Waiting for a question on screen…" else "Tap refresh to analyze the screen.",
            color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp,
        )
    }
}

@Composable
private fun BusyBody(state: AssistantState) {
    val label = when (state.phase) {
        Phase.CAPTURING -> "Capturing screen…"
        Phase.READING -> "Reading text…"
        else -> "Finding the answer…"
    }
    Column {
        state.detectedQuestion?.takeIf { state.phase == Phase.THINKING }?.let {
            Text(it.question, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Accent)
            Spacer(Modifier.width(10.dp))
            Text(label, color = Color.White, fontSize = 14.sp)
        }
    }
}

@Composable
private fun ErrorBody(message: String, onRetry: () -> Unit) {
    Column {
        Text(message, color = Danger, fontSize = 14.sp)
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

@Composable
private fun AnswerBody(state: AssistantState, settings: AppSettings, actions: OverlayActions) {
    val result = state.result ?: return
    val answer = result.answer
    var showExplanation by remember(result) { mutableStateOf(settings.showExplanationByDefault) }

    Column {
        if (settings.showQuestion) {
            Text("Question detected:", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
            Text(
                result.question.question,
                color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
        }
        Text("AI Answer:", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
        if (answer.isUncertain) {
            Text("Not sure about this one", color = Warning, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = actions.onRefresh) { Text("Try again") }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                answer.option?.let {
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(Success.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center,
                    ) { Text(it, color = Success, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    answer.answer,
                    color = Success, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }

        val meta = buildList {
            if (settings.showConfidence) add("Confidence: ${answer.confidence.label()}")
            if (settings.showProcessingTime) {
                add("Processing time: ${formatDuration(result.processingMs)}" + if (result.fromCache) " (cached)" else "")
            }
        }
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            meta.forEach { Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp) }
        }

        if (answer.explanation.isNotBlank()) {
            if (showExplanation) {
                Spacer(Modifier.height(6.dp))
                Text(answer.explanation, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            }
            Text(
                if (showExplanation) "Hide explanation" else "Show explanation",
                color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { showExplanation = !showExplanation },
            )
        }

        // Open-ended question with a confident answer: offer to type it (never submit).
        if (result.question.kind == QuestionKind.OPEN_ENDED && answer.typeableText != null) {
            Spacer(Modifier.height(8.dp))
            TypeAnswerRow(state.typing, actions.onTypeAnswer)
        }
    }
}

@Composable
private fun TypeAnswerRow(typing: TypingStatus, onTypeAnswer: () -> Unit) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .border(BorderStroke(1.dp, Accent.copy(alpha = 0.5f)), RoundedCornerShape(10.dp))
                .clickable(enabled = typing != TypingStatus.TYPING, onClick = onTypeAnswer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (typing == TypingStatus.TYPING) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Accent)
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(Icons.Default.Create, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text("Type answer", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        val note = when (typing) {
            TypingStatus.DONE -> "Typed into the field. It does not submit — send it yourself." to Success
            TypingStatus.SERVICE_OFF -> "Enable the AnswerAI typing service in Accessibility settings, then try again." to Warning
            TypingStatus.NO_FIELD -> "No text field found. Tap the answer box first, then Type answer." to Warning
            TypingStatus.NOTHING_TO_TYPE -> "No confident answer to type." to Warning
            else -> null
        }
        note?.let { (text, color) ->
            Spacer(Modifier.height(4.dp))
            Text(text, color = color, fontSize = 11.sp)
        }
    }
}

private fun statusColor(state: AssistantState): Color = when (state.phase) {
    Phase.ERROR -> Danger
    Phase.DONE -> if (state.result?.answer?.isUncertain == true) Warning else Success
    Phase.CAPTURING, Phase.READING, Phase.THINKING -> Accent
    else -> Color.White.copy(alpha = 0.4f)
}
