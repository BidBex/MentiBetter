package com.answerai.utils

import kotlin.math.max
import kotlin.math.min

object TextSimilarity {
    private const val MAX_LEN = 400

    /** Lowercase, strip punctuation and collapse whitespace. Keeps letters and digits of any script. */
    fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        var lastSpace = true
        for (ch in text.lowercase()) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch)
                lastSpace = false
            } else if (!lastSpace) {
                sb.append(' ')
                lastSpace = true
            }
        }
        return sb.toString().trim()
    }

    /** Similarity in 0.0..1.0 based on normalized Levenshtein distance. */
    fun ratio(a: String, b: String): Double {
        val x = normalize(a).take(MAX_LEN)
        val y = normalize(b).take(MAX_LEN)
        if (x.isEmpty() && y.isEmpty()) return 1.0
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        val distance = levenshtein(x, y)
        return 1.0 - distance.toDouble() / max(x.length, y.length)
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length]
    }
}
