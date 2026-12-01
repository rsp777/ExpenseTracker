package com.tracker.expensetracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.AnalyticsDates
import com.tracker.expensetracker.domain.model.AppCurrency
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnalyticsDateDialog(
    dates: AnalyticsDates,
    onApply: (AnalyticsDates) -> Unit,
    onDismiss: () -> Unit,
) {
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = dates.start.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        initialSelectedEndDateMillis = dates.end.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        initialDisplayMode = DisplayMode.Input,
    )
    val start = picker.selectedStartDateMillis?.let(::utcDate)
    val end = picker.selectedEndDateMillis?.let(::utcDate)
    val selectedDates = if (start != null && end != null && start <= end) AnalyticsDates(start, end) else null
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = selectedDates != null, onClick = { selectedDates?.let(onApply) }) {
                Text(stringResource(R.string.analytics_apply_dates))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    ) {
        DateRangePicker(
            state = picker,
            modifier = Modifier.weight(1f, fill = false),
            title = {
                Text(stringResource(R.string.analytics_custom_dates), Modifier.padding(start = 24.dp, top = 16.dp))
            }
        )
    }
}

@Composable
internal fun AnalyticsTransactionList(
    transactions: AnalyticsTransactions,
    currency: AppCurrency,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFormatter = analyticsDateFormatter()
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.analytics_back)) }
            Text(
                text = stringResource(R.string.analytics_transactions),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() }
            )
            Text(analyticsDateLabel(transactions.filter.dates))
            transactions.filter.category?.let { Text(it.displayName) }
        }
        val expenses = transactions.expenses
        when {
            expenses == null -> item { Text(stringResource(R.string.analytics_loading_transactions)) }
            expenses.isEmpty() -> item { Text(stringResource(R.string.analytics_no_transactions)) }
            else -> items(expenses, key = { it.id }) { expense ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(expense.title, style = MaterialTheme.typography.titleMedium)
                        Text(currency.format(expense.amount))
                        Text(
                            stringResource(
                                R.string.analytics_detail,
                                expense.date.format(dateFormatter),
                                expense.category.displayName
                            )
                        )
                        if (expense.notes.isNotBlank()) Text(expense.notes)
                    }
                }
            }
        }
    }
}

@Composable
internal fun analyticsDateLabel(dates: AnalyticsDates): String {
    val formatter = analyticsDateFormatter()
    return if (dates.start == dates.end) dates.start.format(formatter) else stringResource(
        R.string.analytics_date_span,
        dates.start.format(formatter),
        dates.end.format(formatter)
    )
}

@Composable
internal fun analyticsDateFormatter(): DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0])

private fun utcDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()
