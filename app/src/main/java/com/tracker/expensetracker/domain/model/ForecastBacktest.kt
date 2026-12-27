package com.tracker.expensetracker.domain.model

import java.math.BigDecimal
import java.math.RoundingMode

internal data class ForecastError(
    val meanAbsoluteError: BigDecimal,
    val weightedAbsolutePercentageError: BigDecimal?,
)

internal data class ForecastBacktest(
    val evaluatedMonths: Int,
    val selected: ForecastError,
    val lastMonthBaseline: ForecastError,
)

internal fun SpendingForecast.backtest(method: ForecastMethod): ForecastBacktest? {
    val actuals = (0 until 12).mapNotNull { index ->
        val available = categories.mapNotNull { it.history[index] }
        if (available.isEmpty()) null else available.fold(BigDecimal.ZERO, BigDecimal::add)
    }
    val minimumTrainingMonths = 3
    if (actuals.size <= minimumTrainingMonths) return null

    val origins = minimumTrainingMonths until actuals.size
    val actualTotal = origins.fold(BigDecimal.ZERO) { sum, index -> sum + actuals[index] }
    val count = BigDecimal.valueOf(origins.count().toLong())

    fun score(baseline: ForecastMethod): ForecastError {
        val error = origins.fold(BigDecimal.ZERO) { sum, index ->
            val prediction = baseline.estimate(actuals.subList(0, index), monthsAhead = 1)
            sum + (actuals[index] - prediction).abs()
        }
        return ForecastError(
            meanAbsoluteError = error.divide(count, 2, RoundingMode.HALF_EVEN),
            weightedAbsolutePercentageError = if (actualTotal.signum() == 0) null
                else error.movePointRight(2).divide(actualTotal, 1, RoundingMode.HALF_EVEN),
        )
    }

    return ForecastBacktest(origins.count(), score(method), score(ForecastMethod.LAST_MONTH))
}
