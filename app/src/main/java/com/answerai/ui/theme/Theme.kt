package com.answerai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF7C9CFF)
val Success = Color(0xFF4ADE80)
val Warning = Color(0xFFFBBF24)
val Danger = Color(0xFFF87171)

private val Dark = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF0B1220),
    secondary = Color(0xFF9DB4FF),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE8EAF0),
    surface = Color(0xFF171A21),
    onSurface = Color(0xFFE8EAF0),
    surfaceVariant = Color(0xFF222733),
    onSurfaceVariant = Color(0xFFA9B0C0),
    error = Danger,
)

@Composable
fun AnswerAITheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dark, content = content)
}
