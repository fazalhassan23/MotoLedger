# MotoLedger shortcomings report

Audit date: 22 December 2026

MotoLedger’s basic fuel and cost logging is sound, but several features give wrong numbers or stop working without telling you. The most serious are recurring costs, ownership cost, odometer handling, reminders and automatic Bluetooth trips.

This report covers the newest code, on `refactor/architecture-cleanup` (commit 307715b), which has not been released. Most findings also apply to the released v1.1.0. Items marked **new code only** do not.

**Reproduced** means a test I wrote showed the bug. **From code** means I read it in the code but did not trigger it.

## Fix these first

| # | Problem | What it does to you | Proof |
| --- | --- | --- | --- |
| 1 | Recurring costs stop after two postings | Monthly insurance or parking silently disappears from your totals | Reproduced |
| 2 | Ownership cost charges all depreciation to any period (new code only) | A 30-day report shows the whole lifetime loss in value | Reproduced |
| 3 | Wrong odometer readings are accepted, most easily on costs | After a reading typed too high, your next real fuel entry is refused as too low | Reproduced |
| 4 | Applying an older trip adds its distance twice | The odometer runs ahead of the real one | Reproduced |
| 5 | Distance reminders end if no odometer was ever logged | The next oil change is never reminded; otherwise it counts from your last logged reading, which may be old | Reproduced |
| 6 | Restore has no confirmation, and a failed one deletes photos | A wrong file replaces your whole ledger; a damaged one can delete photos you still have | Photo loss reproduced; no confirmation from code |
| 7 | Bluetooth auto-start breaks Android 14 rules | Rides are likely not recorded, and the app may crash | From code and Android rules |
| 8 | Automatic backup failures are hidden | You can believe you are backed up when you are not | From code |
| 9 | A receipt on a backdated fill goes to the newest fill | Proof of purchase sits on the wrong entry | From code |
| 10 | Confirming an odometer reset drops fields | Discount, station, city, notes and tank levels are lost | From code |

## Wrong numbers and lost data

These matter most because the app usually gives no sign that anything went wrong.

### Costs and reports

- **Recurring costs stop (reproduced).** The next date is always calculated as the first repeat, so a monthly cost posts twice and never again (`LedgerRepository.kt:578`).
- **Recurring costs can come back.** Editing a posted recurring cost removes its link to the schedule, and deleting it removes the record that it was posted. The 12-hour background job can then post it again. From code.
- **Depreciation is not spread over time (reproduced, new code only).** A bike bought for 300,000 and now worth 200,000 shows a 100,000 loss in a 30-day report. That becomes 1,217,500 a year (`TcoEngine.kt:154`).
- **Two answers for cost per km.** Analytics uses only distance between full tanks, while Reports uses the odometer range. The same vehicle can show different figures. From code.
- **Two-tank vehicles are mixed.** Reports add petrol litres and CNG cubic metres together and use the first tank’s unit. From code.
- **Other currencies disappear.** Reports leave out rows in another currency without a note. From code.
- **Negative costs are accepted (reproduced).** A cost of -500 saves normally.
- **Drafts are not labelled.** Draft costs are excluded from totals but look the same in the log. From code.

### Odometer and fuel entries

- **Costs skip the odometer check (reproduced).** After fills at 1,000 km, a cost typed as 11,000 km was saved. The real fill at 1,200 km was then refused. A fuel entry typed as 11,000 km has the same effect, because the app never warns about a large jump. Costs also accept readings lower than an earlier one, which fuel entries refuse (`LedgerRepository.kt:462`).
- **Older trips are counted twice (reproduced).** With the odometer at 1,100 km, applying an earlier 50 km trip moved it to 1,150 km (`LedgerRepository.kt:701`).
- **Deleted trips leave their odometer reading behind.** From code.
- **Moving a fill to another tank leaves old results (reproduced).** The first tank keeps fuel economy intervals that point to the moved fill.
- **Confirming an odometer reset loses details.** Discount, excluded distance, tank levels, station, city, weather and notes are not saved (`LogsAndForms.kt:790`). From code.
- **Receipts can attach to the wrong fill.** A new backdated fill passes its receipt to the newest one (`MainViewModel.kt:341`). From code.
- **Gallon prices are wrong on edit.** The price is stored per litre but shown as if per gallon, so it shrinks each time you save. From code.
- **Some numbers vanish.** Entries such as `1,250`, `12,5` or typed Bengali digits are not understood. In optional fields the value is dropped without a message. From code.
- **An old unit price can stay.** Typing quantity and total keeps the prefilled price, so the three values disagree. From code.

### Reminders

- **Distance reminders end early (reproduced).** The app fills in your last logged odometer when you complete one. If none was ever logged, the reminder is finished for good. If the last reading is old, the next service is due too early.
- **Undo is incomplete.** It leaves the linked cost in place. From code.
- **Completion is always dated today.** You cannot record a service done last week. From code.

### Backup and restore

- **No confirmation or preview before a restore.** Picking a file starts the replacement, locally or from the cloud. There is no undo afterwards. From code.
- **A failed restore deletes current photos (reproduced).** Photos that exist in both the backup and the app are removed when the restore stops with an error. In my trial the vehicles, costs, trips and reminders survived.
- **The fallback after a failed restore is partial.** It only knows how to put back vehicles, tanks, odometer, fuel and costs (`NativeBackupEngine.kt:294`). From code.
- **Backup failures are hidden.** The daily local backup ignores every error, and the cloud backup ignores the upload result. No last successful backup is shown. From code.
- **Old backups are never cleaned up.** The daily job adds a new file forever, and the cloud limit of five is stored but not used. From code.
- **Bluetooth pairings are not in the backup.** You must set them up again after a restore. From code.
- **Large ledgers may fail to back up.** The whole backup, photos included, is held in memory. From code.

## Trips and GPS

Manual recording has a sensible design, but automatic and interrupted trips are unreliable. Everything here is from code, because no ride was tested on a phone.

- **Bluetooth auto-start is likely to fail on Android 14 and later.** Android [does not let an app create a location service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) and throws an error when it tries. MotoLedger’s fallback only covers the request to start, not this later error, so a crash is likely.
- **A brief Bluetooth drop ends the trip.** A 120-second grace period is saved but never used.
- **Trips break after a phone restart.** The recording clock starts again, so every new point is rejected as out of order.
- **Approximate location gives a 0 km trip.** The app accepts that permission but rejects points less accurate than 50 metres, with no warning.
- **Signal gaps lose distance.** After a gap of more than two minutes, the missing distance is dropped but the time still counts.
- **Recording does not restart by itself.** If Android closes the service, you must notice and resume the trip.
- **Long trips get slower.** Each new point recalculates the whole trip.
- **Delete Trip has no confirmation.** Discarding a live trip does ask first.
- **Overnight work hours are refused.** A shift such as 22:00 to 06:00 cannot be saved, although the README says it works.
- **Units are inconsistent.** Mile users see rates labelled per mile but calculated per km, and trip details always show km/h.
- **The live map uses the internet without asking (new code only).** It sends the area you are riding in to OpenStreetMap, although the app promises optional online services. OpenStreetMap gives [no guarantee and may block access without notice](https://operations.osmfoundation.org/policies/tiles/).
- **Trips are hard to find.** The list has no search or filters, and place names only come from saved stations nearby.

## Everyday use

Many things can be created but not changed later, so an early mistake is hard to fix. All of these are from code.

### Things you cannot edit or remove

| Item | What is missing |
| --- | --- |
| Reminder | Edit, delete |
| Recurring cost | Edit, pause, delete, choice of category, income, intervals in days |
| Vehicle | Changing currency, distance unit, time zone or fuel type; reordering |
| Tank | Delete |
| Cost category | Rename, delete |
| Trip category | Adding your own |
| Fuel station | Edit, delete, price update |
| App defaults | Currency, distance unit, quantity unit, time zone |

### Confusing or risky behaviour

- **Rotating the phone can clear a form.** Typed fuel and cost entries are not kept when Android rebuilds the screen.
- **The cost form does not warn about unsaved changes.** The fuel form does.
- **Reminder alerts may never appear.** On Android 13 and later, notification permission is only requested when you start a trip. If you never record one, you get no alerts and no warning.
- **Dates are typed by hand in several places.** An invalid date is ignored or replaced without a message.
- **Maintenance presets start on Motorcycle, even for a car.**
- **Logs have no date or category filters, and reports have no custom date range.**
- **The fuel efficiency report shows internal codes** in its From and To columns instead of dates.
- **Maintenance History and Seller reports include unrelated costs,** such as parking and tolls.
- **Reset Preferences has no confirmation,** and it also turns off automatic backup.
- **Technical words show in the app,** such as VIRTUAL and RECORDING.

### Maps, stations and online extras

- **Without a location, the app assumes Dhaka.** Weather and nearby stations can be for the wrong city.
- **Weather on an older fill uses where you are now,** not where you filled up.
- **The cheapest station only works for petrol.** Diesel, octane, CNG and electric users get no ranking.
- **The price feed setting does nothing.** The code to download prices exists but is never called.
- **The route planner is impractical.** You type latitude and longitude, and you need your own OpenRouteService key.
- **Direct cloud backup needs a developer setup.** You create your own Google client ID. Google also [blocks this sign-in method by default for new Android apps](https://developers.googleblog.com/en/improving-user-safety-in-oauth-flows-through-new-oauth-custom-uri-scheme-restrictions/), unless it is enabled in advanced settings.
- **Android Auto is very limited.** It lists six stations and cannot start a trip or log fuel.

### Language and accessibility

- **Bengali is mostly missing.** About 54 pieces of text can be translated, while more than 400 are fixed in English.
- **Receipt scanning reads Latin letters only,** so Bengali receipts will not work.
- **Screen reader and large text support are untested.**

## Missing features

I found none of these in the app. They are gaps, not bugs, and some may be outside what you want.

- Totals across all vehicles
- Budgets and comparison with an earlier period
- Sync between phones, or sharing a vehicle with someone
- Tyre and parts history
- Loan or instalment tracking
- Charging details for electric vehicles
- Choosing your own columns for a report, and importing a single GPX route (the README lists GPX import, but it only works inside a Fuelio import)

## Security and privacy

Manual backups can be encrypted well, but automatic copies and the app lock are weaker than they look. All of these are from code.

- **Automatic backups are not encrypted.** The app says so for local backups but not for cloud backups.
- **The app lock can be seen around.** Your data can still appear in the recent apps view and in screenshots.
- **The lock opens without a check** if the phone has no fingerprint, face or screen lock set.
- **Reminder titles show in notifications.**
- **A lost phone means lost data** unless you made a backup, because Android’s own backup is turned off.
- **Receipt photos are stored unencrypted at full size.**
- **Saved sign-ins may vanish.** If the phone’s secure storage fails, they are lost when the app restarts.

## Release and engineering

The app builds and its tests pass, but it could not be submitted to Google Play today.

- **The target Android version is too old for Google Play.** The app targets Android 14 (level 34). [New apps and updates have needed level 36 since 31 August 2026](https://developer.android.com/google/play/requirements/target-sdk). The project also turns off the warning about this. Installing the APK directly is not affected.
- **The newest code is not released.** It is 11 commits ahead of the staging branch, with no open pull request. It still calls itself version 1.1.0, the same as the released build.
- **v1.1.0 is marked as a pre-release on GitHub.**
- **No automatic checks run on GitHub.** A broken change would not be caught there.
- **Tests miss the serious bugs.** All 92 existing tests pass. The recurring cost test, for example, posts only one date.
- **Documents are out of date.** Some use the old app name, old counts or the wrong database version.

## What was checked

| Check | Result |
| --- | --- |
| Existing tests | 92 of 92 passed (59 calculation, 33 app) |
| Build | Debug APK built |
| Android code check (lint) | 0 errors, 22 warnings |
| Tests I wrote to trigger bugs | 8 bugs reproduced; 1 suspected trip and reminder loss after a failed restore did not occur |
| Phone or emulator | Not run |

The main tests are in the appendix of [FIX_INSTRUCTIONS.md](FIX_INSTRUCTIONS.md). No app code was changed.

Still untested on a real phone: long rides with the screen off, car Bluetooth, receipt scanning, widgets, Android Auto, live cloud backup and importing a real Fuelio file. I only skimmed the Fuelio import, PDF export and camera code, so more problems may exist there.

## What works well

- Money and quantities use exact decimal arithmetic.
- Fuel economy is weighted correctly across fills.
- Different currencies are never added together in cost reports.
- Manual backups can be encrypted with a password.
- Core logging works without internet.

## Suggested order

1. Fix recurring costs, reminders, odometer checks and depreciation, with a test for each.
2. Make restore ask first, protect photos, and show when the last backup worked.
3. Fix Bluetooth trips and test real rides on a phone.
4. Add edit and delete for reminders, recurring costs and stations.
5. Move to Android level 36 if you plan to use Google Play, then release.
