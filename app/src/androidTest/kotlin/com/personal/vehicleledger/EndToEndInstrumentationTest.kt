package com.personal.vehicleledger

import android.content.Context
import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.PdfReportRenderer
import com.pvl.domain.*
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.report.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class EndToEndInstrumentationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var app: VehicleLedgerApp

    @Before
    fun cleanSlate() {
        app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as VehicleLedgerApp
        runBlocking {
            app.container.repo.wipeAllData()
            app.container.creds.clearAll()
            app.container.prefs.resetToDefaults()
            // Defaults follow the device's region, so pin them for the amounts and units below.
            app.container.prefs.update {
                it.copy(defaultCurrency = "BDT", defaultDistanceUnit = "KM", defaultQuantityUnit = "L", defaultTimezone = "Asia/Dhaka", localeTag = "en")
            }
        }
        composeRule.waitForIdle()
    }

    private fun clickNode(text: String) {
        composeRule.runOnUiThread {
            val imm = app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(composeRule.activity.window.decorView.windowToken, 0)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(text, substring = false).performScrollTo().performClick()
    }

    @Test
    fun e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard() {
        // Onboarding empty state -> Add your first vehicle
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Add your first vehicle").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Add your first vehicle").performClick()
        composeRule.onNodeWithText("Vehicle name").performTextInput("Dhaka Sedan")
        composeRule.onAllNodesWithText("Add vehicle").onLast().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Dhaka Sedan").fetchSemanticsNodes().isNotEmpty()
        }

        // Saving returns to Home
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("+ Fuel").fetchSemanticsNodes().isNotEmpty()
        }

        // Fill 1: Full 1000 km, 40 L, 100 BDT/L -> 4000 BDT
        composeRule.onNodeWithText("+ Fuel").performClick()
        composeRule.onNodeWithText("Odometer (km)").performTextInput("1000")
        composeRule.onNodeWithText("Amount (L)").performTextInput("40")
        composeRule.onNodeWithText("Price (BDT/L)").performTextInput("100")
        composeRule.onNodeWithText("Save fuel").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("+ Fuel").fetchSemanticsNodes().isNotEmpty()
        }

        // Fill 2: Partial 1200 km, 10 L, 110 BDT/L -> 1100 BDT
        composeRule.onNodeWithText("+ Fuel").performClick()
        composeRule.onNodeWithText("Odometer (km)").performTextInput("1200")
        composeRule.onNodeWithText("Amount (L)").performTextInput("10")
        composeRule.onNodeWithText("Price (BDT/L)").performTextReplacement("110")
        clickNode("Partial")
        composeRule.onNodeWithText("Partial").assertIsSelected()
        composeRule.onNodeWithText("Save fuel").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("+ Fuel").fetchSemanticsNodes().isNotEmpty()
        }

        // Fill 3: Full 1500 km, 30 L, 120 BDT/L -> 3600 BDT
        composeRule.onNodeWithText("+ Fuel").performClick()
        composeRule.onNodeWithText("Odometer (km)").performTextInput("1500")
        composeRule.onNodeWithText("Amount (L)").performTextInput("30")
        composeRule.onNodeWithText("Price (BDT/L)").performTextReplacement("120")
        composeRule.onNodeWithText("Save fuel").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("+ Fuel").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Dashboard displays computed 12.5 km/L and 8700 BDT fuel spend
        composeRule.onAllNodesWithText("12.5").assertCountEquals(2) // Latest + Weighted
        composeRule.onNodeWithText("Fuel: 8,700 BDT").assertIsDisplayed()

        // Attempt lower odometer (1100 km) -> blocked with Is the odometer right? dialog
        composeRule.onNodeWithText("+ Fuel").performClick()
        composeRule.onNodeWithText("Odometer (km)").performTextInput("1100")
        composeRule.onNodeWithText("Amount (L)").performTextInput("15")
        composeRule.onNodeWithText("Save fuel").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Is the odometer right?").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Is the odometer right?").assertIsDisplayed()
        composeRule.onNodeWithText("Go back").performClick()
    }

    @Test
    fun e2e_02_costsAnalyticsCalculatorReportsAndNativeAndroidPdf() {
        val vId = runBlocking {
            (app.container.repo.createVehicleWithDefaultTank("Metro Hatch") as DomainResult.Ok).value.also {
                app.container.prefs.setActiveVehicle(it)
            }
        }
        assertNotNull(vId)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Metro Hatch").fetchSemanticsNodes().isNotEmpty()
        }

        // Add Expense: Engine Oil 1500 BDT
        composeRule.onNodeWithText("+ Cost").performClick()
        composeRule.onNodeWithText("Oil").performClick()
        composeRule.onNodeWithText("Title (optional)").performTextInput("Engine Oil")
        composeRule.onNodeWithText("Amount (BDT)").performTextInput("1500")
        composeRule.onNodeWithText("Save cost").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("+ Cost").fetchSemanticsNodes().isNotEmpty()
        }

        // Add Income: Rebate 200 BDT
        composeRule.onNodeWithText("+ Cost").performClick()
        composeRule.onNodeWithText("Received").performClick()
        composeRule.onNodeWithText("Other").performClick()
        composeRule.onNodeWithText("Title (optional)").performTextInput("Rebate")
        composeRule.onNodeWithText("Amount (BDT)").performTextInput("200")
        composeRule.onNodeWithText("Save income").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("+ Cost").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Home spending summary: Other 1500, Income 200, Net 1300
        composeRule.onNodeWithText("Other: 1,500 BDT").assertIsDisplayed()
        composeRule.onNodeWithText("Income: 200 BDT").assertIsDisplayed()
        composeRule.onNodeWithText("Net: 1,300 BDT").assertIsDisplayed()

        // Open More -> Analytics
        composeRule.onNodeWithText("More").performClick()
        composeRule.onNodeWithText("Analytics & Charts").performClick()
        composeRule.onNodeWithText("Net spend: 1,300 BDT").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // Open Calculator
        composeRule.onNodeWithText("Fuel & Range Calculator").performClick()
        composeRule.onNodeWithText("Distance (km)").performTextInput("300")
        composeRule.onNodeWithText("Fuel economy (km/L)").performTextInput("12.5")
        composeRule.onNodeWithText("Fuel price (BDT/L)").performTextInput("125")
        composeRule.onNodeWithText("Fuel needed: 24 L").assertIsDisplayed()
        composeRule.onNodeWithText("Cost: 3,000 BDT").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // Open Reports & verify Seller redaction
        composeRule.onNodeWithText("Reports (PDF / CSV / Text)").performClick()
        composeRule.onNodeWithText("=== Seller Vehicle Summary ===", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Seller report redacts VIN", substring = true).performScrollTo().assertIsDisplayed()

        // Verify real Android PdfDocument JNI renders valid %PDF- for all 9 report types
        val ds = ReportDataset(
            vehicleName = "Metro Hatch",
            makeModelYear = "Honda Fit 2021",
            vin = "VIN-REDACT-99",
            plate = "DHA-9988",
            insuranceRef = null,
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            economyUnit = EconomyUnit.KM_PER_L,
            dateRangeLabel = "2026",
            generatedOn = LocalDate.of(2026, 12, 5),
            fuels = listOf(ReportFuelItem("2026-01-01", "1000 km", BigDecimal("40"), QuantityUnit.L, BigDecimal("4000"), "BDT", "FULL", "Padma", null)),
            segments = emptyList(),
            costs = listOf(ReportCostItem("2026-01-05", "Engine Oil", "Service", BigDecimal("1500"), "BDT", Direction.EXPENSE, "1200 km", null)),
            trips = listOf(ReportTripItem("2026-01-06", "2026-W01", "Work", 40_000L, 2_400_000L, "Home", "Office", BigDecimal("400"), "BDT", null)),
            fuelRecordsForAnalytics = listOf(FuelRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("4000"), BigDecimal("40"), QuantityUnit.L, BigDecimal("100"))),
            costRecordsForAnalytics = listOf(CostRecord(YearMonth.of(2026, 1), "BDT", BigDecimal("1500"), Direction.EXPENSE, "Service")),
        )
        for (rt in ReportType.entries) {
            val doc = ReportBuilder.build(rt, ds)
            val baos = ByteArrayOutputStream()
            PdfReportRenderer.render(doc, baos)
            val bytes = baos.toByteArray()
            assertEquals("%PDF-", bytes.decodeToString(0, 5))
            assertTrue("Android PdfDocument bytes for $rt must be > 800", bytes.size > 800)
        }
    }

    @Test
    fun e2e_03_fuelioFullZipMigrationEncryptedBackupAndAndroidKeystore() = runBlocking {
        // 1. Real Android Keystore credential storage check
        app.container.creds.put("ors_api_key", "test-ors-secret-token")
        assertEquals("test-ors-secret-token", app.container.creds.get("ors_api_key"))

        // 2. Import synthetic-full.fuelio.zip asset via FuelioImportEngine
        val zipBytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("synthetic-full.fuelio.zip").use { it.readBytes() }
        val inspect = app.container.importEngine.inspectBytes(
            "synthetic-full.fuelio.zip", zipBytes, "e2e-ns", MappingOptions(currency = "BDT", zone = "Asia/Dhaka")
        )
        assertTrue(inspect is DomainResult.Ok)
        val preview = (inspect as DomainResult.Ok).value
        val commit = app.container.importEngine.commit(
            ApprovedImportPlan(preview, allowUnresolved = true), app.container.backupEngine
        )
        assertTrue(commit is DomainResult.Ok)
        val rep = (commit as DomainResult.Ok).value
        assertEquals(1, rep.vehicleCount)
        assertEquals(3, rep.fuelCount)
        assertEquals(2, rep.actualCostCount)
        assertEquals(1, rep.templateCount)
        assertEquals(2, rep.attachmentCount)
        assertEquals(1, rep.gpxTripCount)
        assertEquals(1, rep.unknownMemberCount)
        assertEquals("8700", rep.targetFuelPaid)

        // Verify imported PNG media decodes cleanly on Android BitmapFactory
        val mediaList = app.container.db.mediaDao().getAllMedia().filter { it.mimeType == "image/png" }
        assertEquals(2, mediaList.size)
        for (m in mediaList) {
            val bmp: Bitmap? = app.container.mediaStore.loadBoundedThumbnail(m.relativePath)
            assertNotNull("Expected decoded thumbnail for ${m.relativePath}", bmp)
        }

        // Verify idempotent re-import adds 0 duplicates
        val preview2 = (app.container.importEngine.inspectBytes(
            "synthetic-full.fuelio.zip", zipBytes, "e2e-ns", MappingOptions(currency = "BDT", zone = "Asia/Dhaka")
        ) as DomainResult.Ok).value
        val rep2 = (app.container.importEngine.commit(ApprovedImportPlan(preview2, allowUnresolved = true)) as DomainResult.Ok).value
        assertEquals(0, rep2.fuelCount)
        assertEquals(0, rep2.actualCostCount)

        // 3. Export encrypted .pvl.zip backup, wipe DB, verify wrong password fails, restore with right password
        val out = ByteArrayOutputStream()
        val exp = app.container.backupEngine.exportToStream(out, password = "StrongE2EPassword!")
        assertTrue(exp is DomainResult.Ok)
        val backupBytes = out.toByteArray()
        // Verify credential secret is NOT present inside backup bytes
        assertFalse(backupBytes.decodeToString().contains("test-ors-secret-token"))

        app.container.repo.wipeAllData()
        assertEquals(0, app.container.db.vehicleDao().getAll().size)

        val badRestore = app.container.backupEngine.restoreFromStream(ByteArrayInputStream(backupBytes), "wrong-pw")
        assertTrue(badRestore is DomainResult.Err)
        assertEquals(0, app.container.db.vehicleDao().getAll().size)

        val goodRestore = app.container.backupEngine.restoreFromStream(ByteArrayInputStream(backupBytes), "StrongE2EPassword!")
        assertTrue(goodRestore is DomainResult.Ok)
        assertEquals(1, app.container.db.vehicleDao().getAll().size)
        assertEquals(3, app.container.db.fuelDao().getAll().size)
        assertEquals(2, app.container.db.costDao().getAll().size)
        assertEquals(1, app.container.db.tripDao().getAll().size)
    }

    @Test
    fun e2e_04_manualTripOdometerProposalExploreStationsAndBengaliLocale() {
        runBlocking {
            val vId = (app.container.repo.createVehicleWithDefaultTank("Tripper") as DomainResult.Ok).value
            app.container.prefs.setActiveVehicle(vId)
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Tripper").fetchSemanticsNodes().isNotEmpty()
        }

        // Trips tab -> Manual Trip
        composeRule.onNodeWithText("Trips").performClick()
        composeRule.onNodeWithText("Manual Trip").performClick()
        composeRule.onNodeWithText("Distance (km)").performTextInput("42")
        composeRule.onNodeWithText("From (optional)").performTextInput("Gulshan")
        composeRule.onNodeWithText("To (optional)").performTextInput("Uttara")
        composeRule.onNodeWithText("Save trip").performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Gulshan → Uttara").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Gulshan → Uttara").performClick()
        composeRule.onNodeWithText("Propose & Apply Odometer Update (+42 km)").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Odometer observation recorded from this trip.").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Back").performClick()

        // Explore -> Add Local Station
        composeRule.onNodeWithText("Explore").performClick()
        composeRule.onAllNodesWithText("+ Local Station").onFirst().performClick()
        composeRule.onNodeWithText("Station name").performTextInput("Meghna Pump")
        composeRule.onNodeWithText("Petrol price (BDT/L)").performTextInput("125")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Meghna Pump").fetchSemanticsNodes().isNotEmpty()
        }

        // More -> Settings -> Capability Matrix + Bengali Locale
        composeRule.onNodeWithText("More").performClick()
        composeRule.onNodeWithText("Settings & Help").performClick()
        composeRule.onNodeWithText("Advanced", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithText("Service status").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("বাংলা").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // Verify bottom navigation updates to Bengali strings (হোম, লগ, ট্রিপ)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("হোম").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("লগ").assertIsDisplayed()
        composeRule.onNodeWithText("ট্রিপ").assertIsDisplayed()
    }

    @Test
    fun e2e_05_tcoInteractiveDashboardAndDatePresets() {
        runBlocking {
            val vId = (app.container.repo.createVehicleWithDefaultTank("TCO Cruiser") as DomainResult.Ok).value
            val tank = app.container.db.vehicleDao().getTanks(vId).single()
            val today = LocalDate.now()
            for ((daysAgo, odometer) in listOf(45L to 1000, 1L to 1400)) {
                val saved = app.container.repo.saveFuelEntry(
                    SaveFuelCommand(
                        vehicleId = vId, tankId = tank.id, localDateTime = today.minusDays(daysAgo).atTime(12, 0),
                        zone = "UTC", odoRaw = odometer.toBigDecimal(), odoUnit = DistanceUnit.KM,
                        fuelType = FuelFamily.valueOf(tank.fuelFamily), quantity = BigDecimal("20"),
                        quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("100"), paid = BigDecimal("2000"),
                        currency = "BDT", fillKind = FillKind.FULL,
                    )
                )
                assertTrue(saved is DomainResult.Ok)
            }
            app.container.prefs.setActiveVehicle(vId)
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("TCO Cruiser").fetchSemanticsNodes().isNotEmpty()
        }

        // Add a cost record so TCO has positive spend
        composeRule.onNodeWithText("+ Cost").performClick()
        composeRule.onNodeWithText("Insurance").performClick()
        composeRule.onNodeWithText("Title (optional)").performTextInput("Annual Insurance")
        composeRule.onNodeWithText("Amount (BDT)").performTextInput("6000")
        composeRule.onNodeWithText("Save cost").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("+ Cost").fetchSemanticsNodes().isNotEmpty()
        }

        // Open More -> Reports -> Operating Cost
        composeRule.onNodeWithText("More").performClick()
        composeRule.onNodeWithText("Reports (PDF / CSV / Text)").performClick()
        composeRule.onNodeWithText("Operating Cost").performClick()

        // Verify interactive TCO charts, unit economics, and date-range presets render
        composeRule.onNodeWithText("Cost Breakdown").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Monthly Spend (Stacked)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Unit Economics").performScrollTo().assertIsDisplayed()

        // Switch date-range presets and ensure dashboard remains stable
        composeRule.onNodeWithText("YTD").performScrollTo().performClick()
        composeRule.onNodeWithText("30D").performScrollTo().performClick()
        // Only the closing fill lies in 30D, so the interval cannot supply a distance.
        composeRule.onNode(hasText("Unavailable") and hasAnySibling(hasText("Distance"))).assertExists()
        composeRule.onNodeWithText("All").performScrollTo().performClick()
        composeRule.onNodeWithText("400 km", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cost Breakdown").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Gross Costs", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("=== Operating Cost ===", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Operating costs exclude depreciation.", substring = true).performScrollTo().assertIsDisplayed()

        // Add an in-range closing fill (today, 1525 km, 10 L -> 125 km @ 12.5 km/L) and a future-dated fill (+5d, 1825 km)
        runBlocking {
            val vId = app.container.db.vehicleDao().getAll().single().id
            val tank = app.container.db.vehicleDao().getTanks(vId).single()
            val today = LocalDate.now()
            for ((daysOffset, odometer) in listOf(0L to 1525, 5L to 1825)) {
                val saved = app.container.repo.saveFuelEntry(
                    SaveFuelCommand(
                        vehicleId = vId, tankId = tank.id, localDateTime = today.plusDays(daysOffset).atTime(12, 0),
                        zone = "UTC", odoRaw = odometer.toBigDecimal(), odoUnit = DistanceUnit.KM,
                        fuelType = FuelFamily.valueOf(tank.fuelFamily), quantity = BigDecimal("10"),
                        quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("100"), paid = BigDecimal("1000"),
                        currency = "BDT", fillKind = FillKind.FULL,
                    )
                )
                assertTrue(saved is DomainResult.Ok)
            }
        }
        composeRule.onNodeWithText("30D").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("125 km", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("125 km", substring = false).performScrollTo().assertIsDisplayed()

        // Fuel Efficiency Report uses the same 30D filtered segment (125 km / 10 L = 12.5 km/L)
        composeRule.onNodeWithText("Fuel Efficiency Report").performScrollTo().performClick()
        composeRule.onNodeWithText("Weighted Overall Economy: 12.5 km/L", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun e2e_06_garageHomeLayoutAndHeroPhoto() {
        val vId = runBlocking {
            val id = (app.container.repo.createVehicleWithDefaultTank(
                name = "TVS NTorq 125",
                make = "TVS",
                model = "NTorq 125 Race Edition",
            ) as DomainResult.Ok).value
            app.container.prefs.setActiveVehicle(id)
            // Create a valid 1x1 PNG hero photo
            val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            app.container.repo.replaceVehicleHeroPhoto(id, baos.toByteArray(), "image/png", "ntorq.png")
            id
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("TVS NTorq 125").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch Home layout to Garage in Settings -> Appearance & Defaults
        composeRule.onNodeWithText("More").performClick()
        composeRule.onNodeWithText("Settings & Help").performClick()
        composeRule.onNodeWithText("Garage").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Home").performClick()

        // Verify Garage Home hero, reminder, and primary actions render
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Change vehicle photo").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("TVS NTorq 125").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Add fuel").assertIsDisplayed()
        composeRule.onNodeWithText("Add cost").assertIsDisplayed()
        composeRule.onAllNodesWithText("Trips", substring = false).assertCountEquals(2)
        composeRule.onNodeWithText("This month:", substring = true).assertIsDisplayed()

        // Remove hero photo -> falls back cleanly without crashing
        runBlocking { app.container.repo.removeVehicleHeroPhoto(vId) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Change vehicle photo").assertIsDisplayed()

        // Seed 1 fuel entry on TVS NTorq 125 and create a second vehicle (Honda Fit)
        runBlocking {
            val tank = app.container.db.vehicleDao().getTanks(vId).single()
            val saved = app.container.repo.saveFuelEntry(
                SaveFuelCommand(
                    vehicleId = vId,
                    tankId = tank.id,
                    localDateTime = LocalDate.now().atTime(10, 0),
                    zone = "Asia/Dhaka",
                    odoRaw = BigDecimal("5200"),
                    odoUnit = DistanceUnit.KM,
                    fuelType = FuelFamily.PETROL,
                    quantity = BigDecimal("4"),
                    quantityUnit = QuantityUnit.L,
                    unitPrice = BigDecimal("130"),
                    paid = BigDecimal("520"),
                    currency = "BDT",
                    fillKind = FillKind.FULL,
                )
            )
            assertTrue(saved is DomainResult.Ok)
            app.container.repo.createVehicleWithDefaultTank(name = "Honda Fit", make = "Honda", model = "Fit")
        }
        composeRule.waitForIdle()

        // Switch to Honda Fit via VehicleSwitcherBar on Garage Home
        composeRule.onNodeWithTag("vehicle_switcher").performClick()
        composeRule.onNodeWithText("Honda Fit (BDT)").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Honda Fit").fetchSemanticsNodes().size >= 2
        }

        // Navigate to Logs -> verify Honda Fit has 0 fills, switch right inside Logs to TVS NTorq 125 -> 1 fill
        composeRule.onNodeWithText("Logs").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Fuel (0)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("vehicle_switcher").performClick()
        composeRule.onNodeWithText("TVS NTorq 125 (BDT)").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Fuel (1)").fetchSemanticsNodes().isNotEmpty()
        }

        // Navigate to Trips -> switch vehicles right inside Trips
        composeRule.onNodeWithText("Trips").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("TVS NTorq 125").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("vehicle_switcher").performClick()
        composeRule.onNodeWithText("Honda Fit (BDT)").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Honda Fit").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
