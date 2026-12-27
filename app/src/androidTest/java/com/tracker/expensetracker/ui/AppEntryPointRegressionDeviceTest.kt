package com.tracker.expensetracker.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.tracker.expensetracker.BuildConfig
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.MainActivity
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class AppEntryPointRegressionDeviceTest {
    @get:Rule
    val app = createAndroidComposeRule<MainActivity>()

    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun budgetAlertSettingsOpensAndroidNotificationPermissionOnFreshInstall() {
        val activity = app.activity
        val prefs = activity.getSharedPreferences("budget_alerts", Context.MODE_PRIVATE)
        assumeTrue(
            "Run on the clean, isolated regression install with notifications ungranted.",
            activity.packageName.endsWith(".regression110qa") &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED &&
                !prefs.getBoolean("permission_requested", false)
        )
        app.onNode(navigationDestination("Budgets")).performClick()
        app.onNodeWithText("Budget alert settings").performClick()
        assertTrue("Android should show the notification permission surface.",
            device.wait(Until.hasObject(By.res(PERMISSION_ALLOW_BUTTON)), WAIT_FOR_SYSTEM_UI_MS))
        device.pressBack()
        app.onNodeWithText("Budget alert settings").assertIsDisplayed()
    }

    @Test
    fun homeHasPrimaryActionsAndBuildVersionAppearsInAppearance() {
        app.onNodeWithText("Search titles and notes").assertIsDisplayed()
        app.onNodeWithContentDescription("New Expense").assertIsDisplayed()
        app.onAllNodes(hasText("Version ${BuildConfig.VERSION_NAME}")).assertCountEquals(0)
        app.onNodeWithContentDescription("Appearance").assertDoesNotExist()
        app.onNodeWithContentDescription("App lock").assertDoesNotExist()

        app.onNode(navigationDestination("Settings")).performClick()
        app.onNodeWithText("Appearance").performClick()
        val version = hasText("Version ${BuildConfig.VERSION_NAME}")
        app.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog()))
            .performScrollToNode(version)
        app.onAllNodes(version).assertCountEquals(1)
        app.onNode(version).assertIsDisplayed()
    }

    @Test
    fun settingsKeepsSelectionAfterRecreationAndOpensCurrencyAndAppLock() {
        app.onNode(navigationDestination("Settings")).performClick()
        app.activityRule.scenario.recreate()
        app.onNode(navigationDestination("Settings")).assertIsSelected()

        app.onNodeWithText("Currency").performClick()
        app.onNodeWithText("Select Currency").assertIsDisplayed()
        app.onNodeWithText("Close").performClick()

        app.onNodeWithText("App lock").performClick()
        app.onNodeWithText("Require authentication").assertIsDisplayed()
        app.onNodeWithText(app.activity.getString(android.R.string.ok)).performClick()
        app.onNodeWithText("Require authentication").assertDoesNotExist()

        app.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        app.onNode(navigationDestination("Home")).assertIsSelected()
        app.onNodeWithContentDescription("New Expense").assertIsDisplayed()
    }

    @Test
    fun ledgerOffersNamedEditAndSeparateDeleteActions() {
        assumeTrue("Run with the isolated regression package.", app.activity.packageName.endsWith(".regression110qa"))
        val application = app.activity.application as ExpenseTrackerApplication
        val repository = application.container.expenseRepository
        val title = "Synthetic accessibility audit"
        val id = runBlocking {
            repository.insertExpense(Expense(title = title, amount = 7.5, category = ExpenseCategory.FOOD, date = LocalDate.now()))
        }
        try {
            app.activityRule.scenario.recreate()
            val label = app.activity.getString(R.string.edit_expense_action)
            val edit = hasText(title) and SemanticsMatcher("has the named edit action") { node ->
                node.config.getOrNull(SemanticsActions.OnClick)?.label == label
            }
            app.waitUntil(5_000) { app.onAllNodes(edit).fetchSemanticsNodes().isNotEmpty() }
            app.onNode(edit).assertIsDisplayed()
            app.onNodeWithContentDescription("Delete expense").assertIsDisplayed()

            app.onNode(edit).performSemanticsAction(SemanticsActions.OnClick) { it() }
            val editHeading = app.onNodeWithText("Edit Expense")
            app.waitUntil(5_000) { editHeading.isDisplayed() }
            editHeading.assertIsDisplayed()
        } finally {
            runBlocking { repository.deleteExpenseById(id) }
        }
    }

    private fun navigationDestination(label: String) =
        hasClickAction() and (hasText(label) or hasContentDescription(label))

    private companion object {
        const val WAIT_FOR_SYSTEM_UI_MS = 30_000L
        val PERMISSION_ALLOW_BUTTON: Pattern = Pattern.compile(".*:id/permission_allow_button")
    }
}
