# ADR 0002: Cryptography, Native Backups, and Credential Storage

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
Requirements `FR-23`, `FR-24`, `NFR-06`, and `NFR-14` require optional authenticated encryption for `.pvl.zip` archives, tamper detection, exclusion of secrets from backups, and hardware/Keystore-backed protection for any optional API keys or OAuth tokens.

## Decision
1. **Native Backup Envelope (`.pvl.zip`)**:
   - Unencrypted backups contain `manifest.json` (schemaVersion, appVersion, exportedAt, algorithmVersion, counts, entry SHA-256 + byte lengths), UTF-8 JSONL entity files under `data/`, `preferences.json` (non-secret preferences only), and `media/` blobs.
   - Encrypted backups store an unencrypted outer `manifest.json` (`encrypted = true`) plus `payload.enc` wrapped in a `PVLE1` authenticated envelope:
     - KDF: `SCrypt` (`org.bouncycastle:bcprov-jdk18on:1.87`, direct static `SCrypt.generate` with random 16-byte salt, `N = 16384`, `r = 8`, `p = 5`, `dkLen = 32`). The header stores these values, so backups made with the earlier `p = 1` still open. Values that would need more than 64 MB are refused, because the header comes from a file the app can't trust.
     - Cipher: JCA `AES/GCM/NoPadding` with random 12-byte IV, 128-bit authentication tag, and the 36-byte header bound as GCM AAD.
   - Wrong passwords or tampered bytes fail `AEADBadTagException` and return `DomainError.CorruptArchive` before any database mutation.
2. **Pre-Restore Snapshot & Recovery Journal**:
   - Both `NativeBackupEngine` restore and `FuelioImportEngine` `REPLACE` mode save a copy of the current records first and stop if that fails. They record a `recovery_journal` row before staging media or mutating live tables.
3. **Credential Storage (`SecureCredentialStore`)**:
   - Optional API keys (OpenRouteService, custom price feed bearer token) and OAuth tokens are encrypted with an Android Keystore `AES/GCM/NoPadding` 256-bit key (`pvl_credential_master_key_v1`) and stored separately from Room and DataStore so they are never exported in backups.

## Consequences
- Plaintext backups remain inspectable standard ZIP files; encrypted backups require the owner's password with no backdoor recovery.
- BouncyCastle's static `SCrypt.generate` avoids mutating global JCA `Security.addProvider(...)`.
