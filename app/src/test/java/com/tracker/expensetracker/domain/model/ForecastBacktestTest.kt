package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ForecastBacktestTest {
    @Test
    fun eachPredictionUsesOnlyEarlierCompleteMonths() {
        val forecast = forecast(10.0, 10.0, 10.0, 100.0, 10.0)
        val score = requireNotNull(forecast.backtest(ForecastMethod.MOVING_AVERAGE))

        assertEquals(2, score.evaluatedMonths)
        assertEquals(BigDecimal("60.00"), score.selected.meanAbsoluteError)
        assertEquals(BigDecimal("109.1"), score.selected.weightedAbsolutePercentageError)
        assertEquals(BigDecimal("90.00"), score.lastMonthBaseline.meanAbsoluteError)
    }

    @Test
    fun zeroActualSpendingHasNoPercentageError() {
        val score = requireNotNull(forecast(10.0, 20.0, 30.0, 0.0).backtest(ForecastMethod.LAST_MONTH))
        assertEquals(BigDecimal("30.00"), score.selected.meanAbsoluteError)
        assertNull(score.selected.weightedAbsolutePercentageError)
    }

    @Test
    fun sparseHistoryReturnsNoScore() {
        assertNull(forecast(10.0, 20.0, 30.0).backtest(ForecastMethod.LINEAR_TREND))
    }

    private fun forecast(vararg amounts: Double): SpendingForecast {
        val today = LocalDate.of(2027, amounts.size + 1, 15)
        val entries = amounts.asList().mapIndexedNotNull { index, amount ->
            if (amount == 0.0) null else Expense(
                title = "Synthetic",
                amount = amount,
                category = ExpenseCategory.FOOD,
                date = LocalDate.of(today.year, index + 1, 1),
            )
        }
        return buildSpendingForecast(entries, emptyList(), today, ForecastMethod.LAST_MONTH)
    }
}
