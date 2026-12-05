# Project Status — Personal Vehicle Ledger

**Current Release Candidate:** `1.0.0` (`versionCode = 1`, `com.personal.vehicleledger`)
**Build & Test Status:** GREEN (JVM domain unit tests, Robolectric/Room integration tests, Android 14 emulator instrumentation E2E tests, signed release sideload + airplane mode + upgrade, and Android lint all passed).

## Summary Metrics (Observed)
- **`:core:domain` Unit Tests:** 49/49 passing (`90.8%` line coverage via JaCoCo).
- **`:app` Robolectric Integration Tests:** 8/8 passing.
- **`:app` Android 14 Emulator E2E Tests (`pvl_api34`):** 4/4 passing (`EndToEndInstrumentationTest`).
- **Signed Release Sideload (`app-release.apk`):** Installed, launched in Airplane Mode, verified deep links (`pvl://trips`, `pvl://reminders`), simulated GPS fixes, upgraded in-place (`adb install -r`), `ZERO_CRASHES_OR_ANRS` in `logcat`.
- **`lintDebug` & `lintVitalRelease`:** 0 errors.
- **Deliverable APKs:**
  - `app/build/outputs/apk/debug/app-debug.apk` (`71,665,293` bytes)
  - `app/build/outputs/apk/release/app-release.apk` (`63,130,724` bytes, v2 signed & verified by `apksigner`)

## Open Owner Gates
1. Supply and import the owner's real Fuelio `.fuelio.zip` backup to certify 100% real-world reconciliation.
2. Run physical phone / car tests (`NFR-05` 60-min GPS battery, paired car Bluetooth trigger, CameraX OCR on physical receipts, launcher widget pinning, TalkBack audit, Android Auto DHU/car head unit).
3. Configure optional API keys / client IDs in Settings if live OpenRouteService routing, custom station price feeds, or automatic Drive/Dropbox cloud backups are desired.
