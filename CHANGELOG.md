# Changelog

## Unreleased (`staging`)
- **Security (app lock)**: "Reset settings" keeps app lock on. Before, it switched it off. The lock screen offers "Turn off app lock" only when the phone has no screen lock left.
- **Security (replace my garage)**: Importing with "Replace my garage" now saves the safety copy it promises, and replaces nothing if the copy fails. Before, the copy was made but not kept. Undo it on the Backup page.
- **Security (files from others)**: Password backups that ask for far too much memory are refused. ZIP files inside ZIP files share one size limit. GPX files can't hide forbidden XML in another text encoding.
- **Security (password backups)**: Guessing the password of a new backup takes five times as much work. Older backups still open.
- **Security (cloud sign-in)**: Only the answer to a sign-in you started is accepted.
- **Security (leftovers)**: "Delete all data" also removes shared reports, scanned pictures and the last crash report. Such temporary files are otherwise removed after a day.
- **Security (libraries)**: Bouncy Castle 1.87 replaces 1.78.1, which had known flaws.
- **Fixed (settings)**: Two settings changed at the same moment are both kept.
- **Fixed (receipts)**: The unit printed on a receipt is used. Before, 12.5 L was filled in as 12.5 gallons on a vehicle that uses gallons. The price is converted too, and a unit that can't be converted is not filled in. A price printed like 125.50/L is read in full.
- **Smaller download**: The app is about half the size to download, with one file for all phones. Android unpacks it when installing, so it takes about the same space on the phone as before.
- **Fixed (fuel price)**: Tapping a price or fuel economy that the app filled in selects it, so typing replaces it. Before, typing 3.2 over a price of 3 could save 33.2.
- **Fixed (Quick Trip widget)**: It shows when a trip is recording, paused or interrupted, however the trip was started. Before, it could keep saying "Start / Manage Trip".
- **Added (F-Droid)**: A version without Google's libraries, for F-Droid. It records trips with Android's own GPS and reads receipts with Tesseract. The GitHub and Google Play version works as before.
- **Added (license)**: MotoLedger is now under the GNU General Public License, version 3.
- **Fixed (trip map)**: The ride line now sits on the roads it followed. It was drawn separately from the map before, with its own centre and zoom. Dragging and zooming move both together, on saved trips and in the live tracker.
- **Changed (trip map)**: Streets come from OpenFreeMap, drawn by MapLibre, with a light and a dark map and place names in Latin letters. This replaces OpenStreetMap's own tile servers and osmdroid. The map stays off until you agree, and an earlier yes to the old provider does not count.
- **Fixed (live tracker held sideways)**: Stop & Save, Pause and Discard stay in view beside the map. Before, they were below a map that filled the screen, and dragging on it moved the map instead of the page. The map of a saved trip is lower on a phone held sideways, for the same reason.
- **Fixed (trip map)**: Turning the phone keeps the zoom you picked, and the part of the online map you moved to.
- **Changed (release)**: Release builds contain code for ARM phones only, so the map does not double the download.
- **Added (trip map)**: A Map button in the live tracker, and a switch in Settings under online services. While the map loads or can't load, the offline trail is shown and a line below says why.
- **Faster (long histories)**: Changing a setting no longer reads every record again. Home, Logs, Analytics and Reminders work out totals only when records change, and Home reads a vehicle photo at the size it is shown. Saving a fill rewrites only the fuel economy intervals it affects.
- **Faster (GPS trips)**: Moving the route slider no longer reads the whole trip again at every step. Stops on the live map are worked out in the background. Speed and altitude charts draw only as many points as fit on the screen, and leave out the point markers where they would overlap.
- **Changed (charts and reports)**: Data tables show 100 rows and the report preview 200 lines at a time, with "Load more". Opening the table of a long trip froze the app before. PDF, CSV and GPX files are written in the background and are always complete.
- **Fixed (app lock)**: Backup, restore, import and photo pickers work with app lock on. Before, a backup could save as an empty file with no error, and restore did nothing. A picker the app opened may take up to two minutes before the app locks, but pressing Home or turning the screen off in it locks at once. An import preview, receipt values and the daily backup folder are kept if the app locks meanwhile. Turning the phone keeps the app unlocked and what was typed, and unlocking returns to the same screen.
- **Fixed (backup)**: A backup is read back after saving. A failed one is reported and its file removed. Restoring an empty file explains what is wrong. Restoring keeps this phone's app lock setting instead of the backup's.
- **Fixed (camera)**: Capture stays off until the camera has started, which could crash the app before.
- **Fixed (trips)**: A trip that Bluetooth or the Quick Settings tile starts together with the app is no longer sometimes marked as interrupted, which left it without a route or distance.
- **Fixed (trips)**: The Quick Settings tile starts a trip when the app is closed or behind another app. Since Android 14 it did nothing and gave no message, because Android gives no location to a trip started out of sight. The tile now opens the app with the trip running. For the same reason, a linked Bluetooth device now offers the trip in a notification from Android 11, not 14.
- **Fixed (trips)**: The Quick Settings tile follows the trip while its panel is open. Before, it could still say "Start Trip" while recording, and a tap then ended the trip. A tap now does what the label says.
- **Fixed (trips)**: A trip started right after another one ends is recorded. Saving the last trip could stop the new one too.
- **Fixed (trips)**: A trip that can't start says why: no location permission, location switched off, or no vehicle.
- **Fixed (trips)**: "Discard" on the Trips page no longer breaks over two lines on narrow phones.
- **Fixed (trips)**: A stop of three minutes or more is counted even if the phone does not move at all. Before, GPS reported only after 10 m of movement, so such a stop was missed, along with the first stretch after a stop of over two minutes. The live page counts the stop while it lasts, and paused time is no longer part of a stop.
- **Fixed (trips)**: A wrong first GPS point no longer stops distance from counting for two minutes. Saving an edited trip no longer rounds its recorded distance and duration.
- **Changed (forms)**: Adding or editing a trip, reminder or recurring cost and logging a service are now full-screen forms. They keep Save above the keyboard, say which field to fix, and keep what was typed when the phone turns or the app locks.
- **Fixed (imports)**: Turning the phone no longer loses the import preview.
- **Fixed (dialogs)**: The tank, documents, trip automation, station, new category, complete reminder and feedback dialogs move above the keyboard, so their buttons can be reached while typing.
- **New app logo**: Launcher icon is now a fuel pump with a fuel drop in its window and an M below, in the app's forest green and orange, with a single-colour layer for Android 13+ themed icons.
- **Changed (release)**: 2.0.0 is a new install. The v1.1.0 signing key is lost, so the `applicationId` is now `io.github.fazalhassan23.motoledger` and 2.0 installs beside 1.x. Records move over with a backup file; tests restore backups written by v1.1.0 code.
- **Changed (release)**: Targets Android 16 (API 36), which Google Play requires for new apps. Build tools moved to AGP 8.9.3 and Gradle 8.11.1.
- **Fixed (release)**: Launcher shortcuts now point at the installed package, so they also work in debug builds.
- **Added (release)**: Privacy policy and release guide.
- **Added (imports)**: Import from Drivvo, Fuelly, aCar, Simply Auto, Spritmonitor, Road Trip and any CSV with date, odometer and quantity columns. The app is recognised from the file's contents. Units, date order, the meaning of "Price" and the target vehicle are asked when the file does not say.
- **Changed (imports)**: New Import tab in English and Bengali, with per-vehicle counts, plain reasons for skipped rows, and a readable result.
- **Fixed (imports)**: "Replace my garage" no longer skips rows that were imported before. Importing again after deleting a vehicle restores its records. Cost odometers use the file's distance unit.
- **Added (usability)**: Adding a vehicle is one full-screen form, opened straight from the welcome screen. It asks for the essentials and keeps the rest under "More details". Currency, distance, fuel units, time zone and language start from the phone's region.
- **Added (usability)**: Home suggests a backup once there are 10 entries and no backup in the last 30 days. "Not now" hides it for 14 days. The welcome screen can restore a backup, and Settings links to the privacy policy.
- **Changed (usability)**: Fuel and cost forms keep Save and any error in view, mark the exact field to fix, show calculated amounts, and ignore a second tap while saving. A cost title is optional. The calculator uses the vehicle's units and past figures.
- **Changed (usability)**: Settings, Backup, Reminders and error messages use plain wording. Developer options sit under "Advanced". The app draws edge to edge.
- **Fixed (usability)**: Leaving an untouched fuel form no longer asks to discard changes. "Saved" messages stay visible. Shortcuts without a vehicle no longer open a blank page. The welcome screen no longer flashes at start. Editing an entry keeps its left-out distance on mile vehicles, and its amount after a tank's unit changes.
- **Changed (design review)**: Dark mode has its own badge colours; text, button and outline colours meet WCAG AA contrast. Buttons, tabs and top bars share one set of components.
- **Changed (design review)**: Money and distances use thousands separators, dates read "19 Dec", and stored codes read as words. Exports keep plain numbers and ISO dates. The trip notification uses the same number format.
- **Changed (design review)**: Less common Garage, Reminders and station actions moved into a "More options" menu so none run off the screen. Settings are grouped into cards. Empty Logs and Trips screens link to Garage.
- **Fixed (design review)**: Spending bars start at zero, flat price lines are centred, and charts are labelled by date. Home "Recent entries" is sorted by date across fuel and costs, and income is marked "+".

- **Fixed (#6)**: Report date presets exclude fuel intervals crossing the selected dates. The ownership view and exports show operating cost when depreciation inputs are unavailable.
- **Fixed (#6)**: Direct Drive and Dropbox backups refresh expired access tokens on authentication failure. Dropbox restore lists follow pagination.
- **Changed (#6)**: Android package metadata now reports version `1.1.0` with version code `2`.

- **Routine Maintenance Scheduler (`feat/maintenance-scheduler`, `c27cc75`)**: Added `MaintenancePresets` for Motorcycle & Car (dual-trigger km & months with null-safe odometer handling) plus **Quick Maintenance Presets** chips & `"Add All Missing"` bulk scheduler in `RemindersScreen`.
- **Tier 1 Offline Feedback & Crash Reporter (`feat/feedback-and-crash-reporter`, `4668ac5`)**: Added `CrashReportStore` local uncaught-exception catcher (`filesDir/last_crash.txt`), non-PII `FeedbackDiagnostics`, dismissible Settings crash banner, and GitHub Issue / Share / Copy feedback dialog.

## v1.1.0 (`main`)
- **MotoLedger Branding (`chore/rename-app-motoledger`, `e76e98c`)**: Renamed user-visible app branding (launcher `app_name` en/bn, Home welcome card, Biometric lock screen, Android Auto, Trip notification, Settings build info, and PDF dossier headers/footers) to **MotoLedger** (`applicationId` unchanged).
- **Interactive TCO Reports (`feat/tco-interactive-charts`, `175a3b3`, `44ec2cd`)**: Added `TcoDonutChart`, `TcoStackedMonthlyBarChart` with burn-rate line, `TcoUnitEconomicsCard`, `30D`/`90D`/`YTD`/`1Y`/`All` date-range presets in `ReportsScreen`, and `e2e_05_tcoInteractiveDashboardAndDatePresets` instrumentation test.
- **TCO Domain Engine (`feat/tco-domain-engine`, `b0446fe`)**: Added `TcoEngine` with Fixed vs. Variable classification, null-safe `TcoCapitalProfile` depreciation, `BigDecimal` Unit Economics, Donut slices, and Stacked Monthly series wired into `ReportBuilder`.
- **Settings Fixes (`fix/settings-toggles`, `568cf1f`)**: Fixed Biometric App Lock startup race & `onStop()` re-lock, wired `autoOdoOnTrip` in `TripTrackingService`, aligned `Daily Reminder Check Hour` WorkManager scheduling, synced Glance widgets on Privacy Mode / Reset, refreshed Capability Matrix on ORS save, and made all toggle rows clickable.

## v1.0.0 (`staging` / `main` baseline)
- **Governance (Refs #1, #2, #3, #4)**: Adopted `.editorconfig`, GitHub issue/PR templates, `CONTRIBUTING.md`, `SECURITY.md`, and `CHANGELOG.md` from PR #4 adapted for the native Kotlin/Compose/Room Android architecture.
- **Phase 1 (`feat/phase1-core-ux-automation`)**: Added date/time pickers on fuel, expense, and trip forms; vehicle, tank, and trip editors; Glance widget synchronization; bi-fuel multi-tank selector and running-cost comparison; Bluetooth trigger & Work Schedule (`WorkRule`) automation UI; trip stop markers; saved route plans; import history; and live GPS reference lookup.
- **Phase 2 (`feat/phase2-camerax-glovebox`)**: Added guided CameraX receipt/pump & odometer scanner (`CameraScannerDialog`), bilingual (`en`/`bn`) multi-fuel `ReceiptParser` + `parseOdometer`, pinch-to-zoom `MediaLightboxDialog` with share and orphan-GC deletion, and Vehicle Glovebox document vault with optional renewal reminders.
- **Phase 3 (`feat/phase3-intelligence-reports`)**: Added Deep Analytics (`30D`/`90D`/`YTD`/`1Y`/`All`, running cost/km, anomaly alerts, category breakdown, Work vs Private tax mileage, station leaderboard, predictive service ETA), branded multi-page PDF dossier with embedded vector charts, Quick Settings `QuickTripTileService`, and Google Drive / Dropbox OAuth2 PKCE cloud backup flow.
- **Phase 4 (`feat/phase4-release-hardening`)**: Expanded bilingual English/Bengali (`en`/`bn`) resources, custom monochrome notification drawables, 100-item large-ledger windowing, R8 code & resource shrinking (`app-release.apk` `49.7 MB`, `app-release.aab` `30.3 MB`), and live Android 14 E2E + real multi-vehicle `.fuelio.zip` verification.
