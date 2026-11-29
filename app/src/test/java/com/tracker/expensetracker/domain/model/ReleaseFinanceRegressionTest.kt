package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class ReleaseFinanceRegressionTest {
    @Test
    fun analyticsIncludesTheLeapDayBoundaryAndIgnoresInvalidOrFutureRecords() {
        val today = LocalDate.of(2028, 3, 1)
        val analytics = calculateSpendingAnalytics(
            listOf(
                expense(1, 0.10, today.minusDays(6)),
                expense(2, 0.20, today.minusDays(1)),
                expense(3, 6.70, today),
                expense(4, 100.0, today.minusDays(7)),
                expense(5, 100.0, today.plusDays(1)),
                expense(6, Double.NaN, today),
                expense(7, Double.POSITIVE_INFINITY, today),
                expense(8, -4.0, today),
                expense(9, 0.0, today),
            ),
            AnalyticsRange.LAST_WEEK,
            today,
        )

        assertEquals(7, analytics.days.size)
        assertEquals(today.minusDays(6), analytics.days.first().period)
        assertEquals(0, BigDecimal("7.00").compareTo(analytics.total))
        assertEquals(0, BigDecimal.ONE.compareTo(analytics.dailyAverage))
        assertEquals(2, analytics.months.size)
    }

    @Test
    fun emptyAnalyticsStillContainsEveryDayAcrossNewYear() {
        val today = LocalDate.of(2027, 1, 2)
        val result = calculateSpendingAnalytics(emptyList(), AnalyticsRange.LAST_WEEK, today)

        assertEquals(BigDecimal.ZERO, result.total)
        assertEquals(BigDecimal.ZERO, result.dailyAverage)
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2027, 1)), result.months.map { it.period })
        assertTrue(result.days.all { it.amount == BigDecimal.ZERO })
        assertTrue(result.categories.isEmpty())
    }

    @Test
    fun budgetProgressUsesTheCurrentMonthAndRetainsAnArchivedCategoryById() {
        val month = YearMonth.of(2027, 1)
        val archived = ExpenseCategory.FOOD.copy(id = "food", isArchived = true)
        val limits = listOf(BudgetLimit(null, 100.0), BudgetLimit("FOOD", 100.0))
        val previousMonth = expense(3, 18.0, month.minusMonths(1).atEndOfMonth(), archived)

        val atLimit = calculateBudgetProgress(
            month,
            limits,
            listOf(expense(1, 100.0, month.atDay(1), archived), previousMonth),
        )
        val overLimit = calculateBudgetProgress(
            month,
            limits,
            listOf(expense(2, 100.01, month.atEndOfMonth(), archived), previousMonth),
        )

        assertEquals(listOf(BudgetStatus.LIMIT_REACHED, BudgetStatus.LIMIT_REACHED), atLimit.map { it.status })
        assertEquals(listOf(BudgetStatus.OVER_BUDGET, BudgetStatus.OVER_BUDGET), overLimit.map { it.status })
    }

    private fun expense(id: Long, amount: Double, date: LocalDate, category: ExpenseCategory = ExpenseCategory.FOOD) =
        Expense(id = id, title = "Synthetic expense", amount = amount, category = category, date = date)
}
