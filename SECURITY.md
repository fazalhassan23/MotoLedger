# Security

## Reporting a Vulnerability
Do not post personal backups, coordinates, receipts, API keys, or signing keystores in public GitHub issues. Contact the repository owner through a private channel or GitHub Private Vulnerability Reporting if enabled.

## Security & Data Boundaries
- **Untrusted Import Input**: Fuelio `.fuelio.zip` and `.csv` inputs are treated as untrusted. `SafeZip` enforces bounded offsets, expansion size limits, path-traversal (`../`) rejection, header validation, and CRC32 checks before staging or import. The size limit covers a ZIP and every ZIP inside it together. GPX files that declare entities are refused in any text encoding.
- **Transactional Persistence**: Multi-table fuel, odometer, expense, attachment, and import commits execute atomically inside Room `db.withTransaction` with `PRAGMA foreign_keys = ON`.
- **Credential Storage**: Optional external API keys (OpenRouteService, custom price feed tokens) and Drive/Dropbox OAuth2 PKCE tokens are stored encrypted in Android Keystore via `SecureCredentialStore` and are excluded from `.pvl.zip` backups. Cloud sign-in accepts only the answer to the request the app sent itself (PKCE and a one-time `state`).
- **App lock**: Resetting settings keeps it on. It can only be turned off from the lock screen when the phone has no screen lock left.
- **Replacing records**: Restoring a backup and "Replace my garage" save a copy of the current records first and stop if they can't. The copy stays in the app's private storage until the next one, and "Delete all data" removes it.
- **Temporary copies**: Scanned pictures and files prepared for sharing are deleted after a day, and by "Delete all data" together with the last crash report.
- **Build**: The Gradle download is checked against its published SHA-256.
- **App lock (known limit)**: While a file, photo or folder picker opened by the app is showing, the app stays unlocked for up to two minutes. Pressing Home or Recents or turning the screen off locks it at once. Another app that opens over the picker, such as from a notification, does not: going back within the two minutes finds the app unlocked. Android does not tell an app when this happens.
- **Encrypted Backups**: Native `.pvl.zip` backups support optional authenticated `SCrypt + AES-256-GCM` encryption (`BackupCrypto`).
- **Offline-First & Zero Telemetry**: Core ledger, Fuelio migration, analytics, reports, calculator, CameraX receipt/odometer OCR, and manual trips operate 100% offline with zero telemetry or bundled OAuth client secrets.
