package de.yurtemre.sonora.shared.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupReminderTest {
    private val day = 86_400_000L

    @Test
    fun isDue_respectsIntervalAndLastBackupTimestamp() {
        val now = 1_000L * day
        assertFalse(BackupReminder.isDue(BackupReminderInterval.Off, 0L, now))
        assertTrue(BackupReminder.isDue(BackupReminderInterval.Days30, 0L, now))
        assertFalse(BackupReminder.isDue(BackupReminderInterval.Days30, now - 29 * day, now))
        assertTrue(BackupReminder.isDue(BackupReminderInterval.Days30, now - 30 * day, now))
        assertFalse(BackupReminder.isDue(BackupReminderInterval.Days60, now - 45 * day, now))
        assertTrue(BackupReminder.isDue(BackupReminderInterval.Days60, now - 60 * day, now))
    }

    @Test
    fun daysSince_handlesNeverAndPositiveSpan() {
        assertNull(BackupReminder.daysSince(0L, 100 * day))
        assertEquals(12, BackupReminder.daysSince(88 * day, 100 * day))
    }

    @Test
    fun fromStorage_roundTripsAndDefaultsToOff() {
        BackupReminderInterval.entries.forEach {
            assertEquals(it, BackupReminderInterval.fromStorage(it.storageName))
        }
        assertEquals(BackupReminderInterval.Off, BackupReminderInterval.fromStorage(null))
        assertEquals(BackupReminderInterval.Off, BackupReminderInterval.fromStorage("unknown"))
    }
}
