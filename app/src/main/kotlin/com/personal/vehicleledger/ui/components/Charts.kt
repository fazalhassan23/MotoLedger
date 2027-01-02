package com.personal.vehicleledger.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import java.math.BigDecimal
import kotlin.math.abs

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
