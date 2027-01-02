package com.personal.vehicleledger.tracking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import com.personal.vehicleledger.data.db.NotificationDeliveryEntity
import com.pvl.domain.ReminderSeverity
import com.pvl.domain.ReminderSpec
import com.pvl.domain.Reminders
import com.pvl.domain.archive.SafeZip
import java.time.LocalDate
import java.util.UUID

class ReminderCheckWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as VehicleLedgerApp
        val c = app.container
        val prefs = c.prefs.current()
        val today = LocalDate.now()
        val reminders = c.db.reminderDao().getActiveReminders()

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ActivityCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return Result.success()

        val byVehicle = reminders.groupBy { it.vehicleId }
        for ((vid, list) in byVehicle) {
            if (vid in prefs.mutedVehicleIds) continue
            val latestOdo = c.repo.latestValidOdoM(vid)
            val dueOrUrgent = list.filter { r ->
                val snoozed = r.snoozeUntilMs != null && r.snoozeUntilMs > System.currentTimeMillis()
                if (snoozed) return@filter false
                val spec = ReminderSpec(
                    dueDate = r.dueDate?.let(LocalDate::parse),
                    dueOdoM = r.dueOdoM,
                    warningDays = r.warningDays,
                    warningDistanceM = r.warningDistanceM,
                    anchorDate = r.anchorDate?.let(LocalDate::parse),
                    anchorOdoM = r.anchorOdoM,
                    repeatMonths = r.repeatMonths,
                    repeatDistanceM = r.repeatDistanceM,
                )
                val state = Reminders.evaluate(spec, today, latestOdo)
                state.severity == ReminderSeverity.DUE || state.severity == ReminderSeverity.URGENT
            }
            if (dueOrUrgent.isEmpty()) continue
            val stateHash = SafeZip.sha256(dueOrUrgent.joinToString("|") { "${it.id}:${it.occurrence}" }.toByteArray())
            val inserted = c.db.reminderDao().insertNotificationDelivery(
                NotificationDeliveryEntity(
                    id = UUID.randomUUID().toString(),
                    vehicleId = vid,
                    localDate = today.toString(),
                    kind = "REMINDER_DAILY",
                    stateHash = stateHash,
                    deliveredMs = System.currentTimeMillis(),
                )
            )
            if (inserted != -1L) {
                postGroupedReminderNotification(applicationContext, vid, dueOrUrgent.size, dueOrUrgent.first().title)
            }
        }
        return Result.success()
    }

    private fun postGroupedReminderNotification(context: Context, vehicleId: String, count: Int, firstTitle: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chId = "pvl_reminders"
        if (nm.getNotificationChannel(chId) == null) {
            nm.createNotificationChannel(NotificationChannel(chId, "Maintenance Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val pi = PendingIntent.getActivity(
            context, vehicleId.hashCode(),
            Intent(context, MainActivity::class.java).apply { data = Uri.parse("pvl://reminders") },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (count == 1) firstTitle else "$firstTitle (+${count - 1} more)"
        val notif = NotificationCompat.Builder(context, chId)
            .setSmallIcon(R.drawable.ic_notif_reminder)
            .setContentTitle("Maintenance Due")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(4200 + (vehicleId.hashCode() and 0xFF), notif)
    }
}

class RecurringCostWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as VehicleLedgerApp
        app.container.repo.postDueRecurringCosts(LocalDate.now())
        return Result.success()
    }
}
