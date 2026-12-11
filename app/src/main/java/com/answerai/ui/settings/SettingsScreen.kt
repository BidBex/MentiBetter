package com.answerai.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.answerai.settings.AppSettings
import com.answerai.settings.AutoAnswer
import com.answerai.settings.OverlaySize
import com.answerai.ui.ApiState
import com.answerai.ui.MainViewModel
import com.answerai.ui.components.Hint
import com.answerai.ui.components.SectionCard
import com.answerai.ui.components.StatusRow
import com.answerai.ui.components.Tone
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: MainViewModel, modifier: Modifier, onSetUpAccessibility: () -> Unit) {
    val settings by viewModel.settings.collectAsState()
    val permissions by viewModel.permissions.collectAsState()
    val api by viewModel.api.collectAsState()
    val models by viewModel.models.collectAsState()

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)

        ApiSection(settings, api.state, api.detail, models, viewModel)

        SectionCard(title = "Detection") {
            SwitchRow("Automatic question detection", "Analyze the screen when a new question appears", settings.autoDetect) {
                viewModel.update { s -> s.copy(autoDetect = it) }
            }
            SwitchRow("Manual refresh button", "Show the refresh button in the floating window", settings.manualRefresh) {
                viewModel.update { s -> s.copy(manualRefresh = it) }
            }
            Hint("Text recognition uses the bundled Latin-script model (English, Spanish, French, German, etc.).")
        }

        SectionCard(title = "Auto-answer") {
            val modes = AutoAnswer.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = settings.autoAnswer == mode,
                        onClick = { viewModel.update { it.copy(autoAnswer = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) { Text(mode.label, maxLines = 1) }
                }
            }
            Hint(
                "When an answer has high or medium confidence, AnswerAI taps the option (or types the answer into the text box)" +
                    " and, with \"Select & submit\", presses Submit. Each question is answered once. Check answers yourself: AI can be wrong.",
            )
            SwitchRow("✓ button also submits", "The ✓ in the floating window fills in the answer and presses Submit", settings.fillButtonSubmits) {
                viewModel.update { s -> s.copy(fillButtonSubmits = it) }
            }
            if (!permissions.accessibility) {
                StatusRow("Accessibility service", "Off. Needed for auto-answer and the ✓ button.", Tone.WARN) {
                    TextButton(onClick = onSetUpAccessibility) { Text("Set up") }
                }
            }
        }

        SectionCard(title = "Language") {
            LanguagePicker(settings.answerLanguage) { code -> viewModel.update { it.copy(answerLanguage = code) } }
            Hint("Language used for the answer and explanation.")
        }

        SectionCard(title = "Floating window") {
            Text("Opacity: ${(settings.overlayOpacity * 100).roundToInt()}%")
            Slider(
                value = settings.overlayOpacity,
                onValueChange = { v -> viewModel.update { it.copy(overlayOpacity = v) } },
                valueRange = 0.3f..1f,
            )
            Text("Size")
            val sizes = OverlaySize.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                sizes.forEachIndexed { index, size ->
                    SegmentedButton(
                        selected = settings.overlaySize == size,
                        onClick = { viewModel.update { it.copy(overlaySize = size) } },
                        shape = SegmentedButtonDefaults.itemShape(index, sizes.size),
                    ) { Text(size.label) }
                }
            }
        }

        SectionCard(title = "Answer display") {
            SwitchRow("Show detected question", null, settings.showQuestion) { viewModel.update { s -> s.copy(showQuestion = it) } }
            SwitchRow("Show confidence", null, settings.showConfidence) { viewModel.update { s -> s.copy(showConfidence = it) } }
            SwitchRow("Show processing time", null, settings.showProcessingTime) { viewModel.update { s -> s.copy(showProcessingTime = it) } }
            SwitchRow("Show explanation by default", "Otherwise tap the answer to see it", settings.showExplanationByDefault) {
                viewModel.update { s -> s.copy(showExplanationByDefault = it) }
            }
            TextButton(onClick = viewModel::clearAnswerCache) { Text("Clear answer cache") }
        }
    }
}

@Composable
private fun ApiSection(
    settings: AppSettings,
    state: ApiState,
    detail: String?,
    models: List<String>,
    viewModel: MainViewModel,
) {
    var key by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
    var model by remember(settings.model) { mutableStateOf(settings.model) }
    var baseUrl by remember(settings.baseUrl) { mutableStateOf(settings.baseUrl) }
    var showKey by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }

    SectionCard(title = "Gemini API") {
        val (text, tone) = when (state) {
            ApiState.NOT_CONFIGURED -> "No API key" to Tone.WARN
            ApiState.UNKNOWN -> "Not checked" to Tone.NEUTRAL
            ApiState.CHECKING -> "Checking…" to Tone.ACTIVE
            ApiState.CONNECTED -> "Connected" to Tone.OK
            ApiState.ERROR -> (detail ?: "Connection failed") to Tone.ERROR
        }
        StatusRow("Connection", text, tone)

        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("API key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
        )
        Hint("Stored encrypted on this device. Get a key at aistudio.google.com/apikey. Never share it.")

        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Box {
            OutlinedButton(onClick = { modelMenu = true }, enabled = models.isNotEmpty()) {
                Text(if (models.isEmpty()) "Connect to list models" else "Choose from ${models.size} models")
            }
            DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                models.forEach {
                    DropdownMenuItem(text = { Text(it) }, onClick = { model = it; modelMenu = false })
                }
            }
        }
        Hint("Fastest: gemini-3.5-flash-lite or gemini-3.1-flash-lite (about 1 s). Bigger models are slower. Thinking is set to the lowest level the model allows.")

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("API base URL (advanced)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Hint("Change only if you route requests through your own backend proxy.")

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { viewModel.saveApiSettings(key, baseUrl, model) }) { Text("Save & test") }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Hint(subtitle)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LanguagePicker(selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = AppSettings.LANGUAGES.firstOrNull { it.first == selected }?.second ?: selected
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("Answer language: $label") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AppSettings.LANGUAGES.forEach { (code, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { onSelect(code); open = false })
            }
        }
    }
}
