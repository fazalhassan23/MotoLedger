package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.PreferencesRepository
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.FuelioImportEngine
import com.personal.vehicleledger.importexport.ImportMode
import com.personal.vehicleledger.importexport.ImportPreview
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.personal.vehicleledger.importexport.ReconciliationReport
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.QuantityUnit
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowStatus
import com.pvl.domain.importer.ImportQuestion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.math.BigDecimal

/** Commits exports of other apps. Headers follow published exports; the rows are invented. */
@RunWith(RobolectricTestRunner::class)
class OtherAppImportTest {
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var importer: FuelioImportEngine
    private lateinit var backup: NativeBackupEngine

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = VehicleLedgerDatabase.create(context, inMemory = true)
        val media = MediaStoreManager(context)
        val repo = LedgerRepository(db, media) { NOW }
        importer = FuelioImportEngine(context, repo, media) { NOW }
        backup = NativeBackupEngine(context, repo, PreferencesRepository(context), media) { NOW }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun inspect(text: String, options: MappingOptions = MappingOptions(), targets: Map<String, String?> = emptyMap(), name: String = "export.csv"): ImportPreview =
        (importer.inspectBytes(name, text.toByteArray(), "test", options, targets) as DomainResult.Ok).value

    private suspend fun commit(preview: ImportPreview, mode: ImportMode = ImportMode.MERGE, names: Map<String, String> = emptyMap()): ReconciliationReport {
        val result = importer.commit(ApprovedImportPlan(preview, mode, allowUnresolved = true, newVehicleNames = names), backup)
        assertTrue("Expected Ok, got $result", result is DomainResult.Ok)
        return (result as DomainResult.Ok).value
    }

    private suspend fun vehicle(name: String): VehicleEntity = db.vehicleDao().getAll().single { it.name == name }

    private fun ImportPreview.statuses(kind: String) = classifiedOutcomes.filter { it.outcome.targetKind == kind }.map { it.effectiveStatus }

    private val fuelly = """
        car_name,model,l/100km,odometer,km,litres,price,fuelup_date,missed_fuelup,partial_fuelup,brand
        My SX4,Suzuki SX4,8.0,10500,500,40,1.5,2024-01-13,0,0,Shell
        My SX4,Suzuki SX4,,10000,,30,1.4,2024-01-03,0,0,
    """.trimIndent()

    private val drivvo = """
        ##Refuelling
        "Odometer (km)","Date","Fuel","Price / L","Total cost","Volume","Filled tank completely","Second fuel","Price / L","Total cost","Volume","Filled tank completely" 2,"Notes"
        "10500","2025-03-20 17:40:12","Gasoline","130","1300","10","Yes","CNG","43","86","2","Yes",""

        ##Expense
        "Odometer (km)","Date","Total cost","Type of expense","Notes"
        "10600","2025-03-21 09:00:00","15","Parking",""
        "10600","2025-03-21 09:00:00","15","Parking",""
    """.trimIndent()

    private val milesCsv = "Date,Odometer (miles),Litres,Total cost\n2024-04-13,100,10,1300\n"

    @Test
    fun `fuelly import computes consumption and importing again adds nothing`() = runBlocking {
        val report = commit(inspect(fuelly))
        assertEquals("Fuelly", report.sourceApp)
        assertEquals(2, report.fuelCount)
        val v = vehicle("My SX4")
        val segment = db.fuelDao().getSegments(v.id).single()
        assertEquals(500_000L, segment.distanceM)
        assertEquals("Shell", db.fuelDao().getByVehicle(v.id).single { it.localDatetime.startsWith("2024-01-13") }.stationLabel)

        val again = inspect(fuelly)
        assertEquals(v.id, again.vehicleChoices.single().matchedVehicleId)
        assertTrue(again.statuses("FUEL").all { it == RowStatus.DUPLICATE })
        assertEquals(0, commit(again).fuelCount)
        assertEquals(2, db.fuelDao().getAll().size)
        assertEquals(1, db.vehicleDao().getAll().size)
    }

    @Test
    fun `a file without a vehicle name asks where to go once the garage has vehicles`() = runBlocking {
        val first = inspect(drivvo)
        assertFalse(first.vehicleChoices.single().needsChoice)
        commit(first, names = mapOf(first.vehicleChoices.single().fileMember to "Red bike"))
        val red = vehicle("Red bike")
        assertEquals(setOf("PETROL", "CNG"), db.vehicleDao().getTanks(red.id).map { it.fuelFamily }.toSet())
        assertEquals(2, db.costDao().getByVehicle(red.id).size)

        val second = inspect(drivvo)
        val member = second.vehicleChoices.single().fileMember
        assertTrue(second.vehicleChoices.single().needsChoice)

        val same = inspect(drivvo, targets = mapOf(member to red.id))
        assertTrue((same.statuses("FUEL") + same.statuses("COST")).all { it == RowStatus.DUPLICATE })

        val other = inspect(drivvo, targets = mapOf(member to null))
        assertEquals(2, commit(other, names = mapOf(member to "Blue bike")).fuelCount)
        assertEquals(2, db.fuelDao().getByVehicle(red.id).size)
        assertEquals(2, db.fuelDao().getByVehicle(vehicle("Blue bike").id).size)
    }

    @Test
    fun `open questions block the import until answered`() = runBlocking {
        val csv = "Date,Odometer,Quantity,Total cost\n2024-04-13,100,10,1300\n"
        val open = inspect(csv)
        assertEquals(setOf(ImportQuestion.DISTANCE_UNIT, ImportQuestion.VOLUME_UNIT), open.openQuestions)
        assertTrue(importer.commit(ApprovedImportPlan(open), backup) is DomainResult.Err)
        assertTrue(db.vehicleDao().getAll().isEmpty())

        val answered = inspect(csv, MappingOptions(distanceUnitOverride = DistanceUnit.MI, quantityUnitOverride = QuantityUnit.US_GAL))
        assertTrue(answered.openQuestions.isEmpty())
        commit(answered)
        val fuel = db.fuelDao().getAll().single()
        assertEquals("L", fuel.quantityUnit)
        assertEquals(0, BigDecimal("37.85411784").compareTo(BigDecimal(fuel.quantityDecimal)))
        assertEquals(160_934L, db.odometerDao().getValidObservations(fuel.vehicleId).single().rawM)
    }

    @Test
    fun `records already in the vehicle from another app are not added twice`() = runBlocking {
        commit(inspect(fuelly))
        val v = vehicle("My SX4")
        val sheet = "Date,Odometer (km),Litres,Total cost\n2024-01-03,10000,30,42\n2024-02-01,11000,35,50\n"
        val member = inspect(sheet).vehicleChoices.single().fileMember
        val preview = inspect(sheet, targets = mapOf(member to v.id))
        assertEquals(listOf(RowStatus.DUPLICATE, RowStatus.READY), preview.statuses("FUEL"))
        assertEquals(1, commit(preview).fuelCount)
        assertEquals(3, db.fuelDao().getByVehicle(v.id).size)
    }

    @Test
    fun `new fuel kind adds a tank to an existing vehicle`() = runBlocking {
        commit(inspect(fuelly))
        val v = vehicle("My SX4")
        val before = db.vehicleDao().getTanks(v.id).size
        val member = inspect(drivvo).vehicleChoices.single().fileMember
        commit(inspect(drivvo, targets = mapOf(member to v.id)))
        assertEquals(before + 1, db.vehicleDao().getTanks(v.id).size)
        val gas = db.fuelDao().getByVehicle(v.id).single { it.fuelType == "CNG" }
        assertEquals("CNG", db.vehicleDao().getTanks(v.id).single { it.id == gas.tankId }.fuelFamily)
    }

    @Test
    fun `cost odometers in miles stay miles in a kilometre vehicle`() = runBlocking {
        commit(inspect(fuelly))
        val v = vehicle("My SX4")
        val drivvoMiles = drivvo.replace("Odometer (km)", "Odometer (mi)")
        val member = inspect(drivvoMiles).vehicleChoices.single().fileMember
        commit(inspect(drivvoMiles, targets = mapOf(member to v.id)))
        val odometers = db.odometerDao().getValidObservations(v.id).associateBy { it.id }
        db.costDao().getByVehicle(v.id).forEach {
            assertEquals(DistanceUnit.MI.toMetres(BigDecimal(10600)), odometers.getValue(it.odoId!!).rawM)
        }
    }

    @Test
    fun `importing again after deleting the vehicle brings its records back`() = runBlocking {
        commit(inspect(fuelly))
        db.vehicleDao().deleteById(vehicle("My SX4").id)
        assertTrue(db.fuelDao().getAll().isEmpty())
        val preview = inspect(fuelly)
        assertTrue(preview.statuses("FUEL").all { it == RowStatus.READY })
        assertEquals(2, commit(preview).fuelCount)
        assertEquals(2, db.fuelDao().getByVehicle(vehicle("My SX4").id).size)
        assertTrue(inspect(fuelly).statuses("FUEL").all { it == RowStatus.DUPLICATE })
    }

    @Test
    fun `replacing the garage keeps rows that were imported before`() = runBlocking {
        val candidates = listOf(File("spec/fixtures/synthetic-fuelio.csv"), File("../spec/fixtures/synthetic-fuelio.csv"))
        val fuelio = candidates.first { it.exists() }.readText()
        commit(inspect(fuelio))
        val before = db.fuelDao().getAll().size
        assertTrue(before > 0)
        commit(inspect(milesCsv, targets = mapOf(inspect(milesCsv).vehicleChoices.single().fileMember to null)))
        assertEquals(2, db.vehicleDao().getAll().size)

        assertEquals(before, commit(inspect(fuelio), ImportMode.REPLACE).fuelCount)
        assertEquals(before, db.fuelDao().getAll().size)
        assertEquals(1, db.vehicleDao().getAll().size)
    }

    @Test
    fun `purchase price goes to the vehicle and trips are imported`() = runBlocking {
        commit(
            inspect(
                """
                ROAD TRIP CSV ",."
                Version,Language
                1500,en


                FUEL RECORDS
                Odometer (km),Trip Distance,Date,Fill Amount,Fill Units,Price per Unit,Total Price,Partial Fill,ID
                337,,"2023-2-3 18:39",17.7,L,3.8,67.26,,1


                ROAD TRIPS
                Name,Start Date,Start Odometer (km),End Date,End Odometer,Note,Distance,ID,Type
                "Coast","2023-4-10 16:59",2615,"2023-4-15 16:59",4362,,1747,1,Report


                VEHICLE
                Name,Odometer,Units,Notes,Tank Capacity,Tank Units,Home Currency
                "Coupe","km","L/100km","",60,L,EUR


                VALUATIONS
                Type,Date,Odometer,Price,Notes,Flags
                Purchase,"2023-1-30",10,35000,,0
                """.trimIndent()
            )
        )
        val v = vehicle("Coupe")
        assertEquals("EUR", v.currency)
        assertEquals(0, BigDecimal(35000).compareTo(BigDecimal(v.purchasePriceDecimal)))
        assertEquals("2023-01-30", v.purchaseDate)
        assertTrue(db.costDao().getByVehicle(v.id).isEmpty())
        assertEquals(1_747_000L, db.tripDao().getAll().single().distanceM)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
