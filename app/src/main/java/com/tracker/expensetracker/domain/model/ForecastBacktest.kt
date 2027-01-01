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
    val histories = categories.map { it.history.filterNotNull() }
    val observedMonths = histories.firstOrNull()?.size ?: return null
    val minimumTrainingMonths = 3
    val leadMonths = 2
    val targets = (minimumTrainingMonths + leadMonths - 1) until observedMonths
    if (targets.isEmpty()) return null

    val actuals = targets.map { index ->
        histories.fold(BigDecimal.ZERO) { sum, category -> sum + category[index] }
    }
    val actualTotal = actuals.fold(BigDecimal.ZERO, BigDecimal::add)
    val count = BigDecimal.valueOf(targets.count().toLong())

    fun score(baseline: ForecastMethod): ForecastError {
        val error = targets.withIndex().fold(BigDecimal.ZERO) { sum, (offset, target) ->
            // Leave the month immediately before the target out, as the live forecast does.
            val trainingEnd = target - leadMonths + 1
            val prediction = histories.fold(BigDecimal.ZERO) { total, category ->
                total + baseline.estimate(category.take(trainingEnd), monthsAhead = leadMonths).money()
            }
            sum + (actuals[offset] - prediction).abs()
        }
        return ForecastError(
            meanAbsoluteError = error.divide(count, 2, RoundingMode.HALF_EVEN),
            weightedAbsolutePercentageError = if (actualTotal.signum() == 0) null
                else error.movePointRight(2).divide(actualTotal, 1, RoundingMode.HALF_EVEN),
        )
    }

    return ForecastBacktest(targets.count(), score(method), score(ForecastMethod.LAST_MONTH))
}
