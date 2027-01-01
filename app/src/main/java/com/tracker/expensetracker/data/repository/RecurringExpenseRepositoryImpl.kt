package com.tracker.expensetracker.data.repository

import androidx.room.withTransaction
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringOccurrenceEntity
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import com.tracker.expensetracker.domain.repository.RecurringExpenseRepository
import kotlinx.coroutines.flow.map
import java.time.LocalDate

class RecurringExpenseRepositoryImpl(private val database: ExpenseDatabase) : RecurringExpenseRepository {
    private val schedules = database.recurringExpenseDao()

    override fun observeSchedules() = schedules.observeSchedules().map { rows -> rows.map { it.toDomain() } }

    override fun observeHistoricalPostings(start: LocalDate, endExclusive: LocalDate) =
        schedules.observeHistoricalPostings(start, endExclusive).map { postings ->
            postings.groupBy({ it.scheduleId }, { it.occurrenceDate }).mapValues { (_, dates) -> dates.toSet() }
        }

    override suspend fun save(id: Long?, details: RecurringExpenseDetails, today: LocalDate): Boolean =
        database.withTransaction {
            require(details.title.isNotBlank() && details.amount.isFinite() && details.amount > 0)
            if (!details.isEndDateValid) return@withTransaction false
            val previous = if (id != null) schedules.find(id) ?: return@withTransaction false else null
            val hasSameDates = previous != null && previous.startDate == details.startDate &&
                previous.cadence == details.cadence.name
            val changesExpiredEndDate = previous?.endDate?.let { endDate ->
                details.endDate != endDate && (today > endDate || previous.nextDate > endDate)
            } == true
            val next = if (previous != null && hasSameDates && !changesExpiredEndDate) {
                previous.nextDate
            } else {
                details.cadence.firstOnOrAfter(details.startDate, afterLatestPost(today, previous?.lastPostedDate))
            }
            val row = RecurringExpenseEntity(
                id = previous?.id ?: 0,
                title = details.title.trim(),
                amount = details.amount,
                category = details.category,
                startDate = details.startDate,
                notes = details.notes.trim(),
                cadence = details.cadence.name,
                nextDate = next,
                lastPostedDate = previous?.lastPostedDate,
                paused = previous?.paused ?: false,
                endDate = details.endDate,
            )
            if (previous == null) schedules.insert(row) else schedules.update(row.copy(backupId = previous.backupId))
            true
        }

    override suspend fun setPaused(id: Long, paused: Boolean, today: LocalDate): Boolean =
        database.withTransaction {
            val row = schedules.find(id) ?: return@withTransaction false
            if (row.paused != paused) {
                val next = if (paused) row.nextDate else RecurrenceCadence.valueOf(row.cadence)
                    .firstOnOrAfter(row.startDate, afterLatestPost(today, row.lastPostedDate))
                schedules.update(row.copy(paused = paused, nextDate = next))
            }
            true
        }

    override suspend fun cancel(id: Long): Boolean = schedules.delete(id) > 0

    override suspend fun postDueExpenses(today: LocalDate): Int {
        var total = 0
        do {
            val batch = database.withTransaction {
                var checked = 0
                var posted = 0
                while (checked < POST_BATCH_SIZE) {
                    val due = schedules.findDue(today) ?: break
                    val lastPosted = due.lastPostedDate
                    val processedThrough = maxOf(due.nextDate, lastPosted ?: due.nextDate)
                    // Older installs only recorded the latest posted date. Keep that boundary on upgrade.
                    if (lastPosted == null || due.nextDate > lastPosted) {
                        val occurrence = RecurringOccurrenceEntity(due.id, due.nextDate)
                        if (schedules.claimOccurrence(occurrence) != -1L) {
                            database.expenseDao().insertExpense(due.toExpense())
                            posted++
                        }
                    }
                    val following = RecurrenceCadence.valueOf(due.cadence)
                        .firstOnOrAfter(due.startDate, processedThrough.plusDays(1))
                    schedules.update(due.copy(nextDate = following, lastPostedDate = processedThrough))
                    checked++
                }
                PostingBatch(checked, posted)
            }
            total += batch.posted
        } while (batch.checked == POST_BATCH_SIZE)
        return total
    }

    private data class PostingBatch(val checked: Int, val posted: Int)

    private fun afterLatestPost(today: LocalDate, lastPostedDate: LocalDate?): LocalDate =
        if (lastPostedDate != null && !lastPostedDate.isBefore(today)) lastPostedDate.plusDays(1) else today

    private companion object {
        const val POST_BATCH_SIZE = 50
    }
}
