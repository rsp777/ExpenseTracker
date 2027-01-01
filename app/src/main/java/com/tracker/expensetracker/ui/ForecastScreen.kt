package com.tracker.expensetracker.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.ForecastMethod
import com.tracker.expensetracker.domain.model.forecastHistoryMonths
import com.tracker.expensetracker.domain.model.forecastHorizons
import java.math.BigDecimal
import java.math.MathContext
import java.time.format.DateTimeFormatter

@Composable
internal fun ForecastScreen(
    state: ForecastUiState?,
    currency: AppCurrency,
    onMethodSelected: (ForecastMethod) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    var horizon by rememberSaveable { mutableStateOf(3) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val forecast = state.forecast
    val monthFormat = DateTimeFormatter.ofPattern("MMM yyyy", currency.locale)
    val monthly = (0 until horizon).map { index ->
        forecast.categories.fold(BigDecimal.ZERO) { total, category -> total + category.estimates[index] }
    }
    val largestMonth = monthly.maxOrNull() ?: BigDecimal.ZERO
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.forecast_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.forecast_scope))
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (months in forecastHorizons) {
                    FilterChip(selected = horizon == months, onClick = { horizon = months }, label = {
                        Text(pluralStringResource(R.plurals.forecast_months, months, months))
                    })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (method in ForecastMethod.entries) {
                    FilterChip(
                        selected = state.method == method,
                        onClick = { onMethodSelected(method) },
                        label = { Text(stringResource(method.label())) },
                    )
                }
            }
        }
        if (forecast.categories.isEmpty()) {
            item { Text(stringResource(R.string.forecast_empty)) }
        } else {
            item {
                Text(stringResource(R.string.forecast_total, currency.format(forecast.total(horizon))),
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (forecast.completeMonths < 3) Text(stringResource(R.string.forecast_sparse))
                Text(stringResource(R.string.forecast_schedule_floor))
            }
            items(monthly.size) { index ->
                val amount = monthly[index]
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.forecast_value_row,
                        monthFormat.format(forecast.firstForecastMonth.plusMonths(index.toLong())), currency.format(amount)))
                    LinearProgressIndicator(
                        progress = {
                            if (largestMonth.signum() == 0) 0f
                            else amount.divide(largestMonth, MathContext.DECIMAL32).toFloat()
                        },
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    )
                }
            }
            item {
                Text(stringResource(R.string.forecast_categories), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
            }
            items(forecast.categories, key = { it.category.id }) { category ->
                val total = category.estimates.take(horizon).fold(BigDecimal.ZERO, BigDecimal::add)
                Text(stringResource(R.string.forecast_value_row, category.category.displayName, currency.format(total)))
            }
            item {
                val validation = state.backtest
                Text(
                    if (validation == null) stringResource(R.string.forecast_no_backtest)
                    else stringResource(R.string.forecast_backtest,
                        validation.evaluatedMonths, currency.format(validation.selected.meanAbsoluteError),
                        currency.format(validation.lastMonthBaseline.meanAbsoluteError)),
                )
            }
        }
        val showHistoryAction = forecast.completeMonths > 0 || forecast.partialHistoryMonth != null ||
            forecast.categories.isNotEmpty()
        if (showHistoryAction) {
            item {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(stringResource(if (showHistory) R.string.forecast_hide_history else R.string.forecast_show_history))
                }
            }
            if (showHistory) {
                items(forecastHistoryMonths) { index ->
                    val month = forecast.firstHistoryMonth.plusMonths(index.toLong())
                    val total = forecast.historicalTotal(index)
                    val amount = when {
                        month == forecast.partialHistoryMonth -> stringResource(R.string.forecast_partial_history)
                        total == null -> stringResource(R.string.forecast_unrecorded)
                        else -> currency.format(total)
                    }
                    Text(stringResource(R.string.forecast_value_row, monthFormat.format(month), amount))
                }
            }
        }
    }
}

private fun ForecastMethod.label(): Int = when (this) {
    ForecastMethod.LAST_MONTH -> R.string.forecast_last_month
    ForecastMethod.MOVING_AVERAGE -> R.string.forecast_moving_average
    ForecastMethod.WEIGHTED_AVERAGE -> R.string.forecast_weighted_average
    ForecastMethod.EXPONENTIAL_SMOOTHING -> R.string.forecast_smoothing
    ForecastMethod.LINEAR_TREND -> R.string.forecast_trend
}
