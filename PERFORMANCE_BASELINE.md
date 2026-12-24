# Ledger performance baseline

Issue #31 records compatibility and performance evidence for the 1.6.0 roadmap. The production install and the benchmark use separate application IDs. Both benchmark APKs use the local debug signing key and synthetic data. The UI benchmark uses release minification and resource shrinking.

## Android compatibility audit

| Check | Result at the 1.5.0 build 8 baseline |
| --- | --- |
| Android 7.0 and 7.1 | API 24 and 25 are below the pinned minSdk 26. The production APK declares this floor. |
| Android 8.0 | API 26 is the declared minimum. The minified APK installed and passed the runtime smoke test on the x86_64 Android 8.0 emulator. |
| Native ABIs | APK inspection found `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64` in the release-like universal APK. The APK also declared minSdk 26 and targetSdk 37. |
| Java library APIs | The expense, backup, budget, and recurring flows use `java.time`. The ViewModel calls `LocalDate.now()` during initialization, and the app has no core library desugaring configuration. Lowering the SDK floor would require backporting these calls and testing the affected paths. [LocalDate reference](https://developer.android.com/reference/java/time/LocalDate) · [Java API desugaring](https://developer.android.com/studio/write/java8-support-table) |
| Notifications | Budget and recurring workers use notification channels. A lower SDK floor would also require a legacy notification path and device verification. [Notification channels](https://developer.android.com/develop/ui/views/notifications/channels) |

## Reproduce the baseline

Build the non-debuggable seed APK and its instrumentation runner, then build the minified APK.

```powershell
.\gradlew.bat --project-cache-dir .gradle/ledger-baseline/seed-cache -I gradle/ledger-baseline.init.gradle -PledgerBaselineSeed=true :app:assembleRelease :app:assembleReleaseAndroidTest
.\gradlew.bat --project-cache-dir .gradle/ledger-baseline/ui-cache -I gradle/ledger-baseline.init.gradle :app:assembleRelease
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

### Low-memory emulator

Both runs passed on the Android 15 (API 35) x86_64 Medium Phone AVD using source commit `3c93642`. The AVD used 2 vCPUs, host graphics, and 2.5 GiB of configured RAM (2,473 MiB visible to Android).

| Ledger rows | Rows in 30-day query | Save p50 / p95 / p99 (ms) | Query p50 / p95 / p99 (ms) |
| ---: | ---: | --- | --- |
| 10,000 | 840 | 2.33 / 4.75 / 7.36 | 13.80 / 17.76 / 19.52 |
| 50,000 | 4,110 | 2.55 / 7.44 / 9.63 | 34.61 / 45.18 / 60.55 |

Database timings came from the non-debuggable seed APK with 100 samples per operation. The minified APK produced the UI measurements below from the same ledgers.

| Ledger rows | Cold start p50 / p95 (ms) | Janky frames | Scroll frame p50 / p90 / p95 / p99 (ms) | PSS before / after scroll (kB) |
| ---: | --- | --- | --- | --- |
| 10,000 | 1,144 / 1,922 | 20 of 372 (5.38%) | 17 / 25 / 29 / 32 | 61,087 / 66,251 |
| 50,000 | 1,042 / 1,256 | 20 of 374 (5.35%) | 16 / 23 / 26 / 32 | 74,731 / 96,403 |

Cold-start percentiles use 20 launches per ledger size and measure time to first display. Each scroll run used eight swipes. The emulator did not report a package battery estimate for these short runs.

### OnePlus 12

Both runs passed on a OnePlus 12 (CPH2573) running Android 16 (API 36), using the arm64-v8a ABI and the same APKs as the emulator. Android reported 15,203 MiB of RAM. The phone was connected over USB and powered by the host.

| Ledger rows | Rows in 30-day query | Save p50 / p95 / p99 (ms) | Query p50 / p95 / p99 (ms) |
| ---: | ---: | --- | --- |
| 10,000 | 840 | 3.22 / 7.67 / 12.29 | 22.56 / 45.86 / 54.00 |
| 50,000 | 4,110 | 5.74 / 14.25 / 15.02 | 63.75 / 90.58 / 98.08 |

| Ledger rows | Cold start p50 / p95 (ms) | Janky frames | Scroll frame p50 / p90 / p95 / p99 (ms) | PSS before / after scroll (kB) |
| ---: | --- | --- | --- | --- |
| 10,000 | 150 / 174 | 8 of 526 (1.52%) | 6 / 9 / 10 / 15 | 60,399 / 58,602 |
| 50,000 | 139 / 155 | 9 of 521 (1.73%) | 6 / 10 / 11 / 16 | 144,869 / 87,648 |

The OnePlus also reported no package battery estimate. The PSS values are two snapshots per run and do not measure peak memory.

## Android 8.0 runtime smoke test

Tested the minified `1.5.0-dev.3c93642` APK (version code 8) on the `ExpenseTracker_API_26` AVD with the Google APIs x86_64 image, 2 vCPUs, and 2 GB of RAM. The test used the isolated benchmark package with an empty ledger at first launch.

| Check | Result |
| --- | --- |
| Install and launch | Passed. The APK installed and opened the empty ledger on API 26. |
| Save a transaction | Passed. A synthetic $24.60 Education expense appeared in the ledger with one entry and the expected total. |
| Apply a date filter | Passed. Today included the fresh expense. Editing its date to the previous day removed it from Today and reduced the filtered count to zero. |
| Relaunch and verify persistence | Passed. After force-stopping and reopening the app, the ledger showed the expense with its edited date and original amount. |
| Budget notification | Passed. Setting a $10 monthly budget produced an active limit alert on the `budget_alerts` notification channel. |

## Unplugged OnePlus 12 battery run

On December 24, 2026, the OnePlus 12 ran the minified benchmark over wireless ADB with 50,000 synthetic ledger entries at the start. The workload repeatedly applied and cleared the This Month filter, saved synthetic transactions, and scrolled the ledger in both directions. Adaptive brightness was enabled.

| Elapsed time | Battery level | Whole-device charge counter (µAh) |
| --- | ---: | ---: |
| Start | 89% | 3,774,000 |
| 5 min 28 s | 89% | 3,742,000 |
| 10 min 29 s | 88% | 3,718,000 |
| 15 min 28 s | 88% | 3,694,000 |

At the last recorded checkpoint, the whole-device charge counter had dropped by 80,000 µAh (80 mAh). Android reported no external power at each checkpoint.

The first run stopped at 18 min 45 s when automation could no longer confirm that the benchmark app had focus. It completed 19 filter cycles, four saves, and 78 scroll pairs. The first run captured no final package estimate.

### Rerun with a final package reading

The same minified APK started the second unplugged run with 50,004 ledger entries, including the four synthetic saves from the first run. Android reported no external power at the start, checkpoints, or interruption. The system brightness setting varied during the run.

| Elapsed time | Battery level | Whole-device charge counter (µAh) | Cumulative Android package estimate (mAh) |
| --- | ---: | ---: | ---: |
| Start | 42% | 1,792,000 | 2.28 |
| 6 min 23 s | 42% | 1,770,000 | |
| 10 min 40 s | 41% | 1,754,000 | |
| 13 min 41 s | 41% | 1,742,000 | 45.7 |

The second run stopped when the benchmark app lost focus. It completed 14 filter cycles, three saves, and 45 scroll pairs. The whole-device charge counter fell by 50 mAh. Android's per-package estimate increased by approximately 43.4 mAh over the same interval. Both readings describe the measured interval. A continuous 30-minute run remains unverified. [Android battery diagnostics](https://developer.android.com/tools/dumpsys#battery)
