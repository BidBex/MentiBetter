package com.answerai.settings

enum class OverlaySize(val widthDp: Int, val label: String) {
    SMALL(240, "Small"),
    MEDIUM(300, "Medium"),
    LARGE(360, "Large"),
}

/** What to do with an answer once it arrives (needs the accessibility service). */
enum class AutoAnswer(val label: String) {
    OFF("Off"),
    SELECT("Select only"),
    SUBMIT("Select & submit"),
}

/** All user-configurable options. */
data class AppSettings(
    val apiKey: String = "",
    val baseUrl: String = "",
    val model: String = "",
    /** "auto" = answer in the language of the question, otherwise an ISO code or language name. */
    val answerLanguage: String = LANGUAGE_AUTO,
    val autoDetect: Boolean = true,
    val manualRefresh: Boolean = true,
    val overlayOpacity: Float = 0.85f,
    val overlaySize: OverlaySize = OverlaySize.MEDIUM,
    val showQuestion: Boolean = false,
    val showConfidence: Boolean = false,
    val showProcessingTime: Boolean = false,
    val showExplanationByDefault: Boolean = false,
    val autoAnswer: AutoAnswer = AutoAnswer.OFF,
    /** Whether the overlay's fill button also presses Submit. */
    val fillButtonSubmits: Boolean = true,
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()

    companion object {
        const val LANGUAGE_AUTO = "auto"

        /** Selectable answer languages: code to display name. */
        val LANGUAGES: List<Pair<String, String>> = listOf(
            LANGUAGE_AUTO to "Same as question",
            "en" to "English",
            "es" to "Spanish",
            "fr" to "French",
            "de" to "German",
            "pt" to "Portuguese",
            "it" to "Italian",
            "nl" to "Dutch",
            "pl" to "Polish",
            "tr" to "Turkish",
            "ru" to "Russian",
            "ar" to "Arabic",
            "hi" to "Hindi",
            "zh" to "Chinese",
            "ja" to "Japanese",
            "ko" to "Korean",
        )
    }
}
