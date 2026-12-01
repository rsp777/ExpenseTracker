package com.tracker.expensetracker.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import java.time.LocalDate
import java.util.Locale

@Entity(tableName = "expenses", indices = [Index(value = ["date", "analyticsCategoryId"])])
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val amount: Double,
    val category: ExpenseCategory,
    val date: LocalDate,
    val notes: String = "",
    @ColumnInfo(defaultValue = "''")
    val analyticsCategoryId: String = category.id.uppercase(Locale.ROOT)
) {
    fun toDomainModel(): Expense = Expense(
        id = id,
        title = title,
        amount = amount,
        category = category,
        date = date,
        notes = notes
    )

    companion object {
        fun fromDomainModel(expense: Expense): ExpenseEntity = ExpenseEntity(
            id = expense.id,
            title = expense.title,
            amount = expense.amount,
            category = expense.category,
            date = expense.date,
            notes = expense.notes
        )
    }
}
