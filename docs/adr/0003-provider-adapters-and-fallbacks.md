# ADR 0003: External Provider Adapters and Offline Fallbacks

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
The specification (`01-BRD.md`, `02-PRD.md`, `03-SRS.md`, `08-RESEARCH.md`) prohibits fake live data, stubbed providers masquerading as live services, or unauthorized scraping of Fuelio endpoints.

## Decision
1. **Explicit Capability Matrix (`ProviderCapability`)**:
   - Every optional integration exposes one of `READY`, `NOT_CONFIGURED`, `OPT_IN_DISABLED`, `OFFLINE`, or `UNSUPPORTED`.
2. **Implemented Real Adapters**:
   - **Weather (FR-08):** `OpenMeteoWeatherProvider` uses Open-Meteo `forecast` (recent) and `archive` (historical > 2 days) endpoints only when opted-in; never substitutes today's forecast for past events.
   - **Stations & Prices (FR-18):** Local station CRUD, favorites, and user price history are 100% offline. `StationProviderManager` adds opt-in Overpass (`amenity=fuel`) POI discovery and an HTTPS custom JSON price-feed adapter; Bangladesh live station prices are explicitly marked `NOT_CONFIGURED` unless a lawful feed URL is supplied.
   - **Routing (FR-19):** `OpenRouteServiceProvider` queries ORS `/v2/directions/driving-car/geojson` using an owner-supplied API key in `SecureCredentialStore`, marks live traffic `UNSUPPORTED`, and preserves the offline manual-distance `StopPlanner`.
   - **Cloud Backup (FR-24):** Android SAF works zero-config with installed Drive/Dropbox apps; `CloudBackupManager` implements Google Drive (`appDataFolder`) and Dropbox REST + PKCE helpers requiring owner-supplied OAuth client IDs (zero embedded secrets). Direct cloud backup retries one HTTP 401 after refreshing the access token if the app holds a refresh token. A rejected refresh requires reconnection. Dropbox listing requests follow cursors up to 100 pages and surface failures instead of showing a partial listing.
   - **Trip map (FR-14):** `OnlineTripMap` shows OpenFreeMap streets with MapLibre after the user agrees. The route, pins and position are layers of that map, never a drawing on top with its own scale. The offline trail is shown while the map is off, loading or unavailable. Consent is stored per provider, so changing the provider asks again.
   - **Receipt OCR (FR-07):** Offline Latin text recognition (ML Kit in the `standard` version, Tesseract in `fdroid`) + EXIF normalization + `ReceiptParser`; Bengali/blurry receipts fall back cleanly to editable manual entry.

## Consequences
- Every bookkeeping, migration, reporting, analytics, and manual trip workflow operates cleanly in airplane mode with zero credentials.
