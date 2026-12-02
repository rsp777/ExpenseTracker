package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class BudgetTest {
    private val month = YearMonth.of(2026, 11)
    private val overall = BudgetLimit(null, 100.0)
    private val food = BudgetLimit(ExpenseCategory.FOOD.id, 50.0)

    @Test
    fun totalsOnlyIncludeExpensesFromTheSelectedMonth() {
        val expenses = listOf(
            expense(30.0),
            expense(20.0, ExpenseCategory.TRANSPORT),
            expense(80.0).copy(date = month.minusMonths(1).atEndOfMonth()),
            expense(15.0).copy(date = month.plusMonths(1).atDay(1))
        )

        val budgets = calculateBudgetProgress(month, listOf(overall, food), expenses)

        assertEquals(listOf(50.0, 30.0), budgets.map { it.spent })
        assertEquals(listOf(BudgetStatus.ON_TRACK, BudgetStatus.ON_TRACK), budgets.map { it.status })
    }

    @Test
    fun warningAndLimitThresholdsAreInclusiveAndOverspendIsSeparate() {
        val cases = listOf(
            39.99 to BudgetStatus.ON_TRACK,
            40.0 to BudgetStatus.NEAR_LIMIT,
            49.99 to BudgetStatus.NEAR_LIMIT,
            50.0 to BudgetStatus.LIMIT_REACHED,
            50.01 to BudgetStatus.OVER_BUDGET
        )

        cases.forEach { (amount, expected) ->
            val result = calculateBudgetProgress(month, listOf(food), listOf(expense(amount))).single()
            assertEquals(expected, result.status)
        }
    }

    @Test
    fun configurableAlertsUseExactInclusiveThresholds() {
        val thresholds = BudgetAlertThresholds(nearLimitPercent = 60, limitPercent = 90)
        val cases = listOf(
            29.99 to null,
            30.0 to BudgetAlertLevel.NEAR_LIMIT,
            44.99 to BudgetAlertLevel.NEAR_LIMIT,
            45.0 to BudgetAlertLevel.LIMIT,
            50.0 to BudgetAlertLevel.LIMIT,
        )
        cases.forEach { (amount, expected) ->
            val progress = calculateBudgetProgress(month, listOf(food), listOf(expense(amount)), thresholds).single()
            assertEquals(expected, progress.alertLevel)
        }
        val atAlert = calculateBudgetProgress(month, listOf(food), listOf(expense(45.0)), thresholds).single()
        assertEquals(BudgetStatus.NEAR_LIMIT, atAlert.status)
    }

    @Test
    fun invalidSettingsAreRejectedAndClearedBudgetsDoNotProduceAlerts() {
        assertEquals(BudgetAlertThresholds(80, 100), BudgetAlertThresholds())
        assertNull(BudgetAlertThresholds.fromPercentages(80, 80))
        assertNull(BudgetAlertThresholds.fromPercentages(0, 100))
        assertNull(BudgetAlertThresholds.fromPercentages(80, 101))
        assertNull(BudgetAlertThresholds.fromPercentages(null, 100))
        assertTrue(calculateBudgetProgress(month, emptyList(), listOf(expense(100.0))).isEmpty())

        val previousMonth = listOf(expense(100.0).copy(date = month.minusMonths(1).atEndOfMonth()))
        assertNull(calculateBudgetProgress(month, listOf(overall), previousMonth).single().alertLevel)
    }

    @Test
    fun categoryNamesAndArchivedStateDoNotAffectMembershipAndDecimalTotalsRemainExact() {
        val archived = ExpenseCategory.FOOD.copy(id = "food", displayName = "Dining", isArchived = true)
        val budget = BudgetLimit("FOOD", 0.30)

        val result = calculateBudgetProgress(
            month, listOf(budget), listOf(expense(0.10, archived), expense(0.20))
        ).single()

        assertEquals(0.30, result.spent, 0.0)
        assertEquals(BudgetStatus.LIMIT_REACHED, result.status)
        assertEquals(BudgetAlertLevel.LIMIT, result.alertLevel)
    }

    private fun expense(amount: Double, category: ExpenseCategory = ExpenseCategory.FOOD) =
        Expense(title = "Sample", amount = amount, category = category, date = month.atDay(1))
}
