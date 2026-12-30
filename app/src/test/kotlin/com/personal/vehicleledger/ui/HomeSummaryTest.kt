package com.personal.vehicleledger.ui

import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.ui.home.RecentEntry
import com.personal.vehicleledger.ui.home.economyChartPoints
import com.personal.vehicleledger.ui.home.monthSpending
import com.personal.vehicleledger.ui.home.photoSampleSize
import com.personal.vehicleledger.ui.home.recentEntries
import com.pvl.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.Locale
import kotlin.random.Random

/** Home skips records it doesn't show. These compare it with working everything out from every record. */
class HomeSummaryTest {
    private val random = Random(7)
    private val start = LocalDateTime.of(2025, 1, 1, 8, 0)

    // Whole days only, so many entries share a time and the order between them matters.
    private val fuels = List(400) { fuel("f$it", start.plusDays(random.nextLong(700)).toString()) }.sortedByDescending { it.localDatetime }
    private val costs = List(600) { cost("c$it", start.plusDays(random.nextLong(700)).toString()) }.sortedByDescending { it.localDatetime } +
        cost("broken-date", "unknown")

    @Test
    fun `monthly spending matches totals worked out from every record`() {
        val fuelRecords = fuels.map {
            FuelRecord(YearMonth.parse(it.localDatetime.take(7)), it.currency, it.paidDecimal?.toDecimalOrNull(), it.quantityDecimal.toDecimalOrNull()!!, QuantityUnit.L, null)
        }
        val costRecords = costs.filter { it.status == "ACTUAL" }.mapNotNull {
            val month = runCatching { YearMonth.parse(it.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            CostRecord(month, it.currency, it.amountDecimal?.toDecimalOrNull(), Direction.valueOf(it.direction), it.categoryId)
        }
        val everything = Analytics.byCurrencyMonth(fuelRecords, costRecords)
        for (currency in listOf("BDT", "USD", "EUR")) {
            for (offset in 0L..26L) {
                val month = YearMonth.of(2024, 12).plusMonths(offset)
                assertEquals("$currency $month", everything[currency]?.get(month) ?: MoneyBucket.ZERO, monthSpending(fuels, costs, currency, month))
            }
        }
    }

    @Test
    fun `recent entries match sorting every record, also when times are equal`() {
        val all = fuels.map { RecentEntry(it.id, true, "4 L Petrol", it.localDatetime, it.paidDecimal, it.currency, false) } +
            costs.map { RecentEntry(it.id, false, it.title, it.localDatetime, it.amountDecimal, it.currency, it.direction == "INCOME") }
        for (limit in listOf(1, 5, 50, 2_000)) {
            assertEquals(all.sortedByDescending { it.localDatetime }.take(limit), recentEntries(fuels, costs, limit))
        }
    }

    @Test
    fun `the economy chart labels each interval with the date of its closing fill`() {
        val segments = fuels.zipWithNext { newer, older -> ConsumptionSegment(older.id, newer.id, 0, 90_000, 90_000, BigDecimal("4.5"), SegmentQuality.MEASURED) }
        val all = economyChartPoints(segments, fuels, EconomyUnit.KM_PER_L, Locale.ENGLISH)
        assertEquals(segments.size, all.size)
        assertTrue(all.none { it.label.isEmpty() })
        assertEquals(all.takeLast(12), economyChartPoints(segments.takeLast(12), fuels, EconomyUnit.KM_PER_L, Locale.ENGLISH))
    }

    @Test
    fun `a photo is reduced only as far as the card can still be covered`() {
        assertEquals(2, photoSampleSize(4000, 3000, coverPx = 1080))
        assertEquals(1, photoSampleSize(1920, 1080, coverPx = 1080))
        assertEquals(1, photoSampleSize(600, 400, coverPx = 1080))
        assertEquals(4, photoSampleSize(9000, 4400, coverPx = 1080))
        assertEquals(1, photoSampleSize(-1, -1, coverPx = 1080))
        assertEquals(1, photoSampleSize(4000, 3000, coverPx = 0))
    }

    private fun fuel(id: String, at: String) = FuelEntryEntity(
        id = id, vehicleId = "v", tankId = "t", odoId = "o-$id", localDatetime = at, zone = "Asia/Dhaka",
        timePrecision = "MINUTE", fuelType = "PETROL", quantityDecimal = "4", quantityUnit = "L",
        originalQuantity = "4", originalUnit = "L", paidDecimal = amount(), currency = currency(), fillKind = "FULL", createdMs = 0, updatedMs = 0,
    )

    private fun cost(id: String, at: String) = CostEntryEntity(
        id = id, vehicleId = "v", categoryId = "c", title = id, localDatetime = at, zone = "Asia/Dhaka",
        timePrecision = "MINUTE", amountDecimal = amount(), currency = currency(), direction = if (random.nextInt(6) == 0) "INCOME" else "EXPENSE",
        status = if (random.nextInt(8) == 0) "DRAFT" else "ACTUAL", createdMs = 0, updatedMs = 0,
    )

    private fun amount() = if (random.nextInt(9) == 0) null else "${random.nextInt(900)}.${random.nextInt(10, 99)}"
    private fun currency() = if (random.nextInt(5) == 0) "USD" else "BDT"
}
