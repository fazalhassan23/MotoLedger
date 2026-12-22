package com.pvl.domain

import com.pvl.domain.report.ReportBuilder
import com.pvl.domain.report.ReportDataset
import com.pvl.domain.report.ReportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

class TcoEngineTest {

    @Test
    fun `classifies fixed vs variable categories accurately`() {
        assertEquals(CostClass.FIXED, TcoEngine.classifyCategory("Insurance"))
        assertEquals(CostClass.FIXED, TcoEngine.classifyCategory("Road Tax & Fitness"))
        assertEquals(CostClass.FIXED, TcoEngine.classifyCategory("Loan EMI"))
        assertEquals(CostClass.FIXED, TcoEngine.classifyCategory("Registration Renewal"))
        assertEquals(CostClass.VARIABLE, TcoEngine.classifyCategory("Maintenance"))
        assertEquals(CostClass.VARIABLE, TcoEngine.classifyCategory("Tires & Brakes"))
        assertEquals(CostClass.VARIABLE, TcoEngine.classifyCategory("Parking"))
    }

    @Test
    fun `computes full TCO with fixed, variable, depreciation, unit economics, and monthly series`() {
        val fuels = listOf(
            FuelRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("3000"), BigDecimal("25"), QuantityUnit.L, BigDecimal("120")),
            FuelRecord(YearMonth.of(2026, 2), "BDT", BigDecimal("2000"), BigDecimal("16.67"), QuantityUnit.L, BigDecimal("120")),
            // Different currency must be ignored
            FuelRecord(YearMonth.of(2026, 2), "USD", BigDecimal("50"), BigDecimal("10"), QuantityUnit.L, BigDecimal("5")),
        )
        val costs = listOf(
            CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("4000"), Direction.EXPENSE, "Insurance"),
            CostRecord(YearMonth.of(2026, 2), "BDT", BigDecimal("1500"), Direction.EXPENSE, "Maintenance"),
            CostRecord(YearMonth.of(2026, 2), "BDT", BigDecimal("500"), Direction.INCOME, "Reimbursement"),
            CostRecord(YearMonth.of(2026, 2), "BDT", null, Direction.EXPENSE, "Wash"),
        )
        val capital = TcoCapitalProfile(
            purchasePrice = BigDecimal("250000"),
            purchaseDate = LocalDate.of(2026, 1, 1),
            currentResaleValue = BigDecimal("240000"),
        )

        val tco = TcoEngine.compute(
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            fuels = fuels,
            costs = costs,
            totalDistanceM = 1_000_000L, // 1,000 km
            periodStart = LocalDate.of(2026, 1, 1),
            periodEnd = LocalDate.of(2026, 2, 28), // 59 days inclusive
            capital = capital,
        )

        assertEquals(BigDecimal("5000"), tco.fuelTotal)
        assertEquals(BigDecimal("1500"), tco.variableTotal)
        assertEquals(BigDecimal("4000"), tco.fixedTotal)
        assertEquals(BigDecimal("500"), tco.incomeTotal)
        assertEquals(BigDecimal("10500"), tco.operatingGross)
        assertEquals(BigDecimal("10000"), tco.operatingNet)
        assertEquals(BigDecimal("10000"), tco.depreciation)
        assertEquals(BigDecimal("20000"), tco.trueTcoNet)
        assertTrue(tco.includesDepreciation)
        assertEquals(1, tco.unknownRowCount)
        assertEquals(59L, tco.spanDays)

        // Unit economics: 20,000 BDT / 1,000 km = 20.00 BDT/km
        assertEquals(BigDecimal("20.00"), tco.costPerDistanceUnit?.setScale(2, RoundingMode.HALF_EVEN))
        assertEquals(BigDecimal("5.00"), tco.fuelPerDistanceUnit?.setScale(2, RoundingMode.HALF_EVEN))
        assertEquals(BigDecimal("1.50"), tco.variablePerDistanceUnit?.setScale(2, RoundingMode.HALF_EVEN))
        assertEquals(BigDecimal("4.00"), tco.fixedPerDistanceUnit?.setScale(2, RoundingMode.HALF_EVEN))
        assertEquals(BigDecimal("10.00"), tco.depreciationPerDistanceUnit?.setScale(2, RoundingMode.HALF_EVEN))
        assertNotNull(tco.costPerDay)
        assertNotNull(tco.costPerMonth)
        assertNotNull(tco.costPerYear)

        // Slices: Depreciation (10000), Fuel (5000), Fixed (4000), Variable (1500) -> sum = 20500
        assertEquals(4, tco.slices.size)
        assertEquals(CostClass.DEPRECIATION, tco.slices.first().costClass)
        val pctSum = tco.slices.fold(BigDecimal.ZERO) { a, s -> a.add(s.sharePercent) }
        assertTrue(pctSum in BigDecimal("99.9")..BigDecimal("100.1"))

        // Monthly series: 2 months (Jan: 3000+4000=7000, Feb: 2000+1500=3500, avg=5250)
        assertEquals(2, tco.monthlySeries.size)
        assertEquals(0, tco.avgMonthlyOperatingGross?.compareTo(BigDecimal("5250")))
    }

    @Test
    fun `preserves null when distance or capital profile is unknown`() {
        val tco = TcoEngine.compute(
            currency = "USD",
            distanceUnit = DistanceUnit.MI,
            fuels = listOf(FuelRecord(YearMonth.of(2026, 3), "USD", BigDecimal("60"), BigDecimal("15"), QuantityUnit.US_GAL, BigDecimal("4"))),
            costs = emptyList(),
            totalDistanceM = null,
        )
        assertNull(tco.depreciation)
        assertFalse(tco.includesDepreciation)
        assertNull(tco.costPerDistanceUnit)
        assertNull(tco.fuelPerDistanceUnit)
        assertNull(tco.depreciationPerDistanceUnit)
        assertEquals(BigDecimal("60"), tco.trueTcoNet)
    }

    @Test
    fun `ReportBuilder COST_OF_OWNERSHIP attaches TcoSummary and emits unit economics sections`() {
        val dataset = ReportDataset(
            vehicleName = "Yamaha R15",
            makeModelYear = "Yamaha R15 2024",
            vin = null,
            plate = "DHA-1234",
            insuranceRef = null,
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            economyUnit = EconomyUnit.KM_PER_L,
            dateRangeLabel = "2026 YTD",
            generatedOn = LocalDate.of(2026, 3, 1),
            fuels = emptyList(),
            segments = emptyList(),
            costs = emptyList(),
            trips = emptyList(),
            fuelRecordsForAnalytics = listOf(
                FuelRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("1200"), BigDecimal("10"), QuantityUnit.L, BigDecimal("120")),
            ),
            costRecordsForAnalytics = listOf(
                CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("800"), Direction.EXPENSE, "Service"),
                CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("2000"), Direction.EXPENSE, "Insurance"),
                CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("500"), Direction.INCOME, "Rebate"),
            ),
            totalDistanceM = 500_000L,
        )

        val doc = ReportBuilder.build(ReportType.COST_OF_OWNERSHIP, dataset)
        assertEquals("Operating Cost", doc.title)
        assertTrue(doc.disclaimers.any { it.contains("exclude depreciation") })
        assertNotNull(doc.tcoSummary)
        assertEquals(BigDecimal("4000"), doc.tcoSummary!!.operatingGross)
        assertEquals(BigDecimal("3500"), doc.tcoSummary!!.operatingNet)
        assertEquals(BigDecimal("4000"), doc.tcoSummary!!.slices.fold(BigDecimal.ZERO) { acc, s -> acc.add(s.amount, MC) })
        assertTrue(doc.sections.any { it.title == "Operating Cost Breakdown" })
        assertTrue(doc.sections.any { it.title == "Unit Economics" })
        assertTrue(doc.sections.any { it.title == "Cost Share Breakdown" })
        assertTrue(doc.sections.any { it.title.startsWith("Monthly Spend Breakdown") })

        val plain = ReportBuilder.toPlainText(doc)
        assertTrue(plain.startsWith("=== Operating Cost ==="))
        assertTrue(plain.contains("Operating costs exclude depreciation. Purchase and resale values are unavailable."))

        val csv = ReportBuilder.toCsv(doc)
        assertTrue(csv.contains("Operating Cost"))
        assertTrue(csv.contains("Operating costs exclude depreciation. Purchase and resale values are unavailable."))
    }

    @Test
    fun `A2 proration across limited periods, full ownership, and missing purchase date`() {
        val capital = TcoCapitalProfile(
            purchasePrice = BigDecimal("300000"),
            purchaseDate = LocalDate.of(2024, 3, 30),
            currentResaleValue = BigDecimal("200000"),
        )
        val today = LocalDate.of(2026, 3, 30)

        // All period returns exact full depreciation and ends today
        val all = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L, null, today, capital, today)
        assertEquals(BigDecimal("100000"), all.depreciation)
        assertEquals(731L, all.spanDays)

        // 30D, 90D, YTD, 1Y are strictly proportional
        val d30 = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L, today.minusDays(29), today, capital, today)
        val d90 = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L, today.minusDays(89), today, capital, today)
        val d1y = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L, today.minusYears(1).plusDays(1), today, capital, today)
        assertTrue(d30.depreciation!! < d90.depreciation!!)
        assertTrue(d90.depreciation!! < d1y.depreciation!!)
        assertTrue(d1y.depreciation!! < all.depreciation!!)

        // Limited period with no purchase date excludes depreciation and explains why in ReportBuilder
        val noDateCap = TcoCapitalProfile(purchasePrice = BigDecimal("300000"), purchaseDate = null, currentResaleValue = BigDecimal("200000"))
        val limitedNoDate = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L, today.minusDays(29), today, noDateCap, today)
        assertNull(limitedNoDate.depreciation)
        assertFalse(limitedNoDate.includesDepreciation)

        val dataset = ReportDataset(
            vehicleName = "Bike", makeModelYear = null, vin = null, plate = null, insuranceRef = null,
            currency = "BDT", distanceUnit = DistanceUnit.KM, economyUnit = EconomyUnit.KM_PER_L,
            dateRangeLabel = "30D", generatedOn = today, fuels = emptyList(), segments = emptyList(),
            costs = emptyList(), trips = emptyList(), fuelRecordsForAnalytics = emptyList(),
            costRecordsForAnalytics = emptyList(), totalDistanceM = 1_000_000L,
            periodStart = today.minusDays(29), periodEnd = today, capital = noDateCap,
        )
        val doc = ReportBuilder.build(ReportType.COST_OF_OWNERSHIP, dataset)
        assertTrue(doc.disclaimers.any { it.contains("purchase date is not set", ignoreCase = true) })
    }

    @Test
    fun `A11 reports separate tanks, note excluded currencies, show fuel dates, and filter maintenance`() {
        val seg1 = ConsumptionSegment("f1", "f2", 0L, 100_000L, 100_000L, BigDecimal("5"), SegmentQuality.MEASURED)
        val seg2 = ConsumptionSegment("f3", "f4", 0L, 80_000L, 80_000L, BigDecimal("4"), SegmentQuality.MEASURED)
        val dataset = ReportDataset(
            vehicleName = "Dual Fuel Car", makeModelYear = null, vin = null, plate = null, insuranceRef = null,
            currency = "BDT", distanceUnit = DistanceUnit.KM, economyUnit = EconomyUnit.KM_PER_L,
            dateRangeLabel = "All", generatedOn = LocalDate.of(2026, 3, 30),
            fuels = emptyList(),
            segments = listOf(seg1, seg2),
            costs = listOf(
                com.pvl.domain.report.ReportCostItem("2026-03-01", "Oil Change", "Service", BigDecimal("1200"), "BDT", Direction.EXPENSE, "1000 km", null),
                com.pvl.domain.report.ReportCostItem("2026-03-02", "Mall Parking", "Parking", BigDecimal("100"), "BDT", Direction.EXPENSE, null, null),
                com.pvl.domain.report.ReportCostItem("2026-03-03", "Bridge Toll", "Toll", BigDecimal("200"), "BDT", Direction.EXPENSE, null, null),
                com.pvl.domain.report.ReportCostItem("2026-03-04", "Road Tax", "Tax", BigDecimal("3000"), "BDT", Direction.EXPENSE, null, null),
                com.pvl.domain.report.ReportCostItem("2026-03-05", "Cashback", "Service", BigDecimal("500"), "BDT", Direction.INCOME, null, null),
            ),
            trips = emptyList(),
            fuelRecordsForAnalytics = listOf(
                FuelRecord(YearMonth.of(2026, 3), "USD", BigDecimal("50"), BigDecimal("10"), QuantityUnit.L, BigDecimal("5")),
            ),
            costRecordsForAnalytics = emptyList(),
            tankSegments = listOf(
                com.pvl.domain.report.ReportTankEfficiency("Petrol Tank", "PETROL", EconomyUnit.KM_PER_L, "L", listOf(seg1)),
                com.pvl.domain.report.ReportTankEfficiency("CNG Cylinder", "CNG", EconomyUnit.KM_PER_M3, "M3", listOf(seg2)),
            ),
            fuelDatesById = mapOf("f1" to "2026-03-01", "f2" to "2026-03-10", "f3" to "2026-03-12", "f4" to "2026-03-20"),
        )

        val effDoc = ReportBuilder.build(ReportType.FUEL_EFFICIENCY, dataset)
        assertEquals(2, effDoc.sections.size)
        assertTrue(effDoc.sections[0].title.contains("Petrol Tank"))
        assertTrue(effDoc.sections[1].title.contains("CNG Cylinder"))
        assertEquals("2026-03-01", effDoc.sections[0].rows[0][0])
        assertEquals("2026-03-10", effDoc.sections[0].rows[0][1])
        assertTrue(effDoc.disclaimers.any { it.contains("Excluded 1 row(s) in other currencies") })

        val maintDoc = ReportBuilder.build(ReportType.MAINTENANCE_HISTORY, dataset)
        assertEquals(1, maintDoc.sections.single().rows.size)
        assertEquals("Oil Change", maintDoc.sections.single().rows.single()[1])
    }
}
