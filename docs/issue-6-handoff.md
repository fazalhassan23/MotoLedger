# MotoLedger review fixes and verification handoff

Implemented on branch `fix/6-report-cloud-release`, based on `staging` at `b69b56d`. [Issue #6](https://github.com/fazalhassan23/motoledger/issues/6) covers FR-16, FR-24, and Android release metadata. Review and Android validation are pending.

| Review finding | Behavior on this branch | Regression evidence to collect |
| --- | --- | --- |
| Bounded reports used all fuel segments | Date presets apply an inclusive start and end date to fuel, costs, trips and valid odometer observations. Both endpoint fills must be inside the range for an economy segment to count. The fallback distance uses the same filtered segments. All Recorded History still includes historical segments. | Run `e2e_05_tcoInteractiveDashboardAndDatePresets`. A 400 km interval crosses the 30D start. The 30D distance is unavailable and All shows 400 km. Also check a future entry and an interval fully inside 30D. |
| Access token expiry interrupted direct backup | Drive and Dropbox upload, listing and download use one shared request flow. HTTP 401 triggers one refresh and one retry. A concurrent request can use the already refreshed token. The refresh token is retained unless the provider rotates it. HTTP 403 and a rejected refresh return a permission error. | Run `CloudBackupTest`. The fixtures cover all three operations for both providers, token rotation and rejected refresh. With configured provider test accounts, verify an upload, list and download across access token expiry. If a prior authorization supplied no refresh token, reconnect. |
| Dropbox hid files after page one | Folder listing follows `list_folder/continue` using the returned cursor and keeps file entries. A failed page or reaching the 100-page limit while more results remain returns an error. | Run the two-page fixture in `CloudBackupTest`. Exercise an error on page two and verify that the restore UI shows the failure. |
| App labeled operating costs as full ownership costs | The report picker, preview and exports use **Operating Cost** when capital values are absent. The report explains that depreciation is excluded. The cost breakdown shows the gross total represented by its slices. The domain still supports depreciation when a caller supplies purchase and resale values. | Run `TcoEngineTest` and the report screen instrumentation test. Inspect a PDF, CSV and text export. Persisted capital inputs remain a separate feature and need an explicit Room migration and backup compatibility tests. |
| Git tag and APK metadata disagreed | Gradle sets `versionName = "1.1.0"` and `versionCode = 2`, following the repository baseline of code 1. Application ID and database schema version stay the same. | Inspect the generated APK metadata and upgrade a test device with a same-signature APK on code 1. Confirm existing records survive and verify code 2 against any separately distributed artifacts before publishing. |

## Verification commands

Set Android SDK and JDK paths for the machine, then run from the checkout root:

```sh
./gradlew :core:domain:test :core:domain:jacocoTestReport :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
```

With the owner's release signing setup, run `./gradlew :app:assembleRelease`, verify the APK with `apksigner` and confirm package and version metadata with `apkanalyzer apk summary`. Use a test account and test records for provider and upgrade validation. Record actual results in [TEST_REPORT.md](TEST_REPORT.md) and update issue #6 after independent review. No migration or deployment step is required for this patch. If rollback of a distributed APK is needed, publish reverted code with a version code higher than the installed build and the same signing identity.

Drive list pagination, provider registration and live account acceptance remain separate from this patch. Passing historical test counts in repository documents apply to earlier builds.
