# Feature Log — Personal Vehicle Ledger

| ID | Feature | Scope | Status | Evidence | Blockers / Notes |
|---|---|---|---|---|---|
| FR-01 | Garage & Vehicles | Unlimited vehicles, archive/restore, delete preview, media GC | Implemented & Tested | `DatabaseAndLedgerTest`, `GarageScreen` | — |
| FR-02 | Tanks, Fuels & Units | Multi-tank, dimensional isolation, round-trip conversions | Implemented & Tested | `UnitsTest`, `GpxAndArchiveTest` | — |
| FR-03 | Odometer Stream | Chronology checks, backdate recompute, reset segments | Implemented & Tested | `OdometerTest`, `DatabaseAndLedgerTest` | — |
| FR-04 | Dashboard & Timeline | Vehicle switcher, economy trend, monthly spend, merged timeline | Implemented & Compiled | `HomeScreen`, `LogsScreen` | Device UI smoke pending |
| FR-05 | Fuel Entry | Price triangle, discount, full/partial/virtual/missed, excluded dist | Implemented & Tested | `ConsumptionEngineTest`, `PriceMathTest`, `FuelFormScreen` | — |
| FR-06 | Fuel Log | Search/filter, middle edit/delete segment rebuild | Implemented & Tested | `DatabaseAndLedgerTest`, `LogsScreen` | — |
| FR-07 | Offline Receipt OCR | ML Kit Latin + EXIF rotation + consistency ranker + fallback | Implemented & Tested (Parser) | `ReceiptParserTest`, `ReceiptOcrEngine` | CameraX physical receipt test pending; Bengali requires manual edit |
| FR-08 | Weather Enrichment | Manual + opt-in Open-Meteo forecast/archive | Implemented & Tested (JSON) | `PdfAndProviderTest`, `OpenMeteoWeatherProvider` | Opt-in live network call pending |
| FR-09 | Expense & Income Log | Custom categories, expense vs income, receipts | Implemented & Tested | `AnalyticsTest`, `DatabaseAndLedgerTest` | — |
| FR-10 | Recurring Costs | Monthly anchor clamping, idempotent occurrences, forecast separation | Implemented & Tested | `RecurrenceTest`, `DatabaseAndLedgerTest` | — |
| FR-11 | Reminders | Date/odo OR triggers, snooze, completion+draft, undo | Implemented & Tested | `RemindersTest`, `DatabaseAndLedgerTest` | Notification delivery pending device |
| FR-12 | GPS Trip Recording | Foreground service, Fused+LocationManager, pause/resume/recover | Implemented & Compiled | `TripTrackingService`, `DatabaseAndLedgerTest` | Physical lock-screen GPS test pending |
| FR-13 | Bluetooth Automation | Car MAC bindings, connect/disconnect, fallback notification | Implemented & Compiled | `BluetoothTripReceiver` | Physical car BT test pending |
| FR-14 | Trip Log & Detail | Manual/GPS trips, route/speed/alt charts, scrubber, work rules, GPX | Implemented & Tested | `TripMathTest`, `GpxAndArchiveTest`, `TripDetailScreen` | — |
| FR-15 | Analytics & Charts | Currency-isolated totals, weighted average, Canvas charts + tables | Implemented & Tested | `AnalyticsTest`, `AnalyticsScreen` | — |
| FR-16 | 9 Offline Reports | Seller redaction, tax disclaimer, operating cost, paginated PDF, CSV, text | Implemented & Tested | `NativeBackupAndReportTest`, `PdfAndProviderTest` | #6 date preset and operating cost validation pending |
| FR-17 | Fuel Calculator | 4 solve modes, reserve-aware range, history defaults | Implemented & Tested | `CalculatorAndPlannerTest`, `CalculatorScreen` | — |
| FR-18 | Stations & Prices | Local CRUD/favorites/prices + Overpass + custom feed adapter | Implemented & Tested (Local/JSON) | `CalculatorAndPlannerTest`, `PdfAndProviderTest` | Live BD price feed not configured |
| FR-19 | Route Planner | ORS adapter + offline manual distance & StopPlanner | Implemented & Tested (Offline/JSON) | `CalculatorAndPlannerTest`, `PdfAndProviderTest` | Live traffic unsupported; ORS requires owner key |
| FR-20 | Widgets & Shortcuts | Glance Dashboard & Quick Trip widgets + deep links | Implemented & Compiled | `Widgets.kt`, `shortcuts.xml` | Launcher device check pending |
| FR-21 | Android Auto | Cars App Library POI list, nav handoff, release host validator | Implemented & Compiled | `VehicleLedgerCarAppService` | DHU / car head unit test pending |
| FR-22 | Fuelio Migration | Safe ZIP/CSV/pictures.data/GPX/provenance/reconciliation | Implemented & Tested (Synthetic) | `FuelioMapperTest`, `GpxAndArchiveTest`, `ImportAndBackupIntegrationTest` | Real owner `.fuelio.zip` acceptance gate pending |
| FR-23 | Native Backup | `.pvl.zip` JSONL+media, optional SCrypt+AES-256-GCM, atomic restore | Implemented & Tested | `NativeBackupAndReportTest`, `ImportAndBackupIntegrationTest` | — |
| FR-24 | Cloud Backup | SAF document provider + Drive/Dropbox OAuth2 PKCE adapters | Implemented & Tested (Config/JSON) | `PdfAndProviderTest`, `CloudBackupManager`, `CloudBackupTest` | #6 refresh and Dropbox pagination validation pending. Live OAuth requires configured client IDs. |
| FR-25 | Settings, Privacy & Help | Themes, EN/BN, privacy mode, biometric lock, wipe all, help | Implemented & Compiled | `SettingsScreen`, `MainActivity`, `strings.xml` | Device UI smoke pending |
