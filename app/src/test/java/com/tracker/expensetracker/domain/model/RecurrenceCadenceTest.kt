package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RecurrenceCadenceTest {
    @Test
    fun monthlyCadenceRetainsTheOriginalMonthEndAnchor() {
        val anchor = LocalDate.of(2026, 1, 31)

        assertEquals(LocalDate.of(2026, 2, 28), RecurrenceCadence.MONTHLY.firstOnOrAfter(anchor, anchor.plusDays(1)))
        assertEquals(LocalDate.of(2026, 3, 31), RecurrenceCadence.MONTHLY.firstOnOrAfter(anchor, LocalDate.of(2026, 3, 1)))
        assertEquals(LocalDate.of(2026, 4, 30), RecurrenceCadence.MONTHLY.firstOnOrAfter(anchor, LocalDate.of(2026, 4, 1)))
    }

    @Test
    fun yearlyLeapDayReturnsToFebruary29WhenPossible() {
        val anchor = LocalDate.of(2024, 2, 29)

        assertEquals(LocalDate.of(2025, 2, 28), RecurrenceCadence.YEARLY.firstOnOrAfter(anchor, LocalDate.of(2025, 1, 1)))
        assertEquals(LocalDate.of(2028, 2, 29), RecurrenceCadence.YEARLY.firstOnOrAfter(anchor, LocalDate.of(2028, 1, 1)))
    }

    @Test
    fun dailyAndWeeklyCadencesRespectFutureAndExactDates() {
        val anchor = LocalDate.of(2026, 11, 28)

        assertEquals(anchor, RecurrenceCadence.DAILY.firstOnOrAfter(anchor, anchor.minusDays(1)))
        assertEquals(anchor.plusDays(3), RecurrenceCadence.DAILY.firstOnOrAfter(anchor, anchor.plusDays(3)))
        assertEquals(anchor.plusWeeks(2), RecurrenceCadence.WEEKLY.firstOnOrAfter(anchor, anchor.plusDays(8)))
        assertEquals(anchor.plusWeeks(1), RecurrenceCadence.WEEKLY.firstOnOrAfter(anchor, anchor.plusWeeks(1)))
    }

    @Test
    fun previewsIncludeAClampedOccurrenceOnTheEndDate() {
        val start = LocalDate.of(2028, 1, 31)
        val end = LocalDate.of(2028, 2, 29)
        val monthly = schedule(1, start, cadence = RecurrenceCadence.MONTHLY, endDate = end)

        assertEquals(listOf(start, end), upcomingRecurringExpenses(listOf(monthly), start).map { it.date })
        assertEquals(listOf(end), upcomingRecurringExpenses(listOf(monthly), end).map { it.date })
        assertEquals(emptyList<UpcomingRecurringExpense>(), upcomingRecurringExpenses(listOf(monthly), end.plusDays(1)))

        val yearly = schedule(
            2, end, cadence = RecurrenceCadence.YEARLY, endDate = LocalDate.of(2029, 2, 28),
        )
        assertEquals(
            listOf(end, LocalDate.of(2029, 2, 28)),
            upcomingRecurringExpenses(listOf(yearly), end).map { it.date },
        )
    }

    @Test
    fun previewsStartAtTheNextUnpostedDateAndExcludePausedAndExpiredSchedules() {
        val today = LocalDate.of(2026, 12, 2)
        val postedToday = schedule(1, today).copy(nextDate = today.plusDays(1))
        val active = schedule(2, today, endDate = today.plusDays(1))
        val paused = schedule(3, today, paused = true)
        val expired = schedule(4, today.minusDays(1), endDate = today.minusDays(1))
        val upcoming = upcomingRecurringExpenses(listOf(active, paused, expired, postedToday), today)

        assertEquals(
            listOf(2L, 1L, 2L, 1L, 1L),
            upcoming.map { it.scheduleId },
        )
        assertEquals(
            listOf(today, today.plusDays(1), today.plusDays(1), today.plusDays(2), today.plusDays(3)),
            upcoming.map { it.date },
        )
    }

    private fun schedule(
        id: Long,
        start: LocalDate,
        cadence: RecurrenceCadence = RecurrenceCadence.DAILY,
        endDate: LocalDate? = null,
        paused: Boolean = false,
    ) = RecurringExpense(
        id,
        RecurringExpenseDetails("Test schedule", 12.5, ExpenseCategory.OTHER, start, "", cadence, endDate),
        nextDate = start,
        paused = paused,
    )
}
