package com.personal.vehicleledger.ui.more

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.support.FeedbackDiagnostics
import com.personal.vehicleledger.support.FeedbackKind
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton

/** What is typed in the feedback dialog. Kept while the dialog is closed, so nothing has to be typed twice. */
internal class FeedbackDraft {
    var kind by mutableStateOf(FeedbackKind.BUG)
    var title by mutableStateOf("")
    var details by mutableStateOf("")
    var includeDiagnostics by mutableStateOf(true)
    var attachCrashLog by mutableStateOf(false)
}

@Composable
internal fun FeedbackDialog(
    draft: FeedbackDraft,
    crashLog: String?,
    deviceInfo: (crashLog: String?) -> String,
    onCopied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    fun diagnostics(): String? = if (draft.includeDiagnostics) deviceInfo(crashLog.takeIf { draft.attachCrashLog }) else null
    fun report(): String = FeedbackDiagnostics.buildPlainReport(draft.kind, draft.title, draft.details, diagnostics())

    InputDialog(
        title = "Send Feedback",
        onDismissRequest = onDismiss,
        confirmButton = {
            PrimaryButton(onClick = {
                val url = FeedbackDiagnostics.buildGitHubIssueUrl(draft.kind, draft.title, draft.details, diagnostics())
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                onDismiss()
            }) { Text("GitHub Issue") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            FeedbackKind.entries.forEach { k ->
                FilterChip(
                    selected = draft.kind == k,
                    onClick = { draft.kind = k },
                    label = { Text(k.label) },
                )
            }
        }
        OutlinedTextField(
            value = draft.title,
            onValueChange = { draft.title = it },
            label = { Text("Summary") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.details,
            onValueChange = { draft.details = it },
            label = { Text("Details") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { draft.includeDiagnostics = !draft.includeDiagnostics },
        ) {
            Checkbox(checked = draft.includeDiagnostics, onCheckedChange = { draft.includeDiagnostics = it })
            Text("Include device info (no personal data)", style = MaterialTheme.typography.bodySmall)
        }
        if (crashLog != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { draft.attachCrashLog = !draft.attachCrashLog },
            ) {
                Checkbox(checked = draft.attachCrashLog, onCheckedChange = { draft.attachCrashLog = it })
                Text("Attach last crash log", style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            SecondaryButton(
                onClick = {
                    context.copyToClipboard("MotoLedger Feedback", report())
                    onCopied()
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            ) { Text("Copy") }
            SecondaryButton(
                onClick = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "[${draft.kind.label}] ${draft.title.ifBlank { "MotoLedger" }}")
                        putExtra(Intent.EXTRA_TEXT, report())
                    }
                    runCatching { context.startActivity(Intent.createChooser(sendIntent, "Send MotoLedger Feedback")) }
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            ) { Text("Share / Email") }
        }
    }
}

/** For text without secrets only, because other apps may read the clipboard. */
internal fun Context.copyToClipboard(label: String, text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}
