package com.tracker.expensetracker.domain.model

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class AnalyticsRange(val label: String) {
    LAST_WEEK("Last 7 days"),
    LAST_30_DAYS("Last 30 days"),
    THREE_MONTHS("3 months"),
    SIX_MONTHS("6 months"),
    YEAR_TO_DATE("Year to date");

    fun startDate(today: LocalDate): LocalDate = when (this) {
        LAST_WEEK -> today.minusDays(6)
        LAST_30_DAYS -> today.minusDays(29)
        THREE_MONTHS -> today.withDayOfMonth(1).minusMonths(2)
        SIX_MONTHS -> today.withDayOfMonth(1).minusMonths(5)
        YEAR_TO_DATE -> today.withDayOfYear(1)
    }
}

data class SpendingPoint<T>(val period: T, val amount: BigDecimal)

data class CategorySpending(val category: ExpenseCategory, val amount: BigDecimal)

data class SpendingAnalytics(
    val total: BigDecimal,
    val dailyAverage: BigDecimal,
    val days: List<SpendingPoint<LocalDate>>,
    val months: List<SpendingPoint<YearMonth>>,
    val categories: List<CategorySpending>
)

fun calculateSpendingAnalytics(
    expenses: List<Expense>,
    range: AnalyticsRange,
    today: LocalDate
): SpendingAnalytics {
    return calculateSpendingAnalytics(expenses, AnalyticsDates(range.startDate(today), today))
}

data class AnalyticsDates(val start: LocalDate, val end: LocalDate) {
    init {
        require(start <= end)
    }
}

fun calculateSpendingAnalytics(expenses: List<Expense>, dates: AnalyticsDates): SpendingAnalytics {
    val amounts = expenses.asSequence()
        .filter { it.date in dates.start..dates.end && it.amount.isFinite() && it.amount > 0 }
        .map { expense ->
            AnalyticsAmount(
                date = expense.date,
                categoryId = expense.category.id.uppercase(Locale.ROOT),
                category = expense.category,
                total = BigDecimal.valueOf(expense.amount),
                latestId = expense.id
            )
        }.toList()
    return summarizeSpending(dates, amounts)
}

internal data class AnalyticsAmount(
    val date: LocalDate,
    val categoryId: String,
    val category: ExpenseCategory,
    val total: BigDecimal,
    val latestId: Long
)

internal fun summarizeSpending(dates: AnalyticsDates, amounts: List<AnalyticsAmount>): SpendingAnalytics {
    val (start, end) = dates
    val dayCount = ChronoUnit.DAYS.between(start, end).toInt() + 1
    val amountsByDay = amounts.groupingBy { it.date }.fold(BigDecimal.ZERO) { total, amount ->
        total + amount.total
    }
    val days = List(dayCount) { index ->
        val day = start.plusDays(index.toLong())
        SpendingPoint(day, amountsByDay[day] ?: BigDecimal.ZERO)
    }
    val months = days.groupingBy { YearMonth.from(it.period) }
        .fold(BigDecimal.ZERO) { total, day -> total + day.amount }
        .map { (month, amount) -> SpendingPoint(month, amount) }
    val latestByCategory = amounts.groupingBy { it.categoryId }.reduce { _, latest, candidate ->
        if (candidate.date > latest.date || (candidate.date == latest.date && candidate.latestId > latest.latestId)) {
            candidate
        } else {
            latest
        }
    }
    val categories = amounts.groupingBy { it.categoryId }.fold(BigDecimal.ZERO) { total, amount ->
        total + amount.total
    }.map { (categoryId, total) ->
        CategorySpending(latestByCategory.getValue(categoryId).category, total)
        }.sortedWith(compareByDescending<CategorySpending> { it.amount }.thenBy { it.category.displayName })
    val total = amountsByDay.values.fold(BigDecimal.ZERO, BigDecimal::add)
    return SpendingAnalytics(
        total = total,
        dailyAverage = total.divide(BigDecimal.valueOf(dayCount.toLong()), MathContext.DECIMAL128),
        days = days,
        months = months,
        categories = categories
    )
}
