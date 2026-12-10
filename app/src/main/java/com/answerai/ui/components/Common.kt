package com.answerai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.answerai.ui.theme.Accent
import com.answerai.ui.theme.Danger
import com.answerai.ui.theme.Success
import com.answerai.ui.theme.Warning

enum class Tone { OK, WARN, ERROR, NEUTRAL, ACTIVE }

fun Tone.color(): Color = when (this) {
    Tone.OK -> Success
    Tone.WARN -> Warning
    Tone.ERROR -> Danger
    Tone.ACTIVE -> Accent
    Tone.NEUTRAL -> Color(0xFF6B7280)
}

@Composable
fun AnswerLogo(size: Int = 64) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 3.5).dp))
            .background(Color(0xFF1C2333)),
        contentAlignment = Alignment.Center,
    ) {
        Text("A", color = Accent, fontSize = (size * 0.5).sp, fontWeight = FontWeight.Black)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding((size * 0.14).dp)
                .size((size * 0.16).dp)
                .clip(CircleShape)
                .background(Success),
        )
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, title: String? = null, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
fun StatusDot(tone: Tone) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(tone.color()))
}

/** One line with a status dot, label, value and optional trailing action. */
@Composable
fun StatusRow(
    label: String,
    value: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(tone)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
