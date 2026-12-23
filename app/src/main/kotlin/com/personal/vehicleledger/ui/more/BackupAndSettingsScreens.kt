package com.personal.vehicleledger.ui.more

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import com.personal.vehicleledger.ui.components.MoreDetailsToggle
import com.personal.vehicleledger.ui.components.formatInstant
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.BuildConfig
import com.personal.vehicleledger.data.HomeLayout
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.ConflictChoice
import com.personal.vehicleledger.importexport.ImportMode
import com.personal.vehicleledger.importexport.ImportPreview
import com.personal.vehicleledger.importexport.ReconciliationReport
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.RemoteBackupMeta
import com.personal.vehicleledger.support.FeedbackDiagnostics
import com.personal.vehicleledger.support.FeedbackKind
import com.personal.vehicleledger.tracking.WorkScheduler
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.LedgerTabRow
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.SettingsSection
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.SwitchRow
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeStatus
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.DomainResult
import com.pvl.domain.describe
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowStatus
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val PRIVACY_POLICY_URL = "https://github.com/fazalhassan23/MotoLedger/blob/main/PRIVACY.md"

@Composable
fun BackupImportScreen(vm: MainViewModel, state: MainUiState, startOnBackup: Boolean = false, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(if (startOnBackup) 1 else 0) } // 0=Fuelio Import, 1=Native Backup & Cloud
    Scaffold(
        topBar = {
            LedgerTopBar(title = "Backup & Migration", onBack = onBack)
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).fillMaxSize()) {
            LedgerTabRow(listOf("Fuelio Import", "Native & Cloud"), selectedIndex = tab, onSelect = { tab = it })
            if (tab == 0) FuelioImportTab(vm, state) else NativeBackupTab(vm, state)
        }
    }
}

@Composable
private fun FuelioImportTab(vm: MainViewModel, state: MainUiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currency by remember { mutableStateOf(state.prefs.defaultCurrency) }
    var timezone by remember { mutableStateOf(state.prefs.defaultTimezone) }
    var decimalComma by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(ImportMode.MERGE) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var report by remember { mutableStateOf<ReconciliationReport?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var conflictChoices by remember { mutableStateOf<Map<String, ConflictChoice>>(emptyMap()) }
    var showReplaceConfirm by remember { mutableStateOf(false) }
    val history by vm.container.db.importBackupDao().observeSessions().collectAsState(initial = emptyList())

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                errorMsg = null
                report = null
                busyMessage = "Scanning Fuelio archive & verifying integrity…"
                try {
                    when (val res = vm.inspectFuelioUri(uri, MappingOptions(currency = currency, zone = timezone, decimalComma = decimalComma))) {
                        is DomainResult.Ok -> preview = res.value
                        is DomainResult.Err -> errorMsg = res.error.describe()
                    }
                } finally {
                    busyMessage = null
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Local-Only Fuelio Migration", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Select a Fuelio full ZIP backup (.fuelio.zip / .fuelio) or CSV via Android file picker. All processing stays offline on this device.", style = MaterialTheme.typography.bodySmall)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = currency, onValueChange = { currency = it.uppercase().take(3) }, label = { Text("Currency") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = timezone, onValueChange = { timezone = it }, label = { Text("Timezone") }, modifier = Modifier.weight(2f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = decimalComma, onCheckedChange = { decimalComma = it })
            Text("Semicolon / Decimal Comma CSV")
        }

        PrimaryButton(
            onClick = { filePicker.launch(arrayOf("*/*")) },
            enabled = busyMessage == null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.UploadFile, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Choose Fuelio ZIP / CSV")
        }

        busyMessage?.let { msg ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        errorMsg?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(it, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }

        preview?.let { pv ->
            val counts = pv.classifiedOutcomes.groupingBy { it.effectiveStatus }.eachCount()
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val tripCount = pv.scanned.csvFiles.sumOf { it.trips.size }
                    Text("Preview: ${pv.sourceName}", fontWeight = FontWeight.Bold)
                    Text("SHA-256: ${pv.scanned.sourceHash.take(16)}…", style = MaterialTheme.typography.bodySmall)
                    Text("Files: ${pv.scanned.csvFiles.size} CSV, ${pv.scanned.mediaAssets.size} media, ${pv.scanned.gpxCandidates.size} GPX, ${pv.scanned.routeTracks.size} routes, $tripCount trips, ${pv.scanned.unknownMembers.size} archived unknowns")
                    Text("Rows: Ready=${counts[RowStatus.READY] ?: 0}, Dup=${counts[RowStatus.DUPLICATE] ?: 0}, Conflict=${counts[RowStatus.CONFLICT] ?: 0}, Invalid=${counts[RowStatus.INVALID] ?: 0}, Archived=${counts[RowStatus.ARCHIVED] ?: 0}")

                    val conflicts = pv.classifiedOutcomes.filter { it.effectiveStatus == RowStatus.CONFLICT && it.outcome.sourceKey != null }
                    if (conflicts.isNotEmpty()) {
                        Text("Conflicts (${conflicts.size}):", fontWeight = FontWeight.SemiBold)
                        conflicts.take(5).forEach { c ->
                            val key = c.outcome.sourceKey!!
                            val cur = conflictChoices[key] ?: ConflictChoice.KEEP_LOCAL
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${c.outcome.section} #${c.outcome.recordNo}: ${c.conflictReason}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                FilterChip(selected = cur == ConflictChoice.USE_SOURCE, onClick = { conflictChoices = conflictChoices + (key to ConflictChoice.USE_SOURCE) }, label = { Text("Source") })
                                FilterChip(selected = cur == ConflictChoice.KEEP_LOCAL, onClick = { conflictChoices = conflictChoices + (key to ConflictChoice.KEEP_LOCAL) }, label = { Text("Local") })
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = mode == ImportMode.MERGE, onClick = { mode = ImportMode.MERGE }, label = { Text("Merge (Safe)") })
                        FilterChip(selected = mode == ImportMode.REPLACE, onClick = { mode = ImportMode.REPLACE }, label = { Text("Replace Garage") })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            onClick = {
                                if (mode == ImportMode.REPLACE) showReplaceConfirm = true
                                else scope.launch {
                                    busyMessage = "Importing vehicles, logs, trips & media…"
                                    try {
                                        when (val res = vm.commitFuelio(ApprovedImportPlan(pv, mode, conflictResolutions = conflictChoices, allowUnresolved = true))) {
                                            is DomainResult.Ok -> { report = res.value; preview = null; vm.notify("Import committed") }
                                            is DomainResult.Err -> errorMsg = res.error.describe()
                                        }
                                    } finally {
                                        busyMessage = null
                                    }
                                }
                            },
                            enabled = busyMessage == null,
                            modifier = Modifier.weight(1f),
                        ) { Text("Commit Import") }
                        SecondaryButton(
                            onClick = { preview = null; vm.notify("Import cancelled; ledger unchanged") },
                            enabled = busyMessage == null,
                        ) { Text("Cancel") }
                    }
                }
            }
        }

        report?.let { r ->
            val repText = vm.container.importEngine.formatReconciliationText(r)
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(repText, style = MaterialTheme.typography.bodySmall)
                    PrimaryButton(onClick = {
                        val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "fuelio_reconciliation.txt", "text/plain") { out ->
                            out.write(repText.toByteArray(Charsets.UTF_8))
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Reconciliation Report"))
                    }) { Text("Export Reconciliation Report") }
                }
            }
        }

        if (history.isNotEmpty()) {
            HorizontalDivider()
            Text("Import History (${history.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            history.take(8).forEach { sess ->
                val whenStr = runCatching {
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(sess.createdMs), ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                }.getOrDefault("")
                PremiumCard {
                    Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(sess.sourceName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("$whenStr • ${sess.adapterVersion}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val (bg, fg) = if (sess.status == "COMMITTED") {
                            LedgerTheme.colors.economy.container to LedgerTheme.colors.economy.content
                        } else {
                            LedgerTheme.colors.neutral.container to LedgerTheme.colors.neutral.content
                        }
                        StatusPill(humanizeStatus(sess.status), bg, fg)
                    }
                }
            }
        }
    }

    if (showReplaceConfirm && preview != null) {
        ConfirmDialog(
            title = "Replace Existing Garage?",
            body = "A pre-import snapshot will be created, then existing records will be replaced by this import.",
            confirmText = "Replace & Import",
            destructive = true,
            onConfirm = {
                val pv = preview!!
                showReplaceConfirm = false
                scope.launch {
                    busyMessage = "Backing up existing data & replacing garage…"
                    try {
                        when (val res = vm.commitFuelio(ApprovedImportPlan(pv, ImportMode.REPLACE, conflictResolutions = conflictChoices, allowUnresolved = true))) {
                            is DomainResult.Ok -> { report = res.value; preview = null; vm.notify("Replace import committed") }
                            is DomainResult.Err -> errorMsg = res.error.describe()
                        }
                    } finally {
                        busyMessage = null
                    }
                }
            },
            onDismiss = { showReplaceConfirm = false },
        )
    }
}

@Composable
private fun NativeBackupTab(vm: MainViewModel, state: MainUiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showCloud by rememberSaveable { mutableStateOf(state.prefs.cloudProvider != "NONE") }
    var pendingRestore by remember { mutableStateOf<Triple<String, ByteArray, com.pvl.domain.backup.NativeManifest>?>(null) }
    var showRecoveryConfirm by remember { mutableStateOf(false) }
    var hasRecoveryCopy by remember { mutableStateOf(vm.container.backupEngine.hasRecoveryCopy()) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            scope.launch {
                when (val res = vm.container.backupEngine.exportToUri(uri, password.ifEmpty { null })) {
                    is DomainResult.Ok -> {
                        vm.container.prefs.update { it.copy(lastManualBackupAt = Instant.now().toString()) }
                        statusMsg = if (password.isEmpty()) "Backup saved." else "Backup saved. You'll need the password to restore it."
                    }
                    is DomainResult.Err -> statusMsg = res.error.describe()
                }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val input = context.contentResolver.openInputStream(uri)
                if (input == null) {
                    statusMsg = "Could not open backup file"
                } else {
                    val bytes = input.use { it.readBytes() }
                    when (val insp = vm.container.backupEngine.inspectBytes(bytes, password.ifEmpty { null })) {
                        is DomainResult.Ok -> pendingRestore = Triple("Local backup", bytes, insp.value)
                        is DomainResult.Err -> statusMsg = insp.error.describe()
                    }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Back up to a file", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Saves everything: vehicles, entries, trips, reminders, pictures and settings. Keep the file in cloud storage or on a computer, so you still have it if you lose this phone.", style = MaterialTheme.typography.bodySmall)

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password (optional)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            supportingText = { Text("Locks the file. A forgotten password can't be recovered.") },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PrimaryButton(onClick = { exportLauncher.launch("vehicle-ledger-${LocalDate.now()}.pvl.zip") }, modifier = Modifier.weight(1f)) {
                Text("Back up now")
            }
            SecondaryButton(onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) }, modifier = Modifier.weight(1f)) {
                Text("Restore")
            }
        }

        if (hasRecoveryCopy) {
            PremiumCard {
                Row(
                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Undo the last restore", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text("Goes back to the records you had before it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SecondaryButton(onClick = { showRecoveryConfirm = true }) { Text("Undo") }
                }
            }
        }

        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                scope.launch {
                    vm.container.prefs.update { it.copy(localAutoBackupTreeUri = uri.toString(), localAutoBackupEnabled = true) }
                    statusMsg = "Daily backup is on."
                }
            }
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

        statusMsg?.let {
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
                            statusMsg = "Enter your ${humanizeCode(provider)} client ID first."
                            return@PrimaryButton
                        }
                        val authUri = vm.container.cloudBackup.startPkceAuthorization(provider, clientIdInput)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                        }.onFailure {
                            statusMsg = "No browser was found to sign in with."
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
                            statusMsg = "${humanizeCode(provider)} token saved, encrypted on this phone."
                        } else {
                            statusMsg = "${humanizeCode(provider)} client ID saved, encrypted on this phone."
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
                                when (val exp = vm.container.backupEngine.exportToStream(baos, password = password.ifEmpty { null })) {
                                    is DomainResult.Ok -> {
                                        val fname = "vehicle-ledger-${LocalDate.now()}.pvl.zip"
                                        when (val up = vm.container.cloudBackup.uploadBackup(provider, fname, baos.toByteArray())) {
                                            is ProviderResult.Ok -> {
                                                vm.container.prefs.update { it.copy(lastManualBackupAt = Instant.now().toString()) }
                                                statusMsg = "Backup uploaded to ${humanizeCode(provider)}."
                                            }
                                            is ProviderResult.Err -> statusMsg = up.error.describe()
                                        }
                                    }
                                    is DomainResult.Err -> statusMsg = exp.error.describe()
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
                                        statusMsg = if (ls.value.isEmpty()) "No backups there yet." else "Backups found: ${ls.value.size}"
                                    }
                                    is ProviderResult.Err -> {
                                        remoteBackups = emptyList()
                                        statusMsg = ls.error.describe()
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
                    statusMsg = "${humanizeCode(provider)} disconnected."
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
                                            when (val insp = vm.container.backupEngine.inspectBytes(dl.value, password.ifEmpty { null })) {
                                                is DomainResult.Ok -> pendingRestore = Triple(rb.name, dl.value, insp.value)
                                                is DomainResult.Err -> statusMsg = insp.error.describe()
                                            }
                                        }
                                        is ProviderResult.Err -> statusMsg = dl.error.describe()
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

    pendingRestore?.let { (sourceLabel, bytes, manifest) ->
        val countsText = manifest.counts.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        ConfirmDialog(
            title = "Replace everything with this backup?",
            body = "Source: $sourceLabel\nBackup date: ${manifest.exportedAt}\nRecords: $countsText\n\nThis replaces all vehicles, entries, trips, reminders and settings on this phone. You can undo it afterwards.",
            confirmText = "Replace everything",
            destructive = true,
            onConfirm = {
                pendingRestore = null
                scope.launch {
                    when (val res = vm.container.backupEngine.restoreFromStream(ByteArrayInputStream(bytes), password.ifEmpty { null })) {
                        is DomainResult.Ok -> {
                            hasRecoveryCopy = vm.container.backupEngine.hasRecoveryCopy()
                            vm.refreshWidgets()
                            statusMsg = "Backup restored."
                        }
                        is DomainResult.Err -> statusMsg = res.error.describe()
                    }
                }
            },
            onDismiss = { pendingRestore = null },
        )
    }

    if (showRecoveryConfirm) {
        ConfirmDialog(
            title = "Undo the last restore?",
            body = "This brings back the records you had just before it. Anything added since then is lost.",
            confirmText = "Undo restore",
            destructive = true,
            onConfirm = {
                showRecoveryConfirm = false
                scope.launch {
                    when (val res = vm.container.backupEngine.restoreFromRecoveryCopy()) {
                        is DomainResult.Ok -> {
                            vm.refreshWidgets()
                            statusMsg = "Your earlier records are back."
                        }
                        is DomainResult.Err -> statusMsg = res.error.describe()
                    }
                }
            },
            onDismiss = { showRecoveryConfirm = false },
        )
    }
}

/** One setting picked from a few [options], shown as wrapping chips under its [title]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceSetting(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}

@Composable
private fun ReminderHourSetting(hour: Int, onHourChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Daily reminder check", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = { onHourChange(hour - 1) }, enabled = hour > 0) {
            Icon(Icons.Default.Remove, contentDescription = "One hour earlier")
        }
        Text("%02d:00".format(hour), fontWeight = FontWeight.SemiBold)
        IconButton(onClick = { onHourChange(hour + 1) }, enabled = hour < 23) {
            Icon(Icons.Default.Add, contentDescription = "One hour later")
        }
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = state.prefs
    var orsKey by remember { mutableStateOf(vm.container.creds.get(SecureCredentialStore.KEY_ORS_API_KEY) ?: "") }
    var feedUrl by remember(prefs.customPriceFeedUrl) { mutableStateOf(prefs.customPriceFeedUrl) }
    var matrixVersion by remember { mutableIntStateOf(0) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var showResetPrefsConfirm by remember { mutableStateOf(false) }
    var lastCrash by remember { mutableStateOf(vm.container.crashReports.readLastCrash()) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackKind by remember { mutableStateOf(FeedbackKind.BUG) }
    var feedbackTitle by remember { mutableStateOf("") }
    var feedbackDetails by remember { mutableStateOf("") }
    var includeDiagnostics by remember { mutableStateOf(true) }
    var attachCrashLog by remember { mutableStateOf(false) }
    val dynamicColorsSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val matrix = remember(prefs, matrixVersion) { vm.capabilityMatrix() }

    Scaffold(
        topBar = {
            LedgerTopBar(title = "Settings & help", onBack = onBack)
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsSection("Appearance") {
                ChoiceSetting(
                    title = "Theme",
                    options = listOf("SYSTEM", "LIGHT", "DARK"),
                    selected = prefs.themeMode,
                    label = ::humanizeCode,
                    onSelect = { mode -> scope.launch { vm.container.prefs.update { it.copy(themeMode = mode) } } },
                )
                ChoiceSetting(
                    title = "Home layout",
                    options = HomeLayout.entries,
                    selected = HomeLayout.fromStored(prefs.homeLayout),
                    label = HomeLayout::label,
                    onSelect = { layout -> scope.launch { vm.container.prefs.update { it.copy(homeLayout = layout.id) } } },
                )
                ChoiceSetting(
                    title = "Language",
                    options = listOf("en", "bn"),
                    selected = prefs.localeTag,
                    label = { if (it == "bn") "বাংলা" else "English" },
                    onSelect = { tag -> scope.launch { vm.container.prefs.update { it.copy(localeTag = tag) } } },
                )
                SwitchRow(
                    title = "Match wallpaper colours",
                    supportingText = if (dynamicColorsSupported) "Uses Android's Material You palette." else "Requires Android 12+",
                    checked = prefs.dynamicColors && dynamicColorsSupported,
                    enabled = dynamicColorsSupported,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(dynamicColors = v) } } },
                )
            }

            SettingsSection("Privacy & security") {
                SwitchRow(
                    title = "Hide money amounts",
                    supportingText = "In the app and on widgets.",
                    checked = prefs.privacyMode,
                    onCheckedChange = { v ->
                        scope.launch {
                            vm.container.prefs.update { it.copy(privacyMode = v) }
                            vm.refreshWidgets()
                        }
                    },
                )
                SwitchRow(
                    title = "App lock",
                    supportingText = "Asks for your fingerprint, face or screen lock.",
                    checked = prefs.biometricLock,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(biometricLock = v) } } },
                )
            }

            SettingsSection("Widgets, reminders & trips") {
                val activeVehicles = remember(state.vehicles) { state.vehicles.filter { it.archived == 0 } }
                if (activeVehicles.isNotEmpty()) {
                    ChoiceSetting(
                        title = "Vehicle shown on widgets",
                        options = listOf<String?>(null) + activeVehicles.map { it.id },
                        selected = prefs.pinnedWidgetVehicleId,
                        label = { id -> activeVehicles.firstOrNull { it.id == id }?.name ?: "Same as in the app" },
                        onSelect = { id ->
                            scope.launch {
                                vm.container.prefs.update { it.copy(pinnedWidgetVehicleId = id) }
                                vm.refreshWidgets()
                            }
                        },
                    )
                }
                ReminderHourSetting(hour = prefs.reminderHour) { hour ->
                    scope.launch {
                        vm.container.prefs.update { it.copy(reminderHour = hour) }
                        WorkScheduler.scheduleReminderCheck(context, hour, replaceExisting = true)
                    }
                }
                state.activeVehicle?.let { v ->
                    SwitchRow(
                        title = "Mute reminder alerts for ${v.name}",
                        checked = v.id in prefs.mutedVehicleIds,
                        onCheckedChange = { mute ->
                            scope.launch {
                                vm.container.prefs.update { cur ->
                                    val next = if (mute) cur.mutedVehicleIds + v.id else cur.mutedVehicleIds - v.id
                                    cur.copy(mutedVehicleIds = next)
                                }
                            }
                        },
                    )
                }
                SwitchRow(
                    title = "Add recorded trips to the odometer",
                    checked = prefs.autoOdoOnTrip,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(autoOdoOnTrip = v) } } },
                )
            }

            SettingsSection("Online services (off unless you turn them on)") {
                SwitchRow(
                    title = "Weather for fill-ups",
                    supportingText = "From Open-Meteo.",
                    checked = prefs.weatherOptIn,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(weatherOptIn = v) } } },
                )
                SwitchRow(
                    title = "Find nearby stations",
                    supportingText = "From Overpass / OpenStreetMap.",
                    checked = prefs.stationOverpassOptIn,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(stationOverpassOptIn = v) } } },
                )
            }
            MoreDetailsToggle(showAdvanced, "Advanced: route planning key, price feed and service status") { showAdvanced = !showAdvanced }
            if (showAdvanced) {
                OutlinedTextField(
                    value = orsKey,
                    onValueChange = { orsKey = it },
                    label = { Text("OpenRouteService key (stored encrypted)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = feedUrl,
                    onValueChange = { feedUrl = it },
                    label = { Text("Fuel price feed address (https)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                PrimaryButton(onClick = {
                    vm.container.creds.put(SecureCredentialStore.KEY_ORS_API_KEY, orsKey)
                    matrixVersion++
                    scope.launch { vm.container.prefs.update { it.copy(customPriceFeedUrl = feedUrl.trim()) } }
                    vm.notify("Saved")
                }) { Text("Save") }

                // Capability Matrix
                Text("Service status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                matrix.forEach { cap ->
                    val (bg, fg) = when (cap.status) {
                        ProviderCapability.READY -> LedgerTheme.colors.economy.container to LedgerTheme.colors.economy.content
                        ProviderCapability.OPT_IN_DISABLED, ProviderCapability.NOT_CONFIGURED -> LedgerTheme.colors.fuel.container to LedgerTheme.colors.fuel.content
                        else -> LedgerTheme.colors.neutral.container to LedgerTheme.colors.neutral.content
                    }
                    PremiumCard {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${cap.feature} — ${cap.provider}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            StatusPill(cap.status.label, bg, fg)
                            Text(cap.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            HorizontalDivider()
            Text("Feedback", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (lastCrash != null) {
                PremiumCard {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "MotoLedger closed unexpectedly",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            "Details of the crash are saved on this phone. You can send them with a bug report, or dismiss them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                onClick = {
                                    feedbackKind = FeedbackKind.BUG
                                    feedbackTitle = "Crash report"
                                    attachCrashLog = true
                                    showFeedbackDialog = true
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Send report") }
                            SecondaryButton(
                                onClick = {
                                    vm.container.crashReports.clearLastCrash()
                                    lastCrash = null
                                },
                            ) { Text("Dismiss") }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryButton(
                    onClick = { showFeedbackDialog = true },
                    modifier = Modifier.weight(1f),
                ) { Text("Report a problem") }
                SecondaryButton(
                    onClick = {
                        val capSummary = matrix.map { "${it.feature}=${it.status.name}" }
                        val diag = FeedbackDiagnostics.buildDiagnosticBlock(
                            localeTag = prefs.localeTag,
                            themeMode = prefs.themeMode,
                            capabilitySummary = capSummary,
                        )
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("MotoLedger Diagnostics", diag))
                        vm.notify("Device info copied")
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Copy device info") }
            }

            HorizontalDivider()
            Text("Good to know", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "• Fuel economy is measured from one full tank to the next, so it appears after your second full fill-up. Partial fills in between are counted.\n" +
                    "• If you forgot to log a fill-up, say so on the next one. That stretch is then left out instead of guessed.\n" +
                    "• Your records stay on this phone unless you export them or turn on an online service. There is no account.\n" +
                    "• Receipt and odometer photos are read on this phone by Google ML Kit. The photos aren't sent to Google, but ML Kit sends it technical data about its own use.\n" +
                    "• MotoLedger ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(
                onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))) }
                        .onFailure { vm.notify("No browser was found to open the privacy policy.") }
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) { Text("Privacy policy") }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    onClick = { showResetPrefsConfirm = true },
                    modifier = Modifier.weight(1f),
                ) { Text("Reset settings") }
                PrimaryButton(
                    onClick = { showWipeConfirm = true },
                    destructive = true,
                    modifier = Modifier.weight(1f),
                ) { Text("Delete all data") }
            }
        }
    }

    if (showResetPrefsConfirm) {
        ConfirmDialog(
            title = "Reset all settings?",
            body = "Theme, language, reminder time and online services go back to how they started, and automatic backups are turned off. Your vehicles and entries are kept.",
            confirmText = "Reset settings",
            destructive = true,
            onConfirm = {
                showResetPrefsConfirm = false
                scope.launch {
                    vm.container.prefs.resetToDefaults()
                    WorkScheduler.scheduleReminderCheck(context, reminderHour = 9, replaceExisting = true)
                    vm.refreshWidgets()
                    matrixVersion++
                    vm.notify("Settings reset. Automatic backups are off.")
                }
            },
            onDismiss = { showResetPrefsConfirm = false },
        )
    }

    if (showFeedbackDialog) {
        val capSummary = remember(prefs, matrixVersion) { vm.capabilityMatrix().map { "${it.feature}=${it.status.name}" } }
        fun buildDiagnosticsText(): String? = if (includeDiagnostics) {
            FeedbackDiagnostics.buildDiagnosticBlock(
                localeTag = prefs.localeTag,
                themeMode = prefs.themeMode,
                capabilitySummary = capSummary,
                crashLog = if (attachCrashLog) lastCrash else null,
            )
        } else null

        AlertDialog(
            onDismissRequest = { showFeedbackDialog = false },
            title = { Text("Send Feedback") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        FeedbackKind.entries.forEach { k ->
                            FilterChip(
                                selected = feedbackKind == k,
                                onClick = { feedbackKind = k },
                                label = { Text(k.label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = feedbackTitle,
                        onValueChange = { feedbackTitle = it },
                        label = { Text("Summary") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = feedbackDetails,
                        onValueChange = { feedbackDetails = it },
                        label = { Text("Details") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { includeDiagnostics = !includeDiagnostics },
                    ) {
                        Checkbox(checked = includeDiagnostics, onCheckedChange = { includeDiagnostics = it })
                        Text("Include device info (no personal data)", style = MaterialTheme.typography.bodySmall)
                    }
                    if (lastCrash != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { attachCrashLog = !attachCrashLog },
                        ) {
                            Checkbox(checked = attachCrashLog, onCheckedChange = { attachCrashLog = it })
                            Text("Attach last crash log", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryButton(
                            onClick = {
                                val report = FeedbackDiagnostics.buildPlainReport(feedbackKind, feedbackTitle, feedbackDetails, buildDiagnosticsText())
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("MotoLedger Feedback", report))
                                vm.notify("Feedback copied to clipboard")
                                showFeedbackDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Copy") }
                        SecondaryButton(
                            onClick = {
                                val report = FeedbackDiagnostics.buildPlainReport(feedbackKind, feedbackTitle, feedbackDetails, buildDiagnosticsText())
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "[${feedbackKind.label}] ${feedbackTitle.ifBlank { "MotoLedger" }}")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                runCatching { context.startActivity(Intent.createChooser(sendIntent, "Send MotoLedger Feedback")) }
                                showFeedbackDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Share / Email") }
                    }
                }
            },
            confirmButton = {
                PrimaryButton(onClick = {
                    val url = FeedbackDiagnostics.buildGitHubIssueUrl(feedbackKind, feedbackTitle, feedbackDetails, buildDiagnosticsText())
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    showFeedbackDialog = false
                }) { Text("GitHub Issue") }
            },
            dismissButton = {
                TextButton(onClick = { showFeedbackDialog = false }) { Text("Close") }
            },
        )
    }

    if (showWipeConfirm) {
        ConfirmDialog(
            title = "Delete all data?",
            body = "This permanently deletes every vehicle, entry, reminder, trip and picture on this phone. It can't be undone, so make a backup first.",
            confirmText = "Delete everything",
            destructive = true,
            onConfirm = { vm.wipeAllData(); showWipeConfirm = false },
            onDismiss = { showWipeConfirm = false },
        )
    }
}
