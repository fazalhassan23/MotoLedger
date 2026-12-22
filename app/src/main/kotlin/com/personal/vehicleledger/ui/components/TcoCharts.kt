package com.personal.vehicleledger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pvl.domain.CostClass
import com.pvl.domain.MonthlyTcoPoint
import com.pvl.domain.TcoSlice
import com.pvl.domain.TcoSummary
import com.pvl.domain.plain
import java.math.BigDecimal

private fun colorForCostClass(costClass: CostClass): Color = when (costClass) {
    CostClass.FUEL -> Color(0xFFE67E22)
    CostClass.VARIABLE -> Color(0xFF16A085)
    CostClass.FIXED -> Color(0xFF4F46E5)
    CostClass.DEPRECIATION -> Color(0xFFE11D48)
}

@Composable
fun TcoDonutChart(
    slices: List<TcoSlice>,
    totalAmount: BigDecimal,
    currency: String,
    privacyMode: Boolean,
    modifier: Modifier = Modifier,
) {
    var selectedClass by remember(slices) { mutableStateOf<CostClass?>(null) }
    val selectedSlice = slices.firstOrNull { it.costClass == selectedClass }

    PremiumCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Cost Breakdown", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (selectedSlice != null) {
                    Text(
                        "Tap slice to reset",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.clickable { selectedClass = null },
                    )
                }
            }

            if (slices.isEmpty()) {
                Text(
                    "No positive cost records in this period yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Box(
                modifier = Modifier.fillMaxWidth().height(190.dp),
                contentAlignment = Alignment.Center,
            ) {
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                Canvas(modifier = Modifier.size(176.dp)) {
                    val strokeWidth = 26.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    val arcSize = Size(diameter, diameter)

                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth),
                    )

                    val totalFloat = slices.sumOf { it.amount.toDouble() }.coerceAtLeast(0.0001)
                    var startAngle = -90f
                    val gap = if (slices.size > 1) 2.5f else 0f

                    slices.forEach { slice ->
                        val rawSweep = (slice.amount.toDouble() / totalFloat * 360.0).toFloat()
                        val sweep = (rawSweep - gap).coerceAtLeast(1f)
                        val isHighlighted = selectedClass == null || selectedClass == slice.costClass
                        val color = colorForCostClass(slice.costClass).copy(alpha = if (isHighlighted) 1f else 0.28f)
                        val width = if (selectedClass == slice.costClass) strokeWidth * 1.15f else strokeWidth
                        drawArc(
                            color = color,
                            startAngle = startAngle + gap / 2f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = width, cap = StrokeCap.Butt),
                        )
                        startAngle += rawSweep
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = selectedSlice?.label ?: "Gross Costs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatMoney(selectedSlice?.amount ?: totalAmount, currency, privacyMode),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (selectedSlice != null) {
                        Text(
                            text = "${selectedSlice.sharePercent.plain()}% share",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorForCostClass(selectedSlice.costClass),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                slices.forEach { slice ->
                    val active = selectedClass == slice.costClass
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) colorForCostClass(slice.costClass).copy(alpha = 0.12f) else Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedClass = if (active) null else slice.costClass
                            },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(colorForCostClass(slice.costClass)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                slice.label,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                formatMoney(slice.amount, currency, privacyMode),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${slice.sharePercent.plain()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.widthIn(min = 42.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TcoStackedMonthlyBarChart(
    series: List<MonthlyTcoPoint>,
    avgMonthlyGross: BigDecimal?,
    currency: String,
    privacyMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val visible = remember(series) { series.takeLast(12) }

    PremiumCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Monthly Spend (Stacked)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (avgMonthlyGross != null && avgMonthlyGross.signum() > 0) {
                    Text(
                        "Avg: ${formatMoney(avgMonthlyGross, currency, privacyMode)}/mo",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (visible.isEmpty()) {
                Text(
                    "No monthly spend history in this period yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            val fuelColor = colorForCostClass(CostClass.FUEL)
            val varColor = colorForCostClass(CostClass.VARIABLE)
            val fixColor = colorForCostClass(CostClass.FIXED)
            val avgLineColor = MaterialTheme.colorScheme.secondary
            val gridColor = MaterialTheme.colorScheme.outlineVariant

            Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
                val maxVal = visible.maxOf { it.gross.toDouble() }.coerceAtLeast(1.0)
                val barSlot = size.width / visible.size
                val barWidth = (barSlot * 0.58f).coerceIn(10f, 44f)
                val topPad = 8.dp.toPx()
                val chartH = size.height - topPad

                // Baseline
                drawLine(
                    color = gridColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )

                visible.forEachIndexed { idx, pt ->
                    val cx = barSlot * idx + (barSlot - barWidth) / 2f
                    val fuelH = (pt.fuel.toDouble() / maxVal * chartH).toFloat()
                    val varH = (pt.variable.toDouble() / maxVal * chartH).toFloat()
                    val fixH = (pt.fixed.toDouble() / maxVal * chartH).toFloat()

                    var currentBottom = size.height
                    if (fuelH > 0.5f) {
                        drawRoundRect(
                            color = fuelColor,
                            topLeft = Offset(cx, currentBottom - fuelH),
                            size = Size(barWidth, fuelH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                        currentBottom -= fuelH
                    }
                    if (varH > 0.5f) {
                        drawRoundRect(
                            color = varColor,
                            topLeft = Offset(cx, currentBottom - varH),
                            size = Size(barWidth, varH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                        currentBottom -= varH
                    }
                    if (fixH > 0.5f) {
                        drawRoundRect(
                            color = fixColor,
                            topLeft = Offset(cx, currentBottom - fixH),
                            size = Size(barWidth, fixH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }

                // Dashed average monthly burn-rate line
                if (avgMonthlyGross != null && avgMonthlyGross.signum() > 0) {
                    val avgY = size.height - (avgMonthlyGross.toDouble() / maxVal * chartH).toFloat()
                    drawLine(
                        color = avgLineColor,
                        start = Offset(0f, avgY),
                        end = Offset(size.width, avgY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    )
                }
            }

            // Month labels row (first, middle, last when > 6 months, else all)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val labels = if (visible.size <= 6) {
                    visible.map { "${it.month.year % 100}-${"%02d".format(it.month.monthValue)}" }
                } else {
                    listOf(
                        visible.first(),
                        visible[visible.size / 2],
                        visible.last(),
                    ).map { "${it.month.year % 100}-${"%02d".format(it.month.monthValue)}" }
                }
                labels.forEach { lbl ->
                    Text(lbl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Legend
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendChip("Fuel", fuelColor)
                LegendChip("Variable", varColor)
                LegendChip("Fixed", fixColor)
            }
        }
    }
}

@Composable
private fun LegendChip(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Per-distance and per-day figures can be impossible to work out, which is not the same as an unknown amount. */
private fun moneyOrUnavailable(amount: BigDecimal?, currency: String, privacyMode: Boolean): String =
    if (amount == null) "Unavailable" else formatMoney(amount, currency, privacyMode)

@Composable
fun TcoUnitEconomicsCard(
    tco: TcoSummary,
    privacyMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val unit = tco.distanceUnit.label
    val items = buildList {
        add("Total / $unit" to moneyOrUnavailable(tco.costPerDistanceUnit, tco.currency, privacyMode))
        add("Fuel / $unit" to moneyOrUnavailable(tco.fuelPerDistanceUnit, tco.currency, privacyMode))
        add("Variable / $unit" to moneyOrUnavailable(tco.variablePerDistanceUnit, tco.currency, privacyMode))
        add("Fixed / $unit" to moneyOrUnavailable(tco.fixedPerDistanceUnit, tco.currency, privacyMode))
        add("Cost / Day" to moneyOrUnavailable(tco.costPerDay, tco.currency, privacyMode))
        add("Cost / Month" to moneyOrUnavailable(tco.costPerMonth, tco.currency, privacyMode))
        add("Cost / Year" to moneyOrUnavailable(tco.costPerYear, tco.currency, privacyMode))
        val distText = tco.totalDistanceM?.let {
            formatDistance(it, tco.distanceUnit)
        } ?: "Unavailable"
        add("Distance" to distText)
    }

    PremiumCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Unit Economics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            items.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (label, value) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(2.dp))
                                Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
