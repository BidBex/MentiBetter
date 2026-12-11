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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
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
import com.answerai.service.AssistantState
import com.answerai.service.Phase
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
    val onFill: () -> Unit = {},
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
                    "✓",
                    color = Success, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                )
            state.phase == Phase.ERROR -> Text("!", color = Danger, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            else -> Text("AI", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Compact panel: one line with the answer and small icons. Question, confidence, time and
 * explanation only appear when enabled in Settings (or the explanation when the answer is tapped).
 */
@Composable
private fun OverlayPanel(state: AssistantState, settings: AppSettings, actions: OverlayActions) {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val maxWidth = settings.overlaySize.widthDp.coerceAtMost(screenWidthDp - 24)
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .widthIn(min = 120.dp, max = maxWidth.dp)
            .clip(shape)
            .background(PanelColor.copy(alpha = settings.overlayOpacity))
            .border(BorderStroke(1.dp, statusColor(state).copy(alpha = 0.6f)), shape)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .animateContentSize(),
    ) {
        val result = state.result
        var showExplanation by remember(result) { mutableStateOf(settings.showExplanationByDefault) }

        if (settings.showQuestion && result != null && state.phase == Phase.DONE) {
            Text(
                result.question.question,
                color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp, end = 8.dp),
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) {
                MainLine(state, onToggleExplanation = { showExplanation = !showExplanation })
            }
            Spacer(Modifier.width(4.dp))
            val canFill = state.phase == Phase.DONE && result != null && !result.answer.isUncertain
            if (state.actionBusy) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Success)
                }
            } else if (canFill) {
                SmallIcon(Icons.Default.Check, "Fill in this answer", actions.onFill, tint = Success)
            }
            if (settings.manualRefresh) SmallIcon(Icons.Default.Refresh, "Analyze screen again", actions.onRefresh)
            SmallIcon(Icons.Default.KeyboardArrowDown, "Minimize", actions.onMinimize)
            SmallIcon(Icons.Default.Close, "Close assistant", actions.onClose)
        }

        state.actionMessage?.let {
            Text(it, color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, modifier = Modifier.padding(bottom = 2.dp))
        }

        if (result != null && state.phase == Phase.DONE) {
            val meta = buildList {
                if (settings.showConfidence) add(result.answer.confidence.label())
                if (settings.showProcessingTime) add(formatDuration(result.processingMs) + if (result.fromCache) " (cached)" else "")
            }
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
            }
            if (showExplanation && result.answer.explanation.isNotBlank()) {
                Text(
                    result.answer.explanation,
                    color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp, end = 8.dp, bottom = 4.dp),
                )
            }
        }
    }
}

/** The single line shown in the panel: spinner, answer, "Not sure" or a short error. */
@Composable
private fun MainLine(state: AssistantState, onToggleExplanation: () -> Unit) {
    val answer = state.result?.answer
    when {
        state.isBusy -> CircularProgressIndicator(
            modifier = Modifier.padding(vertical = 6.dp).size(18.dp), strokeWidth = 2.dp, color = Accent,
        )
        state.phase == Phase.ERROR -> Text(
            state.message ?: "Error. Tap refresh.",
            color = Danger, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        state.phase == Phase.DONE && answer != null -> {
            if (answer.isUncertain) {
                Text("Not sure", color = Warning, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    answer.answer,
                    color = Success, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onToggleExplanation),
                )
            }
        }
        else -> Text("…", color = Color.White.copy(alpha = 0.6f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SmallIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: Color = Color.White.copy(alpha = 0.75f),
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(18.dp))
    }
}

private fun statusColor(state: AssistantState): Color = when (state.phase) {
    Phase.ERROR -> Danger
    Phase.DONE -> if (state.result?.answer?.isUncertain == true) Warning else Success
    Phase.CAPTURING, Phase.READING, Phase.THINKING -> Accent
    else -> Color.White.copy(alpha = 0.4f)
}
