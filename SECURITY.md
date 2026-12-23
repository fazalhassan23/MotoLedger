# Security

## Reporting a Vulnerability
Do not post personal backups, coordinates, receipts, API keys, or signing keystores in public GitHub issues. Contact the repository owner through a private channel or GitHub Private Vulnerability Reporting if enabled.

## Security & Data Boundaries
- **Untrusted Import Input**: Fuelio `.fuelio.zip` and `.csv` inputs are treated as untrusted. `SafeZip` enforces bounded offsets, expansion size limits, path-traversal (`../`) rejection, header validation, and CRC32 checks before staging or import.
- **Transactional Persistence**: Multi-table fuel, odometer, expense, attachment, and import commits execute atomically inside Room `db.withTransaction` with `PRAGMA foreign_keys = ON`.
- **Credential Storage**: Optional external API keys (OpenRouteService, custom price feed tokens) and Drive/Dropbox OAuth2 PKCE tokens are stored encrypted in Android Keystore via `SecureCredentialStore` and are excluded from `.pvl.zip` backups.
- **App lock (known limit)**: While a file, photo or folder picker opened by the app is showing, the app stays unlocked for up to two minutes. Pressing Home or Recents or turning the screen off locks it at once. Another app that opens over the picker, such as from a notification, does not: going back within the two minutes finds the app unlocked. Android does not tell an app when this happens.
- **Encrypted Backups**: Native `.pvl.zip` backups support optional authenticated `SCrypt + AES-256-GCM` encryption (`BackupCrypto`).
- **Offline-First & Zero Telemetry**: Core ledger, Fuelio migration, analytics, reports, calculator, CameraX receipt/odometer OCR, and manual trips operate 100% offline with zero telemetry or bundled OAuth client secrets.
