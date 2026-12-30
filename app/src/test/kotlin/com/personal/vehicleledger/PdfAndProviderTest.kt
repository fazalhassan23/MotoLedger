package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.data.db.ConsumptionSegmentEntity
import com.personal.vehicleledger.data.db.CostCategoryEntity
import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.OdoObservationEntity
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.importexport.PdfReportRenderer
import com.personal.vehicleledger.providers.CloudBackupManager
import com.personal.vehicleledger.providers.OpenMeteoWeatherProvider
import com.personal.vehicleledger.providers.OpenRouteServiceProvider
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.StationProviderManager
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.more.ReportRangePreset
import com.personal.vehicleledger.ui.more.buildReportDataset
import com.pvl.domain.*
import com.pvl.domain.report.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
class PdfAndProviderTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `TC-FR-16 PdfReportRenderer outputs valid PDF bytes for all 9 report types`() {
        val dataset = ReportDataset(
            vehicleName = "Metro Sedan",
            makeModelYear = "Toyota Premio 2020",
            vin = "VIN123",
            plate = "DHA-1234",
            insuranceRef = null,
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            economyUnit = EconomyUnit.KM_PER_L,
            dateRangeLabel = "2026",
            generatedOn = LocalDate.of(2026, 12, 5),
            fuels = listOf(ReportFuelItem("2026-01-01", "1000 km", BigDecimal("40"), QuantityUnit.L, BigDecimal("4000"), "BDT", "FULL", "Station", null)),
            segments = emptyList(),
            costs = listOf(ReportCostItem("2026-01-10", "Service", "Service", BigDecimal("1200"), "BDT", Direction.EXPENSE, "1200 km", null)),
            trips = listOf(ReportTripItem("2026-01-12", "2026-W02", "Work", 25_000L, 1_800_000L, "Home", "Office", BigDecimal("250"), "BDT", null)),
            fuelRecordsForAnalytics = listOf(FuelRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("4000"), BigDecimal("40"), QuantityUnit.L, BigDecimal("100"))),
            costRecordsForAnalytics = listOf(CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("1200"), Direction.EXPENSE, "Service")),
        )

        for (type in ReportType.entries) {
            val doc = ReportBuilder.build(type, dataset)
            val baos = ByteArrayOutputStream()
            PdfReportRenderer.render(doc, baos)
            val pdfBytes = baos.toByteArray()
            assertTrue("PDF for $type should start with %PDF-", pdfBytes.decodeToString(0, 5) == "%PDF-")
            assertTrue(pdfBytes.size > 500)
        }
    }

    @Test
    fun `provider capability states and sanitized JSON payload parsing`() {
        val creds = SecureCredentialStore(context)
        creds.clearAll()

        val weather = OpenMeteoWeatherProvider(context)
        assertEquals(ProviderCapability.OPT_IN_DISABLED, weather.capability(false))
        val wJson = """{"hourly":{"time":["2026-12-05T06:00"],"temperature_2m":[26.4],"relative_humidity_2m":[68],"weather_code":[1]}}"""
        val wRes = weather.parseOpenMeteoJson(wJson, Instant.parse("2026-12-05T00:00:00Z"), "OPEN_METEO_FORECAST")
        assertTrue(wRes is ProviderResult.Ok)
        assertEquals("26.4", (wRes as ProviderResult.Ok).value.temperatureC)
        assertEquals("Partly cloudy", wRes.value.condition)

        val ors = OpenRouteServiceProvider(context, creds)
        assertEquals(ProviderCapability.NOT_CONFIGURED, ors.capability())
        val orsJson = """{"features":[{"properties":{"summary":{"distance":125400.5,"duration":7200.0}},"geometry":{"coordinates":[[90.4125,23.8103],[91.7832,22.3569]]}}]}"""
        val rRes = ors.parseOrsGeoJson(orsJson, "fastest")
        assertTrue(rRes is ProviderResult.Ok)
        assertEquals(2, (rRes as ProviderResult.Ok).value.single().polyline.size)

        val stations = StationProviderManager(context, creds)
        assertEquals(ProviderCapability.NOT_CONFIGURED, stations.livePriceFeedCapability(""))
        val ovJson = """{"elements":[{"id":99,"lat":23.75,"lon":90.39,"tags":{"name":"Padma Pump","brand":"Padma"}}]}"""
        val stRes = stations.parseOverpassJson(ovJson)
        assertTrue(stRes is ProviderResult.Ok)
        assertEquals("Padma Pump", (stRes as ProviderResult.Ok).value.single().name)

        val cloud = CloudBackupManager(context, creds)
        assertEquals(ProviderCapability.NOT_CONFIGURED, cloud.capability("DRIVE"))
        assertEquals(ProviderCapability.READY, cloud.capability("SAF"))
    }

    @Test
    fun `report date presets isolate boundary crossing, in-range, and future intervals`() {
        val today = LocalDate.of(2026, 12, 8)
        val vehicle = VehicleEntity(id = "v1", name = "Tourer", kind = "CAR", createdMs = 1L, updatedMs = 1L)
        val tank = TankEntity(
            id = "t1", vehicleId = "v1", slot = 1, name = "Main", fuelFamily = "PETROL",
            dimension = "VOLUME", canonicalUnit = "L", displayUnit = "L", economyUnit = "KM_PER_L",
        )
        val cat = CostCategoryEntity(id = "cat-svc", name = "Service", createdMs = 1L)

        fun odo(id: String, date: LocalDate, km: Long) = OdoObservationEntity(
            id = id, vehicleId = "v1", segmentId = "seg0", localDatetime = "${date}T12:00",
            zone = "UTC", timePrecision = "MINUTE", rawDecimal = km.toString(), rawUnit = "KM",
            rawM = km * 1000L, logicalM = km * 1000L, origin = "FUEL", valid = 1,
        )
        fun fuel(id: String, odoId: String, date: LocalDate, qty: String, paid: String) = FuelEntryEntity(
            id = id, vehicleId = "v1", tankId = "t1", odoId = odoId, localDatetime = "${date}T12:00",
            zone = "UTC", timePrecision = "MINUTE", fuelType = "PETROL", quantityDecimal = qty,
            quantityUnit = "L", originalQuantity = qty, originalUnit = "L", unitPriceDecimal = "100",
            paidDecimal = paid, currency = "BDT", fillKind = "FULL", createdMs = 1L, updatedMs = 1L,
        )
        fun seg(id: String, startFuel: String, endFuel: String, distKm: Long, consumed: String) = ConsumptionSegmentEntity(
            id = id, vehicleId = "v1", tankId = "t1", startFuelId = startFuel, endFuelId = endFuel,
            distanceM = distKm * 1000L, consumedDecimal = consumed, canonicalUnit = "L",
            quality = "MEASURED", algorithmVersion = 1, generatedMs = 1L,
        )

        // 1. Only boundary-crossing 400 km interval (45d ago -> 1d ago) + future fill (+5d)
        val boundaryState = MainUiState(
            activeVehicle = vehicle,
            tanks = listOf(tank),
            costCategories = listOf(cat),
            odoObservations = listOf(
                odo("o1", today.minusDays(45), 1000),
                odo("o2", today.minusDays(1), 1400),
                odo("o3", today.plusDays(5), 1700),
            ),
            fuels = listOf(
                fuel("f1", "o1", today.minusDays(45), "40", "4000"),
                fuel("f2", "o2", today.minusDays(1), "20", "2000"),
                fuel("f3", "o3", today.plusDays(5), "30", "3000"),
            ),
            segments = listOf(
                seg("s1", "f1", "f2", 400, "20"), // 20 km/L crossing 30D boundary
                seg("s2", "f2", "f3", 300, "30"), // 10 km/L future interval
            ),
            costs = listOf(
                CostEntryEntity(
                    id = "c1", vehicleId = "v1", categoryId = "cat-svc", title = "Oil",
                    localDatetime = "${today.minusDays(2)}T10:00", zone = "UTC", timePrecision = "MINUTE",
                    amountDecimal = "1000", currency = "BDT", direction = "EXPENSE", status = "ACTUAL",
                    createdMs = 1L, updatedMs = 1L,
                ),
                CostEntryEntity(
                    id = "c2", vehicleId = "v1", categoryId = "cat-svc", title = "Future Cost",
                    localDatetime = "${today.plusDays(5)}T10:00", zone = "UTC", timePrecision = "MINUTE",
                    amountDecimal = "9999", currency = "BDT", direction = "EXPENSE", status = "ACTUAL",
                    createdMs = 1L, updatedMs = 1L,
                ),
            ),
        )

        val ds30Boundary = buildReportDataset(boundaryState, vehicle, ReportRangePreset.LAST_30D, today)
        assertNull(ds30Boundary.totalDistanceM)
        assertTrue(ds30Boundary.segments.isEmpty())
        assertEquals(1, ds30Boundary.fuels.size)
        assertEquals(1, ds30Boundary.costs.size) // future cost excluded
        val tco30Boundary = ReportBuilder.build(ReportType.COST_OF_OWNERSHIP, ds30Boundary)
        assertEquals("Operating Cost", tco30Boundary.title)
        assertNull(tco30Boundary.tcoSummary?.totalDistanceM)
        val eff30Boundary = ReportBuilder.build(ReportType.FUEL_EFFICIENCY, ds30Boundary)
        assertTrue(ReportBuilder.toPlainText(eff30Boundary).contains("Weighted Overall Economy: Unavailable"))

        val dsAll = buildReportDataset(boundaryState, vehicle, ReportRangePreset.ALL, today)
        assertEquals(700_000L, dsAll.totalDistanceM)
        assertEquals(2, dsAll.segments.size)

        // 2. Add an in-range interval (today - 10d @ 1200 km -> today - 1d @ 1400 km = 200 km / 10 L = 20 km/L)
        // plus fallback distance check when totalDistanceM is null
        val inRangeState = boundaryState.copy(
            odoObservations = boundaryState.odoObservations + odo("o1b", today.minusDays(10), 1200),
            fuels = listOf(
                fuel("f1", "o1", today.minusDays(45), "40", "4000"),
                fuel("f1b", "o1b", today.minusDays(10), "15", "1500"),
                fuel("f2", "o2", today.minusDays(1), "10", "1000"),
                fuel("f3", "o3", today.plusDays(5), "30", "3000"),
            ),
            segments = listOf(
                seg("s0", "f1", "f1b", 200, "15"), // crosses 30D boundary -> excluded
                seg("s1", "f1b", "f2", 200, "10"), // inside 30D -> 20 km/L
                seg("s2", "f2", "f3", 300, "30"),  // future -> excluded
            ),
        )
        val ds30InRange = buildReportDataset(inRangeState, vehicle, ReportRangePreset.LAST_30D, today)
        assertEquals(200_000L, ds30InRange.totalDistanceM)
        assertEquals(1, ds30InRange.segments.size)
        val eff30InRange = ReportBuilder.build(ReportType.FUEL_EFFICIENCY, ds30InRange)
        assertTrue(ReportBuilder.toPlainText(eff30InRange).contains("Weighted Overall Economy: 20 km/L"))

        // Fallback distance (when totalDistanceM is null) must use filteredSegments (200 km, not 700 km)
        val fallbackDoc = ReportBuilder.build(ReportType.COST_OF_OWNERSHIP, ds30InRange.copy(totalDistanceM = null))
        assertEquals(200_000L, fallbackDoc.tcoSummary?.totalDistanceM)
        assertTrue(ReportBuilder.toCsv(fallbackDoc).contains("Operating costs exclude depreciation"))
        val pdfOut = ByteArrayOutputStream()
        PdfReportRenderer.render(fallbackDoc, pdfOut)
        assertEquals("%PDF-", pdfOut.toByteArray().decodeToString(0, 5))
    }
}
