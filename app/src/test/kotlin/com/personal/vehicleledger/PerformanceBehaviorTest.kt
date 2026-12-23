package com.personal.vehicleledger

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.data.db.ConsumptionSegmentEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** Shortcuts taken for speed must give the same records as doing the whole job. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PerformanceBehaviorTest {
    private lateinit var app: VehicleLedgerApp
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
        runBlocking { container.prefs.resetToDefaults() }
    }

    @After
    fun tearDown() = container.db.close()

    @Test
    fun `intervals match a full rebuild after every kind of change`() = runBlocking {
        val random = Random(11)
        val vehicle = newVehicle("Bike")
        // Even positions leave room to add a fill in between.
        val saved = sortedMapOf<Int, String>()
        repeat(60) { step ->
            val action = random.nextInt(10)
            if (saved.size < 6 || action < 5) {
                val at = if (action == 0 && saved.size > 3) (1..saved.lastKey()).first { it !in saved } else (saved.keys.lastOrNull() ?: 0) + 2
                saved[at] = saveFill(vehicle, at, random)
            } else if (action < 8) {
                val at = saved.keys.random(random)
                saveFill(vehicle, at, random, id = saved[at])
            } else {
                val at = saved.keys.random(random)
                container.repo.deleteFuelEntry(saved.remove(at)!!)
            }
            val quick = container.db.fuelDao().getSegments(vehicle).map(::withoutIdentity)
            container.db.fuelDao().deleteSegments(container.db.fuelDao().getSegments(vehicle))
            container.repo.rebuildConsumptionSegments(vehicle)
            val full = container.db.fuelDao().getSegments(vehicle).map(::withoutIdentity)
            assertEquals("step $step", full, quick)
        }
    }

    @Test
    fun `adding the newest fill leaves the earlier intervals untouched`() = runBlocking {
        val vehicle = newVehicle("Bike")
        for (i in 1..8) saveFill(vehicle, i, Random(i), kind = FillKind.FULL)
        val before = container.db.fuelDao().getSegments(vehicle)
        saveFill(vehicle, 9, Random(9), kind = FillKind.FULL)
        val after = container.db.fuelDao().getSegments(vehicle)
        assertEquals(before, after.dropLast(1))
        assertEquals(before.last().endFuelId, after.last().startFuelId)
    }

    @Test
    fun `a changed setting keeps the records, and switching vehicles never mixes them`() {
        val (bike, car) = runBlocking {
            val bike = newVehicle("Bike")
            val car = newVehicle("Car")
            for (i in 1..5) saveFill(bike, i, Random(i))
            for (i in 1..3) saveFill(car, i, Random(i))
            container.prefs.setActiveVehicle(bike)
            bike to car
        }
        val vm = MainViewModel(app)
        val seen = CopyOnWriteArrayList<MainUiState>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { vm.uiState.collect(seen::add) }

        val loaded = await(vm) { it.activeVehicle?.id == bike && it.fuels.size == 5 }
        assertEquals(loaded.odoObservations.maxOf { it.logicalM }, loaded.latestOdoM)

        runBlocking { container.prefs.update { it.copy(privacyMode = true) } }
        val hidden = await(vm) { it.prefs.privacyMode }
        assertSame(loaded.fuels, hidden.fuels)
        assertSame(loaded.segments, hidden.segments)

        runBlocking { container.prefs.setActiveVehicle(car) }
        await(vm) { it.activeVehicle?.id == car && it.fuels.size == 3 }

        runBlocking { container.repo.deleteVehicleAndCleanupMedia(car); container.repo.deleteVehicleAndCleanupMedia(bike) }
        val empty = await(vm) { it.activeVehicle == null && !it.isLoading }
        assertTrue(empty.fuels.isEmpty() && empty.vehicles.isEmpty())

        for (state in seen) assertTrue(state.fuels.all { it.vehicleId == state.activeVehicle?.id })
        scope.cancel()
    }

    private fun await(vm: MainViewModel, condition: (MainUiState) -> Boolean): MainUiState {
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            vm.uiState.value.takeIf(condition)?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("The screen state never got there: ${vm.uiState.value.activeVehicle?.name}, ${vm.uiState.value.fuels.size} fills")
    }

    private fun withoutIdentity(s: ConsumptionSegmentEntity) = s.copy(id = "", generatedMs = 0)

    private suspend fun newVehicle(name: String) =
        (container.repo.createVehicleWithDefaultTank(name) as DomainResult.Ok).value

    private suspend fun saveFill(vehicle: String, position: Int, random: Random, id: String? = null, kind: FillKind? = null): String {
        val result = container.repo.saveFuelEntry(
            SaveFuelCommand(
                id = id,
                vehicleId = vehicle,
                tankId = container.db.vehicleDao().getTanks(vehicle).first().id,
                localDateTime = LocalDateTime.of(2026, 1, 1, 9, 0).plusDays(position.toLong()),
                zone = "Asia/Dhaka",
                odoRaw = BigDecimal(1_000 + position * 100),
                odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("${3 + random.nextInt(3)}.${random.nextInt(10, 99)}"),
                quantityUnit = QuantityUnit.L,
                unitPrice = null,
                paid = if (random.nextInt(6) == 0) null else BigDecimal(400 + random.nextInt(200)),
                currency = "BDT",
                fillKind = kind ?: if (random.nextInt(4) == 0) FillKind.PARTIAL else FillKind.FULL,
                missedPrevious = kind == null && random.nextInt(9) == 0,
            ),
        )
        return (result as? DomainResult.Ok)?.value ?: throw AssertionError("Not saved: $result")
    }
}
