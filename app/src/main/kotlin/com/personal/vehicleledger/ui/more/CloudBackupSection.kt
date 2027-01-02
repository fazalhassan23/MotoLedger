package com.personal.vehicleledger.ui.more

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.AppPreferences
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.RemoteBackupMeta
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.SwitchRow
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatInstant
import com.personal.vehicleledger.ui.components.humanizeCode
import com.pvl.domain.DomainResult
import com.pvl.domain.describe
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate

/** Direct upload to the person's own Google Drive or Dropbox app. Most people use the daily backup to a folder instead. */
@Composable
internal fun CloudBackupSection(vm: MainViewModel, prefs: AppPreferences, backup: BackupViewModel) {
    val provider = prefs.cloudProvider
    val capability = vm.container.cloudBackup.capability(provider)
    Text(
        "This needs your own developer app at Google or Dropbox. Most people don't need it: use the daily backup above and choose a synced folder.\nStatus: ${capability.label}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("NONE" to "Off", "DRIVE" to "Google Drive", "DROPBOX" to "Dropbox").forEach { (id, label) ->
            FilterChip(
                selected = provider == id,
                onClick = { vm.updatePrefs { it.copy(cloudProvider = id) } },
                label = { Text(label) },
            )
        }
    }
    if (provider == "DRIVE" || provider == "DROPBOX") {
        CloudSignIn(vm, provider, onStatus = { backup.status = it })
        SwitchRow(
            title = "Back up to the cloud automatically",
            supportingText = "Keeps the last ${prefs.cloudRetentionCount} copies.",
            checked = prefs.cloudAutoBackup,
            onCheckedChange = { auto -> vm.updatePrefs { it.copy(cloudAutoBackup = auto) } },
        )
        Text("Automatic cloud backups have no password.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        prefs.lastCloudAutoBackupAt?.let {
            Text("Last saved ${formatInstant(it, currentLocale())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        prefs.lastCloudAutoBackupError?.let {
            Text("The last cloud backup failed: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
        CloudCopies(vm, provider, connected = capability == ProviderCapability.READY, backup = backup)
    }
}

@Composable
private fun CloudSignIn(vm: MainViewModel, provider: String, onStatus: (String) -> Unit) {
    val context = LocalContext.current
    val clientIdKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
    val tokenKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN else SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN
    var clientId by remember(provider) { mutableStateOf(vm.container.creds.get(clientIdKey) ?: "") }
    var codeOrToken by remember(provider) { mutableStateOf("") }

    OutlinedTextField(
        value = clientId,
        onValueChange = { clientId = it },
        label = { Text("${humanizeCode(provider)} client ID") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = codeOrToken,
        onValueChange = { codeOrToken = it },
        label = { Text("Sign-in code or access token (optional)") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PrimaryButton(
            onClick = {
                if (clientId.isBlank()) {
                    onStatus("Enter your ${humanizeCode(provider)} client ID first.")
                } else {
                    val authUri = vm.container.cloudBackup.startPkceAuthorization(provider, clientId)
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, authUri)) }
                        .onFailure { onStatus("No browser was found to sign in with.") }
                }
            },
            modifier = Modifier.weight(1f),
        ) { Text("Sign in") }
        SecondaryButton(
            onClick = {
                if (clientId.isNotBlank()) vm.container.creds.put(clientIdKey, clientId.trim())
                val pasted = codeOrToken.trim()
                if (pasted.isNotEmpty()) {
                    vm.container.creds.put(tokenKey, pasted)
                    codeOrToken = ""
                    onStatus("${humanizeCode(provider)} token saved, encrypted on this phone.")
                } else {
                    onStatus("${humanizeCode(provider)} client ID saved, encrypted on this phone.")
                }
            },
        ) { Text("Save") }
    }
}

@Composable
private fun CloudCopies(vm: MainViewModel, provider: String, connected: Boolean, backup: BackupViewModel) {
    val scope = rememberCoroutineScope()
    val cloud = vm.container.cloudBackup
    var copies by remember(provider) { mutableStateOf<List<RemoteBackupMeta>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun run(work: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                work()
            } finally {
                busy = false
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PrimaryButton(
            enabled = !busy && connected,
            onClick = { run { backup.status = uploadBackup(vm, provider, backup.passwordOrNull) } },
            modifier = Modifier.weight(1f),
        ) { Text("Upload now") }
        SecondaryButton(
            enabled = !busy && connected,
            onClick = {
                run {
                    when (val found = cloud.listBackups(provider)) {
                        is ProviderResult.Ok -> {
                            copies = found.value
                            backup.status = if (copies.isEmpty()) "No backups there yet." else "Backups found: ${copies.size}"
                        }
                        is ProviderResult.Err -> {
                            copies = emptyList()
                            backup.status = found.error.describe()
                        }
                    }
                }
            },
        ) { Text("Show backups") }
        TextButton(onClick = {
            cloud.disconnect(provider)
            copies = emptyList()
            backup.status = "${humanizeCode(provider)} disconnected."
        }) { Text("Disconnect") }
    }

    copies.forEach { copy ->
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(copy.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text("${copy.modifiedTime ?: "-"} • ${copy.sizeBytes ?: 0} B", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = {
                    run {
                        when (val download = cloud.downloadBackup(provider, copy.id)) {
                            is ProviderResult.Ok -> backup.check(copy.name, download.value)
                            is ProviderResult.Err -> backup.status = download.error.describe()
                        }
                    }
                }) { Text("Restore") }
            }
        }
    }
}

/** Uploads a new backup and returns what to tell the person. */
private suspend fun uploadBackup(vm: MainViewModel, provider: String, password: String?): String {
    val container = vm.container
    val archive = ByteArrayOutputStream()
    val export = container.backupEngine.exportToStream(archive, password = password)
    if (export is DomainResult.Err) return export.error.describe()
    val name = "vehicle-ledger-${LocalDate.now()}.pvl.zip"
    return when (val upload = container.cloudBackup.uploadBackup(provider, name, archive.toByteArray())) {
        is ProviderResult.Ok -> {
            container.prefs.update { it.copy(lastManualBackupAt = Instant.now().toString()) }
            "Backup uploaded to ${humanizeCode(provider)}."
        }
        is ProviderResult.Err -> upload.error.describe()
    }
}
