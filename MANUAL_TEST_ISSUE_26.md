# Manual tests for issue #26

Use **Expense Tracker QA** on the OnePlus 12. In **Settings → Appearance**, scroll to the bottom and verify `1.2.0-dev.5cbd638` (Android version code 5). The QA app uses the package `com.tracker.expensetracker.combined110qa`.

Use **Other** as the category and enter a small positive amount such as `1.00` in the selected currency. Create only the uniquely named schedules below. **Upcoming recurring entries** shows the next five entries across all active schedules, ordered by date. If existing schedules fill all five slots, use a disposable QA build for exact preview-count checks.

| Case | Steps | Expected result |
| --- | --- | --- |
| RC26-01 · Existing data | Open QA after the update. Check a known transaction on **Home** and a known budget under **Budgets**. In **Recurring**, open an existing schedule with **Edit** if one exists. Close the editor without saving. | Existing transactions and budgets remain available. An older schedule retains its amount, start date, and frequency. It offers **Set end date (optional)**. |
| RC26-02 · Inclusive future end | In **Recurring → Add recurring expense**, enter `QA26 Future Single` and the amount. Set **Start date** to tomorrow, frequency to **Daily**, and **Set end date (optional)** to tomorrow. Tap **OK → Add schedule**. Search for the title in **Home** with **All dates** selected. | The schedule shows tomorrow as the end date. The preview includes tomorrow when it falls within the first five entries. The search returns zero posted transactions today. |
| RC26-03 · Invalid end | Edit `QA26 Future Single`. Open the end-date picker and try to select today. Cancel the picker. Then move **Start date** to the day after tomorrow while leaving tomorrow as the end date. Tap **Save changes**. | Dates before the current start date are unavailable in the picker. The mismatched draft shows “The end date must be on or after the start date.” Close the editor and reopen it to verify the original dates were saved intact. |
| RC26-04 · Cancel and remove | Edit `QA26 Future Single`. Open its end date, select a later date, and press the picker’s **Cancel**. Verify tomorrow is still shown. Then tap **Remove end date → Save changes**, reopen QA, and edit the schedule again. | Cancel leaves the selected end date in place. Removing the date persists after reopening. The repeating schedule can preview subsequent days, within the five-entry limit. |
| RC26-05 · Pause, resume, cancel | **Pause** `QA26 Future Single`, then check the preview. **Resume** it and check again. Choose **Cancel schedule**, select **Keep schedule** once, then repeat and confirm **Cancel schedule**. | Pausing removes its entries from the preview. Resuming restores eligible dates. Keeping the schedule leaves it intact. Confirming cancellation removes the schedule and its upcoming entries. |
| RC26-06 · Same-day posting | Create `QA26 Due Once` as **Daily**, with both start and end set to today. Return to **Home** and search for the title. Allow time for background work, then reopen QA to trigger a check and search again. Check the schedule in **Recurring**. | Exactly one transaction posts with today’s date. The count stays at one after reopening. The schedule shows **Schedule complete** and has no upcoming entries. |
| RC26-07 · Month-end preview | Create `QA26 Month End` with **Monthly** frequency and start on the next future January 31. Choose the last day of the following February as the end date. | The preview shows January 31 and the last day of February if those entries are among the first five. February uses 28 or 29 as appropriate, and no date extends into March. |

## Cleanup

Confirm **Cancel schedule** on the remaining `QA26` schedules. In **Home**, search for `QA26 Due Once` and delete only the matching synthetic transaction. Cancelling a schedule leaves its posted transactions in Home.

## Verification record

| Check | Result |
| --- | --- |
| JVM regression suite | 63 passed |
| OnePlus 12 Android regression suite on the same commit | 29 passed, including the #26 picker and Room migration. The dedicated budget notification test runs separately. |
| OnePlus 12 QA upgrade smoke check | Passed on Android 16. QA opened on `1.2.0-dev.5cbd638`, Home showed 17 entries before and after the update, and the new editor displayed **Set end date (optional)**. |
| OnePlus 12 user validation | User confirmed the agreed checks for same-day single posting, invalid end-date validation, and removing paused schedules from the preview. The remaining checklist cases are available for future regression runs. |
