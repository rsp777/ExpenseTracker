package com.tracker.expensetracker.domain.model

import java.math.BigDecimal
import java.time.YearMonth
import java.util.Locale

data class BudgetLimit(val categoryId: String?, val amount: Double)

enum class BudgetStatus { ON_TRACK, NEAR_LIMIT, LIMIT_REACHED, OVER_BUDGET }

enum class BudgetAlertLevel { NEAR_LIMIT, LIMIT }

data class BudgetAlertThresholds(val nearLimitPercent: Int = 80, val limitPercent: Int = 100) {
    init {
        require(valid(nearLimitPercent, limitPercent))
    }

    companion object {
        fun fromPercentages(nearLimitPercent: Int?, limitPercent: Int?): BudgetAlertThresholds? {
            if (nearLimitPercent == null || limitPercent == null ||
                !valid(nearLimitPercent, limitPercent)
            ) return null
            return BudgetAlertThresholds(nearLimitPercent, limitPercent)
        }

        private fun valid(nearLimitPercent: Int, limitPercent: Int): Boolean =
            limitPercent in 2..100 && nearLimitPercent in 1 until limitPercent
    }
}

data class BudgetProgress(
    val limit: BudgetLimit,
    val spent: Double,
    val fraction: Float,
    val status: BudgetStatus,
    val alertLevel: BudgetAlertLevel? = null,
)

fun calculateBudgetProgress(
    month: YearMonth,
    limits: List<BudgetLimit>,
    expenses: List<Expense>,
    thresholds: BudgetAlertThresholds = BudgetAlertThresholds(),
): List<BudgetProgress> {
    val spending = expenses.asSequence()
        .filter { YearMonth.from(it.date) == month && it.amount.isFinite() }
        .groupingBy { it.category.id.uppercase(Locale.ROOT) }
        .fold(BigDecimal.ZERO) { total, expense -> total + BigDecimal.valueOf(expense.amount) }
    val total = spending.values.fold(BigDecimal.ZERO, BigDecimal::add)
    val warningFraction = BigDecimal.valueOf(thresholds.nearLimitPercent.toLong(), 2)
    val alertFraction = BigDecimal.valueOf(thresholds.limitPercent.toLong(), 2)

    return limits.filter { it.amount.isFinite() && it.amount > 0 }.map { limit ->
        val spent = limit.categoryId?.let { spending[it.uppercase(Locale.ROOT)] ?: BigDecimal.ZERO }
            ?: total
        val limitAmount = BigDecimal.valueOf(limit.amount)
        val nearLimit = spent >= limitAmount * warningFraction
        val status = when {
            spent > limitAmount -> BudgetStatus.OVER_BUDGET
            spent.compareTo(limitAmount) == 0 -> BudgetStatus.LIMIT_REACHED
            nearLimit -> BudgetStatus.NEAR_LIMIT
            else -> BudgetStatus.ON_TRACK
        }
        val alertLevel = when {
            spent >= limitAmount * alertFraction -> BudgetAlertLevel.LIMIT
            nearLimit -> BudgetAlertLevel.NEAR_LIMIT
            else -> null
        }
        BudgetProgress(limit, spent.toDouble(), (spent.toDouble() / limit.amount).toFloat(), status, alertLevel)
    }
}
