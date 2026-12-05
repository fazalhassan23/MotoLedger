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


---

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


---

# PRD — Product and functional requirements
Version 1.0 | All functionality unlocked | Native Android

## 1. Experience principles
Offline and fast; progressive permissions; readable numbers and units; original Material 3 design; dark/light/system/dynamic themes; support phone and tablet, portrait and landscape. Default home shows active vehicle and quick actions. Never require setup of APIs to enter records. Global vehicle switch, date filters, search, empty/loading/error states and clear save/cancel. Show derived metrics as unavailable until data is valid. Avoid hiding unsupported functions; identify missing configuration with actionable help.

## 2. Navigation and screen contract
Bottom nav: Home, Logs, Trips, Explore, More. Logs has Fuel, Costs and Timeline tabs. Explore has stations/map and route planner. More contains Garage, Reminders, Analytics, Reports, Calculator, Backup/Import, Settings, Help. Deep links for widget quick-add, reminder detail and trip controls. Search by note/title/station, category, date, amount range and vehicle where relevant; paging; scroll state restored after edits. Use date range defaults current month for costs, all-time for log, current week for trips; preserve filters on revisit. Forms have field-level errors and unsaved changes guard. All lists support details, edit/delete with confirmation, and share/export where applicable. No screen depends on networking except explicit provider lookup.

## 3. Functional requirements with acceptance criteria
IDs are stable; each criterion is numbered AC1, AC2, etc. Tests are named `TC-<FR ID>-<AC>-<case>`; see test plan. Priority P0 first, P1 second, P2 last; all are final scope unless specifically marked optional/external.

### Garage and configuration
**FR-01 Garage (P0)** — create, rename, edit, archive, restore, delete and reorder unlimited vehicles. Fields name, type (car, motorcycle, van, truck, other), make, model, year, VIN, plate, insurance reference, description, photo, acquisition/initial odometer optional, active flag, currency, distance and consumption units, default vehicle. AC1: switch between two vehicles and see isolated data. AC2: archive hides from active selector but history/reports remain. AC3: destructive delete previews affected records and requires confirmation; backup supported. AC4: blank optional fields remain null.

**FR-02 Tanks, fuels and units (P0)** — one or more configurable tanks (at least dual); fuel grades petrol/gasoline, octane, diesel, ethanol/E85, LPG, CNG, LNG, electric, hydrogen/custom if compatible; flex blend per fill. Units km/mi, L/US gal/UK gal, kg, m³, kWh; economy reciprocal/direct formats, currency per transaction, trip rates. Tank capacity optional, usable reserve optional, measured level support. AC1: unit conversions round-trip within precision. AC2: disallow incompatible volume/mass/energy conversion without explicit density/conditions; show per-dimension data. AC3: different per-tank units supported; change display unit never rewrites original quantity. AC4: custom fuel label and disabled tank preserved in historical records.

**FR-03 Odometer (P0)** — central chronological observation stream from fuel, costs, manual reading and approved trips; support replacements/reset via explicit segment offset and audit; exclusion distance for off-fuel/trailer/other tank as applicable. AC1: later date with lower reading warns and blocks until reset or correction; backdated valid entry recomputes neighbors. AC2: latest timestamped valid reading determines reminder progress, not maximum raw odometer. AC3: same reading allowed, zero distance yields no consumption.

### Dashboard and ledger
**FR-04 Dashboard and timeline (P1)** — vehicle picker, latest and weighted average economy, improvement arrow (direction correct for reciprocal units), last fuel price/time, current and previous month fuel and other expense totals, overdue count, recent activity, nearest/cheapest/top-rated station and regional average by fuel/radius when available. Timeline merges logs/trips by month, date and stable ordering. AC1: totals agree with analytics for same filters. AC2: absent network/data states distinct from zero. AC3: timeline detail returns to current position.

**FR-05 Fuel entry (P0)** — date/time/timezone, vehicle, tank, fuel grade, odometer and unit, amount/unit, per-unit price, total, discount (amount or percent), full/partial/virtual fill, estimated before/after level, missed previous fill, excluded distance, station text/link, city, location, notes, attachments, weather. Two of quantity/unit price/total can derive third; editable values preserve raw; handle taxes/discounts without overwriting source. Save draft; duplicate warning. AC1: save offline with amount/odometer and absent price; preserve zero price. AC2: full/partial/missed/virtual states produce correct intervals (SRS). AC3: inconsistent numeric inputs prompt resolution, imported mismatch retained flagged. AC4: station/attachment/weather not required. AC5: unit override on form converts correctly and retains original.

**FR-06 Fuel log (P0)** — paged chronological records, full/partial/missed indicators, per-entry distance, efficiency, cost/km, purchase total, maps and location filter, edit/delete/backdated recalculation. Filter tank/grade, search note/location, share a record. AC1: first full fill alone shows no interval; completed segment is identifiable from both endpoint details. AC2: edits invalidate and recalculate adjacent intervals, deletion warns if affects history. AC3: map includes only valid recorded locations; no remote location sharing except explicitly configured map requests.

**FR-07 Receipt recognition (P1, premium equivalent)** — CameraX/photo picker; offline text recognizer bundled; parse date/time, station, fuel amount/unit, unit price, total, discounts/currency where recognized; support ambiguous candidates, confidence flags and manual correction. Keep receipt attachment if chosen. AC1: known printed fixture yields expected candidate amount/price/total; user confirms before save. AC2: blurry/Bengali/unsupported script or mismatch falls back to editable form, not guessed numbers; optional Bengali-capable offline OCR evaluated and documented. AC3: no upload by default; image rotated/downsized for OCR, original retained if permitted.

**FR-08 Weather enrichment (P2, premium equivalent)** — optional manual temperature/conditions plus provider-based current or historical observation at fill time/location; store source, timestamp, C/F display, status; never substitute today's weather for past. AC1: offline entry saves regardless of provider. AC2: imported weather raw preserved; unknown fields visible in import details. AC3: opt-in network lookup with minimal coordinates/time and clear provider identity.

### Costs and maintenance
**FR-09 Expense and income log (P0)** — category/title, date/time, optional odometer, amount, currency, income/expense, vendor/place, notes, receipt attachments; default categories service, repairs, tyres, oil, insurance, registration, tax, parking, toll, wash, accessories, finance, other; customizable icons/colors/order; category archive and reassign. Link maintenance reminder. AC1: monthly gross expense, income and net shown separately, fuel counted once. AC2: category edit preserves records; archive category doesn't destroy history. AC3: imported zero, income, negative source values and templates are handled explicitly, not silently filtered. AC4: attach/view/remove photo and export evidence.

**FR-10 Recurring costs (P1)** — template for monthly/annual/custom interval, cost category, vehicle, expected amount, date anchor, optional reminder, status; preview occurrences, explicit auto-post option off by default or review draft; cancel/pause and edit future occurrences only. AC1: monthly Jan 31 clamps to last day in Feb and returns to anchor day in March. AC2: retry/schedule cannot duplicate occurrence key. AC3: unpaid forecast excluded from actual spending. AC4: imported recurrence flags preserved and no retroactive auto-post without confirmation.

**FR-11 Reminders (P1)** — by date, odometer or either, configurable warning days/km, repeat months/distance, categories, progress bar, daily notification time, mute vehicle, due/upcoming/overdue/completed list, snooze. Complete with current date/odometer, schedule next due, optional editable new cost draft copied from original, history. AC1: either threshold triggers due; unknown mileage shows no fabricated progress. AC2: repeated completion schedules from actual completion and no duplicate event. AC3: notifications permission denied leaves in-app badges; reboot/timezone changes reschedule safely. AC4: creation from cost form and from reminders both work; undo completion with history safeguards.

### Trips
**FR-12 Trip recording and controls (P1)** — manual start/stop/pause/resume with foreground location service, persistent notification controls, lock-screen and quick widget; optionally floating trip icon with explicit overlay permission or safe in-app alternative. Select vehicle before start, at most one active session. Capture timestamped GPS samples, accuracy, speed, altitude, distance, stops, duration, active/moving time. AC1: screen locked and app background, route continues on supported physical device. AC2: no sampling while paused or idle; service interruption shows recovery/discard choice. AC3: permissions denied or revoked causes safe fallback/manual trip. AC4: no double sessions after duplicate events.

**FR-13 Bluetooth automation (P2)** — select paired car device, map to vehicle, connection starts session only with opt-in and OS permission; disconnect stop or pause, reconnection resume within configured grace, debounce, ignore non-selected devices. If Android blocks background start, actionable notification to start. AC1: selected car triggers exactly one trip, unrelated headset does not. AC2: disconnect/reconnect follows chosen policy. AC3: test current OS and OEM restrictions and disclose unsupported host/device cases; no deceptive always-on service. Optional motion-triggered start using activity recognition only with permission and supported execution path (Android equivalent of iOS driving detection).

**FR-14 Trip log and detail (P1)** — manual date/start/end/distance/duration, GPS route map, start/end labels, max/average speed, altitude and speed charts, colored route, stops, scrubber cursor, filter by category/date/distance/vehicle, edit/delete, notes, work/private/custom tags and working hours auto-classification. Weekly/monthly summary distance/time/trip counts, fixed or historical fuel rate, per-trip cost snapshot, export CSV/GPX/PDF/text. Optional odometer proposal with provenance and no double count. AC1: manual trip works without GPS. AC2: recorded trip distance excludes gaps and paused jumps, playback aligns map/chart. AC3: work rule handles overnight hours and weekday selection; manual override retained. AC4: imported route summary and GPX match associated trip or remain unmatched with review. AC5: trip estimate not counted as actual fuel cost.

### Analytics and reports
**FR-15 Analytics (P1)** — fuel total, fill count, min/max fill, best/worst/latest/weighted average efficiency; distance total/daily/monthly, fuel unit price chart, fuel cost, other costs, income/net, monthly and category breakdown, per-distance expenditure, fuel-vs-other; compare periods, per-vehicle/tank and garage currency groups, filter range. Map history optional. AC1: same fixtures give same totals regardless of chart aggregation. AC2: weighted economy is ratio of sums, not mean of ratios; exclude invalid segments. AC3: no division by zero; mixed currencies/dimensions separate. AC4: charts have accessible data-table equivalent and labeled units/time buckets.

**FR-16 Reports (P1)** — Seller, Custom (fields/categories/date range/include/exclude amounts), Cost of Ownership, Annual Summary, Fuel Efficiency, Maintenance History, Tax/Mileage, Weekly Trip Summary and Trip Log; preview, printable PDF, plain text and CSV when tabular, share through Android share sheet. Seller redacts private details by default; mileage report includes category, dates, start/end optional, distance/rate and totals with disclaimer not tax advice. AC1: report header vehicle/date/currency/unit and generation date; totals match filtered source. AC2: PDF opens offline and paginates, includes no unwanted location/price/VIN. AC3: income, actual vs estimated separated, unknown dates/costs marked. AC4: no empty reports silently treated as zero.

**FR-17 Calculator (P1)** — solve trip cost, range, required fuel, efficiency; derive from last or weighted historical values and unit price (last/average/manual); choose tank, currency and units; allow overrides. AC1: 300 km at 8 L/100 km needs 24 L, at 125 BDT/L costs 3000 BDT. AC2: invalid inputs show error; no cross-dimension arithmetic. AC3: range uses usable fuel above reserve, not full capacity if known level available.

### Map, prices and route planning
**FR-18 Stations and prices (P2, external for live data)** — map/list/favorites, search city/address/name, fuel type/radius, nearest/cheapest/top-rated/popular/updated-today filters, services/brand, price age/source, regional average, color-coded pins, cashier-style numeric input, station detail, add/correct/like and visit count, manual price history; update local price from fill with opt-in. Provider adapter for licensed official/community feeds; local likes/popularity identified as personal unless provider supplies aggregation. AC1: local favorites and prices work offline, no fake prices/ratings. AC2: external lookup uses configured source, timestamps, units and currency. AC3: missing price excludes from cheapest ranking, stale labeled. AC4: submission remains local unless user explicitly consents and an authorized community endpoint exists; no Fuelio access. AC5: map styles and optional traffic layer reflect actual provider capabilities.

**FR-19 Route planning and stop recommendation (P2, premium equivalent, external routing)** — origin/current location, destination and optional waypoints; fastest/shortest/economical alternatives, avoid highways/tolls/countries when supported, show polyline, ETA/distance, fuel amount and cost estimates, station corridor, price filters and favorites, average on route, range-based stops using tank capacity/current level/reserve; override consumption, price, rate, range. AC1: route input can be manual if location denied. AC2: calculate estimates from route geometry/distance and user parameters; distinguish estimated vs actual prices/tolls. AC3: stops feasible under range model, gaps flagged, route choices not fabricated. AC4: if provider unsupported avoidance show unsupported instead of silently ignoring. AC5: no network offline route planner may use manually entered distance or explicitly cached route, not live ETA.

### Quick access and in-car
**FR-20 Widgets and shortcuts (P2)** — launcher quick add, trip start/pause/stop; dashboard, fuel consumption and weekly trip widget; per-vehicle selection and refresh after writes; actionable deep links. AC1: widget shows correct active or pinned vehicle, survives process restart. AC2: safe lock-screen/privacy settings, no data displayed if privacy mode. AC3: trip state consistent across widget and app. AC4: floating control optional permission, avoid overlay while driving if unsafe.

**FR-21 Android Auto (P2, host-dependent)** — use Android for Cars App Library POI templates; stations list/map/details/prices, search, navigation handoff, trip controls, simplified add-fill, fuel/cost/reminder list where host templates allow; parked-only entry where required. AC1: DHU tests show station and permitted trip actions. AC2: host constraints documented, no arbitrary phone UI mirrored. AC3: no promise that sideload app appears on production head unit; actual head unit test or explicitly blocked. AC4: safe fallback to phone when parked. Apple-specific features excluded.

### Data ownership and application settings
**FR-22 Fuelio migration (P0)** — choose ZIP/.fuelio/CSV or multi-file exports from SAF; parse sections, nested media archive, trip files/GPX where recognized, preserve source IDs/units/time/currency, map unknown codes, preview rows, counts/totals and conflicts, append/merge or replace with backup, idempotent, reconcile. AC1: real owner full backup with all available data accounted for; no silent drops. AC2: rerun produces no new duplicates; source row changes conflict-reviewed. AC3: malformed input or cancel leaves live DB unchanged. AC4: media correctly linked using type and IDs, unknown files recoverable. See import spec.

**FR-23 Native backup and restore (P0)** — versioned full archive including all entities, source provenance, files/GPX, settings excluding secrets, optional encrypted backup; manifest checksums, atomic restore; selective CSV/GPX export, share. AC1: exported → fresh install → restore equals source counts/totals/hashes. AC2: corrupt archive, wrong password, insufficient storage safe failure. AC3: preview before replace, recovery journal. AC4: CSV supports quoted multiline notes, formula-safe spreadsheet mode and raw interchange mode.

**FR-24 Cloud backups (P2, credentials-dependent)** — manual SAF save/open via available Drive/Dropbox document providers, plus direct OAuth providers for automatic backup on changes (debounced) and scheduled/manual backup; private app folder, retention, last-success, retry, status. AC1: local tracking unaffected by no connection. AC2: if direct integration configured, authenticated upload/download and fresh-device restore verified; revoked token prompts reauthorization. AC3: no blind multi-device overwrite; explicit replace/merge restore. AC4: no secrets in archives; optional encrypted backup supported. Distinguish backup vs sync.

**FR-25 Settings/privacy/help (P1)** — locale, timezone, unit defaults, currency, theme, chart units, notifications, trip device, data providers, accessibility, permission status, privacy lock (optional biometric), export/delete all, attribution/licenses, app/version/build, onboarding skip/import. AC1: unit/theme change updates display not ledger. AC2: denial leaves manual features usable. AC3: reset preferences not records; wipe requires explicit confirmation and cancels background work. AC4: offline help explains algorithms, backups, provider limitations and migration.

## 4. Product release sequence
P0 = usable ledger plus validated migration. P1 = complete offline product. P2 = connected/automated/automotive parity; not a future wishlist. A release candidate requires completion of all local features and documented external verification. Requirements above intentionally include fields/workflows inferred from public export structures; exact proprietary UI/algorithm not claimed. See research and SRS for evidence and independent design decisions.


---

# SRS — System and engineering requirements
Version 1.0 | Design authority for this project, not a description of Fuelio internals

## 1. Architecture and technology
Native Kotlin Android app; Jetpack Compose Material 3, Room/SQLite, coroutines/Flow, lifecycle ViewModels, Navigation Compose, DataStore preferences, WorkManager for deferrable maintenance/backup jobs, CameraX and bundled offline text recognition, Android location APIs (FusedLocationProvider when available, platform LocationManager fallback), Bluetooth/CompanionDeviceManager when supported, Glance widgets, Android for Cars App Library. Use Gradle Kotlin DSL, version catalog, supported JDK/AGP/Kotlin/Compose combination validated at implementation time, minSdk 26 (Android 8), compile/target latest stable SDK compatible with libraries and host at build time. Record exact pinned versions and lock dependencies. Do not invent future library versions. Use a supported map SDK (e.g. MapLibre) with licensed tile sources/attribution; optional routing/geocoding/weather clients configured independently. No backend by default. Local files in app-private storage; Android Storage Access Framework (SAF) for import/export. Use Android Keystore for secrets, not shared preferences plaintext; no embedded provider secrets.

### Module boundaries
- `:app`: app entry, navigation, dependency assembly, permissions, release flavors and manifest.
- `:core:model`: IDs, typed quantity, Money, chronology, domain result/error types.
- `:core:domain`: pure Kotlin calculations, validation, odometer rules, reminders, recurrence, route/ranking and report aggregation. No Android dependency; JVM tests.
- `:core:data`: Room entities/DAO, mappers, repositories, transaction runner, migration/exported schema, data store, media.
- `:core:importexport`: streaming archive/CSV/GPX readers, versioned adapters, staging/reconciliation, native archive and reports.
- `:core:providers`: maps/geocode/routing/station prices/weather/cloud/OCR contracts, real adapters and capability states. Fake implementations only in tests/debug fixtures visibly labeled.
- `:feature:garage`, `:feature:ledger`, `:feature:maintenance`, `:feature:trips`, `:feature:analytics`, `:feature:explore`, `:feature:settings`: screens, feature ViewModels and use cases; merge if overhead excessive; preserve dependency directions.
- `:platform:tracking`, `:platform:widgets`, `:platform:car`: lifecycle integration isolated from domain, not duplicate business logic.

Domain has no provider/data/UI dependencies; repository interfaces define observable state and commands. Single source of truth Room; no mutable singleton vehicle or cross-screen business rules. UI uses unidirectional state/events, SavedStateHandle and structured concurrency; no blocking main thread. Background work retries only transient failures; cancellation propagates; idempotency keys for recurring costs/backup and importer. Use dependency injection (Hilt or explicit constructors) consistently. Document tradeoffs in ADRs.

## 2. Data invariants and representations
- UUID string primary keys generated locally. UTC epoch millis for instant where known; store source local date-time, IANA zone/offset, precision (DATE or MINUTE/SECOND), raw strings for import. No made-up midnight ordering for ambiguous same-day records: stable source ordinal + owner mapping, mark date-only. Display/aggregate using event local date (not current device timezone retroactively).
- Distances canonical metres as integer; original raw decimal + unit retained. Round once on canonical conversion, HALF_EVEN at documented scale. Odometer normalized to nondecreasing logical metres via segment offset. Use BigDecimal for money and units; canonical decimal TEXT (validate in domain, never SQLite float SUM for monetary correctness). Amount canonical units by dimension: L, kg, m³, kWh. Currency ISO 4217; do not infer currency from device locale on import without confirmation. No exchange-rate mixing. Price per canonical unit as BigDecimal; preserve original quantity/unit and price fields. Null != 0. Use display rounding only; round final payable amount using currency fraction digits when computed, preserve source amounts exactly as provided.
- Coordinate pair both null or valid [-90,90], [-180,180]; GPS accuracy nonnegative. Storage sizes bounded. Notes arbitrary UTF-8 with newline. Attachment SHA-256 and safe relative path; no source-controlled file path execution. Only actual ledger events contribute actual costs. Calculation outputs derived/cache tagged with algorithm version, rebuilt after dependent mutations, not source truth. Foreign keys on; delete policies and restore transaction required. See DDL and data dictionary.

## 3. Calculation engine (normative independent design)
### ALG-01 unit conversions
1 mile = 1609.344 m; 1 US gallon = 3.785411784 L; 1 imperial gallon = 4.54609 L. 1 km = 1000 m. Canonical L/100km = 100*Q_l/D_km; km/L = D_km/Q_l; US MPG = (D_km/1.609344)/(Q_l/3.785411784); UK MPG uses 4.54609. kWh/100km, kg/100km, m³/100km use same direct ratio of corresponding dimension. Reciprocal km/kWh, km/kg, km/m³ where selected. Zero denominator → null, not infinity. No conversion kg ↔ m³ without explicit fuel density and reference conditions; no petrol ↔ kWh equivalent by default. Prices per displayed unit converted inversely (price per gallon / litres per gallon = price per litre). Record conversion errors as validation, never silently truncate source.

### ALG-02 full tank intervals
Sort fills by logical odometer chronology using timestamp/source ordinal, per vehicle/tank (not per fuel grade unless separate tank). Maintain anchor A = last known full (or virtual level). For each following fill B, if missed_previous flag, reset anchor and cumulative quantities; if B is full or valid virtual anchor it can become a fresh anchor, no interval across missing event. For partial without known level, accumulate amount after A; no consumption until next anchor. At B with known post-fill level:
- D = logical_odo(B) - logical_odo(A) - sum(non-overlapping excluded distance for intervals after A through B).
- Q = sum(amount of entries after A including B) + post_level(A) - post_level(B). If both full and same capacity: Q = sum after A, without requiring capacity. If virtual endpoints require known compatible capacity/levels. If capacity changes/odometer segment unresolved, break series or mark estimated, do not bridge unconfirmed change.
- Full state sets level = capacity when known; unknown full endpoints same stable tank still valid. Before-level given: post = before + amount; after-level given: post = after; percentage * capacity/100. Check 0 ≤ level ≤ capacity (small tolerance for metered overfill; require user correction/confirm). Conflicting before/after flagged. Do not infer TankCalc encoding from numbers alone.
- D>0 and Q>0 required; otherwise invalid with reason. Mark virtual intervals ESTIMATED, full intervals MEASURED (full-tank assumption), missed/invalid OPEN or INVALID. At each closing anchor store segment from A to B, advance A=B; exclude initial purchase in Q but include it in spending. Display efficiency associated with start anchor for parity with observed exports, with interval dates clearly shown and detail also on closing anchor. Weighted overall = sum Q / sum D for eligible segments; show measured and optional estimated filters. Use positive effective D; no average of per-fill ratios.
- Bi-fuel: per tank interval distance is total vehicle distance unless owner explicitly records excluded/other-fuel distance. Display as apparent per-tank consumption if simultaneous or unknown fuel use; no claim of engine-specific mileage without allocation. Avoid summing distances across tanks; vehicle distance comes from odometer stream. Flex-fuel mixed grade same tank can calculate combined compatible volume, grade-specific metrics only when supported by known allocation. EV charging with SOC % uses virtual-level estimate of usable battery kWh; charging energy bought includes losses, label wall energy not battery output; no false precise SOC accounting when inconsistent.

Examples (km/L): A full at 1000km buys 40L (opening), partial at 1200 buys 10L, B full at 1500 buys 30L. Q=40, D=500, 12.5 km/L or 8 L/100km. Next full 1800 buys 24L with missed flag -> invalid, anchor at 1800. Next full 2100 buys 30L -> 10 km/L. Virtual A at 50% of 50L (25L), B after 200 km buys 20L and ends at 60% (30L): Q=15L, 7.5 L/100km. Excluded distance 50km on first 500km segment gives D=450, 8.888... L/100km.

### ALG-03 actual spend vs estimated burned fuel
Fuel transaction total if entered authoritative; compute amount * price less discount when price is pre-discount, distinguish gross/net. If two provided compute missing field, never apply discount twice; if all provided and difference above currency minor unit + measurement rounding tolerance, show conflict and require authoritative choice for manual entry. Import both and mark discrepancy. Net effective unit price = paid / amount, null if quantity zero or price missing. Expense ledger positive amounts with direction EXPENSE/INCOME (native); imported negative raw signs and isIncome flag conflict explicitly reviewed. Gross spending = sum fuel net purchase + actual expense; income separately; net = gross - income. No purchase cost derived from consumption again. Exclude unknown amounts from sum, report incomplete count.
Fuel cost per distance (reference parity for consecutive full fills): estimate burned cost using opening fill net unit price * Q / D. A buys 40L at 100/L, B after 500km buys 40L at 120/L: fuel burned cost=4000, 8/km; purchase at B=4800. For intervals with partial fills use independent documented approximation: opening and intermediate purchase effective rates weighted by quantities purchased before closing anchor, then multiplied by Q; if known level and reliable opening inventory valuation, optional more precise method with ADR. Do not imply exact tank inventory or exact Fuelio internal partial pricing. Missing rates/currency mismatch -> no estimate, unless user provides explicit rate; store model and assumptions. Separate total actual spend per distance using same period and odometer coverage. Cross-boundary segment date attribution: default closing event for interval aggregate with note, display start/close; optional prorating by distance not asserted accurate. Period distance = logical odometer difference within selected known boundary observations, label coverage dates/partial; do not invent unobserved mileage. Trip estimates store rate/method and snapshot, recalculable only explicit action; no double count of actual spend.

### ALG-04 reminders and recurring costs
For configured date threshold T and warning Wd: due if today ≥ T, urgent if today ≥ T-Wd; for distance threshold M and warning Wm: due if latest valid logical odo ≥ M, urgent if ≥ M-Wm; OR across configured triggers, severity highest. Unknown odo no mileage status, date still works. Progress = (current - anchor)/(target-anchor), clamp 0..1; if anchor unknown show remaining only. Repeat from actual completion date/logical odo, month arithmetic clamp end-of-month; save completion snapshot and next schedule atomically, one completion per occurrence. Cost template monthly recurrence anchor day preserved across clamping; unique (templateId, occurrenceLocalDate); worker proposes occurrence only, unless opt-in autopost. Actual cost posting idempotent; no historic catch-up without explicit preview. Notifications grouped daily, no duplicate per vehicle/date/status; in-app truth independent from worker timing. Recompute on every odometer update.

### ALG-05 GPS trip recording
State machine IDLE → STARTING → RECORDING ↔ PAUSED → FINALIZING → REVIEW → SAVED/DISCARDED; interruptions → RECOVERABLE; transitions serialized via persisted session and mutex/DB constraint. At most one active session. Location foreground service with user-visible notification; declare `location` type and required permissions for target SDK. Capture point timestamp, lat/lon, accuracy, speed, altitude, elapsedRealtime, segment index. Suggested defaults sample 5s/10m moving, adaptive stationary; configurable accuracy threshold 50m and gap 120s; filter duplicates/out-of-order, reject impossible jump using conservative configurable vehicle speed + accuracy; do not reject real high-speed points without flag. Use haversine or geodesic length of accepted consecutive points in same segment; no cross-gap/pause bridge. Stop detection configurable radius/duration, label approximate. Active duration excludes pause; moving duration based on speed/stationary threshold; average speed = distance/active time, moving avg labeled separately; max speed from valid samples. Altitude smoothed for chart, original preserved. Use monotonic clocks for elapsed duration, epoch for wall timestamps. Store chunks transactionally; crash/reboot presents recovery, no phantom auto resume. Route rendering decimates for display, preserves accepted original points. Manual trips use declared distance/duration; no invented polyline. On odometer update propose latest anchor + distances only if trip intervals nonoverlap and not already covered by actual reading; user reviews proposed new observation. Bluetooth debounce, association mapping and grace period documented; Android 12+ foreground-start rules and Android 14+ while-in-use location limits can block automatic start; companion API and explicit permission when eligible, otherwise user-tap notification fallback. No bypass. Test battery saver and OEM policies.

### ALG-06 station and route estimates
Nearby station distance uses geographic distance, labeled straight-line unless routing provider gives road distance. Deduplicate by provider/id or manually confirmed local station. Sort numeric price only among same fuel/unit/currency and valid nonstale price; show unknown prices separately. Area average = arithmetic mean latest eligible per station, not all observations. Price freshness default 24h for crowd, configurable/provider policy; display exact timestamp. Route corridor uses minimum distance to polyline within chosen corridor and candidate projection distance along route; actual detour calculated only when provider supports it. Route alternatives: shortest by distance, fastest by ETA, economical by estimated fuel price/cost plus known tolls; label fallback if no toll/traffic data. Q_needed = D_km * rate_per_km; cost = Q * effective price. Usable fuel = current level minus reserve (or user-assumed full minus reserve); max leg = usable/rate. Recommend farthest feasible known station with selected price/detour tradeoff, update remaining level after assumed refill; for no reachable station flag gap; never promise real availability. Optional dynamic programming minimizes estimated price/stop/detour under tank constraints; no routing/availability guarantee. Show assumptions and source age, route cache timestamp. Offline calculator independent of routing.

### ALG-07 OCR and reports
OCR parse locale-specific decimal separators, currency, volume and price labels; rank candidates by consistency (Q*P approx total), not blindly first number; avoid card numbers and dates confused with amounts. All extracted fields require review; confidence only if supported by engine, otherwise qualitative candidate. Never save without confirm. PDF via Android PdfDocument or compatible library; deterministic pagination, font support for chosen locales, repeat table header, no clipping, explicit filters/currency/unit/calculation model/source coverage; text CSV UTF-8 with proper quoting and optional spreadsheet-safe escaping. Seller report excludes VIN/plate/coordinates/notes/prices by default unless toggled. Use no web service for reports.

## 4. Service contracts (local interfaces; no invented public REST API)
```kotlin
interface FuelLedger { fun observe(vehicleId: String, filters: FuelFilters): Flow<List<FuelEntry>>; suspend fun save(command: FuelCommand): DomainResult<String>; suspend fun delete(id: String): DomainResult<Unit> }
interface ConsumptionEngine { fun calculate(tank: Tank, entries: List<FuelEntry>): List<ConsumptionSegment> }
interface ImportEngine { suspend fun inspect(source: ImportSource): ImportPreview; suspend fun commit(plan: ApprovedImportPlan): ImportResult; suspend fun cancel(sessionId: String) }
interface BackupEngine { suspend fun export(target: DocumentTarget, options: BackupOptions): BackupResult; suspend fun inspect(source: ImportSource): RestorePreview; suspend fun restore(plan: ApprovedRestore): RestoreResult }
interface StationProvider { suspend fun nearby(request: NearbyRequest): ProviderResult<List<Station>>; suspend fun prices(ids: List<String>): ProviderResult<List<PriceObservation>> }
interface RoutingProvider { suspend fun routes(request: RouteRequest): ProviderResult<List<RouteAlternative>> }
interface WeatherProvider { suspend fun observation(location: GeoPoint, at: Instant): ProviderResult<WeatherObservation> }
interface CloudBackupProvider { suspend fun upload(archive: LocalArchive): ProviderResult<RemoteBackup>; suspend fun list(): ProviderResult<List<RemoteBackup>>; suspend fun download(id: String): ProviderResult<LocalArchive> }
```
Illustrative signatures; define DTOs with explicit canonical units/currency/date and sealed results. Domain errors: Validation(field/code), Conflict(existing/candidate), PermissionDenied, NotConfigured, UnsupportedCapability, Offline, Stale, RateLimited, ProviderError, CorruptArchive, InsufficientSpace, Cancelled, Internal. External calls explicit TLS timeouts (connect 10s, read 30s, configurable), bounded exponential backoff with jitter only for idempotent operations, honor Retry-After, limit cache/TTL, no fake fallback. Provider credentials supplied via configuration/secure login, not committed. Use official documented endpoints only. Add provider contract tests and capability matrix; use actual provider response in smoke test before claiming live integration.

## 5. Non-functional requirements and measurable gates
| ID | Requirement / target | Verification |
|---|---|---|
| NFR-01 | Offline all ledger, settings, reports, local backup/import, manual trips, calculator, history analytics; no account | airplane-mode E2E |
| NFR-02 | Cold launch target ≤2s, save common entry ≤500ms p95, list initial page ≤1s on named midrange reference phone with 10k entries | benchmark 30 runs, record device/build and dataset; not claimed yet |
| NFR-03 | Stream archive and media; 250MB representative backup imports without OOM; 1GB configurable extracted cap and free-space precheck; progress/cancel | instrumentation memory/profile tests, report results |
| NFR-04 | No data loss on process kill, disk full, crash/reboot or interrupted restore; SQLite transactions, migration tests, media journal | fault injection at staging, commit, finalization |
| NFR-05 | GPS battery target ≤10%/hour on chosen phone screen off (device dependent), no sampling outside active trip | 60min physical test record OS/conditions, optimize and disclose |
| NFR-06 | Security: no exported components except intentional deep links/car service, scoped URI grants, safe XML parser, archive limits, no plaintext secrets, no analytics SDK | manifest review, static scan, malicious fixture tests |
| NFR-07 | Privacy: least privilege, opt-in external requests, route/receipt data local, delete all and cloud deletion instructions, redacted logs | network audit and permission tests |
| NFR-08 | WCAG-inspired: 48dp targets, TalkBack labels, contrast, font scale 200%, RTL-ready layouts, no color-only metrics, chart table | accessibility review on device |
| NFR-09 | Locale-sensitive UI, source-safe parsing, per-vehicle units, currency, timezone; default English and Bengali-ready resources | locale/date/decimal fixture tests |
| NFR-10 | Support Android 8+ as build allows; test min SDK and recent stable APIs plus actual owner phone; adapt to scoped storage, notifications/Bluetooth/FGS | emulator/device matrix and manifest audit |
| NFR-11 | Maintainable modular code, testable calculations, deterministic builds, no destructive Room migration, dependencies reviewed/licensed | CI gate, migration tests, ADRs, SBOM |
| NFR-12 | APK install and upgrade retain data/signature; user-controlled signing, SHA256 and verification | adb install and upgrade test, apksigner output |
| NFR-13 | Unknown values distinguish unavailable, invalid, estimated, stale; no provider simulation in release UI | UX and E2E tests |
| NFR-14 | Backups authenticated encryption optional; default unencrypted clearly marked, no secrets; restore integrity checks | cryptographic and tamper tests |

## 6. Android permissions and lifecycle
Request at feature entry, never bulk on startup: coarse/fine location for maps and trips, notifications for reminders/tracking on API 33+, Bluetooth connect/scan only if needed on API 31+, foreground service location and type permissions, activity recognition only if enabled, background location only if genuinely needed for supported auto-start and explained, camera via CameraX or system capture, photo picker/SAF rather than broad storage. Overlay permission optional only for floating icon. Revoke → disable associated automation, preserve records. WorkManager not used for live GPS; boot receiver reschedules eligible reminder/backup work, not unlawful start of location service. Android Auto production acceptance and regional sideload rules must be checked on actual target device; developer testing is not production distribution approval. Use official car templates, host safety constraints and host validation; never disable validation in release.

## 7. Native archive contract
Own extension `.pvl.zip` (or documented name), ZIP manifest JSON (`schemaVersion`, `appVersion`, `exportedAt`, entry names/hash/length, counts by entity, units/algorithm version, encrypted flag), canonical data as UTF-8 JSONL per entity, media/GPX and optionally retained source data, preferences excluding secrets. UUID references portable. Validate manifest/version and SHA-256 before stage, then FK/reference validation. For optional encryption use well-reviewed authenticated encryption envelope (AES-256-GCM + random salt/nonce, password KDF scrypt or Argon2id with bounded parameters, authenticated metadata; use library; no custom crypto), document format and recovery limitations. Temp archive in private directory, atomic write/rename or SAF write + verify; cancel cleanup. Restore creates pre-restore snapshot; media staged and durable before DB commit, recovery journal removes orphan files/reconciles on restart. No imported SQL executed. Preserve old archive until new verified. Version migration forward only; newer unsupported version safely rejected. Backup/restore tests before release.


---

# Data model and dictionary

`schema.sql` defines the original reference relational model. It is not Fuelio's DB schema. Room implementation must preserve semantics, create migrations and expose schema snapshots; the DDL is a tested SQLite reference, not a database containing user data. Column-level constraints for numeric text, enum extension, time ordering, and cross-entity invariants are enforced in the domain and tested (not all expressible in SQL). No SQL from imports is executed.

## ERD (Mermaid)
```mermaid
erDiagram
 VEHICLE ||--o{ TANK : contains
 VEHICLE ||--o{ ODO_SEGMENT : has
 ODO_SEGMENT ||--o{ ODO_OBSERVATION : normalizes
 VEHICLE ||--o{ FUEL_ENTRY : owns
 TANK ||--o{ FUEL_ENTRY : receives
 ODO_OBSERVATION ||--o| FUEL_ENTRY : measures
 TANK ||--o{ CONSUMPTION_SEGMENT : yields
 STATION ||--o{ STATION_PRICE : posts
 STATION o|--o{ FUEL_ENTRY : recorded_at
 WEATHER_OBSERVATION o|--o{ FUEL_ENTRY : enriches
 VEHICLE ||--o{ FAVORITE_STATION : saves
 STATION ||--o{ FAVORITE_STATION : referenced
 VEHICLE ||--o{ COST_ENTRY : owns
 COST_CATEGORY ||--o{ COST_ENTRY : groups
 COST_TEMPLATE o|--o{ COST_ENTRY : generates
 VEHICLE ||--o{ REMINDER : schedules
 REMINDER ||--o{ REMINDER_COMPLETION : logs
 VEHICLE ||--o{ TRIP : owns
 TRIP_CATEGORY o|--o{ TRIP : classifies
 TRIP ||--o{ TRIP_POINT : samples
 TRIP ||--o{ TRIP_STOP : detects
 TRIP ||--o| TRACKING_SESSION : records
 VEHICLE ||--o{ BLUETOOTH_BINDING : associates
 MEDIA ||--o{ ATTACHMENT : stores
 FUEL_ENTRY o|--o{ ATTACHMENT : has
 COST_ENTRY o|--o{ ATTACHMENT : has
 TRIP o|--o{ ATTACHMENT : has
 VEHICLE o|--o{ ATTACHMENT : has
 VEHICLE ||--o{ ROUTE_PLAN : plans
 ROUTE_PLAN ||--o{ ROUTE_STOP : recommends
 IMPORT_SESSION ||--o{ IMPORT_ROW : stages
 IMPORT_SESSION ||--o{ IMPORT_IDENTITY : records
```

## Data dictionary
| Table | Important fields and semantics | Lifecycle |
|---|---|---|
| vehicle | name, make/model/year, VIN, plate, insurance_ref, currency, timezone, distance_unit, archived | owner managed; default active ID in DataStore |
| tank | slot per vehicle, fuel_family, dimension, canonical_unit, display_unit, economy_unit, capacity/reserve | disable not delete with history; capacity snapshot per fill |
| odo_segment | raw_start_m + offset_m, reset/replacement reason | initial segment plus approved resets; immutable unless corrected in transaction |
| odo_observation | raw_decimal/unit, raw_m, logical_m, event/local/zone/precision, origin, validity | one source observation per fill/cost/trip or manual; correction audit; cleanup when source removed |
| station | independent provider namespace and station ID, geo, brand/address/services, personal/provider ratings | local saved or provider cached; don't overwrite personal changes silently |
| favorite_station | vehicle + station unique, timestamp | toggle, source favorites import |
| station_price | station, fuel type, dimensional unit, decimal/currency, source/ref, observed time | append history, latest fresh used for ranking |
| weather_observation | timestamp, temp C, condition, humidity, source/status/raw payload | optional enrichment; keep imported raw fields |
| fuel_entry | vehicle/tank/odo, quantity/unit/raw, amount and price/discount, fill state, missing flag/excluded distance, tank levels, station/location/weather | primary ledger; edits transactionally rebuild intervals |
| consumption_segment | start/end fill, effective distance, quantity, estimated cost, quality/reason, version | derived; can be regenerated, not imported as source truth |
| cost_category | shared category name, visual metadata, archive | merge only explicitly; source ID mapping scoped |
| cost_template | recurrence anchor, interval, expected amount, direction, next date, auto_post | forecast template, not ledger; pending draft or actual occurrence |
| cost_entry | date, optional odo, title/category, amount/direction/status, vendor/note, recurrence occurrence | actual/draft/void/unresolved; only actual counts |
| reminder | due/anchor date and logical odometer, warnings, repeat parameters, status, occurrence, linked cost | active/completed/paused/archived; unresolved imported schedule review |
| reminder_completion | prior and next due, completed anchors, linked actual cost | completion history; unique occurrence |
| trip_category | label, color/archive | private/work/custom |
| work_schedule | days bitmask, start/end local minute, zone, category | classification rules, manual override |
| trip | source/status, start/end, distance/duration, category, rate/method/currency/estimate, approved odo link | reviewed/confirmed trip; immutable original provenance |
| tracking_session | trip pointer, session lifecycle state, single-active partial unique index, checkpoint state | durable active session; interrupted recovery |
| trip_point | ordered seq, segment, instant, lat/lon, accuracy, speed, altitude, accepted/reason | sampled data; preserve source; display filter, cascade on delete |
| trip_stop | estimated stop duration/position/method | derived, regenerate with algorithm change |
| bluetooth_binding | OS association or protected device key, mapped vehicle, disconnect policy | permission-aware; disable on revocation |
| media | app-relative path, hash, length, MIME, original name | durable private storage; garbage collect unreferenced after commit |
| attachment | media plus exactly one FK to vehicle/fuel/cost/trip, role and caption | actual FK, duplicate content can share media; verify correct link |
| route_plan | vehicle/tank, endpoints/options, provider, geometry, estimates/time | cached or saved plan, no actual trip/spend |
| route_stop | ordered projected positions and assumptions | derived suggestions, not guarantee |
| import_session | hash/name/version, status, archive reference, plan/reconciliation | durable import receipt |
| import_row | source member, section, ordinal, raw/normalized, status/reason/target | staging + audit; unknown data exportable |
| import_identity | source namespace, entity type/key, target UUID, version/hash, local tombstone | source row dedupe across exports, even after local edit/deletion |
| import_vehicle_binding | explicit source garage/file binding plus evidence | stable destination selection independent of changing vehicle guid |
| backup_job | provider, destination, hash, status/error/timestamps | history; credentials outside DB |
| recovery_journal | pending file/DB action and state | crash recovery; clean after verified success |
| notification_delivery | dedupe key per vehicle/date/type/state | prevent spam on retries |

## Cross-table constraints and ownership
All vehicle-owned relations must match vehicle IDs; enforce where not already a composite FK (e.g. source_cost_id, template, segment endpoints, tracking trip, approved odometer). An odometer observation may not be used by two different business entities even if each table's individual unique constraint permits it. Validated command updates entity, linked observation, derived intervals and reminders transactionally. Deleting a fill may orphan an observation and weather; explicit domain cleanup with reference check, never delete independently if used. Delete/merge categories by remapping or archive, not cascade. User deletion creates provenance tombstone so subsequent imports do not resurrect record without review. Media GC only after DB commit and recovery journal; retain source archive until owner deletes it. Source rows can be kept as raw audit even when target deleted, with privacy wipe removing both. Native archive excludes derived caches if manifest declares rebuild; excludes all auth tokens, signing keys and Android-specific Bluetooth association credentials (re-pair after restore).

## Indexes and queries
- Date pagination per vehicle/tank, stable tie-breaker ID; keyset pagination not offset for large logs.
- Query categories, filtered currency groups and date ranges indexed; aggregate decimal values in Kotlin bounded streams; may cache versioned exact totals. Avoid SQLite numeric coercion of TEXT.
- Station geographic bounding box then actual distance, optional spatial index if needed. Price latest per station/fuel/unit/currency, no cross-currency rank. Trip point composite key supports streaming route. Import identity unique constraint guarantees idempotency under retries.
- Reminder next due indexed; date-only local day and logical distance used. Partial unique tracking_session index requires equivalent Room migration/creation SQL if annotation cannot express it; instrumentation asserts it persists across fresh install/upgrades.

## Preferences (DataStore, backed up except secrets)
Active vehicle, default units/currency/timezone, locale/theme/dynamic colors, display filters, notification time/warnings/muted vehicles, trip thresholds/work hours and automation opt-in, map provider/station radius/price TTL, calculator mode, widget pinned vehicle config (host widget IDs not portable), backup enabled/retention, last completed onboarding/import hints, privacy mode. OAuth tokens encrypted via Keystore-backed storage and never exported. Provider adapter capabilities and source last refresh stored as bounded cache, not required for offline bookkeeping.


---

# Fuelio migration — mandatory engineering contract
Version 1.0 | Evidence: official backup guidance and independent public observations [R10–R15 in research]

## 1. Supported inputs and proof limits
Support Android full ZIP backup (`backup-*.fuelio.zip`, `.fuelio` ZIP detected by magic bytes rather than suffix), standalone per-vehicle multi-section CSV, multiple CSVs, user-downloaded Google Drive/Dropbox folders with per-vehicle `*-sync.csv.zip` nested archives, optional `pictures.data` ZIP, trip logs and GPX/map artifacts included by full backup. User supplies files through Android SAF; never access Fuelio's private app data, service or account. Official instructions: Fuelio Settings → Backup (Import/Export options) → Full backup → include photos and extra Trip Log files (GPX and map views) → save. For cloud backups download/export files under the user's control. Keep original file untouched.

Evidence confirms major CSV sections and nested photos; actual current backup with populated GPS trips, reminder settings, multiple tanks, non-English locale, weather and all advanced data was not available in research. No claim of exact coverage for unobserved filenames, binary metadata, flags, unit codes or version changes. Official sample link was identified but could not be retrieved in research environment. The agent MUST obtain a real export supplied by owner before certifying full import; use local device or anonymized fixture, never public repository. Unrecognized files/rows preserved and visible in unresolved review, not counted as semantically migrated. Full import pass requires no unresolved required records, or explicit owner acceptance of listed exceptions.

## 2. Archive security and discovery
1. Copy URI to private staging file with streaming SHA-256, count compressed bytes, cancellation and space check. Never trust extension, MIME, ZIP local size or filename. File picker supports multiple documents. No broad storage permission.
2. Inspect ZIP central directory and local entries; reject absolute paths, Windows drive letters, backslashes as traversal, `..` segments, NUL, symlinks, duplicate normalized names/case collisions where relevant, unsupported encryption and executable content. Do not extract arbitrary names; generate UUID storage paths and preserve original names only as metadata. Archive entries cannot execute. Validate CRC and actual streamed size.
3. Suggested defaults: input ≤1GB, total uncompressed ≤1GB (increase explicitly after storage check for larger personal histories), each media ≤100MB, each CSV ≤100MB, ≤50k entries, depth ≤2 nested levels (known sync ZIP and pictures.data; unknown nested archive quarantine); expansion ratio ≤200:1 with bounded documented allowlist for small text, plus hard total limits. Refuse unsupported or suspicious archives before live changes. Check available disk for source + staging + verified pre-import snapshot + media + margin. Cancel and clean. No blanket decompression in memory; streaming with bounded buffers.
4. Detect CSV section records from parsed first field matching known `##` marker with remaining fields empty; allow quoted/unquoted markers, BOM, trailing empties, empty sections and unknown sections. Header is next meaningful row. Use RFC4180-capable parser supporting CRLF/LF, quoted separators and embedded newlines, doubled quotes, UTF-8 BOM; accept semicolon/tab dialect only after quote-aware scoring on headers and confirm ambiguous dialect. Do not split lines naively or count delimiters within quotes. Unknown encoding requires explicit selection, no silent replacement of invalid bytes. Case/whitespace normalize headers for lookup but store original. Exact name matching with explicit aliases and unit suffix parsing, never fuzzy substring `Price` or `Cost`.
5. Preserve per-file member path, section, row number, original columns/order/values, source ordinal, timestamp, archive hash; stage all rows before resolving relationships. Disallow external entities and DOCTYPE in GPX/XML; never evaluate formulas, macros, HTML or script. Validate image MIME/signature and size without decoding full resolution; generate thumbnails safely; raw unknown file kept in source archive, never open as code.

## 3. Section mappings
Observed names are examples of interoperable field identifiers, not authoritative closed schema. Match aliases exactly after normalization; unknown fields go into import_row.raw_json. All values kept in source provenance. [R12–R15]

### Vehicle / tanks
| Observed field | Target / handling |
|---|---|
| Name, Description, Make, Model, Year, VIN, Plate, Insurance, Active | vehicle fields; archive if inactive; invalid year flagged, blank null |
| DistUnit, FuelUnit, ConsumptionUnit | parse named header units first; numeric codes only confirmed mapping; owner selects ambiguous units |
| ImportCSVDateFormat | parse date part using strict pattern; allow time suffix when present; local timestamp with owner-selected zone, date-only precision |
| TankCount, Tank1Type, Tank2Type, Tank1Capacity, Tank2Capacity | build ordered tanks, raw family codes, map/confirm codes, capacity in corresponding source unit; zero capacity may mean unspecified; preserve source |
| FuelUnitTank2, FuelConsumptionTank2 | second tank units independently, never apply tank1 defaults blindly |
| guid, lastupdated | source provenance; vehicle guid may change across exports; explicit vehicle binding required |

### Log (fuel)
| Observed field | Target / handling |
|---|---|
| Data (alias Date), Odo (unit), Fuel (unit) | event local date/time, observation and quantity; parse headers for km/mi, litres/gallons etc; confirm whether unit applies to second tank |
| Full | raw state code; 0 partial and 1 full observed; code 2 seen but exact meaning uncertain, use owner-confirmed map or UNKNOWN; don't assume nonzero means full |
| Price (optional), VolumePrice | paid total vs unit price, separate exact matches; check amount×rate within tolerance; do not override raw total |
| consumption header (e.g. km/l, mpg, l/100km) | preserve raw source metric as comparison only; calculate segments independently; no blind copying of stale computed values |
| latitude/longitude, City, Notes | valid geo pair or unresolved, preserve place text even if no station ID; notes incl. multiline |
| Missed | missed previous fill flag, import purchase, break interval; do not discard row |
| TankNumber, FuelType | per-tank and per-entry code, explicit mapping; invalid tank requires review |
| StationID | resolve per-source station reference, unresolved keep source ref and label; never fetch from Fuelio |
| ExcludeDistance | possible excluded distance, parse source units and confirm semantics; raw preserved, explicit review if ambiguity |
| UniqueId, guid, lastupdated | source identity with namespace and kind; prefer stable row guid; numeric ID not globally safe across kinds/vehicles |
| TankCalc | raw virtual tank calculation metadata; decode only after actual source samples demonstrate semantics; no fabricated level |
| Weather | raw weather text/payload; decode known verified shape; store unknown with status UNKNOWN |
| unknown columns | retain raw and report; adapter may map future versions |

### CostCategories / Costs / recurring/reminder metadata
| Observed field | Target / handling |
|---|---|
| CostTypeID, Name, priority, color, guid, lastupdated (category section) | category mapping by source ID and namespace; preserve order/color; existing similarly named categories require explicit merge choice |
| CostTitle, Date, Odo, CostTypeID, Notes, Cost | expense title, date/time, optional observation, category, notes and amount (exact `Cost` match not `CostTitle`) |
| isIncome | direction INCOME when confirmed; preserve sign and flag; negative/zero rows reviewed not skipped |
| isTemplate, RepeatMonths, RepeatOdo | recurrence template / schedule candidate; inspect actual semantics and linkage; never add template amount to actual spending or schedule historic auto-post |
| RemindOdo, RemindDate | date/distance targets; parse with confirmed source units/date pattern; preserve anchors if known, else null |
| flag, idR, read | legacy reminder/link/completion flags; exact semantics not established, preserve and present candidate relationships for review; no guessed status |
| UniqueId, guid, lastupdated | dedupe, link photos and source history |

### FavStations / Pictures / Category
| Section | Mapping |
|---|---|
| FavStations | NameBrand, Latitude, Longitude, StationID, Description, CountryCode and row identity → independent local station/favorite; optional metadata not used as live price dataset. Merge by user confirmation if duplicate. |
| Pictures | Filename, Note, Type, target_id, guid, lastupdated → media + attachment. Type 1=fuel, Type 2=cost observed; retain unknown type. Resolve using kind plus target ID scoped by source garage/vehicle, cross-check section context. IDs can overlap fuel/cost; public observations differ on per-vehicle vs global sequence, don't assume either. If one unambiguous global match and file context confirms, attach; otherwise preview choices. Locate in `pictures.data` or recognized archive paths, never attach by basename when multiple matches. Missing/ambiguous/orphan files explicitly accounted. |
| Category | IdCategory, Name, guid, lastupdated → trip category mapping. Unknown categories create custom or review. |

### Trip logs, settings, miscellaneous
Actual trip metadata file schema not verified. Discover manifest/section names by content and actual owner backup. Implement adapter for observed trip format (date/time, vehicle, distance, duration, work/private category, origin/end, note, rates and route association) only when verified; no guess based solely on filename. GPX standard `trk/trkseg/trkpt` with timestamp, latitude, longitude, optional elevation, extensions retained raw; no cross-segment jump. GPX creates candidate trip with route and measured distance/duration if valid; if existing metadata references same file, associate not duplicate. Missing times → distance only, user reviews date/time; map image preserved as evidence, never reverse-engineer points from raster. GPX association by confirmed source ID/path/metadata; filename/date proximity only a suggested candidate requiring approval. Preserve unknown reminder/settings/trip auxiliary files in private original archive; build adapters based on fixture, do not treat opaque bytes as imported records. Optional imported vehicle photo linked if verified. Other apps' generic CSV import optional mapping screen, not substitute for Fuelio support.

## 4. Unit/date/identity mapping details
- Observed example numeric codes: DistUnit 1 miles; FuelUnit 0 litres; FuelUnit 1 US gal in historical example; ConsumptionUnit 2 UK mpg reported in independent example. Do not infer all remaining codes; known header strings stronger evidence, but mismatches trigger review. Fuel family codes vary (e.g. 100 tank petrol family, 110 petrol in a 2026 example, 102 in older row): use code mapping UI and verified fixtures. Show original code/label, target family and unit, sample totals/consumption. TankNumber basis verified from actual data, not guessed.
- Exact decimal parsing: strip only known grouping separators; decimal comma requires explicit locale/dialect; ambiguous `1,234` cannot be silently interpreted. Negative volume/odometer invalid; null prices preserved; explicit zero free. Validate ISO currency per vehicle/batch, as public examples lack currency. Offer BDT default for owner confirmation, per-record override for cross-border imports. Strict dates support declared Java-style patterns and optional time suffix; DST ambiguous local times flagged; missing timezone owner chooses. No date invented if malformed.
- Vehicle match: preview suggested name/make/model/plate/VIN plus source file context; user confirms existing or creates new. Persistent binding in `import_vehicle_binding`. Do not use vehicle name or changing vehicle guid alone as identity. User can merge categories/stations separately.
- Row identity: `(source_system='Fuelio', owner-selected source_namespace, entity_kind, source_row_guid)` if nonempty and verified unique in namespace. Fallback `(confirmed vehicle binding, kind, UniqueId)` if stable; otherwise canonical content fingerprint (normalized source date, odo, quantity, amount, currency, tank, category and note plus occurrence disambiguation). Hash raw/normalized payload to detect modifications. Do not assume identical rows are always duplicates; flag same fingerprint without durable ID as candidate. If source GUID collides across vehicles, conflict, no merge. Store source identity separately from local UUID and retain tombstones on local deletion. Reimport: exact known same hash → duplicate; same identity changed source → conflict comparing local edits; user chooses keep local/use source/duplicate as distinct with new binding; no delete on absence in later export. File SHA shortcut only if prior successful same file/plan and user didn't request re-evaluation.

## 5. Preview, transaction and rollback
Screen A: source selection, supported file types and local-only privacy. Screen B: scan progress, detected files/sections, counts, corrupt/missing entries. Screen C: vehicle/unit/currency/date/fuel/category mappings with preview examples, flags and discrepancy checks. Screen D: results per entity and row (Ready, Duplicate, Conflict, Invalid, Archived unknown, Skipped by owner); compare source totals (raw and normalized) and interval samples, filter unresolved. Choose merge/replace; replace requires explicit warning and pre-import verified native backup; default merge. Screen E: commit progress and cancellation boundaries; all ready rows in one logical transaction, media staged and durable before DB commit with journal. No partial live write without explicitly agreed subset; failed DB transaction leaves state intact and cleans staged media. On crash recovery verify commit marker before cleanup. Save durable import receipt with counts, hashes, warnings and reconciliation; source archive private and removable by user after export. Recompute derived intervals and reminders only after successful commit; suppress notification/autopost until owner confirms imported schedules. Undo via pre-import snapshot or explicit compensating transaction only when no later edits; never erase later records silently.

## 6. Reconciliation acceptance report
Produce both screen and exportable JSON/text: source filename/hash, adapter version, mappings, number of vehicles/tanks/categories/fills/costs/templates/reminders/trips/points/favorites/photos and unrecognized files, row totals by outcome, source and target sums by vehicle/tank/unit/currency/direction (before/after/delta), odo extrema and representative interval differences, media hash/bytes and linkage, unknown records reason, missing assets, explicit owner exclusions. Invariant each source data row accounted exactly once; generated entities may be multiple (template+reminder), separately counted. Compare actual imports plus pre-existing duplicates/conflicts chosen to source, not entire destination garage. For import with cost templates, exclude them from actual total while reporting raw and forecast totals. Reimport same file must add zero records and retain notes/attachments. Do not report PASS if required data unresolved or source totals differ without signed-off explanation.

## 7. Minimum fixtures and real-world verification
Synthetic fixtures supplied in package are illustrative, not observed exports. Agent generates cases for legacy and current header variants, semicolon decimal comma, multiline notes, BOM, multi-vehicle same IDs, dual fuel, EV, full/partial/missed/virtual, recurrence/income/zero values, duplicate source GUID and changed rows, attachments same ID across kinds, missing/ambiguous media, GPX segments and malformed XML, corrupt/malicious ZIP, nested cloud archives, date/time and unknown currency. Obtain owner's actual full ZIP before parity claim. Use actual source app comparison for counts, sums and calculated intervals; retain only anonymized test fixture with explicit consent. For an unverified field, implement safe archival and mapping, then add evidence-backed adapter; do not discard unknowns or claim exact compatibility. At minimum test one actual Android full archive with photos and trip files selected; if owner has no GPS trip data, create controlled sample in Fuelio with a manual and recorded trip and export, only if user chooses. Document source version and real verification results.


---

# AGENTS.md bootstrap — implementation directive for the coding agent

## Role and objective
You are the senior Android engineer, architect, QA lead and release manager. Build a production-quality independent Personal Vehicle Ledger from the accompanying documents. Deliver actual source code and an installable APK, not screenshots, a proposal, pseudocode or a hosted web page. Personal single-owner app; all free and premium-equivalent functionality available without purchase. No copied Fuelio code, APK analysis, entitlement bypass, trademarks/assets or proprietary endpoints. Only use lawful providers and documented export interoperability.

## Read and reconcile before code
Read README, BRD, PRD, SRS, schema.sql, data model, importer, test plan and research. Create requirements traceability matrix (B01–B09, BR01–BR15, FR-01–25 with ACs, NFR-01–14 and test IDs). Treat P0/P1/P2 as build order, not scope reduction. Mark uncertainty and risks. If conflicts: user explicit constraints > data preservation/security > SRS invariants > PRD acceptance > BRD scope > reference DDL; record decision in ADR and adjust traceability. Do not invent source behavior. Default to locally safe decision when not blocking, list assumptions; ask owner only for truly necessary inputs such as actual export or credential/config choice. Continue implementing independent modules even if external integration blocked.

## Environment and project bootstrap
1. Inspect environment (OS, Java, SDK, Gradle, adb, Git, device availability). Use supported stable toolchain, version catalog and Gradle wrapper; verify official docs at implementation time. Record exact versions, minSDK 26 assumption and compile/target SDK choices. If no Android SDK, install permitted official SDK/tools or report blocker with command output; no pretend builds. Package ID e.g. `com.personal.vehicleledger` chosen before installation, original icon/name. Use release signing locally controlled by owner. Create initial repo and branch if not existing; do not overwrite unrelated files. Review existing repo before modifying. No backend or account required.
2. Establish architecture from SRS, Kotlin/Compose/Room, pure calculations and repository boundaries. Configure ktlint/detekt or equivalent lint, Android lint, tests, CI, dependency locking/verification, secret scanning, license report. No hardcoded tokens, passwords, personal exports or signing files. Provide `.env.example` or `local.properties.example` as applicable; Android provider config nonsecret identifiers only, credentials via runtime secure storage/authorized OAuth.
3. Create issues/backlog with stable feature IDs and requirements/tests. Every issue: context, scope/non-goals, acceptance criteria, dependencies, technical plan, test cases, docs and release impact. One branch per issue `feature/FR-xx-short-name`, `fix/issue-short-name`, `docs/...`; no direct work on protected main. Meaningful Conventional Commits `feat(ledger): handle partial refuelling intervals` with body explaining why, tests/docs and issue refs. Avoid vague commits, giant mixed changes, fabricated hashes or claims.

## Implementation milestones and deliverables
| Phase | Required tasks | Exit evidence |
|---|---|---|
| M0 Foundation | architecture/ADR, app shell, navigation, themes, DB schema v1, domain money/quantity/time, CI, fixture setup | build launches emulator, schema tests, unit conversions |
| M1 Ledger and migration | FR-01–03,05–06,09,22–23; calculation engine, secure streaming CSV/ZIP import, provenance, media, native backup, fixture reconciliation | full core tests pass; actual export gate tracked separately, app can log/import offline |
| M2 Offline parity | FR-04,07,10–12,14–17,25; reminders/recurrence, GPS/manual trip, charts/reports, OCR, calculator/settings | end-to-end offline tests, physical trip/OCR where available, report verification |
| M3 Connected parity | FR-08,13,18–21,24; weather, Bluetooth, station/route, widgets, Android Auto, cloud | real adapter contract + actual smoke where configured, permission/device results, capability matrix |
| M4 Release | real Fuelio import, regression/security/performance/accessibility, signing, install/update, docs and final APK | validated owner archive, test evidence, SHA-256, APK, known issues and exceptions |

Implement each feature vertically: domain model/validation → data/migration → UI/permissions → tests → documentation → review. Never leave release UI with fake providers, TODO button or dummy chart. If provider not configured show explicit status and manual alternative; mark feature implemented-but-not-verified only if adapter really exists. If external functionality cannot be implemented, mark blocked, explain why, no fake fallback represented as live. Work from docs and tests first for algorithms/import. Use test doubles only in tests/debug marked sample data; production empty states genuine. Keep UI original and practical: accessibility, locale, fast entry, one-handed flow, clear confirmation for destructive operations.

## Development standards
- Production-readable code, descriptive names, coherent modules, SOLID/DRY/KISS/YAGNI proportional to complexity; no massive Activity/ViewModel, god classes, redundant abstractions or dead code. Prefer immutable typed models and explicit error types. Document non-obvious logic and assumptions; no noise comments or AI boilerplate. No blocking IO on main thread. All decimal math BigDecimal, dimensional unit types; no double for money. No null→zero coercion. No silent exception swallowing or unbounded retry. Use stable clock injection and deterministic tests. All data writes that touch multiple tables transactional. Version Room migrations; never destructive fallback. Use least privilege, secure URI grants, validated archives and XML. No proprietary endpoint or data ingestion.
- Original UI with Compose, responsive state, test tags and semantics. Handle all loading/empty/error states, network denial, offline, rotation, process death and system theme. No copy of branding. Screen/state contracts follow PRD. Charts show units and table alternative. Permissions requested at point of use with explanation and manual fallback. Preserve original media with bounded thumbnails.
- Test-first high-risk math and migration. Verify expected numbers independently rather than reusing implementation in assertions. Unit tests for pure logic; Room/instrumented tests for migrations/constraints/transactions; integration tests for providers with sanitized fixtures; Compose E2E; physical device for GPS/Bluetooth/widgets/Android Auto/OCR. No skipped tests without reason. Test coverage target 90% on calculation/import domain branches, 80% core domain lines; coverage alone not proof. Record actual coverage and deviations.
- Documentation-as-code in same PR: README setup/use, AGENTS.md rules, CONTRIBUTING, CHANGELOG (Unreleased then versioned), FEATURE_LOG (feature ID, scope, status, evidence, blockers), ROADMAP, PROJECT_STATUS, SECURITY (threat model and disclosure), architecture/ADRs, business docs and RTM, schema/ERD/dictionary/migrations, provider contracts and permissions, backup format/import mapping, test reports, deployment/build/signing/runbook, release notes, troubleshooting/user guide, technical debt/known issues/deprecations, dependency licenses. No merge without updated relevant docs. Keep project progress actual, not aspirational.

## Git and review lifecycle
Triage issue → define AC/tests → estimate/plan → branch → implement → run checks → self-review diff and security → open PR (if remote authorized; otherwise local review record) → independent reviewer/owner approval if available → fix findings → QA evidence → merge only authorized → verify main and artifact → close issue with PR link/hash and release trace. PR body includes problem, scope, architecture/ADRs, data migrations/backward compatibility, screenshots of actual app, test commands/results, known risks, docs, deployment/rollback, linked issues. Merge commit meaningful and release notes updated. Do not claim independent review when only self-reviewed; if no remote access, use local commit + review checklist, record blocker; do not push external repo or expose owner data without approval. Avoid committing binary APK to Git unless specifically asked; deliver as build artifact with checksum.

## Provider decisions and fallback requirements
- Maps/POIs: evaluate MapLibre or another permitted SDK, licensed tile/geocoding/POI source (e.g. a commercial or self-hosted OpenStreetMap-derived provider). Public OSM tiles/Nominatim/Overpass have usage policies; do not abuse or assume unlimited/offline bulk download rights. Local station records and user-entered prices always work. No licensed real-time Bangladesh station-price feed confirmed; accept configurable lawful official feed if available, otherwise label live prices unavailable. Crowdsourcing requires authorized backend and other users; single-owner app cannot recreate global community, local contribution/likes implemented and clearly marked. Optional shared service only if owner approves, no fabricated aggregate.
- Routing: choose documented provider such as openrouteservice/GraphHopper or authorized service; evaluate capabilities, quota, region/route avoidance and traffic; provider may need user key or self-host. Implement actual adapter plus manual-distance calculator, no synthetic routes. Weather: choose permitted current/historical provider with explicit consent, offline manual. OCR: bundled offline text recognition (Latin baseline), evaluate Bengali support via licensed offline engine/model if needed; manual correction always. No upload of receipts/routes by default.
- Drive/Dropbox: SAF through installed document provider available on Android; direct automatic OAuth requires configured developer client IDs, consent/redirect and official scopes. No shared secret in APK; use approved native OAuth/PKCE flow where supported. Test revoke/retry/upload/restore. If config absent, status blocked and manual export still functional. No Fuelio cloud file access except owner's explicit file picker/download.
- Android Auto: test against official DHU and eligible supported POI app category. Simplified entry and logs depend on host/template constraints. Respect driver distraction restrictions, host validation, sideload/developer settings and production distribution rules. Test actual owner's car if possible. Never claim production compatibility from emulator alone. Implement phone fallback; CarPlay/iCloud not required.

## APK build / installation instructions (execute, do not just print)
From repository root after configuring JDK/SDK:
```sh
./gradlew --version
./gradlew clean :app:assembleDebug test lint
./gradlew connectedDebugAndroidTest # when emulator/device connected
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
# release signing via secure local config / environment; do not commit keystore or secrets
./gradlew :app:assembleRelease
apksigner verify --verbose --print-certs <path-to-signed-release.apk>
sha256sum <path-to-signed-release.apk>
```
Adjust module/task names to actual repo and tool paths; capture exact executed commands and outputs. Debug APK acceptable for initial smoke; final locally signed release preferred. If no signing key supplied, generate with owner's explicit secure handling plan or deliver tested debug APK clearly labeled; owner should retain stable key securely for upgrades. Do not embed signing password or provide secret via logs. Install fresh then update using same package/signature and verify data/backup. Sideload using device-supported file manager/install settings or adb; user controls permission to install. Device policy/region may restrict sideload; disclose. No Play Store upload required. If build fails, fix and rerun; never fabricate artifact. If no environment/device, report what compiled and what did not; partial implementation isn't completed APK.

## Final delivery checklist
- `app-release.apk` (or clearly labeled `app-debug.apk` if only debug), actual file path, size, SHA256, signing status, versionCode/versionName, supported OS, install and update steps.
- Full source repo/ZIP with build wrapper, exact pinned dependencies and instructions; commit/PR references if real.
- Completed RTM with each FR/AC/test status: implemented + tested, implemented not verified, blocked, not implemented (never silently omit); real import report and raw-source privacy handling; provider capability matrix.
- Test report with commands, output/log evidence, device/API, coverage, screenshots, failing/skipped tests and risk. Performance/accessibility/battery measurements only if actually taken.
- User manual for vehicle, fuel, trip, settings, export/import and provider setup; security/backup/recovery; known limitations and next actions. Release notes and versioned schema migrations. Deliver artifacts now if built, not future promises.


---

# Acceptance tests and traceability

## Test protocol
This is an implementation test plan, not executed Android tests. `schema.sql` was executed in an empty SQLite database during specification preparation; 33 tables created, integrity check returned `ok`, no FK violations. That does not prove the application or real data import works. The coding agent must execute each test against actual build, attach device/environment, expected vs actual, evidence and result. For each PRD criterion ACn create `TC-FR-xx-ACn-01` etc.; this matrix supplies mandatory scenarios, additional tests required for every AC. All tests below start NOT RUN except reference DDL creation. No real personal data committed to repo. Use fixed clock, explicit timezone, locale and seed fixtures.

| Requirement | Mandatory acceptance cases (add cases for each PRD AC) | Level |
|---|---|---|
| FR-01 | Two vehicles isolated; active switch persists; archive/restore; delete preview & cancel; cascading deletion cleans orphan media only | E2E/DB |
| FR-02 | km↔mi, US vs imperial gallon, kg/m³/kWh isolation; second tank distinct; changed display units preserve raw values | Unit/E2E |
| FR-03 | Backdated fill between anchors; same odo no interval; lower odo requires reset; new reset offset; latest valid observation by date not max raw | Unit/DB |
| FR-04 | Current vs previous local month totals; timeline ordering; switching active vehicle; offline/no price states | E2E |
| FR-05 | Price unknown vs free; two of three derive third; discount once; total/rate discrepancy; partial, missed, virtual; invalid coords; offline save | Unit/E2E |
| FR-06 | Editing/deleting middle fill rebuilds segments; filters and pagination; map only valid coords; source interval start/close | DB/E2E |
| FR-07 | Printed receipt qty/rate/total, photo orientation; ambiguous decimal; wrong OCR candidate editable; no upload; permission denied | Device/E2E |
| FR-08 | Manual weather offline, opt-in provider observation at exact event time; historical unavailable not current; raw import retained | Provider/Unit |
| FR-09 | Category rename/archive, income/net, zero vs null, attachment link; custom category and filter, cross currency separate | DB/E2E |
| FR-10 | Jan 31 → Feb 28 (nonleap) → Mar 31; duplicate retry; template not spend; past catch-up requires approval | Unit/DB |
| FR-11 | Date OR odo due, warning thresholds, mute, snooze; duplicate completion; recurring anchors from actual completion; revoke notifications | Unit/Device |
| FR-12 | One recording, pause/resume, screen lock, process death/recover, permission denial, stop outside foreground, gap filtering | Physical device |
| FR-13 | Only configured car connects; duplicate Bluetooth event; disconnect stop vs pause; reconnect grace; background blocked notification; revoke | Physical device |
| FR-14 | Manual no route; GPS speed/altitude/playback; midnight work schedule; category override; GPX export/parse; cost snapshot and odo proposal | Unit/E2E |
| FR-15 | Weighted vs arithmetic average; income and category sums; missing costs/coverage; no mixed dimension/currency; accessible chart table | Unit/E2E |
| FR-16 | Each of nine report types; correct totals and filters, custom hidden amounts, seller privacy, long PDF pagination, offline share | E2E |
| FR-17 | All four solve modes; default from last/avg; manual override; zero denominator; unit conversion; tank reserve | Unit/E2E |
| FR-18 | Local station CRUD/favorites and price history; sort same unit/currency; stale missing; provider failure; filters, price submission consent, actual response attribution | Provider/E2E |
| FR-19 | Multiple actual alternatives, option support; estimate exact distance×rate; stop feasibility and missing coverage; offline manual; no fake traffic | Unit/Provider |
| FR-20 | Widget pinned/active vehicle, refresh, deep link, start/stop state, privacy, overlay denied | Device |
| FR-21 | DHU station display/search, trip controls and permissible parked entry, host rejection documented, real head unit test when available | Device/Host |
| FR-22 | Every case in migration matrix below; owner full archive with reconciliation and explicit unresolved status | Unit/DB/Device |
| FR-23 | Native backup→fresh install→restore; hash, counts, media; wrong password/tamper; interrupted restore; SAF and CSV quoting | DB/Device |
| FR-24 | Manual SAF; actual authorized Drive/Dropbox upload/download, revoked token retry; no plaintext credentials; offline behavior | Provider/Device |
| FR-25 | Theme, locale, font 200%, settings retained; revoke permissions; wipe confirmation; app help; reset preferences leaves records | E2E |

## Golden algorithm tests
| Test ID | Input | Expected |
|---|---|---|
| TC-FR-05-AC2-01 | Full 1000km/40L, full 1500km/40L | interval 500km, 40L, 12.5km/L, 8L/100km; first purchase not consumed |
| TC-FR-05-AC2-02 | Full 1000/40L, partial 1200/10L, full 1500/30L | same 500km/40L; partial no standalone measured interval |
| TC-FR-05-AC2-03 | Above, then missed full 1800/24L, then full 2100/30L | no interval 1500→1800; next 300km/30L =10km/L; all purchases counted |
| TC-FR-05-AC2-04 | 50L capacity, A post 25L, B 200km later adds 20L post 30L | estimated 15L/200km=7.5L/100km |
| TC-FR-05-AC2-05 | 500km segment, excluded 50km, 40L | 450km, 8.888888… L/100km |
| TC-FR-05-AC2-06 | same odo, positive fuel; unknown TankCalc; reset unconfirmed | invalid/open interval, no infinity; raw retained |
| TC-FR-05-AC3-01 | 10L×125, discount 50 | net 1200, effective 120/L; imported inconsistent values flagged |
| TC-FR-06-AC1-01 | A 40L at 100/L, B 500km later 40L at 120/L | burned cost estimate 4000/500=8/km; B actual payment 4800 |
| TC-FR-02-AC1-01 | 1 mi, 1 US gal, 1 UK gal | 1609.344m before metre rounding, 3.785411784L, 4.54609L |
| TC-FR-15-AC2-01 | segments 100km/10L and 300km/15L | aggregate 6.25L/100km, not 7.5; 16km/L |
| TC-FR-15-AC1-01 | actual fuel 1000, actual expense 500, income 200, trip estimate 80, template 100 | gross 1500, income 200, net 1300; no estimated/template double-count |
| TC-FR-11-AC1-01 | today 2026-12-05, due Dec 10, warning 7d, odo 10k, due odo 9.9k | DUE by odo, upcoming by date; severity DUE |
| TC-FR-11-AC2-01 | complete 2026-12-05 at 10000km; repeat 3 months/5000km | next Mar 5 2027 or 15000km; exactly one completion event |
| TC-FR-14-AC2-01 | 2 GPS points each side of pause 1km apart from other segment | sum within segments only; gap excluded; raw preserved |
| TC-FR-14-AC3-01 | work Monday 22:00–Tue 06:00; trip Tue 01:00 | work tag from preceding day's rule; manual override wins |
| TC-FR-17-AC1-01 | 300km, 8L/100km, 125 BDT/L | 24L, 3000 BDT; range 40L usable =500km |
| TC-FR-19-AC3-01 | range 200km; route 500km; candidate stations at 180,360km | feasible legs 180,180,140km if refilled full; missing 360km station → flag gap |

## Migration matrix (FR-22 and FR-23)
| Case | Expected |
|---|---|
| Provided synthetic CSV | parse 1 vehicle, 3 fuel rows, 2 actual costs (one income), 1 template, 1 favorite, 2 categories, trip categories; exact expected fixture JSON |
| Synthetic full ZIP with nested pictures | two media linked to different kinds sharing same UniqueId; GPX candidate not duplicated; unknown member archived |
| Legacy minimal headers and extra trailing fields | detect schema; show defaults requiring confirmation; no data discarded |
| UTF-8 BOM, quoted delimiters, CRLF, newline note | preserve Unicode and newlines |
| Semicolon with decimal comma, conflicting unit codes | explicit locale/unit mapping, exact decimals |
| Multiple vehicles, duplicate labels and local numeric IDs | explicit vehicle bindings, no cross-vehicle linking |
| Second tank CNG and first petrol, EV charging | independent dimension and correct tank association; unknown code review |
| Full code 2, TankCalc and unknown Weather | preserve raw, explicit review; no guessed full/level |
| Missing prices, zero cost, negative income, recurrence | null vs zero; flag sign conflicts; template excluded actual |
| Orphan photo/unknown Type/missing target | unresolved with raw media recoverable; no false association |
| Reimport identical ZIP or standalone CSV from same source | zero new records, even if target locally edited; tombstones reviewed |
| Same guid changed row | conflict with old/new/local values and user resolution |
| Same fingerprint without durable ID | candidate duplicate, no silent deletion |
| Malformed date/DST/currency/unknown code | review before commit, no fake values |
| Missing GPS metadata but valid GPX | candidate trip, show known vs unknown dates/duration, review linkage |
| GPX with multiple trkseg and gap | no cross-segment distance, raw preserved |
| GPX XML entity, ZIP slip, symlink, oversized, zip bomb, duplicate path | safe refusal before live changes |
| Cancel at scan/preview, crash at commit or media journal | no half-write; verified recovery |
| Restore corrupted backup or wrong password | source DB intact |
| Actual owner full ZIP | row-by-row reconciliation, counts/totals/attachment/route matches; no unresolved required records or documented owner acceptance |

## Release traceability matrix
BRD objectives → FRs: B01→01,02,03,05,06,09,14; B02→02,03,05,06,15,17; B03→22,23; B04→04,05,07,20; B05→10,11; B06→14–19; B07→22–25; B08→NFR-10–12; B09→all FRs. BR rules correspond to SRS domain invariants and algorithms ALG-01–07; implement traceability per individual AC, NFR tests and commits. Every test records source requirement, expected, actual, status, evidence path, version, device and reviewer. Suggested run order: JVM unit → schema/migration tests → integration → emulator UI → physical hardware → owner import → signed APK install/upgrade. Reference DDL integrity verified only; all remaining tests NOT RUN. A real-world release gate cannot be waived by passing synthetic fixtures.


---

# Research evidence and parity register
Research cut-off: 5 December 2026. Public documentation and published export observations only; no Fuelio app installed or inspected, no proprietary service/database accessed, no user backup supplied. All app design/algorithms not expressly documented below are independent implementation decisions. Source URLs allow coding agent to re-check versions and platform behavior. Website feature lists are not exhaustive entitlement manifests; older Android listing describes formerly paid modules now free, while later releases add new paid extras. Do not assume all features marked premium on iOS are paid on Android. All in-scope equivalents unlocked in this app.

## Evidence register
| ID | Source | Evidence used |
|---|---|---|
| R01 | https://fuel.io/ and https://www.fuel.io/en-US/features/ | local-first, Android/iOS modules, no account, vehicle support |
| R02 | https://www.fuel.io/features/dashboard/ | vehicle switch, latest/average economy, station panels, monthly summaries and timeline |
| R03 | https://www.fuel.io/features/fuel-log/ | full/partial/virtual/missed fuel, units, dual/flex fuels, discount/location, offline receipt and weather extras |
| R04 | https://www.fuel.io/en-US/features/cost-log/ and https://fuel.io/features/reminders/ | cost fields, photo, categories, dates/odo, recurrence and cost drafts |
| R05 | https://www.fuel.io/features/trip-log/ | Bluetooth triggers, pause/resume, manual, route/speed/altitude, fixed/historical rates, work rules, weekly summaries, export |
| R06 | https://www.fuel.io/features/stats-reports/ | statistics, chart categories, seller/custom/ownership/annual/fuel/maintenance/mileage reports |
| R07 | https://www.fuel.io/features/fuel-prices/ and https://fuel.io/news_fuelio_pro_features.html | provider and crowd prices, favorites, filters, reports for route, customizable parameters and stops |
| R08 | https://www.fuel.io/features/carplay-android-auto/ | stations, search, simplified fill, trip controls and logs in Android Auto |
| R09 | https://www.fuel.io/fuel-calculator/ and https://www.fuel.io/en-US/faq/cost-per-mile-fuel-log/ | calculator formulas and opening-fill cost convention |
| R10 | https://www.fuel.io/faq/backup-and-import/ | full ZIP, optional photos/GPX/map views, cloud backup and CSV restore |
| R11 | https://www.fuel.io/en-US/faq/import-from-other-apps/ and https://fuel.io/faq_backup_help.html | CSV sections and date field, legacy cloud paths, sample link https://www.fuel.io/attachments/sample-file.csv (could not retrieve bytes) |
| R12 | https://github.com/Programistyk/FuelioImport/issues/3 | historical 2018 export header and units; illustrative only |
| R13 | https://github.com/tigattack/lubelogger-fuelio-importer and https://peakappsstudio.com/fuelio-viewer/find-your-backup/ | multi-section parsing, cloud per-vehicle archives, categories and no source currency observed |
| R14 | https://github.com/gwpreston16/Logbook/blob/master/docs/phases/phase-31.md | independent observed October 4, 2026 exports: row identity, units, sections, source price semantics, photos archive; no actual trip data in sample |
| R15 | https://github.com/songsit2017/Fuel-log/blob/main/native-kotlin/FUELIO-IMPORT-FORMAT.md | independent observed section fields, nested pictures.data, photo Type vs numeric ID, unknown Full code 2; scope carefully |
| R16 | https://play.google.com/store/apps/details?id=com.kajda.fuelio and https://apps.apple.com/us/app/fuelio-mpg-mileage-tracker/id1487753318 | official platform listings, legacy free vs paid distinction |
| R17 | https://apptopia.com/google-play/app/com.kajda.fuelio/about | third-party reported Android 10.10.7 release Nov 27 2026: widgets, map/traffic, colored routes, stops, scrubber, distance filter and OCR improvement; not independently installed/verified |
| R18 | https://www.youtube.com/channel/UCe9DNSL6JamD7Ov1l8MYdWw | official channel titles indicate historical floating trip icon, odometer auto-update, recurring costs, dynamic themes, receipt scanning; exact current behavior unverified |
| R19 | https://fuel.io/faq/is-fuelio-free/ and https://www.fuel.io/termsofuse.html | platform differences, free exports, limits on proprietary services/software/data reuse |
| R20 | https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start and https://developer.android.com/develop/background-work/services/fgs/service-types | FGS/background-start/permission restrictions |
| R21 | https://developer.android.com/develop/connectivity/bluetooth/companion-device-pairing and https://developer.android.com/reference/androidx/car/app/CarAppService | companion device mechanisms and in-car host/location constraints |

## Parity register
Confidence H = first-party clearly documented, M = public release/observed behavior or platform ambiguity, D = independent design detail. F = free Android documented, P = premium documented, U = entitlement uncertain; implementation includes regardless of tier. E = requires provider or platform setup.
| Feature group | Tier / evidence | Confidence | Requirement |
|---|---|---|---|
| Garage, vehicle-specific units, dual/flex tank | F R01,R03,R16 | H | FR-01–03 |
| Dashboard, timeline, month summaries | F R02,R16 | H | FR-04 |
| Full/partial/virtual/missed, exclusions, fuel grades, prices/discount, location | F/U R03,R12–15 | H/M | FR-05–06 |
| Receipt scanner | P R03,R17 | H | FR-07 |
| Weather at fill | P R03 | H | FR-08 E for live |
| Expenses, custom categories, receipt photos, income flags | F/U R04,R14,R16 | H/M | FR-09 |
| Recurring costs and templates | F/U R04,R14,R18 | M | FR-10 |
| Date/odo reminders, repeats, completion and cost draft | F R04 | H | FR-11 |
| GPS recording/manual/pause, route detail | F R05 | H | FR-12,14 |
| Bluetooth auto start/stop/resume | F/U R05,R17 | H | FR-13 E OS |
| Work/private, work hours, category, notes, cost rate | F/U R05 | H | FR-14 |
| Weekly trip summary, mileage exports | P R05,R06 | H | FR-14,16 |
| Route colored/scrubber/stops/distance filter | U R17 | M | FR-14 |
| Trip odometer auto-update and floating control | P/U R18 | M | FR-12,14,20 |
| Charts and basic stats | F R06,R16 | H | FR-15 |
| Seller/custom/ownership and specialized report set | F/P R06 | H | FR-16 |
| Calculator modes, history defaults, tank select | F R09 | H | FR-17 |
| Stations, official/crowd, price update, filters/favorites/rating/services | F/U R07 | H | FR-18 E live |
| Map styles/traffic/cashier entry/pin coloring | U R17 | M | FR-18 E traffic |
| Advanced route planning, filters, avoid countries/highways/tolls, stops/expense report | P R07 | H | FR-19 E |
| Quick widgets and controls | F R16,R17 | M | FR-20 |
| Dashboard/weekly/fuel widgets | P R17 | M | FR-20 |
| Android Auto station and other supported actions | F/U R08 | H | FR-21 E host |
| ZIP, CSV, GPX, photos, cloud backups | F R10,R11,R16 | H | FR-22–24 E direct OAuth |
| Dynamic theme, settings, privacy | F/U R01,R18,R19 | H/M | FR-25 |
| Original Android app extras (biometric privacy option, native encrypted archive, explicit reconciliation, BDT defaults) | D | D | FR-22,23,25 |

## Open validation items
1. Owner export not supplied; no actual full ZIP, live trips, reminders, second tank or weather data validated. Actual export is the acceptance oracle; unknown flags and binary metadata must be handled safely and decoded only with evidence. Public observations disagree on numeric ID scope; explicit conflict resolution mandatory.
2. No exhaustive official premium entitlement manifest or exact screenshots/settings audit of every current app version. Minor features not published may be missing; owner can provide screenshots/feature names to extend parity register. Third-party release history is lower-confidence.
3. No licensed live station-price dataset for Bangladesh, provider account/key, car head unit, actual Android device/API or cloud OAuth registration supplied. App can work without them, but connected parity requires configuration/testing. Community data cannot be recreated from a single user; local favorites/prices clearly distinguished from aggregate community coverage.
4. Native Kotlin/Compose architecture, minSDK26, BDT/km/L defaults and app name chosen for this personal-use project; not user-specified. All are editable and explicit. Apple-only CarPlay/iCloud not included in Android APK. Full algorithms beyond published basic behavior are independent and documented; no exact undocumented internal parity promised.
5. This is a detailed specification, not a coded APK. Reference SQLite DDL executed successfully on an empty DB; no Room implementation or Android tests performed. Agent builds and validates using instructions.


---

# Appendix — reference SQLite DDL
```sql
-- Personal Vehicle Ledger reference SQLite schema v1 (original, not Fuelio's schema).
-- Executable design reference. Implement matching Room entities and migration tests.
-- Decimal strings are canonical, validated by domain; never SUM monetary TEXT as FLOAT.
PRAGMA foreign_keys=ON;
BEGIN;
CREATE TABLE vehicle (
 id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL CHECK(length(trim(name))>0), kind TEXT NOT NULL,
 make TEXT, model TEXT, model_year INTEGER, vin TEXT, plate TEXT, insurance_ref TEXT, description TEXT,
 currency TEXT NOT NULL CHECK(length(currency)=3), distance_unit TEXT NOT NULL CHECK(distance_unit IN ('KM','MI')),
 timezone TEXT NOT NULL, archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1)), sort_order INTEGER NOT NULL DEFAULT 0,
 acquired_date TEXT, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL
);
CREATE TABLE tank (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 slot INTEGER NOT NULL CHECK(slot>0), name TEXT NOT NULL, fuel_family TEXT NOT NULL, dimension TEXT NOT NULL CHECK(dimension IN ('VOLUME','MASS','GAS_VOLUME','ENERGY')),
 canonical_unit TEXT NOT NULL CHECK(canonical_unit IN ('L','KG','M3','KWH')), display_unit TEXT NOT NULL, economy_unit TEXT NOT NULL,
 capacity_decimal TEXT, reserve_decimal TEXT, active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
 UNIQUE(vehicle_id,slot), UNIQUE(vehicle_id,id)
);
CREATE TABLE odo_segment (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 start_ms INTEGER, raw_start_m INTEGER NOT NULL CHECK(raw_start_m>=0), offset_m INTEGER NOT NULL,
 reason TEXT NOT NULL, created_ms INTEGER NOT NULL, UNIQUE(vehicle_id,id)
);
CREATE TABLE odo_observation (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, segment_id TEXT NOT NULL,
 event_ms INTEGER, local_datetime TEXT NOT NULL, zone TEXT NOT NULL, time_precision TEXT NOT NULL CHECK(time_precision IN ('DATE','MINUTE','SECOND','MILLISECOND')),
 source_ordinal INTEGER NOT NULL DEFAULT 0, raw_decimal TEXT NOT NULL, raw_unit TEXT NOT NULL,
 raw_m INTEGER NOT NULL CHECK(raw_m>=0), logical_m INTEGER NOT NULL CHECK(logical_m>=0),
 origin TEXT NOT NULL CHECK(origin IN ('FUEL','COST','MANUAL','TRIP','IMPORT')), valid INTEGER NOT NULL DEFAULT 1 CHECK(valid IN (0,1)), note TEXT,
 FOREIGN KEY(vehicle_id,segment_id) REFERENCES odo_segment(vehicle_id,id), UNIQUE(vehicle_id,id)
);
CREATE INDEX odo_vehicle_time ON odo_observation(vehicle_id,local_datetime,source_ordinal);
CREATE TABLE station (
 id TEXT PRIMARY KEY NOT NULL, provider TEXT NOT NULL DEFAULT 'LOCAL', provider_station_id TEXT, name TEXT NOT NULL,
 brand TEXT, address TEXT, country_code TEXT, latitude REAL, longitude REAL, services_json TEXT, note TEXT,
 personal_like INTEGER NOT NULL DEFAULT 0 CHECK(personal_like IN (0,1)), provider_likes INTEGER, provider_visits INTEGER, observed_ms INTEGER,
 CHECK((latitude IS NULL AND longitude IS NULL) OR (latitude IS NOT NULL AND longitude IS NOT NULL AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)),
 UNIQUE(provider,provider_station_id)
);
CREATE TABLE favorite_station (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, station_id TEXT NOT NULL REFERENCES station(id) ON DELETE CASCADE,
 created_ms INTEGER NOT NULL, UNIQUE(vehicle_id,station_id)
);
CREATE TABLE station_price (
 id TEXT PRIMARY KEY NOT NULL, station_id TEXT NOT NULL REFERENCES station(id) ON DELETE CASCADE,
 fuel_type TEXT NOT NULL, dimension TEXT NOT NULL, unit TEXT NOT NULL, price_decimal TEXT NOT NULL, currency TEXT NOT NULL,
 observed_ms INTEGER NOT NULL, source TEXT NOT NULL, quality TEXT NOT NULL, source_ref TEXT, recorded_ms INTEGER NOT NULL
);
CREATE INDEX station_price_latest ON station_price(station_id,fuel_type,currency,unit,observed_ms DESC);
CREATE TABLE weather_observation (
 id TEXT PRIMARY KEY NOT NULL, observed_ms INTEGER, temperature_c_decimal TEXT, condition TEXT, humidity_decimal TEXT, source TEXT NOT NULL,
 status TEXT NOT NULL, raw_json TEXT
);
CREATE TABLE fuel_entry (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 tank_id TEXT NOT NULL, odo_id TEXT NOT NULL UNIQUE, event_ms INTEGER, local_datetime TEXT NOT NULL, zone TEXT NOT NULL,
 time_precision TEXT NOT NULL, source_ordinal INTEGER NOT NULL DEFAULT 0,
 fuel_type TEXT NOT NULL, quantity_decimal TEXT NOT NULL, quantity_unit TEXT NOT NULL, original_quantity TEXT NOT NULL, original_unit TEXT NOT NULL,
 unit_price_decimal TEXT, paid_decimal TEXT, gross_decimal TEXT, discount_decimal TEXT, discount_kind TEXT, discount_input_decimal TEXT,
 currency TEXT NOT NULL, price_quality TEXT NOT NULL DEFAULT 'UNKNOWN', fill_kind TEXT NOT NULL CHECK(fill_kind IN ('FULL','PARTIAL','VIRTUAL','UNKNOWN')),
 missed_previous INTEGER NOT NULL DEFAULT 0 CHECK(missed_previous IN (0,1)), excluded_distance_m INTEGER NOT NULL DEFAULT 0 CHECK(excluded_distance_m>=0),
 before_level_decimal TEXT, after_level_decimal TEXT, capacity_at_event_decimal TEXT, level_quality TEXT, station_id TEXT REFERENCES station(id) ON DELETE SET NULL,
 station_label TEXT, city TEXT, latitude REAL, longitude REAL, weather_id TEXT REFERENCES weather_observation(id) ON DELETE SET NULL, notes TEXT,
 created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 CHECK((latitude IS NULL AND longitude IS NULL) OR (latitude IS NOT NULL AND longitude IS NOT NULL AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)),
 FOREIGN KEY(vehicle_id,tank_id) REFERENCES tank(vehicle_id,id), FOREIGN KEY(vehicle_id,odo_id) REFERENCES odo_observation(vehicle_id,id), UNIQUE(vehicle_id,id)
);
CREATE INDEX fuel_vehicle_time ON fuel_entry(vehicle_id,local_datetime,source_ordinal);
CREATE INDEX fuel_tank_time ON fuel_entry(tank_id,local_datetime,source_ordinal);
CREATE TABLE consumption_segment (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, tank_id TEXT NOT NULL,
 start_fuel_id TEXT NOT NULL REFERENCES fuel_entry(id) ON DELETE CASCADE, end_fuel_id TEXT NOT NULL REFERENCES fuel_entry(id) ON DELETE CASCADE,
 distance_m INTEGER NOT NULL, consumed_decimal TEXT, canonical_unit TEXT NOT NULL, cost_estimate_decimal TEXT, currency TEXT, quality TEXT NOT NULL,
 reason TEXT, price_model TEXT, algorithm_version INTEGER NOT NULL, generated_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,tank_id) REFERENCES tank(vehicle_id,id), UNIQUE(tank_id,start_fuel_id,end_fuel_id)
);
CREATE TABLE cost_category (
 id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, color TEXT, icon TEXT, sort_order INTEGER NOT NULL DEFAULT 0,
 archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1)), created_ms INTEGER NOT NULL
);
CREATE TABLE cost_template (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, category_id TEXT NOT NULL REFERENCES cost_category(id),
 title TEXT NOT NULL, amount_decimal TEXT, currency TEXT NOT NULL, direction TEXT NOT NULL CHECK(direction IN ('EXPENSE','INCOME')),
 anchor_date TEXT NOT NULL, interval_months INTEGER, interval_days INTEGER, next_date TEXT, auto_post INTEGER NOT NULL DEFAULT 0 CHECK(auto_post IN (0,1)),
 status TEXT NOT NULL, notes TEXT, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL, UNIQUE(vehicle_id,id)
);
CREATE TABLE cost_entry (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 category_id TEXT NOT NULL REFERENCES cost_category(id), odo_id TEXT UNIQUE, title TEXT NOT NULL, event_ms INTEGER, local_datetime TEXT NOT NULL,
 zone TEXT NOT NULL, time_precision TEXT NOT NULL, source_ordinal INTEGER NOT NULL DEFAULT 0,
 amount_decimal TEXT, currency TEXT NOT NULL, direction TEXT NOT NULL CHECK(direction IN ('EXPENSE','INCOME')), status TEXT NOT NULL CHECK(status IN ('ACTUAL','DRAFT','VOID','UNRESOLVED')),
 vendor TEXT, place TEXT, notes TEXT, template_id TEXT REFERENCES cost_template(id) ON DELETE SET NULL, occurrence_date TEXT,
 created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,odo_id) REFERENCES odo_observation(vehicle_id,id), UNIQUE(vehicle_id,id), UNIQUE(template_id,occurrence_date)
);
CREATE INDEX cost_vehicle_time ON cost_entry(vehicle_id,local_datetime);
CREATE INDEX cost_category_time ON cost_entry(category_id,local_datetime);
CREATE TABLE reminder (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE,
 category_id TEXT REFERENCES cost_category(id), source_cost_id TEXT REFERENCES cost_entry(id) ON DELETE SET NULL, title TEXT NOT NULL, note TEXT,
 anchor_date TEXT, anchor_odo_m INTEGER, due_date TEXT, due_odo_m INTEGER, warning_days INTEGER NOT NULL DEFAULT 7 CHECK(warning_days>=0),
 warning_distance_m INTEGER NOT NULL DEFAULT 500000 CHECK(warning_distance_m>=0), repeat_months INTEGER, repeat_distance_m INTEGER,
 status TEXT NOT NULL CHECK(status IN ('ACTIVE','PAUSED','COMPLETED','ARCHIVED','UNRESOLVED')), snooze_until_ms INTEGER,
 occurrence INTEGER NOT NULL DEFAULT 0, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 CHECK(due_date IS NOT NULL OR due_odo_m IS NOT NULL OR status='UNRESOLVED')
);
CREATE INDEX reminders_vehicle_status ON reminder(vehicle_id,status,due_date,due_odo_m);
CREATE TABLE reminder_completion (
 id TEXT PRIMARY KEY NOT NULL, reminder_id TEXT NOT NULL REFERENCES reminder(id) ON DELETE CASCADE, occurrence INTEGER NOT NULL,
 completed_date TEXT NOT NULL, completed_odo_m INTEGER, previous_due_date TEXT, previous_due_odo_m INTEGER, next_due_date TEXT, next_due_odo_m INTEGER,
 linked_cost_id TEXT REFERENCES cost_entry(id) ON DELETE SET NULL, notes TEXT, created_ms INTEGER NOT NULL, UNIQUE(reminder_id,occurrence)
);
CREATE TABLE trip_category (
 id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, color TEXT, archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1))
);
CREATE TABLE work_schedule (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT REFERENCES vehicle(id) ON DELETE CASCADE, category_id TEXT NOT NULL REFERENCES trip_category(id),
 day_mask INTEGER NOT NULL, start_minute INTEGER NOT NULL CHECK(start_minute BETWEEN 0 AND 1439), end_minute INTEGER NOT NULL CHECK(end_minute BETWEEN 0 AND 1439),
 zone TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1))
);
CREATE TABLE trip (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, category_id TEXT REFERENCES trip_category(id),
 source TEXT NOT NULL CHECK(source IN ('MANUAL','GPS','IMPORT')), status TEXT NOT NULL CHECK(status IN ('REVIEW','SAVED','UNRESOLVED')),
 start_ms INTEGER, end_ms INTEGER, start_local TEXT NOT NULL, end_local TEXT, zone TEXT NOT NULL, distance_m INTEGER CHECK(distance_m>=0),
 active_duration_ms INTEGER CHECK(active_duration_ms>=0), moving_duration_ms INTEGER CHECK(moving_duration_ms>=0), max_speed_mps REAL,
 start_label TEXT, end_label TEXT, notes TEXT, classification_source TEXT NOT NULL DEFAULT 'MANUAL',
 rate_decimal TEXT, rate_unit TEXT, rate_method TEXT, estimate_decimal TEXT, currency TEXT, odo_id TEXT UNIQUE,
 source_route_quality TEXT, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,odo_id) REFERENCES odo_observation(vehicle_id,id), UNIQUE(vehicle_id,id)
);
CREATE INDEX trip_vehicle_time ON trip(vehicle_id,start_local);
CREATE TABLE tracking_session (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, trip_id TEXT UNIQUE REFERENCES trip(id) ON DELETE CASCADE,
 singleton INTEGER NOT NULL DEFAULT 1 CHECK(singleton=1), status TEXT NOT NULL CHECK(status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE','ENDED')),
 started_ms INTEGER NOT NULL, last_checkpoint_ms INTEGER, segment_no INTEGER NOT NULL DEFAULT 0, trigger TEXT NOT NULL, state_json TEXT
);
CREATE UNIQUE INDEX only_one_active_session ON tracking_session(singleton) WHERE status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE');
CREATE TABLE trip_point (
 trip_id TEXT NOT NULL REFERENCES trip(id) ON DELETE CASCADE, seq INTEGER NOT NULL, segment_no INTEGER NOT NULL,
 captured_ms INTEGER NOT NULL, elapsed_nanos INTEGER, latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90), longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),
 accuracy_m REAL CHECK(accuracy_m>=0), altitude_m REAL, speed_mps REAL CHECK(speed_mps>=0), accepted INTEGER NOT NULL CHECK(accepted IN (0,1)), rejection_reason TEXT,
 PRIMARY KEY(trip_id,seq)
);
CREATE TABLE trip_stop (
 id TEXT PRIMARY KEY NOT NULL, trip_id TEXT NOT NULL REFERENCES trip(id) ON DELETE CASCADE,
 start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL CHECK(end_ms>=start_ms), latitude REAL, longitude REAL, method TEXT NOT NULL
);
CREATE TABLE bluetooth_binding (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, association_key TEXT NOT NULL UNIQUE,
 label TEXT, enabled INTEGER NOT NULL CHECK(enabled IN (0,1)), disconnect_policy TEXT NOT NULL CHECK(disconnect_policy IN ('STOP','PAUSE')), grace_seconds INTEGER NOT NULL DEFAULT 120
);
CREATE TABLE media (
 id TEXT PRIMARY KEY NOT NULL, relative_path TEXT NOT NULL UNIQUE, sha256 TEXT NOT NULL, byte_length INTEGER NOT NULL CHECK(byte_length>=0),
 mime_type TEXT NOT NULL, original_filename TEXT, note TEXT, created_ms INTEGER NOT NULL
);
CREATE INDEX media_hash ON media(sha256);
-- One attachment record, one owner, real FK enforcement instead of generic unvalidated polymorphic id.
CREATE TABLE attachment (
 id TEXT PRIMARY KEY NOT NULL, media_id TEXT NOT NULL REFERENCES media(id), vehicle_id TEXT REFERENCES vehicle(id) ON DELETE CASCADE,
 fuel_id TEXT REFERENCES fuel_entry(id) ON DELETE CASCADE, cost_id TEXT REFERENCES cost_entry(id) ON DELETE CASCADE, trip_id TEXT REFERENCES trip(id) ON DELETE CASCADE,
 role TEXT NOT NULL, caption TEXT,
 CHECK((vehicle_id IS NOT NULL)+(fuel_id IS NOT NULL)+(cost_id IS NOT NULL)+(trip_id IS NOT NULL)=1)
);
CREATE INDEX attach_fuel ON attachment(fuel_id);
CREATE INDEX attach_cost ON attachment(cost_id);
CREATE INDEX attach_trip ON attachment(trip_id);
CREATE TABLE route_plan (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, tank_id TEXT NOT NULL,
 title TEXT, origin_json TEXT NOT NULL, destination_json TEXT NOT NULL, options_json TEXT NOT NULL, provider TEXT, distance_m INTEGER,
 eta_seconds INTEGER, polyline_json TEXT, estimates_json TEXT, source_ms INTEGER, created_ms INTEGER NOT NULL,
 FOREIGN KEY(vehicle_id,tank_id) REFERENCES tank(vehicle_id,id)
);
CREATE TABLE route_stop (
 id TEXT PRIMARY KEY NOT NULL, plan_id TEXT NOT NULL REFERENCES route_plan(id) ON DELETE CASCADE, seq INTEGER NOT NULL,
 station_id TEXT REFERENCES station(id) ON DELETE SET NULL, projected_distance_m INTEGER, assumptions_json TEXT NOT NULL, UNIQUE(plan_id,seq)
);
CREATE TABLE import_session (
 id TEXT PRIMARY KEY NOT NULL, source_name TEXT NOT NULL, source_hash TEXT NOT NULL, adapter_version TEXT NOT NULL,
 status TEXT NOT NULL CHECK(status IN ('STAGED','PREVIEW','COMMITTING','COMMITTED','CANCELLED','FAILED','ROLLED_BACK')),
 archive_media_id TEXT REFERENCES media(id), plan_json TEXT, reconciliation_json TEXT, created_ms INTEGER NOT NULL, finished_ms INTEGER
);
CREATE TABLE import_row (
 id TEXT PRIMARY KEY NOT NULL, session_id TEXT NOT NULL REFERENCES import_session(id) ON DELETE CASCADE,
 member_path TEXT NOT NULL, section TEXT NOT NULL, row_no INTEGER NOT NULL, raw_json TEXT NOT NULL, normalized_json TEXT,
 status TEXT NOT NULL CHECK(status IN ('PENDING','READY','IMPORTED','DUPLICATE','CONFLICT','ARCHIVED','INVALID','SKIPPED_APPROVED')),
 reason TEXT, target_kind TEXT, target_id TEXT, UNIQUE(session_id,member_path,section,row_no)
);
CREATE INDEX import_session_status ON import_row(session_id,status);
-- Generic provenance is intentionally not a hard FK to a business row: it survives user deletion as tombstone.
CREATE TABLE import_identity (
 id TEXT PRIMARY KEY NOT NULL, source_system TEXT NOT NULL, source_namespace TEXT NOT NULL, entity_kind TEXT NOT NULL, source_key TEXT NOT NULL,
 target_id TEXT, source_hash TEXT NOT NULL, source_lastupdated TEXT, session_id TEXT NOT NULL REFERENCES import_session(id), deleted_local INTEGER NOT NULL DEFAULT 0 CHECK(deleted_local IN (0,1)),
 UNIQUE(source_system,source_namespace,entity_kind,source_key)
);
CREATE TABLE import_vehicle_binding (
 id TEXT PRIMARY KEY NOT NULL, source_namespace TEXT NOT NULL, source_vehicle_key TEXT NOT NULL, vehicle_id TEXT REFERENCES vehicle(id) ON DELETE SET NULL,
 evidence_json TEXT NOT NULL, UNIQUE(source_namespace,source_vehicle_key)
);
CREATE TABLE backup_job (
 id TEXT PRIMARY KEY NOT NULL, provider TEXT NOT NULL, status TEXT NOT NULL, snapshot_hash TEXT, destination_ref TEXT, remote_id TEXT, error_code TEXT,
 created_ms INTEGER NOT NULL, finished_ms INTEGER
);
CREATE TABLE recovery_journal (
 id TEXT PRIMARY KEY NOT NULL, operation TEXT NOT NULL, state TEXT NOT NULL, payload_json TEXT NOT NULL, created_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL
);
CREATE TABLE notification_delivery (
 id TEXT PRIMARY KEY NOT NULL, vehicle_id TEXT NOT NULL REFERENCES vehicle(id) ON DELETE CASCADE, local_date TEXT NOT NULL, kind TEXT NOT NULL, state_hash TEXT NOT NULL,
 delivered_ms INTEGER, UNIQUE(vehicle_id,local_date,kind,state_hash)
);
PRAGMA user_version=1;
COMMIT;

```
