package com.tracker.expensetracker.domain.model

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class RecurrenceCadence {
    DAILY, WEEKLY, MONTHLY, YEARLY;

    fun firstOnOrAfter(anchor: LocalDate, date: LocalDate): LocalDate {
        if (!date.isAfter(anchor)) return anchor
        val periods = when (this) {
            DAILY -> ChronoUnit.DAYS.between(anchor, date)
            WEEKLY -> ChronoUnit.WEEKS.between(anchor, date)
            MONTHLY -> ChronoUnit.MONTHS.between(YearMonth.from(anchor), YearMonth.from(date))
            YEARLY -> date.year.toLong() - anchor.year
        }
        val candidate = occurrence(anchor, periods)
        return if (candidate.isBefore(date)) occurrence(anchor, periods + 1) else candidate
    }

    private fun occurrence(anchor: LocalDate, periods: Long): LocalDate = when (this) {
        DAILY -> anchor.plusDays(periods)
        WEEKLY -> anchor.plusWeeks(periods)
        MONTHLY -> anchor.plusMonths(periods)
        YEARLY -> anchor.plusYears(periods)
    }
}

data class RecurringExpenseDetails(
    val title: String,
    val amount: Double,
    val category: ExpenseCategory,
    val startDate: LocalDate,
    val notes: String,
    val cadence: RecurrenceCadence,
    val endDate: LocalDate? = null,
) {
    val isEndDateValid: Boolean get() = endDate == null || endDate >= startDate
}

data class RecurringExpense(
    val id: Long,
    val details: RecurringExpenseDetails,
    val nextDate: LocalDate,
    val paused: Boolean,
) {
    val isComplete: Boolean get() = details.endDate?.let { nextDate > it } == true
}

internal data class UpcomingRecurringExpense(
    val scheduleId: Long,
    val title: String,
    val amount: Double,
    val date: LocalDate,
)

internal fun upcomingRecurringExpenses(
    schedules: List<RecurringExpense>,
    today: LocalDate,
): List<UpcomingRecurringExpense> {
    val previewSize = 5
    return schedules.asSequence()
        .filterNot { it.paused || it.isComplete }
        .flatMap { schedule ->
            val details = schedule.details
            val first = details.cadence.firstOnOrAfter(details.startDate, maxOf(today, schedule.nextDate))
            generateSequence(first) { date ->
                details.cadence.firstOnOrAfter(details.startDate, date.plusDays(1))
            }
                .takeWhile { date -> details.endDate == null || date <= details.endDate }
                .take(previewSize)
                .map { date -> UpcomingRecurringExpense(schedule.id, details.title, details.amount, date) }
        }
        .sortedWith(compareBy(UpcomingRecurringExpense::date, UpcomingRecurringExpense::scheduleId))
        .take(previewSize)
        .toList()
}
