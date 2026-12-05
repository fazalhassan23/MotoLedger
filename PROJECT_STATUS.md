# Project Status — Personal Vehicle Ledger

**Current Release Candidate:** `1.0.0` (`versionCode = 1`, `com.personal.vehicleledger`)
**Build & Test Status:** GREEN (all JVM domain tests, Robolectric/Room integration tests, Android lint, Debug APK, and signed Release APK verified).

## Summary Metrics (Observed)
- **`:core:domain` Unit Tests:** 49/49 passing (`90.8%` line coverage via JaCoCo).
- **`:app` Integration Tests (Robolectric + Room v1):** 8/8 passing (`PRAGMA integrity_check = ok`, Fuelio synthetic full ZIP import + idempotency + conflict resolution, encrypted `.pvl.zip` backup/restore, 9-report PDF generation, provider capability/JSON tests).
- **`lintDebug` & `lintVitalRelease`:** 0 errors.
- **Deliverable APKs:**
  - `app/build/outputs/apk/debug/app-debug.apk` (`71,238,294` bytes)
  - `app/build/outputs/apk/release/app-release.apk` (`63,130,724` bytes, v2 signed & verified by `apksigner`)

## Open Owner Gates
1. Supply and import the owner's real Fuelio `.fuelio.zip` backup to certify 100% real-world reconciliation.
2. Run physical Android device smoke tests (install/upgrade via `adb`, GPS tracking, Bluetooth car trigger, CameraX OCR, Glance widgets, and Android Auto DHU).
3. Configure optional API keys / client IDs in Settings if live OpenRouteService routing, custom station price feeds, or automatic Drive/Dropbox cloud backups are desired.
