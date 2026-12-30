package com.personal.vehicleledger.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

enum class ScanMode(val title: String, val guideHint: String) {
    RECEIPT_PUMP("Scan Fuel Receipt / Pump", "Align totals, quantity & price inside the vertical frame"),
    ODOMETER("Scan Odometer Cluster", "Center the mileage digits inside the horizontal frame"),
}

/**
 * Full-screen guided CameraX capture dialog with live reticle overlay, flash mode toggle,
 * and gallery fallback so users on emulators or cameras can capture or pick receipts cleanly.
 */
@Composable
fun CameraScannerDialog(
    mode: ScanMode,
    stagingDir: File,
    onCaptured: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    var hasCameraPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onCaptured(uri)
    }

    var controller by remember { mutableStateOf<LifecycleCameraController?>(null) }
    var flashOn by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    // Taking a picture before the camera has started throws.
    var cameraReady by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) permLauncher.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { controller?.unbind() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (hasCameraPerm && cameraError == null) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        runCatching {
                            val cam = LifecycleCameraController(ctx).apply {
                                cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                                setEnabledUseCases(CameraController.IMAGE_CAPTURE)
                                imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                                imageCaptureFlashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                                bindToLifecycle(lifecycleOwner)
                            }
                            controller = cam
                            previewView.controller = cam
                            val starting = cam.initializationFuture
                            starting.addListener({
                                runCatching { starting.get() }
                                    .onSuccess { cameraReady = true }
                                    .onFailure { cameraError = "The camera couldn't start. Pick a photo instead." }
                            }, mainExecutor)
                        }.onFailure { err ->
                            cameraError = err.message ?: "Camera unavailable"
                        }
                        previewView
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        cameraError ?: "Camera permission is required for live scanning.",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!hasCameraPerm) {
                        Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("Grant Camera Permission")
                        }
                    }
                    OutlinedButton(onClick = { galleryLauncher.launch("image/*") }) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("Pick from Gallery", color = Color.White)
                    }
                }
            }

            // Guided Framing Overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val frameW = if (mode == ScanMode.RECEIPT_PUMP) size.width * 0.78f else size.width * 0.84f
                val frameH = if (mode == ScanMode.RECEIPT_PUMP) size.height * 0.56f else size.height * 0.22f
                val left = (size.width - frameW) / 2f
                val top = (size.height - frameH) / 2f
                drawRect(color = Color.Black.copy(alpha = 0.42f))
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = CornerRadius(24f, 24f),
                )
                drawRoundRect(
                    color = Color(0xFF4ADE80),
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = CornerRadius(24f, 24f),
                    style = Stroke(width = 4f),
                )
            }

            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close scanner", tint = Color.White)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(mode.title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(if (hasCameraPerm && !cameraReady && cameraError == null) "Starting the camera…" else mode.guideHint, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
                }
                IconButton(
                    onClick = {
                        flashOn = !flashOn
                        runCatching {
                            controller?.imageCaptureFlashMode =
                                if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                        }
                    },
                    enabled = controller != null,
                ) {
                    Icon(
                        if (flashOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "Toggle flash",
                        tint = if (flashOn) Color(0xFFFACC15) else Color.White,
                    )
                }
            }

            // Bottom Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                FilledTonalButton(
                    onClick = { galleryLauncher.launch("image/*") },
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Gallery")
                }

                FilledIconButton(
                    onClick = {
                        val cam = controller ?: return@FilledIconButton
                        if (capturing) return@FilledIconButton
                        capturing = true
                        stagingDir.mkdirs()
                        val outFile = File(stagingDir, "scan_${System.currentTimeMillis()}.jpg")
                        val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                        runCatching {
                            cam.takePicture(
                                opts,
                                mainExecutor,
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        capturing = false
                                        onCaptured(Uri.fromFile(outFile))
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        capturing = false
                                        cameraError = exception.message ?: "Capture failed"
                                    }
                                },
                            )
                        }.onFailure {
                            capturing = false
                            cameraError = "The camera couldn't take the picture. Pick a photo instead."
                        }
                    },
                    enabled = hasCameraPerm && cameraReady && !capturing && cameraError == null,
                    modifier = Modifier.size(68.dp),
                    shape = CircleShape,
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Capture photo", modifier = Modifier.size(30.dp))
                }
            }
        }
    }
}
