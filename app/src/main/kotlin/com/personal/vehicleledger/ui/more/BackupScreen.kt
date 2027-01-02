package com.personal.vehicleledger.ui.more

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.AppPreferences
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.LedgerTabRow
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.MoreDetailsToggle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatInstant
import kotlinx.coroutines.launch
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

        if (backup.hasRecoveryCopy) UndoRestoreCard(onUndo = { showRecoveryConfirm = true })

        DailyBackupCard(
            prefs = state.prefs,
            onFolderChosen = backup::saveDailyTo,
            onEnabledChange = { on -> vm.updatePrefs { it.copy(localAutoBackupEnabled = on) } },
        )

        backup.status?.let {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Text(it, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        HorizontalDivider()
        MoreDetailsToggle(showCloud, "Advanced: connect Google Drive or Dropbox directly") { showCloud = !showCloud }
        if (showCloud) CloudBackupSection(vm, state.prefs, backup)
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

@Composable
private fun UndoRestoreCard(onUndo: () -> Unit) {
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
            SecondaryButton(onClick = onUndo) { Text("Undo") }
        }
    }
}

@Composable
private fun DailyBackupCard(prefs: AppPreferences, onFolderChosen: (Uri) -> Unit, onEnabledChange: (Boolean) -> Unit) {
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderChosen(uri)
    }
    PremiumCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Daily automatic backup", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text("Saves a copy to a folder you choose, and keeps the last ${prefs.localRetentionCount}. These copies have no password.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            prefs.lastLocalAutoBackupAt?.let {
                Text("Last saved ${formatInstant(it, currentLocale())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            prefs.lastLocalAutoBackupError?.let {
                Text("The last backup failed: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(onClick = { folderPicker.launch(null) }) { Text(if (prefs.localAutoBackupTreeUri == null) "Choose folder" else "Change folder") }
                Switch(
                    checked = prefs.localAutoBackupEnabled,
                    enabled = prefs.localAutoBackupTreeUri != null,
                    onCheckedChange = onEnabledChange,
                )
                Text(if (prefs.localAutoBackupEnabled) "On" else "Off", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
