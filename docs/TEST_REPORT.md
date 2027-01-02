# Test & Verification Report

## Code cleanup, security check and receipt units (2027-01-02)

In a Linux cloud container (JDK 17, SDK 36), once after the last code change:

- `:core:domain:test :core:domain:jacocoTestReport :app:testStandardDebugUnitTest :app:testFdroidDebugUnitTest :app:lintStandardDebug :app:lintFdroidDebug :app:assembleDebug :app:compileStandardDebugAndroidTestKotlin :app:assembleStandardRelease :app:assembleFdroidRelease`: `BUILD SUCCESSFUL in 15m 24s`. Domain `96`, `standard` `199` and `fdroid` `202` tests, `0` failures. Lint: `0` errors and `45` warnings in each version.
- Unsigned release APKs: `standard` 24.5 MB, `fdroid` 22.5 MB.
- New tests: `DataSafetyTest`, `HostileFileTest`, the sign-in check in `CloudBackupTest`, and receipt units in `ReceiptParserTest` and `EntryFormInputTest`.
- Not checked: the app on an emulator or a phone after these changes, a real Google Drive or Dropbox sign-in, and a real receipt in gallons. The new password backup format was only read back by the tests.

## Suggested prices, trip widget and a smaller APK (2026-12-30)

In a Linux cloud container (JDK 17, SDK 36), and on an Android 10 emulator with the shrunk `standard` release build (built with x86 code for this):

- `:app:testFdroidDebugUnitTest :app:testStandardDebugUnitTest`: `BUILD SUCCESSFUL in 3m 14s`. `191` and `188` tests, `0` failures. Lint: `0` errors and `47` warnings in each version.
- **Prices**: with a last price of 3, tapping the price field of a new fill selected the 3, and typing 3.2 gave 3.2. `NumberFieldTest` also checks that a number the person typed is not selected.
- **Quick Trip widget**: on the home screen it showed the recording after a start from the Quick Settings tile and after a start in the app, and also the stop and a pause. `QuickTripWidgetTest` checks that a widget that is already running follows the trip.
- **APK size**, unsigned, both ARM types in one file: `standard` 25.4 MB (50 MB before), `fdroid` 23.4 MB (45 MB before). The compressed release installed and started, and ML Kit read a receipt picture correctly.
- Two `fdroid` builds from separate clones are still the same byte for byte, F-Droid's APK scan finds no problems, and all 64-bit libraries fit 16 KB pages.
- Not checked: a physical phone, and the street map in a compressed build. This emulator has no Google location, so there was no trip with points to show on it.

## Version for F-Droid (2026-12-24)

The app is now built as `standard` (GitHub, Google Play) and `fdroid` (Android's own GPS and Tesseract, no Google libraries). In a Linux cloud container (JDK 17, SDK 36):

- `:app:testFdroidDebugUnitTest :app:testStandardDebugUnitTest`: `BUILD SUCCESSFUL in 8m 45s`. `187` and `184` tests, `0` failures. The six flows of `EndToEndInstrumentationTest` passed for both in a temporary Robolectric copy. `:core:domain:test` passed, and lint found `0` errors and `47` warnings in each version.
- `FreeSoftwareOnlyTest` checks that no Google location or ML Kit class is in the `fdroid` version. CI also checks its list of libraries.
- On an Android 10 emulator, the shrunk `fdroid` release build (built with x86 code for this) read the station, amount, price and total from a computer-made receipt picture correctly. It also recorded a GPS trip of 0.4 km from simulated positions and saved it, with no crash.
- F-Droid's own tools (`fdroidserver` 2.4.6) found no problems in the APK. In the source they object to two zip files with test data, which the recipe removes.
- `:app:assembleFdroidRelease` in two clones in different folders, without the build cache, gave the same file byte for byte (45 MB, ARM only). All 64-bit libraries fit 16 KB pages.
- `:app:assembleStandardRelease`: `BUILD SUCCESSFUL in 4m 52s`, 50 MB, ARM only.
- Not checked: a physical phone, real photographed receipts with Tesseract, the odometer reader on a device, a first GPS fix indoors, and a build on F-Droid's own server.

## Trip map from OpenFreeMap (2026-12-23)

The ride line is now part of the map instead of a drawing on top of it. MapLibre `13.0.2` (OpenGL) replaces osmdroid. In a Linux cloud container (JDK 17, SDK 36):

- `:core:domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug :app:assembleDebug :app:assembleRelease`: `BUILD SUCCESSFUL in 7m 38s`, together with all changes below. Domain `88` and app `184` tests, `0` failures; lint `0` errors, `47` warnings. The unsigned release APK is 50 MB with ARM code only. With x86 as well it was 101 MB.
- New tests: `TripMapGeometryTest` (the route fits the map, following, scale, pauses) and `OnlineMapConsentTest` (nothing turns the map on without a yes, and a yes to the earlier provider does not count).
- On an Android 10 emulator with real OpenFreeMap data and points taken from Dhaka's main roads, the line lay on those roads when zoomed and dragged, in the light and dark maps, on a saved trip and in the live tracker. Without internet the offline trail was shown, and the map replaced it by itself once online. Returning from the home screen and a shrunk release build (then still with x86 code) also worked. The points were loaded by a temporary test screen that is not in the app.
- A test on another emulator then found that the line under the trail stayed at "Loading map…" in airplane mode. MapLibre holds its requests back while Android has no connection and reports no failure. The app now stops waiting after 3 seconds without a connection, or 20 seconds with one. Repeated in airplane mode after a fresh install, and again with a stored map: the line said "Map not available. Showing the offline trail.", and the map appeared by itself once online.
- A test on a computer's emulator (`ca2bb536`) then passed on a saved trip and in the live tracker: offline message within 5 to 9 seconds, map back within 6 seconds, and on a saved trip the message after 19 to 22 seconds on a network without internet. It found that in landscape Stop & Save could hardly be reached, and that turning the phone reset the zoom.
- Both are fixed. On the cloud emulator at 700 x 360 dp, Stop & Save, Pause or Resume, and Discard were in view and Stop & Save worked. Zoom and position survived turning the phone both ways in the live tracker, and the zoom survived on a saved trip. That emulator has no Google location service, so its route points were put into the database. New tests: `LiveTrackerLandscapeTest`, which fails with the old layout, and `OnlineTripMapStateTest`.
- The computer's emulator then passed both on build `f1917a33`: turned sideways during a recording, the map kept following, the trip kept counting and Stop & Save saved it. The offline trail kept its zoom both ways.
- Place names do not show with this version on emulators ([MapLibre issue 3648](https://github.com/maplibre/maplibre-native/issues/3648)). They were checked with MapLibre `11.7.1` instead, in Latin letters.
- Not checked: place names with `13.0.2`, a real ride, and any physical phone.

## Starting a trip while the app is out of sight (2026-12-23)

On an Android 15 emulator the Quick Settings tile started no trip in 3 of 3 tries unless the app was in front, and gave no message. Android [refuses a location service that starts from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) without the background location permission, which the app does not ask for. From Android 11 to 13 the service starts but gets no location.

- The tile and the Bluetooth notification now open `StartTripActivity`, which starts the trip while the app is visible and then shows it. If the trip can't start, it says why and opens Trips.
- If the recording service itself can't start or has no location permission, it leaves a "Trip not recording" notification.
- Other ways in were checked in the code: the widgets and launcher shortcuts only open the app, and work hours only classify trips.
- `TripStartTest` covers the tile, the start screen, each reason a trip can't start, resuming, the Bluetooth notification and the service failure. Robolectric does not enforce Android's background rule, so the tile was also checked on an Android 15 emulator: it starts and stops trips with the app closed or behind another app, saves them, and explains when location is denied or switched off.
- That check found two more faults. The tile read the trip state once per tap, before the state changed, so its label was behind in 4 of 5 looks after starting and 5 of 5 after stopping. It now follows the database, and a tap does what the label says. A second tap right after stopping started nothing in 2 of 2 tries. In tests, a start could overtake the stop before it, or be stopped with the trip that was being saved. Commands now run in the order they arrive, and the start screen waits until the trip is recording before it says so. The new tests repeat a stop followed by a start 30 times, and fail if either part of the fix is left out. On the emulator the label then corrected itself in 16 of 16 looks.
- The second tap still failed there, for another reason: after a first tap with the app closed, no later tap started a trip until the app was opened from its icon. `StartTripActivity` had created the app's task, so Android only brought that task forward on the next tap. It now has its own task. On an Android 10 emulator in the cloud (release build, software emulation) the version before recorded the first trip and none of the next 3 taps, two from Home and one in the same open panel. The fixed version recorded all 4 without opening the app in between, stopped each from the tile and saved them. Opening the start screen during a trip showed the live trip and kept recording, and the launcher icon still returned to the app. On an Android 15 emulator the fixed version recorded three trips in a row from the tile, started a trip on a second tap in the same open panel in 3 of 3 tries, and started again after "Stop & Save" in the app, with no crashes.
- Known limit: with the app force-stopped, a quick double tap on the tile (0.4 to 0.6 seconds apart) started nothing in 3 of 5 tries, with no message. The system log shows no start request, so the tap seems to be lost before the start screen opens. Tapping again works. Single taps always worked, and so did a double tap with the app in the background (4 of 4).
- `:core:domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug`: `BUILD SUCCESSFUL in 4m 29s`. Domain `88` and app `168` tests, `0` failures, lint `0` errors, `45` warnings. The six flows of `EndToEndInstrumentationTest` passed in a temporary Robolectric copy. After the tile's second fix the app tests and lint ran again: `171` tests, `0` failures, lint `0` errors, `45` warnings. The third fix changes only the manifest; `TripStartTest`, with a new test for it, and lint passed again. The signed test build of the release variant builds in 4m 18s.

## Stops without movement (2026-12-23)

An emulator test found that a stop of about 200 seconds was not counted when the phone did not move, because the app asked for GPS updates only after 10 m of movement. It now takes a fix every 5 seconds all the time, as it already did while moving, and `StillnessFilter` leaves out those within 10 m of the last recorded point. A stop is recorded as one point when it ends, plus one every three minutes, which is when the live page counts it. Pausing ends a stop, as it already ended distance and active time, so the saved length no longer includes the pause.

- Battery: GPS stays at the same accuracy and interval. Android's documentation says a minimum distance is not a dependable way to save power. A stopped phone now handles a fix every 5 seconds but writes to the database only about 20 times an hour. The real battery use was not measured.
- `StillnessFilterTest` checks that one hour of small GPS wobble counts as one stop and adds no distance. A new test in `RetestRound2Test` runs the recording service through a 200-second stop without movement, and a second stop that lasts until recording ends. It also checks that the first one is counted before the phone moves on.
- `:core:domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug`: `BUILD SUCCESSFUL in 4m 24s`, together with the speed and dialog changes below. Domain `88` and app `159` tests, `0` failures, lint `0` errors, `48` warnings. The six flows of `EndToEndInstrumentationTest` passed in a temporary Robolectric copy.
- An emulator check of the first version, with a fix sent every 5 seconds, found one saved stop after 200 seconds, both when driving on and when ending the trip, and none after 60 seconds. Pausing during a stop did not crash or add distance. It also showed that the live page counted a stop only after driving on, and that a saved stop included a pause. Both are fixed since. Checked again on the emulator, a 200-second stop is counted live after about three minutes and saved once, and a stop with a pause is saved without the paused time.
- The new stop test failed once in a full run and then passed 40 times alone. The cause was an older fault: when the app starts, it marks a recording as interrupted, and a trip started at the same moment, by Bluetooth or the tile, could be marked too and record nothing. `markInterruptedSessions` now leaves out recordings started or resumed since the app started, and a test checks both cases. After that fix, and with the final dialogs, all `250` tests passed (domain `88`, app `162`), lint found `0` errors.

## Speed with long histories (2026-12-23)

Measured with made-up data: 2,501 fills, 4,000 costs, 3,500 trips and one trip of 5,400 GPS points. A temporary Robolectric test opened the real screens in the cloud container (JDK 17, SDK 36), before and after, and read the CPU time of the main thread. Phones are slower, so only the difference matters. Medians of 3 to 9 runs, unless noted:

| Action | Before | After |
|---|---|---|
| Open the data table of the long GPS trip (one run) | 2,142 ms | 78 ms |
| Move that trip's slider 20 steps | 208 ms | 139 ms |
| Change a setting while on Home | 102 ms | 64 ms |
| Open the Timeline in Logs and go back | 262 ms | 201 ms |
| Scroll Home | 64 ms | 42 ms |
| Open Reports | 213 ms | 156 ms |
| Save a fill, database on disk (elapsed time) | 110 ms | 79 ms |

Returning to Home and opening Logs or Reminders changed little. Opening Analytics did not get faster (192 and 216 ms, within the spread between runs).

- `:core:domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`: `BUILD SUCCESSFUL`. Domain `82` and app `152` tests, `0` failures. `:app:lintDebug :app:assembleDebug :app:assembleRelease`: `BUILD SUCCESSFUL in 6m 13s`, lint `0` errors, `48` warnings.
- Together with the dialog fix below, `:core:domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug`: `BUILD SUCCESSFUL in 3m 17s`. Domain `82` and app `153` tests, `0` failures.
- New tests compare the shortcuts with the full calculation on random data: `HomeSummaryTest`, and `PerformanceBehaviorTest`, which adds, edits and deletes fills in 60 steps and compares every interval with a full rebuild. It also checks that a changed setting keeps the records and that switching vehicles never mixes them.
- `107` screens were rendered before and after in light, dark and 1.5x text. `91` are identical. The other `16` differ only in one digit of the clock on the fuel and cost forms.
- The six flows of `EndToEndInstrumentationTest` passed in a temporary Robolectric copy.

An emulator then compared release builds from before and after, with the same made-up data:

| Action | Before | After |
|---|---|---|
| Open the data table of the long GPS trip | froze about 1.9 s | no frame over 60 ms |
| Move that trip's slider | 9.6 to 11.6% late frames | 1.1% |
| Save a fill, until the form closes | 478 to 633 ms | 327 to 356 ms |
| Open the long GPS trip | 9.1 to 14.3% late frames | 6.8 to 9.3%, one long frame remains |
| Scroll the long GPS trip | about 19% late frames | about 19% |

Scrolling Home was slightly smoother. Timeline and Analytics did not change, and a difference in start time could not be shown. The CSV files of three reports were byte-identical between the builds.

- Scrolling the trip stayed slow because each chart painted all 5,400 points with two circles each. Charts now draw at most two points per two pixels, and no overlapping markers. Drawing one such chart in the cloud container went from 170 to 25 ms. Charts of 12 and 40 points look the same as before. This chart change is not in the table above. A second emulator comparison, with and without it, measured scrolling the trip: 19.5 to 29.0% late frames became 3.8 to 13.6%, and the 95th percentile went from 57 to 69 ms to 18 to 44 ms. The longest frame while opening the trip fell from 250 ms, in 5 of 6 runs, to 77 to 89 ms. The slider varied from 1.1% to 26% late frames in both builds on that run, so its gain in the table is uncertain.
- Not checked: a physical phone, and reminder and backup jobs firing on their own.

## Dialogs above the keyboard (2026-12-23)

The second emulator retest passed for the pickers, app lock and full-screen forms, and found buttons behind the keyboard in the tank, trip automation, documents and feedback dialogs. Every dialog with a text field now uses one shared `InputDialog`. In a Linux cloud container (JDK 17, SDK 36):

- An emulator check of the first version found that Edit station kept Save and Cancel behind the keyboard until something was typed, in 7 of 10 tries. The dialog's window fitted its content and stayed centred, so making room for the keyboard moved the window itself. The window now always fills the screen, and only the card in it moves.
- The next emulator check found Save and Cancel in reach in Edit station in 10 of 10 tries, but the bottom edge of Save was cut off by about 20 pixels. The content was sized by the screen, while Android 15 leaves the system bars out of a dialog's window. The content now uses the window's real size. Text fields that were narrower than their dialog now fill it, and two dialogs that had been missed, Add tank and Complete reminder, use `InputDialog` too.
- In landscape the keyboard left about 70 pixels for the form, so typed text was cut off. On screens lower than 480 dp the title and buttons now scroll with the form. Unit choices in the tank and price dialogs wrap onto a second line instead of being squeezed.
- `:core:domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`: `BUILD SUCCESSFUL in 3m 30s`. Domain `82` and app `149` tests, `0` failures. `:app:lintDebug`: `BUILD SUCCESSFUL in 2m`, lint `0` errors, `48` warnings.
- `InputDialogTest` opens a simulated keyboard over tall and short dialogs. It checks that the buttons stay above it, that the rest scrolls, that they stay above it in a window shorter than the screen, that the window keeps its size, that only a tap outside dismisses the dialog, and that a sideways phone shows a whole field and can scroll to every button. The two window checks and the sideways check fail on the version before.
- The six flows of `EndToEndInstrumentationTest` passed in a temporary Robolectric copy.
- On an Android 15 emulator with a real keyboard, all 11 dialogs keep every button in reach, upright and sideways. Turning the phone was tried on three of them: the dialog closes and the app keeps running. Dark mode was not repeated on this version.

## Fixes from the emulator retest of the debug build (2026-12-23)

The retest passed for backup and restore with app lock, the camera, Add trip and the wrong first GPS point. It found an import preview and receipt values lost after two minutes in the picker, Save covered in the trip and reminder dialogs, an unlocked app after pressing Home in a picker, and app lock switched off by a restore. After the fixes, in a Linux cloud container (JDK 17, SDK 36):

- `:core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin`: `BUILD SUCCESSFUL in 3m 57s`. Domain `82` and app `145` tests, `0` failures; lint `0` errors, `49` warnings. One needless version check was then removed; lint (`48` warnings), assembly and `AppLockPickerTest` passed again.
- `AppLockPickerTest` now also covers, on the real screens: import, receipt picture and backup folder after a long wait, Home, Recents and screen off in a picker, Android closing the app with a picker open, and the edit trip and reminder forms. The system's announcements and the closing are simulated, and the receipt text is given instead of read from a picture.
- `RetestRound2Test.restoreKeepsThisPhonesAppLock` restores with app lock on and off. New unit tests: `ReminderInputsTest`, more cases in `AppLockTest` and `TripInputTest` (was `ManualTripInputTest`).
- The six flows of `EndToEndInstrumentationTest` passed again in a temporary Robolectric copy. The new forms were viewed as renders in light and dark, and two of them in 1.5x text.
- Not checked on a phone or emulator: the keyboard in the new forms, and whether Android announces Home and Recents in time while a picker is open.

## Fixes from the 2.0.0 emulator test (2026-12-23)

Testing the signed 2.0.0 build on an emulator found empty backups with app lock on, a camera crash, a covered Save button and lost distance after a wrong first GPS point. After the fixes, in a Linux cloud container (JDK 17, SDK 36):

- `:core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin`: `BUILD SUCCESSFUL in 8m 49s`. Domain `82` and app `136` tests, `0` failures; lint `0` errors, `48` warnings.
- `AppLockPickerTest` runs the real screens with app lock on: a backup, one with a password after the picker stayed open past the limit, restoring an empty and a good file, rotation and leaving mid-entry. With the old lock behaviour put back, it fails.
- `RetestRound2Test.wrongFirstFixDoesNotHoldBackTheTrip` feeds the recording service a far-away first point. New unit tests: `AppLockTest`, `ManualTripInputTest`, `WrongStartDetectorTest`.
- The six flows of `EndToEndInstrumentationTest` passed in a temporary Robolectric copy. The test itself was updated for the new trip form but not run on a device.
- Not checked on a phone or a working emulator: the camera fix, the keyboard in the new trip form, and app lock with the phone's own file picker and unlock prompt.

## New launcher icon (2026-12-23)

Replaced the adaptive icon background and foreground and added a monochrome layer. Ran `:core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` (JDK 17, SDK 34): `BUILD SUCCESSFUL in 1m 53s`, domain `62` tests and app `71` tests with `0` failures, lint `0` errors and `22` warnings, none about icons. All three layers were rendered from the app's resources with Robolectric native graphics and checked by eye. After merging the design, import and release work below, the same tasks (SDK 36): `BUILD SUCCESSFUL in 6m 28s`, domain `78` and app `124` tests with `0` failures, lint `0` errors and `48` warnings, none about icons. Not checked on a phone or emulator; no release build was made with the new icon.

## Imports from other apps (2026-12-23)

Ran in a Linux cloud container (JDK 17, Android SDK 34):

```sh
./gradlew :core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue
```

- `BUILD SUCCESSFUL in 3m 21s`; `64 actionable tasks: 30 executed, 4 from cache, 30 up-to-date`.
- Domain tests: `78` tests, `0` failures; line coverage `3118/3386` (`92.1%`). New: `ImportScannerTest` (16).
- App tests: `96` tests, `0` failures. New: `OtherAppImportTest` (9), which commits imports to an in-memory database.
- Lint: `0` errors, `28` warnings, `1` informational finding. Five warnings were plural hints on new strings; those strings were reworded and lint and assembly were run again (see below).
- After the rewording, `:app:lintDebug :app:assembleDebug`: `BUILD SUCCESSFUL in 39s`; lint `0` errors, `23` warnings, `1` informational finding.
- After merging the usability review below, the same tasks plus `:app:compileDebugAndroidTestKotlin`: `BUILD SUCCESSFUL in 2m 50s`; domain `78` and app `121` tests, `0` failures; lint `0` errors, `24` warnings, `1` informational finding.
- Test files use invented rows under published headers. One published Road Trip export (from the MIT-licensed `nugget/roadtrip-go`, not added here) was also read once: 107 fill-ups, 7 costs and 5 trips, with no invalid row.
- Not checked: exports from a real account of the other apps, a phone or emulator, and `EndToEndInstrumentationTest`. The import preview was only viewed as a Robolectric render (English light, Bengali dark).

## Usability review (2026-12-23)

Ran in the same Linux cloud container (JDK 17, Android SDK 34):

- `:core:domain:test`: `62` tests, `0` failures.
- `:app:testDebugUnitTest`: `112` tests, `0` failures.
- New tests: `RegionDefaultsTest`, `BackupReminderTest`, `VehicleFormInputTest`, `EntryFormInputTest`, and two cases in `DatabaseAndLedgerTest`.
- `:app:lintDebug`: `0` errors, `24` warnings. `:app:assembleDebug`: PASS. `:app:compileDebugAndroidTestKotlin`: PASS.
- `EndToEndInstrumentationTest` was updated for the new forms and labels but not run on a device or emulator. Its six flows passed in a temporary Robolectric copy adapted for Robolectric's timing. Flow 1 now creates its vehicle through the form there too.
- Those flows found that a "Saved" message could cover the Save button of the next form. It is now dismissed when a form opens and drawn above the button.
- Screens were compared as Robolectric renders in light, dark and 1.5x text. Not checked on a phone: how the keyboard and system bars push the edge-to-edge layout, the camera, and TalkBack.

## Design review (2026-12-22)

Ran in a Linux cloud container (JDK 17, Android SDK 34):

```sh
./gradlew :core:domain:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue
```

- Domain tests: `62` tests, `0` failures.
- App tests: `87` tests. The first run had `3` failures in `LiveTripNotificationTest`, which expected ungrouped odometer text (`5235 km`; the app now shows `5,235 km`). After updating those expectations, that class was re-run alone and passed. No application code changed in between.
- New tests: `FormattingTest`, `ChartAxisTest`, `HomeListsTest`, `ThemeContrastTest` (WCAG AA ratios for both themes).
- Lint: `0` errors, `23` warnings, `1` informational finding. Debug assembly: PASS.
- `EndToEndInstrumentationTest` was not run on a device or emulator. Its six flows passed in a temporary Robolectric copy, adapted for Robolectric's timing; flow 1 created its vehicle through the repository because Robolectric never goes idle while the vehicle dialog is open (it does the same on `staging` before this change).
- Screens were compared before and after as Robolectric renders in light, dark and 1.5x text. No physical-device check was made.

## Free OpenStreetMap background map (2026-12-11)

The live-trip and trip-detail trail views now render an OpenStreetMap background through the open-source `osmdroid` viewer (`6.1.20`). The existing Canvas trail, pins, stops, scrubber and controls remain in place above the map. Tiles use HTTPS, carry the app package as the user agent, show OSM attribution, and are cached locally by osmdroid. No Google Maps SDK, API key, billing account or paid provider was added.

The map is an optional network-backed visual layer. When the device is offline or tiles are unavailable, the existing trail/grid rendering still works and no fabricated map data is shown. OpenStreetMap's public tile service is suitable for development and small personal use when attribution and usage policy are respected; before substantial production traffic, configure a hosted OSM-compatible tile provider or self-host tiles to avoid overloading the public service.

Verification after this change: `:core:domain:test` and JaCoCo retained `59` passing tests; `:app:testDebugUnitTest` reported `33` passing tests; `:app:lintDebug` passed with `0` errors, `22` warnings and `1` informational finding; `:app:assembleDebug` completed successfully (`BUILD SUCCESSFUL in 6m 59s`). The rebuilt APK installed in place on the connected Pixel 7 with `adb install -r -t` and MotoLedger relaunched with a live process (`pidof` returned `17705`); no crash was added to the device crash buffer. The app was not uninstalled and device data was not cleared.

## Pixel launch and native-SQLite migration repair (2026-12-11)

### Actual-device diagnosis

The first unlocked cold-launch attempt returned `Status: ok`, `LaunchState: COLD`, `TotalTime: 985`, but the UI returned to the launcher and the process exited. The crash buffer and `dumpsys activity exit-info` confirmed `APP CRASH(EXCEPTION)` at `18:20:10`: `Migration didn't properly handle: tracking_session`. The on-device v1 database contained the callback-created `only_one_active_session` partial index; Room's generated v2 schema did not list that index, so migration validation rejected the extra index. Earlier `am start` success alone did not establish a stable launch; prior processes also subsequently crashed.

### Fix and regression

`Migration(1, 2)` now drops only the custom index metadata inside the upgrade transaction, before Room's schema validation. The existing database `onOpen` callback recreates the partial unique index before use. Existing tables, ledger rows and tracking sessions are retained; no destructive migration, uninstall or data clearing was introduced.

The migration regression now uses Robolectric `SQLiteMode.NATIVE`. It explicitly checks that Room can read the v1 custom index, opens through the production migration path, checks existing vehicle/tank/paused-session data and null capital defaults, and verifies that the recreated partial index rejects a second active session while allowing an ended session. Legacy SQLite coverage had not exposed the on-device index-validation failure.

### Mandatory verification

Ran once after the source/test edits (repository-local JDK 17, Android SDK 34):

```powershell
./gradlew.bat :core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8' '-Dkotlin.daemon.jvm.options=-Xmx1536m'
```

Observed exit `0`: `BUILD SUCCESSFUL in 2m 4s`; `64 actionable tasks: 17 executed, 47 up-to-date`. Transcript retained under ignored `app/build/verification/room-device-migration.log`.

- Domain tests and JaCoCo: `UP-TO-DATE`; XML reports retain `59` tests, `0` failures/errors/skipped, line coverage `2166/2355` (`92.0%`). Not a fresh domain execution.
- App tests: `33` tests, `0` failures/errors/skipped, including the native SQLite migration regression.
- Lint: `0` errors, `22` warnings, `1` informational finding.
- Debug assembly: PASS. APK `84664223` bytes; SHA-256 `3b4b02ef43374619b0161d69f4520c5181624955661f95abac8b46aea1cca935`.
- APK static alignment: `python tools/check_apk_16kb.py app/build/outputs/apk/debug/app-debug.apk` -> `PASS: 10 64-bit libraries, 0 alignment failures`.
- Release signing is not configured (`keystore.properties` absent); conditional signed-release checks do not apply.

### Pixel installation and stable process check

`adb install -r -t app/build/outputs/apk/debug/app-debug.apk` -> `Success`. `am start -W -n com.personal.vehicleledger.debug/com.personal.vehicleledger.MainActivity` -> `Status: ok`, `WaitTime: 3033`. Subsequent `pidof` returned `15497`; the current process was absent from the crash buffer. The upgraded app stayed running, unlike the initial failing launch. No device user data was wiped.

The screen auto-locked during verification (`showing=true`, `inputRestricted=true`); an unlock was requested for the visible-dialog check. After the user unlocked the Pixel, `showing=false` and `inputRestricted=false`. Relaunch delivered the intent to the already-running top activity (`Status: ok`, `WaitTime: 18`). UIAutomator reported 94 nodes belonging to `com.personal.vehicleledger.debug`, with no Android App Compatibility/16 KB warning text. PID remained `15497` across the waiting period and final visible check: stable MotoLedger UI confirmed, compatibility warning absent.

## 16 KB native compatibility repair (2026-12-11)

### Diagnosis and change

The Pixel 7 compatibility dialog named four ARM64 libraries. Direct ELF inspection showed that only CameraX `1.3.4`'s `libimage_processing_util_jni.so` had `PT_LOAD` alignment `4096` (ARM64 and x86-64). The ML Kit, DataStore and graphics-path 64-bit libraries already had `16384` alignment, and all APK native ZIP entries were correctly aligned. No unrelated dependency upgrades or warning-suppression flags were added.

Updated the shared CameraX version to `1.4.2`. Its official AAR metadata requires compile SDK `34`, matching this project; both its image-processing and surface native libraries have `16384` alignment. Bundled offline OCR remains available. References: [Android 16 KB guidance](https://developer.android.com/guide/practices/page-sizes), [CameraX release notes](https://developer.android.com/jetpack/androidx/releases/camera#1.4.2).

Added `tools/check_apk_16kb.py`: standard-library APK checker for every ARM64/x86-64 shared library, checking ELF LOAD alignment, virtual/file offset congruence and uncompressed ZIP data offsets. This is a static check, not a substitute for runtime testing on a 16 KB device.

### Mandatory verification

Ran the complete suite once after the planned edits, using repository-local JDK 17 and Android SDK 34:

```powershell
./gradlew.bat :core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8' '-Dkotlin.daemon.jvm.options=-Xmx1536m'
```

Domain tasks were `UP-TO-DATE`; restored reports contain `59` tests, `0` failures/errors/skipped, with unchanged JaCoCo line coverage `2166/2355` (`92.0%`). App tests reported `33 tests completed, 1 failed`: existing trip lifecycle test expected 3 paused actions but saw 2. Lint and APK assembly passed. Overall: `BUILD FAILED in 2m 42s`; `64 actionable tasks: 29 executed, 35 up-to-date`.

The lifecycle test waited only for the session row, which is committed before startup finishes posting its recording notification. It now joins startup coroutines before submitting GPS samples or pausing. After that test-only repair, ran only affected app tests and lint:

```powershell
./gradlew.bat :app:testDebugUnitTest :app:lintDebug --continue --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8' '-Dkotlin.daemon.jvm.options=-Xmx1536m'
```

Observed: `BUILD SUCCESSFUL in 51s`; `42 actionable tasks: 6 executed, 36 up-to-date`. Final app XML: `33` tests, `0` failures/errors/skipped. Final lint: `0` errors, `22` warnings, `1` informational finding. SDK XML mismatch and inability to strip CameraX binaries were nonfatal; packaged ELF alignment was checked directly. Raw logs: ignored `app/build/verification/16kb-verification.log` and `16kb-app-test-retry.log`. No release signing configuration (`keystore.properties`) is present, so conditional release-signing checks do not apply.

### APK alignment verification

```powershell
python tools/check_apk_16kb.py app/build/outputs/apk/debug/app-debug.apk
```

Before rebuild, the checker exited `1`: `FAIL: 8 64-bit libraries, 8 alignment failures` (four LOAD segments in each CameraX image-processing binary). After rebuild, exit `0`: `PASS: 10 64-bit libraries, 0 alignment failures`; all LOAD alignments are `16384` and all ZIP offset remainders are `0`. Transcripts: ignored `16kb-before.log` and `16kb-after.log`. SDK build-tools `34.0.0`'s `zipalign` rejects the newer `-P` option; ZIP alignment was therefore validated directly by the checker rather than claimed from that unsupported command.

APK: `app/build/outputs/apk/debug/app-debug.apk`, `84664223` bytes, SHA-256 `43408b618c5158761de00292971858364c7c3c414eb98babaee709c934a70b1b`. Application ID `com.personal.vehicleledger.debug`, version `1.1.0-debug` (`2`).

### Pixel 7 installation and launch

`adb devices -l` identified the authorized Pixel 7. `adb install -r -t app/build/outputs/apk/debug/app-debug.apk` returned `Success`; `am start -W -n com.personal.vehicleledger.debug/com.personal.vehicleledger.MainActivity` returned `Status: ok`, `WaitTime: 3084`; `pidof` returned `9286`. No uninstall, clear-data command or user-data wipe was performed.

`getconf PAGE_SIZE` returned `4096`: this is a 4 KB device runtime check. Static 16 KB alignment passed; native execution on a 16 KB device remains untested. The initial UI check was covered by the lock screen (`showing=true`, `inputRestricted=true`); user unlock was requested to confirm the warning visually. The final recheck returned `adb.exe: device not found`; the Pixel disconnected before visual confirmation.

`git diff --check`: PASS, no output. No personal ledger/backup data, secrets, APKs or raw logs are included in the commit.

## Machine handoff verification (2026-12-11)

**Branch/base:** `fix/6-report-cloud-release`; pull from `origin` reported `Already up to date.` at `4908462`. Reviewed the seven incoming commits (inclusive): `e9d67ef`, `1adac4a`, `91f0c75`, `9750fc8`, `5a7246a`, `38d27c6`, `4908462`, with `AGENTS.md` and the 2026-12-11 handoff.

**Environment:** Windows, repository-local Microsoft OpenJDK `17.0.21.1+2`, Android SDK 34, Gradle 8.9. `JAVA_HOME=.toolchain/jdk-17.0.21.1+2`; `ANDROID_HOME=.toolchain/android-sdk` (resolved to absolute paths).

### Regression coverage and fixes

- Migration: creates all 33 v1 tables and indexes from the exported Room schema, inserts synthetic vehicle/tank data, opens through the production v2 builder (validating the migrated schema), and checks preserved values, null capital defaults, capital writes, foreign keys and partial index retention. The database open callback now configures foreign keys across Android's connection pool, including WAL readers.
- Legacy backups: restores plaintext and encrypted schema-v1 `.pvl.zip` archives containing literal legacy vehicle/tank JSON without v2 capital fields. Checks replacement, preserved values, null capital defaults and FK integrity. Uses only synthetic data.
- Capital/quick logging: exact decimal persistence and unknown capital checks; tank-isolated fuel-price defaults, existing-price precedence and preservation of unknown prices while editing. Existing `TcoEngineTest` covers full capital TCO/depreciation and unknown capital.
- Service: actual-cost linkage, schedule advancement/undo, rejected input and injected SQL-failure rollback of cost, odometer and reminder changes. Service completion now uses one repository transaction and handles validation errors.
- Compilation fixes: removed duplicate `LocalAutoBackupWorker`, fixed delegated `heroBitmap` smart cast and added the fuel form's Material API opt-in.
- PDF TCO totals/ratios now use `BigDecimal`/`DECIMAL128` until drawing conversion; removed minimum donut sweep distortion. Existing trip lifecycle test now joins action coroutines instead of polling notifications for one second.

### Verification invocation and observed failures

No tests ran between individual planned edits. One combined mandatory pass was started after those edits:

```powershell
./gradlew.bat :core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8' '-Dkotlin.daemon.jvm.options=-Xmx1536m'
```

Observed: domain tests/JaCoCo `FROM-CACHE`; app compilation failed with duplicate worker, delegated image smart-cast and experimental Material API errors. `BUILD FAILED in 43s`; `42 actionable tasks: 6 executed, 2 from cache, 34 up-to-date`.

After compilation fixes, only the blocked app gates were retried:

```powershell
./gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8' '-Dkotlin.daemon.jvm.options=-Xmx1536m'
```

Observed: `33 tests completed, 2 failed`: migration foreign-key query expected `1`, saw `0`; existing lifecycle paused notification expected `3` actions, saw `2`. Lint and APK assembly passed. `BUILD FAILED in 3m 25s`; `60 actionable tasks: 21 executed, 39 up-to-date`. After fixing both failures, the same app-only command verified the affected code. Domain tests were not repeated.

### Final domain tests and JaCoCo

**PASS, FROM-CACHE**: restored XML contains `59` tests, `0` failures, `0` errors, `0` skipped. Lines `2166/2355` (`92.0%`); instructions `23841/28780` (`82.8%`); branches `1626/2751` (`59.1%`); classes `140/153` (`91.5%`). These are cached results, not fresh domain test execution.

### Final app unit/Robolectric tests

**PASS**: `33` tests, `0` failures, `0` errors, `0` skipped. Classes: `CloudBackupTest` 5, `DatabaseAndLedgerTest` 14, `ImportAndBackupIntegrationTest` 4, `LiveTripNotificationTest` 6, `MigrationCompatibilityTest` 1, `PdfAndProviderTest` 3. Evidence: `app/build/test-results/testDebugUnitTest/TEST-*.xml`.

### Final lint

`:app:lintDebug`: **PASS**, `0` errors, `22` warnings, `1` informational finding. Evidence: `app/build/reports/lint-results-debug.xml` and `.html`. The SDK XML-version warning is a nonfatal SDK/tooling mismatch. Remaining lint warnings include dependency/custom-check age, unused attributes/resources and platform/shortcut recommendations; no lint errors remain.

### Final debug assembly

`:app:assembleDebug`: **PASS**. Final app-only invocation exited `0`: `BUILD SUCCESSFUL in 2m 7s`; `60 actionable tasks: 17 executed, 43 up-to-date`.

- APK: `app/build/outputs/apk/debug/app-debug.apk`, `73021679` bytes.
- SHA-256: `4d45bd91410972c04b10733f8e202971b373e9f6857dee78a44c449fd28f2be7`.
- Output metadata: application ID `com.personal.vehicleledger.debug`, version code `2`, version name `1.1.0-debug`.
- `keystore.properties` is absent: release signing is not configured, so conditional signed-release assembly/signature verification was not applicable.
- Raw build transcripts retained locally under ignored `app/build/verification/`.

### Pixel 7 ADB installation

**SKIPPED: no connected devices.** Both initial and final `adb devices -l` returned only `List of devices attached` with no device rows. No install, uninstall, launch or device-data change was attempted.

### Git hygiene

`git diff --check`: **PASS**, no output. Commit contains source, synthetic regression tests and this report; build logs/APKs, secrets, signing material and personal backups are excluded.

## Issue #6 verification (2026-12-08)

**Environment:** Windows 11 x64 (`Build 26100`), Microsoft OpenJDK `17.0.21.1+2`, Android SDK 34 (`platform-tools`, `platforms;android-34`, `build-tools;34.0.0`, `emulator` 37.3.10.0 with `WHPX` acceleration), Gradle 8.9, AGP 8.5.2, Kotlin 2.0.20, Android 14 AVD `pvl_api34` (`pixel_6`, `system-images;android-34;google_apis;x86_64`, `hw.ramSize=1536`, SwiftShader).

### Diagnosis of prior environment issues & regressions reproduced on `6480ea8`
1. **AGP 8.5.2 resolution:** Resolved cleanly via `services.gradle.org`, `dl.google.com/dl/android/maven2`, `repo.maven.apache.org`, and `plugins.gradle.org` once JDK 17 and Android SDK 34 were configured locally. (On Windows with `-Xmx4g` and unbounded workers, default Gradle daemon memory hit the Windows paging-file commit limit; bounding with `--max-workers=2 -Dorg.gradle.jvmargs=-Xmx2048m -Dkotlin.daemon.jvmargs=-Xmx1536m` resolved it cleanly.)
2. **`e2e_05_tcoInteractiveDashboardAndDatePresets` failure on `6480ea8`:** `EndToEndInstrumentationTest.kt:375` asserted `"400.0 km"`, whereas `TcoUnitEconomicsCard` formats distance with `BigDecimal.plain()` (`stripTrailingZeros()`), rendering `"400 km"`. Fixed in `EndToEndInstrumentationTest.kt` and expanded `e2e_05` to also verify in-range (`125 km`, `12.5 km/L`) and future-dated (`+5d`) fuel fills plus Operating Cost preview assertions.
3. **Operating Cost CSV disclaimer omission:** `ReportBuilder.toCsv` dropped `doc.disclaimers` (and empty-report notes). Updated `ReportBuilder.toCsv` to emit `Note` disclaimer rows (including `"Operating costs exclude depreciation. Purchase and resale values are unavailable."`) and added assertions in `TcoEngineTest`.
4. **Cloud backup UI stale list & `JsonNull` parsing:** `NativeBackupTab` kept stale `remoteBackups` across provider switches and failed `listBackups` calls, and `CloudBackupManager` used `.content` instead of `.contentOrNull` on several JSON fields. Fixed both and added regression tests in `CloudBackupTest`.

### Observed checks (after final edits)
| Suite / Gate | Command | Result | Observed Details |
|---|---|---|---|
| Pure Domain Unit Tests | `.\gradlew.bat :core:domain:test :core:domain:jacocoTestReport --no-daemon --max-workers=2` | **PASS** | `59` tests run, `0` failures, `0` errors, `0` skipped (`TcoEngineTest` 4, `NativeBackupAndReportTest` 3, etc.) |
| Domain Coverage (JaCoCo) | `core/domain/build/reports/jacoco/test/jacocoTestReport.xml` | **PASS** | Line: `2166/2355` (`92.0%`); Instruction: `23841/28780` (`82.8%`); Class: `140/153` (`91.5%`); Branch: `1626/2751` (`59.1%`) |
| App Robolectric / Room Integration Tests | `.\gradlew.bat :app:testDebugUnitTest --no-daemon --max-workers=1` | **PASS** | `28` tests run (`CloudBackupTest` 5, `DatabaseAndLedgerTest` 11, `ImportAndBackupIntegrationTest` 3, `LiveTripNotificationTest` 6, `PdfAndProviderTest` 3), `0` failures, `0` errors, `0` skipped |
| Android Lint | `.\gradlew.bat :app:lintDebug --no-daemon --max-workers=1` | **PASS** | `0` errors, `19` warnings (`app/build/reports/lint-results-debug.xml`) |
| Debug & Test APK Assembly | `.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon --max-workers=1` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` |
| Android 14 Emulator Instrumentation E2E | `.\gradlew.bat :app:connectedDebugAndroidTest --no-daemon --max-workers=1 "-Dorg.gradle.jvmargs=-Xmx384m -XX:MaxMetaspaceSize=256m -XX:CompressedClassSpaceSize=64m -Dfile.encoding=UTF-8"` | **PASS** | `6/6` passed on `pvl_api34(AVD) - 14` (`e2e_01`–`e2e_06`, including Garage Home hero photo and cross-screen `VehicleSwitcherBar` across Home, Logs, and Trips); `0` failures, `0` skipped |
| Live Multi-Vehicle Fuelio & Cross-Screen Switching (`pvl_api34`) | Android SAF import + `uiautomator` + `screencap` + `logcat` audit | **PASS** | Imported multi-vehicle `.fuelio.zip` via DocumentsUI (`2` vehicles, `2` tanks, `61` fills, `27` costs, `455` trip logs, `32` linked routes, `5` attachments; `626/626` rows `Status: PASS`). Verified live switching via `VehicleSwitcherBar` across Classic Home, Garage Home (with per-vehicle hero photo isolation), Logs (`53` vs `8` fills), Trips (`456` vs `2` trips), Analytics (`9.26` vs `19.47 BDT/km`), and Reports. Verified `320dp` (`720x1600`, `360` density) + `1.3x` font scale without overlap/clipping, restored display settings, and confirmed `0` `FATAL EXCEPTION`/`ANR` entries in `logcat`. |
| Android 17 Emulator (`pvl_api37`, Pixel 10, `API 37.0`) | `adb install -r -t app-debug.apk`, `am start -W ...MainActivity`, `am instrument` | **SMOKE PASS / ESPRESSO BLOCKED** | `pvl_api37` (`release=17`, `sdk=37`, `sdk_full=37.0`, `CE2A.260420.051.A3`) cold-launched (`TotalTime: 3344 ms`) and reinstalled in-place with `0` `AndroidRuntime` crashes. `EndToEndInstrumentationTest` (`5/5`) failed in `androidx.test.espresso.base.InputManagerEventInjectionStrategy.initialize` (`NoSuchMethodException: android.hardware.input.InputManager.getInstance []` — Espresso 3.5.x reflection incompatibility on Android 17, not an app bug). |
| Debug APK Metadata & Signature | `apkanalyzer apk summary`, `aapt2 dump badging`, `apksigner verify --verbose --print-certs` | **PASS** | `com.personal.vehicleledger.debug`, `versionCode = 2`, `versionName = 1.1.0-debug`, `minSdk = 26`, `targetSdk = 34`, APK Signature Scheme v2 = `true` (Android Debug cert); `defaultConfig` release ID `com.personal.vehicleledger`, `versionCode = 2`, `versionName = "1.1.0"` |
| Patch Whitespace Check | `git diff --check` | **PASS** | `0` whitespace errors |

### Pending / Remaining Gates Before Merge
- **Signed release APK & same-signature upgrade (`versionCode` `1` -> `2`):** Pending owner release signing setup (`keystore.properties` not present in checkout) and prior `versionCode = 1` signed APK for in-place upgrade verification.
- **Live Drive / Dropbox OAuth smoke test:** Pending owner-configured OAuth2 client IDs and test accounts (all HTTP 401 refresh/retry, rotation, rejected refresh, and multi-page Dropbox cursor/failure flows are verified via OkHttp fixtures in `CloudBackupTest`).
- **Independent PR review:** PR #7 remains in draft targeting `staging`.

Prior verification entries below describe earlier builds.


**Date:** 2026-12-05
**Lead QA Environment:** macOS (Intel Core i7-7700HQ, 16 GB RAM), JDK 17.0.21.1+2 (`.toolchain/`), Android SDK API 34 (`compileSdk = 34`, `targetSdk = 34`, `minSdk = 26`), Gradle 8.9, AGP 8.5.2, Kotlin 2.0.20, Android 14 AVD `pvl_api34` (`pixel_6`, `system-images;android-34;google_apis;x86_64`, software SwiftShader).

## 1. Automated Verification Summary (Phases 1–4 Final Code)

| Suite / Gate | Command | Result | Observed Details |
|---|---|---|---|
| Pure Domain Unit Tests | `./gradlew :core:domain:test :core:domain:jacocoTestReport` | **PASS** | `53` tests run, `0` failures, `0` errors, `0` skipped |
| Domain Coverage (JaCoCo) | `core/domain/build/reports/jacoco/test/jacocoTestReport.xml` | **PASS** | Line: `1908/2086` (`91.5%`); Instruction: `21727/26532` (`81.9%`); Class: `127/141` (`90.1%`); Branch: `1535/2619` (`58.6%`) |
| App Robolectric / Room Integration Tests | `./gradlew :app:testDebugUnitTest` | **PASS** | `11` tests run (`DatabaseAndLedgerTest` 7, `ImportAndBackupIntegrationTest` 2, `PdfAndProviderTest` 2), `0` failures, `0` errors, `0` skipped |
| Android 14 Emulator Instrumentation E2E | `./gradlew :app:connectedDebugAndroidTest` | **PASS** | `4/4` full-stack UI & platform tests passed on `pvl_api34(AVD) - 14`, `0` failures, `0` skipped |
| Android Lint | `./gradlew :app:lintDebug` | **PASS** | `0` errors (`lintVitalRelease` also passed) |
| Debug APK Assembly | `./gradlew :app:assembleDebug` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` |
| Signed R8 Release APK Assembly | `./gradlew :app:assembleRelease` | **PASS** | `app/build/outputs/apk/release/app-release.apk` (`isMinifyEnabled = true`, `isShrinkResources = true`, signed with local `.toolchain/local-release.jks`) |
| Signed Release App Bundle | `./gradlew :app:bundleRelease` | **PASS** | `app/build/outputs/bundle/release/app-release.aab` |
| APK Signature Verification | `apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk` | **PASS** | `Verifies`, APK Signature Scheme v2 = `true`, Signer #1 RSA 2048-bit (`CN=Personal Vehicle Ledger, O=Personal, L=Dhaka, C=BD`), cert SHA-256 `62e06133e8ebc7a89b545716b8d48b43ac85635625ee821cb925eb59973d617e` |

## 2. Emulator E2E Test Cases (`EndToEndInstrumentationTest` on `pvl_api34` API 34)
1. `e2e_01_garageFuelLedgerEconomyAndOdometerResetGuard`: Created vehicle `"Dhaka Sedan"` through Compose Garage UI, entered 3 sequential fuel fills (Full 1000 km / 40 L / 100 BDT, Partial 1200 km / 10 L / 110 BDT, Full 1500 km / 30 L / 120 BDT), verified Dashboard displayed `12.5` km/L (Latest & Weighted) and `Fuel: 8700 BDT`, and verified entering a lower reading (`1100 km`) displayed `"Confirm Odometer Reset?"` blocking save until confirmed.
2. `e2e_02_costsAnalyticsCalculatorReportsAndNativeAndroidPdf`: Added Expense (`Engine Oil`, 1500 BDT) and Income (`Rebate`, 200 BDT), verified Home net spend (`Other: 1500 BDT`, `Income: 200 BDT`, `Net: 1300 BDT`), verified Analytics (`Net spend: 1300 BDT`), verified Calculator (`300 km` / `12.5` -> `Required Fuel: 24`, `Estimated Cost: 3000 BDT`), verified Seller report redaction preview, and rendered all 9 report types through real Android `PdfDocument` JNI (`%PDF-`, > 800 bytes each).
3. `e2e_03_fuelioFullZipMigrationEncryptedBackupAndAndroidKeystore`: Tested real Android Keystore `SecureCredentialStore` round-trip, imported `synthetic-full.fuelio.zip` via `FuelioImportEngine` (1 vehicle, 3 fills, 2 actual costs, 1 template, 2 attachments, 1 GPX trip, 1 archived unknown, `8700` BDT), decoded both PNG media thumbnails with Android `BitmapFactory`, verified idempotent reimport (0 new records), exported encrypted `.pvl.zip`, verified credential secret excluded from archive, wiped DB, verified wrong password rejected cleanly, and verified exact full restore with correct password.
4. `e2e_04_manualTripOdometerProposalExploreStationsAndBengaliLocale`: Added manual trip (`42 km`, `Gulshan -> Uttara`), approved odometer update (`+42 km`), added local station (`Meghna Pump`, `125 BDT/L`) in Explore, inspected Settings Provider Capability Matrix, switched locale to `বাংলা`, and verified live bottom-navigation localization (`হোম`, `লগ`, `ট্রিপ`).

## 3. Additional Unit & Integration Coverage Added in Phases 1–3
- **Phase 1 (`DatabaseAndLedgerTest`):** Bluetooth binding upsert/lookup/toggle/delete, `WorkScheduleEntity` `WorkRule` day-mask CRUD, `RoutePlanEntity`/`RouteStopEntity` upsert & `deletePlan` cascade, and tank `economyUnit` update with segment recalculation.
- **Phase 2 (`DomainTests` + `DatabaseAndLedgerTest`):** Bengali numeral (`০–৯`) & bilingual receipt parsing (`লিটার`, `টাকা`), CNG `m³` receipts, `ReceiptParser.parseOdometer`, and Vehicle Glovebox `AttachmentEntity` SHA-256 deduplication + orphan media file cleanup.
- **Phase 3 (`DomainTests` + `NativeBackupAndReportTest` + `DatabaseAndLedgerTest`):** Station weighted-economy leaderboard, consumption anomaly detection, predictive odometer service ETA, Work vs Private tax mileage summary, `ReportBuilder` chart series gating (Seller vs Cost of Ownership), and `CloudBackupManager` S256 PKCE verifier/redirect URI generation & disconnect.

## 4. Live Verification of R8-Minified Release APK (`pvl_api34`)
- **In-Place Upgrade & Cold Launch:** Installed R8-minified `app-release.apk` (`49,682,064` bytes) cleanly via `adb install -r` over prior database -> `Success`; cold launch `TotalTime: 865 ms`; preserved imported fleet (`TVS NTorq`, `53 fills`, `Latest: 33.14 km/L`, `456 trips • 2319.5 km`).
- **Deep Links & Predictive Maintenance:** Routed `pvl://trips` and `pvl://reminders` (`Predicted due: 2026-12-06 (~0d at 19.2 km/day)`).
- **Deep Analytics & Glovebox UI:** Verified `30D`/`90D`/`YTD`/`1Y`/`All` range chips, `Running cost: 9.26 BDT/km`, `Expense Breakdown by Category`, `Work vs Private Tax Mileage`, `Station Fuel-Quality Leaderboard` (top station `Dhaka - SP Filling Station` at `33.41 km/L`), and `TVS NTorq Glovebox` dialog.
- **Multi-Vehicle `.fuelio.zip` Re-Import Under R8:** Selected `25.58 MB` Fuelio archive via Android SAF DocumentsUI picker -> `2 CSV, 5 media, 19 GPX, 82 routes, 455 trips, 0 archived unknowns`, `MERGE` reconciliation `Status: PASS`, and live `Import History (2)` update.
- **Cloud Backup UI & Bengali Locale (`বাংলা`):** Verified `Native & Cloud` OAuth2 PKCE + SAF UI, switched to `বাংলা` verifying localized headers (`গ্যারেজ ও টুলস`, `গ্যারেজ ও যানবাহন`, `অ্যানালিটিক্স ও চার্ট`), and returned to `English`.
- **`logcat` Audit:** `ZERO_CRASHES_OR_ANRS` (`0` fatal exceptions, `0` ANRs, `0` R8 missing-class or serialization errors).

## 5. Build Artifacts & Checksums

| Artifact | Path | Size (bytes) | SHA-256 |
|---|---|---|---|
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | `71881232` | `157a585e4b847193e33b1cba9b3782048a4b123d8ad8b625064eb7f8e0b9e1ec` |
| Signed R8 Release APK | `app/build/outputs/apk/release/app-release.apk` | `49682064` | `bc5d78693098680e026d622be668d1145084c5737f54dd4eff0fa950b2af4f96` |
| Signed Release App Bundle | `app/build/outputs/bundle/release/app-release.aab` | `30265666` | `d4a6ca7c4e466b73352cbc3774f27f34f7ed7b8c6caf3adb70422f0ac0d3a4db` |

## 6. Remaining Physical Hardware & Optional Provider Gates
1. Physical device verification for 60-minute screen-off GPS battery (`NFR-05`), paired car Bluetooth `ACL_CONNECTED`/`DISCONNECTED` (`FR-13`), CameraX live capture on physical optics (`FR-07`), launcher widget pins & Quick Settings tile toggle (`FR-20`), TalkBack + 200% font scale (`NFR-08`), and Android Auto DHU / car head unit (`FR-21`).
2. Optional live external provider tests if owner configures an OpenRouteService key, HTTPS station price feed, or Drive/Dropbox OAuth2 Client ID.
