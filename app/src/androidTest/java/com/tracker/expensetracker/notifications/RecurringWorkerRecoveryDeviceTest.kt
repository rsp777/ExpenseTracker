package com.tracker.expensetracker.notifications

import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RecurringWorkerRecoveryDeviceTest {
    private val app = ApplicationProvider.getApplicationContext<ExpenseTrackerApplication>()
    private val arguments get() = InstrumentationRegistry.getArguments()
    private val schedules get() = app.container.recurringExpenseRepository
    private val expenses get() = app.container.expenseRepository

    @Test
    fun workersUseTheCurrentLocalDayAndBackwardsTimeDoesNotDuplicateAnOccurrence() {
        assumeTrue(app.packageName.endsWith(".regression110qa"))
        runBlocking {
            val originalZone = TimeZone.getDefault()
            val east = TimeZone.getTimeZone("Pacific/Kiritimati")
            val west = TimeZone.getTimeZone("Pacific/Pago_Pago")
            TimeZone.setDefault(west)
            try {
                val earlier = LocalDate.now()
                val later = LocalDate.now(east.toZoneId())
                assertTrue(later > earlier)
                assertTrue(schedules.observeSchedules().first().isEmpty())
                assertTrue(schedules.save(null, dailySchedule(DATE_LINE_TITLE, later, later), earlier))
                assertEquals(Result.success(), runWorker())
                assertTrue(expenses.getAllExpenses().first().none { it.title == DATE_LINE_TITLE })

                TimeZone.setDefault(east)
                val results = coroutineScope {
                    List(2) { async(Dispatchers.Default) { runWorker() } }.awaitAll()
                }
                assertEquals(listOf(Result.success(), Result.success()), results)
                assertEquals(listOf(later), expenses.getAllExpenses().first()
                    .filter { it.title == DATE_LINE_TITLE }.map { it.date })

                TimeZone.setDefault(west)
                assertEquals(Result.success(), runWorker())
                assertEquals(Result.success(), runWorker())
                assertEquals(1, expenses.getAllExpenses().first().count { it.title == DATE_LINE_TITLE })
            } finally {
                TimeZone.setDefault(originalZone)
                schedules.observeSchedules().first()
                    .filter { it.details.title == DATE_LINE_TITLE }
                    .forEach { schedules.cancel(it.id) }
                expenses.getAllExpenses().first().filter { it.title == DATE_LINE_TITLE }
                    .forEach { expenses.deleteExpenseById(it.id) }
            }
        }
    }

    @Test
    fun enqueueDelayedWorkBeforeRestart() {
        requireRecoveryStage("prepare")
        runBlocking {
            val today = LocalDate.now()
            assertTrue(schedules.observeSchedules().first().isEmpty())
            assertTrue(expenses.getAllExpenses().first().isEmpty())
            assertTrue(schedules.save(null, dailySchedule(RECOVERY_TITLE, today.minusDays(2), today), today.minusDays(2)))

            val request = OneTimeWorkRequestBuilder<RecurringExpenseWorker>()
                .setInitialDelay(45, TimeUnit.SECONDS)
                .build()
            val work = WorkManager.getInstance(app)
            work.enqueue(request).result.get(10, TimeUnit.SECONDS)
            check(app.getSharedPreferences(FIXTURE_PREFS, 0).edit()
                .putString("endDate", today.toString())
                .commit())
            assertEquals(WorkInfo.State.ENQUEUED, work.getWorkInfoById(request.id).get(10, TimeUnit.SECONDS)?.state)
            assertTrue(expenses.getAllExpenses().first().isEmpty())
        }
    }

    @Test
    fun recoveredWorkPostsOriginalDatesAndConfirmsOnlyNewEntries() {
        requireRecoveryStage("verify")
        runBlocking {
            val fixture = app.getSharedPreferences(FIXTURE_PREFS, 0)
            val end = LocalDate.parse(checkNotNull(fixture.getString("endDate", null)))
            val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
            val expectedDates = listOf(end, end.minusDays(1), end.minusDays(2))
            val posted = withTimeout(15_000) {
                expenses.getAllExpenses().first { rows -> rows.count { it.title == RECOVERY_TITLE } >= 3 }
            }
            assertEquals(expectedDates, posted.filter { it.title == RECOVERY_TITLE }.map { it.date })

            val confirmation = withTimeout(10_000) {
                var notice = recurringNotification(manager)
                while (notice == null) {
                    delay(100)
                    notice = recurringNotification(manager)
                }
                notice
            }
            assertEquals(app.getString(R.string.recurring_posted_title),
                confirmation.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            assertEquals(app.resources.getQuantityString(R.plurals.recurring_posted, 3, 3),
                confirmation.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

            manager.cancel(confirmation.tag, confirmation.id)
            withTimeout(5_000) {
                while (manager.activeNotifications.any { it.notification.channelId == "recurring_expenses" }) delay(50)
            }
            assertEquals(Result.success(), runWorker())
            assertEquals(Result.success(), runWorker())
            assertEquals(expectedDates, expenses.getAllExpenses().first()
                .filter { it.title == RECOVERY_TITLE }.map { it.date })
            assertFalse(manager.activeNotifications.any { it.notification.channelId == "recurring_expenses" })
        }
    }

    private fun recurringNotification(manager: NotificationManager) =
        manager.activeNotifications.firstOrNull { it.notification.channelId == "recurring_expenses" }

    private fun requireRecoveryStage(expected: String) {
        assumeTrue(app.packageName.endsWith(".regression110qa"))
        assumeTrue(arguments.getString("recurringRecovery") == expected)
    }

    private suspend fun runWorker(): Result =
        TestListenableWorkerBuilder<RecurringExpenseWorker>(app).build().doWork()

    private fun dailySchedule(title: String, start: LocalDate, end: LocalDate) =
        RecurringExpenseDetails(title, 1.0, ExpenseCategory.OTHER, start, "", RecurrenceCadence.DAILY, end)

    private companion object {
        const val DATE_LINE_TITLE = "Synthetic time-zone schedule"
        const val RECOVERY_TITLE = "Synthetic restart schedule"
        const val FIXTURE_PREFS = "recurring_recovery_test"
    }
}
