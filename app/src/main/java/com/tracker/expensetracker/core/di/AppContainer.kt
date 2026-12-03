package com.tracker.expensetracker.core.di

import android.content.Context
import com.tracker.expensetracker.data.backup.DataBackupRepository
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.repository.BudgetAlertPreferences
import com.tracker.expensetracker.data.repository.BudgetRepositoryImpl
import com.tracker.expensetracker.data.repository.ExpenseRepositoryImpl
import com.tracker.expensetracker.data.repository.RecurringExpenseRepositoryImpl
import com.tracker.expensetracker.data.repository.PortableSettingsRepository
import com.tracker.expensetracker.data.repository.UserPreferencesRepositoryImpl
import com.tracker.expensetracker.domain.repository.BudgetRepository
import com.tracker.expensetracker.domain.repository.ExpenseRepository
import com.tracker.expensetracker.domain.repository.RecurringExpenseRepository
import com.tracker.expensetracker.domain.repository.UserPreferencesRepository
import com.tracker.expensetracker.notifications.BudgetAlertWorker
import com.tracker.expensetracker.notifications.RecurringExpenseWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

interface AppContainer {
    val dataBackupRepository: DataBackupRepository
    val budgetRepository: BudgetRepository
    val budgetAlertPreferences: BudgetAlertPreferences
    val expenseRepository: ExpenseRepository
    val recurringExpenseRepository: RecurringExpenseRepository
    val userPreferencesRepository: UserPreferencesRepository
}

class DefaultAppContainer(private val context: Context) : AppContainer {
    private val database: ExpenseDatabase by lazy {
        ExpenseDatabase.getInstance(context)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val portableSettings by lazy { PortableSettingsRepository(context, database, scope) }

    private val scheduleBudgetAlerts = { BudgetAlertWorker.schedule(context) }

    override val budgetRepository: BudgetRepository by lazy {
        BudgetRepositoryImpl(database.budgetDao(), scheduleBudgetAlerts)
    }

    override val budgetAlertPreferences: BudgetAlertPreferences by lazy {
        BudgetAlertPreferences(context, portableSettings)
    }

    override val expenseRepository: ExpenseRepository by lazy {
        ExpenseRepositoryImpl(
            expenseDao = database.expenseDao(),
            categoryDao = database.categoryDao(),
            onExpensesChanged = scheduleBudgetAlerts
        )
    }

    override val recurringExpenseRepository: RecurringExpenseRepository by lazy {
        RecurringExpenseRepositoryImpl(database)
    }

    override val userPreferencesRepository: UserPreferencesRepositoryImpl by lazy {
        UserPreferencesRepositoryImpl(portableSettings)
    }

    override val dataBackupRepository: DataBackupRepository by lazy {
        DataBackupRepository(context, database, expenseRepository, portableSettings) {
            scheduleBudgetAlerts()
            RecurringExpenseWorker.afterScheduleChange(context)
        }
    }
}
