# Ledger performance baseline

Issue #31 records compatibility and performance evidence for the 1.6.0 roadmap. The production install and the benchmark use separate application IDs. The benchmark uses the release shrinker and resource shrinker, is signed with the local debug key, and contains synthetic data only.

## Android compatibility audit

| Check | Result at the 1.5.0 build 8 baseline |
| --- | --- |
| Android 7.0 and 7.1 | API 24 and 25 are below the pinned minSdk 26. The production APK declares this floor. |
| Android 8.0 | API 26 is the declared minimum. Runtime testing on API 26 requires a compatible device or image. |
| Native ABIs | APK inspection found `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64` in the release-like universal APK. The APK also declared minSdk 26 and targetSdk 37. |
| Java library APIs | The expense, backup, budget, and recurring flows use `java.time`. The ViewModel calls `LocalDate.now()` during initialization, and the app has no core library desugaring configuration. Lowering the SDK floor would require backporting these calls and testing the affected paths. [LocalDate reference](https://developer.android.com/reference/java/time/LocalDate) · [Java API desugaring](https://developer.android.com/studio/write/java8-support-table) |
| Notifications | Budget and recurring workers use notification channels. A lower SDK floor would also require a legacy notification path and device verification. [Notification channels](https://developer.android.com/develop/ui/views/notifications/channels) |

## Reproduce the baseline

Build the non-debuggable seed APK and its instrumentation runner, then build the minified APK.

```powershell
.\gradlew.bat -I gradle/ledger-baseline.init.gradle -PledgerBaselineSeed=true :app:assembleRelease :app:assembleReleaseAndroidTest
.\gradlew.bat -I gradle/ledger-baseline.init.gradle :app:assembleRelease
```

The seed build uses the release dependency set with shrinking disabled so the instrumentation runner can load its shared classes. The second build uses release minification and resource shrinking. Both use the local debug signing key and the `com.tracker.expensetracker.baseline31qa` package. Results identify which build each metric came from.

Use an unlocked emulator or phone in portrait. Set `ANDROID_HOME` to the installed Android SDK with Build Tools 36.0.0. Run the script for each dataset size. It checks the application IDs, installs the seed APK and runner from `.gradle/ledger-baseline/seed-app/outputs/apk/`, and measures database operations. It then installs the minified APK from `.gradle/ledger-baseline/app/outputs/apk/` as an update, so the seeded ledger stays available for the UI workload. The script requires an explicit serial. Use `-AdbPort` with a separate ADB server.

```powershell
.\gradle\measure-ledger-baseline.ps1 -Serial DEVICE_SERIAL -Rows 10000
.\gradle\measure-ledger-baseline.ps1 -Serial DEVICE_SERIAL -Rows 50000
```

The fixture replaces the benchmark ledger with rows spread over the last 365 days and the built-in categories. It measures a repository insert and the first result from a 30-day repository query. After five warm-up iterations, it reports the 50th, 95th, and 99th percentiles across 100 samples for each operation. The temporary insert is removed between samples.

The host script records Android's cold-launch `TotalTime` after a warm-up launch. This is time to the first display. It then records Android's frame statistics during eight ledger swipes and two proportional set size (PSS) snapshots. A short package battery estimate is recorded when Android reports one. Emulator numbers describe the configured virtual device and its host conditions.

## Measured results

Measurements will be recorded per device and ledger size.
