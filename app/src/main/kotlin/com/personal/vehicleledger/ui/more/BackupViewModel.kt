package com.personal.vehicleledger.ui.more

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.vehicleledger.VehicleLedgerApp
import com.pvl.domain.DomainResult
import com.pvl.domain.backup.NativeManifest
import com.pvl.domain.describe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.time.Instant

/** A backup that was read and checked, waiting for the person to confirm replacing their records with it. */
class PendingRestore(val source: String, val bytes: ByteArray, val manifest: NativeManifest)

/**
 * Backup and restore with files. It outlives the backup screen while the phone turns or app lock covers it,
 * and a file that is being written is finished even if the screen is left.
 */
class BackupViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as VehicleLedgerApp).container
    private val resolver = app.contentResolver

    var password by mutableStateOf("")
    var status by mutableStateOf<String?>(null)
    var pendingRestore by mutableStateOf<PendingRestore?>(null)
    var hasRecoveryCopy by mutableStateOf(container.backupEngine.hasRecoveryCopy())
        private set

    /** Replacing the garage by an import also leaves a copy of the earlier records, which this view model isn't told about. */
    fun refreshRecoveryCopy() {
        hasRecoveryCopy = container.backupEngine.hasRecoveryCopy()
    }

    val passwordOrNull: String? get() = password.ifEmpty { null }

    /**
     * Saves a backup to the new, empty document at [uri]. [passwordExpected] says a password was typed when
     * the file was chosen: if Android closed the app since, it is gone, and saving without it would be wrong.
     */
    fun saveTo(uri: Uri, passwordExpected: Boolean) {
        val usedPassword = passwordOrNull
        status = "Saving the backup…"
        viewModelScope.launch {
            withContext(NonCancellable + Dispatchers.IO) {
                if (passwordExpected && usedPassword == null) {
                    deleteFailedBackup(uri)
                    status = "No backup was saved, because the app was closed meanwhile. Type the password and try again."
                    return@withContext
                }
                status = when (val result = container.backupEngine.exportToUri(uri, usedPassword)) {
                    is DomainResult.Ok -> {
                        container.prefs.update { it.copy(lastManualBackupAt = Instant.now().toString()) }
                        if (usedPassword == null) "Backup saved." else "Backup saved. You'll need the password to restore it."
                    }
                    is DomainResult.Err -> {
                        deleteFailedBackup(uri)
                        "No backup was saved. ${result.error.describe()}"
                    }
                }
            }
        }
    }

    /** Turns on the daily backup into the folder at [uri]. */
    fun saveDailyTo(uri: Uri) {
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        viewModelScope.launch {
            container.prefs.update { it.copy(localAutoBackupTreeUri = uri.toString(), localAutoBackupEnabled = true) }
            status = "Daily backup is on."
        }
    }

    fun read(uri: Uri) {
        status = null
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) status = "Could not open the backup file." else check("Local backup", bytes)
        }
    }

    suspend fun check(source: String, bytes: ByteArray) {
        when (val result = withContext(Dispatchers.IO) { container.backupEngine.inspectBytes(bytes, passwordOrNull) }) {
            is DomainResult.Ok -> pendingRestore = PendingRestore(source, bytes, result.value)
            is DomainResult.Err -> status = result.error.describe()
        }
    }

    fun restore(pending: PendingRestore, onRestored: () -> Unit) =
        replaceRecords("Backup restored.", onRestored) {
            container.backupEngine.restoreFromStream(ByteArrayInputStream(pending.bytes), passwordOrNull)
        }

    fun undoRestore(onRestored: () -> Unit) =
        replaceRecords("Your earlier records are back.", onRestored) { container.backupEngine.restoreFromRecoveryCopy() }

    private fun replaceRecords(done: String, onRestored: () -> Unit, replace: suspend () -> DomainResult<NativeManifest>) {
        pendingRestore = null
        status = "Restoring…"
        viewModelScope.launch {
            withContext(NonCancellable) {
                when (val result = replace()) {
                    is DomainResult.Ok -> {
                        refreshRecoveryCopy()
                        onRestored()
                        status = done
                    }
                    is DomainResult.Err -> status = result.error.describe()
                }
            }
        }
    }

    /** Leaves no empty or partial file behind that could be taken for a backup. */
    private fun deleteFailedBackup(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }
}
