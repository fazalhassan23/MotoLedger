package com.personal.vehicleledger.ui.components

import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String = "Confirm",
    dismissText: String = "Cancel",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        confirmButton = {
            PrimaryButton(
                onClick = onConfirm,
                destructive = destructive,
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissText) }
        },
    )
}

/**
 * A dialog with text fields. It moves above the keyboard, and what no longer fits scrolls, so its
 * buttons stay in reach while typing. On a phone held sideways the keyboard leaves room for little more than
 * one field, so there the title and buttons scroll too.
 *
 * The window always fills the screen. The window of an AlertDialog fits its content and is centred, so making
 * room for the keyboard moves the window itself, and it can come to rest with its buttons still covered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InputDialog(
    title: String,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    spacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(decorFitsSystemWindows = false),
    ) {
        // DialogProperties can't ask for this: without the default width it sizes the content by the screen, which
        // is taller than the window where the system bars take their share, and the bottom ends up covered.
        val window = (LocalView.current.parent as DialogWindowProvider).window
        DisposableEffect(window) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            onDispose {}
        }
        // Taken from the screen, not from the room the keyboard leaves: changing it while typing could lose the focus.
        val isShortScreen = LocalConfiguration.current.screenHeightDp < 480
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val currentOnDismiss by rememberUpdatedState(onDismissRequest)
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { currentOnDismiss() } })
            Surface(
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(horizontal = 24.dp, vertical = if (isShortScreen) 4.dp else 16.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .semantics { paneTitle = title },
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation,
            ) {
                val scroll = rememberScrollState()
                Column(
                    if (isShortScreen) Modifier.verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 12.dp) else Modifier.padding(24.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = AlertDialogDefaults.titleContentColor)
                    Spacer(Modifier.height(16.dp))
                    CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            Column(
                                modifier = if (isShortScreen) Modifier else Modifier.weight(1f, fill = false).verticalScroll(scroll),
                                verticalArrangement = Arrangement.spacedBy(spacing),
                                content = content,
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    FlowRow(
                        modifier = Modifier.align(Alignment.End),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}
