# Expense Tracker release regression suite

The suite covers the app’s ten implemented GitHub issues. It uses the existing AppContainer for dependency injection, JUnit 4 and MockK for JVM checks, Room with isolated databases for persistence checks, and Compose with UI Automator for the app and Android system surfaces. The release-blocking launcher regression is tracked in [#21](https://github.com/rsp777/ExpenseTracker/issues/21).

## v1.7.0 release gate

The protected **Build & Test Quality Gate** requires the host checks and both device jobs on pull requests and on `main`. Host checks run lint, assemble the debug APK, and run the JVM suite. The `main` promotion and post-merge build also assemble a release candidate. Only the publishing job on `main` receives the signing credentials.

Android 8.0 (API 26) and Android 15 (API 35) use separate x86_64 emulators. The gate installs the isolated regression APKs and runs migration, SQLite storage recovery, backup, recurring expense, accessibility, lifecycle, and picker checks in separate instrumentation invocations. Filter combinations, date changes, and locale behavior are also covered by the JVM and device tests described below. Each device job uploads a device profile and per-test logs.

Reproduce the device gate with a disposable device. The shell scripts use Bash. On Windows, use Git Bash with `ANDROID_HOME` pointing to the SDK (convert it with `cygpath -u` if it is a Windows-style path).

```bash
./gradlew -I gradle/regression-device.init.gradle :app:assembleDebug :app:assembleDebugAndroidTest
ANDROID_SERIAL=emulator-5554 bash gradle/run-release-device-gate.sh
```

### Signed upgrades

Before publishing, CI downloads the most recent older stable release, verifies its APK digest, and checks a signed in-place upgrade and launch on API 26. The automated smoke check verifies install identity. Use a separate clean emulator for each source release when rehearsing with seeded data. Rehearse upgrades from the signed v1.5.0 and v1.6.0 APKs on API 26 and a modern Android device. Use the released APK asset for each source and the signed candidate APK. Keep the Gradle migration checks for older supported database schemas in the regular device gate.

```bash
export ANDROID_SERIAL=emulator-5554
bash gradle/verify-signed-upgrade.sh prepare ExpenseTracker-v1.6.0.apk ExpenseTracker-v1.7.0.apk
# In the installed previous version, add a synthetic expense, budget and recurring schedule.
bash gradle/verify-signed-upgrade.sh upgrade ExpenseTracker-v1.6.0.apk ExpenseTracker-v1.7.0.apk
```

The script checks the distribution certificate, package name, increasing version code, APK checksums, and preserved install identity. After upgrade, confirm that the synthetic records and settings are visible. Reopen the app in airplane mode, exercise search and the date filters, then verify lifecycle recreation and the expected behavior with a different locale or time zone. Keep any real-device biometrics or credentials on the device.

### Local verification

Lint, JVM tests, and the debug and release builds passed for the v1.7.0 candidate (version code 10). All 26 device checks passed on a fresh API 26 emulator before the version bump.

The local API 35 run passed 25 of 27 device checks. The encrypted backup picker and notification permission prompt remained unverified after a fresh isolated install. On both reruns, an Android System UI ANR dialog held focus. The hosted API 35 gate still needs to pass both checks.

### API 26 rehearsal

The signed v1.5.0 to v1.6.0 upgrade passed on the x86_64 Android 8.0 emulator. The installed version code increased from 8 to 9 and the UID and first install timestamp stayed the same. A synthetic expense for $34.25 remained visible after relaunch with no active default network. This rehearsal used published APKs.

| APK | SHA-256 |
| --- | --- |
| v1.5.0 | `a6af32d48f57c2df38314e1f5787cf269ad88da4a416c1802bc9cd148d2ebc6b` |
| v1.6.0 | `2bbfab5ec1cd7fd12c052610cd4abdca4d9a7be82d9df7c4a7969533db092269` |

Both verified with the distribution certificate digest `4e6f5627b390e45f4fce0f2c609bd764117071023fefa0c2ef7abd61525a9db9`.

Record the candidate commit, APK SHA-256, signing certificate digest, prior versions exercised, device models and Android versions, and any failed or unavailable checks. The publish job runs the signed upgrade smoke check before creating the tag. Complete the seeded upgrade and manual accessibility checks before declaring the release ready.

## Run the suite

Run on Windows from the repository root. Use `./gradlew` with the same options on macOS or Linux.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
.\gradlew.bat -I gradle/regression-device.init.gradle :app:connectedDebugAndroidTest
.\gradlew.bat :app:assembleRelease :app:bundleRelease
```

For device tests, connect one unlocked test device and use a fresh install of `com.tracker.expensetracker.regression110qa` for the notification-prompt case. The init script gives the test build that package ID. Existing release and QA app data stay in their own packages. The database tests use disposable synthetic fixtures. File-picker tests open and cancel the system UI without creating public files. The notification test cancels the prompt.

Save JVM and device results from `app/build/reports/tests/testDebugUnitTest/` and `app/build/reports/androidTests/connected/` respectively. Use the app version from **Appearance**, the source SHA, the Android version, and the device model in the release record.

## Coverage and expected results

| Feature | Positive cases | Negative and edge cases | Evidence |
| --- | --- | --- | --- |
| [#1 Export and backup](https://github.com/rsp777/ExpenseTracker/issues/1) | CSV quoting and formatting, all three document launchers, encrypted round trip for transactions and both budget scopes, and restoration of preferences | Cancel file pickers, wrong passphrase, tampering, malformed or oversized inputs, unknown format version, spreadsheet formula cells, repeat restore and conflict retention | DocumentPickerDeviceTest, DataBackupTest, DataBackupDeviceTest |
| [#28 Restore preview and replace](https://github.com/rsp777/ExpenseTracker/issues/28) | Preview without writes, merge or explicitly confirm replacement, version 2 schedules and posting history, version 1 merge, and portable settings | Stale preview, duplicate imports, dangling references, truncated or oversized files, and rollback after a failed or interrupted replacement | DataBackupTest, DataBackupDeviceTest, BackupRestoreReviewDeviceTest |
| [#29 Backup protection and compatibility](https://github.com/rsp777/ExpenseTracker/issues/29) | Independently generated format 1 backup, format 2 transfer between isolated storage, and readable CSV export | Unsupported format version and formula prefixes in titles, category names, and notes | DataBackupTest, DataBackupDeviceTest |
| [#2 Analytics](https://github.com/rsp777/ExpenseTracker/issues/2) | Exact decimal totals by category, day and month, daily average, chart interactions | Empty periods, zero-spend days, invalid and future expenses, inclusive date boundaries, leap day and year crossing | SpendingAnalyticsTest, ReleaseFinanceRegressionTest, manual chart checks |
| [#3 Budgets](https://github.com/rsp777/ExpenseTracker/issues/3) | Monthly and category totals, Android notification prompt, migration of expenses, budgets, and category metadata | 80%, 100% and over-limit boundaries, case-independent archived category IDs, month rollover, permission cancellation | BudgetTest, BudgetMigrationTest, ReleaseFinanceRegressionTest, AppEntryPointRegressionDeviceTest |
| [#25 Budget alert thresholds](https://github.com/rsp777/ExpenseTracker/issues/25) | Default and custom thresholds, saved settings, exact inclusive boundaries, real notification delivery after permission is granted | Invalid and canceled edits, duplicate work, independent overall and category history, archived-category spending, legacy alert history, month rollover and cleared budgets | BudgetTest, BudgetAlertThresholdDeviceTest, BudgetAlertWorkerDeviceTest |
| [#4 Recurring expenses](https://github.com/rsp777/ExpenseTracker/issues/4) | Cadence calculation, automatic post, pause/resume/edit/cancel, migration to recurring schema | Same-day retries and concurrent workers, late catch-up, leap day, year/month boundaries and cancellation | RecurrenceCadenceTest, RecurringExpenseDeviceTest, manual notification check |
| [#26 Recurring end dates and previews](https://github.com/rsp777/ExpenseTracker/issues/26) | Optional inclusive end date, separate upcoming entries, and migration of existing schedules without an end date | Reject an end date before the start, skip paused and ended schedules, preserve month-end and leap-day cadence, and avoid backfilling the inactive gap when an ended schedule is extended | RecurrenceCadenceTest, RecurringExpenseDeviceTest, RecurringEndDateDeviceTest, [manual test cases](MANUAL_TEST_ISSUE_26.md) |
| [#27 Recurring catch-up](https://github.com/rsp777/ExpenseTracker/issues/27) | Persisted work after reboot and relaunch, original occurrence dates, confirmation for newly posted entries, and migration of the last posted date | Concurrent and stale retries, rollback after a failed transaction, date-line changes, year rollover, and edits or cancellation without duplicate entries | RecurringExpenseDeviceTest, RecurringWorkerRecoveryDeviceTest |
| [#5 App Lock](https://github.com/rsp777/ExpenseTracker/issues/5) and [#30 recovery](https://github.com/rsp777/ExpenseTracker/issues/30) | Unlock and device credential fallback, timed relock, capture protection by Android version | Missing enrollment, cancellation, lockouts, stale prompt results, rotation, process death, split screen and save failure | AppLockSessionTest, AppLockViewModelTest, AppLockGateDeviceTest, AppLockWindowDeviceTest, manual OS checks below |
| [#6 Expense dates](https://github.com/rsp777/ExpenseTracker/issues/6) | Create and edit chosen dates, persisted dates drive filters | Date picker cancel, year and timezone boundaries, keyboard and smaller windows | ExpenseViewModelTest, ConvertersTest, manual date flows |
| [#7 Categories](https://github.com/rsp777/ExpenseTracker/issues/7) | Create/rename/archive/restore category, stable category identity on historical entries | Built-in protection, duplicate normalized ID, archived category absent from new-expense choices, punctuation and legacy snapshots | ExpenseViewModelTest, ExpenseRepositoryImplTest, ConvertersTest, manual selection checks |
| [#8 Search](https://github.com/rsp777/ExpenseTracker/issues/8) | Search titles and notes, combine date and category filters, check aggregate and count | Blank/mixed-case query, no results and clearing controls, offline behavior | ExpenseViewModelTest, manual offline and UI checks |
| [#9 Save and persistence](https://github.com/rsp777/ExpenseTracker/issues/9) | Save valid expenses once, preserve stored amount, date and category metadata | Reject invalid amount/title and duplicate category IDs, prevent repeated saves, reload names with punctuation | ExpenseViewModelTest, ExpenseRepositoryImplTest, ConvertersTest, migration and manual checks |
| [#14 Dashboard and settings](https://github.com/rsp777/ExpenseTracker/issues/14) | Home entry points, version once in Appearance, search and editable currency/theme | Fresh and filtered empty states, singular/plural count, inline errors, TalkBack, large text and compact viewport | AppEntryPointRegressionDeviceTest, manual display and accessibility checks |

## Device and release follow-ups

For App Lock, use an isolated app with synthetic transactions. On API 26 or 29, test missing enrollment, then configure a disposable screen lock and verify credential fallback and blocked screenshots while App Lock is enabled. On API 33 or newer, verify that an unlocked foreground screenshot succeeds and that a locked screenshot is blocked. Open Recents directly from the unlocked transaction list, then open Recents again after returning to Home. Neither preview should show transactions. Repeat from an open expense editor. Leave the app just below, at, and above a selected timeout. Rotate while locked and during a prompt. In split screen, verify that content is hidden while another app is active and that returning before the timeout restores the session. Force-stop and reopen to verify that a fresh process is locked. On a device with biometrics, cancel the prompt and test biometric or device-credential recovery. Record lockouts the hardware cannot reproduce as skipped. Keep real PIN, pattern, password, and biometrics on the device.

Run `BudgetAlertWorkerDeviceTest` separately on a fresh disposable regression install on Android 13 or newer. Pass `-e budgetWorkQa true` after selecting the test class with `-e class com.tracker.expensetracker.notifications.BudgetAlertWorkerDeviceTest`. The regular suite leaves notification permission ungranted. The dedicated run grants it through Android’s permission dialog and posts notifications to the disposable app using its local data.

Run the two-phase checks in `RecurringWorkerRecoveryDeviceTest` on a freshly installed, disposable emulator build produced by `gradle/regression-device.init.gradle` with notifications granted. Open the app once, then select `enqueueDelayedWorkBeforeRestart` with `-e recurringRecovery prepare`. Reboot the emulator before the work delay elapses and wait for the recurrence notification before opening the app again. Select `recoveredWorkPostsOriginalDatesAndConfirmsOnlyNewEntries` with `-e recurringRecovery verify`. Repeat on a fresh disposable install using **force-stop**, then reopen the app and run the verification phase. The standard Android suite runs the time-zone case and skips the two recovery phases.

Record any failed and skipped tests separately. Use a OnePlus or another modern phone for the Android notification and file-picker surfaces. Keep real biometric or device credential input on the test phone.

Exercise the manual checks for actual notification delivery, fingerprint or screen-lock fallback, TalkBack and compact layouts, an external file round trip, and supported Android version upgrades. The isolated device suite does not require a production database. Verify an in-place release upgrade by checking the package ID, version code, installed signing certificate, app startup and access to existing data.

For the core accessibility and privacy checks, use the [#33 audit checklist](ACCESSIBILITY_PRIVACY_AUDIT.md). `AppEntryPointRegressionDeviceTest` verifies the named edit action and separate Delete control on the isolated Home ledger. Run the Compose accessibility and UI Automator picker classes in separate instrumentation invocations on API 26.

## Indexed Analytics measurements

The Android 15 (API 35) x86_64 emulator ran with 2,560 MiB of guest RAM. The isolated debug build queried a 90-day period in SQLite histories containing 10,000 and 50,000 synthetic transactions. Each row below reports 20 samples after three warmups. Query time includes Room and decimal aggregation. First draw measures the interval from assigning chart state on the main thread to the first Compose draw callback.

| History size | Query P50 | Query P95 | First draw P50 | First draw P95 |
| ---: | ---: | ---: | ---: | ---: |
| 10,000 | 169.30 ms | 751.21 ms | 120.93 ms | 460.91 ms |
| 50,000 | 182.69 ms | 275.62 ms | 84.13 ms | 137.48 ms |

Run `IndexedAnalyticsDeviceTest` from the isolated device suite to reproduce these measurements. The two indexed Analytics tests and five migration and recurrence tests passed on this emulator. The migration checks cover Room schemas 2, 3, and 4 through schema 6. The latency numbers describe this emulator run and will vary with the host and device.
