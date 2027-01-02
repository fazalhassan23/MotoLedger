package com.pvl.domain.report

import com.pvl.domain.Analytics
import com.pvl.domain.ConsumptionEngine
import com.pvl.domain.ConsumptionSegment
import com.pvl.domain.CostRecord
import com.pvl.domain.Direction
import com.pvl.domain.DistanceUnit
import com.pvl.domain.EconomyUnit
import com.pvl.domain.FuelRecord
import com.pvl.domain.MC
import com.pvl.domain.MoneyBucket
import com.pvl.domain.QuantityUnit
import com.pvl.domain.TcoCapitalProfile
import com.pvl.domain.TcoEngine
import com.pvl.domain.TcoSummary
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.plain
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

enum class ReportType(val title: String) {
    SELLER("Seller Vehicle Summary"),
    CUSTOM("Custom Vehicle Report"),
    COST_OF_OWNERSHIP("Total Cost of Ownership"),
    ANNUAL_SUMMARY("Annual Summary"),
    FUEL_EFFICIENCY("Fuel Efficiency Report"),
    MAINTENANCE_HISTORY("Maintenance & Service History"),
    TAX_MILEAGE("Tax / Mileage Log"),
    WEEKLY_TRIP_SUMMARY("Weekly Trip Summary"),
    TRIP_LOG("Trip Log"),
}

data class ReportCostItem(
    val date: String,
    val title: String,
    val category: String,
    val amount: BigDecimal?,
    val currency: String,
    val direction: Direction,
    val odoDisplay: String?,
    val notes: String?,
)

data class ReportFuelItem(
    val date: String,
    val odoDisplay: String,
    val quantity: BigDecimal,
    val unit: QuantityUnit,
    val paid: BigDecimal?,
    val currency: String,
    val fillKind: String,
    val station: String?,
    val notes: String?,
)

data class ReportTripItem(
    val date: String,
    val weekKey: String,
    val category: String,
    val distanceM: Long?,
    val activeDurationMs: Long?,
    val startLabel: String?,
    val endLabel: String?,
    val estimateAmount: BigDecimal?,
    val currency: String?,
    val notes: String?,
)

data class ReportTankEfficiency(
    val tankName: String,
    val fuelFamily: String,
    val economyUnit: EconomyUnit,
    val canonicalUnit: String,
    val segments: List<ConsumptionSegment>,
)

data class ReportDataset(
    val vehicleName: String,
    val makeModelYear: String?,
    val vin: String?,
    val plate: String?,
    val insuranceRef: String?,
    val currency: String,
    val distanceUnit: DistanceUnit,
    val economyUnit: EconomyUnit,
    val dateRangeLabel: String,
    val generatedOn: LocalDate,
    val fuels: List<ReportFuelItem>,
    val segments: List<ConsumptionSegment>,
    val costs: List<ReportCostItem>,
    val trips: List<ReportTripItem>,
    val fuelRecordsForAnalytics: List<FuelRecord>,
    val costRecordsForAnalytics: List<CostRecord>,
    val totalDistanceM: Long? = null,
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate? = null,
    val capital: TcoCapitalProfile = TcoCapitalProfile(),
    val tankSegments: List<ReportTankEfficiency> = emptyList(),
    val fuelDatesById: Map<String, String> = emptyMap(),
)

data class CustomReportOptions(
    val includeFuel: Boolean = true,
    val includeCosts: Boolean = true,
    val includeTrips: Boolean = true,
    val includeAmounts: Boolean = true,
    val includeNotes: Boolean = true,
    val includeVinPlate: Boolean = false,
    val includeLocations: Boolean = false,
    val includePricesOnSeller: Boolean = false,
    val selectedCategories: Set<String> = emptySet(), // empty = all
)

data class ReportChartSeries(
    val title: String,
    val unit: String,
    val points: List<Pair<String, Double>>,
    val isBar: Boolean = false,
)

data class ReportSection(
    val title: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val summaryPairs: List<Pair<String, String>> = emptyList(),
)

data class ReportDocument(
    val type: ReportType,
    val title: String,
    val metadata: List<Pair<String, String>>,
    val sections: List<ReportSection>,
    val disclaimers: List<String>,
    val isEmpty: Boolean,
    val charts: List<ReportChartSeries> = emptyList(),
    val tcoSummary: TcoSummary? = null,
)

/**
 * FR-16 offline report builder covering all 9 report types with Seller privacy defaults,
 * actual-vs-estimated separation, explicit unavailable labels, and CSV/text renderers.
 */
object ReportBuilder {
    private val nonMaintenanceCategoryRegex = Regex(
        "(?i).*(parking|toll|tax|insur|regist|permit|licen|loan|emi|financ|fine|ticket|wash).*"
    )

    internal fun isMaintenanceCost(c: ReportCostItem): Boolean {
        if (c.direction != Direction.EXPENSE) return false
        return !nonMaintenanceCategoryRegex.matches(c.category.trim())
    }

    fun build(
        type: ReportType,
        data: ReportDataset,
        options: CustomReportOptions = CustomReportOptions(),
    ): ReportDocument {
        val meta = mutableListOf(
            "Vehicle" to data.vehicleName,
            "Period" to data.dateRangeLabel,
            "Currency" to data.currency,
            "Distance Unit" to data.distanceUnit.label,
            "Economy Unit" to data.economyUnit.label,
            "Generated" to data.generatedOn.toString(),
            "Engine" to "PVL v${ConsumptionEngine.ALGORITHM_VERSION}",
        )
        data.makeModelYear?.let { meta += "Model" to it }

        val showPrivate = when (type) {
            ReportType.SELLER -> options.includeVinPlate
            ReportType.CUSTOM -> options.includeVinPlate
            else -> true
        }
        if (showPrivate) {
            data.vin?.let { meta += "VIN" to it }
            data.plate?.let { meta += "Plate" to it }
        }

        val showAmounts = when (type) {
            ReportType.SELLER -> options.includePricesOnSeller
            ReportType.CUSTOM -> options.includeAmounts
            else -> true
        }

        val filteredCosts = if (options.selectedCategories.isEmpty()) data.costs
        else data.costs.filter { it.category in options.selectedCategories }

        val disclaimers = mutableListOf<String>()
        val sections = mutableListOf<ReportSection>()
        var computedTco: TcoSummary? = null

        val moneyByMonth = Analytics.byCurrencyMonth(data.fuelRecordsForAnalytics, data.costRecordsForAnalytics)[data.currency].orEmpty()
        val totals = Analytics.totals(moneyByMonth)
        val excludedCurrencyRows =
            data.fuelRecordsForAnalytics.count { it.currency != data.currency } +
                data.costRecordsForAnalytics.count { it.currency != data.currency }
        if (excludedCurrencyRows > 0) {
            disclaimers += "Excluded $excludedCurrencyRows row(s) in other currencies (only ${data.currency} rows are included in totals)."
        }
        val weighted = ConsumptionEngine.weightedEconomy(data.segments, data.economyUnit)
        val segTotals = ConsumptionEngine.weightedTotals(data.segments)

        when (type) {
            ReportType.SELLER -> {
                disclaimers += "Seller report redacts VIN, plate, coordinates, notes and purchase prices by default."
                val maintenanceCosts = filteredCosts.filter(::isMaintenanceCost)
                val summary = mutableListOf<Pair<String, String>>()
                if (data.tankSegments.size > 1) {
                    data.tankSegments.forEach { ts ->
                        val tw = ConsumptionEngine.weightedEconomy(ts.segments, ts.economyUnit)
                        summary += "Weighted Economy (${ts.tankName})" to (tw?.setScale(2, RoundingMode.HALF_EVEN)?.plain()?.let { "$it ${ts.economyUnit.label}" } ?: "Unavailable")
                    }
                } else {
                    summary += "Weighted Economy" to (weighted?.setScale(2, RoundingMode.HALF_EVEN)?.plain()?.let { "$it ${data.economyUnit.label}" } ?: "Unavailable")
                }
                summary += "Fuel Fills" to data.fuels.size.toString()
                summary += "Service & Maintenance Records" to maintenanceCosts.size.toString()
                if (showAmounts) {
                    summary += "Actual Spend (Gross)" to "${totals.gross.plain()} ${data.currency}"
                }
                sections += ReportSection("Vehicle Highlights", emptyList(), emptyList(), summary)
                if (maintenanceCosts.isNotEmpty()) {
                    val headers = if (showAmounts) listOf("Date", "Title", "Category", "Odometer", "Amount")
                    else listOf("Date", "Title", "Category", "Odometer")
                    val rows = maintenanceCosts.map { c ->
                        val base = mutableListOf(c.date, c.title, c.category, c.odoDisplay ?: "Unknown")
                        if (showAmounts) base += (c.amount?.let { "${it.plain()} ${c.currency}" } ?: "Unknown")
                        base
                    }
                    sections += ReportSection("Maintenance History", headers, rows)
                }
            }

            ReportType.COST_OF_OWNERSHIP -> {
                val effectiveDistM = data.totalDistanceM ?: segTotals.distanceM.takeIf { it > 0L }
                val tco = TcoEngine.compute(
                    currency = data.currency,
                    distanceUnit = data.distanceUnit,
                    fuels = data.fuelRecordsForAnalytics,
                    costs = data.costRecordsForAnalytics,
                    totalDistanceM = effectiveDistM,
                    periodStart = data.periodStart,
                    periodEnd = data.periodEnd ?: data.generatedOn,
                    capital = data.capital,
                    valuationDate = data.generatedOn,
                )
                computedTco = tco
                fun fmtMoney(v: BigDecimal?): String =
                    v?.setScale(2, RoundingMode.HALF_EVEN)?.plain()?.let { "$it ${data.currency}" } ?: "Unavailable"

                val summary = mutableListOf(
                    "Fuel Actual Spend" to "${tco.fuelTotal.plain()} ${data.currency}",
                    "Maintenance & Variable" to "${tco.variableTotal.plain()} ${data.currency}",
                    "Fixed (Insurance, Tax, Finance)" to "${tco.fixedTotal.plain()} ${data.currency}",
                    "Operating Gross Spending" to "${tco.operatingGross.plain()} ${data.currency}",
                    "Income" to "${tco.incomeTotal.plain()} ${data.currency}",
                    "Operating Net Cost" to "${tco.operatingNet.plain()} ${data.currency}",
                )
                if (tco.depreciation != null) {
                    summary += "Depreciation (Purchase - Resale)" to "${tco.depreciation.setScale(2, RoundingMode.HALF_EVEN).plain()} ${data.currency}"
                    summary += "True Net Ownership Cost (TCO)" to "${tco.trueTcoNet.setScale(2, RoundingMode.HALF_EVEN).plain()} ${data.currency}"
                } else if (data.capital.depreciationAmount() != null && data.capital.purchaseDate == null && data.periodStart != null) {
                    disclaimers += "Operating costs exclude depreciation for this limited period because the vehicle purchase date is not set."
                } else {
                    disclaimers += "Operating costs exclude depreciation. Purchase and resale values are unavailable."
                }
                summary += "Unknown Cost Rows" to tco.unknownRowCount.toString()
                summary += "Estimated Trip Costs (Not in Actual)" to "${sumTripEstimates(data.trips).plain()} ${data.currency}"
                val breakdownTitle = if (tco.includesDepreciation) "Ownership Cost Breakdown" else "Operating Cost Breakdown"
                sections += ReportSection(breakdownTitle, emptyList(), emptyList(), summary)

                val unitLabel = data.distanceUnit.label
                val distBasis = if (data.totalDistanceM != null) "odometer span" else "measured intervals"
                val unitEcon = mutableListOf(
                    "Distance Covered ($distBasis)" to (tco.totalDistanceM?.let {
                        "${data.distanceUnit.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain()} $unitLabel"
                    } ?: "Unavailable"),
                    "Total Cost / $unitLabel" to fmtMoney(tco.costPerDistanceUnit),
                    "Fuel / $unitLabel" to fmtMoney(tco.fuelPerDistanceUnit),
                    "Variable / $unitLabel" to fmtMoney(tco.variablePerDistanceUnit),
                    "Fixed / $unitLabel" to fmtMoney(tco.fixedPerDistanceUnit),
                    "Cost / Day" to fmtMoney(tco.costPerDay),
                    "Cost / Month" to fmtMoney(tco.costPerMonth),
                    "Cost / Year" to fmtMoney(tco.costPerYear),
                )
                if (tco.depreciationPerDistanceUnit != null) {
                    unitEcon.add(5, "Depreciation / $unitLabel" to fmtMoney(tco.depreciationPerDistanceUnit))
                }
                sections += ReportSection("Unit Economics", emptyList(), emptyList(), unitEcon)

                if (tco.slices.isNotEmpty()) {
                    sections += ReportSection(
                        "Cost Share Breakdown",
                        listOf("Cost Component", "Amount (${data.currency})", "Share"),
                        tco.slices.map { s -> listOf(s.label, s.amount.setScale(2, RoundingMode.HALF_EVEN).plain(), "${s.sharePercent.plain()}%") },
                    )
                }

                if (tco.monthlySeries.isNotEmpty()) {
                    sections += ReportSection(
                        "Monthly Spend Breakdown (${data.currency})",
                        listOf("Month", "Fuel", "Variable", "Fixed", "Gross", "Net"),
                        tco.monthlySeries.map { m ->
                            listOf(
                                m.month.toString(),
                                m.fuel.plain(),
                                m.variable.plain(),
                                m.fixed.plain(),
                                m.gross.plain(),
                                m.net.plain(),
                            )
                        },
                    )
                }

                val byCat = Analytics.byCategory(data.costRecordsForAnalytics, data.currency)
                if (byCat.isNotEmpty()) {
                    sections += ReportSection(
                        "By Expense Category",
                        listOf("Category", "Amount (${data.currency})"),
                        byCat.map { (k, v) -> listOf(k, v.plain()) },
                    )
                }
            }

            ReportType.ANNUAL_SUMMARY -> {
                val byYear = moneyByMonth.entries.groupBy { it.key.year }
                val rows = byYear.toSortedMap().map { (year, entries) ->
                    val b = entries.fold(MoneyBucket.ZERO) { acc, e -> acc + e.value }
                    listOf(year.toString(), b.fuel.plain(), b.expense.plain(), b.income.plain(), b.net.plain(), b.unknownCount.toString())
                }
                sections += ReportSection(
                    "Annual Totals (${data.currency})",
                    listOf("Year", "Fuel", "Other Expenses", "Income", "Net", "Unknown Rows"),
                    rows,
                )
            }

            ReportType.FUEL_EFFICIENCY -> {
                fun buildEfficiencySection(title: String, segs: List<ConsumptionSegment>, eUnit: EconomyUnit, cUnit: String): ReportSection {
                    val rows = segs.map { s ->
                        val fromLabel = data.fuelDatesById[s.startId] ?: s.startId.take(8)
                        val toLabel = data.fuelDatesById[s.endId] ?: s.endId.take(8)
                        val distDisp = data.distanceUnit.fromMetres(s.distanceM).setScale(1, RoundingMode.HALF_EVEN).plain()
                        val econ = s.economy(eUnit)?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: "Unavailable"
                        val est = s.costEstimate?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: "Unavailable"
                        val consStr = s.consumed?.plain()?.let { if (cUnit.isNotBlank()) "$it $cUnit" else it } ?: "-"
                        listOf(fromLabel, toLabel, "$distDisp ${data.distanceUnit.label}", consStr, econ, est, s.quality.name)
                    }
                    val tTotals = ConsumptionEngine.weightedTotals(segs)
                    val tWeighted = ConsumptionEngine.weightedEconomy(segs, eUnit)
                    return ReportSection(
                        title,
                        listOf("From", "To", "Distance", "Consumed", eUnit.label, "Est. Burned Cost", "Quality"),
                        rows,
                        summaryPairs = listOf(
                            "Measured + Estimated Segments" to tTotals.segments.toString(),
                            "Weighted Overall Economy" to (tWeighted?.setScale(2, RoundingMode.HALF_EVEN)?.plain()?.let { "$it ${eUnit.label}" } ?: "Unavailable"),
                        ),
                    )
                }
                if (data.tankSegments.size > 1) {
                    data.tankSegments.forEach { ts ->
                        sections += buildEfficiencySection(
                            "Consumption Intervals — ${ts.tankName} (${ts.fuelFamily})",
                            ts.segments,
                            ts.economyUnit,
                            ts.canonicalUnit,
                        )
                    }
                } else {
                    val cUnit = data.tankSegments.firstOrNull()?.canonicalUnit.orEmpty()
                    sections += buildEfficiencySection("Consumption Intervals", data.segments, data.economyUnit, cUnit)
                }
            }

            ReportType.MAINTENANCE_HISTORY -> {
                val maintenanceCosts = filteredCosts.filter(::isMaintenanceCost)
                val rows = maintenanceCosts.map { c ->
                    listOf(
                        c.date,
                        c.title,
                        c.category,
                        c.direction.name,
                        c.odoDisplay ?: "Unknown",
                        c.amount?.let { "${it.plain()} ${c.currency}" } ?: "Unknown",
                        c.notes.orEmpty(),
                    )
                }
                sections += ReportSection(
                    "Maintenance & Service",
                    listOf("Date", "Title", "Category", "Direction", "Odometer", "Amount", "Notes"),
                    rows,
                )
            }

            ReportType.TAX_MILEAGE -> {
                disclaimers += "Informational mileage summary only; this report is not tax, accounting, or legal advice."
                val byCat = data.trips.groupBy { it.category }
                val summary = byCat.map { (cat, list) ->
                    val m = list.sumOf { it.distanceM ?: 0L }
                    val d = data.distanceUnit.fromMetres(m).setScale(2, RoundingMode.HALF_EVEN).plain()
                    "$cat Distance" to "$d ${data.distanceUnit.label} (${list.size} trips)"
                }
                val rows = data.trips.map { t ->
                    val d = t.distanceM?.let { data.distanceUnit.fromMetres(it).setScale(2, RoundingMode.HALF_EVEN).plain() } ?: "Unknown"
                    listOf(
                        t.date,
                        t.category,
                        t.startLabel ?: "-",
                        t.endLabel ?: "-",
                        "$d ${data.distanceUnit.label}",
                        t.estimateAmount?.let { "${it.plain()} ${t.currency ?: data.currency}" } ?: "Unavailable",
                    )
                }
                sections += ReportSection(
                    "Mileage Log",
                    listOf("Date", "Category", "Origin", "Destination", "Distance", "Est. Rate Value"),
                    rows,
                    summaryPairs = summary,
                )
            }

            ReportType.WEEKLY_TRIP_SUMMARY -> {
                val byWeek = data.trips.groupBy { it.weekKey }.toSortedMap()
                val rows = byWeek.map { (wk, list) ->
                    val dist = data.distanceUnit.fromMetres(list.sumOf { it.distanceM ?: 0L }).setScale(2, RoundingMode.HALF_EVEN).plain()
                    val mins = list.sumOf { it.activeDurationMs ?: 0L } / 60_000L
                    val est = sumTripEstimates(list).setScale(2, RoundingMode.HALF_EVEN).plain()
                    listOf(wk, list.size.toString(), "$dist ${data.distanceUnit.label}", "${mins} min", "$est ${data.currency}")
                }
                sections += ReportSection(
                    "Weekly Summary",
                    listOf("Week", "Trips", "Distance", "Active Duration", "Est. Cost"),
                    rows,
                )
            }

            ReportType.TRIP_LOG -> {
                val rows = data.trips.map { t ->
                    val d = t.distanceM?.let { data.distanceUnit.fromMetres(it).setScale(2, RoundingMode.HALF_EVEN).plain() } ?: "Unknown"
                    val mins = t.activeDurationMs?.let { "${it / 60_000L} min" } ?: "Unknown"
                    listOf(t.date, t.category, t.startLabel ?: "-", t.endLabel ?: "-", d, mins, t.notes.orEmpty())
                }
                sections += ReportSection(
                    "Trips",
                    listOf("Date", "Category", "Start", "End", "Distance (${data.distanceUnit.label})", "Duration", "Notes"),
                    rows,
                )
            }

            ReportType.CUSTOM -> {
                if (options.includeFuel && data.fuels.isNotEmpty()) {
                    val headers = buildList {
                        add("Date"); add("Odometer"); add("Quantity"); add("Type")
                        if (showAmounts) add("Paid")
                        if (options.includeLocations) add("Station")
                        if (options.includeNotes) add("Notes")
                    }
                    val rows = data.fuels.map { f ->
                        buildList {
                            add(f.date); add(f.odoDisplay); add("${f.quantity.plain()} ${f.unit.label}"); add(f.fillKind)
                            if (showAmounts) add(f.paid?.let { "${it.plain()} ${f.currency}" } ?: "Unknown")
                            if (options.includeLocations) add(f.station ?: "-")
                            if (options.includeNotes) add(f.notes.orEmpty())
                        }
                    }
                    sections += ReportSection("Fuel Entries", headers, rows)
                }
                if (options.includeCosts && filteredCosts.isNotEmpty()) {
                    val headers = buildList {
                        add("Date"); add("Title"); add("Category"); add("Direction")
                        if (showAmounts) add("Amount")
                        if (options.includeNotes) add("Notes")
                    }
                    val rows = filteredCosts.map { c ->
                        buildList {
                            add(c.date); add(c.title); add(c.category); add(c.direction.name)
                            if (showAmounts) add(c.amount?.let { "${it.plain()} ${c.currency}" } ?: "Unknown")
                            if (options.includeNotes) add(c.notes.orEmpty())
                        }
                    }
                    sections += ReportSection("Expenses & Income", headers, rows)
                }
                if (options.includeTrips && data.trips.isNotEmpty()) {
                    val headers = buildList {
                        add("Date"); add("Category"); add("Distance (${data.distanceUnit.label})")
                        if (showAmounts) add("Est. Cost")
                        if (options.includeNotes) add("Notes")
                    }
                    val rows = data.trips.map { t ->
                        buildList {
                            add(t.date); add(t.category)
                            add(t.distanceM?.let { data.distanceUnit.fromMetres(it).setScale(2, RoundingMode.HALF_EVEN).plain() } ?: "Unknown")
                            if (showAmounts) add(t.estimateAmount?.let { "${it.plain()} ${t.currency ?: data.currency}" } ?: "Unavailable")
                            if (options.includeNotes) add(t.notes.orEmpty())
                        }
                    }
                    sections += ReportSection("Trips", headers, rows)
                }
            }
        }

        val charts = mutableListOf<ReportChartSeries>()
        val econChartPts = data.segments.mapIndexedNotNull { idx, s ->
            s.economy(data.economyUnit)?.let { "#${idx + 1}" to it.toDouble() }
        }
        val spendChartPts = moneyByMonth.entries.map { (m, b) -> m.toString() to b.gross.toDouble() }
        when (type) {
            ReportType.SELLER, ReportType.FUEL_EFFICIENCY -> {
                if (econChartPts.size >= 2) {
                    charts += ReportChartSeries("Fuel Economy Trend", data.economyUnit.label, econChartPts, isBar = false)
                }
            }
            ReportType.COST_OF_OWNERSHIP -> {
                if (showAmounts && spendChartPts.isNotEmpty()) {
                    charts += ReportChartSeries("Monthly Gross Spending", data.currency, spendChartPts, isBar = true)
                }
            }
            ReportType.ANNUAL_SUMMARY, ReportType.CUSTOM -> {
                if (econChartPts.size >= 2) {
                    charts += ReportChartSeries("Fuel Economy Trend", data.economyUnit.label, econChartPts, isBar = false)
                }
                if (showAmounts && spendChartPts.isNotEmpty()) {
                    charts += ReportChartSeries("Monthly Gross Spending", data.currency, spendChartPts, isBar = true)
                }
            }
            else -> {}
        }

        val isEmpty = sections.all { it.rows.isEmpty() && it.summaryPairs.isEmpty() }
        val title = if (computedTco?.includesDepreciation == false) "Operating Cost" else type.title
        return ReportDocument(type, title, meta, sections, disclaimers, isEmpty, charts, tcoSummary = computedTco)
    }

    private fun sumTripEstimates(trips: List<ReportTripItem>): BigDecimal =
        trips.mapNotNull { it.estimateAmount }.fold(BigDecimal.ZERO, BigDecimal::add)

    fun toPlainText(doc: ReportDocument): String = buildString {
        appendLine("=== ${doc.title} ===")
        doc.metadata.forEach { (k, v) -> appendLine("$k: $v") }
        appendLine()
        if (doc.isEmpty) {
            appendLine("No records available for the selected filters.")
        } else {
            for (s in doc.sections) {
                appendLine("--- ${s.title} ---")
                s.summaryPairs.forEach { (k, v) -> appendLine("  $k: $v") }
                if (s.headers.isNotEmpty()) {
                    appendLine(s.headers.joinToString(" | "))
                    s.rows.forEach { r -> appendLine(r.joinToString(" | ")) }
                }
                appendLine()
            }
        }
        doc.disclaimers.forEach { appendLine("Note: $it") }
    }

    fun toCsv(doc: ReportDocument, spreadsheetSafe: Boolean = true): String = buildString {
        append(CsvParser.line(listOf("Report", doc.title), spreadsheetSafe))
        doc.metadata.forEach { (k, v) -> append(CsvParser.line(listOf(k, v), spreadsheetSafe)) }
        append(CsvParser.line(emptyList(), spreadsheetSafe))
        if (doc.isEmpty) {
            append(CsvParser.line(listOf("Note", "No records available for the selected filters."), spreadsheetSafe))
        } else {
            for (s in doc.sections) {
                append(CsvParser.line(listOf(s.title), spreadsheetSafe))
                s.summaryPairs.forEach { (k, v) -> append(CsvParser.line(listOf(k, v), spreadsheetSafe)) }
                if (s.headers.isNotEmpty()) {
                    append(CsvParser.line(s.headers, spreadsheetSafe))
                    s.rows.forEach { r -> append(CsvParser.line(r, spreadsheetSafe)) }
                }
                append(CsvParser.line(emptyList(), spreadsheetSafe))
            }
        }
        doc.disclaimers.forEach { append(CsvParser.line(listOf("Note", it), spreadsheetSafe)) }
    }
}
