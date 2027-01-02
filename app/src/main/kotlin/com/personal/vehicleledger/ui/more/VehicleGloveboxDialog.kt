package com.personal.vehicleledger.ui.more

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.db.AttachmentEntity
import com.personal.vehicleledger.data.db.MediaEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.CameraScannerDialog
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.MediaLightboxDialog
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.ScanMode
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.*
import com.pvl.domain.report.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VehicleGloveboxDialog(
    vm: MainViewModel,
    vehicle: VehicleEntity,
    onDismiss: () -> Unit,
) {
    val attachments by remember(vehicle.id) {
        vm.container.db.mediaDao().observeForVehicle(vehicle.id)
    }.collectAsState(initial = emptyList())

    var loadedDocs by remember { mutableStateOf<List<Triple<AttachmentEntity, MediaEntity, Bitmap?>>>(emptyList()) }
    LaunchedEffect(attachments) {
        if (attachments.isEmpty()) {
            loadedDocs = emptyList()
            return@LaunchedEffect
        }
        loadedDocs = withContext(Dispatchers.IO) {
            val mediaMap = vm.container.db.mediaDao().getMediaByIds(attachments.map { it.mediaId }.distinct()).associateBy { it.id }
            attachments.mapNotNull { att ->
                val m = mediaMap[att.mediaId] ?: return@mapNotNull null
                val bmp = vm.container.mediaStore.loadBoundedThumbnail(m.relativePath, maxDimPx = 512)
                Triple(att, m, bmp)
            }
        }
    }

    val roles = remember { listOf("REGISTRATION", "TAX_TOKEN", "FITNESS", "INSURANCE", "PERMIT", "WARRANTY", "OTHER") }
    var selectedRole by remember { mutableStateOf("REGISTRATION") }
    var caption by remember { mutableStateOf("") }
    var trackExpiry by remember { mutableStateOf(false) }
    var expiryDate by remember { mutableStateOf(LocalDate.now().plusYears(1)) }
    var showExpiryPicker by remember { mutableStateOf(false) }
    var stagedUri by remember { mutableStateOf<Uri?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var activeLightbox by remember { mutableStateOf<Pair<AttachmentEntity, MediaEntity>?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) stagedUri = uri
    }

    InputDialog(
        title = "${vehicle.name} documents",
        onDismissRequest = onDismiss,
        spacing = 10.dp,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    ) {
        Text("Keep pictures of your registration, tax, fitness and insurance papers here, and get a reminder before they expire.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            roles.forEach { role ->
                FilterChip(
                    selected = selectedRole == role,
                    onClick = { selectedRole = role },
                    label = { Text(role.replace('_', ' '), style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        OutlinedTextField(
            value = caption,
            onValueChange = { caption = it },
            label = { Text("Document number or note (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = trackExpiry, onCheckedChange = { trackExpiry = it })
            Spacer(Modifier.width(8.dp))
            Text("Set expiry reminder", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            if (trackExpiry) {
                TextButton(onClick = { showExpiryPicker = true }) {
                    Text(expiryDate.toString())
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(onClick = { showScanner = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Camera")
            }
            SecondaryButton(onClick = { galleryPicker.launch("image/*") }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Gallery")
            }
        }
        if (stagedUri != null) {
            PrimaryButton(
                onClick = {
                    val uri = stagedUri ?: return@PrimaryButton
                    vm.addVehicleDocument(vehicle.id, uri, selectedRole, caption, if (trackExpiry) expiryDate else null)
                    stagedUri = null
                    caption = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save document") }
        }

        if (loadedDocs.isEmpty()) {
            Text("No documents saved yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            HorizontalDivider()
            Text("Saved Papers (${loadedDocs.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            loadedDocs.forEach { (att, media, bmp) ->
                OutlinedCard(
                    onClick = { activeLightbox = att to media },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = att.caption ?: att.role,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                            )
                        } else {
                            IconSquircle(Icons.Default.Description, LedgerTheme.colors.neutral.container, LedgerTheme.colors.neutral.content)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(att.caption ?: att.role.replace('_', ' '), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("${att.role.replace('_', ' ')} • ${(media.byteLength / 1024).coerceAtLeast(1)} KB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Default.ZoomIn, contentDescription = "Open document")
                    }
                }
            }
        }
    }

    if (showScanner) {
        CameraScannerDialog(
            mode = ScanMode.RECEIPT_PUMP,
            stagingDir = vm.container.mediaStore.stagingDir,
            onCaptured = { uri -> stagedUri = uri; showScanner = false },
            onDismiss = { showScanner = false },
        )
    }

    if (showExpiryPicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = expiryDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showExpiryPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        expiryDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showExpiryPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showExpiryPicker = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }

    activeLightbox?.let { (att, media) ->
        MediaLightboxDialog(vm = vm, attachment = att, media = media, onDismiss = { activeLightbox = null })
    }
}
