# AGENTS.md — Repository Engineering Rules

1. **Scope and Integrity**: Original, offline-first MotoLedger Android app (`applicationId` `io.github.fazalhassan23.motoledger`, code namespace `com.personal.vehicleledger`). Do not copy Fuelio code, branding, assets, or proprietary endpoints. Do not commit secrets, keystores, signing passwords, or personal user backups.
2. **Domain & Math Invariants**:
   - All financial and fuel quantity arithmetic uses `BigDecimal` (`MathContext.DECIMAL128`), never `Double`.
   - Distance is stored in canonical integer metres (`HALF_EVEN` rounded once on conversion).
   - Null values represent unknown data and are never coerced to zero.
   - Dimensionally incompatible units (`kg` vs `m³`, `L` vs `kWh`) cannot be mixed or converted without explicit density/conditions.
3. **Database & Storage**:
   - Room v2 implements all 33 tables from `spec/schema.sql` (with explicit `MIGRATION_1_2`) with `PRAGMA foreign_keys = ON`.
   - Never use `fallbackToDestructiveMigration()`; future schema updates require explicit `Migration(n, n+1)` + migration tests.
   - Multi-table mutations execute inside `db.withTransaction`.
4. **Providers & Fallbacks**:
   - Core ledger, migration, backups, analytics, reports, calculator, and manual trips must work 100% offline with zero API keys.
   - External providers (weather, POIs, routing, cloud OAuth, live price feeds) must report explicit capability status (`READY`, `NOT_CONFIGURED`, `OPT_IN_DISABLED`, `OFFLINE`, `UNSUPPORTED`) and never fabricate live data.
5. **Verification**:
   - Run `:core:domain:test :core:domain:jacocoTestReport`, `:app:testStandardDebugUnitTest`, `:app:testFdroidDebugUnitTest`, `:app:lintStandardDebug`, `:app:lintFdroidDebug`, and `:app:assembleDebug` (and `:app:assembleRelease` + `apksigner verify` when signing config is present) and record exact observed outputs in `docs/TEST_REPORT.md`.
