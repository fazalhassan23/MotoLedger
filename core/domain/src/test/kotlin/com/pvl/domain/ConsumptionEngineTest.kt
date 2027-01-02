package com.pvl.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

private fun bd(s: String) = BigDecimal(s)
private fun assertDec(expected: String, actual: BigDecimal?, scale: Int = 6) {
    requireNotNull(actual) { "expected $expected but was null" }
    assertEquals(0, bd(expected).setScale(scale, RoundingMode.HALF_EVEN).compareTo(actual.setScale(scale, RoundingMode.HALF_EVEN)))
}

class ConsumptionEngineTest {
    private fun fill(id: String, day: Int, km: Long, l: String, kind: FillKind, missed: Boolean = false, excl: Long = 0,
                     before: String? = null, after: String? = null, cap: String? = null, paid: String? = null) =
        FillInput(id, "2026-01-%02dT10:00".format(day), 0, km * 1000, bd(l), kind, missed, excl * 1000,
            before?.let(::bd), after?.let(::bd), cap?.let(::bd), paid?.let(::bd))

    @Test fun `TC-FR-06-AC1-01 first full fill alone has no interval`() {
        assertTrue(ConsumptionEngine.calculate(listOf(fill("a", 1, 1000, "40", FillKind.FULL))).isEmpty())
    }

    @Test fun `TC-FR-05-AC2-01 full partial full gives 12_5 kmL and 8 L per 100km`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 10, 1200, "10", FillKind.PARTIAL), fill("c", 20, 1500, "30", FillKind.FULL)))
        assertEquals(1, segs.size)
        val s = segs[0]
        assertEquals("a", s.startId); assertEquals("c", s.endId)
        assertEquals(500_000L, s.distanceM)
        assertDec("40", s.consumed)
        assertEquals(SegmentQuality.MEASURED, s.quality)
        assertDec("12.5", s.economy(EconomyUnit.KM_PER_L))
        assertDec("8", s.economy(EconomyUnit.L_PER_100KM))
    }

    @Test fun `TC-FR-05-AC2-02 missed fill invalidates and re-anchors, next interval 10 kmL`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 2, 1200, "10", FillKind.PARTIAL), fill("c", 3, 1500, "30", FillKind.FULL),
            fill("d", 4, 1800, "24", FillKind.FULL, missed = true), fill("e", 5, 2100, "30", FillKind.FULL)))
        assertEquals(3, segs.size)
        assertEquals(SegmentQuality.INVALID, segs[1].quality); assertEquals("MISSED_PREVIOUS_FILL", segs[1].reason)
        assertNull(segs[1].economy(EconomyUnit.KM_PER_L))
        assertEquals("d", segs[2].startId)
        assertDec("10", segs[2].economy(EconomyUnit.KM_PER_L))
    }

    @Test fun `TC-FR-05-AC2-03 virtual levels 50pct to 60pct of 50L gives 7_5 L per 100km`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 1000, "0", FillKind.VIRTUAL, after = "25", cap = "50"),
            fill("b", 2, 1200, "20", FillKind.VIRTUAL, after = "30", cap = "50")))
        assertEquals(1, segs.size)
        assertDec("15", segs[0].consumed)
        assertEquals(SegmentQuality.ESTIMATED, segs[0].quality)
        assertDec("7.5", segs[0].economy(EconomyUnit.L_PER_100KM))
    }

    @Test fun `TC-FR-05-AC2-04 excluded distance 50km gives 8_888 L per 100km`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 10, 1200, "10", FillKind.PARTIAL, excl = 50), fill("c", 20, 1500, "30", FillKind.FULL)))
        assertEquals(450_000L, segs[0].distanceM)
        assertDec("8.888889", segs[0].economy(EconomyUnit.L_PER_100KM))
    }

    @Test fun `TC-FR-05-AC2-05 zero distance yields no consumption`() {
        val segs = ConsumptionEngine.calculate(listOf(fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 2, 1000, "5", FillKind.FULL)))
        assertEquals(SegmentQuality.INVALID, segs[0].quality); assertEquals("ZERO_DISTANCE", segs[0].reason)
    }

    @Test fun `TC-FR-05-AC2-06 virtual without capacity info is not fabricated`() {
        val segs = ConsumptionEngine.calculate(listOf(fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 2, 1300, "10", FillKind.VIRTUAL, after = "30")))
        assertEquals(SegmentQuality.INVALID, segs.single().quality)
        assertEquals("LEVEL_OR_CAPACITY_UNKNOWN", segs.single().reason)
    }

    @Test fun `partial before any anchor is ignored for consumption`() {
        val segs = ConsumptionEngine.calculate(listOf(fill("p", 1, 900, "10", FillKind.PARTIAL), fill("a", 2, 1000, "40", FillKind.FULL), fill("b", 3, 1400, "32", FillKind.FULL)))
        assertDec("32", segs.single().consumed)
    }

    @Test fun `TC-FR-15-AC2-01 weighted average is ratio of sums not mean of ratios`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 0, "40", FillKind.FULL), fill("b", 2, 100, "10", FillKind.FULL), fill("c", 3, 1000, "50", FillKind.FULL)))
        // segment1 100km/10L = 10, segment2 900km/50L = 18 ; mean of ratios = 14 ; ratio of sums = 1000/60 = 16.6667
        assertDec("16.666667", ConsumptionEngine.weightedEconomy(segs, EconomyUnit.KM_PER_L))
    }

    @Test fun `ALG-03 burned cost uses opening rate for consecutive fulls`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 1000, "40", FillKind.FULL, paid = "4000"), fill("b", 2, 1500, "40", FillKind.FULL, paid = "4800")))
        assertDec("4000", segs[0].costEstimate)
        assertDec("8", Analytics.perKm(segs[0].costEstimate!!, segs[0].distanceM))
    }

    @Test fun `ALG-03 burned cost weights opening and intermediate purchases`() {
        val segs = ConsumptionEngine.calculate(listOf(
            fill("a", 1, 1000, "40", FillKind.FULL, paid = "4000"), fill("b", 2, 1200, "10", FillKind.PARTIAL, paid = "1100"),
            fill("c", 3, 1500, "30", FillKind.FULL, paid = "3600")))
        // rate = (4000+1100)/(40+10) = 102 ; Q=40 -> 4080
        assertDec("4080", segs[0].costEstimate)
    }

    @Test fun `missing price gives no estimate`() {
        val segs = ConsumptionEngine.calculate(listOf(fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 2, 1500, "40", FillKind.FULL, paid = "4800")))
        assertNull(segs[0].costEstimate)
    }

    @Test fun `capacity change between fulls breaks series`() {
        val segs = ConsumptionEngine.calculate(listOf(fill("a", 1, 1000, "40", FillKind.FULL, cap = "50"), fill("b", 2, 1500, "40", FillKind.FULL, cap = "60")))
        assertEquals("CAPACITY_CHANGED", segs.single().reason)
    }

    @Test fun `ordering uses datetime then ordinal not input order`() {
        val segs = ConsumptionEngine.calculate(listOf(fill("c", 20, 1500, "30", FillKind.FULL), fill("a", 1, 1000, "40", FillKind.FULL), fill("b", 10, 1200, "10", FillKind.PARTIAL)))
        assertDec("40", segs.single().consumed)
    }
}

class UnitsTest {
    @Test fun `TC-FR-02-AC1-01 round trips`() {
        assertEquals(1609L, DistanceUnit.MI.toMetres(BigDecimal.ONE))
        assertEquals(1_609_344L, DistanceUnit.MI.toMetres(bd("1000")))
        assertDec("10", QuantityUnit.US_GAL.fromCanonical(QuantityUnit.US_GAL.canonical(bd("10"))))
        assertDec("37.85411784", QuantityUnit.US_GAL.canonical(bd("10")))
        assertDec("45.4609", QuantityUnit.UK_GAL.canonical(bd("10")))
        assertDec("100", QuantityUnit.US_GAL.pricePerCanonical(bd("378.5411784")))
    }

    @Test fun `incompatible dimension rejected`() {
        assertTrue(convertQuantity(bd("1"), QuantityUnit.KG, QuantityUnit.M3) is DomainResult.Err)
        assertTrue(convertQuantity(bd("1"), QuantityUnit.L, QuantityUnit.KWH) is DomainResult.Err)
        assertDec("3.785411784", (convertQuantity(bd("1"), QuantityUnit.US_GAL, QuantityUnit.L) as DomainResult.Ok).value)
    }

    @Test fun `economy conversions`() {
        // 500 km on 40 L: 8 L/100km, 12.5 km/L, US mpg = 310.6856/10.5669 = 29.4018, UK mpg = 310.6856/8.79877 = 35.3101
        assertDec("29.401823", Economy.compute(500_000, bd("40"), EconomyUnit.MPG_US))
        assertDec("35.310117", Economy.compute(500_000, bd("40"), EconomyUnit.MPG_UK))
        assertNull(Economy.compute(0, bd("40"), EconomyUnit.KM_PER_L))
        assertNull(Economy.compute(1000, BigDecimal.ZERO, EconomyUnit.L_PER_100KM))
        assertTrue(Economy.improved(bd("8"), bd("7"), EconomyUnit.L_PER_100KM))
        assertTrue(Economy.improved(bd("12"), bd("13"), EconomyUnit.KM_PER_L))
    }
}

class PriceMathTest {
    @Test fun `TC-FR-05-AC3-01 derive and detect conflict`() {
        val d = PriceMath.resolve(bd("40"), bd("125"), null, "BDT")
        assertDec("5000", d.paid); assertEquals(PriceMath.Source.DERIVED, d.paidSource)
        val p = PriceMath.resolve(bd("40"), null, bd("5000"), "BDT")
        assertDec("125", p.unitPrice)
        val c = PriceMath.resolve(bd("40"), bd("125"), bd("4900"), "BDT")
        assertTrue(c.conflict)
        val ok = PriceMath.resolve(bd("40"), bd("125"), bd("5000"), "BDT")
        assertTrue(!ok.conflict)
    }

    @Test fun `zero price preserved and discount applied once`() {
        val z = PriceMath.resolve(bd("10"), BigDecimal.ZERO, null, "BDT")
        assertDec("0", z.paid)
        val disc = PriceMath.resolve(bd("40"), bd("125"), null, "BDT", discount = bd("200"))
        assertDec("4800", disc.paid)
        val back = PriceMath.resolve(bd("40"), null, bd("4800"), "BDT", discount = bd("200"))
        assertDec("125", back.unitPrice)
        assertNull(PriceMath.effectiveUnitPrice(bd("10"), BigDecimal.ZERO))
    }
}
