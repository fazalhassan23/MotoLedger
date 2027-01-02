package com.personal.vehicleledger.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object WorkScheduler {
    fun computeInitialDelayMinutes(now: LocalDateTime, reminderHour: Int): Long {
        val clampedHour = reminderHour.coerceIn(0, 23)
        var target = now.withHour(clampedHour).withMinute(0).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        return Duration.between(now, target).toMinutes().coerceAtLeast(1L)
    }

    fun scheduleReminderCheck(context: Context, reminderHour: Int, replaceExisting: Boolean = false) {
        val wm = WorkManager.getInstance(context)
        val delayMinutes = computeInitialDelayMinutes(LocalDateTime.now(), reminderHour)
        val policy = if (replaceExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        wm.enqueueUniquePeriodicWork(
            "pvl_reminders_daily",
            policy,
            PeriodicWorkRequestBuilder<ReminderCheckWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build(),
        )
    }

    fun scheduleAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        scheduleReminderCheck(context, reminderHour = 9, replaceExisting = false)
        wm.enqueueUniquePeriodicWork(
            "pvl_recurring_costs",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RecurringCostWorker>(12, TimeUnit.HOURS).build(),
        )
        val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        wm.enqueueUniquePeriodicWork(
            "pvl_cloud_backup",
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CloudBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .build(),
        )
        wm.enqueueUniquePeriodicWork(
            "pvl_local_saf_backup",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LocalAutoBackupWorker>(24, TimeUnit.HOURS).build(),
        )
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val act = intent.action ?: return
        if (act == Intent.ACTION_BOOT_COMPLETED || act == Intent.ACTION_TIMEZONE_CHANGED) {
            WorkScheduler.scheduleAll(context.applicationContext)
        }
    }
}
