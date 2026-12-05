# Requirements Traceability Matrix (RTM)

**Status Legend**
- **Implemented & Tested**: Code implemented and verified by automated JVM/Robolectric tests after final edit.
- **Implemented (Device Verification Pending)**: Code implemented, compiled, and lint-clean; requires physical Android device / Android Auto DHU / head unit.
- **Owner-Dependent Gate**: Adapter/engine implemented and tested with synthetic/sanitized fixtures; final acceptance depends on owner-supplied archive or API credentials.

## Business Objectives & Rules
| ID | Description | Implementation | Status |
|---|---|---|---|
| B01 | Single source of truth per vehicle | `VehicleLedgerDatabase`, `LedgerRepository` | Implemented & Tested |
| B02 | Trustworthy metrics (`BigDecimal`, canonical metres) | `Units.kt`, `Consumption.kt`, `Analytics.kt` | Implemented & Tested |
| B03 | Historical migration without silent loss | `SafeZip`, `FuelioMapper`, `FuelioImportEngine` | Implemented & Tested (Synthetic); Owner Archive Pending |
| B04 | Low-friction tracking (<30s entry, shortcuts, widgets) | `HomeScreen`, `FuelFormScreen`, `Widgets`, `shortcuts.xml` | Implemented & Compiled (Usability Trial Pending Device) |
| B05 | Maintenance reminders & recurring schedules | `Odometer.kt`, `Reminders`, `Recurrence`, `ReminderCheckWorker`, `RecurringCostWorker` | Implemented & Tested |
| B06 | Offline analytics, reports, calculator, route planner | `Analytics`, `ReportBuilder`, `PdfReportRenderer`, `TripCalculator`, `StopPlanner` | Implemented & Tested |
| B07 | Privacy & portability (no account, encrypted backup, wipe) | `NativeArchiveCodec`, `BackupCrypto`, `SecureCredentialStore`, `wipeAllData` | Implemented & Tested |
| B08 | Installable, repeatable APK with stable signing | `app/build.gradle.kts`, `apksigner` v2 verified | Implemented & Tested (Device Install Pending) |
| B09 | Full feature parity target | All FR-01–FR-25 implemented; connected/device gates tracked below | In Progress (Device & Owner Gates) |
| BR01–BR15 | All 15 business rules (isolation, dimensions, no double count, provenance, privacy, offline fallback) | Enforced across `:core:domain` & `LedgerRepository` | Implemented & Tested |

## Functional Requirements (`FR-01` – `FR-25`)
| FR | Title | Key Implementation Files | Verification Tests | Status |
|---|---|---|---|---|
| FR-01 | Garage (vehicles, archive, restore, delete preview) | `LedgerRepository.kt`, `MoreScreens.kt` (`GarageScreen`) | `DatabaseAndLedgerTest` | Implemented & Tested |
| FR-02 | Tanks, fuels, dimensional unit isolation | `Units.kt`, `Entities.kt`, `GarageScreen` | `UnitsTest`, `GpxAndArchiveTest` | Implemented & Tested |
| FR-03 | Odometer stream, chronology, reset segments | `Odometer.kt`, `LedgerRepository.kt` | `OdometerTest`, `DatabaseAndLedgerTest` | Implemented & Tested |
| FR-04 | Dashboard & unified timeline | `HomeScreen.kt`, `LogsAndForms.kt` | `EndToEndInstrumentationTest` (`e2e_01`, `e2e_02`) | Implemented & Emulator-Tested |
| FR-05 | Fuel entry, price triangle, full/partial/virtual/missed | `Consumption.kt`, `FuelFormScreen` | `ConsumptionEngineTest`, `PriceMathTest`, `e2e_01` | Implemented & Emulator-Tested |
| FR-06 | Fuel log, middle-edit/delete recalculation | `LedgerRepository.kt`, `LogsScreen` | `DatabaseAndLedgerTest`, `e2e_01` | Implemented & Emulator-Tested |
| FR-07 | Offline receipt recognition (ML Kit Latin + fallback) | `ReceiptParser`, `ReceiptOcrEngine.kt` | `ReceiptParserTest` | Implemented & Tested (Parser); Camera Device Pending |
| FR-08 | Weather enrichment (manual + opt-in Open-Meteo) | `OpenMeteoWeatherProvider.kt`, `FuelFormScreen` | `PdfAndProviderTest` | Implemented & Tested (Sanitized JSON); Live Opt-in Pending |
| FR-09 | Expense & income log, custom categories, receipts | `LedgerRepository.kt`, `CostFormScreen` | `AnalyticsTest`, `DatabaseAndLedgerTest` | Implemented & Tested |
| FR-10 | Recurring costs, Jan 31 clamping, idempotency | `Recurrence`, `RecurringCostWorker`, `RemindersScreen` | `RecurrenceTest`, `DatabaseAndLedgerTest` | Implemented & Tested |
| FR-11 | Reminders (date OR odo), completion + draft, undo | `Reminders`, `ReminderCheckWorker`, `LedgerRepository.kt` | `RemindersTest`, `DatabaseAndLedgerTest` | Implemented & Tested |
| FR-12 | GPS trip recording foreground service & recovery | `TripTrackingService.kt`, `TripsScreens.kt` | `DatabaseAndLedgerTest` (partial unique index) | Implemented (Device Pending) |
| FR-13 | Bluetooth car automation & fallback prompt | `BluetoothTripReceiver.kt`, `BluetoothBindingEntity` | Compiled & Lint-Clean | Implemented (Physical Car Pending) |
| FR-14 | Trip log, detail charts, scrubber, work rules, GPX | `Trips.kt`, `GpxCodec.kt`, `TripDetailScreen` | `TripMathTest`, `GpxAndArchiveTest`, `e2e_04` | Implemented & Emulator-Tested |
| FR-15 | Analytics (weighted ratio, currency isolation, charts+tables) | `Analytics.kt`, `AnalyticsScreen`, `CommonComponents.kt` | `ConsumptionEngineTest`, `AnalyticsTest`, `e2e_02` | Implemented & Emulator-Tested |
| FR-16 | All 9 offline reports (PDF, CSV, plain text, Seller privacy) | `ReportBuilder.kt`, `PdfReportRenderer`, `ReportsScreen` | `NativeBackupAndReportTest`, `PdfAndProviderTest`, `e2e_02` | Implemented & Emulator-Tested |
| FR-17 | Calculator (4 modes, usable reserve range) | `TripCalculator`, `CalculatorScreen` | `CalculatorAndPlannerTest`, `e2e_02` | Implemented & Emulator-Tested |
| FR-18 | Stations & prices (local offline + opt-in Overpass/feed) | `StationRanking`, `StationProviderManager`, `ExploreScreen` | `CalculatorAndPlannerTest`, `PdfAndProviderTest` | Implemented & Tested (Local + Adapter); Live BD Feed Owner-Dependent |
| FR-19 | Route planner & range-based stop recommendations | `StopPlanner`, `OpenRouteServiceProvider`, `ExploreScreen` | `CalculatorAndPlannerTest`, `PdfAndProviderTest` | Implemented & Tested (Offline + Adapter); ORS Key Owner-Dependent |
| FR-20 | Glance Dashboard & Quick Trip widgets + shortcuts | `Widgets.kt`, `shortcuts.xml` | Compiled & Lint-Clean | Implemented (Launcher Device Pending) |
| FR-21 | Android Auto POI service (`CarAppService`) | `VehicleLedgerCarAppService.kt`, `hosts_allowlist.xml` | Compiled & Lint-Clean | Implemented (DHU / Car Head Unit Pending) |
| FR-22 | Fuelio migration (ZIP/CSV/nested pictures/GPX/reconcile) | `SafeZip`, `FuelioMapper`, `FuelioImportEngine` | `FuelioMapperTest`, `GpxAndArchiveTest`, `ImportAndBackupIntegrationTest`, `e2e_03` | Implemented & Emulator-Tested (Synthetic); Real Owner Archive Gate Pending |
| FR-23 | Native `.pvl.zip` backup & restore (AES-256-GCM+SCrypt) | `NativeArchiveCodec`, `BackupCrypto`, `NativeBackupEngine` | `NativeBackupAndReportTest`, `ImportAndBackupIntegrationTest`, `e2e_03` | Implemented & Emulator-Tested |
| FR-24 | Cloud backup (SAF + Drive/Dropbox OAuth PKCE adapters) | `CloudBackupManager`, `CloudBackupWorker`, `BackupImportScreen` | `PdfAndProviderTest` | Implemented (SAF Ready; OAuth Client ID Owner-Dependent) |
| FR-25 | Settings, EN/BN resources, privacy lock, wipe all | `PreferencesRepository`, `SettingsScreen`, `MainActivity` | `e2e_04` (live Bengali locale & capability matrix) | Implemented & Emulator-Tested |

## Non-Functional Requirements (`NFR-01` – `NFR-14`)
| NFR | Requirement | Verification Evidence / Status |
|---|---|---|
| NFR-01 | 100% offline core ledger/migration/reports/trips | Verified via unit & Robolectric tests with zero network |
| NFR-02 | Launch/save performance benchmarks (10k entries) | Not benchmarked on physical device yet |
| NFR-03 | Streaming archive & zip-bomb/size limits | `SafeZip` + `GpxAndArchiveTest` passed |
| NFR-04 | Crash-safe transactions, recovery journal, schema integrity | `DatabaseAndLedgerTest` (`PRAGMA integrity_check = ok`) + `ImportAndBackupIntegrationTest` passed |
| NFR-05 | GPS battery <= 10%/hr physical test | Pending physical device run |
| NFR-06 | Least-privilege manifest, FileProvider, XXE/ZIP-slip defense | `AndroidManifest.xml` audited, `lintDebug` 0 errors, `GpxAndArchiveTest` passed |
| NFR-07 | Opt-in providers, Keystore credentials, wipe all | `SecureCredentialStore`, `SettingsScreen`, `DatabaseAndLedgerTest` |
| NFR-08 | Accessibility (charts with Data Table toggle, labels) | `ChartWithTableToggle` implemented; TalkBack device audit pending |
| NFR-09 | English + Bengali resources (`values-bn/strings.xml`) | Verified live switching on Android 14 emulator (`e2e_04`) |
| NFR-10 | minSdk 26 / targetSdk 34 compatibility | `app/build.gradle.kts`, `lintDebug` clean |
| NFR-11 | Modular Kotlin + non-destructive Room v1 schema export | `app/schemas/.../1.json` generated, 90.8% domain line coverage |
| NFR-12 | Repeatable signed APK & `apksigner` verification | Debug & Release APKs built and verified (`apksigner` v2 pass) |
| NFR-13 | Explicit unavailable/estimated/stale status | Enforced in UI, `StationRanking`, `ProviderCapability` |
| NFR-14 | Optional authenticated `.pvl.zip` encryption | `BackupCrypto` SCrypt + AES-256-GCM verified in unit & integration tests |
