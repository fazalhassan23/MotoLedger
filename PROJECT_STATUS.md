# Project Status — Personal Vehicle Ledger

**Current Release Candidate:** `1.0.0` (`versionCode = 1`, `com.personal.vehicleledger`)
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
