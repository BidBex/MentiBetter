package com.answerai.utils

/**
 * Lightweight, dependency-free language hint. Script based for non-Latin text and stop-word
 * voting for common Latin-script languages. Returns an ISO 639-1 code or null when unsure.
 */
object LanguageDetector {
    private val stopWords: Map<String, Set<String>> = mapOf(
        "en" to setOf("the", "is", "of", "and", "what", "which", "who", "how", "are", "to", "in", "does", "do", "that", "for"),
        "es" to setOf("el", "la", "los", "las", "de", "que", "qué", "cuál", "cuál", "es", "en", "un", "una", "por", "con", "quién", "cómo"),
        "fr" to setOf("le", "la", "les", "des", "est", "quel", "quelle", "qui", "que", "une", "un", "dans", "pour", "est-ce", "comment"),
        "de" to setOf("der", "die", "das", "ist", "und", "welche", "welcher", "was", "wer", "wie", "ein", "eine", "nicht", "mit", "von"),
        "pt" to setOf("o", "os", "as", "do", "da", "dos", "das", "que", "qual", "quem", "como", "uma", "um", "não", "para", "com"),
        "it" to setOf("il", "lo", "gli", "di", "che", "quale", "chi", "come", "una", "un", "è", "per", "con", "della", "nel"),
        "nl" to setOf("de", "het", "een", "van", "is", "wat", "welke", "wie", "hoe", "en", "niet", "voor", "met", "dat"),
    )

    fun detect(text: String): String? {
        val letters = text.filter { it.isLetter() }
        if (letters.length < 3) return null

        scriptOf(letters)?.let { return it }

        val words = text.lowercase().split(Regex("[^\\p{L}'-]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val scores = stopWords.mapValues { (_, set) -> words.count { it in set } }
        val best = scores.maxByOrNull { it.value } ?: return null
        val secondBest = scores.filterKeys { it != best.key }.values.maxOrNull() ?: 0
        return if (best.value >= 1 && best.value > secondBest) best.key else null
    }

    private fun scriptOf(letters: String): String? {
        val counts = HashMap<Character.UnicodeScript, Int>()
        for (ch in letters) {
            val script = Character.UnicodeScript.of(ch.code)
            counts[script] = (counts[script] ?: 0) + 1
        }
        val (script, count) = counts.maxByOrNull { it.value } ?: return null
        if (count * 2 < letters.length) return null
        return when (script) {
            Character.UnicodeScript.CYRILLIC -> "ru"
            Character.UnicodeScript.ARABIC -> "ar"
            Character.UnicodeScript.HEBREW -> "he"
            Character.UnicodeScript.GREEK -> "el"
            Character.UnicodeScript.THAI -> "th"
            Character.UnicodeScript.HANGUL -> "ko"
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> "ja"
            Character.UnicodeScript.HAN -> "zh"
            Character.UnicodeScript.DEVANAGARI -> "hi"
            else -> null
        }
    }
}
