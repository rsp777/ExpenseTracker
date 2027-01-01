package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class SpendingForecastTest {
    private val today = LocalDate.of(2027, 7, 15)
    private val food = ExpenseCategory.FOOD

    @Test
    fun missingMonthsStayUnknownAndRecordedMonthsCanHaveZeroSpending() {
        val forecast = buildSpendingForecast(
            listOf(expense(6, 1, 30.0), expense(4, 1, 15.0), expense(7, 1, 100.0)),
            emptyList(), today, ForecastMethod.MOVING_AVERAGE,
        )
        assertEquals(YearMonth.of(2027, 8), forecast.firstForecastMonth)
        assertEquals(3, forecast.completeMonths)
        assertEquals(listOf(null, decimal("15.0"), BigDecimal.ZERO, decimal("30.0")),
            forecast.categories.single().history.takeLast(4))
        assertEquals(decimal("15.00"), forecast.total(1))
        assertEquals(decimal("45.00"), forecast.total(3))
        assertEquals(decimal("90.00"), forecast.total(6))
        assertEquals(decimal("180.00"), forecast.total(12))
    }

    @Test
    fun completeMonthsWithZeroSpendingAreAvailableWithoutForecastCategories() {
        val forecast = buildSpendingForecast(
            listOf(expense(4, 30, 10.0)), emptyList(), today, ForecastMethod.MOVING_AVERAGE,
        )

        assertEquals(emptyList<ForecastCategory>(), forecast.categories)
        assertEquals(YearMonth.of(2027, 4), forecast.partialHistoryMonth)
        assertEquals(null, forecast.historicalTotal(9))
        assertEquals(BigDecimal.ZERO, forecast.historicalTotal(10))
        assertEquals(BigDecimal.ZERO, forecast.historicalTotal(11))
    }

    @Test
    fun firstPartialMonthDoesNotCountAsCompleteHistoryOrReduceTheEstimate() {
        val forecast = buildSpendingForecast(
            listOf(expense(4, 30, 10.0), expense(5, 1, 300.0), expense(6, 1, 300.0)),
            emptyList(), today, ForecastMethod.MOVING_AVERAGE,
        )

        assertEquals(YearMonth.of(2027, 4), forecast.partialHistoryMonth)
        assertEquals(2, forecast.completeMonths)
        assertEquals(listOf(null, decimal("300.0"), decimal("300.0")),
            forecast.categories.single().history.takeLast(3))
        assertEquals(decimal("300.00"), forecast.total(1))
    }

    @Test
    fun renamedCategoriesRetainHistoryAndKnownSchedulesAreNotAddedToHistoricalBaseline() {
        val start = LocalDate.of(2027, 7, 31)
        val schedule = RecurringExpense(
            1,
            RecurringExpenseDetails("Monthly", 20.0, food, start, "", RecurrenceCadence.MONTHLY, start.plusMonths(2)),
            start, paused = false,
        )
        val forecast = buildSpendingForecast(
            listOf(
                expense(6, 1, 20.0).copy(title = "Monthly", category = food.copy(id = "food", displayName = "Meals")),
                expense(6, 1, 10.0),
            ),
            listOf(schedule, schedule.copy(id = 2, paused = true)),
            today, ForecastMethod.LAST_MONTH, historicalPostings = mapOf(1L to setOf(LocalDate.of(2027, 6, 1))),
        )
        val category = forecast.categories.single()
        assertEquals(listOf(decimal("20.00"), decimal("20.00"), decimal("0.00")), category.scheduled.take(3))
        assertEquals(decimal("90.00"), forecast.total(3))
    }

    @Test
    fun newRecurringCostAddsToTheBaselineWithoutAddingContinuingCostTwice() {
        val start = LocalDate.of(2027, 8, 1)
        val continuing = RecurringExpense(
            1, RecurringExpenseDetails("Existing", 20.0, food, today.minusMonths(3), "", RecurrenceCadence.MONTHLY),
            start, paused = false,
        )
        val new = continuing.copy(id = 2, details = continuing.details.copy(title = "New", amount = 30.0, startDate = start))
        val forecast = buildSpendingForecast(
            listOf(expense(4, 1, 100.0), expense(5, 1, 100.0), expense(6, 1, 80.0), expense(6, 1, 20.0).copy(title = "Existing")),
            listOf(continuing, new), today, ForecastMethod.MOVING_AVERAGE,
            historicalPostings = mapOf(1L to setOf(LocalDate.of(2027, 6, 1))),
        )
        assertEquals(decimal("130.00"), forecast.total(1))
        assertEquals(decimal("50.00"), forecast.categories.single().scheduled.first())
    }

    @Test
    fun deletedOrRecategorizedPostingsDoNotSuppressCostsInTheCurrentCategory() {
        val posted = LocalDate.of(2027, 6, 1)
        val schedule = RecurringExpense(
            1, RecurringExpenseDetails("Subscription", 30.0, food, posted, "", RecurrenceCadence.MONTHLY),
            LocalDate.of(2027, 8, 1), paused = false,
        )
        val baseline = expense(6, 1, 100.0)
        val oldPosting = expense(6, 1, 30.0).copy(title = "Subscription", category = ExpenseCategory.BILLS)
        for (records in listOf(listOf(baseline), listOf(baseline, oldPosting))) {
            val forecast = buildSpendingForecast(
                records, listOf(schedule), today, ForecastMethod.LAST_MONTH,
                historicalPostings = mapOf(schedule.id to setOf(posted)),
            )
            val category = forecast.categories.single { it.category == food }
            assertEquals(decimal("130.00"), category.estimates.first())
        }
    }

    @Test
    fun scheduledOnlyCategoryWorksWithNoLedgerHistory() {
        val start = LocalDate.of(2027, 8, 31)
        val forecast = buildSpendingForecast(
            emptyList(),
            listOf(RecurringExpense(
                1, RecurringExpenseDetails("Monthly", 9.99, food, start, "", RecurrenceCadence.MONTHLY, start),
                start, paused = false,
            )),
            today, ForecastMethod.LINEAR_TREND,
        )
        assertEquals(0, forecast.completeMonths)
        assertEquals(decimal("9.99"), forecast.total(12))
    }

    @Test
    fun methodsAreDeterministicAndDecliningTrendIsClamped() {
        val values = listOf(decimal("10"), decimal("20"), decimal("30"))
        assertEquals(decimal("30"), ForecastMethod.LAST_MONTH.estimate(values, 1))
        assertEquals(decimal("20"), ForecastMethod.MOVING_AVERAGE.estimate(values, 1))
        assertEquals(decimal("23.33"), ForecastMethod.WEIGHTED_AVERAGE.estimate(values, 1).setScale(2, java.math.RoundingMode.HALF_EVEN))
        assertEquals(decimal("20.4"), ForecastMethod.EXPONENTIAL_SMOOTHING.estimate(values, 1).stripTrailingZeros())
        assertEquals(0, ForecastMethod.LINEAR_TREND.estimate(values, 1).compareTo(decimal("40")))
        assertEquals(0, ForecastMethod.LINEAR_TREND.estimate(values.reversed(), 3).compareTo(BigDecimal.ZERO))
    }

    private fun expense(month: Int, day: Int, amount: Double) =
        Expense(title = "Synthetic", amount = amount, category = food, date = LocalDate.of(2027, month, day))

    private fun decimal(value: String) = BigDecimal(value)
}
