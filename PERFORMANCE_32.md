# Large ledger performance follow-up

Tracks #32. The comparison baseline is [PERFORMANCE_BASELINE.md](PERFORMANCE_BASELINE.md), produced under #31. It records both 10,000 and 50,000 synthetic transactions on a low-memory emulator and the OnePlus 12.

## Workloads examined

| Path | Baseline implementation | Change |
| --- | --- | --- |
| Home filters and totals | The ViewModel filtered and summarized the full ledger when dialogs, messages, or appearance settings changed. The final state calculation ran in the ViewModel's main-thread scope. | Filter and summarize when the ledger, filters, or calendar date change. Use the default background dispatcher for that computation. Presentation changes reuse the computed summary. |
| Monthly budget | Home subscribed to a second read of the full ledger for the monthly budget preview. | Use the existing inclusive date-range query for the current month. When no budget limits exist, skip the expense query. The Home preview and Budgets share this state. |
| Analytics charts | Chart selection recomposition recalculated dataset maxima and normalized values. | Cache those values for the current dataset and recalculate when the inputs change. |
| Full storage during expense save | The UI save coroutine had no handler for `SQLiteFullException`. | Keep the editor and its inputs open, show an inline message, and permit retry. A JVM regression injects the exception and verifies the retry. |

Room already orders transactions by date and ID, and the date-range query has a date-leading index. Home currently observes a complete ledger snapshot and renders it through a lazy list. Database-backed pagination still needs a design that preserves exact totals and search across every matching row.

## Verification

The JVM suite covers filter combinations, date rollover, expense saves, and storage failure recovery. The #31 script can be used to compare the 10,000 and 50,000 row workloads on the same device. Use the same Android system image, RAM, package, data shape, and minification configuration for both revisions.

### API 26 comparison

Both minified APKs were tested on the same Android 8.0 x86_64 AVD with 2 GB of RAM and two virtual CPUs. The baseline APK came from `3c93642` and the optimized APK from `88ef966`. The seed APK populated the ledger once per size. Each minified APK then used that same database. Startup percentiles use 20 force-stop launches per build and measure time to first display. Scroll jank and PSS snapshots come from eight ledger swipes. Each pair ran baseline first.

| Synthetic rows | Build | Startup p50 / p95 (ms) | Janky scroll frames | PSS before / after scroll (kB) |
| ---: | --- | --- | --- | --- |
| 10,000 | Baseline | 768 / 856 | 46 of 401 (11.47%) | 36,926 / 44,376 |
| 10,000 | Optimized | 760 / 923 | 10 of 397 (2.52%) | 34,034 / 35,650 |
| 50,000 | Baseline | 739 / 965 | 58 of 362 (16.02%) | 67,850 / 75,636 |
| 50,000 | Optimized | 763 / 906 | 18 of 411 (4.38%) | 40,009 / 57,223 |

The optimized build rendered fewer janky frames and used less PSS at both ledger sizes in these runs. At 50,000 rows, the 95th-percentile scroll frame time moved from 24 ms to 15 ms. The startup p95 increased by 67 ms at 10,000 rows and fell by 59 ms at 50,000 rows. One measured pass per build and size leaves startup variance unresolved. The 50,000-row measurements were repeated after a clean emulator boot because an Android Settings crash dialog interrupted the earlier run.

### Analytics query and first draw

The existing `IndexedAnalyticsDeviceTest` benchmark ran on the same API 26 emulator using isolated debug builds. The baseline used #33's APK, whose Analytics screen matches `dev` at `6708b86`. The optimized APK used `88ef966`. Each run queried a 90-day range. Each row reports 20 samples after three warmups.

| Synthetic rows | Build | Query p50 / p95 (ms) | First draw p50 / p95 (ms) |
| ---: | --- | --- | --- |
| 10,000 | Baseline | 99.84 / 193.09 | 86.64 / 131.50 |
| 10,000 | Optimized | 78.05 / 193.77 | 69.05 / 121.75 |
| 50,000 | Baseline | 107.07 / 113.86 | 53.19 / 75.82 |
| 50,000 | Optimized | 105.97 / 111.29 | 49.55 / 71.61 |

The test verified decimal totals at both sizes. It measures the first draw after assigning chart state. Chart selection recomposition still needs a separate measurement.

### Storage capacity

On API 26, `LedgerStorageDeviceTest` capped the SQLite page count in a disposable Room database. SQLite returned `SQLiteFullException`, the original transaction remained available, and the retry succeeded after restoring the page limit. A device-wide low-storage replay and repeat measurements on the original #31 device configurations remain pending.
