package com.tracker.expensetracker.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ThemeMode

@Entity(tableName = "portable_settings")
data class PortableSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val currencyCode: String,
    val themeId: String,
    val themeModeName: String,
    val nearLimitPercent: Int,
    val limitPercent: Int,
) {
    fun currency() = AppCurrency.fromCode(currencyCode)
    fun theme() = CustomAppTheme.fromId(themeId)
    fun themeMode() = ThemeMode.fromName(themeModeName)
    fun thresholds() = BudgetAlertThresholds(nearLimitPercent, limitPercent)
}
