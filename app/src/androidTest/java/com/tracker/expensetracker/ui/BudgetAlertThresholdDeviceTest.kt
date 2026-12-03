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
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.R
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.repository.BudgetAlertPreferences
import com.tracker.expensetracker.data.repository.PortableSettingsRepository
import com.tracker.expensetracker.domain.model.BudgetAlertLevel.LIMIT
import com.tracker.expensetracker.domain.model.BudgetAlertLevel.NEAR_LIMIT
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    private val database = Room.inMemoryDatabaseBuilder(app, ExpenseDatabase::class.java).build()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val settings = PortableSettingsRepository(isolatedContext, database, scope)
    private val preferences = BudgetAlertPreferences(isolatedContext, settings)

    @After
    fun removeFixture() {
        scope.cancel()
        database.close()
        app.getSharedPreferences(fixture, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        app.deleteSharedPreferences(fixture)
    }

    @Test
    fun readsLegacyCurrencyAppearanceAndThresholdsBeforeTheFirstRoomWrite() = runBlocking {
        app.getSharedPreferences(fixture, Context.MODE_PRIVATE).edit(commit = true) {
            putString("selected_currency_code", AppCurrency.INR.code)
            putString("selected_theme_id", CustomAppTheme.EMERALD_FINANCE.id)
            putString("selected_theme_mode", ThemeMode.DARK.name)
            putInt("near_limit_percent", 55)
            putInt("limit_percent", 90)
        }
        val upgraded = PortableSettingsRepository(isolatedContext, database, scope)
        assertEquals(AppCurrency.INR, upgraded.read().currency())
        assertEquals(CustomAppTheme.EMERALD_FINANCE, upgraded.read().theme())
        assertEquals(ThemeMode.DARK, upgraded.read().themeMode())
        assertEquals(BudgetAlertThresholds(55, 90), upgraded.read().thresholds())
        upgraded.update { it.copy(currencyCode = AppCurrency.EUR.code) }
        val reopened = PortableSettingsRepository(isolatedContext, database, scope)
        assertEquals(AppCurrency.EUR, reopened.read().currency())
        assertEquals(BudgetAlertThresholds(55, 90), reopened.read().thresholds())
    }

    @Test
    fun editorValidatesSavesAndDiscardsChanges() {
        compose.setContent {
            val thresholds by preferences.thresholds.collectAsState()
            BudgetAlertThresholdSettings(thresholds) { scope.launch { preferences.saveThresholds(it) } }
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
        runBlocking {
            withTimeout(5_000) { preferences.thresholds.first { it == BudgetAlertThresholds(60, 90) } }
            assertEquals(BudgetAlertThresholds(60, 90), settings.read().thresholds())
        }

        compose.onNodeWithText(open).performClick()
        near.performTextReplacement("30")
        compose.onNodeWithText(app.getString(android.R.string.cancel)).performClick()
        assertEquals(BudgetAlertThresholds(60, 90), preferences.thresholds.value)
    }

    @Test
    fun historyIsScopedByMonthStageAndCategory() {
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
