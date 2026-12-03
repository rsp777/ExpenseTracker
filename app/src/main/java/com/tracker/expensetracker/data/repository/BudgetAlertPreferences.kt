package com.tracker.expensetracker.data.repository

import android.content.Context
import androidx.core.content.edit
import com.tracker.expensetracker.domain.model.BudgetAlertLevel
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import java.time.YearMonth
import java.util.Locale

class BudgetAlertPreferences(context: Context, private val settings: PortableSettingsRepository) {
    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val thresholds = settings.thresholds

    internal suspend fun currentThresholds() = settings.read().thresholds()

    suspend fun saveThresholds(value: BudgetAlertThresholds) {
        settings.update {
            it.copy(nearLimitPercent = value.nearLimitPercent, limitPercent = value.limitPercent)
        }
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
    }
}
