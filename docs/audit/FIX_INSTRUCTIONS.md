# MotoLedger: audit fixes for Antigravity

Fix the problems below, prove each fix with a test, and write a results file so the work can be re-checked independently.

- **Repository:** `fazalhassan23/motoledger`
- **Start from:** `claude/project-thread-cnqvx9`. Its app code is identical to `refactor/architecture-cleanup` at `307715b`, which is newer than `main` (v1.1.0). It only adds this file and the report.
- **Background:** [SHORTCOMINGS_REPORT.md](SHORTCOMINGS_REPORT.md)
- **Work on:** a new branch, `fix/audit-2026-12`
- **Audit date:** 22 December 2026

If the app code has moved past `307715b`, first check whether each item still applies. Line numbers are for `307715b`, so search for the function name if they have shifted.

## Rules

1. Read `AGENTS.md` first and follow it. In particular: `BigDecimal` for money and fuel, metres for distance, unknown values stay null, no destructive migration, and multi-table changes inside `db.withTransaction`.
2. Start by adding the test file in the appendix. All 11 tests compile and fail at `307715b`. They must pass at the end.
3. Do not delete, skip or weaken any test, including the appendix tests, to get a pass. If you think a test is wrong, leave it failing and explain why in the results file.
4. Add your own test for each fix that the appendix does not cover, where the logic can be tested without a phone.
5. Make one commit per item, with the item ID in the message, such as `A1: advance recurring costs correctly`.
6. Avoid database schema changes. If one is unavoidable, add an explicit migration and a migration test.
7. Do not add features that are not listed, refactor unrelated code, change the application ID, or touch signing keys.
8. Do not merge, push to `main`, tag, publish a release or change repository settings. Stop at a pushed branch.
9. Items marked **check first** come from reading the code. Confirm the problem before changing anything. If it is not real, record "Not reproduced" with your evidence.
10. Never claim a phone test you did not run.

Paths are shortened: `app/…` means `app/src/main/kotlin/com/personal/vehicleledger/…`, and `domain/…` means `core/domain/src/main/kotlin/com/pvl/domain/…`.

## Phase A: wrong numbers and lost entries

Finish this phase before starting the next.

### A1. Recurring costs stop after two postings (reproduced)

- **Where:** `app/data/LedgerRepository.kt:550` `postTemplateOccurrence`, `saveCostEntry` at 462, `app/tracking/Workers.kt:111` `RecurringCostWorker`
- **Cause:** the next date is always `Recurrence.occurrence(anchor, …, 1)`, so it never moves past the first repeat.
- **Fix:**
  - Set the next date to the first occurrence after the one just posted, always calculated from the anchor (31 Jan, 28 Feb, 31 Mar, 30 Apr).
  - If an occurrence already exists, still move the next date forward. This repairs schedules that are already stuck.
  - Let the worker post every missed occurrence in one run, with a sensible limit.
  - When a posted cost is edited, keep its `templateId` and `occurrenceDate`.
- **Done when:** a monthly cost posts every month, a stuck schedule recovers, and editing or deleting a posted cost never makes the worker post it again.

### A2. Depreciation is charged in full to any period (reproduced)

- **Where:** `domain/TcoEngine.kt:154`, `app/ui/more/MoreScreens.kt` `buildReportDataset` (about 1208 to 1320)
- **Fix:**
  - Spread depreciation evenly over the days from purchase to the valuation date, and charge only the days inside the report period. Treat the resale value as today's value.
  - When the period covers the whole ownership, return the exact full amount. The existing `TcoEngineTest` depends on this.
  - For a limited period with no purchase date, leave depreciation out and say why in the report.
  - For "All", end the period today, not at the end of the last month with data.
- **Done when:** 30D, 90D, YTD and 1Y show proportional depreciation, and All shows the full amount.

### A3. Wrong odometer readings are accepted (reproduced)

- **Where:** `saveCostEntry` at `LedgerRepository.kt:462`; compare `saveFuelEntry` at 250 and `Odometer.check`
- **Fix:**
  - Apply the same earlier/later reading check to costs that fuel entries already use. Use the correct odometer segment for a backdated entry. The service form must follow the same path.
  - Offer the reset confirmation for a lower reading on a cost, as the fuel form does.
  - For both fuel and costs, ask for confirmation when a reading jumps implausibly far from the previous one. Choose and document a simple rule. Never block a confirmed value.
- **Done when:** a cost of 500 km after 1,000 km is refused, a backdated cost above a later reading is refused, and typing 11,000 after 1,000 the next day asks first.

### A4. Applying an older trip counts its distance twice (reproduced)

- **Where:** `LedgerRepository.kt:701` `approveTripOdometerProposal`, `app/ui/MainViewModel.kt:604` `deleteTrip`
- **Fix:**
  - Base the new reading on the last reading before the trip, not the latest one overall. If the result conflicts with a later reading, refuse with a clear message.
  - When a trip is deleted, also remove the odometer reading it created, in one transaction.
- **Done when:** a 5 March trip cannot raise a 10 March odometer reading, and deleting a trip leaves no reading behind.

### A5. Reminder completion uses the wrong odometer (reproduced in the data layer)

- **Where:** `domain/Odometer.kt:95` `Reminders.next`, `LedgerRepository.kt:584`, `MainViewModel.kt:428` and `436`, `app/ui/more/MoreScreens.kt:783` and `916`
- **Cause:** the screens silently use the last logged odometer, which can be old. If none was ever logged, a distance-only repeat is marked COMPLETED for good.
- **Fix:**
  - Let the user enter the completion date and odometer, prefilled but editable.
  - If the odometer is unknown, keep a repeating distance reminder active and tell the user a reading is needed.
  - For a date and distance reminder, do not keep the old distance target after completion.
  - Undo must also restore the previous anchor. Ask whether to remove the linked cost.
- **Done when:** repeating reminders never end by accident, and a service done last week can be recorded with its real date.

### A6. A receipt on a backdated fill goes to the newest fill

- **Where:** `LedgerRepository.kt:388`, where `saveFuelEntry` returns `"saved"`, and `MainViewModel.kt:341`
- **Fix:** return the real entry ID and attach the receipt to it. Remove the "newest fill" lookup.
- **Done when:** a receipt added to a backdated fill appears on that fill.

### A7. Confirming an odometer reset drops fields

- **Where:** `app/ui/logs/LogsAndForms.kt:790`
- **Fix:** build the save command once and reuse it for both paths, changing only the reset fields.
- **Done when:** discount, excluded distance, tank levels, station, city, weather and notes are all kept after a confirmed reset.

### A8. Bad numbers are accepted or silently dropped (negative costs reproduced)

- **Where:** `saveCostEntry`, `saveFuelEntry`, and the `toDecimalOrNull()` calls on form text in `LogsAndForms.kt` and `MoreScreens.kt`
- **Fix:**
  - Refuse negative amounts, prices, discounts and paid values.
  - Use one shared number parser that accepts Bengali digits and clear thousands separators such as `1,250` and `1,25,000`. Refuse unclear input such as `12,5` with a field error.
  - If an optional field has text that cannot be read, show an error. Never save it as empty.
- **Done when:** no typed value disappears without a message.

### A9. Moving a fill to another tank leaves old economy results (reproduced)

- **Where:** the end of `saveFuelEntry`, about `LedgerRepository.kt:385`
- **Fix:** rebuild both the old and the new tank when the tank changes.

### A10. Fuel price errors (check first)

- **Where:** `LogsAndForms.kt:425` `fuelUnitPricePrefill`, price resolution at 524, level fields at 489
- **Fix:**
  - Price is stored per canonical unit (litre). Convert it to the display unit when filling the form, so saving an unchanged gallon fill twice does not change the price.
  - When the user types quantity and total, recalculate a prefilled price instead of keeping an old one.
  - When editing a partial-level fill, load the saved before and after levels.
  - Correcting the tank capacity must not wrongly invalidate nearby intervals.

### A11. Reports mix or hide data (check first)

- **Where:** `buildReportDataset`, `domain/report/ReportBuilder.kt`, `domain/Analytics.kt`
- **Fix:**
  - Report each tank or fuel separately. Never add litres to cubic metres, kilograms or kWh.
  - State how many rows were left out because of another currency.
  - Use one definition of cost per km in Analytics and Reports, or label the two clearly.
  - Show dates, not internal IDs, in the Fuel Efficiency report.
  - Leave parking, tolls, tax and income out of Maintenance History.
  - Label draft costs in the log.

## Phase B: backup and restore

### B1. A failed restore deletes current photos (reproduced)

- **Where:** `app/importexport/NativeBackupEngine.kt`, `applyRestore`
- **Cause:** photos are written straight to their final place, and the error path deletes them even if they were already there.
- **Fix:** write to a temporary place, commit the database, then move the files. On failure, remove only the temporary files.

### B2. Restore has no confirmation and a weak fallback

- **Where:** `app/ui/more/BackupAndSettingsScreens.kt:305` and `528`; `applySnapshotQuietly` in `NativeBackupEngine.kt:294`
- **Fix:**
  - Before local and cloud restores, show the backup date and record counts, warn that everything is replaced, and ask for confirmation.
  - Save a recovery copy to private storage before restoring, and offer a way to go back to it.
  - A failed transaction already rolls back. Remove the partial fallback, or make it restore every table.
- **Done when:** nothing changes until the user confirms, and any failure leaves every table and photo as it was.

### B3. Automatic backup hides failures

- **Where:** `app/tracking/Workers.kt:128` and `144`
- **Fix:**
  - Check every result, including the cloud upload. Retry temporary failures, and report permanent ones.
  - Show the last successful backup and the last error in the Backup screen.
  - Keep a limited number of files, using the existing `cloudRetentionCount`, with an equivalent for local files. Delete only files this app created, and only after a new backup succeeds.
  - Require a network connection for cloud backup.
  - Say clearly that automatic backups are not encrypted, for cloud as well as local.

### B4. Bluetooth pairings are missing from backups (check first)

- **Fix:** include `bluetooth_binding`. Older backups without it must still restore.

## Phase C: trips and GPS

These need a real phone to confirm. Fix and unit test what you can, then list the phone tests still needed.

1. **C1. Bluetooth auto-start on Android 14 and later.** `BluetoothTripReceiver.kt:55` starts a location service from the background. [Android does not allow this without a visible activity or a listed exemption](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), and the error is thrown inside the service, where the receiver's fallback cannot catch it. Show a notification that the user taps to start or resume. Do not request background location. Also catch the failure in `TripTrackingService.onStartCommand` so the app cannot crash.
2. **C2. Short Bluetooth drops.** Use the saved `graceSeconds` before ending or pausing a trip. Cancel the ending if the device reconnects.
3. **C3. Resuming after a phone restart.** New points are rejected as `OUT_OF_ORDER` (`domain/Trips.kt:84`) because the clock restarts. Compare times only within the same segment, and start a new segment on resume.
4. **C4. Approximate location.** Ask for precise location, or explain why recording cannot start. Also warn if location services are off.
5. **C5. Delete Trip.** Add a confirmation (`app/ui/trips/TripsScreens.kt:657`).
6. **C6. Overnight work hours.** Allow 22:00 to 06:00 (`MainViewModel.kt:686`). Test it across midnight.
7. **C7. Units.** Calculate rates per mile for mile users, and show mph on their trip details.
8. **C8. Online map.** Do not load OpenStreetMap tiles until the user agrees. Keep the offline trail as the default.
9. **C9. Long trips.** Do not recalculate the whole trip for each point, and process points one at a time.

## Phase D: everyday controls

1. **D1.** Edit and delete reminders. Undo must also work for a completed one-off reminder.
2. **D2.** Edit, pause, resume and delete recurring costs. Allow a choice of category, income or expense, and an interval in days or months. Deleting a schedule must keep past costs.
3. **D3.** Edit and delete fuel stations, and update their prices for any fuel type. Past fills must keep their station name.
4. **D4.** Rank the cheapest station by the selected vehicle's fuel and unit, not always petrol (`app/ui/explore/ExploreScreen.kt:102`).
5. **D5.** Keep form input when the phone rotates. There is no `rememberSaveable` in the app today. Add an unsaved changes warning to the cost form.
6. **D6.** Ask for notification permission when the user creates a reminder on Android 13 or later. Show a warning if it is denied.
7. **D7.** Use the date picker wherever a date is typed. Never ignore an invalid date.
8. **D8.** Do not assume Dhaka when the location is unknown (`ExploreScreen.kt:76`, `MainViewModel.kt:639`). Ask for a place or say the location is unavailable. Do not use today's location for the weather on an old fill.
9. **D9.** Connect the price feed setting to `fetchConfiguredPriceFeed`, or hide the setting. It must not say READY while doing nothing.
10. **D10.** Confirm before "Reset Prefs" (`BackupAndSettingsScreens.kt:869`), and explain that it turns off automatic backup.
11. **D11.** Start maintenance presets on the vehicle's own type.
12. **D12.** Replace raw words such as `VIRTUAL` and `RECORDING` with plain labels.

## Phase E: privacy and upkeep

1. **E1.** Hide app content from recent apps and screenshots while the app lock is turned on (`MainActivity.kt`).
2. **E2.** If the app lock is on but the phone has no screen lock, tell the user. Do not open silently.
3. **E3.** Add a GitHub Actions workflow that runs the tests, lint and debug build on pull requests. It must not need secrets.
4. **E4.** Correct outdated documents, including the database version in `AGENTS.md`, old app names and the GPX import claim in `README.md`.

## Do not start these

They need a decision from the owner:

- Moving to Android level 36, which [Google Play now requires](https://developer.android.com/google/play/requirements/target-sdk) but direct APK installs do not
- Changing Google sign-in for cloud backup
- Full Bengali translation
- New features such as budgets, sync, multi-vehicle totals or custom reports
- Changing the version number or releasing

## Final checks

Run these and keep the real output:

```bash
./gradlew :core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The starting point was 59 calculation tests and 33 app tests passing, with 0 lint errors and 22 warnings.

## Results file

Create `docs/AUDIT_FIX_REPORT.md` on the branch with:

1. The branch name and final commit.
2. One row per item, A1 to E4:

| ID | Status | Commit | Files changed | Test that proves it | Notes |
| --- | --- | --- | --- | --- | --- |

   Use only these statuses: **Fixed**, **Partly fixed**, **Not reproduced**, **Not done**. Give a reason for everything except Fixed.
3. The exact test, lint and build results.
4. Phone tests still needed, with steps.
5. Any behaviour change the owner should know about.

If you run out of time, stop at the end of a phase. A finished Phase A is better than five half-finished phases.

## Appendix: tests to add first

Save as `app/src/test/kotlin/com/personal/vehicleledger/AuditRegressionTest.kt`.

```kotlin
package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.*
import com.personal.vehicleledger.data.db.*
import com.pvl.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/** Each test asserts the CORRECT behaviour, so all of them fail before the fixes and must pass after. */
@RunWith(RobolectricTestRunner::class)
class AuditRegressionTest {
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var repo: LedgerRepository
    @Before fun setUp() {
        val c = ApplicationProvider.getApplicationContext<Context>()
        db = VehicleLedgerDatabase.create(c, inMemory = true)
        repo = LedgerRepository(db, MediaStoreManager(c)) { 1_700_000_000_000L }
    }
    @After fun tearDown() = db.close()
    private suspend fun veh() = (repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
    private suspend fun fuel(v: String, tank: String, day: Int, odo: String, id: String? = null) = repo.saveFuelEntry(SaveFuelCommand(
        id = id, vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, day, 9, 0), zone = "Asia/Dhaka",
        odoRaw = BigDecimal(odo), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL, quantity = BigDecimal("5"),
        quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"), paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL))
    private suspend fun cost(v: String, day: Int, odo: String?, amount: String = "500") = repo.saveCostEntry(SaveCostCommand(
        vehicleId = v, categoryId = "cat_service", title = "Oil", localDateTime = LocalDateTime.of(2026, 3, day, 12, 0),
        zone = "Asia/Dhaka", odoRaw = odo?.let { BigDecimal(it) }, amount = BigDecimal(amount), currency = "BDT"))

    private suspend fun template(v: String) = CostTemplateEntity(id = "t", vehicleId = v, categoryId = "cat_insurance", title = "Insurance",
        amountDecimal = "100", currency = "BDT", direction = "EXPENSE", anchorDate = "2026-01-31", intervalMonths = 1,
        nextDate = "2026-01-31", autoPost = 1, status = "ACTIVE", createdMs = 1, updatedMs = 1).also { db.costDao().upsertTemplate(it) }
    private fun count(table: String) = db.openHelper.readableDatabase.query("select count(*) from $table").use { it.moveToFirst(); it.getInt(0) }

    // A1
    @Test fun a1_recurringCostKeepsPosting() = runBlocking {
        template(veh())
        val posted = (1..4).map {
            val t = db.costDao().getAllTemplates().first()
            val date = t.nextDate!!
            assertNotNull("nothing posted for $date", repo.postTemplateOccurrence(t, LocalDate.parse(date)))
            date
        }
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"), posted)
    }

    // A1
    @Test fun a1_editingPostedCostKeepsItsRecurringLink() = runBlocking {
        val v = veh(); val t = template(v)
        val id = repo.postTemplateOccurrence(t, LocalDate.of(2026, 1, 31))!!
        repo.saveCostEntry(SaveCostCommand(id = id, vehicleId = v, categoryId = "cat_insurance", title = "Edited",
            localDateTime = LocalDateTime.of(2026, 1, 31, 9, 0), zone = "Asia/Dhaka", amount = BigDecimal("120"), currency = "BDT"))
        assertEquals(1, db.costDao().countTemplateOccurrence("t", "2026-01-31"))
    }

    // A2: 100,000 lost over 731 days of ownership is about 4,100 for a 30-day period.
    @Test fun a2_depreciationIsProratedToThePeriod() {
        val s = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L,
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 30),
            TcoCapitalProfile(purchasePrice = BigDecimal("300000"), purchaseDate = LocalDate.of(2024, 3, 30), currentResaleValue = BigDecimal("200000")))
        assertTrue("depreciation=${s.depreciation}", s.depreciation!! > BigDecimal("4000") && s.depreciation!! < BigDecimal("4200"))
    }

    // A3
    @Test fun a3_costOdometerLowerThanPreviousIsRejected() = runBlocking {
        val v = veh(); fuel(v, db.vehicleDao().getTanks(v).first().id, 1, "1000")
        assertTrue(cost(v, 5, "500") is DomainResult.Err)
    }

    // A3
    @Test fun a3_backdatedCostOdometerAboveLaterReadingIsRejected() = runBlocking {
        val v = veh(); val tank = db.vehicleDao().getTanks(v).first().id
        fuel(v, tank, 1, "1000"); fuel(v, tank, 9, "1200")
        assertTrue(cost(v, 5, "11000") is DomainResult.Err)
    }

    // A4
    @Test fun a4_olderTripIsNotCountedTwice() = runBlocking {
        val v = veh(); val tank = db.vehicleDao().getTanks(v).first().id
        fuel(v, tank, 1, "1000"); fuel(v, tank, 10, "1100")
        db.tripDao().upsert(TripEntity(id = "tr", vehicleId = v, source = "GPS", status = "SAVED", startLocal = "2026-03-05T09:00:00",
            endLocal = "2026-03-05T10:00:00", zone = "Asia/Dhaka", distanceM = 50_000, createdMs = 1, updatedMs = 1))
        val r = repo.approveTripOdometerProposal("tr")
        assertFalse("odometer now $r", r is DomainResult.Ok && r.value > 1_100_000L)
    }

    // A5: repository level. The screen passes the latest odometer, so users hit this only with no odometer logged.
    @Test fun a5_repeatingDistanceReminderIsNotEndedByAnUnknownOdometer() = runBlocking {
        val v = veh()
        db.reminderDao().upsert(ReminderEntity(id = "r", vehicleId = v, title = "Oil", dueOdoM = 5_000_000, repeatDistanceM = 3_000_000,
            status = "ACTIVE", createdMs = 1, updatedMs = 1))
        repo.completeReminder("r", LocalDate.of(2026, 2, 10), null)
        assertEquals("ACTIVE", db.reminderDao().getById("r")!!.status)
    }

    // A6
    @Test fun a6_saveFuelReturnsTheRealId() = runBlocking {
        val v = veh()
        val id = (fuel(v, db.vehicleDao().getTanks(v).first().id, 1, "1000") as DomainResult.Ok).value
        assertNotNull("returned '$id'", db.fuelDao().getById(id))
    }

    // A8
    @Test fun a8_negativeCostIsRejected() = runBlocking {
        assertTrue(cost(veh(), 1, null, "-500") is DomainResult.Err)
    }

    // A9
    @Test fun a9_movingAFillRebuildsBothTanks() = runBlocking {
        val v = veh(); val t1 = db.vehicleDao().getTanks(v).first()
        val t2 = t1.copy(id = "tank2", slot = 2); db.vehicleDao().upsertTanks(listOf(t2))
        fuel(v, t1.id, 1, "1000"); fuel(v, t1.id, 5, "1200"); fuel(v, t1.id, 9, "1400")
        val mid = db.fuelDao().getByVehicle(v).first { it.localDatetime.startsWith("2026-03-05") }.id
        fuel(v, "tank2", 5, "1200", mid)
        fun segs() = db.openHelper.readableDatabase.query("select tank_id,start_fuel_id,end_fuel_id from consumption_segment").use { c ->
            buildList { while (c.moveToNext()) add("" + (c.getString(0) == "tank2") + ":" + (c.getString(1) == mid) + ":" + (c.getString(2) == mid)) } }
        val stale = segs(); repo.rebuildConsumptionSegments(v); val fresh = segs()
        assertEquals(fresh, stale)
    }

    // B1
    @Test fun b1_failedRestoreKeepsLivePhotos() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>(); val ms = MediaStoreManager(c)
        val eng = com.personal.vehicleledger.importexport.NativeBackupEngine(c, repo, PreferencesRepository(c), ms) { 1_700_000_000_000L }
        val v = veh()
        repo.attachMediaBytesToVehicle(v, ByteArray(500) { it.toByte() }, "image/jpeg", "a.jpg", "PHOTO", null)
        val path = db.openHelper.readableDatabase.query("select relative_path from media").use { it.moveToFirst(); it.getString(0) }
        val out = java.io.ByteArrayOutputStream(); eng.exportToStream(out, null)
        val ok = (com.pvl.domain.backup.NativeArchiveCodec.read(out.toByteArray().inputStream(), null) as DomainResult.Ok).value
        val bad = ok.copy(files = ok.files + ("data/tanks.jsonl" to String(ok.files["data/tanks.jsonl"]!!).replace(v, "missing-vehicle").toByteArray()))
        assertTrue(ms.resolveFile(path).exists())
        assertTrue(eng.applyRestore(bad) is DomainResult.Err)
        assertTrue("photo was deleted", ms.resolveFile(path).exists())
        assertEquals(1, count("media"))
    }
}
```
