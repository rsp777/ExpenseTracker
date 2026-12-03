package com.tracker.expensetracker.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.local.entity.PortableSettingsEntity
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class PortableSettingsRepository(context: Context, private val database: ExpenseDatabase, scope: CoroutineScope) {
    private val dao = database.portableSettingsDao()
    private val legacy = context.getSharedPreferences("expense_tracker_preferences", Context.MODE_PRIVATE)
    private val alerts = context.getSharedPreferences(BudgetAlertPreferences.PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyThresholds = BudgetAlertThresholds.fromPercentages(
        alerts.getInt("near_limit_percent", 80),
        alerts.getInt("limit_percent", 100),
    ) ?: BudgetAlertThresholds()
    private val initial = PortableSettingsEntity(
        currencyCode = legacy.getString("selected_currency_code", null) ?: AppCurrency.USD.code,
        themeId = legacy.getString("selected_theme_id", null) ?: CustomAppTheme.DYNAMIC.id,
        themeModeName = legacy.getString("selected_theme_mode", null) ?: ThemeMode.SYSTEM.name,
        nearLimitPercent = legacyThresholds.nearLimitPercent,
        limitPercent = legacyThresholds.limitPercent,
    )
    private val settings = dao.observe().map { it ?: initial }.stateIn(scope, SharingStarted.Eagerly, initial)

    val currency = settings.map { it.currency() }.stateIn(scope, SharingStarted.Eagerly, initial.currency())
    val theme = settings.map { it.theme() }.stateIn(scope, SharingStarted.Eagerly, initial.theme())
    val themeMode = settings.map { it.themeMode() }.stateIn(scope, SharingStarted.Eagerly, initial.themeMode())
    val thresholds = settings.map { it.thresholds() }.stateIn(scope, SharingStarted.Eagerly, initial.thresholds())

    internal suspend fun read(): PortableSettingsEntity = dao.read() ?: initial

    internal suspend fun update(change: (PortableSettingsEntity) -> PortableSettingsEntity) {
        database.withTransaction {
            val current = read()
            val updated = change(current)
            if (updated != current) dao.save(updated)
        }
    }
}
