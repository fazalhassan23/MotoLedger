# Contributing Guidelines

## Branching and Commits
- Use feature/fix/docs branches (`feature/FR-xx-short-name`, `fix/...`, `docs/...`) when collaborating via PRs; keep `main` green.
- Use Conventional Commits (`feat(domain): ...`, `feat(app): ...`, `fix(import): ...`, `docs: ...`) with concise explanations of why changes were made.
- Never commit personal Fuelio backups, signing keystores (`*.jks`, `*.keystore`, `keystore.properties`), build artifacts (`*.apk`), or local `.toolchain/` binaries.

## Verification Gates
Before committing or merging any change:
```sh
. ./env.sh
./gradlew :core:domain:test :core:domain:jacocoTestReport
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```
- Pure calculation and migration rules belong in `:core:domain` with `BigDecimal` arithmetic (never `Double` for money) and deterministic tests.
- Multi-table Room mutations must run inside `db.withTransaction { ... }` and preserve `PRAGMA foreign_keys = ON`.
- Update `docs/RTM.md`, `FEATURE_LOG.md`, `CHANGELOG.md`, and `docs/TEST_REPORT.md` in the same change.
