# Test & Verification Report

## Issue #6 verification (2026-12-08)

**Environment:** Windows 11 x64 (`Build 26100`), Microsoft OpenJDK `17.0.21.1+2`, Android SDK 34 (`platform-tools`, `platforms;android-34`, `build-tools;34.0.0`, `emulator` 37.3.10.0 with `WHPX` acceleration), Gradle 8.9, AGP 8.5.2, Kotlin 2.0.20, Android 14 AVD `pvl_api34` (`pixel_6`, `system-images;android-34;google_apis;x86_64`, `hw.ramSize=1536`, SwiftShader).

### Diagnosis of prior environment issues & regressions reproduced on `6480ea8`
1. **AGP 8.5.2 resolution:** Resolved cleanly via `services.gradle.org`, `dl.google.com/dl/android/maven2`, `repo.maven.apache.org`, and `plugins.gradle.org` once JDK 17 and Android SDK 34 were configured locally. (On Windows with `-Xmx4g` and unbounded workers, default Gradle daemon memory hit the Windows paging-file commit limit; bounding with `--max-workers=2 -Dorg.gradle.jvmargs=-Xmx2048m -Dkotlin.daemon.jvmargs=-Xmx1536m` resolved it cleanly.)
2. **`e2e_05_tcoInteractiveDashboardAndDatePresets` failure on `6480ea8`:** `EndToEndInstrumentationTest.kt:375` asserted `"400.0 km"`, whereas `TcoUnitEconomicsCard` formats distance with `BigDecimal.plain()` (`stripTrailingZeros()`), rendering `"400 km"`. Fixed in `EndToEndInstrumentationTest.kt` and expanded `e2e_05` to also verify in-range (`125 km`, `12.5 km/L`) and future-dated (`+5d`) fuel fills plus Operating Cost preview assertions.
3. **Operating Cost CSV disclaimer omission:** `ReportBuilder.toCsv` dropped `doc.disclaimers` (and empty-report notes). Updated `ReportBuilder.toCsv` to emit `Note` disclaimer rows (including `"Operating costs exclude depreciation. Purchase and resale values are unavailable."`) and added assertions in `TcoEngineTest`.
4. **Cloud backup UI stale list & `JsonNull` parsing:** `NativeBackupTab` kept stale `remoteBackups` across provider switches and failed `listBackups` calls, and `CloudBackupManager` used `.content` instead of `.contentOrNull` on several JSON fields. Fixed both and added regression tests in `CloudBackupTest`.

### Observed checks (after final edits)
| Suite / Gate | Command | Result | Observed Details |
|---|---|---|---|
| Pure Domain Unit Tests | `.\gradlew.bat :core:domain:test :core:domain:jacocoTestReport --no-daemon --max-workers=2` | **PASS** | `59` tests run, `0` failures, `0` errors, `0` skipped (`TcoEngineTest` 4, `NativeBackupAndReportTest` 3, etc.) |
| Domain Coverage (JaCoCo) | `core/domain/build/reports/jacoco/test/jacocoTestReport.xml` | **PASS** | Line: `2166/2355` (`92.0%`); Instruction: `23841/28780` (`82.8%`); Class: `140/153` (`91.5%`); Branch: `1626/2751` (`59.1%`) |
| App Robolectric / Room Integration Tests | `.\gradlew.bat :app:testDebugUnitTest --no-daemon --max-workers=1` | **PASS** | `28` tests run (`CloudBackupTest` 5, `DatabaseAndLedgerTest` 11, `ImportAndBackupIntegrationTest` 3, `LiveTripNotificationTest` 6, `PdfAndProviderTest` 3), `0` failures, `0` errors, `0` skipped |
| Android Lint | `.\gradlew.bat :app:lintDebug --no-daemon --max-workers=1` | **PASS** | `0` errors, `19` warnings (`app/build/reports/lint-results-debug.xml`) |
| Debug & Test APK Assembly | `.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon --max-workers=1` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` |
| Android 14 Emulator Instrumentation E2E | `.\gradlew.bat :app:connectedDebugAndroidTest --no-daemon --max-workers=1 "-Dorg.gradle.jvmargs=-Xmx384m -XX:MaxMetaspaceSize=256m -XX:CompressedClassSpaceSize=64m -Dfile.encoding=UTF-8"` | **PASS** | `6/6` passed on `pvl_api34(AVD) - 14` (`e2e_01`–`e2e_06`, including Garage Home hero photo and cross-screen `VehicleSwitcherBar` across Home, Logs, and Trips); `0` failures, `0` skipped |
| Live Multi-Vehicle Fuelio & Cross-Screen Switching (`pvl_api34`) | Android SAF import + `uiautomator` + `screencap` + `logcat` audit | **PASS** | Imported multi-vehicle `.fuelio.zip` via DocumentsUI (`2` vehicles, `2` tanks, `61` fills, `27` costs, `455` trip logs, `32` linked routes, `5` attachments; `626/626` rows `Status: PASS`). Verified live switching via `VehicleSwitcherBar` across Classic Home, Garage Home (with per-vehicle hero photo isolation), Logs (`53` vs `8` fills), Trips (`456` vs `2` trips), Analytics (`9.26` vs `19.47 BDT/km`), and Reports. Verified `320dp` (`720x1600`, `360` density) + `1.3x` font scale without overlap/clipping, restored display settings, and confirmed `0` `FATAL EXCEPTION`/`ANR` entries in `logcat`. |
| Android 17 Emulator (`pvl_api37`, Pixel 10, `API 37.0`) | `adb install -r -t app-debug.apk`, `am start -W ...MainActivity`, `am instrument` | **SMOKE PASS / ESPRESSO BLOCKED** | `pvl_api37` (`release=17`, `sdk=37`, `sdk_full=37.0`, `CE2A.260420.051.A3`) cold-launched (`TotalTime: 3344 ms`) and reinstalled in-place with `0` `AndroidRuntime` crashes. `EndToEndInstrumentationTest` (`5/5`) failed in `androidx.test.espresso.base.InputManagerEventInjectionStrategy.initialize` (`NoSuchMethodException: android.hardware.input.InputManager.getInstance []` — Espresso 3.5.x reflection incompatibility on Android 17, not an app bug). |
| Debug APK Metadata & Signature | `apkanalyzer apk summary`, `aapt2 dump badging`, `apksigner verify --verbose --print-certs` | **PASS** | `com.personal.vehicleledger.debug`, `versionCode = 2`, `versionName = 1.1.0-debug`, `minSdk = 26`, `targetSdk = 34`, APK Signature Scheme v2 = `true` (Android Debug cert); `defaultConfig` release ID `com.personal.vehicleledger`, `versionCode = 2`, `versionName = "1.1.0"` |
| Patch Whitespace Check | `git diff --check` | **PASS** | `0` whitespace errors |

### Pending / Remaining Gates Before Merge
- **Signed release APK & same-signature upgrade (`versionCode` `1` -> `2`):** Pending owner release signing setup (`keystore.properties` not present in checkout) and prior `versionCode = 1` signed APK for in-place upgrade verification.
- **Live Drive / Dropbox OAuth smoke test:** Pending owner-configured OAuth2 client IDs and test accounts (all HTTP 401 refresh/retry, rotation, rejected refresh, and multi-page Dropbox cursor/failure flows are verified via OkHttp fixtures in `CloudBackupTest`).
- **Independent PR review:** PR #7 remains in draft targeting `staging`.

Prior verification entries below describe earlier builds.


**Date:** 2026-12-05
**Lead QA Environment:** macOS (Intel Core i7-7700HQ, 16 GB RAM), JDK 17.0.21.1+2 (`.toolchain/`), Android SDK API 34 (`compileSdk = 34`, `targetSdk = 34`, `minSdk = 26`), Gradle 8.9, AGP 8.5.2, Kotlin 2.0.20, Android 14 AVD `pvl_api34` (`pixel_6`, `system-images;android-34;google_apis;x86_64`, software SwiftShader).

## 1. Automated Verification Summary (Phases 1–4 Final Code)

| Suite / Gate | Command | Result | Observed Details |
|---|---|---|---|
| Pure Domain Unit Tests | `./gradlew :core:domain:test :core:domain:jacocoTestReport` | **PASS** | `53` tests run, `0` failures, `0` errors, `0` skipped |
| Domain Coverage (JaCoCo) | `core/domain/build/reports/jacoco/test/jacocoTestReport.xml` | **PASS** | Line: `1908/2086` (`91.5%`); Instruction: `21727/26532` (`81.9%`); Class: `127/141` (`90.1%`); Branch: `1535/2619` (`58.6%`) |
| App Robolectric / Room Integration Tests | `./gradlew :app:testDebugUnitTest` | **PASS** | `11` tests run (`DatabaseAndLedgerTest` 7, `ImportAndBackupIntegrationTest` 2, `PdfAndProviderTest` 2), `0` failures, `0` errors, `0` skipped |
| Android 14 Emulator Instrumentation E2E | `./gradlew :app:connectedDebugAndroidTest` | **PASS** | `4/4` full-stack UI & platform tests passed on `pvl_api34(AVD) - 14`, `0` failures, `0` skipped |
| Android Lint | `./gradlew :app:lintDebug` | **PASS** | `0` errors (`lintVitalRelease` also passed) |
| Debug APK Assembly | `./gradlew :app:assembleDebug` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` |
| Signed R8 Release APK Assembly | `./gradlew :app:assembleRelease` | **PASS** | `app/build/outputs/apk/release/app-release.apk` (`isMinifyEnabled = true`, `isShrinkResources = true`, signed with local `.toolchain/local-release.jks`) |
| Signed Release App Bundle | `./gradlew :app:bundleRelease` | **PASS** | `app/build/outputs/bundle/release/app-release.aab` |
| APK Signature Verification | `apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk` | **PASS** | `Verifies`, APK Signature Scheme v2 = `true`, Signer #1 RSA 2048-bit (`CN=Personal Vehicle Ledger, O=Personal, L=Dhaka, C=BD`), cert SHA-256 `62e06133e8ebc7a89b545716b8d48b43ac85635625ee821cb925eb59973d617e` |

## 2. Emulator E2E Test Cases (`EndToEndInstrumentationTest` on `pvl_api34` API 34)
1. `e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard`: Created vehicle `"Dhaka Sedan"` through Compose Garage UI, entered 3 sequential fuel fills (Full 1000 km / 40 L / 100 BDT, Partial 1200 km / 10 L / 110 BDT, Full 1500 km / 30 L / 120 BDT), verified Dashboard displayed `12.5` km/L (Latest & Weighted) and `Fuel: 8700 BDT`, and verified entering a lower reading (`1100 km`) displayed `"Confirm Odometer Reset?"` blocking save until confirmed.
2. `e2e_02_costsAnalyticsCalculatorReportsAndNativeAndroidPdf`: Added Expense (`Engine Oil`, 1500 BDT) and Income (`Rebate`, 200 BDT), verified Home net spend (`Other: 1500 BDT`, `Income: 200 BDT`, `Net: 1300 BDT`), verified Analytics (`Net spend: 1300 BDT`), verified Calculator (`300 km` / `12.5` -> `Required Fuel: 24`, `Estimated Cost: 3000 BDT`), verified Seller report redaction preview, and rendered all 9 report types through real Android `PdfDocument` JNI (`%PDF-`, > 800 bytes each).
3. `e2e_03_fuelioFullZipMigrationEncryptedBackupAndAndroidKeystore`: Tested real Android Keystore `SecureCredentialStore` round-trip, imported `synthetic-full.fuelio.zip` via `FuelioImportEngine` (1 vehicle, 3 fills, 2 actual costs, 1 template, 2 attachments, 1 GPX trip, 1 archived unknown, `8700` BDT), decoded both PNG media thumbnails with Android `BitmapFactory`, verified idempotent reimport (0 new records), exported encrypted `.pvl.zip`, verified credential secret excluded from archive, wiped DB, verified wrong password rejected cleanly, and verified exact full restore with correct password.
4. `e2e_04_manualTripOdometerProposalExploreStationsAndBengaliLocale`: Added manual trip (`42 km`, `Gulshan -> Uttara`), approved odometer update (`+42 km`), added local station (`Meghna Pump`, `125 BDT/L`) in Explore, inspected Settings Provider Capability Matrix, switched locale to `বাংলা`, and verified live bottom-navigation localization (`হোম`, `লগ`, `ট্রিপ`).

## 3. Additional Unit & Integration Coverage Added in Phases 1–3
- **Phase 1 (`DatabaseAndLedgerTest`):** Bluetooth binding upsert/lookup/toggle/delete, `WorkScheduleEntity` `WorkRule` day-mask CRUD, `RoutePlanEntity`/`RouteStopEntity` upsert & `deletePlan` cascade, and tank `economyUnit` update with segment recalculation.
- **Phase 2 (`DomainTests` + `DatabaseAndLedgerTest`):** Bengali numeral (`০–৯`) & bilingual receipt parsing (`লিটার`, `টাকা`), CNG `m³` receipts, `ReceiptParser.parseOdometer`, and Vehicle Glovebox `AttachmentEntity` SHA-256 deduplication + orphan media file cleanup.
- **Phase 3 (`DomainTests` + `NativeBackupAndReportTest` + `DatabaseAndLedgerTest`):** Station weighted-economy leaderboard, consumption anomaly detection, predictive odometer service ETA, Work vs Private tax mileage summary, `ReportBuilder` chart series gating (Seller vs Cost of Ownership), and `CloudBackupManager` S256 PKCE verifier/redirect URI generation & disconnect.

## 4. Live Verification of R8-Minified Release APK (`pvl_api34`)
- **In-Place Upgrade & Cold Launch:** Installed R8-minified `app-release.apk` (`49,682,064` bytes) cleanly via `adb install -r` over prior database -> `Success`; cold launch `TotalTime: 865 ms`; preserved imported fleet (`TVS NTorq`, `53 fills`, `Latest: 33.14 km/L`, `456 trips • 2319.5 km`).
- **Deep Links & Predictive Maintenance:** Routed `pvl://trips` and `pvl://reminders` (`Predicted due: 2026-12-06 (~0d at 19.2 km/day)`).
- **Deep Analytics & Glovebox UI:** Verified `30D`/`90D`/`YTD`/`1Y`/`All` range chips, `Running cost: 9.26 BDT/km`, `Expense Breakdown by Category`, `Work vs Private Tax Mileage`, `Station Fuel-Quality Leaderboard` (top station `Dhaka - SP Filling Station` at `33.41 km/L`), and `TVS NTorq Glovebox` dialog.
- **Multi-Vehicle `.fuelio.zip` Re-Import Under R8:** Selected `25.58 MB` Fuelio archive via Android SAF DocumentsUI picker -> `2 CSV, 5 media, 19 GPX, 82 routes, 455 trips, 0 archived unknowns`, `MERGE` reconciliation `Status: PASS`, and live `Import History (2)` update.
- **Cloud Backup UI & Bengali Locale (`বাংলা`):** Verified `Native & Cloud` OAuth2 PKCE + SAF UI, switched to `বাংলা` verifying localized headers (`গ্যারেজ ও টুলস`, `গ্যারেজ ও যানবাহন`, `অ্যানালিটিক্স ও চার্ট`), and returned to `English`.
- **`logcat` Audit:** `ZERO_CRASHES_OR_ANRS` (`0` fatal exceptions, `0` ANRs, `0` R8 missing-class or serialization errors).

## 5. Build Artifacts & Checksums

| Artifact | Path | Size (bytes) | SHA-256 |
|---|---|---|---|
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | `71881232` | `157a585e4b847193e33b1cba9b3782048a4b123d8ad8b625064eb7f8e0b9e1ec` |
| Signed R8 Release APK | `app/build/outputs/apk/release/app-release.apk` | `49682064` | `bc5d78693098680e026d622be668d1145084c5737f54dd4eff0fa950b2af4f96` |
| Signed Release App Bundle | `app/build/outputs/bundle/release/app-release.aab` | `30265666` | `d4a6ca7c4e466b73352cbc3774f27f34f7ed7b8c6caf3adb70422f0ac0d3a4db` |

## 6. Remaining Physical Hardware & Optional Provider Gates
1. Physical device verification for 60-minute screen-off GPS battery (`NFR-05`), paired car Bluetooth `ACL_CONNECTED`/`DISCONNECTED` (`FR-13`), CameraX live capture on physical optics (`FR-07`), launcher widget pins & Quick Settings tile toggle (`FR-20`), TalkBack + 200% font scale (`NFR-08`), and Android Auto DHU / car head unit (`FR-21`).
2. Optional live external provider tests if owner configures an OpenRouteService key, HTTPS station price feed, or Drive/Dropbox OAuth2 Client ID.
