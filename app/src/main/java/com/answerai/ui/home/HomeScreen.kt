package com.answerai.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.answerai.service.Phase
import com.answerai.ui.ApiState
import com.answerai.ui.MainViewModel
import com.answerai.ui.components.AnswerLogo
import com.answerai.ui.components.Hint
import com.answerai.ui.components.SectionCard
import com.answerai.ui.components.StatusRow
import com.answerai.ui.components.Tone

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    modifier: Modifier,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenApiSettings: () -> Unit,
    onSetUpAccessibility: () -> Unit,
) {
    val assistant by viewModel.assistant.collectAsState()
    val permissions by viewModel.permissions.collectAsState()
    val api by viewModel.api.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        AnswerLogo(72)
        Text("AnswerAI", style = MaterialTheme.typography.headlineMedium)
        Text(
            "A floating AI assistant that reads the question on your screen and shows the answer above any app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        if (assistant.running) {
            Button(onClick = onStop, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Stop assistant") }
        } else {
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Start assistant") }
        }
        if (!assistant.running && assistant.phase == Phase.ERROR && assistant.message != null) {
            Text(assistant.message!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        SectionCard(title = "Status") {
            val (assistantText, assistantTone) = when {
                !assistant.running -> "Stopped" to Tone.NEUTRAL
                assistant.phase == Phase.CAPTURING -> "Capturing screen…" to Tone.ACTIVE
                assistant.phase == Phase.READING -> "Reading text…" to Tone.ACTIVE
                assistant.phase == Phase.THINKING -> "Asking Gemini…" to Tone.ACTIVE
                assistant.phase == Phase.ERROR -> (assistant.message ?: "Error") to Tone.ERROR
                assistant.phase == Phase.DONE -> "Answer ready" to Tone.OK
                else -> "Running, waiting for a question" to Tone.OK
            }
            StatusRow("Assistant", assistantText, assistantTone)

            StatusRow(
                "Screen capture",
                if (assistant.running) "Active" else "Asked each time you press Start",
                if (assistant.running) Tone.OK else Tone.NEUTRAL,
            )
            Hint("Android's official dialog asks you to allow screen capture. It cannot be remembered, so it appears every time.")

            StatusRow(
                "Floating overlay permission",
                if (permissions.overlay) "Granted" else "Not granted",
                if (permissions.overlay) Tone.OK else Tone.WARN,
            ) {
                if (!permissions.overlay) TextButton(onClick = onOpenOverlaySettings) { Text("Grant") }
            }
            Hint("Needed to draw the answer window above Mentimeter and other apps.")

            StatusRow(
                "Notifications",
                if (permissions.notifications) "Allowed" else "Blocked (assistant still works)",
                if (permissions.notifications) Tone.OK else Tone.WARN,
            ) {
                if (!permissions.notifications) TextButton(onClick = onOpenNotificationSettings) { Text("Allow") }
            }
            Hint("Android shows an ongoing notification while screen capture is active, with Stop and Analyze buttons.")

            StatusRow(
                "Auto-answer (accessibility)",
                if (permissions.accessibility) "On" else "Off (optional)",
                if (permissions.accessibility) Tone.OK else Tone.NEUTRAL,
            ) {
                if (!permissions.accessibility) TextButton(onClick = onSetUpAccessibility) { Text("Set up") }
            }
            Hint("Optional. Lets AnswerAI tap the right option, type answers and press Submit.")

            val (apiText, apiTone) = when (api.state) {
                ApiState.NOT_CONFIGURED -> "No API key" to Tone.WARN
                ApiState.UNKNOWN -> "Not checked" to Tone.NEUTRAL
                ApiState.CHECKING -> "Checking…" to Tone.ACTIVE
                ApiState.CONNECTED -> "Connected" to Tone.OK
                ApiState.ERROR -> (api.detail ?: "Connection failed") to Tone.ERROR
            }
            StatusRow("Gemini API", apiText, apiTone) {
                when (api.state) {
                    ApiState.NOT_CONFIGURED -> TextButton(onClick = onOpenApiSettings) { Text("Add key") }
                    ApiState.ERROR, ApiState.UNKNOWN -> TextButton(onClick = viewModel::checkApi) { Text("Test") }
                    else -> {}
                }
            }
        }

        SectionCard(title = "How to use") {
            Hint("1. Open Mentimeter in your browser or app.")
            Hint("2. Come back here and press Start assistant, then accept screen capture.")
            Hint("3. Switch to Mentimeter. The floating window shows the answer when a new question appears.")
            Hint("Protected screens (FLAG_SECURE) and DRM video are blocked by Android and cannot be read.")
        }
    }
}
