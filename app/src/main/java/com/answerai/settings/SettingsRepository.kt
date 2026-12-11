package com.answerai.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.answerai.BuildConfig
import com.answerai.utils.SecretCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "answerai_settings")

/**
 * Persists [AppSettings]. The API key is encrypted with the Android Keystore.
 * Values that were never set fall back to the build-time defaults (BuildConfig), which come from
 * the git-ignored local configuration described in the README.
 */
class SettingsRepository(
    context: Context,
    private val cipher: SecretCipher = SecretCipher(),
) {
    private val store = context.applicationContext.dataStore

    val settings: Flow<AppSettings> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { it.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val updated = transform(prefs.toSettings())
            prefs[KEY_API] = cipher.encrypt(updated.apiKey)
            prefs[KEY_BASE_URL] = updated.baseUrl
            prefs[KEY_MODEL] = updated.model
            prefs[KEY_LANGUAGE] = updated.answerLanguage
            prefs[KEY_AUTO] = updated.autoDetect
            prefs[KEY_MANUAL] = updated.manualRefresh
            prefs[KEY_OPACITY] = updated.overlayOpacity
            prefs[KEY_SIZE] = updated.overlaySize.name
            prefs[KEY_SHOW_Q] = updated.showQuestion
            prefs[KEY_SHOW_CONF] = updated.showConfidence
            prefs[KEY_SHOW_TIME] = updated.showProcessingTime
            prefs[KEY_SHOW_EXPL] = updated.showExplanationByDefault
            prefs[KEY_DISPLAY_VERSION] = DISPLAY_VERSION
            prefs[KEY_AUTO_ANSWER] = updated.autoAnswer.name
            prefs[KEY_FILL_SUBMITS] = updated.fillButtonSubmits
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        // Display toggles saved before the answer-only overlay (version 2) fall back to the new defaults.
        val displayCurrent = (this[KEY_DISPLAY_VERSION] ?: 0) >= DISPLAY_VERSION
        return AppSettings(
            apiKey = this[KEY_API]?.let { cipher.decrypt(it) }?.ifBlank { null } ?: BuildConfig.GEMINI_API_KEY,
            baseUrl = this[KEY_BASE_URL]?.ifBlank { null } ?: BuildConfig.GEMINI_BASE_URL,
            // Earlier versions saved a slow thinking model as the default; move those users to the fast default.
            model = this[KEY_MODEL]?.ifBlank { null }?.takeUnless { it in LEGACY_DEFAULT_MODELS }
                ?: BuildConfig.GEMINI_DEFAULT_MODEL,
            answerLanguage = this[KEY_LANGUAGE] ?: d.answerLanguage,
            autoDetect = this[KEY_AUTO] ?: d.autoDetect,
            manualRefresh = this[KEY_MANUAL] ?: d.manualRefresh,
            overlayOpacity = (this[KEY_OPACITY] ?: d.overlayOpacity).coerceIn(0.3f, 1f),
            overlaySize = this[KEY_SIZE]?.let { runCatching { OverlaySize.valueOf(it) }.getOrNull() } ?: d.overlaySize,
            showQuestion = this[KEY_SHOW_Q]?.takeIf { displayCurrent } ?: d.showQuestion,
            showConfidence = this[KEY_SHOW_CONF]?.takeIf { displayCurrent } ?: d.showConfidence,
            showProcessingTime = this[KEY_SHOW_TIME]?.takeIf { displayCurrent } ?: d.showProcessingTime,
            showExplanationByDefault = this[KEY_SHOW_EXPL] ?: d.showExplanationByDefault,
            autoAnswer = this[KEY_AUTO_ANSWER]?.let { runCatching { AutoAnswer.valueOf(it) }.getOrNull() } ?: d.autoAnswer,
            fillButtonSubmits = this[KEY_FILL_SUBMITS] ?: d.fillButtonSubmits,
        )
    }

    private companion object {
        val LEGACY_DEFAULT_MODELS = setOf("gemini-flash-latest")
        const val DISPLAY_VERSION = 2
        val KEY_DISPLAY_VERSION = androidx.datastore.preferences.core.intPreferencesKey("display_version")
        val KEY_API = stringPreferencesKey("api_key_enc")
        val KEY_BASE_URL = stringPreferencesKey("base_url")
        val KEY_MODEL = stringPreferencesKey("model")
        val KEY_LANGUAGE = stringPreferencesKey("answer_language")
        val KEY_AUTO = booleanPreferencesKey("auto_detect")
        val KEY_MANUAL = booleanPreferencesKey("manual_refresh")
        val KEY_OPACITY = floatPreferencesKey("overlay_opacity")
        val KEY_SIZE = stringPreferencesKey("overlay_size")
        val KEY_SHOW_Q = booleanPreferencesKey("show_question")
        val KEY_SHOW_CONF = booleanPreferencesKey("show_confidence")
        val KEY_SHOW_TIME = booleanPreferencesKey("show_time")
        val KEY_SHOW_EXPL = booleanPreferencesKey("show_explanation")
        val KEY_AUTO_ANSWER = stringPreferencesKey("auto_answer")
        val KEY_FILL_SUBMITS = booleanPreferencesKey("fill_button_submits")
    }
}
