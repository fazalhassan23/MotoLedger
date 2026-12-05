# Personal Vehicle Ledger (`com.personal.vehicleledger`)

An original, offline-first Android vehicle bookkeeping, fuel economy, maintenance, trip logging, migration, and backup application built with Kotlin, Jetpack Compose Material 3, Room SQLite, Glance Widgets, and Android for Cars App Library.

## Key Capabilities
- **100% Offline Bookkeeping (No Account, No Ads, No Paywall)**:
  - **Garage & Multi-Tank**: Unlimited vehicles, archival/restore, destructive delete preview + orphan media cleanup, multi-tank & mixed fuel dimensions (`L`/`US gal`/`UK gal`, `kg`, `m³`, `kWh`) with dimensional safety (`BigDecimal` `MathContext.DECIMAL128`, canonical integer metres).
  - **Odometer & Fuel Engine**: Chronological odometer stream with explicit reset segments (`odo_segment`), full/partial/virtual/missed fills, excluded distance, price-triangle solver, discounts, and opening/intermediate weighted burned-fuel cost estimation.
  - **Costs, Income & Recurrence**: Expense vs income separation, custom categories, receipt attachments, recurring cost templates with end-of-month clamping (`Jan 31 -> Feb 28/29 -> Mar 31`), and date/odometer reminders with atomic completion + cost drafts.
  - **Trips & Automation**: Foreground GPS tracking (`TripTrackingService` with `FusedLocationProviderClient` + `LocationManager` fallback), manual trips, pause/resume gap safety, route/speed/altitude charts with scrubber, work-hours auto-classification (including overnight windows), GPX 1.1 import/export, and opt-in Bluetooth car bindings.
  - **Analytics, Calculator & Reports**: Currency-isolated charts with Data Table toggles, 4-mode calculator, and all 9 FR-16 reports (including Seller privacy redaction and Tax/Mileage disclaimer) exported as paginated PDF, spreadsheet-safe CSV, or plain text.
  - **Migration & Backups**: Security-hardened Fuelio `.fuelio.zip` / CSV / GPX / `pictures.data` importer with preview, conflict review, provenance tombstones, and reconciliation report; native `.pvl.zip` backups with optional `SCrypt` + `AES-256-GCM` encryption.
- **Opt-In External Providers (Explicit Capability Status, Zero Fabricated Data)**:
  - Open-Meteo current & historical weather (`OpenMeteoWeatherProvider`)
  - Overpass / OSM station discovery & configurable HTTPS price feeds (`StationProviderManager`)
  - OpenRouteService directions (`OpenRouteServiceProvider`) + offline `StopPlanner`
  - Android SAF + Google Drive (`appDataFolder`) / Dropbox OAuth2 PKCE (`CloudBackupManager`)
  - Bundled offline ML Kit Latin receipt OCR (`ReceiptOcrEngine`)

## Build & Verification
```sh
. ./env.sh
./gradlew :core:domain:test :core:domain:jacocoTestReport
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
```
For local release signing, copy `keystore.properties.example` to `keystore.properties` (gitignored), point to your private JKS keystore, and run:
```sh
./gradlew :app:assembleRelease
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

## Documentation Index
- [AGENTS.md](AGENTS.md) — engineering invariants
- [docs/RTM.md](docs/RTM.md) — requirements traceability matrix (B01–B09, BR01–BR15, FR-01–FR-25, NFR-01–NFR-14)
- [docs/TEST_REPORT.md](docs/TEST_REPORT.md) — executed commands, test results, JaCoCo coverage, lint, and APK checksums
- [docs/adr/](docs/adr/) — architecture, cryptography, and provider ADRs
- [SECURITY.md](SECURITY.md) — security controls and threat model
- [PROJECT_STATUS.md](PROJECT_STATUS.md), [FEATURE_LOG.md](FEATURE_LOG.md), [ROADMAP.md](ROADMAP.md), [CHANGELOG.md](CHANGELOG.md)
