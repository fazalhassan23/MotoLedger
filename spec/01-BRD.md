# BRD — Personal Vehicle Ledger
Version 1.0 | Owner: personal user | Status: proposed

## 1. Business context
Vehicle expense records spread across receipts, GPS logs and reminders are difficult to reconcile. The owner already may have years of Fuelio data, so a replacement must preserve rather than recreate history. The owner wants all publicly documented core and premium capabilities in one privately installed Android app. Feature-equivalence concerns observable outcomes, not Fuelio implementation or exact appearance.

## 2. Objectives and KPIs
| ID | Objective | Acceptance measure |
|---|---|---|
| B01 | Single source of truth per vehicle | Create and retrieve fuel, costs, income, trips, reminders and evidence with correct vehicle associations. |
| B02 | Trustworthy metrics | Golden calculation tests pass; balances and distance/volume totals reconcile to source precision. |
| B03 | Historical migration | Every row/member is imported, duplicate, mapped, archived or explicitly unresolved; zero unreported loss; reimport produces no duplicates. |
| B04 | Low-friction tracking | Quick add accessible from dashboard/shortcut; typical fill-up entry in under 30 seconds in usability trial. |
| B05 | Prevent forgotten services | Date/mileage thresholds, repeating schedule, explicit completion, visible upcoming tasks. |
| B06 | Understand costs and plan journeys | Offline analytics/reports/calculator; route and prices available when configured and supported. |
| B07 | Privacy and portability | No account, telemetry or forced cloud; owner-controlled exports, restores and deletion. |
| B08 | Installability and continuity | Tested APK, repeatable build, stable signing identity and update without data loss. |
| B09 | Full feature parity target | All listed in-scope features implemented; provider-dependent acceptance is separately tracked with test evidence and blockers. |

## 3. Stakeholders and actors
- Owner: sole operator, controls vehicle records, backup locations, permissions, providers and preferences.
- Android platform: permissions, location/Bluetooth, notifications, storage, background execution and in-car host.
- Optional external providers: station POIs/prices, routing, weather, Drive/Dropbox, map tiles. No dependence for bookkeeping.
- AI coding agent: implements requirements, reports evidence, maintains repository and delivers APK; cannot claim acceptance on owner's behalf.

## 4. Scope and boundaries
In scope: vehicle garage, multiple fuels and tanks, dashboard/timeline, odometer, fuel log, cost log/income, recurring expenses and maintenance, GPS/manual trips, trip categories and odometer update, maps and prices, favorites, station addition/correction, route expense planner, calculations, weather enrichment, offline receipt recognition, reports/charts, shortcuts/widgets/floating control, Android Auto, ZIP/CSV/GPX backup/import/export, optional Google Drive/Dropbox, settings, privacy/security. Android-native equivalents of applicable iOS behaviors (e.g., progress notification). No ads, paywall, account or fleet backend.

Out of scope: copying proprietary code/UI/assets, shared Fuelio community or station data, changing its entitlement, iOS APK equivalent, Apple CarPlay/iCloud integrations, fleet/team tenancy, real-time multi-device conflict sync, OBD-II diagnostics, insurance advice, navigation guidance, tax filing. Optional future capabilities require explicit approval; not substitutes for parity.

## 5. Business processes
1. Configure vehicle/tank units → optionally import history → reconcile records → choose active vehicle.
2. At pump: enter or scan receipt → validate odometer, fuel, price and fill status → optionally add station/weather/photo → save → recompute affected intervals → update dashboard/reminders → enqueue optional backup.
3. Service: record expense and optional recurrence → reminder due → mark complete → create editable cost draft → advance next due anchors on confirmation.
4. Trip: start manually or authorized Bluetooth event → GPS foreground service → pause/resume → stop → review route, distance and costs → optionally propose odometer update → save/export.
5. Plan: select origin/destination/route options → obtain route from lawful provider → filter stations on corridor → estimate required fuel/expense and stops → show assumptions and data age.
6. Migrate: choose file → discover content → map vehicles/units/categories → preview → snapshot current data → commit → reconcile → retain or resolve unknown records.
7. Recovery: choose native backup → validate version/checksums → preview → replace or cancel → atomic restore → verify totals and media → restore notification schedules only after success.

## 6. Business rules
- BR01 Every ledger record belongs to exactly one vehicle. Archives remain queryable. Active vehicle selection does not transfer records.
- BR02 Fuel, mass, gas volume and electrical energy are dimensionally distinct. Never sum mixed dimensions as a single consumption statistic.
- BR03 Ledger purchases and estimated fuel consumed are distinct; no double count of fuel costs or estimated trip costs in actual spending.
- BR04 A full fill is an anchor, not inherently a measured consumption interval. Missing history breaks interval validity.
- BR05 Source financial values preserved with decimal precision. Unknown cost is null, free fuel is zero; currencies not silently converted.
- BR06 Odometer observations are chronological; corrections/backdating/reset are explicit; existing records must never be overwritten merely by adding a trip.
- BR07 Date and odometer reminder triggers are independent, due if either configured threshold is reached; recurring anchors use actual completion.
- BR08 Templates and reminders do not count as actual expenses until occurrence recorded; income is distinguished from expense.
- BR09 GPS/receipt/weather/station lookup are optional, consent-based. No continuous tracking outside a trip. No covert uploads.
- BR10 Imported IDs, unknown fields and raw values preserved; user owns data; restore must be reversible until commit.
- BR11 Third-party prices must display source, timestamp and currency/unit; absence or stale data never masquerades as live.
- BR12 Every feature included without app purchase; external provider charges may still apply; do not hide limitations.
- BR13 Separate archival and destructive deletion, with confirmation and pre-delete backup recommendation.
- BR14 No automatic odometer mutation from estimated trips without explicit setting/approval; retain audit source.
- BR15 User-provided source archives are not test artifacts in public repositories.

## 7. Assumptions, dependencies, risks
| Risk | Impact | Mitigation / exit condition |
|---|---|---|
| Undocumented export variations | Lost or mismapped data | Real owner's export, versioned adapters, preview, raw archive, reconciliation. |
| Fuelio does not publish all paid entitlements | Hidden minor features | Evidence matrix, owner-supplied observed settings if needed; track unverified features separately. |
| Price dataset coverage in Bangladesh | No live station prices | Local price ledger; configurable licensed provider; mark unavailable, never scrape Fuelio. |
| Android background policies/OEM restrictions | Auto-start fails or GPS drops | Foreground service, companion association where compatible, explicit notification fallback, physical-device tests. |
| Android Auto host restrictions | Sideload APK not visible in production car | Supported POI templates, developer host/DHU testing, disclose host validation and distribution requirements. |
| Cloud authentication and API credentials | Direct backup not ready | SAF export/import to document providers; opt-in OAuth adapter; real provider smoke test before claim. |
| API cost/licensing and routing coverage | Feature blocked by external service | Cost-free core, configurable providers, budget limits and manual alternatives. |
| Signing key loss | Cannot update APK | Owner retains private key offline; no committing signing secrets; backup instructions. |
| Long GPS histories / large ZIP | Memory exhaustion | streaming import, limits, disk checks, batch writes, indexing. |

## 8. Release acceptance
P0 migration and calculations first; P1 complete local vehicle management; P2 connected planning, widgets and automotive features. Priorities are implementation order, not permission to omit features. Owner accepts final only after requirements traceability, device evidence, source code, repeatable build and APK. Provider limitations may be accepted as documented exceptions, never as implemented/verified functionality. No binding schedule or cost estimate assumed.
