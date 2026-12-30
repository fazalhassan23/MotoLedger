package com.personal.vehicleledger.data

import com.personal.vehicleledger.data.BackupReminder.Status
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class BackupReminderTest {
    private val today = LocalDate.of(2026, 6, 30)

    private fun evaluate(prefs: AppPreferences, entries: Int = 10) = BackupReminder.evaluate(prefs, entries, today, ZoneOffset.UTC)

    @Test
    fun staysQuietUntilThereIsSomethingToLose() {
        assertEquals(Status.NotNeeded, evaluate(AppPreferences(), entries = 9))
        assertEquals(Status.NeverBackedUp, evaluate(AppPreferences(), entries = 10))
    }

    @Test
    fun anyKindOfRecentBackupCounts() {
        val old = "2026-01-01T00:00:00Z"
        val recent = "2026-06-20T00:00:00Z"
        assertEquals(Status.NotNeeded, evaluate(AppPreferences(lastManualBackupAt = recent)))
        assertEquals(Status.NotNeeded, evaluate(AppPreferences(lastManualBackupAt = old, lastLocalAutoBackupAt = recent)))
        assertEquals(Status.NotNeeded, evaluate(AppPreferences(lastManualBackupAt = old, lastCloudAutoBackupAt = recent)))
    }

    @Test
    fun remindsAfterThirtyDays() {
        assertEquals(Status.NotNeeded, evaluate(AppPreferences(lastManualBackupAt = "2026-05-31T12:00:00Z")))
        assertEquals(Status.Outdated(31), evaluate(AppPreferences(lastManualBackupAt = "2026-05-30T12:00:00Z")))
    }

    @Test
    fun notNowHidesItUntilTheSnoozeEnds() {
        assertEquals(Status.NotNeeded, evaluate(AppPreferences(backupReminderSnoozedUntil = "2026-07-01")))
        assertEquals(Status.NeverBackedUp, evaluate(AppPreferences(backupReminderSnoozedUntil = "2026-06-30")))
    }
}
