package com.personal.vehicleledger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.db.VehicleEntity
import com.pvl.domain.DistanceUnit
import com.pvl.domain.plain
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun VehicleSwitcherBar(
    vehicles: List<VehicleEntity>,
    activeVehicle: VehicleEntity?,
    onSelectVehicle: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeOnly = vehicles.filter { it.archived == 0 }
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vehicle_switcher")
                .clickable(enabled = activeOnly.isNotEmpty()) { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        activeVehicle?.name ?: "No active vehicle",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (activeVehicle != null) "${activeVehicle.currency} • ${activeVehicle.distanceUnit}" else "Tap Garage to add your first vehicle",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (activeOnly.size > 1) {
                    Icon(Icons.Default.ArrowDropDown, contentDescription = "Switch vehicle")
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            activeOnly.forEach { v ->
                DropdownMenuItem(
                    text = { Text("${v.name} (${v.currency})") },
                    onClick = {
                        expanded = false
                        onSelectVehicle(v.id)
                    },
                )
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String = "Confirm",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                else ButtonDefaults.buttonColors(),
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun EmptyStateCard(title: String, message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                FilledTonalButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

data class ChartPoint(val label: String, val value: Double)

/**
 * Accessible line/bar chart with labeled units and a 1-tap Data Table toggle (NFR-08 / FR-15 AC4).
 */
@Composable
fun ChartWithTableToggle(
    title: String,
    unitLabel: String,
    points: List<ChartPoint>,
    isBar: Boolean = false,
) {
    var showTable by remember { mutableStateOf(false) }
    val lineColor = MaterialTheme.colorScheme.primary
    val barColor = MaterialTheme.colorScheme.secondary

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Unit: $unitLabel", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(
                    onClick = { showTable = !showTable },
                    modifier = Modifier.semantics { contentDescription = if (showTable) "Show chart" else "Show data table" },
                ) {
                    Icon(Icons.Default.TableChart, contentDescription = null)
                }
            }

            if (points.isEmpty()) {
                Text("Unavailable — insufficient valid data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (showTable) {
                points.forEach { pt ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(pt.label, style = MaterialTheme.typography.bodySmall)
                        Text("${"%.2f".format(pt.value)} $unitLabel", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    }
                    HorizontalDivider()
                }
            } else {
                val minV = points.minOf { it.value }
                val maxV = points.maxOf { it.value }
                val span = (maxV - minV).let { if (it <= 1e-9) 1.0 else it }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .semantics { contentDescription = "$title chart with ${points.size} points in $unitLabel" }
                ) {
                    val w = size.width
                    val h = size.height
                    if (isBar) {
                        val barW = (w / points.size.coerceAtLeast(1)) * 0.6f
                        val gap = (w / points.size.coerceAtLeast(1))
                        val maxBar = maxV.coerceAtLeast(1e-6)
                        points.forEachIndexed { idx, pt ->
                            val bh = ((pt.value / maxBar) * (h - 16f)).toFloat().coerceAtLeast(4f)
                            drawRect(
                                color = barColor,
                                topLeft = Offset(idx * gap + gap * 0.2f, h - bh),
                                size = androidx.compose.ui.geometry.Size(barW, bh),
                            )
                        }
                    } else if (points.size == 1) {
                        drawCircle(color = lineColor, radius = 8f, center = Offset(w / 2f, h / 2f))
                    } else {
                        val path = Path()
                        points.forEachIndexed { idx, pt ->
                            val x = idx.toFloat() / (points.size - 1) * (w - 16f) + 8f
                            val y = h - 12f - (((pt.value - minV) / span) * (h - 24f)).toFloat()
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            drawCircle(color = lineColor, radius = 5f, center = Offset(x, y))
                        }
                        drawPath(path, color = lineColor, style = Stroke(width = 4f))
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Min: ${"%.2f".format(minV)} $unitLabel", style = MaterialTheme.typography.labelSmall)
                    Text("Max: ${"%.2f".format(maxV)} $unitLabel", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

fun formatDistance(metres: Long, unit: DistanceUnit): String =
    "${unit.fromMetres(metres).setScale(1, RoundingMode.HALF_EVEN).plain()} ${unit.label}"

fun formatMoney(amount: String?, currency: String, privacyMode: Boolean = false): String = when {
    privacyMode -> "••• $currency"
    amount == null -> "Unknown"
    else -> "${BigDecimal(amount).setScale(2, RoundingMode.HALF_EVEN).plain()} $currency"
}
