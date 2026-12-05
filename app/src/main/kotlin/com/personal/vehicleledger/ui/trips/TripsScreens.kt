package com.personal.vehicleledger.ui.trips

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.tracking.TripTrackingService
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.DateTimeSelectorRow
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.DistanceUnit
import com.pvl.domain.gpx.GpxPoint
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import kotlinx.coroutines.launch
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@Composable
fun TripsScreen(
    vm: MainViewModel,
    state: MainUiState,
    onOpenTrip: (String) -> Unit,
) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var showManualDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fine = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if ((fine || coarse) && active != null) {
            ContextCompat.startForegroundService(context, TripTrackingService.startIntent(context, active.id))
        } else {
            vm.notify("Location permission denied; manual trip entry remains available.")
        }
    }

    if (active == null) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            EmptyStateCard("No Active Vehicle", "Add a vehicle in Garage before recording trips.")
        }
        return
    }

    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val catById = remember(state.tripCategories) { state.tripCategories.associateBy { it.id } }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Active Session / Controls
        PremiumCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconSquircle(Icons.Default.GpsFixed, PvlBrandColors.FuelPeachBg, PvlBrandColors.FuelPeachFg, size = 34.dp, iconSize = 18.dp)
                    Column {
                        Text("Trip Recorder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Background-safe GPS tracking with Bluetooth auto-start.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val sess = state.activeSession
                if (sess == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (hasLoc) {
                                    ContextCompat.startForegroundService(context, TripTrackingService.startIntent(context, active.id))
                                } else {
                                    val perms = buildList {
                                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    permissionLauncher.launch(perms.toTypedArray())
                                }
                            },
                            shape = RoundedCornerShape(13.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Start GPS Trip")
                        }
                        OutlinedButton(
                            onClick = { showManualDialog = true },
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Icon(Icons.Default.EditRoad, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Manual Trip")
                        }
                    }
                } else {
                    Text("Session status: ${sess.status} (${sess.trigger})", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (sess.status == "RECORDING") {
                            OutlinedButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE)) }) { Text("Pause") }
                        } else {
                            Button(onClick = { ContextCompat.startForegroundService(context, Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)) }) { Text("Resume") }
                        }
                        Button(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP)) }) { Text("Stop & Save") }
                        TextButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_DISCARD)) }) { Text("Discard") }
                    }
                }
            }
        }

        // Summary
        val totalDistM = state.trips.sumOf { it.distanceM ?: 0L }
        Text(
            "${state.trips.size} trip(s) • Total: ${formatDistance(totalDistM, distUnit)}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.trips.isEmpty()) {
            EmptyStateCard("No Trips Yet", "Start a live GPS recording or log a manual trip offline.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.trips, key = { it.id }) { t ->
                    val cat = t.categoryId?.let { catById[it]?.name } ?: "Unclassified"
                    PremiumCard(onClick = { onOpenTrip(t.id) }) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconSquircle(
                                icon = Icons.Default.Route,
                                backgroundColor = PvlBrandColors.EconGreenBg,
                                iconTint = PvlBrandColors.EconGreenFg,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(t.startLocal.take(16).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    StatusPill(
                                        text = "$cat • ${t.source}",
                                        backgroundColor = PvlBrandColors.ServiceStoneBg,
                                        textColor = PvlBrandColors.ServiceStoneFg,
                                    )
                                }
                                Text(
                                    listOfNotNull(t.startLabel, t.endLabel).joinToString(" → ").ifBlank { "Trip ${t.id.take(6)}" },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                t.estimateDecimal?.let { rawEst ->
                                    val cleanEst = rawEst.toDecimalOrNull()?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: rawEst
                                    Text(
                                        "Est. cost: $cleanEst ${t.currency ?: active.currency} (not counted in actual spend)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(t.distanceM?.let { formatDistance(it, distUnit) } ?: "Unknown", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                t.activeDurationMs?.let { Text("${it / 60_000} min", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        ManualTripDialog(
            distUnit = distUnit,
            currency = active.currency,
            categories = state.tripCategories,
            initialDateTime = LocalDateTime.now(ZoneId.of(active.timezone)).withSecond(0).withNano(0),
            onSave = { startDt, distM, durMs, startL, endL, catId, rate, notes ->
                vm.saveManualTrip(active.id, startDt, distM, durMs, startL, endL, catId, rate, notes)
                showManualDialog = false
            },
            onDismiss = { showManualDialog = false },
        )
    }
}

@Composable
private fun ManualTripDialog(
    distUnit: DistanceUnit,
    currency: String,
    categories: List<com.personal.vehicleledger.data.db.TripCategoryEntity>,
    initialDateTime: LocalDateTime,
    onSave: (LocalDateTime, Long, Long?, String?, String?, String?, java.math.BigDecimal?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var startDateTime by remember(initialDateTime) { mutableStateOf(initialDateTime) }
    var distText by remember { mutableStateOf("") }
    var minsText by remember { mutableStateOf("") }
    var startLabel by remember { mutableStateOf("") }
    var endLabel by remember { mutableStateOf("") }
    var rateText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var catId by remember { mutableStateOf(categories.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Manual Trip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                DateTimeSelectorRow(dateTime = startDateTime, onDateTimeChange = { startDateTime = it })
                OutlinedTextField(value = distText, onValueChange = { distText = it }, label = { Text("Distance (${distUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(value = minsText, onValueChange = { minsText = it }, label = { Text("Duration (minutes, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value = startLabel, onValueChange = { startLabel = it }, label = { Text("Origin label") })
                OutlinedTextField(value = endLabel, onValueChange = { endLabel = it }, label = { Text("Destination label") })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c ->
                        FilterChip(selected = catId == c.id, onClick = { catId = c.id }, label = { Text(c.name) })
                    }
                }
                OutlinedTextField(value = rateText, onValueChange = { rateText = it }, label = { Text("Cost rate ($currency/${distUnit.label}, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") })
            }
        },
        confirmButton = {
            Button(onClick = {
                val d = distText.toDecimalOrNull() ?: return@Button
                if (d.signum() <= 0) return@Button
                val m = distUnit.toMetres(d)
                val dur = minsText.toLongOrNull()?.let { it * 60_000L }
                onSave(startDateTime, m, dur, startLabel, endLabel, catId, rateText.toDecimalOrNull(), notes)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    vm: MainViewModel,
    state: MainUiState,
    tripId: String,
    onBack: () -> Unit,
) {
    val trip = state.trips.firstOrNull { it.id == tripId }
    val active = state.activeVehicle
    val context = LocalContext.current
    val points by vm.container.db.tripDao().observePoints(tripId).collectAsState(initial = emptyList())
    var scrubberPos by remember { mutableFloatStateOf(0f) }
    var showEditTrip by remember { mutableStateOf(false) }

    if (trip == null || active == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Trip not found") }
        return
    }
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val acceptedPts = remember(points) { points.filter { it.accepted == 1 } }
    val selectedIdx = if (acceptedPts.isEmpty()) 0 else (scrubberPos * (acceptedPts.size - 1)).toInt().coerceIn(0, acceptedPts.size - 1)
    val selectedPt = acceptedPts.getOrNull(selectedIdx)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trip Detail") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { showEditTrip = true }) { Icon(Icons.Default.Edit, contentDescription = "Edit trip") }
                    IconButton(onClick = {
                        val gpxPts = acceptedPts.map {
                            GpxPoint(it.segmentNo, it.latitude, it.longitude, it.altitudeM, Instant.ofEpochMilli(it.capturedMs))
                        }
                        val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "trip_${trip.id.take(8)}.gpx", "application/gpx+xml") { out ->
                            SelectiveExporter.exportGpx(trip.startLabel ?: trip.startLocal, gpxPts, out)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share GPX"))
                    }) { Icon(Icons.Default.Share, contentDescription = "Export GPX") }
                },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${trip.startLocal.take(16).replace('T', ' ')} • ${trip.source} (${trip.status})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("Distance: ${trip.distanceM?.let { formatDistance(it, distUnit) } ?: "Unknown"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        trip.activeDurationMs?.let { Text("Active duration: ${it / 60_000} min", style = MaterialTheme.typography.bodyMedium) }
                        trip.maxSpeedMps?.let { Text("Max speed: ${"%.1f".format(it * 3.6)} km/h", style = MaterialTheme.typography.bodyMedium) }
                    }
                    trip.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            // Route polyline canvas & scrubber
            if (acceptedPts.size >= 2) {
                Text("Route & Scrubber", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                RouteCanvas(points = acceptedPts, highlightIndex = selectedIdx)
                Slider(value = scrubberPos, onValueChange = { scrubberPos = it })
                selectedPt?.let { pt ->
                    Text(
                        "Sample #${pt.seq}: (${ "%.4f".format(pt.latitude) }, ${ "%.4f".format(pt.longitude) })" +
                            (pt.speedMps?.let { " • ${"%.1f".format(it * 3.6)} km/h" } ?: "") +
                            (pt.altitudeM?.let { " • ${"%.0f".format(it)} m" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                val speedPts = acceptedPts.mapIndexedNotNull { i, p -> p.speedMps?.let { ChartPoint("#$i", it * 3.6) } }
                ChartWithTableToggle("Speed Profile", "km/h", speedPts)

                val altPts = acceptedPts.mapIndexedNotNull { i, p -> p.altitudeM?.let { ChartPoint("#$i", it) } }
                ChartWithTableToggle("Altitude Profile", "m", altPts)
            }

            if (trip.odoId == null && (trip.distanceM ?: 0L) > 0) {
                Button(onClick = { vm.approveTripOdo(trip.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Propose & Apply Odometer Update (+${formatDistance(trip.distanceM!!, distUnit)})")
                }
            } else if (trip.odoId != null) {
                Text("Odometer observation recorded from this trip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            OutlinedButton(
                onClick = { vm.deleteTrip(trip.id); onBack() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete Trip") }
        }
    }

    if (showEditTrip) {
        var editDateTime by remember(trip) {
            mutableStateOf(runCatching { LocalDateTime.parse(trip.startLocal) }.getOrDefault(LocalDateTime.now()))
        }
        var distText by remember(trip) {
            mutableStateOf(trip.distanceM?.let { distUnit.fromMetres(it).setScale(2, RoundingMode.HALF_EVEN).plain() } ?: "")
        }
        var minsText by remember(trip) { mutableStateOf(trip.activeDurationMs?.let { (it / 60_000L).toString() } ?: "") }
        var startLabel by remember(trip) { mutableStateOf(trip.startLabel ?: "") }
        var endLabel by remember(trip) { mutableStateOf(trip.endLabel ?: "") }
        var catId by remember(trip) { mutableStateOf(trip.categoryId) }
        var rateText by remember(trip) { mutableStateOf(trip.rateDecimal ?: "") }
        var notes by remember(trip) { mutableStateOf(trip.notes ?: "") }
        AlertDialog(
            onDismissRequest = { showEditTrip = false },
            title = { Text("Edit Trip") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DateTimeSelectorRow(dateTime = editDateTime, onDateTimeChange = { editDateTime = it })
                    OutlinedTextField(value = distText, onValueChange = { distText = it }, label = { Text("Distance (${distUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = minsText, onValueChange = { minsText = it }, label = { Text("Duration (minutes)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = startLabel, onValueChange = { startLabel = it }, label = { Text("Origin label") })
                    OutlinedTextField(value = endLabel, onValueChange = { endLabel = it }, label = { Text("Destination label") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.tripCategories.forEach { c ->
                            FilterChip(selected = catId == c.id, onClick = { catId = c.id }, label = { Text(c.name) })
                        }
                    }
                    OutlinedTextField(value = rateText, onValueChange = { rateText = it }, label = { Text("Cost rate (${active.currency}/${distUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val m = distText.toDecimalOrNull()?.takeIf { it.signum() >= 0 }?.let { distUnit.toMetres(it) } ?: trip.distanceM
                    val dur = minsText.toLongOrNull()?.let { it * 60_000L }
                    vm.updateTrip(trip, editDateTime, m, dur, startLabel, endLabel, catId, rateText.toDecimalOrNull(), notes)
                    showEditTrip = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditTrip = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RouteCanvas(points: List<TripPointEntity>, highlightIndex: Int) {
    val minLat = points.minOf { it.latitude }
    val maxLat = points.maxOf { it.latitude }
    val minLon = points.minOf { it.longitude }
    val maxLon = points.maxOf { it.longitude }
    val dLat = (maxLat - minLat).let { if (it < 1e-6) 1e-4 else it }
    val dLon = (maxLon - minLon).let { if (it < 1e-6) 1e-4 else it }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(PvlBrandColors.TelemetrySurface)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(200.dp).padding(18.dp)) {
            val w = size.width
            val h = size.height
            val gridStep = 28.dp.toPx()
            var gx = 0f
            while (gx < w) {
                drawLine(PvlBrandColors.TelemetryGrid, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                gx += gridStep
            }
            var gy = 0f
            while (gy < h) {
                drawLine(PvlBrandColors.TelemetryGrid, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                gy += gridStep
            }

            fun toOffset(p: TripPointEntity): Offset {
                val x = ((p.longitude - minLon) / dLon * w).toFloat()
                val y = (h - (p.latitude - minLat) / dLat * h).toFloat()
                return Offset(x, y)
            }

            val grouped = points.groupBy { it.segmentNo }
            grouped.values.forEach { segPts ->
                if (segPts.size >= 2) {
                    val path = Path()
                    segPts.forEachIndexed { i, p ->
                        val o = toOffset(p)
                        if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                    }
                    drawPath(
                        path,
                        color = PvlBrandColors.TelemetryRouteGlow.copy(alpha = 0.28f),
                        style = Stroke(width = 14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path,
                        color = PvlBrandColors.TelemetryRouteStroke,
                        style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            points.firstOrNull()?.let { startPt ->
                drawCircle(color = PvlBrandColors.TelemetryStartPin, radius = 8f, center = toOffset(startPt))
            }
            points.lastOrNull()?.let { endPt ->
                drawCircle(color = PvlBrandColors.TelemetryEndPin, radius = 8f, center = toOffset(endPt))
            }
            points.getOrNull(highlightIndex)?.let { hp ->
                val center = toOffset(hp)
                drawCircle(color = PvlBrandColors.TelemetryEndPin, radius = 12f, center = center)
                drawCircle(color = PvlBrandColors.TelemetryRouteStroke, radius = 7f, center = center)
            }
        }
    }
}
