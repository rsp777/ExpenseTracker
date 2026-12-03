package com.tracker.expensetracker.data.repository

import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ThemeMode
import com.tracker.expensetracker.domain.repository.UserPreferencesRepository

class UserPreferencesRepositoryImpl(private val settings: PortableSettingsRepository) : UserPreferencesRepository {
    override val selectedCurrency = settings.currency
    override val selectedTheme = settings.theme
    override val themeMode = settings.themeMode

    override suspend fun setCurrency(currency: AppCurrency) {
        settings.update { it.copy(currencyCode = currency.code) }
    }

    override suspend fun setTheme(theme: CustomAppTheme) {
        settings.update { it.copy(themeId = theme.id) }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        settings.update { it.copy(themeModeName = mode.name) }
    }
}
