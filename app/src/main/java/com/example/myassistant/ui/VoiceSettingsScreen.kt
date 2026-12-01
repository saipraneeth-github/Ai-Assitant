package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.voice.AndroidTtsEngine
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun VoiceSettingsScreen(viewModel: AssistantViewModel, onClose: () -> Unit) {
    val saved: SpeechPreferences? by viewModel.speechPreferences.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    BackHandler { if (!saving) onClose() }

    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onClose, enabled = !saving) { Text("Back to assistant") }
            Text("Voice settings", style = MaterialTheme.typography.headlineSmall)
            val initial = saved
            if (initial == null) {
                Text("Loading voice settings…")
                return@Column
            }

            var draft by remember(initial) { mutableStateOf(initial) }
            var voices by remember(draft.languageTag) {
                mutableStateOf<List<AndroidTtsEngine.OfflineVoice>?>(null)
            }
            LaunchedEffect(draft.languageTag) {
                voices = viewModel.offlineVoices(draft)
            }

            val languages = remember {
                listOf("" to "Device language") + SpeechPreferences.LANGUAGE_TAGS.map { tag ->
                    tag to Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)
                }
            }
            Text("Speech language", style = MaterialTheme.typography.titleMedium)
            VoiceSettingMenu(draft.languageTag, languages, !saving) { tag ->
                if (tag != draft.languageTag) draft = draft.copy(languageTag = tag, voiceId = "")
            }

            Text("Offline voice", style = MaterialTheme.typography.titleMedium)
            val installed = voices
            val options = listOf("" to "Automatic") + installed.orEmpty().map {
                it.id to (it.locale.getDisplayName(Locale.ENGLISH) + " · " + it.id)
            }
            VoiceSettingMenu(draft.voiceId, options, !saving && installed != null) { id ->
                draft = draft.copy(voiceId = id)
            }
            when {
                installed == null -> Text("Checking installed voices…")
                installed.isEmpty() -> Text("Install an offline voice for this language in Android text-to-speech settings.")
                draft.voiceId.isNotEmpty() && installed.none { it.id == draft.voiceId } ->
                    Text("The saved voice is unavailable. MyAssistant will use an installed voice for this language.")
            }

            val percent = (draft.rate * 100).roundToInt()
            val speedOptions = ((60..150 step 10).toList() + percent).distinct().sorted()
                .map { it.toString() to "$it%" }
            Text("Speech speed", style = MaterialTheme.typography.titleMedium)
            VoiceSettingMenu(percent.toString(), speedOptions, !saving) { speed ->
                draft = draft.copy(rate = speed.toInt() / 100f)
            }

            if (saveError) Text("Couldn’t save voice settings. Try again.", color = MaterialTheme.colorScheme.error)
            Button(
                enabled = !saving && draft != initial,
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = {
                    saving = true
                    saveError = false
                    scope.launch {
                        try {
                            viewModel.saveSpeechPreferences(draft)
                            onClose()
                        } catch (_: IOException) {
                            saveError = true
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text("Save") }
        }
    }
}

@Composable
private fun VoiceSettingMenu(
    selected: String,
    choices: List<Pair<String, String>>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(choices.firstOrNull { it.first == selected }?.second ?: "Unavailable voice")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            choices.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}
