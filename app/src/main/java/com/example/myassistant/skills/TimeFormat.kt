package com.example.myassistant.skills

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Shared spoken-time formatting for briefings and routines (pure java.time). */
private val briefingTimeFormat = DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a")

internal fun briefingTime(epochMillis: Long): String {
    val at = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    return briefingTimeFormat.format(at)
}
