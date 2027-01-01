# Expense Tracker

[![Latest release](https://img.shields.io/github/v/release/rsp777/ExpenseTracker)](https://github.com/rsp777/ExpenseTracker/releases/latest)
[![Development version](https://img.shields.io/badge/Dev-v1.8.0-orange.svg)](https://github.com/rsp777/ExpenseTracker/tree/dev)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-green.svg)](README.md)

Expense Tracker is an offline-first Android app for recording expenses and reviewing spending. It uses Jetpack Compose, Material 3, and Room.

The v1.8.0 build uses Android version code `11`. Builds from `dev` use `1.8.0-dev.<commit>`. Open **Settings**, then **Appearance**, and scroll to the bottom to check the installed version. Published releases are listed on [GitHub Releases](https://github.com/rsp777/ExpenseTracker/releases).

## Architecture & Technology Stack
- UI Framework: Modern Jetpack Compose with Material 3.
- Pattern: Unidirectional Data Flow (UDF / MVI / MVVM) with deterministic StateFlow state exposure.
- **Persistence** uses Room for expenses, schedules, budgets, and portable settings. SharedPreferences stores device-specific settings.
- Threading: Heavy I/O and DB operations strictly off the Main thread (Dispatchers.IO).
- Edge-to-Edge: Full edge-to-edge support with transparent system bars and responsive insets.
- Testing: Comprehensive Unit tests (testDebugUnitTest) for repository and ViewModel logic using kotlinx-coroutines-test and mockk.
- CI/CD Automation: GitHub Actions automated quality gate with dynamic version extraction, automated Git release tagging, and GitHub Release generation.

## Features
- The dashboard shows total spending, the transaction count, the top spending category, and progress toward the overall budget when one is set.
- Open **Budgets** to set an overall monthly limit or limits by category. Use **Alert thresholds** to customize near-limit and limit notifications. The defaults are 80% and 100%, and each budget can alert at each stage once per calendar month when notifications are enabled. [Issue #3](https://github.com/rsp777/ExpenseTracker/issues/3) · [Issue #25](https://github.com/rsp777/ExpenseTracker/issues/25)
- Open **Analytics** to compare monthly spending, see category totals, and explore the daily trend across five date ranges. [Issue #2](https://github.com/rsp777/ExpenseTracker/issues/2)
- Open **Analytics → Forecast** for offline spending estimates by month and category. Choose a 1-, 3-, 6-, or 12-month horizon, compare forecasting methods, and review monthly history and historical accuracy. [Forecast dashboard](https://github.com/rsp777/ExpenseTracker/issues/37)
- Use **Export and backup** to save or share a transaction CSV, or create an encrypted backup. See [Backup and transfer](#backup-and-transfer) for restore options. Version 1 backups support merge. [Issue #28](https://github.com/rsp777/ExpenseTracker/issues/28)
- Open **Settings** to change the currency or appearance and manage **App lock**. App lock uses Android biometric or screen-lock authentication and supports a configurable relock timeout. [Issue #5](https://github.com/rsp777/ExpenseTracker/issues/5) · [Issue #62](https://github.com/rsp777/ExpenseTracker/issues/62)
- Open **Recurring** to schedule daily, weekly, monthly, or yearly expenses. Set an optional inclusive end date and preview the next five eligible entries. Missed occurrences retain their due dates, and a restarted check skips any occurrence already posted. [Recurring expenses](https://github.com/rsp777/ExpenseTracker/issues/4) · [End dates and previews](https://github.com/rsp777/ExpenseTracker/issues/26) · [Restart recovery](https://github.com/rsp777/ExpenseTracker/issues/27)
- **Custom Modernized Theme Engine**: Comprehensive appearance customization featuring:
  - 6 Material 3 color palettes: **Material Dynamic** (Android 12+ wallpaper sync), **Emerald Mint**, **Sapphire Blue**, **Amethyst Violet**, **Sunset Copper**, and **Midnight Obsidian**.
  - 3 Appearance Modes: **Auto (System)**, **Light Mode**, and **Dark Mode** with full tonal surface elevation and contrast.
  - Persistent preference saving in SharedPreferences so your chosen theme and mode survive app restarts.
- **Multi-Currency Selection**: Select your preferred currency (USD $, EUR €, GBP £, INR ₹, JPY ¥, CAD CA$, AUD AU$, CHF CHF, CNY ¥, BRL R$) with immediate localized formatting across all cards, sheets, and summaries.
- Create custom categories with colors and icons, edit them, and archive or restore them. Archived categories remain available in history and filters, and the new-expense picker shows active categories. [Issue #7](https://github.com/rsp777/ExpenseTracker/issues/7)
- Search expense titles and notes offline. Combine the query with date and category filters and see totals and transaction counts for the matching entries. [Issue #8](https://github.com/rsp777/ExpenseTracker/issues/8)
- Set the purchase date when adding an expense and correct it later. The date picker defaults to today for a new expense and to the saved date when editing. [Issue #6](https://github.com/rsp777/ExpenseTracker/issues/6)
- **Manage Transactions**: Quick editing and safe deletion with confirmation dialogs.
- **Privacy & Offline First**: 100% on-device local SQLite database; zero external network tracking.

## Backup and transfer

On your source device, open **Export and backup** → **Create encrypted backup**. Save the file and store the passphrase separately. Expense Tracker encrypts backups with AES-256-GCM using a key derived from your passphrase. If you lose the passphrase, it cannot be recovered.

Copy the backup file to your destination device. Open **Restore encrypted backup**, select the file, and enter the passphrase to review its contents. Choose **Merge backup** to keep your existing entries. With a format 2 backup, you can also choose **Review replacement** and confirm that you want to replace the destination’s data. Keep a separate backup of the destination before replacing it.

| Backup format | Restore options | Contents |
| --- | --- | --- |
| 1 | Merge | Transactions, categories, budgets, currency, and appearance |
| 2 | Merge or replace | Format 1 contents plus recurring schedules, posting history, and budget alert thresholds |

If the destination reports an unsupported format, update it to a compatible version and try again. The preview step reads the backup without changing the destination’s data.

CSV is a readable transaction export. Share it only with the recipients you choose. The export prefixes formula-like text in titles, category names, and notes with an apostrophe. When importing the file into a spreadsheet, set those columns to text. Spreadsheet programs may handle escaping differently when saving and reopening a CSV. [OWASP CSV injection guidance](https://community.owasp.org/attacks/CSV_Injection)

## App Lock and privacy

Open **Settings → App lock** to require your Android biometric or screen lock. Choose when the app relocks after it stops being visible. Opening a new app process requires authentication when App Lock is enabled. If biometrics are unavailable or locked out, use the device screen lock where offered, or check **Device security settings** and retry.

With App Lock on, Android 13 and newer allow screenshots while the unlocked app is active. App Lock hides content in Recents and when another app has focus in split screen. On Android 8–12, App Lock blocks screenshots even after unlock. The lock screen blocks screenshots on all supported versions.

App Lock protects access to the app’s screens. The Room database uses Android app-private storage, and App Lock provides no additional database encryption. Android system backup eligibility follows the device’s backup configuration. **Export and backup → Create encrypted backup** lets you create a separate passphrase-protected copy. [Issue #30](https://github.com/rsp777/ExpenseTracker/issues/30)

## Building & Verification

Run the debug build and unit tests from the project root.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

On macOS or Linux, use `./gradlew` with the same tasks. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

See the [release regression suite](REGRESSION_SUITE.md) for Android device checks, upgrade coverage, and isolated test builds.

### Release artifacts

Download `ExpenseTracker-vX.Y.Z.apk` from the **Assets** section of its GitHub release. The release workflow builds and verifies the signed APK before publishing it. [GitHub Releases](https://github.com/rsp777/ExpenseTracker/releases)

GitHub Actions also publishes the same APK to GitHub Packages. Use ORAS to retrieve a tagged version. Private packages require GitHub Container Registry credentials. [GitHub Packages documentation](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)

```bash
oras pull ghcr.io/rsp777/expensetracker-apk:v1.8.0
```

On the release revision, run the unit tests and build the release APK and Android App Bundle.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease :app:bundleRelease
```

Gradle writes the APK under `app/build/outputs/apk/release/` and the bundle under `app/build/outputs/bundle/release/`. Sign the artifacts with the appropriate release or upload key before distributing them.

## Release History

| Version | Highlights | Android build |
| --- | --- | --- |
| `1.8.0` | Offline spending forecasts, historical accuracy comparisons, and an accessible forecast dashboard. Includes fixes for recurring costs, partial-month coverage, and zero-spend history. | Version code 11, target SDK 37 |
| `1.7.0` | Release readiness. Added lint and API 26/35 device checks, a signed upgrade check before publishing, and a documented upgrade checklist. See the [release regression suite](REGRESSION_SUITE.md). | Version code 10, target SDK 37 |
| `1.6.0` | Large-ledger and chart improvements, storage-full recovery, and clearer ledger edit and delete controls. See the [performance report](PERFORMANCE_32.md) and [accessibility and privacy audit](ACCESSIBILITY_PRIVACY_AUDIT.md). | Version code 9, target SDK 37 |
| `1.5.0` | App Lock recovery for missing enrollment and lockouts, clearer privacy guidance, screenshots after unlock on Android 13+, and hidden Recents previews while App Lock is on. [App Lock privacy](https://github.com/rsp777/ExpenseTracker/issues/30) | Version code 8, target SDK 37 |
| `1.4.0` | Encrypted backup previews, explicit merge and replacement, recurring schedule backups, and atomic restoration of records and portable settings. Room migrates existing data to schema 9. [Backup restore](https://github.com/rsp777/ExpenseTracker/issues/28) | Version code 7, target SDK 37 |
| `1.3.0` | Recurring expense end dates and upcoming previews, catch-up after reboot and clock changes, and duplicate prevention using the original occurrence date. Room migrates existing schedules to schema 8. [End dates](https://github.com/rsp777/ExpenseTracker/issues/26) · [Restart recovery](https://github.com/rsp777/ExpenseTracker/issues/27) | Version code 6, target SDK 37 |
| `1.2.0` | Configurable budget alerts with 80% and 100% defaults, independent monthly alert history for overall and category budgets, and a fix for encrypted backups that contain an overall monthly budget. [Budget alerts](https://github.com/rsp777/ExpenseTracker/issues/25) · [Backup restore fix](https://github.com/rsp777/ExpenseTracker/issues/70) | Version code 5, target SDK 37 |
| `1.1.1` | Responsive Settings, Analytics drill-down and accessibility improvements, date filters that refresh at local midnight, decimal-comma amount entry, and traceable detached development builds. | Version code 4, target SDK 37 |
| `1.1.0` | Spending Analytics, CSV export and encrypted offline backup, biometric app lock, and automatic recurring expenses. Room upgrades existing databases to schema 5. | Version code 3, target SDK 37 |
| `1.0.1` | Monthly and category budgets with local alerts, expense date editing, category lifecycle management, and combined search and filters. The dashboard has a single transaction count, and the version appears in Appearance. Room migrates existing data to schema 4 for budgets. Includes fixes for category persistence and expense validation. [Budget limits](https://github.com/rsp777/ExpenseTracker/issues/3), [UI cleanup](https://github.com/rsp777/ExpenseTracker/issues/14), [Persistence fixes](https://github.com/rsp777/ExpenseTracker/issues/9) | Version code 2, target SDK 37 |
| [`v1.0.0`](https://github.com/rsp777/ExpenseTracker/releases/tag/v1.0.0) | Initial release with multi-currency display, custom category creation, offline Room storage, and Material 3 themes. | Version code 1, target SDK 37 |
