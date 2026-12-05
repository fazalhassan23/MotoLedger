# Roadmap — Personal Vehicle Ledger

## Completed Engineering Milestones
- **M0 Foundation**: Multi-module Gradle Kotlin DSL (`:core:domain` + `:app`), Android SDK 26–34, Material 3 Compose shell with adaptive navigation, Room v1 33-table schema (`exportSchema = true`), ADRs (`0001`–`0003`), JaCoCo coverage.
- **M1 Ledger & Migration**: `ConsumptionEngine` (full/partial/virtual/missed/excluded distance/burned fuel cost), `PriceMath`, `Odometer` chronology & reset segments, `FuelioImportEngine` (streaming safe ZIP/CSV/nested `pictures.data`/GPX/provenance/reconciliation), `NativeBackupEngine` (`.pvl.zip` + optional AES-256-GCM+SCrypt), `MediaStoreManager`.
- **M2 Offline Parity**: `Reminders` + `Recurrence` (end-of-month clamping + atomic completion/undo), `TripTrackingService` (foreground GPS + `LocationManager` fallback + `TripMath`), `WorkRule`, `Analytics` + accessible Canvas charts with Data Table toggle, `ReportBuilder` + `PdfReportRenderer` (all 9 FR-16 reports), `TripCalculator`, offline ML Kit `ReceiptOcrEngine`.
- **M3 Connected & Platform Parity**: `OpenMeteoWeatherProvider`, `StationProviderManager` (local + Overpass + custom HTTPS feed), `OpenRouteServiceProvider`, `CloudBackupManager` (SAF + Drive/Dropbox PKCE adapters), `BluetoothTripReceiver`, Glance widgets (`DashboardWidget`, `QuickTripWidget`), `VehicleLedgerCarAppService` (Android Auto POI templates).

## Remaining Owner Acceptance Gates (M4 Sign-off)
1. **Owner Real Fuelio Backup Validation**: Import the owner's actual `.fuelio.zip` full backup (with photos & trip logs) and sign off on the reconciliation report.
2. **Physical Device & Head-Unit Verification**:
   - 60-minute screen-off GPS battery & lock-screen trip test on target Android phone.
   - Paired car Bluetooth `ACL_CONNECTED` / `ACL_DISCONNECTED` automation test on target OEM OS.
   - CameraX / printed & Bengali receipt OCR trial on device.
   - Android Auto Desktop Head Unit (DHU) and/or physical car head-unit test.
3. **Optional External Credentials**: Supply ORS API key, lawful Bangladesh fuel price feed URL (if available), or Drive/Dropbox OAuth client IDs if live connected modes are desired.
