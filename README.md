# MotoLedger (`io.github.fazalhassan23.motoledger`)

> User-facing app branding is **MotoLedger** (from 2.0 the `applicationId` is `io.github.fazalhassan23.motoledger`; the code namespace is still `com.personal.vehicleledger`. 2.0 installs beside 1.x, see [moving from 1.x](docs/RELEASING.md#moving-records-from-1x)).

An original, offline-first Android vehicle bookkeeping, fuel economy, maintenance, trip logging, migration, and backup application built with Kotlin, Jetpack Compose Material 3, Room SQLite, Glance Widgets, and Android for Cars App Library.

## Key Capabilities
- **100% Offline Bookkeeping (No Account, No Ads, No Paywall)**:
  - **Garage & Multi-Tank**: Unlimited vehicles, archival/restore, destructive delete preview + orphan media cleanup, multi-tank & mixed fuel dimensions (`L`/`US gal`/`UK gal`, `kg`, `m³`, `kWh`) with dimensional safety (`BigDecimal` `MathContext.DECIMAL128`, canonical integer metres).
  - **Odometer & Fuel Engine**: Chronological odometer stream with explicit reset segments (`odo_segment`), full/partial/gauge-level/missed fills, excluded distance, price-triangle solver, discounts, and opening/intermediate weighted burned-fuel cost estimation.
  - **Costs, Income & Recurrence**: Expense vs income separation, custom categories, receipt attachments, recurring cost templates with end-of-month clamping (`Jan 31 -> Feb 28/29 -> Mar 31`), and date/odometer reminders with atomic completion + cost drafts.
  - **Trips & Automation**: Foreground GPS tracking (`TripTrackingService`, with Google's fused location or Android's own GPS), manual trips, pause/resume gap safety, offline telemetry trail (with an opt-in OpenFreeMap street map, drawn by MapLibre), route/speed/altitude charts with scrubber, work-hours auto-classification (including overnight windows), GPX 1.1 export (with GPX import inside Fuelio archive imports), and opt-in Bluetooth vehicle bindings (using tap-to-start notification prompts on Android 11+).
  - **Total Cost of Ownership (TCO) Engine & Interactive Reports (`TcoEngine`, `ReportsScreen`)**: Fixed vs. Variable cost classification, null-safe Depreciation & Resale profile (`TcoCapitalProfile`), `BigDecimal` Unit Economics (Cost/km, Fuel/km, Variable/km, Fixed/km, Cost/Day, Cost/Month, Cost/Year), interactive `TcoDonutChart`, `TcoStackedMonthlyBarChart` with burn-rate line, `30D`/`90D`/`YTD`/`1Y`/`All` date presets, and all 9 FR-16 reports exported as PDF, CSV, or plain text.
  - **Routine Maintenance Scheduler Presets (`MaintenancePresets`)**: Curated Motorcycle & Car maintenance intervals (Engine Oil, Chain Lube, Air Filter, Brake Pads, Tire Rotation, Battery, Annual Tax/Insurance) with dual-trigger (km + months) due calculation and one-tap bulk scheduling.
  - **Tier 1 Offline Feedback & Crash Reporter (`CrashReportStore`, `FeedbackDiagnostics`)**: Local-only crash log capture (`filesDir/last_crash.txt`), non-PII device diagnostics, and user-initiated GitHub Issue / Share / Copy reporting in Settings.
  - **Migration & Backups**: Security-hardened Fuelio `.fuelio.zip` / CSV / `pictures.data` importer (including GPX files inside a Fuelio backup) with preview, conflict review, provenance tombstones, and reconciliation report; CSV imports from Drivvo, Fuelly, aCar, Simply Auto, Spritmonitor, Road Trip and plain spreadsheets through the same preview; native `.pvl.zip` backups with optional `SCrypt` + `AES-256-GCM` encryption.
- **Opt-In External Providers (Explicit Capability Status, Zero Fabricated Data)**:
  - Open-Meteo current & historical weather (`OpenMeteoWeatherProvider`)
  - Overpass / OSM station discovery & configurable HTTPS price feeds (`StationProviderManager`)
  - OpenRouteService directions (`OpenRouteServiceProvider`) + offline `StopPlanner`
  - Android SAF + Google Drive (`appDataFolder`) / Dropbox OAuth2 PKCE (`CloudBackupManager`)
  - Offline receipt reading for Latin text (`ReceiptOcrEngine`), with ML Kit or Tesseract

## Two versions
- **`standard`** is for GitHub and Google Play. It uses Google's location and ML Kit libraries, which are not free software.
- **`fdroid`** is for F-Droid and has only free software: Android's own GPS and [Tesseract](https://github.com/adaptech-cz/Tesseract4Android).

Everything else is the same. The differences are in `DeviceServices.kt` of each version.

## Build & Verification
```sh
. ./env.sh
./gradlew :core:domain:test :core:domain:jacocoTestReport
./gradlew :app:testStandardDebugUnitTest :app:testFdroidDebugUnitTest
./gradlew :app:lintStandardDebug :app:lintFdroidDebug
./gradlew :app:assembleDebug
./gradlew :app:connectedStandardDebugAndroidTest
```

## Machine Handoff / Quick Start for AI & Developers
- **Active Development Branch (`staging`)**: Contains all latest features including `feat/feedback-and-crash-reporter` and `feat/maintenance-scheduler`.
- **Production Branch (`main` @ `v1.1.0`)**: Contains `fix/settings-toggles`, `feat/tco-domain-engine`, `feat/tco-interactive-charts`, and `chore/rename-app-motoledger`.
- **Next Planned Roadmap Items**:
  1. **Faster Daily Logging**: Smart pre-fill on `+ Fuel` (last station/grade/unit price), 1-tap quick chips on `+ Cost`, and Android App Shortcuts.
  2. **Vehicle Capital & Depreciation UI**: Expose Purchase Price, Purchase Date, and Current Resale Value fields in the Vehicle editor to feed `TcoCapitalProfile`.
  3. **Phase C Executive PDF Export**: Render `TcoDonutChart` and `TcoStackedMonthlyBarChart` vector graphics directly inside `PdfReportRenderer`.
  4. **Tier 2 Serverless Feedback**: Optional Cloudflare Worker endpoint + Play In-App Review for mass distribution.
For local release signing, copy `keystore.properties.example` to `keystore.properties` (gitignored), point to your private key file (see [docs/RELEASING.md](docs/RELEASING.md)), and run:
```sh
./gradlew :app:assembleStandardRelease
apksigner verify --verbose --print-certs app/build/outputs/apk/standard/release/app-standard-release.apk
```

## License
MotoLedger is free software under the [GNU General Public License, version 3](LICENSE). To share your own build, use the `fdroid` version, because the license does not cover Google's libraries in `standard`. The Tesseract language file in `app/src/fdroid/assets/tessdata/` is from [tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast), under the Apache License 2.0.

## Documentation Index
- [AGENTS.md](AGENTS.md) — engineering invariants
- [docs/RTM.md](docs/RTM.md) — requirements traceability matrix (B01–B09, BR01–BR15, FR-01–FR-25, NFR-01–NFR-14)
- [docs/TEST_REPORT.md](docs/TEST_REPORT.md) — executed commands, test results, JaCoCo coverage, lint, and APK checksums
- [docs/adr/](docs/adr/) — architecture, cryptography, and provider ADRs
- [docs/RELEASING.md](docs/RELEASING.md) — signing key, release steps, moving from 1.x, Google Play answers
- [PRIVACY.md](PRIVACY.md) — privacy policy
- [SECURITY.md](SECURITY.md) — security controls and threat model
- [PROJECT_STATUS.md](PROJECT_STATUS.md), [FEATURE_LOG.md](FEATURE_LOG.md), [ROADMAP.md](ROADMAP.md), [CHANGELOG.md](CHANGELOG.md)
