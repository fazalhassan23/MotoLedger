package com.personal.vehicleledger.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Decides when to suggest a backup. The records exist only on this phone, so losing the phone
 * loses them all, but someone with a handful of entries or a recent backup should not be nagged.
 */
object BackupReminder {
    private const val MIN_ENTRIES = 10
    private const val MAX_BACKUP_AGE_DAYS = 30L

    sealed interface Status {
        data object NotNeeded : Status
        data object NeverBackedUp : Status
        data class Outdated(val days: Long) : Status
    }

    fun evaluate(
        prefs: AppPreferences,
        entryCount: Int,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Status {
        val snoozedUntil = prefs.backupReminderSnoozedUntil?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (entryCount < MIN_ENTRIES || (snoozedUntil != null && today < snoozedUntil)) return Status.NotNeeded
        val latest = listOfNotNull(prefs.lastManualBackupAt, prefs.lastLocalAutoBackupAt, prefs.lastCloudAutoBackupAt)
            .mapNotNull { runCatching { Instant.parse(it).atZone(zone).toLocalDate() }.getOrNull() }
            .maxOrNull() ?: return Status.NeverBackedUp
        val age = ChronoUnit.DAYS.between(latest, today)
        return if (age > MAX_BACKUP_AGE_DAYS) Status.Outdated(age) else Status.NotNeeded
    }
}
