# Security

## Reporting a Vulnerability
Do not post personal backups, coordinates, receipts, API keys, or signing keystores in public GitHub issues. Contact the repository owner through a private channel or GitHub Private Vulnerability Reporting if enabled.

## Security & Data Boundaries
- **Untrusted Import Input**: Fuelio `.fuelio.zip` and `.csv` inputs are treated as untrusted. `SafeZip` enforces bounded offsets, expansion size limits, path-traversal (`../`) rejection, header validation, and CRC32 checks before staging or import.
- **Transactional Persistence**: Multi-table fuel, odometer, expense, attachment, and import commits execute atomically inside Room `db.withTransaction` with `PRAGMA foreign_keys = ON`.
- **Credential Storage**: Optional external API keys (OpenRouteService, custom price feed tokens) and Drive/Dropbox OAuth2 PKCE tokens are stored encrypted in Android Keystore via `SecureCredentialStore` and are excluded from `.pvl.zip` backups.
- **Encrypted Backups**: Native `.pvl.zip` backups support optional authenticated `SCrypt + AES-256-GCM` encryption (`BackupCrypto`).
- **Offline-First & Zero Telemetry**: Core ledger, Fuelio migration, analytics, reports, calculator, CameraX receipt/odometer OCR, and manual trips operate 100% offline with zero telemetry or bundled OAuth client secrets.
