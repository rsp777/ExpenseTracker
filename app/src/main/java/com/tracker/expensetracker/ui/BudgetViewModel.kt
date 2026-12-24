package com.tracker.expensetracker.ui

import android.database.sqlite.SQLiteException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.data.repository.BudgetAlertPreferences
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.BudgetLimit
import com.tracker.expensetracker.domain.model.BudgetProgress
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.calculateBudgetProgress
import com.tracker.expensetracker.domain.repository.BudgetRepository
import com.tracker.expensetracker.domain.repository.ExpenseRepository
import com.tracker.expensetracker.domain.repository.UserPreferencesRepository
import com.tracker.expensetracker.notifications.BudgetAlertWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth

data class BudgetUiState(
    val month: YearMonth = YearMonth.now(),
    val progress: List<BudgetProgress> = emptyList(),
    val categories: List<ExpenseCategory> = emptyList(),
    val currency: AppCurrency = AppCurrency.USD,
    val alertThresholds: BudgetAlertThresholds = BudgetAlertThresholds(),
)

class BudgetViewModel(
    private val budgets: BudgetRepository,
    expenses: ExpenseRepository,
    preferences: UserPreferencesRepository,
    private val alertPreferences: BudgetAlertPreferences,
    private val scheduleAlerts: () -> Unit,
) : ViewModel() {
    private val month = MutableStateFlow(YearMonth.now())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val progress = combine(month, budgets.observeLimits(), alertPreferences.thresholds, ::BudgetInputs)
        .flatMapLatest { (month, limits, thresholds) ->
            if (limits.isEmpty()) {
                flowOf(BudgetUiState(month = month, alertThresholds = thresholds))
            } else {
                expenses.getExpensesByDateRange(month.atDay(1), month.atEndOfMonth()).map { entries ->
                    BudgetUiState(
                        month = month,
                        progress = calculateBudgetProgress(month, limits, entries, thresholds),
                        alertThresholds = thresholds,
                    )
                }
            }
        }

    private data class BudgetInputs(
        val month: YearMonth,
        val limits: List<BudgetLimit>,
        val thresholds: BudgetAlertThresholds,
    )

    val state = combine(progress, expenses.getAllCategories(), preferences.selectedCurrency) { budget, categories, currency ->
        budget.copy(categories = categories, currency = currency)
    }.flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            BudgetUiState(alertThresholds = alertPreferences.thresholds.value),
        )

    fun saveAlertThresholds(thresholds: BudgetAlertThresholds) {
        viewModelScope.launch {
            if (thresholds == alertPreferences.currentThresholds()) return@launch
            alertPreferences.saveThresholds(thresholds)
            scheduleAlerts()
        }
    }

    fun refreshMonth() {
        month.value = YearMonth.now()
    }

    suspend fun saveLimit(categoryId: String?, amount: Double): Boolean = try {
        budgets.setLimit(BudgetLimit(categoryId, amount))
        true
    } catch (_: SQLiteException) {
        false
    }

    suspend fun removeLimit(categoryId: String?): Boolean = try {
        budgets.removeLimit(categoryId)
        true
    } catch (_: SQLiteException) {
        false
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application =
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as ExpenseTrackerApplication
                BudgetViewModel(
                    application.container.budgetRepository,
                    application.container.expenseRepository,
                    application.container.userPreferencesRepository,
                    application.container.budgetAlertPreferences,
                    { BudgetAlertWorker.schedule(application) },
                )
            }
        }
    }
}
