# Test & Verification Report

**Date:** 2026-12-05
**Lead QA Environment:** macOS (Intel Core i7-7700HQ, 16 GB RAM), JDK 17.0.21.1+2 (`.toolchain/`), Android SDK API 34 (`compileSdk = 34`, `targetSdk = 34`, `minSdk = 26`), Gradle 8.9, AGP 8.5.2, Kotlin 2.0.20, Android 14 AVD `pvl_api34` (`pixel_6`, `system-images;android-34;google_apis;x86_64`, software SwiftShader).

## 1. Automated Verification Summary (Executed After Final Code Edit)

| Suite / Gate | Command | Result | Observed Details |
|---|---|---|---|
| Pure Domain Unit Tests | `./gradlew :core:domain:test :core:domain:jacocoTestReport` | **PASS** | `51` tests run, `0` failures, `0` errors, `0` skipped |
| Domain Coverage (JaCoCo) | `core/domain/build/reports/jacoco/test/jacocoTestReport.xml` | **PASS** | Line: `1782/1955` (`91.2%`); Instruction: `20622/25246` (`81.7%`); Class: `118/132` (`89.4%`); Branch: `1458/2501` (`58.3%`) |
| App Robolectric / Room Integration Tests | `./gradlew :app:testDebugUnitTest` | **PASS** | `8` tests run (`DatabaseAndLedgerTest`, `ImportAndBackupIntegrationTest`, `PdfAndProviderTest`), `0` failures, `0` errors, `0` skipped |
| Android 14 Emulator Instrumentation E2E | `./gradlew :app:connectedDebugAndroidTest` | **PASS** | `4/4` full-stack UI & platform tests passed on `pvl_api34(AVD) - 14`, `0` failures, `0` skipped |
| Android Lint | `./gradlew :app:lintDebug` | **PASS** | `0` errors (`lintVitalRelease` also passed) |
| Debug APK Assembly | `./gradlew :app:assembleDebug` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` |
| Signed Release APK Assembly | `./gradlew :app:assembleRelease` | **PASS** | `app/build/outputs/apk/release/app-release.apk` signed with local `.toolchain/local-release.jks` |
| APK Signature Verification | `apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk` | **PASS** | `Verifies`, APK Signature Scheme v2 = `true`, Signer #1 RSA 2048-bit (`CN=Personal Vehicle Ledger, O=Personal, L=Dhaka, C=BD`), cert SHA-256 `62e06133e8ebc7a89b545716b8d48b43ac85635625ee821cb925eb59973d617e` |

## 2. Emulator E2E Test Cases (`EndToEndInstrumentationTest` on `pvl_api34` API 34)
1. `e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard`: Created vehicle `"Dhaka Sedan"` through Compose Garage UI, entered 3 sequential fuel fills (Full 1000 km / 40 L / 100 BDT, Partial 1200 km / 10 L / 110 BDT, Full 1500 km / 30 L / 120 BDT), verified Dashboard displayed `12.5` km/L (Latest & Weighted) and `Fuel: 8700 BDT`, and verified entering a lower reading (`1100 km`) displayed `"Confirm Odometer Reset?"` blocking save until confirmed.
2. `e2e_02_costsAnalyticsCalculatorReportsAndNativeAndroidPdf`: Added Expense (`Engine Oil`, 1500 BDT) and Income (`Rebate`, 200 BDT), verified Home net spend (`Other: 1500 BDT`, `Income: 200 BDT`, `Net: 1300 BDT`), verified Analytics (`Net spend: 1300 BDT`), verified Calculator (`300 km` / `12.5` -> `Required Fuel: 24`, `Estimated Cost: 3000 BDT`), verified Seller report redaction preview, and rendered all 9 report types through real Android `PdfDocument` JNI (`%PDF-`, > 800 bytes each).
3. `e2e_03_fuelioFullZipMigrationEncryptedBackupAndAndroidKeystore`: Tested real Android Keystore `SecureCredentialStore` round-trip, imported `synthetic-full.fuelio.zip` via `FuelioImportEngine` (1 vehicle, 3 fills, 2 actual costs, 1 template, 2 attachments, 1 GPX trip, 1 archived unknown, `8700` BDT), decoded both PNG media thumbnails with Android `BitmapFactory`, verified idempotent reimport (0 new records), exported encrypted `.pvl.zip`, verified credential secret excluded from archive, wiped DB, verified wrong password rejected cleanly, and verified exact full restore with correct password.
4. `e2e_04_manualTripOdometerProposalExploreStationsAndBengaliLocale`: Added manual trip (`42 km`, `Gulshan -> Uttara`), approved odometer update (`+42 km`), added local station (`Meghna Pump`, `125 BDT/L`) in Explore, inspected Settings Provider Capability Matrix, switched locale to `বাংলা`, and verified live bottom-navigation localization (`হোম`, `লগ`, `ট্রিপ`).

## 3. Signed Release APK Sideload, Airplane Mode, Deep Links & Upgrade Evidence
- **Fresh Sideload:** `adb install -r app/build/outputs/apk/release/app-release.apk` -> `Success`; cold launch in Airplane Mode (`connectivity airplane-mode enable`) -> `Status: ok`, `LaunchState: COLD`, `TotalTime: 3790 ms`, process alive.
- **Deep Links (`singleTop` + `onNewIntent`) & GPS Fixes:** Verified `pvl://trips` and `pvl://reminders` routed while app running; injected `adb emu geo fix` coordinates (`90.4125, 23.8103` -> `90.4150, 23.8120`) -> `OK`; visually verified `e2e_home.png`, `e2e_trips.png`, and `e2e_reminders.png`.
- **In-Place Upgrade:** Re-ran `adb install -r app/build/outputs/apk/release/app-release.apk` -> `Success`, warm launch -> `Status: ok`, PID `4805` active.
- **`logcat` Audit:** `adb logcat -d` showed `ZERO_CRASHES_OR_ANRS` for `com.personal.vehicleledger`.

## 4. Defects Found & Fixed During Lead QA E2E Testing
1. **Background-thread `NavController.popBackStack()` crash (`e2e_02`)**: Room `withTransaction` resumed form-save coroutines off the main thread in `FuelFormScreen` / `CostFormScreen`. Fixed by launching form submits on `Dispatchers.Main` with `withContext(Dispatchers.IO)` around repository writes.
2. **IME / Snackbar overlap on form Submit (`e2e_01`, `e2e_02`)**: Added `.imePadding()` + bottom scroll spacer in `LogsAndForms.kt` and dismissed stale Snackbars on route transitions in `AppNavHost.kt`.
3. **Live locale recomposition (`e2e_04`)**: Added `CompositionLocalProvider(LocalConfiguration provides cfg)` in `MainActivity.kt` so `stringResource(...)` switches cleanly between English and Bengali immediately.
4. **`singleTop` deep links when app already running (`Task 458` screenshot audit)**: Overrode `onNewIntent(intent)` in `MainActivity.kt` and parsed `Uri.parse(...).host` in `AppNavHost.kt`.

## 5. Build Artifacts & Checksums

| Artifact | Path | Size (bytes) | SHA-256 |
|---|---|---|---|
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | `71680360` | `2fc77623a2355750e1303720d096f3abf67e41f461875602bd5dc6685c4119f6` |
| Signed Release APK | `app/build/outputs/apk/release/app-release.apk` | `63179876` | `87528ce698a2bacaa60791f9891016dd493b11d8010793c47830017063b96771` |

## 6. Real-World Multi-Vehicle Fuelio Archive Verification (Foreground Release Build)
- Verified real multi-vehicle `.fuelio.zip` migration via Android SAF DocumentsUI picker on the signed release APK running in foreground `pvl_api34`:
  - `## TripLog` summary rows, `routes.data` nested ZIP tracks (`.gpx`, telemetry CSV `.data`, and Google Encoded Polyline `.route`), nested `pictures.data` JPEG receipt thumbnails, Fuelio `RemindDate=2011-01-01` unset sentinel filtering, standard Fuelio `FuelType` code resolution, and 100% source-to-target financial reconciliation (`Status: PASS`, `0` invalid/conflict/archived unknown rows).
  - Verified live Home economy & spend KPIs, Fuel/Cost logs + downsampled receipt thumbnails, Trips list & linked route detail view, Explore favorite stations, Reminders & Analytics charts, and native Android `PdfDocument` export (`seller.pdf` share sheet).
- Verified the redesigned Warm Alabaster, Forest-Pine & Tangerine UI across `:core:domain:test` (`51/51`), `:app:testDebugUnitTest` (`8/8`), `:app:lintDebug`, `:app:connectedDebugAndroidTest` (`4/4` on `pvl_api34`), and signed release APK verification.

## 7. Remaining Physical Hardware & Optional Provider Gates
1. Physical device verification for 60-minute screen-off GPS battery (`NFR-05`), paired car Bluetooth `ACL_CONNECTED`/`DISCONNECTED` (`FR-13`), CameraX receipt capture (`FR-07`), launcher widget pins (`FR-20`), TalkBack + 200% font scale (`NFR-08`), and Android Auto DHU / car head unit (`FR-21`).
2. Optional live external provider tests if owner configures an OpenRouteService key, HTTPS station price feed, or Drive/Dropbox OAuth client ID.
