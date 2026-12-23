package com.pvl.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class CostClass(val label: String) {
    FUEL("Fuel"),
    VARIABLE("Maintenance & Variable"),
    FIXED("Fixed (Insurance, Tax, Finance)"),
    DEPRECIATION("Depreciation"),
}

data class TcoCapitalProfile(
    val purchasePrice: BigDecimal? = null,
    val purchaseDate: LocalDate? = null,
    val currentResaleValue: BigDecimal? = null,
) {
    /** Returns depreciation (purchasePrice - currentResaleValue), or null when either value is unknown. */
    fun depreciationAmount(): BigDecimal? {
        val buy = purchasePrice ?: return null
        val resale = currentResaleValue ?: return null
        return buy.subtract(resale, MC)
    }
}

data class TcoSlice(
    val label: String,
    val costClass: CostClass,
    val amount: BigDecimal,
    val sharePercent: BigDecimal,
)

data class MonthlyTcoPoint(
    val month: YearMonth,
    val fuel: BigDecimal,
    val variable: BigDecimal,
    val fixed: BigDecimal,
    val income: BigDecimal,
) {
    val gross: BigDecimal get() = fuel.add(variable, MC).add(fixed, MC)
    val net: BigDecimal get() = gross.subtract(income, MC)
}

data class TcoSummary(
    val currency: String,
    val distanceUnit: DistanceUnit,
    val fuelTotal: BigDecimal,
    val variableTotal: BigDecimal,
    val fixedTotal: BigDecimal,
    val incomeTotal: BigDecimal,
    val depreciation: BigDecimal?,
    val operatingGross: BigDecimal,
    val operatingNet: BigDecimal,
    val trueTcoNet: BigDecimal,
    val includesDepreciation: Boolean,
    val unknownRowCount: Int,
    val totalDistanceM: Long?,
    val spanDays: Long?,
    val costPerDistanceUnit: BigDecimal?,
    val fuelPerDistanceUnit: BigDecimal?,
    val variablePerDistanceUnit: BigDecimal?,
    val fixedPerDistanceUnit: BigDecimal?,
    val depreciationPerDistanceUnit: BigDecimal?,
    val costPerDay: BigDecimal?,
    val costPerMonth: BigDecimal?,
    val costPerYear: BigDecimal?,
    val slices: List<TcoSlice>,
    val monthlySeries: List<MonthlyTcoPoint>,
    val avgMonthlyOperatingGross: BigDecimal?,
)

/**
 * Total Cost of Ownership (TCO) domain engine.
 * - Uses BigDecimal (MathContext.DECIMAL128) for all financial arithmetic.
 * - Distance is canonical integer metres; null represents unknown data and is never coerced to zero.
 * - Never mixes currencies.
 */
object TcoEngine {
    private val fixedCategoryRegex = Regex(
        "(?i).*(insur|tax|regist|permit|licen|loan|financ|emi|lease|inspect|fitness|road\\s*tax|annual\\s*fee).*"
    )
    private val daysPerMonth = BigDecimal("30.4375")
    private val daysPerYear = BigDecimal("365.25")
    private val hundred = BigDecimal("100")

    fun classifyCategory(category: String): CostClass =
        if (fixedCategoryRegex.matches(category.trim())) CostClass.FIXED else CostClass.VARIABLE

    fun compute(
        currency: String,
        distanceUnit: DistanceUnit,
        fuels: List<FuelRecord>,
        costs: List<CostRecord>,
        totalDistanceM: Long?,
        periodStart: LocalDate? = null,
        periodEnd: LocalDate? = null,
        capital: TcoCapitalProfile = TcoCapitalProfile(),
        valuationDate: LocalDate? = null,
    ): TcoSummary {
        var fuelTotal = BigDecimal.ZERO
        var variableTotal = BigDecimal.ZERO
        var fixedTotal = BigDecimal.ZERO
        var incomeTotal = BigDecimal.ZERO
        var unknownCount = 0

        data class MonthAcc(
            var fuel: BigDecimal = BigDecimal.ZERO,
            var variable: BigDecimal = BigDecimal.ZERO,
            var fixed: BigDecimal = BigDecimal.ZERO,
            var income: BigDecimal = BigDecimal.ZERO,
        )
        val byMonth = sortedMapOf<YearMonth, MonthAcc>()

        for (f in fuels) {
            if (f.currency != currency) continue
            val acc = byMonth.getOrPut(f.month) { MonthAcc() }
            if (f.paid == null) {
                unknownCount++
            } else {
                fuelTotal = fuelTotal.add(f.paid, MC)
                acc.fuel = acc.fuel.add(f.paid, MC)
            }
        }

        for (c in costs) {
            if (c.currency != currency) continue
            val acc = byMonth.getOrPut(c.month) { MonthAcc() }
            val amt = c.amount
            if (amt == null) {
                unknownCount++
                continue
            }
            if (c.direction == Direction.INCOME) {
                incomeTotal = incomeTotal.add(amt, MC)
                acc.income = acc.income.add(amt, MC)
            } else {
                when (classifyCategory(c.category)) {
                    CostClass.FIXED -> {
                        fixedTotal = fixedTotal.add(amt, MC)
                        acc.fixed = acc.fixed.add(amt, MC)
                    }
                    else -> {
                        variableTotal = variableTotal.add(amt, MC)
                        acc.variable = acc.variable.add(amt, MC)
                    }
                }
            }
        }

        val operatingGross = fuelTotal.add(variableTotal, MC).add(fixedTotal, MC)
        val operatingNet = operatingGross.subtract(incomeTotal, MC)
        val valDate = valuationDate ?: periodEnd ?: LocalDate.now()
        val depreciation = computeProratedDepreciation(capital, periodStart, periodEnd, valDate)
        val trueTcoNet = if (depreciation != null) operatingNet.add(depreciation, MC) else operatingNet

        val validDistM = totalDistanceM?.takeIf { it > 0L }
        val distInUnit = validDistM?.let { distanceUnit.fromMetres(it) }?.takeIf { it.signum() > 0 }

        fun perDist(amount: BigDecimal?): BigDecimal? =
            if (amount == null || distInUnit == null) null else amount.divide(distInUnit, MC)

        val effectiveStart = periodStart ?: capital.purchaseDate
            ?: byMonth.keys.firstOrNull()?.atDay(1)
        val effectiveEnd = periodEnd ?: valDate
        val spanDays = if (effectiveStart != null && !effectiveEnd.isBefore(effectiveStart)) {
            (ChronoUnit.DAYS.between(effectiveStart, effectiveEnd) + 1L).coerceAtLeast(1L)
        } else null

        val costPerDay = spanDays?.let { trueTcoNet.divide(BigDecimal(it), MC) }
        val costPerMonth = costPerDay?.multiply(daysPerMonth, MC)
        val costPerYear = costPerDay?.multiply(daysPerYear, MC)

        // Build Donut/Pie slices (only positive cost components)
        val rawSlices = mutableListOf<Triple<String, CostClass, BigDecimal>>()
        if (fuelTotal.signum() > 0) rawSlices += Triple(CostClass.FUEL.label, CostClass.FUEL, fuelTotal)
        if (variableTotal.signum() > 0) rawSlices += Triple(CostClass.VARIABLE.label, CostClass.VARIABLE, variableTotal)
        if (fixedTotal.signum() > 0) rawSlices += Triple(CostClass.FIXED.label, CostClass.FIXED, fixedTotal)
        if (depreciation != null && depreciation.signum() > 0) {
            rawSlices += Triple(CostClass.DEPRECIATION.label, CostClass.DEPRECIATION, depreciation)
        }
        val sliceTotal = rawSlices.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.third, MC) }
        val slices = if (sliceTotal.signum() > 0) {
            rawSlices.map { (label, cls, amt) ->
                val pct = amt.multiply(hundred, MC).divide(sliceTotal, 1, RoundingMode.HALF_EVEN)
                TcoSlice(label, cls, amt, pct)
            }.sortedByDescending { it.amount }
        } else emptyList()

        val monthlySeries = byMonth.map { (ym, acc) ->
            MonthlyTcoPoint(ym, acc.fuel, acc.variable, acc.fixed, acc.income)
        }
        val avgMonthlyGross = if (monthlySeries.isNotEmpty()) {
            monthlySeries.fold(BigDecimal.ZERO) { acc, m -> acc.add(m.gross, MC) }
                .divide(BigDecimal(monthlySeries.size), MC)
        } else null

        return TcoSummary(
            currency = currency,
            distanceUnit = distanceUnit,
            fuelTotal = fuelTotal,
            variableTotal = variableTotal,
            fixedTotal = fixedTotal,
            incomeTotal = incomeTotal,
            depreciation = depreciation,
            operatingGross = operatingGross,
            operatingNet = operatingNet,
            trueTcoNet = trueTcoNet,
            includesDepreciation = depreciation != null,
            unknownRowCount = unknownCount,
            totalDistanceM = validDistM,
            spanDays = spanDays,
            costPerDistanceUnit = perDist(trueTcoNet),
            fuelPerDistanceUnit = perDist(fuelTotal),
            variablePerDistanceUnit = perDist(variableTotal),
            fixedPerDistanceUnit = perDist(fixedTotal),
            depreciationPerDistanceUnit = perDist(depreciation),
            costPerDay = costPerDay,
            costPerMonth = costPerMonth,
            costPerYear = costPerYear,
            slices = slices,
            monthlySeries = monthlySeries,
            avgMonthlyOperatingGross = avgMonthlyGross,
        )
    }

    private fun computeProratedDepreciation(
        capital: TcoCapitalProfile,
        periodStart: LocalDate?,
        periodEnd: LocalDate?,
        valuationDate: LocalDate,
    ): BigDecimal? {
        val total = capital.depreciationAmount() ?: return null
        if (periodStart == null) return total
        val purchaseDate = capital.purchaseDate ?: return null
        val pEnd = periodEnd ?: valuationDate
        if (valuationDate.isBefore(purchaseDate)) return BigDecimal.ZERO
        if (!periodStart.isAfter(purchaseDate) && !pEnd.isBefore(valuationDate)) return total
        val overlapStart = if (periodStart.isAfter(purchaseDate)) periodStart else purchaseDate
        val overlapEnd = if (pEnd.isBefore(valuationDate)) pEnd else valuationDate
        if (overlapEnd.isBefore(overlapStart)) return BigDecimal.ZERO
        val ownershipDays = (ChronoUnit.DAYS.between(purchaseDate, valuationDate) + 1L).coerceAtLeast(1L)
        val overlapDays = (ChronoUnit.DAYS.between(overlapStart, overlapEnd) + 1L).coerceAtLeast(1L)
        if (overlapDays >= ownershipDays) return total
        return total.multiply(BigDecimal(overlapDays), MC).divide(BigDecimal(ownershipDays), MC)
    }
}
