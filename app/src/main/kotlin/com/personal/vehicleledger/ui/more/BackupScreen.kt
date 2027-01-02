package com.personal.vehicleledger.ui.more

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.RemoteBackupMeta
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.LedgerTabRow
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.MoreDetailsToggle
import com.personal.vehicleledger.ui.components.PremiumCard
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

@Composable
fun BackupImportScreen(vm: MainViewModel, state: MainUiState, startOnBackup: Boolean = false, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(if (startOnBackup) 1 else 0) } // 0=Import, 1=Native Backup & Cloud
    Scaffold(
        topBar = {
            LedgerTopBar(title = stringResource(R.string.import_screen_title), onBack = onBack)
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).fillMaxSize()) {
            LedgerTabRow(listOf(stringResource(R.string.import_tab), stringResource(R.string.import_tab_backup)), selectedIndex = tab, onSelect = { tab = it })
            if (tab == 0) ImportTab(vm, state) else NativeBackupTab(vm, state)
        }
    }
}

@Composable
private fun NativeBackupTab(vm: MainViewModel, state: MainUiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backup = viewModel<BackupViewModel>()
    var passwordExpected by rememberSaveable { mutableStateOf(false) }
    var showCloud by rememberSaveable { mutableStateOf(state.prefs.cloudProvider != "NONE") }
    var showRecoveryConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { backup.refreshRecoveryCopy() }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) backup.saveTo(uri, passwordExpected)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backup.read(uri)
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Back up to a file", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Saves everything: vehicles, entries, trips, reminders, pictures and settings. Keep the file in cloud storage or on a computer, so you still have it if you lose this phone.", style = MaterialTheme.typography.bodySmall)

        OutlinedTextField(
            value = backup.password,
            onValueChange = { backup.password = it },
            label = { Text("Password (optional)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            supportingText = { Text("Locks the file. A forgotten password can't be recovered.") },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PrimaryButton(
                onClick = {
                    passwordExpected = backup.password.isNotEmpty()
                    exportLauncher.launch("vehicle-ledger-${LocalDate.now()}.pvl.zip")
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Back up now")
            }
            SecondaryButton(onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) }, modifier = Modifier.weight(1f)) {
                Text("Restore")
            }
        }

        if (backup.hasRecoveryCopy) {
            PremiumCard {
                Row(
                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Undo the last restore or replacement", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text("Goes back to the records you had before you restored a backup or replaced your garage.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SecondaryButton(onClick = { showRecoveryConfirm = true }) { Text("Undo") }
                }
            }
        }

        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) backup.saveDailyTo(uri)
        }
        PremiumCard {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Daily automatic backup", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text("Saves a copy to a folder you choose, and keeps the last ${state.prefs.localRetentionCount}. These copies have no password.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.prefs.lastLocalAutoBackupAt?.let {
                    Text("Last saved ${formatInstant(it, currentLocale())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                state.prefs.lastLocalAutoBackupError?.let {
                    Text("The last backup failed: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(onClick = { folderPicker.launch(null) }) { Text(if (state.prefs.localAutoBackupTreeUri == null) "Choose folder" else "Change folder") }
                    Switch(
                        checked = state.prefs.localAutoBackupEnabled,
                        enabled = state.prefs.localAutoBackupTreeUri != null,
                        onCheckedChange = { en -> scope.launch { vm.container.prefs.update { it.copy(localAutoBackupEnabled = en) } } },
                    )
                    Text(if (state.prefs.localAutoBackupEnabled) "On" else "Off", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        backup.status?.let {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Text(it, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        HorizontalDivider()
        val provider = state.prefs.cloudProvider
        val cloudCap = vm.container.cloudBackup.capability(provider)
        var clientIdInput by remember(provider) {
            val key = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
            mutableStateOf(if (provider == "NONE") "" else vm.container.creds.get(key) ?: "")
        }
        var manualTokenOrCode by remember(provider) { mutableStateOf("") }
        var remoteBackups by remember(provider) { mutableStateOf<List<RemoteBackupMeta>>(emptyList()) }
        var cloudBusy by remember { mutableStateOf(false) }

        MoreDetailsToggle(showCloud, "Advanced: connect Google Drive or Dropbox directly") { showCloud = !showCloud }
        if (!showCloud) return@Column
        Text("This needs your own developer app at Google or Dropbox. Most people don't need it: use the daily backup above and choose a synced folder.\nStatus: ${cloudCap.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("NONE" to "Off", "DRIVE" to "Google Drive", "DROPBOX" to "Dropbox").forEach { (id, lbl) ->
                FilterChip(
                    selected = provider == id,
                    onClick = { scope.launch { vm.container.prefs.update { it.copy(cloudProvider = id) } } },
                    label = { Text(lbl) },
                )
            }
        }

        if (provider == "DRIVE" || provider == "DROPBOX") {
            OutlinedTextField(
                value = clientIdInput,
                onValueChange = { clientIdInput = it },
                label = { Text("${humanizeCode(provider)} client ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = manualTokenOrCode,
                onValueChange = { manualTokenOrCode = it },
                label = { Text("Sign-in code or access token (optional)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryButton(
                    onClick = {
                        if (clientIdInput.isBlank()) {
                            backup.status = "Enter your ${humanizeCode(provider)} client ID first."
                            return@PrimaryButton
                        }
                        val authUri = vm.container.cloudBackup.startPkceAuthorization(provider, clientIdInput)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                        }.onFailure {
                            backup.status = "No browser was found to sign in with."
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Sign in") }
                SecondaryButton(
                    onClick = {
                        val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
                        val tokenKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN else SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN
                        if (clientIdInput.isNotBlank()) vm.container.creds.put(clientKey, clientIdInput.trim())
                        val pasted = manualTokenOrCode.trim()
                        if (pasted.isNotEmpty()) {
                            vm.container.creds.put(tokenKey, pasted)
                            manualTokenOrCode = ""
                            backup.status = "${humanizeCode(provider)} token saved, encrypted on this phone."
                        } else {
                            backup.status = "${humanizeCode(provider)} client ID saved, encrypted on this phone."
                        }
                    },
                ) { Text("Save") }
            }
            SwitchRow(
                title = "Back up to the cloud automatically",
                supportingText = "Keeps the last ${state.prefs.cloudRetentionCount} copies.",
                checked = state.prefs.cloudAutoBackup,
                onCheckedChange = { auto -> scope.launch { vm.container.prefs.update { it.copy(cloudAutoBackup = auto) } } },
            )
            Text("Automatic cloud backups have no password.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.prefs.lastCloudAutoBackupAt?.let {
                Text("Last saved ${formatInstant(it, currentLocale())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            state.prefs.lastCloudAutoBackupError?.let {
                Text("The last cloud backup failed: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryButton(
                    enabled = !cloudBusy && cloudCap == ProviderCapability.READY,
                    onClick = {
                        scope.launch {
                            cloudBusy = true
                            try {
                                val baos = ByteArrayOutputStream()
                                when (val exp = vm.container.backupEngine.exportToStream(baos, password = backup.passwordOrNull)) {
                                    is DomainResult.Ok -> {
                                        val fname = "vehicle-ledger-${LocalDate.now()}.pvl.zip"
                                        when (val up = vm.container.cloudBackup.uploadBackup(provider, fname, baos.toByteArray())) {
                                            is ProviderResult.Ok -> {
                                                vm.container.prefs.update { it.copy(lastManualBackupAt = Instant.now().toString()) }
                                                backup.status = "Backup uploaded to ${humanizeCode(provider)}."
                                            }
                                            is ProviderResult.Err -> backup.status = up.error.describe()
                                        }
                                    }
                                    is DomainResult.Err -> backup.status = exp.error.describe()
                                }
                            } finally {
                                cloudBusy = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Upload now") }
                SecondaryButton(
                    enabled = !cloudBusy && cloudCap == ProviderCapability.READY,
                    onClick = {
                        scope.launch {
                            cloudBusy = true
                            try {
                                when (val ls = vm.container.cloudBackup.listBackups(provider)) {
                                    is ProviderResult.Ok -> {
                                        remoteBackups = ls.value
                                        backup.status = if (ls.value.isEmpty()) "No backups there yet." else "Backups found: ${ls.value.size}"
                                    }
                                    is ProviderResult.Err -> {
                                        remoteBackups = emptyList()
                                        backup.status = ls.error.describe()
                                    }
                                }
                            } finally {
                                cloudBusy = false
                            }
                        }
                    },
                ) { Text("Show backups") }
                TextButton(onClick = {
                    vm.container.cloudBackup.disconnect(provider)
                    remoteBackups = emptyList()
                    backup.status = "${humanizeCode(provider)} disconnected."
                }) { Text("Disconnect") }
            }

            remoteBackups.forEach { rb ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rb.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text("${rb.modifiedTime ?: "-"} • ${rb.sizeBytes ?: 0} B", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            scope.launch {
                                cloudBusy = true
                                try {
                                    when (val dl = vm.container.cloudBackup.downloadBackup(provider, rb.id)) {
                                        is ProviderResult.Ok -> {
                                            backup.check(rb.name, dl.value)
                                        }
                                        is ProviderResult.Err -> backup.status = dl.error.describe()
                                    }
                                } finally {
                                    cloudBusy = false
                                }
                            }
                        }) { Text("Restore") }
                    }
                }
            }
        }
    }

    backup.pendingRestore?.let { pending ->
        val countsText = pending.manifest.counts.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        ConfirmDialog(
            title = "Replace everything with this backup?",
            body = "Source: ${pending.source}\nBackup date: ${pending.manifest.exportedAt}\nRecords: $countsText\n\nThis replaces all vehicles, entries, trips, reminders and settings on this phone. You can undo it afterwards.",
            confirmText = "Replace everything",
            destructive = true,
            onConfirm = {
                backup.restore(pending, onRestored = { vm.refreshWidgets() })
            },
            onDismiss = { backup.pendingRestore = null },
        )
    }

    if (showRecoveryConfirm) {
        ConfirmDialog(
            title = "Go back to your earlier records?",
            body = "This brings back the records you had just before the last restore or replacement. Anything added since then is lost.",
            confirmText = "Go back",
            destructive = true,
            onConfirm = {
                showRecoveryConfirm = false
                backup.undoRestore(onRestored = { vm.refreshWidgets() })
            },
            onDismiss = { showRecoveryConfirm = false },
        )
    }
}
