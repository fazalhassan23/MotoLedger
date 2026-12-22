# Retest of `fix/audit-2026-12`, round 2 fixes

Retested commit: `52a3e51`. Of the 40 audit items, 32 need no further code and 8 are only partly fixed: A5, B2, C2, C9, D2, D5, D7, D8.

All 121 tests pass on that commit (62 domain, 59 app), lint has 0 errors, and the debug APK builds. The 9 extra tests in the appendix were then added: 1 passes and 8 fail. Each failure is a real problem below.

## Rules

- Work on `fix/audit-2026-12`. One commit per item. Do not merge, release, or change the version.
- Add the appendix tests first and see 8 fail. Do not weaken, skip or delete any test.
- Keep all existing tests passing.

## Fix these first: data and privacy

### R1. "Wipe all data" leaves a full copy of the data on the phone (B2)
`wipeAllData()` never deletes `pre_restore_recovery.pvl.zip` (or its `.tmp`). The file is unencrypted and the Revert button can bring everything back.
- **Fix:** delete both files in the wipe. Say in the wipe dialog that the recovery copy is removed too.
- **Test:** `wipeRemovesRecoveryCopy`

### R2. Restore goes ahead when the safety copy could not be saved (B2)
`NativeBackupEngine.restoreFromStream` ignores the result of `savePreRestoreRecoveryCopy()`. For example, with full storage the user loses current data with no way back.
- **Fix:** stop and return the error if the copy fails, before changing anything.
- **Also:** if moving photos or restoring preferences fails after the database commit, do not say "Restore aborted cleanly". Say that records were replaced, what failed, and that the recovery copy is available.
- **Test:** `restoreStopsWhenRecoveryCopyFails`

### R3. Resuming or editing a recurring cost posts old costs (D2)
- Resume after a pause posts every month that was paused. The test posted 6 costs.
- Changing the interval restarts from the first date. Changing a 3-month-old monthly cost to weekly added 12 past costs.
- **Fix:** on resume, move `nextDate` to the first scheduled date on or after today. On an interval change, do not post dates before today. If the user deliberately sets a past start date on an edit, ask before posting past costs. A brand new schedule may still catch up.
- **Tests:** `resumeDoesNotPostPausedMonths`, `changingIntervalDoesNotPostPast`

### R4. A trip can return to "recording" after Stop (C9)
`processLocationSample` holds `sampleMutex`, but start, pause, resume and stop do not. A GPS point still being saved can write the old RECORDING session back over ENDED or PAUSED. This existed before the audit fixes. The test sends points far faster than a real phone, so real cases should be rare, but the ghost trip then blocks the next one.
- **Fix:** run start, pause, resume, stop and discard under the same lock. Do not nest the lock, because a Kotlin `Mutex` is not reentrant. Re-read the session inside it.
- **Test:** `stopDuringPointStaysStopped`

## Then fix these

### R5. A distance reminder never becomes due again (A5)
If a repeating distance reminder is completed with no odometer known, `dueOdoM` stays empty. The card asks for a reading, but logging one does not set the next target.
- **Fix:** when the next valid reading is saved (fuel, cost, trip or manual), set `anchorOdoM` to it and `dueOdoM` to it plus `repeatDistanceM`. Do this only for active reminders with a repeat distance and no `dueOdoM`. With a reading of 5,000 km and a 3,000 km repeat, the target is 8,000 km.
- **Test:** `reminderGetsTargetOnceOdometerIsLogged`

### R6. Undoing the first completion loses the starting point (A5)
Undo sets `anchorDate` and `anchorOdoM` from the previous completion, which does not exist for the first one, so both become empty and the progress bar is wrong.
- **Fix:** store the previous anchor on the completion, or keep it another safe way. If this changes the database, add a proper migration with a migration test, and keep old backups restoring.
- **Test:** `undoFirstCompletionRestoresAnchor`

### R7. The live stop count stays at 0 (C9, new problem)
The new per-point code no longer updates `stopsCount`, so the live tracker and notification show 0 stops. The saved trip is correct. This worked before the fixes.
- **Fix:** update it incrementally, without recalculating the whole trip for each point.
- **Test:** `liveStopCountUpdates`

### R8. Bluetooth timer and manual pause (C2, from reading the code)
- `ACTION_PAUSE` does not cancel `btDisconnectJob`, so a trip the user paused by hand can be ended when the timer runs out. Cancel it.
- On Android 14 or later, reconnecting while PAUSED only shows a prompt and does not cancel the timer. Cancel it there too.
- Add a test for both.

### R9. Form input still lost on rotation (D5, from reading the code)
In `LogsAndForms.kt` these still use plain `remember`: entry date and time, fill kind, fuel type, cost direction, the attached receipt, the open reset and jump confirmations, and the discard dialog. Use `rememberSaveable`. Remove `state.tanks.size` from the key of `selectedTankId`, because it resets the choice when tanks load. Add a test using `StateRestorationTester` if possible.

### R10. Purchase date is still typed, and a bad date is not reported (D7, from reading the code)
In `MoreScreens.kt` the add and edit vehicle dialogs (near lines 311 and 390) use a plain text field. Use `DatePickerField` and show an error on Save for an invalid date. Depreciation for a limited period now depends on this date.

### R11. A route plan with empty coordinates is saved as 0, 0 (D8, from reading the code)
`ExploreScreen.kt` saves `?: 0.0` for all four fields. An offline plan loaded later then shows a point in the ocean. Save no coordinates when they are empty, and leave the fields empty on load.

### Small one
- E4: the README feature list still says the importer takes GPX. Say it reads GPX files inside a Fuelio backup.

## Also explain
Your report says emulator test `e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard` failed before the fixes too. Run it on `ce94e04` and on the new commit, and put both outputs in the report. If the test is wrong, correct it without weakening what it checks.

## When finished
Run `./gradlew :core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Add a "Round 2" table for R1 to R11 to `docs/AUDIT_FIX_REPORT.md` with the commit, test and real output. Push the branch.

## Phone checks still needed
Nothing here was run on a phone.
1. Bluetooth: connect with the app closed, a short drop, and a real disconnect.
2. GPS: a real trip with a stop, a pause, and a phone restart during the trip.
3. Rotate the phone in the fuel and cost forms with a photo attached.
4. App lock: recent apps view, screenshots, and a phone with no screen lock.
5. Notification permission on Android 13 or later.
6. Automatic local backup to a chosen folder, including after access to the folder is removed.

## Appendix: tests

Save as `app/src/test/kotlin/com/personal/vehicleledger/RetestRound2Test.kt`.

```kotlin
package com.personal.vehicleledger

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.*
import com.personal.vehicleledger.data.db.*
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.personal.vehicleledger.tracking.*
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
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
        val v = veh(); val out = java.io.ByteArrayOutputStream(); c.backupEngine.exportToStream(out, null)
        fuel(v, LocalDateTime.of(2026, 2, 11, 9, 0), "5000")
        File(app.filesDir, "pre_restore_recovery.pvl.zip.tmp").mkdirs() // makes the copy fail to write
        assertTrue(c.backupEngine.savePreRestoreRecoveryCopy() is DomainResult.Err)
        val r = c.backupEngine.restoreFromStream(out.toByteArray().inputStream(), null)
        assertTrue("restore went ahead; fills left=${c.db.fuelDao().getByVehicle(v).size}", r is DomainResult.Err)
    }
    @Test fun wipeRemovesRecoveryCopy() = runBlocking {
        veh(); c.backupEngine.savePreRestoreRecoveryCopy(); assertTrue(c.backupEngine.hasRecoveryCopy())
        MainViewModel(app).wipeAllData(); pump(2500)
        assertTrue(c.db.vehicleDao().getAll().isEmpty())
        assertFalse("copy of all data still on phone", c.backupEngine.hasRecoveryCopy())
    }
    private fun loc(lat: Double, t: Long) = Location(LocationManager.GPS_PROVIDER).apply { latitude = lat; longitude = 90.4; accuracy = 5f; time = 1_700_000_000_000L + t; elapsedRealtimeNanos = 100_000_000_000L + t * 1_000_000 }
    private suspend fun svc(v: String): TripTrackingService {
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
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
    @Test fun stopDuringPointStaysStopped() = runBlocking {
        var ghosts = 0
        val v = veh()
        repeat(25) { i ->
            val s = svc(v); val j = launch(Dispatchers.IO) { repeat(40) { k -> s.processLocationSample(loc(23.8 + k * 0.0005, i * 1_000_000L + k * 5000L)) } }
            delay((5L..40L).random())
            s.onStartCommand(android.content.Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP), 0, 2)
            j.join(); s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
            c.db.tripDao().getActiveSession()?.let { ghosts++; c.db.tripDao().updateSession(it.copy(status = "ENDED")) }
        }
        assertEquals("trips still recording after Stop", 0, ghosts)
    }
    @Test fun parser() {
        assertEquals(listOf("125000", null, "1250", "12.5", null), listOf("1,25,000", "12,5", "১,২৫০", "১২.৫", "1e5").map { it.toDecimalOrNull()?.toPlainString() })
    }
}
```
