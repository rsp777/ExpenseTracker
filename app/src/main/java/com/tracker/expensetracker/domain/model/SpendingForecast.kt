package com.tracker.expensetracker.domain.model

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

internal enum class ForecastMethod {
    LAST_MONTH, MOVING_AVERAGE, WEIGHTED_AVERAGE, EXPONENTIAL_SMOOTHING, LINEAR_TREND;

    fun estimate(history: List<BigDecimal>, monthsAhead: Int): BigDecimal {
        if (history.isEmpty()) return BigDecimal.ZERO
        val recent = history.takeLast(3)
        return when (this) {
            LAST_MONTH -> history.last()
            MOVING_AVERAGE -> recent.reduce(BigDecimal::add).divide(recent.size.decimal(), precision)
            WEIGHTED_AVERAGE -> {
                val weighted = recent.mapIndexed { index, amount -> amount * (index + 1).decimal() }
                weighted.reduce(BigDecimal::add).divide((1..recent.size).sum().decimal(), precision)
            }
            EXPONENTIAL_SMOOTHING -> history.reduce { level, amount ->
                level * BigDecimal("0.6") + amount * BigDecimal("0.4")
            }
            LINEAR_TREND -> {
                if (history.size < 3) return history.last()
                val count = history.size.decimal()
                val indices = history.indices.map { it.decimal() }
                val meanX = indices.reduce(BigDecimal::add).divide(count, precision)
                val meanY = history.reduce(BigDecimal::add).divide(count, precision)
                val covariance = indices.indices.fold(BigDecimal.ZERO) { sum, index ->
                    sum + (indices[index] - meanX) * (history[index] - meanY)
                }
                val variance = indices.fold(BigDecimal.ZERO) { sum, index ->
                    sum + (index - meanX).pow(2)
                }
                val slope = covariance.divide(variance, precision)
                meanY + slope * ((history.lastIndex + monthsAhead).decimal() - meanX)
            }
        }.max(BigDecimal.ZERO)
    }
}

internal data class ForecastCategory(
    val category: ExpenseCategory,
    val history: List<BigDecimal?>,
    val estimates: List<BigDecimal>,
    val scheduled: List<BigDecimal>,
)

internal data class SpendingForecast(
    val firstHistoryMonth: YearMonth,
    val firstForecastMonth: YearMonth,
    val partialHistoryMonth: YearMonth?,
    val completeMonths: Int,
    val categories: List<ForecastCategory>,
) {
    fun historicalTotal(index: Int): BigDecimal? {
        if (index !in (forecastHistoryMonths - completeMonths) until forecastHistoryMonths) return null
        return categories.fold(BigDecimal.ZERO) { sum, category ->
            sum + (category.history[index] ?: BigDecimal.ZERO)
        }
    }

    fun total(horizon: Int): BigDecimal =
        categories.fold(BigDecimal.ZERO) { sum, category ->
            sum + category.estimates.take(horizon).fold(BigDecimal.ZERO, BigDecimal::add)
        }
}

internal const val forecastHistoryMonths = 12
internal val forecastHorizons = listOf(1, 3, 6, 12)

internal fun buildSpendingForecast(
    expenses: List<Expense>,
    schedules: List<RecurringExpense>,
    today: LocalDate,
    method: ForecastMethod,
    historicalPostings: Map<Long, Set<LocalDate>> = emptyMap(),
): SpendingForecast {
    val current = YearMonth.from(today)
    val firstHistory = current.minusMonths(forecastHistoryMonths.toLong())
    val firstForecast = current.plusMonths(1)
    val forecastLength = forecastHorizons.last()
    val forecastStart = firstForecast.atDay(1)
    val forecastEnd = firstForecast.plusMonths(forecastLength.toLong()).atDay(1)
    val past = expenses.filter { it.date < current.atDay(1) && it.amount.isFinite() && it.amount > 0 }
    val firstRecordedDate = past.minOfOrNull { it.date }
    val partialHistoryMonth = firstRecordedDate?.takeIf { it.dayOfMonth != 1 }?.let(YearMonth::from)
    val firstCompleteMonth = partialHistoryMonth?.plusMonths(1) ?: firstRecordedDate?.let(YearMonth::from)
    val historicalMonths = (0 until forecastHistoryMonths).map { firstHistory.plusMonths(it.toLong()) }
    val recentPast = past.filter { expense ->
        val month = YearMonth.from(expense.date)
        firstCompleteMonth != null && month >= maxOf(firstHistory, firstCompleteMonth)
    }.groupBy { it.category.forecastId() }
    val future = schedules.filter { !it.paused && !it.isComplete && it.details.amount.isFinite() && it.details.amount > 0 }
        .groupBy { it.details.category.forecastId() }
    val knownExpenses = expenses.filter { it.date >= forecastStart && it.date < forecastEnd && it.amount.isFinite() && it.amount > 0 }
        .groupBy { it.category.forecastId() }
    val categories = (recentPast.keys + future.keys + knownExpenses.keys).map { id ->
        val records = recentPast[id].orEmpty()
        val planned = future[id].orEmpty()
        val recordedFuture = knownExpenses[id].orEmpty()
        val category = records.maxByOrNull { it.date }?.category
            ?: planned.firstOrNull()?.details?.category ?: recordedFuture.first().category
        val totals = records.groupBy { YearMonth.from(it.date) }.mapValues { (_, entries) ->
            entries.fold(BigDecimal.ZERO) { sum, entry -> sum + BigDecimal.valueOf(entry.amount) }
        }
        val history = historicalMonths.map { month ->
            if (firstCompleteMonth == null || month < firstCompleteMonth) null else totals[month] ?: BigDecimal.ZERO
        }
        val recordsByDate = records.groupBy(Expense::date)
        val upcoming = MutableList(forecastLength) { BigDecimal.ZERO }
        val newSchedules = MutableList(forecastLength) { BigDecimal.ZERO }
        for (entry in recordedFuture) {
            val index = ChronoUnit.MONTHS.between(firstForecast, YearMonth.from(entry.date)).toInt()
            upcoming[index] += BigDecimal.valueOf(entry.amount)
        }
        for (schedule in planned) {
            val details = schedule.details
            // Posting markers survive transaction deletion and schedule edits. Require a ledger match.
            val representedInHistory = historicalPostings[schedule.id].orEmpty().any { date ->
                recordsByDate[date].orEmpty().any { expense ->
                    expense.title == details.title && expense.amount == details.amount && expense.notes == details.notes
                }
            }
            val monthlyCosts = if (representedInHistory) upcoming else newSchedules
            val first = details.cadence.firstOnOrAfter(details.startDate, maxOf(forecastStart, schedule.nextDate))
            generateSequence(first) { details.cadence.firstOnOrAfter(details.startDate, it.plusDays(1)) }
                .takeWhile { it < forecastEnd && (details.endDate == null || it <= details.endDate) }
                .forEach { date ->
                    val index = ChronoUnit.MONTHS.between(firstForecast, YearMonth.from(date)).toInt()
                    monthlyCosts[index] += BigDecimal.valueOf(details.amount)
                }
        }
        val observed = history.filterNotNull()
        val estimates = upcoming.mapIndexed { index, known ->
            (method.estimate(observed, index + 2).max(known) + newSchedules[index]).money()
        }
        val knownCosts = upcoming.zip(newSchedules) { continuing, new -> (continuing + new).money() }
        ForecastCategory(category, history, estimates, knownCosts)
    }.sortedBy { it.category.forecastId() }
    return SpendingForecast(
        firstHistory, firstForecast, partialHistoryMonth,
        historicalMonths.count { firstCompleteMonth != null && it >= firstCompleteMonth },
        categories,
    )
}

private val precision = MathContext.DECIMAL128
private fun ExpenseCategory.forecastId(): String = id.uppercase(Locale.ROOT)
private fun Int.decimal(): BigDecimal = BigDecimal.valueOf(toLong())
internal fun BigDecimal.money(): BigDecimal = setScale(2, RoundingMode.HALF_EVEN)
