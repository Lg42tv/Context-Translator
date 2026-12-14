package com.example.contextlite

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    var screen by rememberSaveable { mutableStateOf("main") }
    BackHandler(enabled = screen != "main") { screen = "main" }

    when (screen) {
        "settings" -> SettingsScreen(
            onlineVoice = vm.onlineVoice,
            onOnlineVoiceChange = { vm.updateOnlineVoice(it) },
            onBack = { screen = "main" },
        )
        "about" -> AboutScreen(onBack = { screen = "main" })
        else -> MainScreen(
            vm = vm,
            onOpenSettings = { screen = "settings" },
            onOpenAbout = { screen = "about" },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onlineVoice: Boolean,
    onOnlineVoiceChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOnlineVoiceChange(!onlineVoice) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Online pronunciation", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (onlineVoice) "On: using Reverso's voices" else "Off: using your phone's voice",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(checked = onlineVoice, onCheckedChange = onOnlineVoiceChange)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Online uses Reverso's data: the same voices as the Reverso website, downloaded from " +
                    "Reverso's servers. The word or sentence you listen to is sent to Reverso, and it " +
                    "needs an internet connection.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Off uses your phone's built-in text-to-speech. It works offline, but the language's " +
                    "voice must be installed on your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Languages Reverso has no voice for (Catalan, Danish, Thai, Vietnamese) always use " +
                    "the phone's voice. If the online voice fails, the phone's voice is used as a backup.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp)) {
            // Intentionally empty for now
        }
    }
}
