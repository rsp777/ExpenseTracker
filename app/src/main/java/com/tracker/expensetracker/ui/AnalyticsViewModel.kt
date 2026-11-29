package com.tracker.expensetracker.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.domain.model.AnalyticsDates
import com.tracker.expensetracker.domain.model.AnalyticsRange
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.SpendingAnalytics
import com.tracker.expensetracker.domain.model.calculateSpendingAnalytics
import com.tracker.expensetracker.domain.repository.ExpenseRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.format.DateTimeParseException

data class AnalyticsUiState(
    val range: AnalyticsRange? = AnalyticsRange.THREE_MONTHS,
    val dates: AnalyticsDates? = null,
    val spending: SpendingAnalytics? = null
)

data class AnalyticsTransactionFilter(
    val dates: AnalyticsDates,
    val category: ExpenseCategory? = null
)

data class AnalyticsTransactions(
    val filter: AnalyticsTransactionFilter,
    val expenses: List<Expense>? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(
    private val expenses: ExpenseRepository,
    private val savedState: SavedStateHandle
) : ViewModel() {
    private val selection = savedState.getStateFlow(SELECTION_KEY, AnalyticsRange.THREE_MONTHS.name)
    private val today = MutableStateFlow(LocalDate.now())
    private val transactionFilter = MutableStateFlow<AnalyticsTransactionFilter?>(null)

    val state = combine(selection, today, ::resolveRange)
        .distinctUntilChanged()
        .flatMapLatest { range ->
            val dates = requireNotNull(range.dates)
            expenses.getExpensesByDateRange(dates.start, dates.end)
                .map { entries -> range.copy(spending = calculateSpendingAnalytics(entries, dates)) }
                .onStart { emit(range) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUiState())

    val transactions = transactionFilter.flatMapLatest { filter ->
        if (filter == null) flowOf(null) else observeTransactions(filter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun onRangeSelected(range: AnalyticsRange) {
        refreshDate()
        savedState[SELECTION_KEY] = range.name
    }

    fun onCustomDatesSelected(dates: AnalyticsDates) {
        savedState[SELECTION_KEY] = "${dates.start}/${dates.end}"
    }

    fun openTransactions(filter: AnalyticsTransactionFilter) {
        transactionFilter.value = filter
    }

    fun closeTransactions() {
        transactionFilter.value = null
    }

    fun refreshDate() {
        today.value = LocalDate.now()
    }

    private fun observeTransactions(filter: AnalyticsTransactionFilter): Flow<AnalyticsTransactions?> =
        expenses.getExpensesByDateRange(filter.dates.start, filter.dates.end)
            .map { entries ->
                val matching = entries.filter { expense ->
                    expense.amount.isFinite() && expense.amount > 0 &&
                        (filter.category?.hasSameId(expense.category) != false)
                }
                AnalyticsTransactions(filter, matching)
            }.onStart { emit(AnalyticsTransactions(filter)) }

    companion object {
        private const val SELECTION_KEY = "analytics_range"

        internal fun resolveRange(selection: String, today: LocalDate): AnalyticsUiState {
            val separator = selection.indexOf('/')
            if (separator >= 0) {
                try {
                    val start = LocalDate.parse(selection.substring(0, separator))
                    val end = LocalDate.parse(selection.substring(separator + 1))
                    if (start <= end) return AnalyticsUiState(range = null, dates = AnalyticsDates(start, end))
                } catch (_: DateTimeParseException) {
                    // A persisted range from an older or invalid state falls back to the default.
                }
            }
            val preset = AnalyticsRange.entries.firstOrNull { it.name == selection } ?: AnalyticsRange.THREE_MONTHS
            return AnalyticsUiState(range = preset, dates = AnalyticsDates(preset.startDate(today), today))
        }

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as ExpenseTrackerApplication
                AnalyticsViewModel(app.container.expenseRepository, createSavedStateHandle())
            }
        }
    }
}
