package com.personal.vehicleledger.ui.components

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.personal.vehicleledger.data.db.AttachmentEntity
import com.personal.vehicleledger.data.db.MediaEntity
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen zoomable lightbox for receipts and glovebox vehicle documents with share & delete.
 */
@Composable
fun MediaLightboxDialog(
    vm: MainViewModel,
    attachment: AttachmentEntity,
    media: MediaEntity,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var bmp by remember(media.id) { mutableStateOf<Bitmap?>(null) }
    var scale by remember(media.id) { mutableFloatStateOf(1f) }
    var offsetX by remember(media.id) { mutableFloatStateOf(0f) }
    var offsetY by remember(media.id) { mutableFloatStateOf(0f) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(media.id) {
        bmp = withContext(Dispatchers.IO) {
            vm.container.mediaStore.loadBoundedThumbnail(media.relativePath, maxDimPx = 2048)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            val loadedBmp = bmp
            if (loadedBmp != null) {
                Image(
                    bitmap = loadedBmp.asImageBitmap(),
                    contentDescription = attachment.caption ?: media.originalFilename ?: attachment.role,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(media.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                if (nextScale <= 1.01f) {
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY,
                        ),
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Color.White)
            }

            // Top action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close lightbox", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(
                        attachment.caption ?: media.originalFilename ?: attachment.role,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${attachment.role} • ${(media.byteLength / 1024).coerceAtLeast(1)} KB",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (scale > 1.05f) {
                    TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) {
                        Text("1×", color = Color.White)
                    }
                }
                IconButton(onClick = {
                    val file = vm.container.mediaStore.resolveFile(media.relativePath)
                    if (file.exists()) {
                        val fname = (media.originalFilename ?: media.relativePath).ifBlank { "attachment.jpg" }
                        val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, fname, media.mimeType) { out ->
                            out.write(file.readBytes())
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Document"))
                    }
                }) {
                    Icon(Icons.Default.Share, contentDescription = "Share attachment", tint = Color.White)
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete attachment", tint = Color(0xFFFCA5A5))
                }
            }
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "Remove Attachment?",
            body = "Removes this document/receipt attachment and deletes the stored file if unreferenced.",
            confirmText = "Remove",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteAttachment(attachment.id)
                onDismiss()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}
