package com.personal.vehicleledger.ui.trips

import android.content.Intent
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
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatDayTime
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeStatus
import com.pvl.domain.DistanceUnit
import com.pvl.domain.gpx.GpxPoint
import kotlinx.coroutines.launch
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    vm: MainViewModel,
    state: MainUiState,
    tripId: String,
    onEdit: () -> Unit,
    onBack: () -> Unit,
) {
    val trip = state.trips.firstOrNull { it.id == tripId }
    val active = state.activeVehicle
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val points by remember(tripId) { vm.container.db.tripDao().observePoints(tripId) }.collectAsState(initial = emptyList())
    val stops by remember(tripId) { vm.container.db.tripDao().observeStops(tripId) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }
    var scrubberPos by remember { mutableFloatStateOf(0f) }

    if (trip == null || active == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Trip not found") }
        return
    }
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val speedFactor = if (distUnit == DistanceUnit.MI) 2.23693629 else 3.6
    val speedUnitLabel = if (distUnit == DistanceUnit.MI) "mph" else "km/h"
    val acceptedPts = remember(points) { points.filter { it.accepted == 1 } }
    val selectedIdx = if (acceptedPts.isEmpty()) 0 else (scrubberPos * (acceptedPts.size - 1)).toInt().coerceIn(0, acceptedPts.size - 1)
    val selectedPt = acceptedPts.getOrNull(selectedIdx)

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = listOfNotNull(trip.startLabel, trip.endLabel).joinToString(" → ").ifBlank { "Trip Detail" },
                onBack = onBack,
                actions = {
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit trip") }
                    IconButton(enabled = !isExporting, onClick = {
                        val gpxPts = acceptedPts.map {
                            GpxPoint(it.segmentNo, it.latitude, it.longitude, it.altitudeM, Instant.ofEpochMilli(it.capturedMs))
                        }
                        isExporting = true
                        scope.launch {
                            try {
                                val intent = SelectiveExporter.prepareShareIntent(context, "trip_${trip.id.take(8)}.gpx", "application/gpx+xml") { out ->
                                    SelectiveExporter.exportGpx(trip.startLabel ?: trip.startLocal, gpxPts, out)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share GPX"))
                            } finally {
                                isExporting = false
                            }
                        }
                    }) { Icon(Icons.Default.Share, contentDescription = "Export GPX") }
                },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${formatDayTime(trip.startLocal, currentLocale())} • ${humanizeCode(trip.source)} (${humanizeStatus(trip.status)})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("Distance: ${trip.distanceM?.let { formatDistance(it, distUnit) } ?: "Unknown"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        trip.activeDurationMs?.let { Text("Active duration: ${it / 60_000} min", style = MaterialTheme.typography.bodyMedium) }
                        trip.maxSpeedMps?.let { Text("Max speed: ${"%.1f".format(it * speedFactor)} $speedUnitLabel", style = MaterialTheme.typography.bodyMedium) }
                    }
                    trip.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            // Route polyline canvas & scrubber
            if (acceptedPts.size >= 2) {
                var showMapConsent by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Route & Scrubber", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FilterChip(
                        selected = state.prefs.openFreeMapOptIn,
                        onClick = {
                            if (state.prefs.openFreeMapOptIn) {
                                vm.updatePrefs { it.copy(openFreeMapOptIn = false) }
                            } else {
                                showMapConsent = true
                            }
                        },
                        label = { Text(stringResource(R.string.trip_map_toggle)) },
                        leadingIcon = { Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
                    )
                }
                RouteCanvas(
                    points = acceptedPts,
                    stops = stops,
                    highlightIndex = selectedIdx,
                    distUnit = distUnit,
                    onlineMapOptIn = state.prefs.openFreeMapOptIn,
                )
                if (showMapConsent) {
                    OnlineMapConsentDialog(
                        onAgree = {
                            showMapConsent = false
                            vm.updatePrefs { it.copy(openFreeMapOptIn = true) }
                        },
                        onDismiss = { showMapConsent = false },
                    )
                }
                Slider(value = scrubberPos, onValueChange = { scrubberPos = it })
                selectedPt?.let { pt ->
                    Text(
                        "Sample #${pt.seq}: (${ "%.4f".format(pt.latitude) }, ${ "%.4f".format(pt.longitude) })" +
                            (pt.speedMps?.let { " • ${"%.1f".format(it * speedFactor)} $speedUnitLabel" } ?: "") +
                            (pt.altitudeM?.let { " • ${"%.0f".format(it)} m" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (stops.isNotEmpty()) {
                    Text("Detected Stops (${stops.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    stops.forEachIndexed { idx, s ->
                        val durMin = ((s.endMs - s.startMs) / 60_000L).coerceAtLeast(0L)
                        Text(
                            "Stop #${idx + 1}: ${durMin}m • ${s.method}" +
                                (if (s.latitude != null && s.longitude != null) " (${"%.4f".format(s.latitude)}, ${"%.4f".format(s.longitude)})" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val speedPts = remember(acceptedPts, speedFactor) {
                    acceptedPts.mapIndexedNotNull { i, p -> p.speedMps?.let { ChartPoint("#$i", it * speedFactor) } }
                }
                ChartWithTableToggle("Speed Profile", speedUnitLabel, speedPts)

                val altPts = remember(acceptedPts) {
                    acceptedPts.mapIndexedNotNull { i, p -> p.altitudeM?.let { ChartPoint("#$i", it) } }
                }
                ChartWithTableToggle("Altitude Profile", "m", altPts)
            }

            if (trip.odoId == null && (trip.distanceM ?: 0L) > 0) {
                PrimaryButton(onClick = { vm.approveTripOdo(trip.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Propose & Apply Odometer Update (+${formatDistance(trip.distanceM!!, distUnit)})")
                }
            } else if (trip.odoId != null) {
                Text("Odometer observation recorded from this trip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            SecondaryButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                destructive = true,
            ) { Text("Delete Trip") }
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "Delete Trip?",
            body = "This removes the trip and any odometer reading created from it.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteTrip(trip.id)
                onBack()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

}
