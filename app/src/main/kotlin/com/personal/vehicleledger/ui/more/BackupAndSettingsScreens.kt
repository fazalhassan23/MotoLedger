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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.BuildConfig
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.HomeLayout
import com.personal.vehicleledger.data.SecureCredentialStore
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
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.DomainResult
import com.pvl.domain.describe
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate

@Composable
fun BackupImportScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) } // 0=Import, 1=Native Backup & Cloud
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
            PrimaryButton(onClick = { exportLauncher.launch("vehicle-ledger-${LocalDate.now()}.pvl.zip") }, modifier = Modifier.weight(1f)) {
                Text("Export .pvl.zip")
            }
            SecondaryButton(onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) }, modifier = Modifier.weight(1f)) {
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
                    SecondaryButton(onClick = { showRecoveryConfirm = true }) { Text("Revert") }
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
                    SecondaryButton(onClick = { folderPicker.launch(null) }) { Text(if (state.prefs.localAutoBackupTreeUri == null) "Pick Folder" else "Change Folder") }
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
                PrimaryButton(
                    onClick = {
                        if (clientIdInput.isBlank()) {
                            statusMsg = "Enter your $provider OAuth2 Client ID first"
                            return@PrimaryButton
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
                SecondaryButton(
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
            SwitchRow(
                title = "Automatic scheduled cloud backup",
                supportingText = "Keeps the last ${state.prefs.cloudRetentionCount} copies.",
                checked = state.prefs.cloudAutoBackup,
                onCheckedChange = { auto -> scope.launch { vm.container.prefs.update { it.copy(cloudAutoBackup = auto) } } },
            )
            Text("Note: Automatic cloud backups are NOT password-encrypted. Use manual Export with a password for encrypted archives.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.prefs.lastCloudAutoBackupAt?.let {
                Text("Last successful cloud backup: ${it.take(19).replace('T', ' ')}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            state.prefs.lastCloudAutoBackupError?.let {
                Text("Last cloud backup error: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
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
                SecondaryButton(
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
            LedgerTopBar(title = "Settings & Help", onBack = onBack)
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsSection("Appearance & Defaults") {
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

            SettingsSection("Privacy & Security") {
                SwitchRow(
                    title = "Privacy Mode",
                    supportingText = "Hides money amounts in the app and widgets.",
                    checked = prefs.privacyMode,
                    onCheckedChange = { v ->
                        scope.launch {
                            vm.container.prefs.update { it.copy(privacyMode = v) }
                            vm.refreshWidgets()
                        }
                    },
                )
                SwitchRow(
                    title = "Biometric App Lock",
                    checked = prefs.biometricLock,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(biometricLock = v) } } },
                )
            }

            SettingsSection("Automation, Widgets & Notifications") {
                val activeVehicles = remember(state.vehicles) { state.vehicles.filter { it.archived == 0 } }
                if (activeVehicles.isNotEmpty()) {
                    ChoiceSetting(
                        title = "Pinned Widget Vehicle",
                        options = listOf<String?>(null) + activeVehicles.map { it.id },
                        selected = prefs.pinnedWidgetVehicleId,
                        label = { id -> activeVehicles.firstOrNull { it.id == id }?.name ?: "Follow Active" },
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
                    title = "Auto-apply GPS trip distance to odometer",
                    checked = prefs.autoOdoOnTrip,
                    onCheckedChange = { v -> scope.launch { vm.container.prefs.update { it.copy(autoOdoOnTrip = v) } } },
                )
            }

            SettingsSection("Optional Online Services (off by default)") {
                SwitchRow(
                    title = "Weather for trips",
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
            PrimaryButton(onClick = {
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
                            PrimaryButton(
                                onClick = {
                                    feedbackKind = FeedbackKind.BUG
                                    feedbackTitle = "Crash report"
                                    attachCrashLog = true
                                    showFeedbackDialog = true
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Send Crash Report") }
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
                ) { Text("Report Bug / Feedback") }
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
                SecondaryButton(
                    onClick = { showResetPrefsConfirm = true },
                    modifier = Modifier.weight(1f),
                ) { Text("Reset Prefs") }
                PrimaryButton(
                    onClick = { showWipeConfirm = true },
                    destructive = true,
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
            title = "Wipe All Vehicle Ledger Data?",
            body = "This permanently deletes every vehicle, fuel log, expense, reminder, trip, attachment, stored credential, and any saved pre-restore recovery copy. Back up first!",
            confirmText = "Wipe Everything",
            destructive = true,
            onConfirm = { vm.wipeAllData(); showWipeConfirm = false },
            onDismiss = { showWipeConfirm = false },
        )
    }
}
