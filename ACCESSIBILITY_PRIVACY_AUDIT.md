# Core accessibility and local data audit

Tracks #33. The static review used `dev` commit `6708b86` and inspected the merged debug and release manifests.

## Findings

- The Home transaction card used an unlabeled edit action and exposed the category through both an icon description and adjacent text. Its delete button occupied a 32 dp box. The change labels the edit action, removes the duplicate icon description, and reserves 48 dp for Delete. TalkBack traversal and layout at large font sizes still need device verification.
- The merged debug and release manifests declare no `INTERNET` permission. In addition to the app's notification, boot, and biometric permissions, dependencies add fingerprint compatibility, wake lock, network state, foreground service, and an app-scoped receiver permission. The launcher is the only exported component owned by the app. The exported WorkManager and Profile Installer components in the merged release manifest require `BIND_JOB_SERVICE` or `DUMP`. The export provider is non-exported and grants read access for individual shared documents. Its path is limited to the `expense_exports/` cache directory. CSV exports contain readable financial data. Creating a new share prunes exports older than one day from that cache directory. The retention period depends on when the next share is created or the cache is cleared.
- The application enables Android Auto Backup and supplies neither `fullBackupContent` nor `dataExtractionRules`. Databases and preferences in eligible app directories can therefore be included in a system backup when the device and transport permit it. Review expected cloud and device transfer behavior before release. The manual passphrase-protected export is a separate flow. [Android Auto Backup documentation](https://developer.android.com/identity/data/autobackup)
- The source search found no direct `android.util.Log` calls in production app code. Gradle's `releaseRuntimeClasspath` report listed 133 unique module coordinates in AndroidX, JetBrains, Guava, and JSpecify groups. A spot check of the last 4,000 emulator log lines contained neither the synthetic ledger title nor the synthetic picker passphrase used by the tests.

## Android 8.0 device results

The isolated regression app built successfully and its JVM suite passed. The API 26 emulator verified the named Home edit action, the separate Delete control, and opening the editor after inserting a synthetic record and recreating the activity. The encrypted backup picker also passed when run alone.

An initial combined device run passed 11 of 12 tests, with the encrypted backup picker timing out. A second combined run verified there was no active default network and passed the three Analytics accessibility assertions. The picker tests then failed to connect to Android's UI automation service, and the instrumentation process ended without a complete summary. Separate instrumentation invocations then passed one Home accessibility test, three Analytics accessibility tests, and six backup tests. Android reported no active default network before and after that run. The isolated encrypted picker test passed in a separate run with network available. Offline picker coverage remains pending. The API 26 image had no TalkBack package installed, so the accessibility results cover Compose semantics and actions. The Home ledger and Add Expense sheet also opened at 130% font scale in the 1,920 × 1,080 landscape layout. This covered entry into the editor. TalkBack, contrast, keyboard traversal, and a broader pass across large text, narrow windows, and orientation changes remain pending.

## Device verification checklist

Use disposable ledgers containing synthetic data. Record the Android API, app commit, device configuration, and any failure steps.

| Check | Steps and expected behavior |
| --- | --- |
| TalkBack and keyboard | Traverse Home, Analytics, Budgets, Recurring, Settings, and the export dialog. Verify logical focus order, action names, keyboard activation, and focus return after dismissing dialogs. On Home, verify the title, category, and date are announced, the edit action is named, and Delete has its own confirmation. |
| Target sizes and text | Check Home and its edit sheet at the largest text setting and in a narrow, rotated window. Verify touch targets of at least 48 dp, legible labels and amounts, and access to save, edit, delete, and cancel. Check chart alternatives and controls at the same sizes. |
| Contrast | Verify text, selection indicators, and controls in light and dark themes, including custom categories and chart selections. |
| Offline ledger | Disable network on an isolated test device. Create, edit, filter, and delete a synthetic expense, then relaunch and check persistence. Verify that Analytics, Budgets, and Recurring still load. |
| Permissions and export | Deny notifications and verify that core operations still work. Export a synthetic CSV and encrypted backup to temporary destinations. Verify scoped shares, cancellation, wrong-passphrase rejection, and restore. Check diagnostic logs for titles, notes, amounts, and passphrases. |
| System backup | On a disposable device, exercise an eligible backup transport and restore. Compare which files transfer against the agreed backup policy, including on the minimum and a modern Android version. |

See [REGRESSION_SUITE.md](REGRESSION_SUITE.md) for the existing instrumentation coverage.
