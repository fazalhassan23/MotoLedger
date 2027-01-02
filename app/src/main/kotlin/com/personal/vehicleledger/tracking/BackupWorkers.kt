package com.personal.vehicleledger.tracking

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.personal.vehicleledger.VehicleLedgerApp
import com.personal.vehicleledger.providers.ProviderResult
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.describe
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate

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

private fun isTransientBackupError(err: DomainError): Boolean = when (err) {
    is DomainError.Offline -> true
    is DomainError.ProviderError -> err.code == null || err.code == 429 || err.code!! >= 500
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
        if (exportRes is DomainResult.Err) {
            c.prefs.update { it.copy(lastCloudAutoBackupError = exportRes.error.describe()) }
            return Result.failure()
        }
        val filename = "pvl-auto-${LocalDate.now()}.pvl.zip"
        return when (val up = c.cloudBackup.uploadBackup(prefs.cloudProvider, filename, baos.toByteArray())) {
            is ProviderResult.Ok -> {
                c.prefs.update {
                    it.copy(
                        lastCloudAutoBackupAt = Instant.now().toString(),
                        lastCloudAutoBackupError = null,
                    )
                }
                // Prune older app-created cloud backups only after the new upload succeeded
                val ls = c.cloudBackup.listBackups(prefs.cloudProvider)
                if (ls is ProviderResult.Ok) {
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
            is ProviderResult.Err -> {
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
                is DomainResult.Ok -> {
                    c.prefs.update {
                        it.copy(
                            lastLocalAutoBackupAt = Instant.now().toString(),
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
                is DomainResult.Err -> {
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
