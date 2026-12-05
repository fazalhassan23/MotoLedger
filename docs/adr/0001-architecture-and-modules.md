# ADR 0001: Architecture, Modules, and Data Boundaries

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
The specification (`03-SRS.md` §1) requires pure-Kotlin domain logic independent of Android, Room/SQLite persistence implementing all 33 tables in `spec/schema.sql`, Jetpack Compose Material 3 UI, background workers, Glance widgets, and Android Auto POI integration.

## Decision
1. **Two-module Gradle structure (`:core:domain` + `:app`)**:
   - `:core:domain` is a pure Kotlin JVM module (`kotlin("jvm")`) containing dimensional unit math, odometer validation, `ConsumptionEngine`, `Analytics`, `TripMath`, `WorkRule`, `TripCalculator`, `StationRanking`, `StopPlanner`, `ReceiptParser`, `CsvParser`, `FuelioCsvReader`/`FuelioMapper`, `GpxCodec`, `SafeZip`/`FuelioArchiveScanner`, `NativeArchiveCodec`/`BackupCrypto`, and `ReportBuilder`.
   - `:app` isolates platform layers by package (`data/db`, `data/`, `importexport/`, `providers/`, `tracking/`, `widgets/`, `car/`, `ui/`), wired through an explicit `AppContainer` dependency graph without runtime reflection overhead.
2. **Room v1 Schema Parity**:
   - All 33 tables from `spec/schema.sql` are modeled in `Entities.kt` with `exportSchema = true` (`app/schemas/`) and `PRAGMA foreign_keys = ON`.
   - Composite foreign keys (`(vehicle_id, id)` on `tank`, `odo_segment`, `odo_observation`) are backed by explicit unique indices.
   - The partial unique index `only_one_active_session` on `tracking_session(singleton)` is created and maintained in `RoomDatabase.Callback` (`onCreate` / `onOpen`), since Room `@Index` annotations cannot express `WHERE` predicates.
   - All multi-table mutations execute inside `db.withTransaction { ... }` in `LedgerRepository`, `FuelioImportEngine`, and `NativeBackupEngine`.

## Consequences
- Pure calculations run in seconds on the JVM with 90%+ line coverage via JaCoCo.
- Room schema migrations from v1 forward will be strictly non-destructive and verified against exported schemas.
