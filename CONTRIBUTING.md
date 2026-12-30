# Contributing

1. **Engineering Rules & Architecture**: Read [AGENTS.md](AGENTS.md), [PROJECT_STATUS.md](PROJECT_STATUS.md), and [docs/RTM.md](docs/RTM.md) before making changes.
2. **Branching & Workflow**:
   - Create short-lived feature or chore branches (`feat/<feature>`, `fix/<issue>`, `chore/<task>`) from `staging`.
   - Use Conventional Commits (`feat(...)`, `fix(...)`, `test(...)`, `docs(...)`, `chore(...)`).
   - Open a PR using `.github/pull_request_template.md` targeting `staging`, and merge with `--no-ff` after verification.
3. **Domain & Database Invariants**:
   - All financial and fuel quantity math must use `BigDecimal` (`MathContext.DECIMAL128`), never `Double`.
   - Distance is stored as canonical integer metres (`HALF_EVEN` rounded once on conversion).
   - Null values represent unknown data and must never be coerced to zero.
   - Room schema updates require explicit `Migration(n, n+1)` + migration tests; never use `fallbackToDestructiveMigration()`.
4. **Privacy & Exclusions**:
   - Never commit personal Fuelio `.fuelio.zip` archives, GPS tracks, receipt photos, keystores (`.jks`), `keystore.properties`, or OAuth client secrets/tokens.
5. **Verification**:
   - Run `:core:domain:test :core:domain:jacocoTestReport`, `:app:testStandardDebugUnitTest`, `:app:testFdroidDebugUnitTest`, `:app:lintStandardDebug`, `:app:lintFdroidDebug`, and `:app:assembleDebug` (plus `:app:assembleRelease` and `apksigner verify` when signing config is present) and record exact observed outputs in [docs/TEST_REPORT.md](docs/TEST_REPORT.md).
