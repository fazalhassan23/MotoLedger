# Project Status — MotoLedger (`com.personal.vehicleledger`)

## Review follow-up

[Issue #6](https://github.com/fazalhassan23/motoledger/issues/6) tracks report date boundaries, the operating cost label, cloud backup resilience, and Android version metadata. See the [handoff](docs/issue-6-handoff.md) for implementation and pending verification.

## Machine Handoff Snapshot (2026-12-11)
- **Active Branch:** `fix/6-report-cloud-release` (pushed to `origin/fix/6-report-cloud-release`).
- **Commits Added:**
  - `e9d67ef` — `feat(trips): add live trip tracker page and interactive telemetry map`
  - `1adac4a` — `feat(logs): add smart pre-fill, quick cost chips, clickable timeline, and dynamic shortcuts`
  - `91f0c75` — `feat(garage): add vehicle kind/fuel selectors and Migration(1,2) capital TCO profile`
  - `9750fc8` — `feat(trips): add crash recovery banner, offline place auto-naming, and interactive TripDetail map`
  - `5a7246a` — `feat(reminders): add service completion dialog with actual cost and home progress bar`
  - `38d27c6` — `feat(reports,backup,perf): add vector TCO charts to PDF, SAF auto-backup, LRU media cache, and BN strings`
- **Resume Next on New Machine:** Run full verification (`:core:domain:test :core:domain:jacocoTestReport`, `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`) and deploy to Pixel 7.

## Machine Handoff Snapshot (2026-12-08)
- **Active Development Branch (`staging`):** Includes all features through `feat/maintenance-scheduler` (`c27cc75`) and `feat/feedback-and-crash-reporter` (`4668ac5`).
- **Latest Production Tag (`main` @ `v1.1.0`):** `21b84ad` (includes `fix/settings-toggles`, `feat/tco-domain-engine`, `feat/tco-interactive-charts`, and `chore/rename-app-motoledger`).
- **Latest Verified Suite (on `staging`):**
  - `:core:domain:test`: **59/59 PASS** (`TcoEngineTest`, `MaintenancePresetsTest`, etc.)
  - `:app:testDebugUnitTest`: **13/13 PASS** (includes WorkScheduler delay & FeedbackDiagnostics/CrashReportStore tests)
  - `:app:lintDebug`: **PASS** (0 errors)
  - `:app:connectedDebugAndroidTest`: **5/5 PASS** on Android 14 emulator `pvl_api34` (`e2e_01`–`e2e_05`)
  - `:app:assembleRelease` + `apksigner verify`: **PASS**
- **Next Recommended Feature Branches:**
  1. `feat/quick-logging` — Smart pre-fill on `+ Fuel`, 1-tap chips on `+ Cost`, Android App Shortcuts.
  2. `feat/vehicle-capital-profile` — Purchase price/date/resale fields on Vehicle form feeding `TcoCapitalProfile`.
  3. `feat/tco-enhanced-pdf-export` — Embed Donut & Stacked Monthly vector charts into `PdfReportRenderer`.

---

**Release 1.0.0 Baseline:** (`versionCode = 1`, `com.personal.vehicleledger`)
**Build & Test Status:** GREEN (Phases 1–4 implemented on separate feature branches and merged into `main`; R8 minification & resource shrinking enabled; JVM domain tests, Robolectric/Room integration tests, Android 14 emulator instrumentation E2E tests, signed R8 APK + Play App Bundle `.aab`, live Fuelio sideload verification, and Android lint all passed).

## Summary Metrics (Observed)
- **`:core:domain` Unit Tests:** 53/53 passing (`91.5%` line coverage, `81.9%` instruction coverage via JaCoCo).
- **`:app` Robolectric Integration Tests:** 11/11 passing (`DatabaseAndLedgerTest`, `ImportAndBackupIntegrationTest`, `PdfAndProviderTest`).
- **`:app` Android 14 Emulator E2E Tests (`pvl_api34`):** 4/4 passing (`EndToEndInstrumentationTest`).
- **Signed R8 Release Sideload (`app-release.apk`):** Installed in-place over previous version, cold launch `865 ms`, verified deep links (`pvl://trips`, `pvl://reminders`), Deep Analytics, Glovebox vault, multi-vehicle `.fuelio.zip` SAF import (`Status: PASS`), Cloud Backup PKCE UI, and live Bengali (`বাংলা`) UI with `ZERO_CRASHES_OR_ANRS` in `logcat`.
- **`lintDebug` & `lintVitalRelease`:** 0 errors.
- **Deliverable Artifacts:**
  - `app/build/outputs/apk/debug/app-debug.apk` (`71,881,232` bytes)
  - `app/build/outputs/apk/release/app-release.apk` (`49,682,064` bytes — R8-minified + resource-shrunk, v2 signed & verified by `apksigner`)
  - `app/build/outputs/bundle/release/app-release.aab` (`30,265,666` bytes — signed release bundle)

## Roadmap Phases Delivered
- **Phase 1 (`feat/phase1-core-ux-automation`):** Date-time pickers across Fuel/Cost/Trip forms, Vehicle/Tank/Trip editors, Glance widget synchronization, bi-fuel tank switcher & per-tank running cost comparison, Bluetooth binding & Work Schedule automation UI, trip stop markers, saved route plans, import history, live GPS fallback, and hidden preferences UI.
- **Phase 2 (`feat/phase2-camerax-glovebox`):** Guided CameraX receipt/pump & odometer scanner (`LifecycleCameraController`), bilingual multi-fuel `ReceiptParser` + `parseOdometer`, pinch-to-zoom `MediaLightboxDialog` with share & safe orphan-GC deletion, and Vehicle Glovebox document vault with optional renewal reminders.
- **Phase 3 (`feat/phase3-intelligence-reports`):** Deep Analytics (range filters `30D`/`90D`/`YTD`/`1Y`/`All`, running cost/km, anomaly detection banner, expense category breakdown, Work vs Private tax mileage, station fuel-quality leaderboard, predictive service ETA), branded multi-page PDF dossier with embedded vector charts, Quick Settings `QuickTripTileService`, and Google Drive / Dropbox OAuth2 PKCE cloud backup flow.
- **Phase 4 (`feat/phase4-release-hardening`):** Expanded bilingual English/Bengali (`en`/`bn`) string resources, custom monochrome notification drawables, 100-item large-ledger windowing, R8 code & resource shrinking (`-21.4%` APK reduction) + `.aab` bundle generation.

## Open Physical Hardware & Optional Provider Gates
1. Physical device verification for 60-minute screen-off GPS battery (`NFR-05`), paired car Bluetooth `ACL_CONNECTED`/`DISCONNECTED` (`FR-13`), CameraX live capture on physical optics (`FR-07`), launcher widget pinning & Quick Settings tile toggle (`FR-20`), TalkBack + 200% font scale (`NFR-08`), and Android Auto DHU / car head unit (`FR-21`).
2. Optional live external provider tests if owner configures an OpenRouteService key, HTTPS station price feed, or Drive/Dropbox OAuth2 Client ID in Settings.
