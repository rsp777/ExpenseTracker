package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ForecastBacktestTest {
    @Test
    fun eachPredictionUsesOnlyEarlierCompleteMonths() {
        val forecast = forecast(10.0, 10.0, 10.0, 100.0, 10.0, 10.0)
        val score = requireNotNull(forecast.backtest(ForecastMethod.MOVING_AVERAGE))

        assertEquals(2, score.evaluatedMonths)
        assertEquals(BigDecimal("15.00"), score.selected.meanAbsoluteError)
        assertEquals(BigDecimal("150.0"), score.selected.weightedAbsolutePercentageError)
        assertEquals(BigDecimal("45.00"), score.lastMonthBaseline.meanAbsoluteError)
    }

    @Test
    fun zeroActualSpendingHasNoPercentageError() {
        val score = requireNotNull(forecast(10.0, 20.0, 30.0, 40.0, 0.0).backtest(ForecastMethod.LAST_MONTH))
        assertEquals(BigDecimal("30.00"), score.selected.meanAbsoluteError)
        assertNull(score.selected.weightedAbsolutePercentageError)
    }

    @Test
    fun backtestFitsAndClampsCategoriesBeforeSumming() {
        val dates = (1..5).map { LocalDate.of(2027, it, 1) }
        val entries = dates.zip(listOf(10.0, 20.0, 30.0, 40.0, 40.0)).map { (date, amount) ->
            Expense(title = "A", amount = amount, category = ExpenseCategory.FOOD, date = date)
        } + dates.take(3).zip(listOf(30.0, 20.0, 10.0)).map { (date, amount) ->
            Expense(title = "B", amount = amount, category = ExpenseCategory.BILLS, date = date)
        }
        val forecast = buildSpendingForecast(entries, emptyList(), LocalDate.of(2027, 6, 15), ForecastMethod.LINEAR_TREND)
        val score = requireNotNull(forecast.backtest(ForecastMethod.LINEAR_TREND))

        assertEquals(1, score.evaluatedMonths)
        assertEquals(BigDecimal("10.00"), score.selected.meanAbsoluteError)
        assertEquals(BigDecimal("0.00"), score.lastMonthBaseline.meanAbsoluteError)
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
