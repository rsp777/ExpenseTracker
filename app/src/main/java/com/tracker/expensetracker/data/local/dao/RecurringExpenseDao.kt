package com.tracker.expensetracker.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringOccurrenceEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface RecurringExpenseDao {
    @Query("SELECT * FROM recurring_expenses ORDER BY paused, nextDate, id")
    fun observeSchedules(): Flow<List<RecurringExpenseEntity>>

    @Query("SELECT * FROM recurring_expenses WHERE id = :id")
    suspend fun find(id: Long): RecurringExpenseEntity?

    @Query(
        """
        SELECT * FROM recurring_expenses
        WHERE paused = 0 AND nextDate <= :today
          AND (endDate IS NULL OR nextDate <= endDate)
        ORDER BY nextDate, id
        LIMIT 1
        """
    )
    suspend fun findDue(today: LocalDate): RecurringExpenseEntity?

    @Insert
    suspend fun insert(schedule: RecurringExpenseEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun claimOccurrence(occurrence: RecurringOccurrenceEntity): Long

    @Update
    suspend fun update(schedule: RecurringExpenseEntity)

    @Query("SELECT * FROM recurring_occurrences ORDER BY scheduleId, occurrenceDate")
    suspend fun getOccurrences(): List<RecurringOccurrenceEntity>

    @Query("""
        SELECT scheduleId, MAX(occurrenceDate) AS occurrenceDate FROM (
            SELECT scheduleId, occurrenceDate FROM recurring_occurrences
            WHERE occurrenceDate >= :start AND occurrenceDate < :endExclusive
            UNION ALL
            SELECT id AS scheduleId, lastPostedDate AS occurrenceDate FROM recurring_expenses
            WHERE lastPostedDate >= :start AND lastPostedDate < :endExclusive
        )
        GROUP BY scheduleId
    """)
    fun observeLatestHistoricalPostings(start: LocalDate, endExclusive: LocalDate): Flow<List<RecurringOccurrenceEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOccurrences(occurrences: List<RecurringOccurrenceEntity>)

    @Query("DELETE FROM recurring_expenses")
    suspend fun clear()

    @Query("DELETE FROM recurring_expenses WHERE id = :id")
    suspend fun delete(id: Long): Int
}
