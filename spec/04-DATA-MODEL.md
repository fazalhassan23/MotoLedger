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
