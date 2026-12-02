package com.tracker.expensetracker.notifications

import android.Manifest
import android.app.NotificationManager
import androidx.core.app.ActivityCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.MainActivity
import com.tracker.expensetracker.domain.model.BudgetAlertLevel.LIMIT
import com.tracker.expensetracker.domain.model.BudgetAlertLevel.NEAR_LIMIT
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.BudgetLimit
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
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
import java.time.YearMonth
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class BudgetAlertWorkerDeviceTest {
    @Test
    fun deliversEachStageOnceAfterPermissionIsGranted() {
        val app = ApplicationProvider.getApplicationContext<ExpenseTrackerApplication>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("budgetWorkQa") == "true")
        assumeTrue(app.packageName.endsWith(".regression110qa"))

        runBlocking {
            val container = app.container
            val preferences = container.budgetAlertPreferences
            val budgets = container.budgetRepository
            val expenses = container.expenseRepository
            val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
            val originalThresholds = preferences.thresholds.value
            val today = LocalDate.now()
            val month = YearMonth.from(today)
            val food = ExpenseCategory.FOOD
            val fixtureIds = mutableListOf<Long>()

            suspend fun runWorker() {
                val worker = TestListenableWorkerBuilder<BudgetAlertWorker>(app).build()
                assertEquals(Result.success(), worker.doWork())
            }

            fun activeTags() = manager.activeNotifications.mapNotNull { it.tag }.toSet()

            suspend fun expectTags(vararg expected: String) {
                withTimeout(5_000) {
                    while (activeTags() != expected.toSet()) delay(50)
                }
            }

            assertTrue(budgets.observeLimits().first().isEmpty())
            assertTrue(expenses.getAllExpenses().first().isEmpty())
            assertFalse(BudgetAlertWorker.canPost(app))
            try {
                preferences.saveThresholds(BudgetAlertThresholds(60, 90))
                budgets.setLimit(BudgetLimit(null, 100.0))
                budgets.setLimit(BudgetLimit(food.id, 50.0))
                fixtureIds += expenses.insertExpense(Expense(title = "Food near", amount = 30.0, category = food, date = today))

                val foodNear = preferences.notificationTag(month, food.id, NEAR_LIMIT)
                val overallNear = preferences.notificationTag(month, null, NEAR_LIMIT)
                val foodLimit = preferences.notificationTag(month, food.id, LIMIT)
                val overallLimit = preferences.notificationTag(month, null, LIMIT)

                runWorker()
                assertTrue(activeTags().isEmpty())
                assertTrue(preferences.shouldNotify(month, food.id, NEAR_LIMIT))

                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    scenario.onActivity { activity ->
                        ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 201)
                    }
                    val device = UiDevice.getInstance(instrumentation)
                    val allowButton = device.wait(
                        Until.findObject(By.res(Pattern.compile(".+:id/permission_allow_button"))),
                        10_000,
                    )
                    checkNotNull(allowButton) { "Android notification permission dialog did not open" }.click()
                    withTimeout(5_000) {
                        while (!BudgetAlertWorker.canPost(app)) delay(50)
                    }
                }
                runWorker()
                expectTags(foodNear)
                assertFalse(preferences.shouldNotify(month, food.id, NEAR_LIMIT))

                fixtureIds += expenses.insertExpense(
                    Expense(title = "Overall near", amount = 55.0, category = ExpenseCategory.OTHER, date = today)
                )
                runWorker()
                expectTags(foodNear, overallNear)

                fixtureIds += expenses.insertExpense(Expense(title = "Food limit", amount = 15.0, category = food, date = today))
                runWorker()
                expectTags(foodNear, overallNear, foodLimit, overallLimit)
                manager.cancelAll()
                expectTags()
                runWorker()
                assertTrue(activeTags().isEmpty())

                budgets.removeLimit(null)
                budgets.removeLimit(food.id)
                runWorker()
                assertTrue(activeTags().isEmpty())
            } finally {
                manager.cancelAll()
                budgets.removeLimit(null)
                budgets.removeLimit(food.id)
                fixtureIds.forEach { expenses.deleteExpenseById(it) }
                preferences.saveThresholds(originalThresholds)
            }
        }
    }
}
