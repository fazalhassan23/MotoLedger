# Releasing MotoLedger

## Signing key

Android accepts an update only if it is signed with the same key as the installed app. The v1.1.0 key was lost, which is why 2.0 is a new install.

- Key file: `motoledger-release.p12`, alias `motoledger`.
- Certificate SHA-256: `3D:65:29:53:6C:72:B2:29:9E:1F:7F:28:05:4B:9E:8F:B5:28:E3:C9:21:5D:0F:47:A0:B4:D5:FE:8E:17:A5:E2`
- This repository is public. Never commit the key file, its password or `keystore.properties`.
- Keep two copies of the key file in different places, and the password in a password manager.

On Google Play, use Play App Signing. Google then holds the key that signs installs, and this key can be the upload key, which Google can reset if it is lost. To let people move between the GitHub and Play versions, choose to provide this key as the app signing key when creating the app. Otherwise the two versions cannot update each other.

## Making a release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`. `versionCode` must go up every time.
2. Copy `keystore.properties.example` to `keystore.properties` and fill it in. Without it, the release build comes out unsigned.
3. Build and check:
   ```sh
   ./gradlew :core:domain:test :app:testStandardDebugUnitTest :app:testFdroidDebugUnitTest :app:lintStandardDebug :app:assembleStandardRelease :app:bundleStandardRelease
   apksigner verify --print-certs app/build/outputs/apk/standard/release/app-standard-release.apk
   ```
   The SHA-256 must match the one above.
4. Install the APK on a phone and check fuel entry, trip recording, the camera, and backup and restore. Also check that the keyboard and system bars cover nothing, with both gesture and three-button navigation.
5. Upload `app-standard-release.apk` to a GitHub release, or `app-standard-release.aab` to Google Play. Keep `app/build/outputs/mapping/standardRelease/mapping.txt` to read crash logs.
6. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (at most 500 characters) before tagging the release as `v<versionName>`. F-Droid builds from the tag.

Release builds contain ARM code only, which keeps the APK about as small as before the map was added. An emulator needs a system image that can run ARM apps, or a debug build. The map and text reading code is compressed in the APK (`useLegacyPackaging`), which halves the download. Android unpacks it for the phone's own type when installing. On emulators the map shows no place names, a [known MapLibre problem](https://github.com/maplibre/maplibre-native/issues/3648); check those on a phone.

## Moving records from 1.x

2.0 installs beside 1.x, so nothing is lost while moving.

1. In the old app, turn app lock off in Settings if it is on. With it on, v1.1.0 can save an empty backup without saying so. Then open the backup screen and export a full backup (`.pvl.zip`), and check that the file is not 0 bytes.
2. Install 2.0, open its backup screen and restore that file.
3. Check the vehicles, fill-ups and photos in 2.0, then uninstall the old app.

API keys and cloud sign-ins are left out of backups on purpose and need to be entered again. Home screen widgets and the Quick Settings tile need to be added again.

`V110BackupCompatibilityTest` restores plain and encrypted backups written by the v1.1.0 code.

## Google Play

- New apps must target API 36 ([requirement](https://developer.android.com/google/play/requirements/target-sdk)). The app does.
- A personal developer account created after 13 November 2023 needs a closed test with at least 12 testers for 14 days before going public ([requirement](https://support.google.com/googleplay/android-developer/answer/14151465)).
- Privacy policy address: `https://github.com/fazalhassan23/MotoLedger/blob/main/PRIVACY.md`, once this is on `main`.
- Data safety form: ML Kit sends Google device information, an installation identifier and diagnostics, so declare those. The optional online services send location when turned on. Check the [ML Kit disclosure](https://developers.google.com/ml-kit/android-data-disclosure) when filling it in.
- Foreground service declaration: type `location`, used to record a trip the user starts, with a visible notification. Google asks for a short video of it.
- The app includes an Android Auto screen, so Google also reviews it against the car app rules.
- The trip map uses OpenFreeMap, which is free, needs no key and has no set limit, but may stop [without notice](https://openfreemap.org/tos/). Trips then show the offline trail. The two style addresses are in `OnlineTripMap.kt`. A new provider also needs a new consent setting, so people are asked again, and an update to PRIVACY.md.

## F-Droid

F-Droid builds the `fdroid` version from the source at the release tag. It accepts [only free software](https://f-droid.org/en/docs/Inclusion_Policy/), so Google's libraries must stay out of that version. CI checks this.

- Store text and pictures are in `fastlane/metadata/android/en-US/`. F-Droid reads them from the tag too.
- The recipe goes into the [fdroiddata](https://gitlab.com/fdroid/fdroiddata) repository, as described in [their guide](https://f-droid.org/docs/Inclusion_How-To/). `./gradlew :app:assembleFdroidRelease` is the build it runs.
- The build is [reproducible](https://f-droid.org/docs/Reproducible_Builds/): two copies of the source in different folders gave the same file, byte for byte. F-Droid can therefore compare its own build with ours and publish ours, signed with the key above. People can then update between the F-Droid, GitHub and Google Play versions without a new install.
- For that, every GitHub release also needs the signed `fdroid` APK, named `MotoLedger-<versionName>-fdroid.apk`. Build it from a clean clone of the release tag with `./gradlew --no-build-cache :app:assembleFdroidRelease`, because the APK records the commit it was built from.
- If F-Droid can't get the same file, remove `Binaries` and `AllowedAPKSigningKeys` from the recipe. F-Droid then signs with its own key, and moving between versions takes a backup, an uninstall and a restore. Decide this before the first F-Droid release, because the key can't be changed later.
