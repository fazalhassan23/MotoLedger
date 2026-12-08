# Test & Verification Report

## Issue #6 verification (2026-12-08)

- **Passed:** `git diff --check`.
- **Passed:** Standalone Kotlin 2.0.20 compilation targeting JVM 17, followed by JUnit 4.13.2 for all domain tests. **59 tests, 0 failures**. This run did not produce JaCoCo coverage.
- **Passed:** Standalone compilation of `CloudBackupManager`, `ProviderContracts`, and `SecureCredentialStore` against Android 14 framework classes. The three `CloudBackupTest` methods passed under JUnit with a temporary directory context and the credential store's JVM fallback. This did not exercise Android Keystore or a live provider.
- **Blocked:** `./gradlew :core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. The wrapper download was refused. A separately downloaded Gradle 8.9 distribution passed its SHA-256 check, then reported that Android Gradle plugin 8.5.2 could not be resolved. An explicit proxy retry was stopped after more than three minutes without completing configuration.
- **Pending:** Standard Gradle and Robolectric runs, Android lint and packaging, emulator instrumentation, signed APK upgrade and live OAuth acceptance. No Android SDK, emulator or release signing configuration was available in this checkout.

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
