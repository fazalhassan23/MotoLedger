package com.personal.vehicleledger

import android.Manifest
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.*
import com.personal.vehicleledger.data.db.*
import com.personal.vehicleledger.tracking.*
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.time.*

@RunWith(RobolectricTestRunner::class)
class RetestRound2Test {
    private lateinit var app: VehicleLedgerApp
    private lateinit var c: AppContainer
    @Before fun setUp() { app = ApplicationProvider.getApplicationContext(); c = AppContainer(app, inMemoryDb = true); app.replaceContainerForTest(c) }
    @After fun tearDown() { c.db.close() }
    private suspend fun veh() = (c.repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
    private suspend fun fuel(v: String, date: LocalDateTime, odo: String) = c.repo.saveFuelEntry(SaveFuelCommand(
        vehicleId = v, tankId = c.db.vehicleDao().getTanks(v).first().id, localDateTime = date, zone = "Asia/Dhaka",
        odoRaw = BigDecimal(odo), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL, quantity = BigDecimal("5"),
        quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"), paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL))
    private fun pump(ms: Long = 1500) { val e = System.nanoTime() + ms * 1_000_000; while (System.nanoTime() < e) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) } }
    private fun tpl(v: String, anchor: String, next: String?, status: String = "ACTIVE") = CostTemplateEntity(id = "t", vehicleId = v, categoryId = "cat_insurance",
        title = "Ins", amountDecimal = "100", currency = "BDT", direction = "EXPENSE", anchorDate = anchor, intervalMonths = 1, nextDate = next, autoPost = 1, status = status, createdMs = 1, updatedMs = 1)
    private suspend fun dates(v: String) = c.db.costDao().getByVehicle(v).mapNotNull { it.occurrenceDate }.sorted()

    @Test fun reminderGetsTargetOnceOdometerIsLogged() = runBlocking {
        val v = veh()
        c.db.reminderDao().upsert(ReminderEntity(id = "r", vehicleId = v, title = "Oil", dueOdoM = 5_000_000, repeatDistanceM = 3_000_000, status = "ACTIVE", createdMs = 1, updatedMs = 1))
        c.repo.completeReminder("r", LocalDate.of(2026, 2, 10), null)
        fuel(v, LocalDateTime.of(2026, 2, 11, 9, 0), "5000")
        assertNotNull("still no due odometer", c.db.reminderDao().getById("r")!!.dueOdoM)
    }
    @Test fun undoFirstCompletionRestoresAnchor() = runBlocking {
        val v = veh()
        c.db.reminderDao().upsert(ReminderEntity(id = "r", vehicleId = v, title = "Oil", dueOdoM = 5_000_000, repeatDistanceM = 3_000_000, anchorDate = "2026-01-01", anchorOdoM = 2_000_000, status = "ACTIVE", createdMs = 1, updatedMs = 1))
        c.repo.completeReminder("r", LocalDate.of(2026, 2, 10), 5_000_000)
        c.repo.undoLastReminderCompletion("r")
        val r = c.db.reminderDao().getById("r")!!
        assertEquals("2026-01-01/2000000", "${r.anchorDate}/${r.anchorOdoM}")
    }
    @Test fun resumeDoesNotPostPausedMonths() = runBlocking {
        val v = veh(); val now = LocalDate.now(); val a = now.minusMonths(6)
        val t = tpl(v, a.toString(), a.plusMonths(1).toString(), "PAUSED"); c.db.costDao().upsertTemplate(t)
        MainViewModel(app).toggleRecurringTemplateStatus(t); pump()
        assertEquals("ACTIVE", c.db.costDao().getTemplateById("t")!!.status)
        c.repo.postDueRecurringCosts(now)
        assertTrue("posted ${dates(v)}", dates(v).size <= 1)
    }
    @Test fun changingIntervalDoesNotPostPast() = runBlocking {
        val v = veh(); val now = LocalDate.now(); val a = now.minusMonths(3).minusDays(1)
        c.db.costDao().upsertTemplate(tpl(v, a.toString(), a.toString())); c.repo.postDueRecurringCosts(now)
        val before = dates(v); val t = c.db.costDao().getTemplateById("t")!!
        MainViewModel(app).updateRecurringTemplate(t, t.categoryId, t.title, BigDecimal(100), Direction.EXPENSE, a, null, 7, true); pump()
        c.repo.postDueRecurringCosts(now)
        assertEquals(before, dates(v))
    }
    @Test fun restoreStopsWhenRecoveryCopyFails() = runBlocking {
        val v = veh(); val out = ByteArrayOutputStream(); c.backupEngine.exportToStream(out, null)
        fuel(v, LocalDateTime.of(2026, 2, 11, 9, 0), "5000")
        File(app.filesDir, "pre_restore_recovery.pvl.zip.tmp").mkdirs() // makes the copy fail to write
        assertTrue(c.backupEngine.savePreRestoreRecoveryCopy() is DomainResult.Err)
        val r = c.backupEngine.restoreFromStream(out.toByteArray().inputStream(), null)
        assertTrue("restore went ahead; fills left=${c.db.fuelDao().getByVehicle(v).size}", r is DomainResult.Err)
    }
    @Test fun restoreKeepsThisPhonesAppLock() = runBlocking {
        veh(); val out = ByteArrayOutputStream(); c.backupEngine.exportToStream(out, null)
        for (locked in listOf(true, false)) {
            c.prefs.update { it.copy(biometricLock = locked) }
            assertTrue(c.backupEngine.restoreFromStream(out.toByteArray().inputStream(), null) is DomainResult.Ok)
            assertEquals(locked, c.prefs.current().biometricLock)
            c.backupEngine.exportToStream(out.also { it.reset() }, null) // the next round restores the opposite setting
        }
    }
    @Test fun wipeRemovesRecoveryCopy() = runBlocking {
        veh(); c.backupEngine.savePreRestoreRecoveryCopy(); assertTrue(c.backupEngine.hasRecoveryCopy())
        MainViewModel(app).wipeAllData(); pump(2500)
        assertTrue(c.db.vehicleDao().getAll().isEmpty())
        assertFalse("copy of all data still on phone", c.backupEngine.hasRecoveryCopy())
    }
    private fun loc(lat: Double, t: Long) = Location(LocationManager.GPS_PROVIDER).apply { latitude = lat; longitude = 90.4; accuracy = 5f; time = 1_700_000_000_000L + t; elapsedRealtimeNanos = 100_000_000_000L + t * 1_000_000 }
    private suspend fun svc(v: String): TripTrackingService {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val s = Robolectric.buildService(TripTrackingService::class.java, TripTrackingService.startIntent(app, v, "MANUAL")).create().startCommand(0, 1).get()
        s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll(); return s
    }
    @Test fun liveStopCountUpdates() = runBlocking {
        val v = veh(); val s = svc(v); var t = 0L; var lat = 23.8
        repeat(10) { s.processLocationSample(loc(lat, t)); lat += 0.0005; t += 5000 }
        repeat(60) { s.processLocationSample(loc(lat + (it % 2) * 0.00001, t)); t += 10000 }
        repeat(10) { s.processLocationSample(loc(lat, t)); lat += 0.0005; t += 5000 }
        val sess = c.db.tripDao().getActiveSession()!!
        val pts = c.db.tripDao().getPoints(sess.tripId!!).filter { it.accepted == 1 }.map { GpsSample(epochMs = it.capturedMs, elapsedMs = it.elapsedNanos!! / 1_000_000, lat = it.latitude, lon = it.longitude, accuracyM = it.accuracyM, speedMps = it.speedMps, altitudeM = it.altitudeM, segment = it.segmentNo) }
        assertEquals(1, TripMath.stats(pts).stops.size)
        assertEquals(1, LiveTripNotification.parseRuntimeState(sess.stateJson)!!.stopsCount)
    }
    @Test fun stopIsCountedWhenThePhoneDoesNotMove() = runBlocking {
        val v = veh(); val s = svc(v); var t = 0L; var lat = 23.8
        repeat(10) { s.processLocationSample(loc(lat, t)); lat += 0.0005; t += 5000 }
        lat -= 0.0005; repeat(40) { s.processLocationSample(loc(lat, t)); t += 5000 } // 200 s in one place
        val whileStopped = LiveTripNotification.parseRuntimeState(c.db.tripDao().getActiveSession()!!.stateJson)!!
        assertEquals("counted before driving on", 1, whileStopped.stopsCount)
        repeat(10) { lat += 0.0005; s.processLocationSample(loc(lat, t)); t += 5000 }
        val sess = c.db.tripDao().getActiveSession()!!
        val live = LiveTripNotification.parseRuntimeState(sess.stateJson)!!
        assertEquals(1, live.stopsCount)
        assertEquals(19 * 55.6, live.distanceM.toDouble(), 2.0)
        assertEquals("only two points for the whole stop", 22, c.db.tripDao().getPoints(sess.tripId!!).size)
        // Another stop, and recording ends before the phone moves again.
        repeat(38) { s.processLocationSample(loc(lat, t)); t += 5000 }
        s.onStartCommand(Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP), 0, 2)
        s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(2, c.db.tripDao().observeStops(sess.tripId!!).first().size)
    }
    @Test fun onlyRecordingsFromBeforeTheAppStartedAreInterrupted() = runBlocking {
        val dao = c.db.tripDao(); svc(veh())
        val session = dao.getActiveSession()!!; val lastSeen = session.lastCheckpointMs!!
        suspend fun statusAfterAppStart(at: Long): String { dao.updateSession(session); dao.markInterruptedSessions(at); return dao.getActiveSession()!!.status }
        assertEquals("RECOVERABLE", statusAfterAppStart(lastSeen + 1))
        assertEquals("started together with the app", "RECORDING", statusAfterAppStart(lastSeen))
        dao.updateSession(session.copy(status = "PAUSED")); dao.markInterruptedSessions(lastSeen + 1)
        assertEquals("PAUSED", dao.getActiveSession()!!.status)
    }
    @Test fun wrongFirstFixDoesNotHoldBackTheTrip() = runBlocking {
        val s = svc(veh())
        s.processLocationSample(loc(37.4, 0)) // a cached fix from far away
        repeat(6) { s.processLocationSample(loc(23.8 + it * 0.0005, 2_000L + it * 5_000)) } // about 55 m apart
        val sess = c.db.tripDao().getActiveSession()!!
        assertEquals(278.0, LiveTripNotification.parseRuntimeState(sess.stateJson)!!.distanceM.toDouble(), 2.0)
        val points = c.db.tripDao().getPoints(sess.tripId!!)
        assertEquals("WRONG_START", points.first().rejectionReason)
        assertEquals(listOf(0, 1, 1, 1, 1, 1, 1), points.map { it.accepted })
    }
    @Test fun stopDuringPointStaysStopped() = runBlocking {
        var ghosts = 0
        val v = veh()
        repeat(25) { i ->
            val s = svc(v); val j = launch(Dispatchers.IO) { repeat(40) { k -> s.processLocationSample(loc(23.8 + k * 0.0005, i * 1_000_000L + k * 5000L)) } }
            delay((5L..40L).random())
            s.onStartCommand(Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP), 0, 2)
            j.join(); s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
            c.db.tripDao().getActiveSession()?.let { ghosts++; c.db.tripDao().updateSession(it.copy(status = "ENDED")) }
        }
        assertEquals("trips still recording after Stop", 0, ghosts)
    }
    @Test fun parser() {
        assertEquals(listOf("125000", null, "1250", "12.5", null), listOf("1,25,000", "12,5", "১,২৫০", "১২.৫", "1e5").map { it.toDecimalOrNull()?.toPlainString() })
    }
}
