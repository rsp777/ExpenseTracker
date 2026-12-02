package com.tracker.expensetracker.data.repository

import android.content.Context
import androidx.core.content.edit
import com.tracker.expensetracker.domain.model.BudgetAlertLevel
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.YearMonth
import java.util.Locale

class BudgetAlertPreferences(context: Context) {
    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val defaults = BudgetAlertThresholds()
    private val selectedThresholds = MutableStateFlow(
        BudgetAlertThresholds.fromPercentages(
            preferences.getInt(NEAR_LIMIT_PERCENT, defaults.nearLimitPercent),
            preferences.getInt(LIMIT_PERCENT, defaults.limitPercent),
        ) ?: defaults
    )
    val thresholds = selectedThresholds.asStateFlow()

    fun saveThresholds(value: BudgetAlertThresholds) {
        if (selectedThresholds.value == value) return
        preferences.edit {
            putInt(NEAR_LIMIT_PERCENT, value.nearLimitPercent)
            putInt(LIMIT_PERCENT, value.limitPercent)
        }
        selectedThresholds.value = value
    }

    internal fun shouldNotify(month: YearMonth, scopeId: String?, level: BudgetAlertLevel): Boolean {
        val scope = scopeId.orEmpty().uppercase(Locale.ROOT)
        // The previous app version only recorded over-budget alerts, which count as limit alerts.
        if (preferences.getString("posted/$scope", null) == month.toString()) return false
        if (preferences.getBoolean(notificationTag(month, scopeId, BudgetAlertLevel.LIMIT), false)) return false
        return !preferences.getBoolean(notificationTag(month, scopeId, level), false)
    }

    internal fun recordAlert(month: YearMonth, scopeId: String?, level: BudgetAlertLevel) {
        preferences.edit { putBoolean(notificationTag(month, scopeId, level), true) }
    }

    internal fun notificationTag(month: YearMonth, scopeId: String?, level: BudgetAlertLevel): String =
        "${alertKey(scopeId, level)}/$month"

    private fun alertKey(scopeId: String?, level: BudgetAlertLevel): String =
        "threshold-posted/${level.name}/${scopeId.orEmpty().uppercase(Locale.ROOT)}"

    companion object {
        internal const val PREFS_NAME = "budget_alerts"
        private const val NEAR_LIMIT_PERCENT = "near_limit_percent"
        private const val LIMIT_PERCENT = "limit_percent"
    }
}
