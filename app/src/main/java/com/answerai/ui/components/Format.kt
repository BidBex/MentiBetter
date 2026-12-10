package com.answerai.ui.components

import com.answerai.data.Confidence
import java.util.Locale

fun formatDuration(ms: Long): String =
    if (ms < 100) "<0.1 s" else String.format(Locale.US, "%.1f s", ms / 1000.0)

fun Confidence.label(): String = when (this) {
    Confidence.HIGH -> "High"
    Confidence.MEDIUM -> "Medium"
    Confidence.LOW -> "Low"
    Confidence.UNCERTAIN -> "Uncertain"
}
