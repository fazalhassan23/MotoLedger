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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.theme.PvlBrandColors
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupImportScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) } // 0=Fuelio Import, 1=Native Backup & Cloud
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Backup & Migration") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).fillMaxSize()) {
            TabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.secondary,
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Fuelio Import") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Native & Cloud") })
            }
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

        Button(
            onClick = { filePicker.launch(arrayOf("*/*")) },
            enabled = busyMessage == null,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
            modifier = Modifier.fillMaxWidth().height(48.dp),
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
                        Button(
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
                        OutlinedButton(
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
                    Button(onClick = {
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
                            PvlBrandColors.EconGreenBg to PvlBrandColors.EconGreenFg
                        } else {
                            PvlBrandColors.ServiceStoneBg to PvlBrandColors.ServiceStoneFg
                        }
                        StatusPill(sess.status, bg, fg)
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
    var pendingRestore by remember { mutableStateOf<Triple<String, ByteArray, com.pvl.domain.backup.NativeManifest>?>(null) }
    var showRecoveryConfirm by remember { mutableStateOf(false) }
    var hasRecoveryCopy by remember { mutableStateOf(vm.container.backupEngine.hasRecoveryCopy()) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            scope.launch {
                when (val res = vm.container.backupEngine.exportToUri(uri, password.ifEmpty { null })) {
                    is DomainResult.Ok -> statusMsg = "Backup saved (${res.value.byteSize} bytes, SHA-256 ${res.value.sha256.take(12)}…, encrypted=${password.isNotEmpty()})"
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
        Text("Native Backup (.pvl.zip)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Full lossless backup including all vehicles, logs, trips, reminders, media, and non-secret preferences. Optional AES-256-GCM + SCrypt encryption.", style = MaterialTheme.typography.bodySmall)

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Backup Password (optional; leave blank for unencrypted)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { exportLauncher.launch("vehicle-ledger-${LocalDate.now()}.pvl.zip") }, modifier = Modifier.weight(1f)) {
                Text("Export .pvl.zip")
            }
            OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) }, modifier = Modifier.weight(1f)) {
                Text("Restore .pvl.zip")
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
                        Text("Pre-Restore Recovery Copy", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text("Saved automatically before your last restore.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { showRecoveryConfirm = true }) { Text("Revert") }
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
                    statusMsg = "Local auto-backup folder configured"
                }
            }
        }
        PremiumCard {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Automatic Local Folder Backup (SAF)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text("Writes daily unencrypted .pvl.zip snapshots (keeps last ${state.prefs.localRetentionCount}) to a chosen folder offline.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.prefs.lastLocalAutoBackupAt?.let {
                    Text("Last successful local backup: ${it.take(19).replace('T', ' ')}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                state.prefs.lastLocalAutoBackupError?.let {
                    Text("Last local backup error: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { folderPicker.launch(null) }) { Text(if (state.prefs.localAutoBackupTreeUri == null) "Pick Folder" else "Change Folder") }
                    Switch(
                        checked = state.prefs.localAutoBackupEnabled,
                        enabled = state.prefs.localAutoBackupTreeUri != null,
                        onCheckedChange = { en -> scope.launch { vm.container.prefs.update { it.copy(localAutoBackupEnabled = en) } } },
                    )
                    Text(if (state.prefs.localAutoBackupEnabled) "Daily ON" else "OFF", style = MaterialTheme.typography.labelMedium)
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

        Text("Direct Cloud Backup (OAuth2 PKCE + SAF)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Provider: $provider (${cloudCap.label}) • Zero secrets shipped in APK; provide your own OAuth2 Client ID for direct Drive appDataFolder or Dropbox sync, or use SAF above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("NONE" to "None (SAF)", "DRIVE" to "Google Drive", "DROPBOX" to "Dropbox").forEach { (id, lbl) ->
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
                label = { Text("$provider OAuth2 Client ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = manualTokenOrCode,
                onValueChange = { manualTokenOrCode = it },
                label = { Text("Auth Code or Access Token (optional manual paste)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (clientIdInput.isBlank()) {
                            statusMsg = "Enter your $provider OAuth2 Client ID first"
                            return@Button
                        }
                        val authUri = vm.container.cloudBackup.startPkceAuthorization(provider, clientIdInput)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                        }.onFailure {
                            statusMsg = "No browser found to launch OAuth flow"
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Authorize (PKCE)") }
                OutlinedButton(
                    onClick = {
                        val clientKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_CLIENT_ID else SecureCredentialStore.KEY_DROPBOX_CLIENT_ID
                        val tokenKey = if (provider == "DRIVE") SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN else SecureCredentialStore.KEY_DROPBOX_ACCESS_TOKEN
                        if (clientIdInput.isNotBlank()) vm.container.creds.put(clientKey, clientIdInput.trim())
                        val pasted = manualTokenOrCode.trim()
                        if (pasted.isNotEmpty()) {
                            vm.container.creds.put(tokenKey, pasted)
                            manualTokenOrCode = ""
                            statusMsg = "$provider token saved in Android Keystore"
                        } else {
                            statusMsg = "$provider Client ID saved in Android Keystore"
                        }
                    },
                ) { Text("Save Creds") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = state.prefs.cloudAutoBackup,
                    onCheckedChange = { auto -> scope.launch { vm.container.prefs.update { it.copy(cloudAutoBackup = auto) } } },
                )
                Spacer(Modifier.width(8.dp))
                Text("Automatic scheduled cloud backup (unencrypted, keeps last ${state.prefs.cloudRetentionCount})")
            }
            Text("Note: Automatic cloud backups are NOT password-encrypted. Use manual Export with a password for encrypted archives.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.prefs.lastCloudAutoBackupAt?.let {
                Text("Last successful cloud backup: ${it.take(19).replace('T', ' ')}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            state.prefs.lastCloudAutoBackupError?.let {
                Text("Last cloud backup error: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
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
                                            is ProviderResult.Ok -> statusMsg = "Uploaded ${up.value.name} (${up.value.sizeBytes ?: 0} bytes) to $provider"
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
                ) { Text("Upload Now") }
                OutlinedButton(
                    enabled = !cloudBusy && cloudCap == ProviderCapability.READY,
                    onClick = {
                        scope.launch {
                            cloudBusy = true
                            try {
                                when (val ls = vm.container.cloudBackup.listBackups(provider)) {
                                    is ProviderResult.Ok -> {
                                        remoteBackups = ls.value
                                        statusMsg = "Found ${ls.value.size} cloud backup(s) on $provider"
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
                ) { Text("List Backups") }
                TextButton(onClick = {
                    vm.container.cloudBackup.disconnect(provider)
                    remoteBackups = emptyList()
                    statusMsg = "Disconnected $provider tokens"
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
            title = "Replace All Data with Backup?",
            body = "Source: $sourceLabel\nBackup date: ${manifest.exportedAt}\nRecords: $countsText\n\nRestoring replaces ALL current vehicles, logs, trips, reminders, and settings. A private recovery copy will be saved first.",
            confirmText = "Replace Everything",
            destructive = true,
            onConfirm = {
                pendingRestore = null
                scope.launch {
                    when (val res = vm.container.backupEngine.restoreFromStream(ByteArrayInputStream(bytes), password.ifEmpty { null })) {
                        is DomainResult.Ok -> {
                            hasRecoveryCopy = vm.container.backupEngine.hasRecoveryCopy()
                            vm.refreshWidgets()
                            statusMsg = "Restored $sourceLabel from ${res.value.exportedAt} (${res.value.counts})"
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
            title = "Restore Pre-Restore Recovery Copy?",
            body = "This will replace current data with the snapshot saved right before your last restore.",
            confirmText = "Revert Data",
            destructive = true,
            onConfirm = {
                showRecoveryConfirm = false
                scope.launch {
                    when (val res = vm.container.backupEngine.restoreFromRecoveryCopy()) {
                        is DomainResult.Ok -> {
                            vm.refreshWidgets()
                            statusMsg = "Reverted to pre-restore snapshot (${res.value.counts})"
                        }
                        is DomainResult.Err -> statusMsg = res.error.describe()
                    }
                }
            },
            onDismiss = { showRecoveryConfirm = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = state.prefs
    var orsKey by remember { mutableStateOf(vm.container.creds.get(SecureCredentialStore.KEY_ORS_API_KEY) ?: "") }
    var feedUrl by remember(prefs.customPriceFeedUrl) { mutableStateOf(prefs.customPriceFeedUrl) }
    var matrixVersion by remember { mutableIntStateOf(0) }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings, Providers & Help") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Appearance & Defaults", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("SYSTEM", "LIGHT", "DARK").forEach { mode ->
                    FilterChip(selected = prefs.themeMode == mode, onClick = { scope.launch { vm.container.prefs.update { it.copy(themeMode = mode) } } }, label = { Text(mode) })
                }
            }
            Text("Home layout", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeLayout.entries.forEach { layout ->
                    FilterChip(
                        selected = HomeLayout.fromStored(prefs.homeLayout) == layout,
                        onClick = { scope.launch { vm.container.prefs.update { it.copy(homeLayout = layout.id) } } },
                        label = { Text(layout.label) },
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable(enabled = dynamicColorsSupported) {
                    scope.launch { vm.container.prefs.update { it.copy(dynamicColors = !prefs.dynamicColors) } }
                },
            ) {
                Switch(
                    checked = prefs.dynamicColors && dynamicColorsSupported,
                    enabled = dynamicColorsSupported,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(dynamicColors = v) } } },
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Material You Dynamic Colors (Android 12+)")
                    if (!dynamicColorsSupported) {
                        Text("Requires Android 12+", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        vm.container.prefs.update { it.copy(privacyMode = !prefs.privacyMode) }
                        vm.refreshWidgets()
                    }
                },
            ) {
                Switch(
                    checked = prefs.privacyMode,
                    onCheckedChange = { v ->
                        scope.launch {
                            vm.container.prefs.update { it.copy(privacyMode = v) }
                            vm.refreshWidgets()
                        }
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text("Privacy Mode (mask monetary totals & widgets)")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { vm.container.prefs.update { it.copy(biometricLock = !prefs.biometricLock) } }
                },
            ) {
                Switch(checked = prefs.biometricLock, onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(biometricLock = v) } } })
                Spacer(Modifier.width(8.dp))
                Text("Biometric App Lock")
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("en" to "English", "bn" to "বাংলা").forEach { (tag, label) ->
                    FilterChip(selected = prefs.localeTag == tag, onClick = { scope.launch { vm.container.prefs.update { it.copy(localeTag = tag) } } }, label = { Text(label) })
                }
            }

            HorizontalDivider()
            Text("Automation, Widgets & Notifications", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val activeVehicles = remember(state.vehicles) { state.vehicles.filter { it.archived == 0 } }
            if (activeVehicles.isNotEmpty()) {
                Text("Pinned Widget Vehicle", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.pinnedWidgetVehicleId == null,
                        onClick = {
                            scope.launch {
                                vm.container.prefs.update { it.copy(pinnedWidgetVehicleId = null) }
                                vm.refreshWidgets()
                            }
                        },
                        label = { Text("Follow Active") },
                    )
                    activeVehicles.forEach { v ->
                        FilterChip(
                            selected = prefs.pinnedWidgetVehicleId == v.id,
                            onClick = {
                                scope.launch {
                                    vm.container.prefs.update { it.copy(pinnedWidgetVehicleId = v.id) }
                                    vm.refreshWidgets()
                                }
                            },
                            label = { Text(v.name) },
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text("Daily Reminder Check Hour")
                    Text("Scheduled check at %02d:00".format(prefs.reminderHour), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        val next = (prefs.reminderHour - 1).coerceIn(0, 23)
                        scope.launch {
                            vm.container.prefs.update { it.copy(reminderHour = next) }
                            WorkScheduler.scheduleReminderCheck(context, next, replaceExisting = true)
                        }
                    }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("-") }
                    Text("%02d:00".format(prefs.reminderHour), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp))
                    OutlinedButton(onClick = {
                        val next = (prefs.reminderHour + 1).coerceIn(0, 23)
                        scope.launch {
                            vm.container.prefs.update { it.copy(reminderHour = next) }
                            WorkScheduler.scheduleReminderCheck(context, next, replaceExisting = true)
                        }
                    }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("+") }
                }
            }
            state.activeVehicle?.let { v ->
                val isMuted = v.id in prefs.mutedVehicleIds
                val toggleMute: (Boolean) -> Unit = { mute ->
                    scope.launch {
                        vm.container.prefs.update { cur ->
                            val next = if (mute) cur.mutedVehicleIds + v.id else cur.mutedVehicleIds - v.id
                            cur.copy(mutedVehicleIds = next)
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { toggleMute(!isMuted) },
                ) {
                    Switch(checked = isMuted, onCheckedChange = toggleMute)
                    Spacer(Modifier.width(8.dp))
                    Text("Mute reminder alerts for ${v.name}")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { vm.container.prefs.update { it.copy(autoOdoOnTrip = !prefs.autoOdoOnTrip) } }
                },
            ) {
                Switch(
                    checked = prefs.autoOdoOnTrip,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(autoOdoOnTrip = v) } } },
                )
                Spacer(Modifier.width(8.dp))
                Text("Auto-apply GPS trip distance to odometer")
            }

            HorizontalDivider()
            Text("Optional External Providers (Opt-In)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { vm.container.prefs.update { it.copy(weatherOptIn = !prefs.weatherOptIn) } }
                },
            ) {
                Switch(checked = prefs.weatherOptIn, onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(weatherOptIn = v) } } })
                Spacer(Modifier.width(8.dp))
                Text("Open-Meteo weather enrichment")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { vm.container.prefs.update { it.copy(stationOverpassOptIn = !prefs.stationOverpassOptIn) } }
                },
            ) {
                Switch(checked = prefs.stationOverpassOptIn, onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(stationOverpassOptIn = v) } } })
                Spacer(Modifier.width(8.dp))
                Text("Overpass / OSM station discovery")
            }
            OutlinedTextField(
                value = orsKey,
                onValueChange = { orsKey = it },
                label = { Text("OpenRouteService API Key (Keystore encrypted)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = feedUrl,
                onValueChange = { feedUrl = it },
                label = { Text("HTTPS Official Station Price Feed URL (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = {
                vm.container.creds.put(SecureCredentialStore.KEY_ORS_API_KEY, orsKey)
                matrixVersion++
                scope.launch { vm.container.prefs.update { it.copy(customPriceFeedUrl = feedUrl.trim()) } }
                vm.notify("Provider configuration saved")
            }) { Text("Save Provider Config") }

            // Capability Matrix
            Text("Provider Capability Matrix", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val matrix = remember(prefs, matrixVersion) { vm.capabilityMatrix() }
            matrix.forEach { cap ->
                val (bg, fg) = when (cap.status) {
                    ProviderCapability.READY -> PvlBrandColors.EconGreenBg to PvlBrandColors.EconGreenFg
                    ProviderCapability.OPT_IN_DISABLED, ProviderCapability.NOT_CONFIGURED -> PvlBrandColors.FuelPeachBg to PvlBrandColors.FuelPeachFg
                    else -> PvlBrandColors.ServiceStoneBg to PvlBrandColors.ServiceStoneFg
                }
                PremiumCard {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${cap.feature} — ${cap.provider}: ${cap.status.label}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            StatusPill(cap.status.name, bg, fg)
                        }
                        Text(cap.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            HorizontalDivider()
            Text("Feedback & Bug Reporting", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
                            "A local crash log was captured. You can attach it to a bug report or dismiss it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    feedbackKind = FeedbackKind.BUG
                                    feedbackTitle = "Crash report"
                                    attachCrashLog = true
                                    showFeedbackDialog = true
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Send Crash Report") }
                            OutlinedButton(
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
                Button(
                    onClick = { showFeedbackDialog = true },
                    modifier = Modifier.weight(1f),
                ) { Text("Report Bug / Feedback") }
                OutlinedButton(
                    onClick = {
                        val capSummary = matrix.map { "${it.feature}=${it.status.name}" }
                        val diag = FeedbackDiagnostics.buildDiagnosticBlock(
                            localeTag = prefs.localeTag,
                            themeMode = prefs.themeMode,
                            capabilitySummary = capSummary,
                        )
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("MotoLedger Diagnostics", diag))
                        vm.notify("Diagnostics copied to clipboard")
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Copy Diagnostics") }
            }

            HorizontalDivider()
            Text("Offline Help & Algorithms", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "• Economy Engine: Uses full-tank and valid virtual-level anchors. Missed fills break intervals without fabricating mileage. Weighted economy is total consumed / total distance, never mean of ratios.\n" +
                    "• Privacy: No accounts, telemetry, or forced cloud. All ledger data is stored locally in Room SQLite; optional credentials are encrypted in Android Keystore.\n" +
                    "• Build: MotoLedger v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID}).",
                style = MaterialTheme.typography.bodySmall,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showResetPrefsConfirm = true },
                    modifier = Modifier.weight(1f),
                ) { Text("Reset Prefs") }
                Button(
                    onClick = { showWipeConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f),
                ) { Text("Wipe All Data") }
            }
        }
    }

    if (showResetPrefsConfirm) {
        ConfirmDialog(
            title = "Reset All Preferences?",
            body = "This resets theme, language, reminder time, and online opt-ins to defaults, and turns OFF automatic local and cloud backups. Your vehicle records will be kept.",
            confirmText = "Reset Preferences",
            destructive = true,
            onConfirm = {
                showResetPrefsConfirm = false
                scope.launch {
                    vm.container.prefs.resetToDefaults()
                    WorkScheduler.scheduleReminderCheck(context, reminderHour = 9, replaceExisting = true)
                    vm.refreshWidgets()
                    matrixVersion++
                    vm.notify("Preferences reset (automatic backups turned off; records preserved)")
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
                        Text("Include non-PII device diagnostics", style = MaterialTheme.typography.bodySmall)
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
                        OutlinedButton(
                            onClick = {
                                val report = FeedbackDiagnostics.buildPlainReport(feedbackKind, feedbackTitle, feedbackDetails, buildDiagnosticsText())
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("MotoLedger Feedback", report))
                                vm.notify("Feedback copied to clipboard")
                                showFeedbackDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Copy") }
                        OutlinedButton(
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
                Button(onClick = {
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
            title = "Wipe All Vehicle Ledger Data?",
            body = "This permanently deletes every vehicle, fuel log, expense, reminder, trip, attachment, stored credential, and any saved pre-restore recovery copy. Back up first!",
            confirmText = "Wipe Everything",
            destructive = true,
            onConfirm = { vm.wipeAllData(); showWipeConfirm = false },
            onDismiss = { showWipeConfirm = false },
        )
    }
}
