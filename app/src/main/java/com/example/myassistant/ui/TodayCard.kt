package com.example.myassistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.ResponsePanel
import com.example.myassistant.data.ReminderEntity
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

internal data class TodaySummary(val upcoming: Int, val overdue: Int, val next: Long?)

internal fun todaySummary(rows: List<ReminderEntity>, now: ZonedDateTime): TodaySummary {
    val start = now.toLocalDate().atStartOfDay(now.zone).toInstant().toEpochMilli()
    val end = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
    val today = rows.filter { !it.fired && it.triggerAt in start until end }
    val future = today.filter { it.triggerAt > now.toInstant().toEpochMilli() }
    return TodaySummary(future.size, today.size - future.size, future.minOfOrNull { it.triggerAt })
}

@Composable
internal fun TodayCard(
    name: String,
    reminders: List<ReminderEntity>,
    enabled: Boolean,
    onCommand: (String) -> Unit,
) {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = ZonedDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val summary = remember(reminders, now) { todaySummary(reminders, now) }
    val greeting = when (now.hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), style = MaterialTheme.typography.labelLarge, color = colors.secondary)
            Text(
                if (name.isBlank()) greeting else "$greeting, $name",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val next = summary.next?.let { Instant.ofEpochMilli(it).atZone(now.zone).format(DateTimeFormatter.ofPattern("h:mm a")) }
            val schedule = when {
                next != null -> "${summary.upcoming} upcoming · Next at $next"
                summary.overdue > 0 -> "No more scheduled today"
                else -> "No pending reminders today"
            }
            Text(
                schedule + if (summary.overdue > 0) " · ${summary.overdue} overdue" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = enabled, onClick = { onCommand("show my reminders for today") }) { Text("Today") }
                TextButton(enabled = enabled, onClick = { onCommand("daily briefing") }) { Text("Briefing") }
                TextButton(enabled = enabled, onClick = { onCommand("weather today") }) { Text("Weather") }
            }
        }
    }
}

@Composable
internal fun PanelHeading(panel: ResponsePanel) {
    val (icon, label) = when (panel) {
        ResponsePanel.REMINDERS -> AssistantIcon.HISTORY to "Reminders"
        ResponsePanel.ROUTINE -> AssistantIcon.CHECK to "Routine step"
        ResponsePanel.MEDIA -> AssistantIcon.WAVE to "Playback"
        ResponsePanel.WEATHER -> AssistantIcon.EXTERNAL_LINK to "Weather · Open-Meteo"
    }
    val ink = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistantGlyph(icon, Modifier.size(18.dp), ink)
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

internal fun panelActions(panel: ResponsePanel): List<Pair<String, String>> = when (panel) {
    ResponsePanel.REMINDERS -> listOf("Pending" to "show pending reminders", "Tomorrow" to "show my reminders for tomorrow")
    ResponsePanel.ROUTINE -> listOf("My routines" to "list my routines")
    ResponsePanel.MEDIA -> listOf("Previous" to "previous song", "Pause" to "pause the music", "Next" to "play next song")
    ResponsePanel.WEATHER -> listOf("Home forecast" to "weather tomorrow")
}

@Composable
internal fun PanelActions(panel: ResponsePanel, onCommand: (String) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        for ((label, command) in panelActions(panel)) {
            TextButton(onClick = { onCommand(command) }, modifier = Modifier.weight(1f)) { Text(label) }
        }
    }
}
