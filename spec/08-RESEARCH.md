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
