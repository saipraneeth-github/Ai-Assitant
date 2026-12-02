package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
    val colors = MaterialTheme.colorScheme
    BackHandler { if (!saving) onClose() }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            Surface(color = colors.background) {
                Column(Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .semantics { contentDescription = "Back to assistant" }
                                .clickable(enabled = !saving, role = Role.Button, onClick = onClose),
                            contentAlignment = Alignment.Center,
                        ) {
                            AssistantGlyph(AssistantIcon.BACK, Modifier.size(20.dp), colors.onBackground)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Voice & language", style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
                            Text(
                                "Offline text-to-speech preferences",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val initial = saved
            if (initial == null) {
                Text("Loading voice settings…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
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

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("SPEECH LANGUAGE", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        VoiceSettingMenu(draft.languageTag, languages, !saving) { tag ->
                            if (tag != draft.languageTag) draft = draft.copy(languageTag = tag, voiceId = "")
                        }
                    }

                    HorizontalDivider(color = colors.outlineVariant)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("OFFLINE VOICE", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        val installed = voices
                        val options = listOf("" to "Automatic") + installed.orEmpty().map {
                            it.id to (it.locale.getDisplayName(Locale.ENGLISH) + " · " + it.id)
                        }
                        VoiceSettingMenu(draft.voiceId, options, !saving && installed != null) { id ->
                            draft = draft.copy(voiceId = id)
                        }
                        when {
                            installed == null -> Text(
                                "Checking installed offline voices…",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            installed.isEmpty() -> Text(
                                "Install an offline voice for this language in Android text-to-speech settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            draft.voiceId.isNotEmpty() && installed.none { it.id == draft.voiceId } -> Text(
                                "The saved voice is unavailable. MyAssistant will use an installed voice for this language.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    HorizontalDivider(color = colors.outlineVariant)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val percent = (draft.rate * 100).roundToInt()
                        val speedOptions = ((60..150 step 10).toList() + percent).distinct().sorted()
                            .map { it.toString() to "$it%" }
                        Text("SPEECH SPEED", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        VoiceSettingMenu(percent.toString(), speedOptions, !saving) { speed ->
                            draft = draft.copy(rate = speed.toInt() / 100f)
                        }
                    }
                }
            }

            if (saveError) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.errorContainer,
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
                ) {
                    Text(
                        "Couldn’t save voice settings. Try again.",
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                    )
                }
            }

            Button(
                enabled = !saving && draft != initial,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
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
            ) {
                Text(if (saving) "Saving…" else "Save changes")
            }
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
    val colors = MaterialTheme.colorScheme
    val label = choices.firstOrNull { it.first == selected }?.second ?: "Unavailable voice"
    Box {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, role = Role.DropdownList) { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                AssistantGlyph(AssistantIcon.CHEVRON_DOWN, Modifier.size(16.dp), colors.onSurfaceVariant)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            choices.forEach { (value, itemLabel) ->
                DropdownMenuItem(
                    text = { Text(itemLabel, style = MaterialTheme.typography.bodyMedium) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}
