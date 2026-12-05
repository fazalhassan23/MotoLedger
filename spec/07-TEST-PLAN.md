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
