package com.example.myassistant.service

import com.example.myassistant.data.ReminderEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderRestoreTest {
    private val pending = listOf(
        ReminderEntity(1, "water plants", 1000),
        ReminderEntity(2, "collect parcel", 2000),
    )

    @Test fun one_denied_alarm_does_not_drop_later_reminders() = runTest {
        val scheduled = mutableListOf<Long>()
        val failures = restoreReminderAlarms(pending) {
            if (it.id == 1L) throw SecurityException()
            scheduled += it.id
        }
        assertEquals(1, failures)
        assertEquals(listOf(2L), scheduled)
    }

    @Test fun cancellation_stops_the_restore_loop() = runTest {
        var count = 0
        val failure = runCatching {
            restoreReminderAlarms(pending) { count++; throw CancellationException() }
        }
        assertTrue(failure.exceptionOrNull() is CancellationException)
        assertEquals(1, count)
    }
}
