package com.pvl.domain

import com.pvl.domain.archive.FuelioArchiveScanner
import com.pvl.domain.archive.SafeZip
import com.pvl.domain.archive.ZipLimits
import com.pvl.domain.fuelio.FuelioMapper
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowStatus
import com.pvl.domain.gpx.GpxCodec
import com.pvl.domain.gpx.GpxPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringWriter
import java.math.BigDecimal
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GpxAndArchiveTest {
    private fun fixtureBytes(name: String): ByteArray =
        javaClass.getResourceAsStream("/fixtures/$name")!!.readAllBytes()

    private fun buildZip(entries: List<Pair<String, ByteArray>>): ByteArray =
        ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                for ((name, data) in entries) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(data)
                    zos.closeEntry()
                }
            }
            baos.toByteArray()
        }

    @Test fun `TC-FR-22-AC1 synthetic full zip scans csv, nested pictures, gpx and unknown member`() {
        val bytes = fixtureBytes("synthetic-full.fuelio.zip")
        val res = FuelioArchiveScanner.scanBytes("synthetic-full.fuelio.zip", bytes, MappingOptions(currency = "BDT", zone = "Asia/Dhaka"))
        assertTrue(res is DomainResult.Ok)
        val scan = (res as DomainResult.Ok).value
        assertTrue(scan.isZip)
        assertEquals(1, scan.csvFiles.size)
        assertEquals(2, scan.mediaAssets.size)
        assertEquals(setOf("fuel.png", "cost.png"), scan.mediaAssets.map { it.basename }.toSet())
        assertTrue(scan.mediaAssets.all { it.mimeType == "image/png" })
        assertEquals(1, scan.gpxCandidates.size)
        assertEquals("Example route", scan.gpxCandidates.single().track.name)
        assertEquals(2, scan.gpxCandidates.single().track.points.size)
        assertTrue(scan.gpxCandidates.single().track.distanceM > 1000.0)
        assertEquals(1, scan.unknownMembers.size)
        assertEquals("unknown-demo.txt", scan.unknownMembers.single().archivePath)
    }

    @Test fun `TC-FR-22-AC3 malicious zip slip, drive letter, backslash, executable and duplicate paths rejected`() {
        val badNames = listOf("../evil.csv", "/etc/passwd", "C:\\windows\\win.ini", "a\\b.csv", "run.apk", "sub/../../x.csv")
        for (name in badNames) {
            val zip = buildZip(listOf(name to "hello".toByteArray()))
            val res = SafeZip.readEntries(ByteArrayInputStream(zip)) { DomainResult.Ok(Unit) }
            assertTrue("Expected rejection for $name", res is DomainResult.Err)
        }
        val dupZip = buildZip(listOf("Data.csv" to "a".toByteArray(), "data.csv" to "b".toByteArray()))
        val dupRes = SafeZip.readEntries(ByteArrayInputStream(dupZip)) { DomainResult.Ok(Unit) }
        assertTrue(dupRes is DomainResult.Err)
    }

    @Test fun `TC-FR-22-AC3 zip bomb ratio and size caps reject unsafe archive before commit`() {
        val compressible = ByteArray(200_000) { 'A'.code.toByte() }
        val zip = buildZip(listOf("bomb.txt" to compressible))
        val res = SafeZip.readEntries(ByteArrayInputStream(zip), ZipLimits(maxCompressionRatio = 5.0)) { DomainResult.Ok(Unit) }
        assertTrue(res is DomainResult.Err)
        assertTrue((res as DomainResult.Err).error is DomainError.CorruptArchive)
    }

    @Test fun `TC-FR-14-AC4 gpx multi-segment does not bridge gaps and rejects XML DOCTYPE`() {
        val xxe = """<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><gpx version="1.1"><trk><trkseg/></trk></gpx>"""
        val xxeRes = GpxCodec.parse(ByteArrayInputStream(xxe.toByteArray()))
        assertTrue(xxeRes is DomainResult.Err)

        val multiSeg = """<?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
              <trk><name>Split</name>
                <trkseg>
                  <trkpt lat="23.7000" lon="90.4000"><ele>10.5</ele></trkpt>
                  <trkpt lat="23.7010" lon="90.4000"><ele>11.0</ele></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="23.8000" lon="90.4000"></trkpt>
                  <trkpt lat="23.8010" lon="90.4000"></trkpt>
                </trkseg>
              </trk>
            </gpx>""".trimIndent()
        val parsed = (GpxCodec.parse(ByteArrayInputStream(multiSeg.toByteArray())) as DomainResult.Ok).value
        assertEquals(2, parsed.segmentCount)
        assertEquals(4, parsed.points.size)
        assertTrue(parsed.hasMissingTimestamps)
        assertNull(parsed.durationMs)
        // ~111m + ~111m = ~222m (not 11km!)
        assertEquals(222.4, parsed.distanceM, 3.0)

        // Round-trip GPX write + parse
        val sw = StringWriter()
        val pts = listOf(
            GpxPoint(0, 23.7, 90.4, 12.0, Instant.parse("2026-01-20T04:00:00Z")),
            GpxPoint(0, 23.71, 90.4, 13.0, Instant.parse("2026-01-20T04:10:00Z")),
        )
        GpxCodec.write("RoundTrip", pts, sw)
        val reparsed = (GpxCodec.parse(ByteArrayInputStream(sw.toString().toByteArray())) as DomainResult.Ok).value
        assertEquals("RoundTrip", reparsed.name)
        assertEquals(600_000L, reparsed.durationMs)
        assertFalse(reparsed.hasMissingTimestamps)
    }

    @Test fun `FuelioMapper dual-tank CNG and legacy headers handled cleanly`() {
        val csv = """
            "## Vehicle"
            "Name","DistUnit","FuelUnit","TankCount","Tank1Type","Tank1Capacity","Tank2Type","Tank2Capacity","FuelUnitTank2"
            "Dual Car","0","0","2","100","45","200","12","m3"
            "## Log"
            "Data","Odo (km)","Fuel","Full","Price (optional)","TankNumber","Notes (optional)","guid"
            "2026-02-01","1000","30","1","3900","1","Petrol","f1"
            "2026-02-02","1050","10","1","500","2","CNG","f2"
            "2026-02-03","1100","10","1","","3","Bad tank","f3"
        """.trimIndent()
        val mapped = FuelioMapper(
            MappingOptions(
                fuelCodeMap = mapOf("100" to FuelFamily.PETROL, "200" to FuelFamily.CNG),
            )
        ).map("dual.csv", csv.reader())
        assertEquals(2, mapped.vehicle!!.tanks.size)
        assertEquals(QuantityUnit.M3, mapped.vehicle!!.tanks[1].unit)
        assertEquals(FuelFamily.CNG, mapped.vehicle!!.tanks[1].family)
        assertEquals(2, mapped.fuels.size)
        assertEquals(FuelFamily.CNG, mapped.fuels[1].fuelFamily)
        assertEquals(RowStatus.INVALID, mapped.outcomes.last().status)
        assertNotNull(mapped.outcomes.last().reason)
    }

    @Test fun `FuelioMapper parses TripLog, filters 2011-01-01 sentinel, and maps standard fuel codes`() {
        val csv = """
            "## Vehicle"
            "Name","DistUnit","FuelUnit","ConsumptionUnit","TankCount","Tank1Type","Tank1Capacity","guid"
            "City Scooter","0","0","3","1","100","5.2","veh-guid"
            "## Log"
            "Data","Odo (km)","Fuel (litres)","Full","Price (optional)","FuelType","UniqueId","guid"
            "2026-06-01 09:00","1200","4.0","1","640","103","10","f-10"
            "2026-06-10 09:00","1350","4.5","1","675","201","11","f-11"
            "## Costs"
            "CostTitle","Date","Odo","CostTypeID","Cost","RemindOdo","RemindDate","isTemplate","RepeatOdo","RepeatMonths","isIncome","UniqueId","guid"
            "Toll Pass","2026-06-02 10:00","0","7","75.0","0","2011-01-01","0","0","0","0","20","c-20"
            "Oil Service","2026-06-03 11:00","1250","2","500.0","3000","2011-01-01","0","0","0","0","21","c-21"
            "## Category"
            "IdCategory","Name","guid"
            "1","Private","cat-1"
            "## TripLog"
            "title","StartName","StartLat","StartLong","StartDate","StartOdo","EndName","EndLat","EndLong","EndDate","EndOdo","TripCost","TripCategory","TripCostKm","TripNote","TripDist","TripLogFile","TripAvgSpeed","TripTopSpeed","TripDuration","guid"
            "Morning ride","Home","23.7700","90.3500","2026-06-04 08:30","0.0","Office","23.7900","90.4000","2026-06-04 09:00","0.0","52.5","1","5.0","Smooth","10500.4","1700000000001","5.83","11.2","1800","t-1"
        """.trimIndent()
        val mapped = FuelioMapper(MappingOptions()).map("scooter.csv", csv.reader())
        assertEquals(2, mapped.fuels.size)
        assertEquals(FuelFamily.PETROL, mapped.fuels[0].fuelFamily)
        assertEquals(FuelFamily.DIESEL, mapped.fuels[1].fuelFamily)

        assertEquals(2, mapped.costs.size)
        assertNull(mapped.costs[0].remindDate) // 2011-01-01 sentinel suppressed
        assertNull(mapped.costs[1].remindDate)
        assertEquals(BigDecimal("3000"), mapped.costs[1].remindOdoRaw)

        assertEquals(1, mapped.tripCategories.size)
        assertEquals(1, mapped.trips.size)
        val t = mapped.trips.single()
        assertEquals("Morning ride", t.title)
        assertEquals(10_500L, t.distanceM)
        assertEquals(1_800_000L, t.durationMs)
        assertEquals("1700000000001", t.routeFileId)
        assertEquals(BigDecimal("52.5"), t.tripCost)
    }

    @Test fun `FuelioArchiveScanner scans routes_data gpx, encoded polyline, telemetry data and quarantines unknown nested zips`() {
        val gpx = """<?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
              <trk><name>Route 1</name><trkseg>
                <trkpt lat="23.7700" lon="90.3500"><time>2026-06-04T08:30:00Z</time></trkpt>
                <trkpt lat="23.7750" lon="90.3550"><time>2026-06-04T08:35:00Z</time></trkpt>
              </trkseg></trk>
            </gpx>""".trimIndent().toByteArray()
        val telemetryCsv = """
            1780561800000,23.7700,90.3500,5.0,90.0,12.0,6.0
            1780561810000,23.7710,90.3510,5.5,90.0,12.5,5.0
        """.trimIndent().toByteArray()
        val nestedDataZip = buildZip(listOf("route-2002.csv" to telemetryCsv))
        // Valid 2-point encoded polyline around ~23.77, 90.35
        val polyline = "obfpCwaxfP_seK_seK".toByteArray()
        val routesZip = buildZip(
            listOf(
                "route-1001.gpx" to gpx,
                "route-2002.data" to nestedDataZip,
                "route-2002.route" to polyline,
            )
        )
        val arbitraryZip = buildZip(listOf("other.txt" to "hi".toByteArray()))
        val outerZip = buildZip(
            listOf(
                "vehicle-1-local.csv" to "\"## Vehicle\"\n\"Name\"\n\"Test Car\"\n".toByteArray(),
                "routes.data" to routesZip,
                "rogue-nested.zip" to arbitraryZip,
            )
        )
        val res = FuelioArchiveScanner.scanBytes("test.fuelio.zip", outerZip)
        assertTrue(res is DomainResult.Ok)
        val scan = (res as DomainResult.Ok).value
        assertEquals(1, scan.csvFiles.size)
        assertEquals(1, scan.gpxCandidates.size)
        assertEquals(2, scan.routeTracks.size)
        assertTrue(scan.routeTracks.any { it.routeId == "2002" && it.format == "TELEMETRY_CSV" && it.track.points.size == 2 })
        assertTrue(scan.routeTracks.any { it.routeId == "2002" && it.format == "POLYLINE" && it.track.points.size == 2 })
        assertEquals(1, scan.unknownMembers.size)
        assertEquals("QUARANTINED_UNKNOWN_NESTED_ZIP", scan.unknownMembers.single().reason)
    }
}
