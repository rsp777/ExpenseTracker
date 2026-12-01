package com.tracker.expensetracker.domain.repository

import com.tracker.expensetracker.domain.model.AnalyticsDates
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.SpendingAnalytics
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

interface ExpenseRepository {
    fun getAllExpenses(): Flow<List<Expense>>
    fun getExpensesByDateRange(startDate: LocalDate, endDate: LocalDate): Flow<List<Expense>>
    fun getExpensesByCategory(category: ExpenseCategory): Flow<List<Expense>>
    fun observeSpendingAnalytics(dates: AnalyticsDates): Flow<SpendingAnalytics>
    suspend fun getExpenseById(id: Long): Expense?
    suspend fun insertExpense(expense: Expense): Long
    suspend fun updateExpense(expense: Expense)
    suspend fun deleteExpense(expense: Expense)
    suspend fun deleteExpenseById(id: Long)

    fun getAllCategories(): Flow<List<ExpenseCategory>>
    suspend fun insertCategory(category: ExpenseCategory): Boolean
    suspend fun updateCategory(category: ExpenseCategory): Boolean
    suspend fun setCategoryArchived(category: ExpenseCategory, archived: Boolean): Boolean
    suspend fun deleteCategory(category: ExpenseCategory)
}
