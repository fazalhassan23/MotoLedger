package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.importexport.PdfReportRenderer
import com.personal.vehicleledger.providers.CloudBackupManager
import com.personal.vehicleledger.providers.OpenMeteoWeatherProvider
import com.personal.vehicleledger.providers.OpenRouteServiceProvider
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.StationProviderManager
import com.pvl.domain.*
import com.pvl.domain.report.*
import org.junit.Assert.assertEquals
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
}
