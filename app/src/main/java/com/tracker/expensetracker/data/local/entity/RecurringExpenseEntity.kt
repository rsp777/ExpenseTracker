package com.tracker.expensetracker.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpense
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import java.time.LocalDate
import java.util.UUID

@Entity(
    tableName = "recurring_expenses",
    indices = [Index(value = ["paused", "nextDate"]), Index(value = ["backupId"], unique = true)],
)
data class RecurringExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val amount: Double,
    val category: ExpenseCategory,
    val startDate: LocalDate,
    val notes: String,
    val cadence: String,
    val nextDate: LocalDate,
    val lastPostedDate: LocalDate? = null,
    val paused: Boolean = false,
    val endDate: LocalDate? = null,
    @ColumnInfo(defaultValue = "''") val backupId: String = UUID.randomUUID().toString().replace("-", ""),
) {
    fun toDomain() = RecurringExpense(
        id,
        RecurringExpenseDetails(title, amount, category, startDate, notes, RecurrenceCadence.valueOf(cadence), endDate),
        nextDate,
        paused,
    )

    fun toExpense() = ExpenseEntity(
        title = title,
        amount = amount,
        category = category,
        date = nextDate,
        notes = notes,
    )
}
