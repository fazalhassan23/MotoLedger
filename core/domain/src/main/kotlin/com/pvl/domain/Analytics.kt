package com.pvl.domain

import java.math.BigDecimal
import java.time.YearMonth

enum class Direction { EXPENSE, INCOME }

data class FuelRecord(val month: YearMonth, val currency: String, val paid: BigDecimal?, val quantity: BigDecimal, val unit: QuantityUnit, val unitPrice: BigDecimal?)
data class CostRecord(val month: YearMonth, val currency: String, val amount: BigDecimal?, val direction: Direction, val category: String)

data class MoneyBucket(val fuel: BigDecimal, val expense: BigDecimal, val income: BigDecimal, val unknownCount: Int) {
    val gross: BigDecimal get() = fuel.add(expense)
    val net: BigDecimal get() = gross.subtract(income)
    operator fun plus(o: MoneyBucket) = MoneyBucket(fuel.add(o.fuel), expense.add(o.expense), income.add(o.income), unknownCount + o.unknownCount)
    companion object { val ZERO = MoneyBucket(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0) }
}

/** FR-15 aggregations. Currencies are never mixed; unknown amounts are counted, not treated as zero. */
object Analytics {
    fun byCurrencyMonth(fuels: List<FuelRecord>, costs: List<CostRecord>): Map<String, Map<YearMonth, MoneyBucket>> {
        val out = HashMap<String, HashMap<YearMonth, MoneyBucket>>()
        fun add(cur: String, m: YearMonth, b: MoneyBucket) { val mm = out.getOrPut(cur) { HashMap() }; mm[m] = (mm[m] ?: MoneyBucket.ZERO) + b }
        fuels.forEach { f -> add(f.currency, f.month, if (f.paid == null) MoneyBucket.ZERO.copy(unknownCount = 1) else MoneyBucket.ZERO.copy(fuel = f.paid)) }
        costs.forEach { c ->
            val b = when {
                c.amount == null -> MoneyBucket.ZERO.copy(unknownCount = 1)
                c.direction == Direction.INCOME -> MoneyBucket.ZERO.copy(income = c.amount)
                else -> MoneyBucket.ZERO.copy(expense = c.amount)
            }
            add(c.currency, c.month, b)
        }
        return out.mapValues { it.value.toSortedMap() }
    }

    fun totals(byMonth: Map<YearMonth, MoneyBucket>, from: YearMonth? = null, to: YearMonth? = null): MoneyBucket =
        byMonth.filterKeys { (from == null || it >= from) && (to == null || it <= to) }.values.fold(MoneyBucket.ZERO) { a, b -> a + b }

    fun byCategory(costs: List<CostRecord>, currency: String): Map<String, BigDecimal> =
        costs.filter { it.currency == currency && it.direction == Direction.EXPENSE && it.amount != null }
            .groupBy { it.category }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, c -> a.add(c.amount) } }
            .toList().sortedByDescending { it.second }.toMap()

    data class FillStats(val count: Int, val total: BigDecimal, val min: BigDecimal?, val max: BigDecimal?)

    fun fillStats(fuels: List<FuelRecord>): Map<QuantityUnit, FillStats> = fuels.groupBy { it.unit }.mapValues { (_, l) ->
        FillStats(l.size, l.fold(BigDecimal.ZERO) { a, f -> a.add(f.quantity) }, l.minOfOrNull { it.quantity }, l.maxOfOrNull { it.quantity })
    }

    /** Per-distance expenditure; null when distance unknown or zero. */
    fun perKm(amount: BigDecimal, distanceM: Long): BigDecimal? = if (distanceM <= 0) null else amount.divide(BigDecimal(distanceM).divide(BigDecimal(1000), MC), MC)
}
