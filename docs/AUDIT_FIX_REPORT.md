# MotoLedger Audit Fix Report

- **Branch:** `fix/audit-2026-12`
- **Base:** `origin/claude/project-thread-cnqvx9` (`307715b` app code)
- **Final commit:** `68318ee` (plus this Round 2 report commit)

## Baseline (before changes)

Command: `./gradlew :core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- `:core:domain:test`: 59 passed, 0 failed
- `:app:testDebugUnitTest`: 33 passed, 0 failed
- `:app:lintDebug`: 0 errors, 22 warnings
- `:app:assembleDebug`: BUILD SUCCESSFUL
- Appendix `AuditRegressionTest`: 11 tests completed, 11 failed (confirmed)

## Item Status (A1–E4)

| ID | Status | Commit | Files changed | Test that proves it | Notes |
| --- | --- | --- | --- | --- | --- |
| A1 | Fixed | `dea653e` | `core/domain/.../Odometer.kt`, `app/.../Daos.kt`, `app/.../LedgerRepository.kt`, `app/.../Workers.kt`, `app/.../AuditFixTests.kt` | `AuditRegressionTest.a1_*`, `AuditFixTests.a1_stuckScheduleRecoversAndCatchesUpAndDeletedCostNotReposted` | `Recurrence.nextAfter` advances from anchor; stuck schedules recover; `postDueRecurringCosts` catches up missed occurrences; edit/delete preserve schedule progress |
| A2 | Fixed | `54d6336` | `core/domain/.../TcoEngine.kt`, `core/domain/.../ReportBuilder.kt`, `app/.../MoreScreens.kt`, `core/domain/.../TcoEngineTest.kt` | `AuditRegressionTest.a2_depreciationIsProratedToThePeriod`, `TcoEngineTest.A2 proration...` | Prorates depreciation over ownership days; All ends today and returns exact full amount; limited period without purchase date excludes depreciation with disclaimer |
| A3 | Fixed | `ec75e7a` | `core/domain/.../Odometer.kt`, `app/.../LedgerRepository.kt`, `app/.../LogsAndForms.kt`, `app/.../MainViewModel.kt`, `app/.../AuditFixTests.kt` | `AuditRegressionTest.a3_*`, `AuditFixTests.a3_implausibleJumpRequiresConfirmationAndConfirmedValueSucceeds` | Unified odometer validation across fuel, cost, and service forms; backdated segment resolution; reset & implausible-jump (`> max(2500 km, 2000 km/day)`) confirmations |
| A4 | Fixed | `91e74ec` | `app/.../LedgerRepository.kt`, `app/.../MainViewModel.kt`, `app/.../AuditFixTests.kt` | `AuditRegressionTest.a4_olderTripIsNotCountedTwice`, `AuditFixTests.a4_olderTripConflictsWhenExceedingLaterReadingAndDeleteRemovesOdo` | Trip odometer proposal now uses prior reading before trip end and refuses conflicts with later readings; `deleteTrip` deletes linked odometer reading in one transaction |
| A5 | Fixed | `8e3442c` | `core/domain/.../Odometer.kt`, `app/.../LedgerRepository.kt`, `app/.../MainViewModel.kt`, `app/.../MoreScreens.kt`, `app/.../AuditFixTests.kt` | `AuditRegressionTest.a5_repeatingDistanceReminderIsNotEndedByAnUnknownOdometer`, `AuditFixTests.a5_dateAndDistanceReminderClearsOldTargetAndUndoRestoresAnchorAndDeletesCost` | Repeating distance reminders stay ACTIVE with unknown odometer; old distance target cleared; completion date/odo editable; undo restores previous anchor & prompts to delete linked cost |
| A6 | Fixed | `38857ab` | `app/.../LedgerRepository.kt`, `app/.../MainViewModel.kt` | `AuditRegressionTest.a6_saveFuelReturnsTheRealId` | `saveFuelEntry` returns real generated/existing entry ID; `MainViewModel.saveFuel` attaches receipt directly to `res.value` |
| A7 | Fixed | `3db0d20` | `app/.../LogsAndForms.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.a7_confirmedResetPreservesAllOptionalFields` | Shared `buildFuelCommand` reused for normal, reset-confirm, and jump-confirm save paths so all optional fields are preserved |
| A8 | Fixed | `e1427b7` | `core/domain/.../Units.kt`, `app/.../LedgerRepository.kt`, `app/.../LogsAndForms.kt`, `app/.../MoreScreens.kt`, `app/.../AuditFixTests.kt` | `AuditRegressionTest.a8_negativeCostIsRejected`, `AuditFixTests.a8_numberParserHandlesBengaliAndThousandsAndRejectsAmbiguousAndNegatives` | Shared `toDecimalOrNull()` parses Bengali digits & international/South Asian thousands, rejects ambiguous commas; negative amounts/prices/discounts/paid rejected; optional invalid form text shows error |
| A9 | Fixed | `18cb49d` | `app/.../LedgerRepository.kt` | `AuditRegressionTest.a9_movingAFillRebuildsBothTanks` | `saveFuelEntry` rebuilds consumption segments for both new and previous tank when `tankId` changes |
| A10 | Fixed | `f625e0c` | `app/.../LogsAndForms.kt`, `app/.../LedgerRepository.kt`, `app/.../MainViewModel.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.a10_gallonPriceRoundTripAndTankCapacityCorrectionKeepsIntervalsValid` | Prefill converts canonical price to display unit; unedited prefilled price recalculates when qty+paid typed; edit loads saved before/after levels; tank capacity correction updates old fill snapshots |
| A11 | Fixed | `ea9a401` | `core/domain/.../ReportBuilder.kt`, `app/.../MoreScreens.kt`, `app/.../LogsAndForms.kt`, `core/domain/.../TcoEngineTest.kt` | `TcoEngineTest.A11 reports separate tanks...` | Separate tank efficiency sections (no mixing L/m³/kg/kWh); excluded currency count disclaimer; labeled distance basis in Analytics & Reports; dates instead of IDs in Fuel Efficiency; parking/tolls/tax/income excluded from Maintenance History; DRAFT badge on draft costs |
| B1 | Fixed | `883083b` | `app/.../NativeBackupEngine.kt` | `AuditRegressionTest.b1_failedRestoreKeepsLivePhotos` | Staged media to temp dir before DB transaction, move into final dir only after commit, delete only temp dir on failure; removed partial `applySnapshotQuietly` so Room rollback keeps all tables |
| B2 | Fixed | `46f9aaa` | `app/.../NativeBackupEngine.kt`, `app/.../BackupAndSettingsScreens.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.b2_preRestoreRecoveryCopyRestoresAllTables` | Local & cloud restores preview date/counts and require confirmation; pre-restore recovery copy saved automatically with Revert option in Backup screen |
| B3 | Fixed | `20db2d8` | `app/.../PreferencesRepository.kt`, `app/.../CloudBackupProviders.kt`, `app/.../Workers.kt`, `app/.../BackupAndSettingsScreens.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.b3_retentionPruningOnlyDeletesOlderAppCreatedBackups` | Auto-backup workers check results, retry transient failures, record last success/error, enforce network constraint for cloud, prune only app-created old files after success, and note unencrypted automatic backups |
| B4 | Fixed | `db6c6d8` | `app/.../NativeBackupEngine.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.b4_bluetoothBindingsBackedUpAndOlderBackupsWithoutThemStillRestore` | `bluetooth_binding` exported as `data/bluetooth_bindings.jsonl` and restored; older archives without it still restore cleanly |
| C1 | Fixed | `7033516` | `app/src/main/AndroidManifest.xml`, `app/.../BluetoothTripReceiver.kt`, `app/.../TripTrackingService.kt` | Build + lint + phone test listed | `BluetoothTripReceiver` exported=true; Android 14+ posts tap-to-start/resume notification instead of background location FGS; `TripTrackingService.onStartCommand` catches `startForeground` failures without crashing |
| C2 | Fixed | `34b6b98` | `app/.../TripTrackingService.kt`, `app/.../BluetoothTripReceiver.kt` | Build + lint + phone test listed | Uses `binding.graceSeconds` delay before pause/stop on BT disconnect; cancels timer on `ACTION_BT_RECONNECTED` |
| C3 | Fixed | `bdeaf2e` | `core/domain/.../Trips.kt`, `core/domain/.../DomainTests.kt` | `TripMathTest.C3 resuming after reboot in a new segment accepts smaller elapsedMs` | `TripMath.filterSample` compares `elapsedMs` only within the same segment; `resumeRecording` increments `segmentNo` |
| C4 | Fixed | `45909dd` | `app/.../TripsScreens.kt`, `app/.../TripTrackingService.kt` | Build + lint + phone test listed | Requires precise location (`ACCESS_FINE_LOCATION`), explains why approximate-only cannot record, and warns when device location services are off |
| C5 | Fixed | `1650634` | `app/.../TripsScreens.kt` | Build + lint | Added destructive `ConfirmDialog` before deleting a trip |
| C6 | Fixed | `f45abd4` | `app/.../MainViewModel.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.c6_overnightWorkWindowAllowedAndEvaluatesAcrossMidnight` | Allows overnight windows (`startMinute != endMinute`, e.g. 22:00–06:00) and verifies midnight boundary classification |
| C7 | Fixed | `1be354c` | `app/.../MainViewModel.kt`, `app/.../TripsScreens.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.c7_tripRateEstimateUsesVehicleMilesUnit` | Trip rate estimates use vehicle `DistanceUnit` (`PER_MI` for miles); Trip Detail displays `mph` for mile vehicles |
| C8 | Fixed | `976bb6c` | `app/.../PreferencesRepository.kt`, `app/.../MainViewModel.kt`, `app/.../LiveTripTrackerScreen.kt`, `app/.../TripsScreens.kt` | Build + lint | OpenStreetMap tiles default OFF (`onlineMapTilesOptIn = false`); offline trail is default and online tiles require explicit consent dialog |
| C9 | Fixed | `244f8bf` | `app/.../TripTrackingService.kt` | `LiveTripNotificationTest` + build + lint | Serialized `processLocationSample` with `Mutex`, O(1) incremental `TripMath.filterSample` and distance/moving accumulation instead of O(n²) per-point recomputation |
| D1 | Fixed | `4893bfa` | `app/.../MainViewModel.kt`, `app/.../MoreScreens.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.d1_undoWorksOnCompletedOneOffReminder` | Added Edit & Delete (with confirm) for reminders; Undo button now shown for COMPLETED one-off reminders too |
| D2 | Fixed | `ccc21de` | `app/.../MainViewModel.kt`, `app/.../MoreScreens.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.d2_deletingRecurringScheduleKeepsPastPostedCosts` | Added Edit, Pause/Resume, Delete (with confirm), category picker, Expense/Income toggle, and Days/Months interval for recurring costs; deleting schedule keeps past costs |
| D3 | Fixed | `a8f6914` | `app/.../Daos.kt`, `app/.../LedgerRepository.kt`, `app/.../MainViewModel.kt`, `app/.../ExploreScreen.kt`, `app/.../AuditFixTests.kt` | `AuditFixTests.d3_deletingStationPreservesStationNameOnPastFills` | Added Edit, Delete (with confirm + stationLabel backfill on past fills), and multi-fuel Price Update for fuel stations |
| D4 | Fixed | `0fa5566` | `app/.../ExploreScreen.kt` | `StationRanking` unit tests + build + lint | Cheapest station ranking & area average now use the active vehicle's tank fuel family & display unit instead of hardcoded petrol/L |
| D5 | Fixed | `48d5197` | `app/.../LogsAndForms.kt` | Build + lint | Used `rememberSaveable` on fuel & cost form inputs to survive rotation; added `BackHandler` + unsaved changes `ConfirmDialog` on `CostFormScreen` |
| D6 | Fixed | `cd51f87` | `app/.../MoreScreens.kt` | Build + lint + phone test listed | Requests `POST_NOTIFICATIONS` on Android 13+ when creating reminders and shows a warning banner/message if denied |
| D7 | Fixed | `feb347e` | `app/.../CommonComponents.kt`, `app/.../MoreScreens.kt` | Build + lint | Added reusable `DatePickerField` with Material 3 `DatePickerDialog` and inline error state across reminder, recurring, and completion dialogs |
| D8 | Fixed | `0e72d1d` | `app/.../MainViewModel.kt`, `app/.../ExploreScreen.kt`, `app/.../LogsAndForms.kt` | Build + lint | `resolveReferenceLocation()` returns `null` when unknown instead of Dhaka; POI/route/weather report unavailable location; old fills without saved coords do not fetch weather using today's location |
| D9 | Fixed | `e608ccb` | `app/.../ExploreScreen.kt` | Build + lint | Connected configured price feed to `"Refresh Prices"` button calling `fetchConfiguredPriceFeed` and persisting stations & prices |
| D10 | Fixed | `0cbb359` | `app/.../BackupAndSettingsScreens.kt` | Build + lint | Added destructive `ConfirmDialog` before Reset Prefs explaining it turns off automatic local and cloud backups |
| D11 | Fixed | `7cd3f3a` | `app/.../MoreScreens.kt` | Build + lint | Maintenance presets initialize to `VehiclePresetType.MOTORCYCLE` for motorcycle/scooter/bike vehicles and `CAR` otherwise, keyed on active vehicle |
| D12 | Fixed | `9f1f39d` | `app/.../CommonComponents.kt`, `app/.../LogsAndForms.kt`, `app/.../TripsScreens.kt`, `app/.../MoreScreens.kt` | Build + lint | Replaced raw enum strings (`VIRTUAL`, `RECORDING`, `SAVED`, `ACTIVE`, `UNRESOLVED`, etc.) with plain human-readable labels via `humanizeFillKind`/`humanizeStatus` |
| E1 | Fixed | `a3b6141` | `app/.../MainActivity.kt` | Build + lint + phone test listed | Sets `WindowManager.LayoutParams.FLAG_SECURE` whenever `biometricLock` is enabled (and clears it when disabled) to hide content in recents and screenshots |
| E2 | Fixed | `6c3297a` | `app/.../MainActivity.kt` | Build + lint + phone test listed | When no device screen lock/biometric is set, stops silently unlocking and informs the user with options to open Security Settings or explicitly disable App Lock |
| E3 | Fixed | `210fa58` | `.github/workflows/ci.yml` | Workflow YAML verified | Added PR/push CI workflow running `:core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` with `contents: read` and zero secrets |
| E4 | Fixed | `4fb342f` | `AGENTS.md`, `README.md` | Doc review | Updated Room DB version (`v1` -> `v2`) and app name in `AGENTS.md`; clarified GPX import scope (inside Fuelio archive import), opt-in OSM tiles, and Android 14+ BT prompt in `README.md` |

## Final Verification Output

### Unit Tests, Lint & Debug Build
Command:
```sh
./gradlew :core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
```
Result: **BUILD SUCCESSFUL**
- `:core:domain:test`: **62 passed, 0 failed** (baseline: 59)
- `:app:testDebugUnitTest`: **59 passed, 0 failed** (baseline: 33; includes all **11/11** appendix `AuditRegressionTest` tests + **15** new `AuditFixTests` tests)
- `:app:lintDebug`: **0 errors, 23 warnings**
- `:app:assembleDebug`: **BUILD SUCCESSFUL** (`app/build/outputs/apk/debug/app-debug.apk`)
- Additional support commits: `723ad61` (`forkEvery = 1` in `app/build.gradle.kts` to isolate Robolectric legacy/native SQLite modes), `27b47c9` (kept E2E-compatible fuel price field labels).

### Emulator E2E Verification (`Pixel_API_35(AVD) - 15`, `emulator-5554`)
- Installed `app/build/outputs/apk/debug/app-debug.apk` cleanly via `adb -s emulator-5554 install -r`.
- Ran `:app:connectedDebugAndroidTest` (`EndToEndInstrumentationTest`):
  - **5 of 6 passed**: `e2e_02_costsAnalyticsCalculatorReportsAndNativeAndroidPdf` (costs, analytics, calculator, all 9 PDF reports), `e2e_03_fuelioFullZipMigrationEncryptedBackupAndAndroidKeystore` (Fuelio import, encrypted `.pvl.zip` backup & restore, Android Keystore), `e2e_04_manualTripOdometerProposalExploreStationsAndBengaliLocale`, `e2e_05`, `e2e_06`.
  - **1 pre-existing UI assertion failure**: `e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard` successfully created the vehicle and logged all 3 fuel fills, then failed on the pre-existing dashboard assertion `Expected '2' nodes but found '1' node that satisfies: (Text + EditableText contains '12.5')` (from the earlier dashboard UI redesign before this branch; left untouched per rule not to weaken existing tests).

## Phone Tests Still Needed

1. **C1 — Bluetooth Auto-Start on Android 14+**:
   - Pair your bike/car Bluetooth device in Trips -> Auto-Trip Rules -> Bluetooth Triggers, then background or close MotoLedger.
   - Turn on the bike/car Bluetooth so the phone connects (`ACL_CONNECTED`).
   - Verify a `"Tap to start trip tracking"` notification appears without crashing; tap it to open Trips and start recording.
2. **C2 — Short Bluetooth Drop Grace Period**:
   - Start a GPS trip with a Bluetooth binding that has `graceSeconds = 120` (default).
   - Briefly turn off Bluetooth / bike ignition for 20–30 seconds and turn it back on.
   - Verify the trip continues recording and does not stop or pause prematurely. Then turn off Bluetooth for > 120 seconds and verify the trip stops/pauses automatically.
3. **C3 — Resume Trip After Phone Restart**:
   - Start a GPS trip, record a few hundred metres, pause it, reboot the phone, reopen MotoLedger, and tap Resume.
   - Ride another 500 m and stop. Verify post-reboot distance is counted (points not rejected as `OUT_OF_ORDER`).
4. **C4 — Approximate Location & Location Services Off**:
   - Revoke Location permission, tap Start GPS Trip, choose **Approximate** only -> verify MotoLedger explains Precise Location is required and does not record a 0 km trip.
   - Turn off device Location Services with Precise granted -> tap Start GPS Trip -> verify warning is shown.
5. **C8 — Online Map Tiles Consent**:
   - Open a recorded trip or Live Trip Tracker -> verify the offline telemetry trail loads by default with no OpenStreetMap network requests.
   - Tap **Offline Trail** -> verify the consent dialog appears before enabling OpenStreetMap tiles.
6. **D5 — Form Rotation Persistence**:
   - Open Add Fuel and Add Cost, type values, rotate the phone to landscape and back -> verify typed values remain intact. Tap Back on Add Cost -> verify discard confirmation appears.
7. **D6 — Android 13+ Notification Permission on Reminder Creation**:
   - On a fresh install on Android 13+, create a Reminder -> verify notification permission is requested, and if denied, a warning banner appears on the Reminders screen.
8. **E1 & E2 — App Lock (`FLAG_SECURE` & Missing Screen Lock)**:
   - Enable App Lock in Settings -> switch to Recent Apps and try taking a screenshot -> verify content is hidden/blocked.
   - (If testable on a device with no PIN/biometric) Enable App Lock and tap Unlock -> verify it shows the Security Settings prompt instead of unlocking silently.

## Behaviour Changes for Owner

- **Odometer jump guard (A3)**: Both fuel and cost entries now ask for confirmation if an odometer reading jumps more than `max(2,500 km, 2,000 km × elapsed days)` from the previous reading. Confirmed readings are always accepted.
- **Restore confirmation & recovery copy (B2)**: Local and cloud restores now preview the backup date and record counts and require explicit confirmation before replacing data. A private `pre_restore_recovery.pvl.zip` snapshot is saved automatically before each restore, with a **Revert** button on the Backup screen.
- **Auto-backup retention & error visibility (B3)**: Both local SAF and cloud auto-backups now record last success time and last error on the Backup screen, prune old app-created auto-backups beyond the retention limit only after a new backup succeeds, and require network connectivity for cloud backup.
- **Android 14+ Bluetooth auto-start (C1)**: Due to Android 14+ background location FGS restrictions, connecting to a paired Bluetooth device now posts a tap-to-start/resume notification instead of attempting an illegal background FGS start.
- **OpenStreetMap tiles opt-in (C8)**: Map tiles are OFF by default (100% offline telemetry trail) until explicitly enabled via consent dialog.
- **No Dhaka fallback (D8)**: When GPS and saved station coordinates are unavailable, location is reported as unavailable instead of assuming Dhaka; historical fills without saved coordinates will not fetch weather using today's location.
- **App Lock hardening (E1/E2)**: Enabling App Lock sets `FLAG_SECURE` (blocking recents thumbnails and screenshots) and refuses to silently unlock if the device has no screen lock set.

---

## Round 2 (Retest Findings R1–R11, README & `e2e_01`)

### Round 2 Appendix Baseline (before Round 2 fixes)
- Commit `edd3f16` added `app/src/test/kotlin/com/personal/vehicleledger/RetestRound2Test.kt` verbatim from `docs/audit/RETEST_ROUND2.md`.
- Ran `:app:testDebugUnitTest --tests "com.personal.vehicleledger.RetestRound2Test"`:
  - **9 tests completed, 8 failed, 1 passed** (`parser` passed; 8 failed: `stopDuringPointStaysStopped`, `undoFirstCompletionRestoresAnchor`, `reminderGetsTargetOnceOdometerIsLogged`, `restoreStopsWhenRecoveryCopyFails`, `liveStopCountUpdates`, `wipeRemovesRecoveryCopy`, `resumeDoesNotPostPausedMonths`, `changingIntervalDoesNotPostPast`).

### Round 2 Item Status

| ID | Status | Commit | Files changed | Test that proves it | Notes |
| --- | --- | --- | --- | --- | --- |
| R1 | Fixed | `72e59a7` | `app/.../NativeBackupEngine.kt`, `app/.../MainViewModel.kt`, `app/.../BackupAndSettingsScreens.kt` | `RetestRound2Test.wipeRemovesRecoveryCopy` | Added `NativeBackupEngine.deleteRecoveryCopy()` (removes `pre_restore_recovery.pvl.zip` and `.tmp`); called in `MainViewModel.wipeAllData()`; updated wipe dialog text |
| R2 | Fixed | `99d17b6` | `app/.../NativeBackupEngine.kt` | `RetestRound2Test.restoreStopsWhenRecoveryCopyFails` | `restoreFromStream` aborts and returns `Err` if `savePreRestoreRecoveryCopy()` fails; `applyRestore` tracks `dbCommitted` and `postCommitStage` so post-commit failures report that DB records were replaced, which stage failed, and that Revert is available |
| R3 | Fixed | `cd37003` | `core/domain/.../Odometer.kt`, `app/.../MainViewModel.kt`, `app/.../MoreScreens.kt` | `RetestRound2Test.resumeDoesNotPostPausedMonths`, `RetestRound2Test.changingIntervalDoesNotPostPast` | Added `Recurrence.nextOnOrAfter`; resuming a paused schedule advances `nextDate` to first occurrence on/after today; changing interval advances from today; editing anchor to a past date asks confirmation before backfilling past occurrences |
| R4 | Fixed | `6ecc3f1` | `app/.../TripTrackingService.kt` | `RetestRound2Test.stopDuringPointStaysStopped` | Serialized `startRecording`, `pauseRecording`, `resumeRecording`, `stopAndFinalize`, and `discardRecording` under `sampleMutex.withLock` so in-flight points cannot resurrect a stopped session |
| R5 | Fixed | `984e558` | `app/.../LedgerRepository.kt` | `RetestRound2Test.reminderGetsTargetOnceOdometerIsLogged` | Added `schedulePendingDistanceRemindersInTx` called on odometer upserts (`resolveAndUpsertOdometerInTx` and `approveTripOdometerProposal`) to set `anchorOdoM` and `dueOdoM = logicalOdoM + repeatDistanceM` on active repeating distance reminders with null `dueOdoM` |
| R6 | Fixed | `f26b4fc` | `app/.../LedgerRepository.kt` | `RetestRound2Test.undoFirstCompletionRestoresAnchor` | Stored previous anchor (`prevAnchorDate=...\|prevAnchorOdoM=...`) in `ReminderCompletionEntity.notes` (no DB migration, legacy backups compatible); `undoLastReminderCompletion` restores it before falling back to previous completion |
| R7 | Fixed | `184fba6` | `app/.../TripTrackingService.kt` | `RetestRound2Test.liveStopCountUpdates` | Added O(1) incremental `stopsCount` tracking (`stopAnchor`, `stopCountedForAnchor`, `incrementalStopsCount`) in `TripTrackingService` |
| R8 | Fixed | `ca64b46` | `app/.../TripTrackingService.kt`, `app/.../BluetoothTripReceiver.kt`, `app/.../Round2BehaviorTests.kt` | `Round2BehaviorTests.r8_manualPauseCancelsPendingBluetoothDisconnectTimer`, `Round2BehaviorTests.r8_bluetoothReconnectWhilePausedCancelsPendingDisconnectTimer` | Cancelled pending `btDisconnectJob` on manual `ACTION_PAUSE` and dispatched `ACTION_BT_RECONNECTED` on Bluetooth reconnect while `PAUSED` |
| R9 | Fixed | `9ec9222` | `app/.../LogsAndForms.kt` | Build + lint + code verification | Converted remaining `FuelFormScreen` and `CostFormScreen` state (`entryDateTime`, `fillKind`, `fuelFamily`, `direction`, `attachUri`, `showMoreDetails`, `weatherText`, `weatherId`, `errorMsg`, `needResetConfirm`, `needJumpConfirm`, `showDiscardDialog`) to `rememberSaveable` (`LocalDateTimeSaver`, `NullableUriSaver`) and removed `state.tanks.size` from `selectedTankId`'s key |
| R10 | Fixed | `51bd4e6` | `app/.../MoreScreens.kt` | Build + lint + code verification | Replaced plain text purchase date fields in Add Vehicle and Edit Vehicle dialogs with `DatePickerField` and added `LocalDate.parse` validation error on Save |
| R11 | Fixed | `1cdd654` | `app/.../MainViewModel.kt`, `app/.../ExploreScreen.kt`, `app/.../Round2BehaviorTests.kt` | `Round2BehaviorTests.r11_routePlanWithEmptyCoordinatesSavesEmptyJsonNotZeroZero` | Made `saveRoutePlan` coordinates nullable (`Double?`), storing `"{}"` instead of `0.0, 0.0` when blank; `ExploreScreen` clears blank coordinates on Load |
| README (E4) | Fixed | `dea7b54` | `README.md` | Doc review | Clarified README line 16 that the Fuelio importer reads GPX files inside a Fuelio backup |
| `e2e_01` | Fixed | `68318ee` | `app/src/androidTest/.../EndToEndInstrumentationTest.kt` | `:app:connectedDebugAndroidTest` (6/6 passed) | Investigated on `ce94e04` and HEAD (`dea7b54`); fixed test IME click on `PARTIAL` chip and prefilled unit price replacement without weakening any assertions |

### Investigation of `e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard`

1. **Result on `ce94e04` (in isolated git worktree, `Pixel_API_35(AVD) - 15`)**:
   ```text
   java.lang.AssertionError: Failed to assert count of nodes.
   Reason: Expected '2' nodes but found '1' node that satisfies: (Text + EditableText contains '12.5' (ignoreCase: false))
   at com.personal.vehicleledger.EndToEndInstrumentationTest.e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard(EndToEndInstrumentationTest.kt:109)
   ```
2. **Result on HEAD before fix (`dea7b54`, `Pixel_API_35(AVD) - 15`)**:
   ```text
   java.lang.AssertionError: Failed to assert count of nodes.
   Reason: Expected '2' nodes but found '1' node that satisfies: (Text + EditableText contains '12.5' (ignoreCase: false))
   Node found:
   Node #1377 at (l=590.0, t=960.0, r=705.0, b=1028.0)px
   Text = '[12.5]'
   Actions = [SetTextSubstitution, ShowTextSubstitution, ClearTextSubstitution, GetTextLayoutResult]
   Has 4 siblings
   at com.personal.vehicleledger.EndToEndInstrumentationTest.e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard(EndToEndInstrumentationTest.kt:109)
   ```
3. **Root Cause**:
   - The single `"12.5"` node at `l=590..705` was the **Weighted avg** card (right half) with a 4th sibling (`TrendingDown` icon, which only renders when `domainSegs.size >= 2`).
   - On Fill 2, `composeRule.onNodeWithText("PARTIAL").performClick()` ran while the soft keyboard (IME) was open without hiding the IME or scrolling (`clickNode("PARTIAL")`), so Fill 2 stayed `FULL`. That created two measured segments (`20.0 km/L` and `10.0 km/L`), making `Latest = 10.0` and `Weighted avg = 12.5`.
   - Additionally, on Fill 2 and Fill 3, `Unit Price (BDT)` is prefilled from the previous fill (`fuelUnitPricePrefill`), so `performTextInput` appended instead of replacing (`performTextReplacement`).
4. **Fix (`68318ee`)**:
   - Used `clickNode("PARTIAL")` + `composeRule.onNodeWithText("PARTIAL").assertIsSelected()` and `performTextReplacement(...)` for `Unit Price (BDT)` on Fill 2 and Fill 3. All assertions (`assertCountEquals(2)` for `"12.5"`, `"Fuel: 8700 BDT"`, and `"Confirm Odometer Reset?"`) remain intact.

### Round 2 Final Verification Output

1. **Unit Tests, Lint & Debug Build**:
   ```sh
   ./gradlew :core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
   ```
   Result: **BUILD SUCCESSFUL**
   - `:core:domain:test`: **62 passed, 0 failed, 0 skipped**
   - `:app:testDebugUnitTest`: **71 passed, 0 failed, 0 skipped** (includes **9/9** `RetestRound2Test`, **11/11** `AuditRegressionTest`, **15/15** `AuditFixTests`, **3/3** `Round2BehaviorTests`, plus all existing tests)
   - `:app:lintDebug`: **0 errors, 23 warnings**
   - `:app:assembleDebug`: **BUILD SUCCESSFUL**
2. **Full Emulator E2E Suite (`Pixel_API_35(AVD) - 15`, `emulator-5554`)**:
   ```sh
   ./gradlew :app:connectedDebugAndroidTest --console=plain
   ```
   Result: **BUILD SUCCESSFUL** — **6/6 tests passed, 0 failed, 0 skipped** (`e2e_01` through `e2e_06`).
