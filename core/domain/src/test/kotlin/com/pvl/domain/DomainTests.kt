package com.pvl.domain

import com.pvl.domain.csv.CsvException
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.fuelio.FuelioMapper
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowStatus
import com.pvl.domain.fuelio.TimePrecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.zip.ZipInputStream

class RemindersTest {
    private fun spec(due: LocalDate? = null, dueOdo: Long? = null, anchor: LocalDate? = null, anchorOdo: Long? = null, rm: Int? = null, rd: Long? = null) =
        ReminderSpec(due, dueOdo, 7, 500_000, anchor, anchorOdo, rm, rd)

    @Test fun `TC-FR-11-AC1-01 either threshold triggers due and unknown odo has no progress`() {
        val today = LocalDate.of(2026, 3, 1)
        assertEquals(ReminderSeverity.DUE, Reminders.evaluate(spec(due = LocalDate.of(2026, 3, 1), dueOdo = 99_000_000), today, 10_000_000).severity)
        assertEquals(ReminderSeverity.DUE, Reminders.evaluate(spec(due = LocalDate.of(2027, 1, 1), dueOdo = 10_000_000), today, 10_000_000).severity)
        assertEquals(ReminderSeverity.URGENT, Reminders.evaluate(spec(due = LocalDate.of(2026, 3, 5)), today, null).severity)
        assertEquals(ReminderSeverity.URGENT, Reminders.evaluate(spec(dueOdo = 10_400_000), today, 10_000_000).severity)
        val unknown = Reminders.evaluate(spec(dueOdo = 10_400_000, anchorOdo = 5_000_000), today, null)
        assertEquals(ReminderSeverity.NONE, unknown.severity); assertNull(unknown.progress); assertNull(unknown.distanceRemainingM)
        val p = Reminders.evaluate(spec(dueOdo = 20_000_000, anchorOdo = 10_000_000), today, 15_000_000)
        assertEquals(0.5, p.progress!!, 1e-9)
    }

    @Test fun `TC-FR-11-AC2-01 repeat schedules from actual completion`() {
        val n = Reminders.next(spec(due = LocalDate.of(2026, 1, 1), dueOdo = 10_000_000, rm = 6, rd = 5_000_000), LocalDate.of(2026, 1, 20), 10_300_000)!!
        assertEquals(LocalDate.of(2026, 7, 20), n.dueDate); assertEquals(15_300_000L, n.dueOdoM)
        assertNull(Reminders.next(spec(due = LocalDate.of(2026, 1, 1)), LocalDate.of(2026, 1, 2), null))
    }
}

class RecurrenceTest {
    @Test fun `TC-FR-10-AC1-01 Jan 31 clamps to Feb and returns to 31 in March`() {
        val a = LocalDate.of(2026, 1, 31)
        assertEquals(LocalDate.of(2026, 2, 28), Recurrence.occurrence(a, 1, null, 1))
        assertEquals(LocalDate.of(2026, 3, 31), Recurrence.occurrence(a, 1, null, 2))
        assertEquals(LocalDate.of(2028, 2, 29), Recurrence.occurrence(a, 1, null, 25))
        val list = Recurrence.occurrencesBetween(a, 1, null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 30))
        assertEquals(listOf(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31), LocalDate.of(2026, 4, 30)), list)
        assertEquals(Recurrence.key("t", list[1]), Recurrence.key("t", LocalDate.of(2026, 2, 28)))
    }
}

class OdometerTest {
    private val stream = listOf(OdoPoint("a", "2026-01-01T10:00", 0, 1_000_000), OdoPoint("b", "2026-01-10T10:00", 0, 1_200_000))

    @Test fun `TC-FR-03-AC1 lower later reading blocked, backdated valid accepted, equal allowed`() {
        assertTrue(Odometer.check(stream, "2026-01-20T10:00", 0, 1_100_000) is Odometer.Check.LowerThanPrevious)
        assertTrue(Odometer.check(stream, "2026-01-05T10:00", 0, 1_100_000) is Odometer.Check.Ok)
        assertTrue(Odometer.check(stream, "2026-01-05T10:00", 0, 1_300_000) is Odometer.Check.HigherThanNext)
        assertTrue(Odometer.check(stream, "2026-01-20T10:00", 0, 1_200_000) is Odometer.Check.Ok)
        assertTrue(Odometer.check(stream, "2026-01-10T10:00", 0, 900_000, excludeId = "b") is Odometer.Check.LowerThanPrevious)
    }

    @Test fun `TC-FR-03-AC2 latest timestamp wins and segment offsets apply`() {
        assertEquals("b", Odometer.latest(stream)!!.id)
        val segs = listOf(OdoSegmentDef("s", "2026-02-01T00:00", 999_000_000))
        assertEquals(999_000_500L, Odometer.logical(500, "2026-02-02T00:00", segs))
        assertEquals(500L, Odometer.logical(500, "2026-01-02T00:00", segs))
    }
}

class CsvTest {
    @Test fun `RFC4180 quoted newline, doubled quotes, BOM and CRCRLF`() {
        val text = "\uFEFFa,b\r\r\n\"x, y\",\"he said \"\"hi\"\"\"\r\n\"multi\r\nline\",2\n"
        val r = CsvParser().parseAll(text)
        assertEquals(listOf("a", "b"), r[0].fields)
        assertEquals(listOf("x, y", "he said \"hi\""), r[1].fields)
        assertEquals(listOf("multi\r\nline", "2"), r[2].fields)
        assertEquals(3, r.size)
    }

    @Test fun `dialect detection and quoting`() {
        assertEquals(';', CsvParser.detectDelimiter("a;b;c\n1;\"2,5\";3\n"))
        assertEquals(',', CsvParser.detectDelimiter("a,b,c\n1,2,3\n"))
        assertEquals("\"a,b\"", CsvParser.quote("a,b"))
        assertEquals("'=SUM(A1)", CsvParser.quote("=SUM(A1)", spreadsheetSafe = true))
        assertEquals("-5", CsvParser.quote("-5", spreadsheetSafe = true))
    }

    @Test(expected = CsvException::class)
    fun `unterminated quote rejected`() { CsvParser().parseAll("\"abc,1\n") }
}

class FuelioMapperTest {
    private fun fixture(name: String) = javaClass.getResourceAsStream("/fixtures/$name")!!
    private val opts = MappingOptions(currency = "BDT", zone = "Asia/Dhaka")

    @Test fun `synthetic CSV matches expected json totals and accounts every row`() {
        val f = FuelioMapper(opts).map("synthetic-fuelio.csv", fixture("synthetic-fuelio.csv").reader(Charsets.UTF_8))
        assertEquals("Demo Car", f.vehicle!!.name)
        assertEquals(DistanceUnit.KM, f.vehicle!!.distanceUnit)
        assertEquals(QuantityUnit.L, f.vehicle!!.quantityUnit)
        assertEquals(0, BigDecimal(50).compareTo(f.vehicle!!.tanks.single().capacity))
        assertEquals(3, f.fuels.size)
        assertEquals(0, BigDecimal(80).compareTo(f.totals.quantityByUnit[QuantityUnit.L]))
        assertEquals(0, BigDecimal(8700).compareTo(f.totals.fuelPaid))
        assertEquals(0, BigDecimal(500).compareTo(f.totals.expense))
        assertEquals(0, BigDecimal(200).compareTo(f.totals.income))
        assertEquals(0, BigDecimal(9200).compareTo(f.totals.gross))
        assertEquals(0, BigDecimal(9000).compareTo(f.totals.net))
        assertEquals(1, f.totals.templateCount)
        assertEquals(0, BigDecimal(100).compareTo(f.totals.templateAmount))
        assertEquals(2, f.categories.size); assertEquals(1, f.stations.size); assertEquals(2, f.tripCategories.size)
        assertEquals("Partial\nmultiline", f.fuels[1].notes)
        assertEquals(LocalDateTime.of(2026, 1, 10, 10, 0), f.fuels[1].localDateTime)
        // every data row accounted exactly once: 1 vehicle + 3 log + 2 cat + 3 costs + 1 station + 2 pictures + 2 trip cats
        assertEquals(14, f.outcomes.size)
        assertTrue(f.outcomes.all { it.status == RowStatus.READY })
        // picture linkage by type + id
        assertEquals("fuel:guid:fill-a", f.pictures.first { it.filename == "fuel.png" }.targetSourceKey)
        assertEquals("cost:guid:cost-a", f.pictures.first { it.filename == "cost.png" }.targetSourceKey)
        // consumption from imported data equals expected interval
        val segs = ConsumptionEngine.calculate(f.fuels.mapIndexed { i, x ->
            FillInput(x.sourceKey, x.localDateTime.toString(), x.recordNo, x.odoUnit.toMetres(x.odoRaw), x.quantityUnit.canonical(x.quantity), x.fillKind, x.missed, x.excludedM, paid = x.paid)
        })
        assertEquals(500_000L, segs.single().distanceM)
        assertEquals(0, BigDecimal("12.5").compareTo(segs.single().economy(EconomyUnit.KM_PER_L)!!.setScale(1, RoundingMode.HALF_EVEN)))
        // unmapped fuel code is flagged, not silently assumed
        assertTrue(f.outcomes.first { it.targetKind == "FUEL" }.warnings.any { it.startsWith("FUEL_CODE_UNCONFIRMED:110") })
    }

    @Test fun `full zip contains csv, pictures archive, gpx and unknown member`() {
        val names = mutableListOf<String>()
        ZipInputStream(fixture("synthetic-full.fuelio.zip")).use { z -> while (true) { val e = z.nextEntry ?: break; names += e.name } }
        assertEquals(setOf("vehicle-1-local.csv", "pictures.data", "example-trip.gpx", "unknown-demo.txt"), names.toSet())
    }

    @Test fun `invalid rows are reported not dropped, ambiguous decimals rejected`() {
        val csv = "\"## Log\"\n\"Data\",\"Odo (km)\",\"Fuel (litres)\",\"Full\",\"Price (optional)\",\"guid\"\n" +
            "\"2026-13-01\",\"1000\",\"40\",\"1\",\"4000\",\"g1\"\n" +
            "\"2026-01-02\",\"1,234\",\"40\",\"1\",\"4000\",\"g2\"\n" +
            "\"2026-01-03\",\"1300\",\"-4\",\"1\",\"\",\"g3\"\n" +
            "\"2026-01-04\",\"1400\",\"30\",\"2\",\"\",\"g4\"\n" +
            "\"2026-01-05\",\"1500\",\"30\",\"1\",\"\",\"g4\"\n" +
            "\"## Mystery\"\n\"A\"\n\"1\"\n"
        val f = FuelioMapper(opts).map("x.csv", csv.reader())
        val st = f.outcomes.map { it.status }
        assertEquals(listOf(RowStatus.ARCHIVED, RowStatus.INVALID, RowStatus.INVALID, RowStatus.INVALID, RowStatus.READY, RowStatus.CONFLICT), st)
        assertTrue(f.outcomes[2].reason!!.contains("AMBIGUOUS_DECIMAL_COMMA"))
        assertEquals(FillKind.UNKNOWN, f.fuels.single().fillKind)
        assertTrue(f.outcomes[4].warnings.contains("FULL_CODE_UNMAPPED:2"))
    }

    @Test fun `decimal comma dialect with owner confirmation and miles header`() {
        val csv = "\"## Log\"\n\"Data\";\"Odo (mi)\";\"Fuel (US gal)\";\"Full\";\"Price (optional)\"\n\"2026-01-01 08:30:15\";\"1000,5\";\"10,25\";\"1\";\"40,00\"\n"
        val f = FuelioMapper(opts.copy(decimalComma = true)).map("y.csv", csv.reader(), ';')
        val fu = f.fuels.single()
        assertEquals(DistanceUnit.MI, fu.odoUnit); assertEquals(QuantityUnit.US_GAL, fu.quantityUnit)
        assertEquals(0, BigDecimal("1000.5").compareTo(fu.odoRaw)); assertEquals(0, BigDecimal("10.25").compareTo(fu.quantity))
        assertEquals(TimePrecision.SECOND, fu.precision)
    }

    @Test fun `repeat mapping produces identical source keys for idempotent reimport`() {
        val a = FuelioMapper(opts).map("a", fixture("synthetic-fuelio.csv").reader())
        val b = FuelioMapper(opts).map("a", fixture("synthetic-fuelio.csv").reader())
        assertEquals(a.fuels.map { it.sourceKey to it.contentHash }, b.fuels.map { it.sourceKey to it.contentHash })
    }
}

class TripMathTest {
    private fun s(t: Long, lat: Double, lon: Double, seg: Int = 0, acc: Float = 5f, speed: Float? = null) = GpsSample(1_000_000 + t, t, lat, lon, acc, speed, null, seg)

    @Test fun `TC-FR-14-AC2-01 pause segments and gaps are not bridged`() {
        val pts = listOf(s(0, 23.70, 90.40), s(10_000, 23.701, 90.40), s(20_000, 23.702, 90.40), // ~222 m
            s(30_000, 23.80, 90.40, seg = 1), s(40_000, 23.801, 90.40, seg = 1)) // pause jump ~11 km not bridged, +111 m
        val st = TripMath.stats(pts)
        assertEquals(333.6, st.distanceM, 2.0)
        assertEquals(30_000L, st.activeMs)
    }

    @Test fun `filter rejects low accuracy, duplicates and impossible jumps`() {
        val d = TripMath.filter(listOf(s(0, 23.70, 90.40), s(1000, 23.70, 90.40), s(2000, 23.7001, 90.40, acc = 200f), s(3000, 24.70, 90.40), s(4000, 23.7002, 90.40)))
        assertEquals(listOf(null, "DUPLICATE", "LOW_ACCURACY", "IMPOSSIBLE_JUMP", null), d.map { it.reason })
    }

    @Test fun `C3 resuming after reboot in a new segment accepts smaller elapsedMs`() {
        val pts = listOf(
            s(500_000, 23.70, 90.40, seg = 0),
            s(510_000, 23.701, 90.40, seg = 0),
            // Phone rebooted: elapsedMs restarts at 5_000 in new segment 1
            s(5_000, 23.702, 90.40, seg = 1),
            s(15_000, 23.703, 90.40, seg = 1),
        )
        val decs = TripMath.filter(pts)
        assertTrue("All post-reboot points in new segment should be accepted: ${decs.map { it.reason }}", decs.all { it.accepted })
        val st = TripMath.stats(decs.filter { it.accepted }.map { it.sample })
        assertTrue(st.distanceM > 200.0)
    }

    @Test fun `TC-FR-14-AC3-01 overnight work window and weekday selection`() {
        val rule = WorkRule(setOf(DayOfWeek.MONDAY), 22 * 60, 6 * 60)
        assertTrue(rule.isWork(LocalDateTime.of(2026, 12, 7, 23, 0)))  // Monday night
        assertTrue(rule.isWork(LocalDateTime.of(2026, 12, 8, 2, 0)))   // Tuesday early belongs to Monday window
        assertFalse(rule.isWork(LocalDateTime.of(2026, 12, 7, 2, 0)))  // Monday early belongs to Sunday window
        val day = WorkRule(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), 9 * 60, 17 * 60)
        assertTrue(day.isWork(LocalDateTime.of(2026, 12, 6, 9, 0)))
        assertFalse(day.isWork(LocalDateTime.of(2026, 12, 6, 17, 0)))
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), WorkRule.daysOf(WorkRule.maskOf(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY))))
    }
}

class CalculatorAndPlannerTest {
    @Test fun `TC-FR-17-AC1-01 300 km at 8 L per 100 km and 125 BDT`() {
        val e = (TripCalculator.required(BigDecimal(300), BigDecimal(8), EconomyUnit.L_PER_100KM, BigDecimal(125)) as DomainResult.Ok).value
        assertEquals(0, BigDecimal(24).compareTo(e.quantity)); assertEquals(0, BigDecimal(3000).compareTo(e.cost))
        assertTrue(TripCalculator.required(BigDecimal.ZERO, BigDecimal(8), EconomyUnit.L_PER_100KM, null) is DomainResult.Err)
        val r = (TripCalculator.rangeKm(BigDecimal(30), BigDecimal(5), BigDecimal(10), EconomyUnit.KM_PER_L) as DomainResult.Ok).value
        assertEquals(0, BigDecimal(250).compareTo(r))
    }

    @Test fun `TC-FR-19-AC3-01 stops feasible and gaps flagged`() {
        val perKm = BigDecimal("0.1") // 10 km/L
        val cands = listOf(StopPlanner.Candidate("s1", "A", 200_000.0, 500.0, null), StopPlanner.Candidate("s2", "B", 380_000.0, 500.0, null),
            StopPlanner.Candidate("far", "Off", 300_000.0, 20_000.0, null))
        val p = StopPlanner.plan(700_000.0, perKm, BigDecimal(45), BigDecimal(45), BigDecimal(5), cands, 2000.0, BigDecimal(125))
        // usable 40 L = 400 km -> s2 at 380 km; then 400 km more reaches 780 > 700
        assertEquals(listOf("s2"), p.stops.map { it.candidate.stationId })
        assertTrue(p.gaps.isEmpty())
        assertEquals(0, BigDecimal(7).compareTo(p.stops[0].arriveLevel.setScale(6, RoundingMode.HALF_EVEN)))
        val gap = StopPlanner.plan(900_000.0, perKm, BigDecimal(20), BigDecimal(45), BigDecimal(5), cands, 2000.0, null)
        assertEquals(1, gap.gaps.size)
    }

    @Test fun `station ranking excludes stale and missing prices from cheapest`() {
        val now = 100L * 3600_000
        val st = listOf(
            StationPriceView("a", "A", GeoPoint(23.7, 90.4), BigDecimal(125), "BDT", QuantityUnit.L, FuelFamily.OCTANE, now - 3600_000),
            StationPriceView("b", "B", GeoPoint(23.71, 90.4), BigDecimal(120), "BDT", QuantityUnit.L, FuelFamily.OCTANE, now - 48 * 3600_000),
            StationPriceView("c", "C", GeoPoint(23.72, 90.4), null, null, null, null, null),
            StationPriceView("d", "D", GeoPoint(23.73, 90.4), BigDecimal(122), "BDT", QuantityUnit.L, FuelFamily.OCTANE, now))
        val r = StationRanking.rank(st, GeoPoint(23.7, 90.4), FuelFamily.OCTANE, QuantityUnit.L, "BDT", now, sortByPrice = true)
        assertEquals(listOf("d", "a"), r.filter { it.comparable }.map { it.station.stationId })
        assertTrue(r.first { it.station.stationId == "b" }.stale)
        assertEquals(0, BigDecimal("123.5").compareTo(StationRanking.areaAverage(r)))
    }
}

class ReceiptParserTest {
    @Test fun `TC-FR-07-AC1 printed receipt yields consistent candidates`() {
        val text = """
            MEGHNA FILLING STATION
            Date: 05/12/2026 10:42
            Card **** 4821
            Octane  12.50 L
            Rate 125.00 /L
            TOTAL BDT 1562.50
        """.trimIndent()
        val c = ReceiptParser.parse(text)
        assertTrue(c.consistent)
        assertEquals(0, BigDecimal("12.5").compareTo(c.quantity)); assertEquals(0, BigDecimal("125").compareTo(c.unitPrice)); assertEquals(0, BigDecimal("1562.5").compareTo(c.total))
        assertEquals("MEGHNA FILLING STATION", c.stationLine)
    }

    @Test fun `TC-FR-07-AC2 inconsistent text does not guess quantity`() {
        val c = ReceiptParser.parse("blurry ### 77\nthanks")
        assertFalse(c.consistent); assertNull(c.quantity); assertNull(c.unitPrice)
    }

    @Test fun `the printed unit is read beside the amount, in the price or along the line`() {
        fun unitOf(vararg lines: String) = ReceiptParser.parse(lines.joinToString("\n")).also { assertTrue(lines.first(), it.consistent) }.unit
        assertEquals(ReceiptParser.PrintedUnit.LITRE, unitOf("Octane 12.50 L", "Rate 125.00 /L", "TOTAL 1562.50"))
        assertEquals(ReceiptParser.PrintedUnit.LITRE, unitOf("Diesel 40,00 litres", "Price 1,50", "Total 60,00"))
        assertEquals(ReceiptParser.PrintedUnit.LITRE, unitOf("৪০.০০ লিটার", "দর ১২৫.০০ টাকা", "মোট ৫০০০.০০ টাকা"))
        assertEquals(ReceiptParser.PrintedUnit.GALLON, unitOf("GALLONS: 10.000", "PRICE 3.499/GAL", "TOTAL 34.99"))
        assertEquals(ReceiptParser.PrintedUnit.US_GALLON, unitOf("10.000 US gal", "PRICE 3.499", "TOTAL 34.99"))
        assertEquals(ReceiptParser.PrintedUnit.M3, unitOf("12.5 m³", "Rate 43.00", "Total 537.50"))
        assertEquals(ReceiptParser.PrintedUnit.KG, unitOf("8 kg", "Rate 60.00", "Total 480.00"))
        assertNull(unitOf("Petrol 10.00", "Rate 120.00", "Total 1200.00"))
    }

    @Test fun `a bare gallon follows the vehicle`() {
        val gallon = ReceiptParser.PrintedUnit.GALLON
        assertEquals(QuantityUnit.UK_GAL, gallon.toQuantityUnit(QuantityUnit.UK_GAL))
        assertEquals(QuantityUnit.US_GAL, gallon.toQuantityUnit(QuantityUnit.US_GAL))
        assertEquals(QuantityUnit.US_GAL, gallon.toQuantityUnit(QuantityUnit.L))
    }

    @Test fun `a price printed with its unit keeps its decimals`() {
        val c = ReceiptParser.parse("Octane 12.50 L\nRate 125.50/L\nTOTAL 1568.75")
        assertEquals(0, BigDecimal("125.5").compareTo(c.unitPrice))
    }

    @Test fun `bilingual Bengali numerals, CNG m3 receipt, and odometer OCR parsing`() {
        val bnReceipt = """
            পদ্মা ফিলিং স্টেশন
            ৪০.০০ লিটার
            দর ১২৫.০০ টাকা
            মোট ৫০০০.০০ টাকা
        """.trimIndent()
        val cBn = ReceiptParser.parse(bnReceipt)
        assertTrue(cBn.consistent)
        assertEquals(0, BigDecimal("40").compareTo(cBn.quantity))
        assertEquals(0, BigDecimal("125").compareTo(cBn.unitPrice))
        assertEquals(0, BigDecimal("5000").compareTo(cBn.total))

        val cngReceipt = """
            NAVANA CNG
            12.5 m3
            Rate 43.00
            Total 537.50 BDT
        """.trimIndent()
        val cCng = ReceiptParser.parse(cngReceipt)
        assertTrue(cCng.consistent)
        assertEquals(0, BigDecimal("12.5").compareTo(cCng.quantity))
        assertEquals(0, BigDecimal("43").compareTo(cCng.unitPrice))

        val odoReading = ReceiptParser.parseOdometer("ODO ৪৫৮২১ কিমি\nTrip 124.5")
        assertNotNull(odoReading)
        assertEquals(0, BigDecimal("45821").compareTo(odoReading))
    }
}

class AnalyticsTest {
    @Test fun `TC-FR-15-AC1-01 currency separated and unknown counted`() {
        val m = YearMonth.of(2026, 1)
        val res = Analytics.byCurrencyMonth(
            listOf(FuelRecord(m, "BDT", BigDecimal(4000), BigDecimal(40), QuantityUnit.L, null), FuelRecord(m, "BDT", null, BigDecimal(5), QuantityUnit.L, null), FuelRecord(m, "INR", BigDecimal(900), BigDecimal(9), QuantityUnit.L, null)),
            listOf(CostRecord(m, "BDT", BigDecimal(500), Direction.EXPENSE, "Service"), CostRecord(m, "BDT", BigDecimal(200), Direction.INCOME, "Refund")))
        val b = res["BDT"]!![m]!!
        assertEquals(0, BigDecimal(4500).compareTo(b.gross)); assertEquals(0, BigDecimal(4300).compareTo(b.net)); assertEquals(1, b.unknownCount)
        assertEquals(0, BigDecimal(900).compareTo(res["INR"]!![m]!!.fuel))
    }

    @Test fun `station leaderboard, consumption anomaly, predictive ETA, and tax mileage`() {
        val segs = listOf(
            ConsumptionSegment("f1", "f2", 0L, 400_000L, 400_000L, BigDecimal("25"), SegmentQuality.MEASURED),   // 16.0 km/L
            ConsumptionSegment("f2", "f3", 400_000L, 800_000L, 400_000L, BigDecimal("25"), SegmentQuality.MEASURED), // 16.0 km/L
            ConsumptionSegment("f3", "f4", 800_000L, 1_100_000L, 300_000L, BigDecimal("25"), SegmentQuality.MEASURED), // 12.0 km/L
            ConsumptionSegment("f4", "f5", 1_100_000L, 1_300_000L, 200_000L, BigDecimal("20"), SegmentQuality.MEASURED), // 10.0 km/L
        )
        val stations = mapOf("f1" to "Padma", "f2" to "padma", "f3" to "Meghna", "f4" to "Jamuna")
        val boardKmL = Analytics.stationLeaderboard(segs, stations, EconomyUnit.KM_PER_L)
        assertEquals(3, boardKmL.size)
        assertEquals("Padma", boardKmL.first().stationName)
        assertEquals(0, BigDecimal("16").compareTo(boardKmL.first().weightedEconomy))
        assertEquals("Jamuna", boardKmL.last().stationName)

        val boardL100 = Analytics.stationLeaderboard(segs, stations, EconomyUnit.L_PER_100KM)
        assertEquals("Padma", boardL100.first().stationName)

        val anomaly = Analytics.detectConsumptionAnomaly(segs, EconomyUnit.KM_PER_L)
        assertNotNull(anomaly)
        assertTrue(anomaly!!.dropFraction >= BigDecimal("0.15"))
        assertNull(Analytics.detectConsumptionAnomaly(segs.take(3), EconomyUnit.KM_PER_L))

        val eta = Analytics.predictServiceEta(
            listOf(LocalDate.of(2026, 1, 1) to 10_000_000L, LocalDate.of(2026, 1, 11) to 10_500_000L),
            12_000_000L,
            LocalDate.of(2026, 1, 11),
        )
        assertNotNull(eta)
        assertEquals(30L, eta!!.daysRemaining)
        assertEquals(LocalDate.of(2026, 2, 10), eta.estimatedDate)

        val tax = Analytics.summarizeTripsByClass(
            listOf(
                TripAnalyticsItem("Business Travel", 60_000L, BigDecimal("600"), "BDT"),
                TripAnalyticsItem("Work Commute", 20_000L, null, null),
                TripAnalyticsItem("Personal", 30_000L, BigDecimal("300"), "BDT"),
            ),
            "BDT",
        )
        assertEquals(2, tax.workCount)
        assertEquals(80_000L, tax.workDistanceM)
        assertEquals(0, BigDecimal("600").compareTo(tax.workEstimate))
        assertEquals(1, tax.unratedWorkCount)
        assertEquals(1, tax.privateCount)
        assertEquals(30_000L, tax.privateDistanceM)
    }
}
