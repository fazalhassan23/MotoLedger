package com.personal.vehicleledger.ui.components

import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.theme.LedgerTone
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@Composable
fun PremiumCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.5.dp,
            tonalElevation = 0.dp,
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.5.dp,
            tonalElevation = 0.dp,
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun IconSquircle(
    icon: ImageVector,
    backgroundColor: Color,
    iconTint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    cornerRadius: Dp = 11.dp,
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = backgroundColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun StatusPill(text: String, tone: LedgerTone, modifier: Modifier = Modifier) =
    StatusPill(text, tone.container, tone.content, modifier)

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

/** Shown wherever a screen needs a vehicle and there is none yet. */
@Composable
fun NoVehicleState(onAddVehicle: () -> Unit) {
    EmptyStateCard(
        title = "Add a vehicle first",
        message = "Fuel, costs, trips and reminders are kept separately for each vehicle.",
        actionLabel = "Add vehicle",
        onAction = onAddVehicle,
    )
}

@Composable
fun EmptyStateCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    icon: ImageVector = Icons.Default.DirectionsCar,
    onAction: (() -> Unit)? = null,
) {
    PremiumCard {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            IconSquircle(
                icon = icon,
                backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.secondary,
                size = 44.dp,
                iconSize = 22.dp,
                cornerRadius = 13.dp,
            )
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(2.dp))
                PrimaryButton(
                    onClick = onAction,
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

private const val TABLE_PAGE_SIZE = 100
private const val CHART_COLUMN_PX = 2f

data class ChartPoint(val label: String, val value: Double)

/** The value range a chart draws. [fraction] maps a value to its height, from 0 (bottom) to 1 (top). */
internal data class ChartAxis(val bottom: Double, val top: Double) {
    val middle: Double get() = (bottom + top) / 2
    fun fraction(value: Double): Float = ((value - bottom) / (top - bottom)).toFloat().coerceIn(0f, 1f)
}

/**
 * Bars must start at zero, or their lengths mislead. Lines fit the data instead, and a flat
 * series gets headroom on both sides so it runs through the middle of the chart.
 */
internal fun chartAxis(values: List<Double>, startAtZero: Boolean): ChartAxis {
    val max = values.max()
    if (startAtZero) return ChartAxis(0.0, if (max > 0) max else 1.0)
    val min = values.min()
    val isFlat = max - min < 1e-9
    val headroom = if (isFlat) abs(max).times(0.1).coerceAtLeast(1.0) else 0.0
    return ChartAxis(min - headroom, max + headroom)
}

/** Every label when few bars leave room for it, otherwise first, middle and last. */
internal fun chartLabels(labels: List<String>, isBar: Boolean): List<String> = when {
    labels.size <= 3 || (isBar && labels.size <= 6) -> labels
    // Evenly spread labels only line up with evenly spread points, so skip the middle one if there isn't one.
    labels.size % 2 == 0 -> listOf(labels.first(), labels.last())
    else -> listOf(labels.first(), labels[labels.size / 2], labels.last())
}

/**
 * The values a line needs when drawn over [columns] columns: the first, the last, and the lowest and highest in
 * each column. A GPS trip has far more points than a phone has pixels, and drawing them all makes scrolling stutter.
 */
internal fun chartLineIndices(values: List<Double>, columns: Int): List<Int> {
    if (columns < 1 || values.size <= columns * 2) return values.indices.toList()
    return buildSet {
        add(0)
        for (column in 0 until columns) {
            val from = (column.toLong() * values.size / columns).toInt()
            val until = ((column + 1L) * values.size / columns).toInt()
            val low = (from until until).minBy { values[it] }
            val high = (from until until).maxBy { values[it] }
            add(minOf(low, high))
            add(maxOf(low, high))
        }
        add(values.lastIndex)
    }.toList()
}

private fun formatAxisValue(value: Double, axis: ChartAxis): String =
    formatNumber(BigDecimal(value), maxDecimals = if (axis.top >= 1000) 0 else 1)

@Composable
private fun AxisLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

/**
 * Accessible line/bar chart with dashed reference gridlines, soft area gradient,
 * hollow circular markers, labeled units, and a 1-tap Data Table toggle (NFR-08 / FR-15 AC4).
 */
@Composable
fun ChartWithTableToggle(
    title: String,
    unitLabel: String,
    points: List<ChartPoint>,
    isBar: Boolean = false,
) {
    var showTable by remember { mutableStateOf(false) }
    var visibleRows by remember { mutableIntStateOf(TABLE_PAGE_SIZE) }
    val lineColor = MaterialTheme.colorScheme.secondary
    val barStart = MaterialTheme.colorScheme.secondary
    val barEnd = MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    PremiumCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(unitLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(
                    onClick = { showTable = !showTable },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.semantics { contentDescription = if (showTable) "Show chart" else "Show data table" },
                ) {
                    Icon(
                        if (showTable) Icons.AutoMirrored.Filled.ShowChart else Icons.Default.TableChart,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            if (points.isEmpty()) {
                Text("Unavailable — insufficient valid data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (showTable) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        points.take(visibleRows).forEachIndexed { i, pt ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(pt.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${formatNumber(BigDecimal(pt.value))} $unitLabel", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            if (i < points.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        }
                        // A GPS trip has thousands of points. Showing them all at once would freeze the app.
                        if (points.size > visibleRows) {
                            TextButton(onClick = { visibleRows += TABLE_PAGE_SIZE }, modifier = Modifier.fillMaxWidth()) {
                                Text("${stringResource(R.string.logs_load_more)} (${points.size - visibleRows})")
                            }
                        }
                    }
                }
            } else {
                val minV = points.minOf { it.value }
                val maxV = points.maxOf { it.value }
                val axis = chartAxis(points.map { it.value }, startAtZero = isBar)

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        modifier = Modifier.height(148.dp).padding(end = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End,
                    ) {
                        AxisLabel(formatAxisValue(axis.top, axis))
                        AxisLabel(formatAxisValue(axis.middle, axis))
                        AxisLabel(formatAxisValue(axis.bottom, axis))
                    }

                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(148.dp)
                            .semantics { contentDescription = "$title chart with ${points.size} points in $unitLabel" }
                    ) {
                        val w = size.width
                        val h = size.height
                        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                        listOf(10f, h / 2f, h - 10f).forEach { gy ->
                            drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1.5f, pathEffect = dash)
                        }

                        if (isBar) {
                            val gap = w / points.size.coerceAtLeast(1)
                            val barW = (gap * 0.56f).coerceAtLeast(6f)
                            val brush = Brush.verticalGradient(listOf(barStart, barEnd))
                            points.forEachIndexed { idx, pt ->
                                val bh = (axis.fraction(pt.value) * (h - 10f)).coerceAtLeast(4f)
                                drawRoundRect(
                                    brush = brush,
                                    topLeft = Offset(idx * gap + (gap - barW) / 2f, h - bh),
                                    size = Size(barW, bh),
                                    cornerRadius = CornerRadius(8f, 8f),
                                )
                            }
                        } else if (points.size == 1) {
                            val c = Offset(w / 2f, h / 2f)
                            drawCircle(color = surfaceColor, radius = 9f, center = c)
                            drawCircle(color = lineColor, radius = 9f, center = c, style = Stroke(width = 4f))
                        } else {
                            val linePath = Path()
                            val areaPath = Path()
                            val coords = chartLineIndices(points.map { it.value }, columns = (w / CHART_COLUMN_PX).toInt()).map { idx ->
                                val pt = points[idx]
                                val x = idx.toFloat() / (points.size - 1) * (w - 20f) + 10f
                                val y = h - 10f - axis.fraction(pt.value) * (h - 20f)
                                Offset(x, y)
                            }
                            coords.forEachIndexed { idx, pt ->
                                if (idx == 0) {
                                    linePath.moveTo(pt.x, pt.y)
                                    areaPath.moveTo(pt.x, h - 10f)
                                    areaPath.lineTo(pt.x, pt.y)
                                } else {
                                    linePath.lineTo(pt.x, pt.y)
                                    areaPath.lineTo(pt.x, pt.y)
                                }
                            }
                            areaPath.lineTo(coords.last().x, h - 10f)
                            areaPath.close()

                            drawPath(
                                path = areaPath,
                                brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.24f), Color.Transparent)),
                            )
                            drawPath(
                                path = linePath,
                                color = lineColor,
                                style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                            val radius = if (coords.size > 20) 4.5f else 6.5f
                            val ringStroke = if (coords.size > 20) 2.5f else 3.5f
                            // Rings that would overlap only hide the line.
                            if ((w - 20f) / (points.size - 1) >= radius * 2) {
                                coords.forEach { pt ->
                                    drawCircle(color = surfaceColor, radius = radius, center = pt)
                                    drawCircle(color = lineColor, radius = radius, center = pt, style = Stroke(width = ringStroke))
                                }
                            }
                        }
                    }
                }

                val labels = chartLabels(points.map { it.label }, isBar)
                val isOneLabelPerBar = isBar && labels.size == points.size
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 32.dp),
                    horizontalArrangement = if (isOneLabelPerBar) Arrangement.SpaceAround else Arrangement.SpaceBetween,
                ) {
                    labels.forEach { AxisLabel(it) }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatusPill(
                        text = "Min: ${formatNumber(BigDecimal(minV))} $unitLabel",
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainer,
                        textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    StatusPill(
                        text = "Max: ${formatNumber(BigDecimal(maxV))} $unitLabel",
                        backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                        textColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeSelectorRow(
    dateTime: LocalDateTime,
    onDateTimeChange: (LocalDateTime) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }

    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SecondaryButton(
            onClick = { showDatePicker = true },
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.CalendarToday, contentDescription = "Pick date", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(formatDay(dateTime.toString(), currentLocale()))
        }
        SecondaryButton(
            onClick = { showTimePicker = true },
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.Schedule, contentDescription = "Pick time", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(dateTime.format(timeFmt))
        }
    }

    if (showDatePicker) {
        val initMillis = dateTime.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val sel = state.selectedDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    if (sel != null) onDateTimeChange(dateTime.with(sel))
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state)
        }
    }

    if (showTimePicker) {
        val state = rememberTimePickerState(initialHour = dateTime.hour, initialMinute = dateTime.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Select Time") },
            text = { Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = state) } },
            confirmButton = {
                TextButton(onClick = {
                    onDateTimeChange(dateTime.withHour(state.hour).withMinute(state.minute).withSecond(0))
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    optional: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }
    val parsed = remember(value) { runCatching { java.time.LocalDate.parse(value.trim()) }.getOrNull() }
    val isError = value.isNotBlank() && parsed == null

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = isError,
        supportingText = if (isError) {
            { Text("Use YYYY-MM-DD or tap calendar") }
        } else null,
        singleLine = true,
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (optional && value.isNotBlank()) {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear date")
                    }
                }
                IconButton(onClick = { showPicker = true }) {
                    Icon(Icons.Default.CalendarToday, contentDescription = "Pick date")
                }
            }
        },
        modifier = modifier.fillMaxWidth(),
    )

    if (showPicker) {
        val initDate = parsed ?: java.time.LocalDate.now()
        val initMillis = initDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        val sel = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        onValueChange(sel.toString())
                    }
                    showPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state)
        }
    }
}

fun humanizeFillKind(raw: String): String = when (raw.uppercase()) {
    "FULL" -> "Full"
    "PARTIAL" -> "Partial"
    "VIRTUAL" -> "By gauge"
    "UNKNOWN" -> "Unknown"
    else -> raw.lowercase().replaceFirstChar { it.uppercase() }
}

fun humanizeStatus(raw: String): String = when (raw.uppercase()) {
    "RECORDING" -> "Recording"
    "PAUSED" -> "Paused"
    "RECOVERABLE" -> "Interrupted"
    "SAVED" -> "Saved"
    "REVIEW" -> "Needs Review"
    "ACTIVE" -> "Active"
    "COMPLETED" -> "Completed"
    "UNRESOLVED" -> "Needs Info"
    "DUE" -> "Due"
    "URGENT" -> "Soon"
    "UPCOMING" -> "Upcoming"
    "NONE" -> "Scheduled"
    "DRAFT" -> "Draft"
    "ACTUAL" -> "Actual"
    else -> raw.lowercase().replaceFirstChar { it.uppercase() }
}
