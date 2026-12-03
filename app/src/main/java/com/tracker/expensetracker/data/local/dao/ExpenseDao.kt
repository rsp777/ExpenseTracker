package com.tracker.expensetracker.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.domain.model.ExpenseCategory
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

data class ExpenseAmountBucket(
    val date: LocalDate,
    val categoryId: String,
    val category: ExpenseCategory,
    val amount: Double,
    val occurrences: Long,
    val latestId: Long
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY date DESC, id DESC")
    fun getAllExpenses(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE date BETWEEN :startDate AND :endDate ORDER BY date DESC, id DESC")
    fun getExpensesByDateRange(startDate: LocalDate, endDate: LocalDate): Flow<List<ExpenseEntity>>

    // Group equal amounts to preserve decimal sums without SQLite's floating-point SUM.
    @Query(
        """
        SELECT date, analyticsCategoryId AS categoryId, category, amount,
               COUNT(*) AS occurrences, MAX(id) AS latestId
        FROM expenses
        WHERE date BETWEEN :startDate AND :endDate AND amount > 0 AND amount <= :maxFinite
        GROUP BY date, analyticsCategoryId, category, amount
        ORDER BY date ASC
        """
    )
    fun observeAmountBuckets(
        startDate: LocalDate,
        endDate: LocalDate,
        maxFinite: Double
    ): Flow<List<ExpenseAmountBucket>>

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    suspend fun getExpenseById(id: Long): ExpenseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: ExpenseEntity): Long

    @Insert
    suspend fun insertRestoredExpenses(expenses: List<ExpenseEntity>)

    @Update
    suspend fun updateExpense(expense: ExpenseEntity)

    @Delete
    suspend fun deleteExpense(expense: ExpenseEntity)

    @Query("DELETE FROM expenses")
    suspend fun clear()

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteExpenseById(id: Long)
}
