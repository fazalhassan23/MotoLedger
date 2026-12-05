# Personal Vehicle Ledger — Android implementation package
**Version:** 1.0 specification | **Research cut-off:** 2026-12-05 | **Status:** proposed, not implemented

This package specifies an original, offline-first Android application inspired by publicly described Fuelio features (free and paid), with user-owned data migration and a sideloadable APK. No Fuelio binaries, code, branding, proprietary endpoints or datasets are required. All features in this application are available to the owner without subscription. It is not an official Fuelio product.

## Read in order
1. `01-BRD.md` — objectives, scope, risks and business requirements.
2. `02-PRD.md` — detailed functional requirements, UX and acceptance criteria.
3. `03-SRS.md` — algorithms, contracts, architecture and quality requirements.
4. `04-DATA-MODEL.md` and `schema.sql` — relational design and executable reference DDL.
5. `05-FUELIO-IMPORT.md` — migration contract, security, mapping, reconciliation.
6. `06-AGENT-INSTRUCTIONS.md` — execution plan, repository governance, APK build and gates.
7. `07-TEST-PLAN.md` — acceptance tests and traceability.
8. `08-RESEARCH.md` — evidence, confirmed vs proposed behavior and outstanding validation.
9. `fixtures/` — synthetic CSV test inputs, expected outcomes (not genuine Fuelio exports).

## Non-negotiable release gates
- Accurate per-tank calculations and correct handling of partial/missed fills, odometer resets, and currencies.
- Transactional migration from the owner's real, anonymized or locally processed full Fuelio backup, with counts/totals and attachment/route reconciliation. No silent loss. A fixture-based importer is not proof of universal compatibility.
- Core functions work with airplane mode on, without any API credentials, and without account registration.
- Actual debug or locally signed release APK, installation and device smoke test. No claim of completion without build evidence.
- External-provider features must be implemented with explicit capability status, not fabricated data. Live price coverage, route routing/traffic, weather, direct cloud APIs, and Android Auto production host acceptance depend on external data, credentials or platform rules. User may need to configure them; preserve manual fallback.

Working product name: Personal Vehicle Ledger (change if desired). Kotlin/Compose/Room chosen for Android-native lifecycle and Bluetooth/GPS reliability. Bangladesh-friendly defaults (BDT, km, L, Asia/Dhaka); per-vehicle settings override them. No server needed for single-owner use; optional integrations are adapters. iOS-only presentation (CarPlay, iCloud and Live Activities) is not an Android delivery requirement; implement analogous Android functions where applicable.
