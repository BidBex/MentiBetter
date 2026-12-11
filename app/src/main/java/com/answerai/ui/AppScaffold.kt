package com.answerai.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.answerai.ui.assistant.AssistantScreen
import com.answerai.ui.home.HomeScreen
import com.answerai.ui.settings.SettingsScreen

private enum class Tab(val title: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    ASSISTANT("Assistant", Icons.Default.Info),
    SETTINGS("Settings", Icons.Default.Settings),
}

@Composable
fun AppScaffold(
    viewModel: MainViewModel,
    message: String?,
    onMessageShown: () -> Unit,
    showOverlayRationale: Boolean,
    onDismissOverlayRationale: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRefresh: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    var showAccessibilityHelp by remember { mutableStateOf(false) }
    if (showAccessibilityHelp) {
        AlertDialog(
            onDismissRequest = { showAccessibilityHelp = false },
            title = { Text("Turn on auto-answer") },
            text = {
                Text(
                    "AnswerAI uses an Android accessibility service to tap the right option, type answers and press Submit for you. " +
                        "It only acts when you tap the ✓ button or turn on Auto-answer in Settings.\n\n" +
                        "1. Open Accessibility settings > Installed apps > AnswerAI auto-answer and turn it on.\n" +
                        "2. If Android says \"Restricted setting\", open App info, tap ⋮ (top right) > Allow restricted settings, then try step 1 again.",
                )
            },
            confirmButton = {
                TextButton(onClick = { showAccessibilityHelp = false; onOpenAccessibilitySettings() }) { Text("Accessibility settings") }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityHelp = false; onOpenAppInfo() }) { Text("App info") }
            },
        )
    }

    var selected by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            onMessageShown()
        }
    }

    if (showOverlayRationale) {
        AlertDialog(
            onDismissRequest = onDismissOverlayRationale,
            title = { Text("Allow floating window") },
            text = {
                Text(
                    "AnswerAI shows its answer in a small window above other apps, so you don't have to " +
                        "switch apps. Android requires you to enable \"Display over other apps\" for AnswerAI " +
                        "in system settings. Come back and press Start afterwards.",
                )
            },
            confirmButton = {
                TextButton(onClick = { onDismissOverlayRationale(); onOpenOverlaySettings() }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = onDismissOverlayRationale) { Text("Not now") } },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.title) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (Tab.entries[selected]) {
            Tab.HOME -> HomeScreen(
                viewModel, modifier, onStart, onStop,
                onOpenOverlaySettings, onOpenNotificationSettings,
                onOpenApiSettings = { selected = Tab.SETTINGS.ordinal },
                onSetUpAccessibility = { showAccessibilityHelp = true },
            )
            Tab.ASSISTANT -> AssistantScreen(viewModel, modifier, onRefresh)
            Tab.SETTINGS -> SettingsScreen(viewModel, modifier, onSetUpAccessibility = { showAccessibilityHelp = true })
        }
    }
}
