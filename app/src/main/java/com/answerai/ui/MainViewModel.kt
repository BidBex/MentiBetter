package com.answerai.ui

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.answerai.AnswerApp
import com.answerai.ai.AiConfig
import com.answerai.service.AssistantState
import com.answerai.settings.AppSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ApiState { NOT_CONFIGURED, UNKNOWN, CHECKING, CONNECTED, ERROR }

data class ApiStatus(val state: ApiState = ApiState.UNKNOWN, val detail: String? = null)

data class PermissionState(
    val overlay: Boolean = false,
    val notifications: Boolean = true,
    val accessibility: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as AnswerApp).container

    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val assistant: StateFlow<AssistantState> = container.runtime.state

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    private val _api = MutableStateFlow(ApiStatus())
    val api: StateFlow<ApiStatus> = _api.asStateFlow()

    private val _models = MutableStateFlow<List<String>>(emptyList())
    val models: StateFlow<List<String>> = _models.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var checkJob: Job? = null

    init {
        checkApi()
    }

    fun refreshPermissions() {
        _permissions.value = readPermissions()
    }

    private fun readPermissions(): PermissionState {
        val ctx: Context = getApplication()
        val notifications = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return PermissionState(
            overlay = Settings.canDrawOverlays(ctx),
            notifications = notifications,
            accessibility = com.answerai.action.AnswerAccessibilityService.isEnabled(ctx),
        )
    }

    fun showMessage(text: String) {
        _message.value = text
    }

    fun messageShown() {
        _message.value = null
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { container.settings.update(transform) }
    }

    /** Saves API settings, then verifies them against the endpoint. */
    fun saveApiSettings(key: String, baseUrl: String, model: String) {
        viewModelScope.launch {
            container.settings.update {
                it.copy(apiKey = key.trim(), baseUrl = baseUrl.trim(), model = model.trim())
            }
            checkApi()
        }
    }

    fun checkApi() {
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            val s = container.settings.current()
            if (!s.hasApiKey) {
                _api.value = ApiStatus(ApiState.NOT_CONFIGURED)
                _models.value = emptyList()
                return@launch
            }
            _api.value = ApiStatus(ApiState.CHECKING)
            val config = AiConfig(s.apiKey, s.baseUrl, s.model, s.answerLanguage)
            val result = container.engine.listModels(config)
            result.onSuccess { list ->
                _models.value = list
                _api.value = ApiStatus(ApiState.CONNECTED)
            }.onFailure { e ->
                _api.value = ApiStatus(ApiState.ERROR, e.message)
            }
        }
    }

    fun clearAnswerCache() {
        container.cache.clear()
        showMessage("Answer cache cleared")
    }
}
