package com.personal.vehicleledger.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import java.math.BigDecimal

fun vehicleIconForKind(kind: String?): ImageVector = when (kind?.uppercase()) {
    "SCOOTER", "MOTORCYCLE", "BIKE" -> Icons.Default.TwoWheeler
    else -> Icons.Default.DirectionsCar
}

@Composable
fun VehicleSwitcherBar(
    vehicles: List<VehicleEntity>,
    activeVehicle: VehicleEntity?,
    onSelectVehicle: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val activeOnly = vehicles.filter { it.archived == 0 }
    var expanded by remember { mutableStateOf(false) }
    val vIcon = vehicleIconForKind(activeVehicle?.kind)

    Box(modifier = modifier) {
        Surface(
            onClick = { if (activeOnly.isNotEmpty()) expanded = true },
            enabled = activeOnly.isNotEmpty(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.5.dp,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .then(if (compact) Modifier.widthIn(max = 220.dp) else Modifier.fillMaxWidth())
                .testTag("vehicle_switcher"),
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (compact) 12.dp else 14.dp,
                    vertical = if (compact) 8.dp else 10.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    vIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f, fill = !compact)) {
                    Text(
                        activeVehicle?.name ?: "No active vehicle",
                        style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!compact) {
                        Text(
                            if (activeVehicle != null) "${activeVehicle.currency} • ${activeVehicle.distanceUnit}" else "Tap Garage to add your first vehicle",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (activeOnly.size > 1) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Default.UnfoldMore,
                        contentDescription = "Switch vehicle",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            activeOnly.forEach { v ->
                val isSelected = v.id == activeVehicle?.id
                DropdownMenuItem(
                    leadingIcon = { Icon(vehicleIconForKind(v.kind), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    text = {
                        Text(
                            "${v.name} (${v.currency})",
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "Active",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelectVehicle(v.id)
                    },
                )
            }
        }
    }
}

/**
 * Forest-pine blueprint showcase card for the currently active vehicle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActiveVehicleHeroCard(
    vehicle: VehicleEntity,
    tank: TankEntity?,
    fillCount: Int,
    odometer: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val heroShape = RoundedCornerShape(22.dp)
    val gradient = Brush.linearGradient(
        listOf(
            PvlBrandColors.HeroForestStart,
            PvlBrandColors.HeroForestMid,
            PvlBrandColors.HeroForestEnd,
        )
    )
    val vIcon = vehicleIconForKind(vehicle.kind)
    val subtitleParts = listOfNotNull(
        vehicle.modelYear?.toString(),
        vehicle.make?.takeIf { it.isNotBlank() },
        vehicle.model?.takeIf { it.isNotBlank() && !it.equals(vehicle.make, ignoreCase = true) },
        vehicle.description?.trim()?.takeIf { it.isNotBlank() },
    )
    val fuelLabel = tank?.let { humanizeFuel(it.fuelFamily) } ?: "Fuel"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(heroShape)
            .background(gradient)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val step = 28.dp.toPx()
            var x = 0f
            while (x < size.width) {
                drawLine(PvlBrandColors.HeroGridLine, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(PvlBrandColors.HeroGridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
            // Subtle architectural diagonal light beams
            drawLine(
                PvlBrandColors.HeroDiagonalBeam,
                Offset(size.width * 0.45f, size.height),
                Offset(size.width * 0.85f, 0f),
                strokeWidth = 36.dp.toPx(),
            )
            drawLine(
                PvlBrandColors.HeroDiagonalBeam,
                Offset(size.width * 0.72f, size.height),
                Offset(size.width * 1.05f, 0f),
                strokeWidth = 22.dp.toPx(),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(vIcon, contentDescription = null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(14.dp))
                    Text(
                        "ACTIVE VEHICLE",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.2.sp,
                        color = Color.White.copy(alpha = 0.78f),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    vehicle.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitleParts.isNotEmpty()) {
                    Text(
                        subtitleParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    odometer?.let { HeroGlassPill("Odo $it") }
                    HeroGlassPill(fuelLabel)
                    tank?.capacityDecimal?.let { cap ->
                        HeroGlassPill(formatQuantity(cap.toDecimalStringClean(), tank.displayUnit))
                    }
                    HeroGlassPill("${vehicle.currency} · ${vehicle.distanceUnit}")
                }
            }

            Spacer(Modifier.width(10.dp))

            // Frosted circular vehicle crest
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        vIcon,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        "$fillCount fills",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroGlassPill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = PvlBrandColors.HeroPillBg,
        border = BorderStroke(1.dp, PvlBrandColors.HeroPillBorder),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.94f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

private fun String.toDecimalStringClean(): String =
    runCatching { BigDecimal(this).stripTrailingZeros().toPlainString() }.getOrDefault(this)
