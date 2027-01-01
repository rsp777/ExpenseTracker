package com.tracker.expensetracker.data.repository

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.local.entity.BudgetEntity
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringOccurrenceEntity
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RecurringExpenseDeviceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val firstDate = LocalDate.of(2026, 1, 31)
    private val template = RecurringExpenseDetails(
        "Synthetic subscription",
        12.50,
        ExpenseCategory.ENTERTAINMENT,
        firstDate,
        "Test only",
        RecurrenceCadence.MONTHLY,
    )

    @Test
    fun concurrentChecksPostEachDueOccurrenceOnceAndAdvanceTheSchedule() = runBlocking {
        withDatabase { db, repository ->
            assertTrue(repository.save(null, template, firstDate))
            val today = LocalDate.of(2026, 3, 31)
            val counts = coroutineScope {
                List(2) { async(Dispatchers.Default) { repository.postDueExpenses(today) } }.awaitAll()
            }

            assertEquals(3, counts.sum())
            assertEquals(0, repository.postDueExpenses(today))
            assertEquals(
                listOf(today, LocalDate.of(2026, 2, 28), firstDate),
                db.expenseDao().getAllExpenses().first().map { it.date },
            )
            assertEquals(LocalDate.of(2026, 4, 30), repository.observeSchedules().first().single().nextDate)
        }
    }

    @Test
    fun forecastPostingHistoryReturnsTheOccurrencesInsideTheRequestedWindow() = runBlocking {
        withDatabase { _, repository ->
            assertTrue(repository.save(null, template, firstDate))
            val march = LocalDate.of(2026, 3, 31)
            assertEquals(3, repository.postDueExpenses(march))
            val id = repository.observeSchedules().first().single().id

            val history = repository.observeHistoricalPostings(firstDate, march.withDayOfMonth(1)).first()
            assertEquals(mapOf(id to setOf(firstDate, LocalDate.of(2026, 2, 28))), history)
            assertTrue(repository.observeHistoricalPostings(march.plusDays(1), march.plusMonths(1)).first().isEmpty())
        }
    }

    @Test
    fun pauseResumeEditAndCancelManageFutureEntries() = runBlocking {
        withDatabase { db, repository ->
            val daily = template.copy(cadence = RecurrenceCadence.DAILY)
            assertTrue(repository.save(null, daily, firstDate))
            assertEquals(1, repository.postDueExpenses(firstDate))
            val id = repository.observeSchedules().first().single().id

            assertTrue(repository.setPaused(id, true, firstDate))
            val resumedOn = firstDate.plusDays(4)
            assertEquals(0, repository.postDueExpenses(resumedOn))
            assertTrue(repository.setPaused(id, false, resumedOn))
            assertEquals(1, repository.postDueExpenses(resumedOn))

            val edited = daily.copy(title = "Edited schedule", amount = 19.0)
            assertTrue(repository.save(id, edited, resumedOn))
            assertEquals(0, repository.postDueExpenses(resumedOn))
            assertEquals(1, repository.postDueExpenses(resumedOn.plusDays(1)))
            assertTrue(repository.cancel(id))
            assertEquals(0, repository.postDueExpenses(resumedOn.plusWeeks(1)))

            val history = db.expenseDao().getAllExpenses().first()
            assertEquals(listOf(resumedOn.plusDays(1), resumedOn, firstDate), history.map { it.date })
            assertEquals("Edited schedule", history.first().title)
            assertEquals(19.0, history.first().amount, 0.0)
        }
    }

    @Test
    fun catchUpStopsAtTheInclusiveEndAndAnExtensionSkipsTheInactiveGap() = runBlocking {
        withDatabase { db, repository ->
            val daily = template.copy(cadence = RecurrenceCadence.DAILY, endDate = firstDate.plusDays(2))
            assertFalse(repository.save(null, daily.copy(endDate = firstDate.minusDays(1)), firstDate))
            assertTrue(repository.observeSchedules().first().isEmpty())
            assertTrue(repository.save(null, daily, firstDate))

            val checkDate = firstDate.plusWeeks(1)
            assertEquals(3, repository.postDueExpenses(checkDate))
            assertEquals(0, repository.postDueExpenses(checkDate))
            val completed = repository.observeSchedules().first().single()
            assertTrue(completed.isComplete)

            assertTrue(repository.save(completed.id, daily.copy(endDate = null), checkDate))
            assertEquals(checkDate, repository.observeSchedules().first().single().nextDate)
            assertEquals(1, repository.postDueExpenses(checkDate))
            assertEquals(
                listOf(checkDate, firstDate.plusDays(2), firstDate.plusDays(1), firstDate),
                db.expenseDao().getAllExpenses().first().map { it.date },
            )
        }
    }

    @Test
    fun extendingAnExpiredScheduleBeforeCatchUpResumesFromToday() = runBlocking {
        withDatabase { db, repository ->
            val daily = template.copy(cadence = RecurrenceCadence.DAILY, endDate = firstDate.plusDays(1))
            assertTrue(repository.save(null, daily, firstDate))
            assertEquals(1, repository.postDueExpenses(firstDate))
            val existing = repository.observeSchedules().first().single()
            val today = firstDate.plusWeeks(1)

            assertTrue(repository.save(existing.id, daily.copy(endDate = today), today))
            assertEquals(1, repository.postDueExpenses(today))
            assertEquals(listOf(today, firstDate), db.expenseDao().getAllExpenses().first().map { it.date })
        }
    }

    @Test
    fun shorteningOrPausingAcrossTheEndDatePreventsFuturePosting() = runBlocking {
        withDatabase { db, repository ->
            val daily = template.copy(cadence = RecurrenceCadence.DAILY, endDate = firstDate.plusWeeks(1))
            assertTrue(repository.save(null, daily, firstDate))
            assertEquals(1, repository.postDueExpenses(firstDate))
            val id = repository.observeSchedules().first().single().id
            val tomorrow = firstDate.plusDays(1)

            assertFalse(repository.save(id, daily.copy(endDate = firstDate.minusDays(1)), tomorrow))
            assertEquals(daily.endDate, repository.observeSchedules().first().single().details.endDate)
            assertTrue(repository.save(id, daily.copy(endDate = tomorrow), tomorrow))
            assertTrue(repository.setPaused(id, true, tomorrow))
            assertEquals(0, repository.postDueExpenses(tomorrow))
            assertTrue(repository.setPaused(id, false, tomorrow.plusDays(1)))
            assertEquals(0, repository.postDueExpenses(tomorrow.plusDays(1)))
            assertTrue(repository.observeSchedules().first().single().isComplete)
            assertEquals(listOf(firstDate), db.expenseDao().getAllExpenses().first().map { it.date })
        }
    }

    @Test
    fun version4UpgradePreservesExistingTransactionsCategoriesAndBudgets() = runBlocking {
        val name = "recurring-migration-${UUID.randomUUID()}"
        val opening = Room.databaseBuilder(context, ExpenseDatabase::class.java, name).build()
        val category = CategoryEntity("QA_TEST", "Synthetic custom category", 0xFF147287)
        val expense = ExpenseEntity(title = "Existing expense", amount = 42.0, category = category.toDomainModel(), date = firstDate)
        try {
            try {
                opening.expenseDao().insertExpense(expense)
                opening.categoryDao().insertCategory(category)
                opening.budgetDao().upsert(BudgetEntity("QA_TEST", 100.0))
                val legacySchema = opening.openHelper.writableDatabase
                legacySchema.execSQL("DROP TABLE portable_settings")
                legacySchema.execSQL("DROP TABLE recurring_occurrences")
                legacySchema.execSQL("DROP TABLE recurring_expenses")
                legacySchema.execSQL("ALTER TABLE expenses RENAME TO current_expenses")
                legacySchema.execSQL(
                    """
                    CREATE TABLE expenses (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        amount REAL NOT NULL,
                        category TEXT NOT NULL,
                        date INTEGER NOT NULL,
                        notes TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                legacySchema.execSQL(
                    "INSERT INTO expenses SELECT id, title, amount, category, date, notes FROM current_expenses"
                )
                legacySchema.execSQL("DROP TABLE current_expenses")
                legacySchema.version = 4
            } finally {
                opening.close()
            }
            val migrated = Room.databaseBuilder(context, ExpenseDatabase::class.java, name)
                .addMigrations(
                    ExpenseDatabase.MIGRATION_4_5,
                    ExpenseDatabase.MIGRATION_5_6,
                    ExpenseDatabase.MIGRATION_6_7,
                    ExpenseDatabase.MIGRATION_7_8,
                    ExpenseDatabase.MIGRATION_8_9,
                )
                .build()
            try {
                assertEquals(listOf(expense.copy(id = 1)), migrated.expenseDao().getAllExpenses().first())
                assertEquals(category, migrated.categoryDao().getCategoryById("QA_TEST"))
                assertEquals(listOf(BudgetEntity("QA_TEST", 100.0)), migrated.budgetDao().observeLimits().first())
                val repository = RecurringExpenseRepositoryImpl(migrated)
                assertTrue(repository.observeSchedules().first().isEmpty())
                assertTrue(repository.save(null, template, firstDate))
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun version6UpgradePreservesScheduleWithNoEndDate() = runBlocking {
        val name = "recurring-end-date-migration-${UUID.randomUUID()}"
        val existing = RecurringExpenseEntity(
            id = 22,
            title = template.title,
            amount = template.amount,
            category = template.category,
            startDate = firstDate,
            notes = template.notes,
            cadence = template.cadence.name,
            nextDate = LocalDate.of(2026, 2, 28),
            lastPostedDate = firstDate,
            paused = true,
        )
        try {
            val opening = Room.databaseBuilder(context, ExpenseDatabase::class.java, name).build()
            try {
                opening.recurringExpenseDao().insert(existing)
                val legacy = opening.openHelper.writableDatabase
                legacy.execSQL("DROP TABLE portable_settings")
                legacy.execSQL("DROP TABLE recurring_occurrences")
                legacy.execSQL("ALTER TABLE recurring_expenses RENAME TO current_recurring")
                legacy.execSQL("DROP INDEX index_recurring_expenses_paused_nextDate")
                ExpenseDatabase.MIGRATION_4_5.migrate(legacy)
                legacy.execSQL(
                    """
                    INSERT INTO recurring_expenses
                    SELECT id, title, amount, category, startDate, notes, cadence, nextDate, lastPostedDate, paused
                    FROM current_recurring
                    """.trimIndent()
                )
                legacy.execSQL("DROP TABLE current_recurring")
                legacy.version = 6
            } finally {
                opening.close()
            }
            val migrated = Room.databaseBuilder(context, ExpenseDatabase::class.java, name)
                .addMigrations(ExpenseDatabase.MIGRATION_6_7, ExpenseDatabase.MIGRATION_7_8, ExpenseDatabase.MIGRATION_8_9)
                .build()
            try {
                val restored = checkNotNull(migrated.recurringExpenseDao().find(existing.id))
                assertEquals(existing.copy(backupId = restored.backupId), restored)
                assertTrue(restored.backupId.matches(Regex("[0-9a-f]{32}")))
                val repository = RecurringExpenseRepositoryImpl(migrated)
                assertTrue(repository.setPaused(existing.id, false, existing.nextDate))
                assertEquals(1, repository.postDueExpenses(existing.nextDate))
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun staleOccurrenceAfterRestartAndEditDoesNotDuplicateAcrossTheYearBoundary() = runBlocking {
        val name = "recurring-restart-${UUID.randomUUID()}"
        val december = LocalDate.of(2026, 12, 31)
        val january = december.plusDays(1)
        val daily = template.copy(startDate = december, cadence = RecurrenceCadence.DAILY)
        try {
            val original = Room.databaseBuilder(context, ExpenseDatabase::class.java, name).build()
            val id = try {
                val repository = RecurringExpenseRepositoryImpl(original)
                assertTrue(repository.save(null, daily, december))
                assertEquals(1, repository.postDueExpenses(december))
                repository.observeSchedules().first().single().id
            } finally {
                original.close()
            }

            val reopened = Room.databaseBuilder(context, ExpenseDatabase::class.java, name).build()
            try {
                val repository = RecurringExpenseRepositoryImpl(reopened)
                val dao = reopened.recurringExpenseDao()
                assertTrue(repository.save(id, daily.copy(title = "Edited after restart"), january))
                val schedule = checkNotNull(dao.find(id))
                assertEquals(january, schedule.nextDate)
                dao.update(schedule.copy(nextDate = december, lastPostedDate = null))

                assertEquals(1, repository.postDueExpenses(january))
                assertEquals(0, repository.postDueExpenses(december))
                assertEquals(0, repository.postDueExpenses(january))
                val entries = reopened.expenseDao().getAllExpenses().first()
                assertEquals(listOf(january, december), entries.map { it.date })
                assertEquals(listOf("Edited after restart", daily.title), entries.map { it.title })

                assertTrue(repository.cancel(id))
                assertEquals(0, repository.postDueExpenses(january.plusDays(1)))
                assertEquals(entries, reopened.expenseDao().getAllExpenses().first())
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun failedExpenseInsertRollsBackTheClaimAndCanBeRetried() = runBlocking {
        withDatabase { db, repository ->
            assertTrue(repository.save(null, template, firstDate))
            val sqlite = db.openHelper.writableDatabase
            sqlite.execSQL(
                """
                CREATE TRIGGER reject_test_expense BEFORE INSERT ON expenses
                BEGIN SELECT RAISE(ABORT, 'Synthetic insert failure'); END
                """.trimIndent()
            )

            val failure = runCatching { repository.postDueExpenses(firstDate) }.exceptionOrNull()
            assertTrue(failure is SQLiteException)
            assertTrue(db.expenseDao().getAllExpenses().first().isEmpty())
            assertEquals(firstDate, repository.observeSchedules().first().single().nextDate)

            sqlite.execSQL("DROP TRIGGER reject_test_expense")
            assertEquals(1, repository.postDueExpenses(firstDate))
            assertEquals(0, repository.postDueExpenses(firstDate))
            assertEquals(firstDate, db.expenseDao().getAllExpenses().first().single().date)
        }
    }

    @Test
    fun version7UpgradeSeedsTheLatestPostedDateWithoutRecreatingAnExpense() = runBlocking {
        val name = "recurring-occurrence-migration-${UUID.randomUUID()}"
        try {
            val opening = Room.databaseBuilder(context, ExpenseDatabase::class.java, name).build()
            val schedule = try {
                val repository = RecurringExpenseRepositoryImpl(opening)
                assertTrue(repository.save(null, template, firstDate))
                assertEquals(1, repository.postDueExpenses(firstDate))
                val original = repository.observeSchedules().first().single()
                val sqlite = opening.openHelper.writableDatabase
                sqlite.execSQL("DROP TABLE portable_settings")
                sqlite.execSQL("DROP TABLE recurring_occurrences")
                sqlite.removeBackupIdentity()
                sqlite.version = 7
                original
            } finally {
                opening.close()
            }

            val migrated = Room.databaseBuilder(context, ExpenseDatabase::class.java, name)
                .addMigrations(ExpenseDatabase.MIGRATION_7_8, ExpenseDatabase.MIGRATION_8_9)
                .build()
            try {
                val repository = RecurringExpenseRepositoryImpl(migrated)
                assertEquals(schedule, repository.observeSchedules().first().single())
                val backupId = checkNotNull(migrated.recurringExpenseDao().find(schedule.id)).backupId
                assertTrue(backupId.matches(Regex("[0-9a-f]{32}")))
                assertTrue(repository.save(schedule.id, template.copy(title = "Edited schedule"), firstDate))
                assertEquals(backupId, migrated.recurringExpenseDao().find(schedule.id)?.backupId)
                assertEquals(-1L, migrated.recurringExpenseDao().claimOccurrence(
                    RecurringOccurrenceEntity(schedule.id, firstDate),
                ))
                assertEquals(0, repository.postDueExpenses(firstDate))
                assertEquals(firstDate, migrated.expenseDao().getAllExpenses().first().single().date)
                assertEquals(1, repository.postDueExpenses(schedule.nextDate))
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    private fun SupportSQLiteDatabase.removeBackupIdentity() {
        execSQL("ALTER TABLE recurring_expenses RENAME TO current_recurring")
        execSQL("DROP INDEX index_recurring_expenses_paused_nextDate")
        ExpenseDatabase.MIGRATION_4_5.migrate(this)
        ExpenseDatabase.MIGRATION_6_7.migrate(this)
        execSQL(
            """
            INSERT INTO recurring_expenses
            SELECT id, title, amount, category, startDate, notes, cadence, nextDate, lastPostedDate, paused, endDate
            FROM current_recurring
            """.trimIndent()
        )
        execSQL("DROP TABLE current_recurring")
    }

    private suspend fun withDatabase(
        block: suspend (ExpenseDatabase, RecurringExpenseRepositoryImpl) -> Unit,
    ) {
        val database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        try {
            block(database, RecurringExpenseRepositoryImpl(database))
        } finally {
            database.close()
        }
    }
}
