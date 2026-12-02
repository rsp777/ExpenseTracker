package com.tracker.expensetracker.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.R
import com.tracker.expensetracker.data.repository.BudgetAlertPreferences
import com.tracker.expensetracker.domain.model.BudgetAlertLevel.LIMIT
import com.tracker.expensetracker.domain.model.BudgetAlertLevel.NEAR_LIMIT
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.YearMonth
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BudgetAlertThresholdDeviceTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val fixture = "budget-alert-test-${UUID.randomUUID()}"
    private val isolatedContext = object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences(fixture, mode)
    }

    @After
    fun removeFixture() {
        app.getSharedPreferences(fixture, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        app.deleteSharedPreferences(fixture)
    }

    @Test
    fun editorValidatesSavesAndDiscardsChanges() {
        val preferences = BudgetAlertPreferences(isolatedContext)
        compose.setContent {
            val thresholds by preferences.thresholds.collectAsState()
            BudgetAlertThresholdSettings(thresholds, preferences::saveThresholds)
        }
        val open = app.getString(R.string.budget_alert_thresholds)
        val save = app.getString(R.string.budget_alert_threshold_save)
        val near = compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.budget_near_percent)))
        val limit = compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.budget_limit_percent)))

        compose.onNodeWithText(open).performClick()
        near.performTextReplacement("90")
        limit.performTextReplacement("80")
        compose.onNodeWithText(save).performClick()
        compose.onNodeWithText(app.getString(R.string.budget_alert_threshold_error)).assertIsDisplayed()
        assertEquals(BudgetAlertThresholds(), preferences.thresholds.value)

        near.performTextReplacement("60")
        limit.performTextReplacement("90")
        compose.onNodeWithText(save).performClick()
        assertEquals(BudgetAlertThresholds(60, 90), BudgetAlertPreferences(isolatedContext).thresholds.value)

        compose.onNodeWithText(open).performClick()
        near.performTextReplacement("30")
        compose.onNodeWithText(app.getString(android.R.string.cancel)).performClick()
        assertEquals(BudgetAlertThresholds(60, 90), preferences.thresholds.value)
    }

    @Test
    fun historyIsScopedByMonthStageAndCategory() {
        val preferences = BudgetAlertPreferences(isolatedContext)
        val december = YearMonth.of(2026, 12)
        val january = december.plusMonths(1)

        assertTrue(preferences.shouldNotify(december, null, NEAR_LIMIT))
        preferences.recordAlert(december, null, NEAR_LIMIT)
        assertFalse(preferences.shouldNotify(december, null, NEAR_LIMIT))
        assertTrue(preferences.shouldNotify(december, null, LIMIT))
        assertTrue(preferences.shouldNotify(december, "FOOD", NEAR_LIMIT))
        preferences.recordAlert(december, "FOOD", LIMIT)
        assertFalse(preferences.shouldNotify(december, "food", NEAR_LIMIT))
        assertFalse(preferences.shouldNotify(december, "food", LIMIT))
        assertTrue(preferences.shouldNotify(january, "FOOD", LIMIT))
        assertTrue(preferences.shouldNotify(january, "FOOD", NEAR_LIMIT))
        assertTrue(preferences.shouldNotify(january, null, NEAR_LIMIT))
        preferences.recordAlert(january, null, NEAR_LIMIT)
        assertFalse(preferences.shouldNotify(december, null, NEAR_LIMIT))

        app.getSharedPreferences(fixture, Context.MODE_PRIVATE).edit {
            putString("posted/OTHER", december.toString())
        }
        assertFalse(preferences.shouldNotify(december, "OTHER", NEAR_LIMIT))
        assertFalse(preferences.shouldNotify(december, "OTHER", LIMIT))
        assertTrue(preferences.shouldNotify(january, "OTHER", NEAR_LIMIT))
    }
}
