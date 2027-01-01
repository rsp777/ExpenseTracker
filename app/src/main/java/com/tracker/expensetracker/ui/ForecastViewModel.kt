package com.tracker.expensetracker.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.domain.model.ForecastBacktest
import com.tracker.expensetracker.domain.model.ForecastMethod
import com.tracker.expensetracker.domain.model.SpendingForecast
import com.tracker.expensetracker.domain.model.backtest
import com.tracker.expensetracker.domain.model.buildSpendingForecast
import com.tracker.expensetracker.domain.model.forecastHistoryMonths
import com.tracker.expensetracker.domain.repository.ExpenseRepository
import com.tracker.expensetracker.domain.repository.RecurringExpenseRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth

internal data class ForecastUiState(
    val method: ForecastMethod,
    val forecast: SpendingForecast,
    val backtest: ForecastBacktest?,
)

@OptIn(ExperimentalCoroutinesApi::class)
internal class ForecastViewModel(
    expenses: ExpenseRepository,
    recurring: RecurringExpenseRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val today = MutableStateFlow(LocalDate.now())
    private val method = savedState.getStateFlow(METHOD, ForecastMethod.MOVING_AVERAGE.name)

    val state = today.flatMapLatest { date ->
        val month = YearMonth.from(date)
        val postings = recurring.observeHistoricalPostings(month.minusMonths(forecastHistoryMonths.toLong()).atDay(1), month.atDay(1))
        combine(expenses.getAllExpenses(), recurring.observeSchedules(), postings, method) {
            records, schedules, historicalPostings, name ->
            val selected = ForecastMethod.entries.firstOrNull { it.name == name } ?: ForecastMethod.MOVING_AVERAGE
            val forecast = buildSpendingForecast(records, schedules, date, selected, historicalPostings)
            ForecastUiState(selected, forecast, forecast.backtest(selected))
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), null)

    fun selectMethod(method: ForecastMethod) {
        savedState[METHOD] = method.name
    }

    fun refreshDate() {
        today.value = LocalDate.now()
    }

    companion object {
        private const val METHOD = "forecast_method"
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as ExpenseTrackerApplication
                ForecastViewModel(app.container.expenseRepository, app.container.recurringExpenseRepository, createSavedStateHandle())
            }
        }
    }
}
