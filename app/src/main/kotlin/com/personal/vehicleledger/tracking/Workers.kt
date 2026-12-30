package com.personal.vehicleledger.tracking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pvl.domain.describe
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import com.personal.vehicleledger.data.db.NotificationDeliveryEntity
import com.pvl.domain.Recurrence
import com.pvl.domain.ReminderSeverity
import com.pvl.domain.ReminderSpec
import com.pvl.domain.Reminders
import com.pvl.domain.archive.SafeZip
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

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

internal fun selectAutoBackupFilesToPrune(
    files: List<Pair<String, String>>, // (id, displayName)
    prefix: String,
    retainCount: Int,
): List<String> {
    val keep = retainCount.coerceAtLeast(1)
    val owned = files
        .filter { (_, name) -> name.startsWith(prefix) && name.endsWith(".pvl.zip") }
        .sortedByDescending { (_, name) -> name }
    return if (owned.size > keep) owned.drop(keep).map { it.first } else emptyList()
}

private fun isTransientBackupError(err: com.pvl.domain.DomainError): Boolean = when (err) {
    is com.pvl.domain.DomainError.Offline -> true
    is com.pvl.domain.DomainError.ProviderError -> err.code == null || err.code == 429 || err.code!! >= 500
    else -> false
}

class CloudBackupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as VehicleLedgerApp
        val c = app.container
        val prefs = c.prefs.current()
        if (!prefs.cloudAutoBackup || prefs.cloudProvider == "NONE") return Result.success()
        val baos = ByteArrayOutputStream()
        val exportRes = c.backupEngine.exportToStream(baos, password = null)
        if (exportRes is com.pvl.domain.DomainResult.Err) {
            c.prefs.update { it.copy(lastCloudAutoBackupError = exportRes.error.describe()) }
            return Result.failure()
        }
        val filename = "pvl-auto-${LocalDate.now()}.pvl.zip"
        return when (val up = c.cloudBackup.uploadBackup(prefs.cloudProvider, filename, baos.toByteArray())) {
            is com.personal.vehicleledger.providers.ProviderResult.Ok -> {
                c.prefs.update {
                    it.copy(
                        lastCloudAutoBackupAt = java.time.Instant.now().toString(),
                        lastCloudAutoBackupError = null,
                    )
                }
                // Prune older app-created cloud backups only after the new upload succeeded
                val ls = c.cloudBackup.listBackups(prefs.cloudProvider)
                if (ls is com.personal.vehicleledger.providers.ProviderResult.Ok) {
                    val toDelete = selectAutoBackupFilesToPrune(
                        ls.value.map { it.id to it.name },
                        prefix = "pvl-auto-",
                        retainCount = prefs.cloudRetentionCount,
                    )
                    for (id in toDelete) {
                        runCatching { c.cloudBackup.deleteBackup(prefs.cloudProvider, id) }
                    }
                }
                Result.success()
            }
            is com.personal.vehicleledger.providers.ProviderResult.Err -> {
                c.prefs.update { it.copy(lastCloudAutoBackupError = up.error.describe()) }
                if (isTransientBackupError(up.error)) Result.retry() else Result.failure()
            }
        }
    }
}

class LocalAutoBackupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as VehicleLedgerApp
        val c = app.container
        val prefs = c.prefs.current()
        val treeStr = prefs.localAutoBackupTreeUri ?: return Result.success()
        if (!prefs.localAutoBackupEnabled) return Result.success()
        return try {
            val treeUri = Uri.parse(treeStr)
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val filename = "motoledger-auto-${LocalDate.now()}.pvl.zip"
            val docUri = DocumentsContract.createDocument(
                applicationContext.contentResolver,
                parentDocUri,
                "application/zip",
                filename,
            )
            if (docUri == null) {
                c.prefs.update { it.copy(lastLocalAutoBackupError = "Could not create backup file in selected folder.") }
                return Result.failure()
            }
            when (val res = c.backupEngine.exportToUri(docUri, password = null)) {
                is com.pvl.domain.DomainResult.Ok -> {
                    c.prefs.update {
                        it.copy(
                            lastLocalAutoBackupAt = java.time.Instant.now().toString(),
                            lastLocalAutoBackupError = null,
                        )
                    }
                    // Prune older app-created local backups only after the new backup succeeded
                    runCatching {
                        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
                        val existing = mutableListOf<Pair<String, String>>()
                        applicationContext.contentResolver.query(
                            childrenUri,
                            arrayOf(
                                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            ),
                            null, null, null,
                        )?.use { cur ->
                            while (cur.moveToNext()) {
                                val docId = cur.getString(0) ?: continue
                                val name = cur.getString(1) ?: continue
                                existing += docId to name
                            }
                        }
                        val toDelete = selectAutoBackupFilesToPrune(existing, "motoledger-auto-", prefs.localRetentionCount)
                        for (docId in toDelete) {
                            val delUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            runCatching { DocumentsContract.deleteDocument(applicationContext.contentResolver, delUri) }
                        }
                    }
                    Result.success()
                }
                is com.pvl.domain.DomainResult.Err -> {
                    runCatching { DocumentsContract.deleteDocument(applicationContext.contentResolver, docUri) }
                    c.prefs.update { it.copy(lastLocalAutoBackupError = res.error.describe()) }
                    Result.retry()
                }
            }
        } catch (se: SecurityException) {
            c.prefs.update { it.copy(lastLocalAutoBackupError = "Folder permission lost: ${se.message ?: "re-select folder"}") }
            Result.failure()
        } catch (t: Throwable) {
            c.prefs.update { it.copy(lastLocalAutoBackupError = t.message ?: "Local backup failed") }
            Result.retry()
        }
    }
}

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
        val networkConstraints = androidx.work.Constraints.Builder()
            .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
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
