# Security Policy and Threat Model

## Scope and Offline Architecture
Personal Vehicle Ledger is an offline-first, single-owner Android application with no backend servers, analytics SDKs, or telemetry.

## Implemented Controls (`NFR-06`, `NFR-07`, `NFR-14`)
1. **Least-Privilege Exported Components**:
   - All services and receivers set `android:exported="false"` except `MainActivity` (launcher + `pvl://` deep links), `VehicleLedgerCarAppService` (`androidx.car.app.CarAppService`), Glance `AppWidgetProvider` receivers, and `BootRescheduleReceiver` (`BOOT_COMPLETED` / `TIMEZONE_CHANGED`).
   - `android:allowBackup="false"` and `android:usesCleartextTraffic="false"` are enforced in `AndroidManifest.xml`.
   - `FileProvider` (`exported="false"`, `grantUriPermissions="true"`) scopes sharing to `files/media/`, `files/exports/`, and `cache/shared/`.
2. **Android Auto Host Validation**:
   - `VehicleLedgerCarAppService` allows all hosts only in debug builds (`BuildConfig.DEBUG`) and enforces `androidx.car.app.R.array.hosts_allowlist` in release builds.
3. **Archive & XML Security (`SafeZip` & `GpxCodec`)**:
   - ZIP files are validated by magic bytes (`PK\x03\x04` / `PK\x05\x06`), never file extension.
   - Rejects path traversal (`..`), absolute paths (`/`), backslashes (`\`), Windows drive letters, NUL bytes, duplicate normalized paths, executables (`.apk`, `.dex`, `.so`, `.sh`, `.exe`, `.jar`, `.js`, etc.), entry counts > `50,000`, members > `100 MB`, total uncompressed > `1 GB`, nesting > `2`, and compression ratios > `200:1` (outside a 64 KB small-text allowlist).
   - GPX XML parser rejects `<!DOCTYPE` and `<!ENTITY` declarations and disables external entities before DOM parsing.
4. **Native Backup Encryption (`BackupCrypto`)**:
   - Optional `.pvl.zip` encryption uses `SCrypt` (`org.bouncycastle:bcprov-jdk18on:1.78.1`, `N=16384`, `r=8`, `p=1`, random 16-byte salt) + `AES/GCM/NoPadding` (256-bit key, random 12-byte IV, 128-bit tag, 36-byte header authenticated via GCM AAD).
   - Tampering or wrong passwords fail with `AEADBadTagException` -> `DomainError.CorruptArchive` before touching the database.
5. **Credential Protection (`SecureCredentialStore`)**:
   - Optional API keys (OpenRouteService, custom price feed bearer token) and OAuth tokens are encrypted using an Android Keystore `AES/GCM/NoPadding` key and are excluded from backups and DataStore preferences.

## Vulnerability Disclosure
As a private single-owner repository, report security issues directly to the repository owner and avoid committing personal backups, signing keystores, or credentials.
