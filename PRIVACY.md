# MotoLedger privacy policy

Last updated: 23 December 2026

MotoLedger is an Android app for recording fuel, costs, reminders and trips for your vehicles. It has no accounts and no ads, and the developer runs no server that receives your data.

## What stays on your phone

Vehicles, fill-ups, costs, reminders, trips, GPS tracks, photos and settings are stored in the app's private storage on your phone. The developer cannot see them. They leave your phone only when you export or share them, or turn on one of the services below.

## Permissions

| Permission | Used for |
|---|---|
| Location | Recording a trip you start, and filling in a location when you ask. Recording shows a notification and can continue while the screen is off until you stop it. |
| Camera | Taking photos of receipts, pumps and odometers. |
| Bluetooth | Offering to start or stop a trip when a vehicle you have linked connects or disconnects. |
| Notifications | Reminders and the trip recording notification. |
| Biometrics | Unlocking the app, if you turn on app lock. The app never receives your fingerprint or face data. |

## Optional online services

These are off until you turn them on or set them up. Each request goes from your phone straight to the provider, which also sees your IP address and handles the request under its own privacy policy.

| Service | What is sent |
|---|---|
| Weather (Open-Meteo) | The location and date of the entry |
| Nearby stations (Overpass, OpenStreetMap) | The area being searched |
| Map behind trips ([OpenFreeMap](https://openfreemap.org/privacy/)) | The map area being viewed, which shows roughly where a trip was. The recorded route itself is not sent. |
| Route planning (OpenRouteService) | The points of the route and your own API key |
| Price feed | A request to the web address you enter |
| Cloud backup (Google Drive or Dropbox) | Your backup file, sent to your own account. Backups you upload by hand can be encrypted with a password; automatic ones are not encrypted. |

## Reading receipts and odometers

Photos are read on your phone. The version from F-Droid uses Tesseract, which sends nothing.

The version from GitHub and Google Play uses Google ML Kit. The photos and the text in them are not sent to Google. ML Kit does send Google technical data about its own use, such as device model, app version, an installation identifier, performance figures and error codes. See [Google's ML Kit disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

## Crash reports and feedback

If the app crashes, it saves a log on your phone. Nothing is sent unless you choose to send it. Feedback opens a GitHub issue, which is public, so please leave personal details out.

## Keeping and deleting data

Data stays until you delete it. **Settings > Delete all data** or uninstalling the app removes it from the phone. Files you exported and backups in your cloud account stay until you delete them there.

## Children

The app is not directed at children.

## Changes and contact

Changes to this policy are published on this page. For questions, [open an issue](https://github.com/fazalhassan23/MotoLedger/issues).
