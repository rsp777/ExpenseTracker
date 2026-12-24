package com.tracker.expensetracker.data.local

import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tracker.expensetracker.data.repository.ExpenseRepositoryImpl
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class LedgerStorageDeviceTest {
    @Test
    fun fullDatabasePreservesExistingLedgerAndAllowsRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        try {
            runBlocking(Dispatchers.IO) {
                val repository = ExpenseRepositoryImpl(database.expenseDao(), database.categoryDao())
                val existing = Expense(
                    title = "Existing synthetic expense",
                    amount = 3.0,
                    category = ExpenseCategory.FOOD,
                    date = LocalDate.of(2026, 12, 24)
                )
                val existingId = repository.insertExpense(existing)
                val retryExpense = existing.copy(title = "Synthetic retry", notes = "x".repeat(256 * 1024))
                val sqlite = database.openHelper.writableDatabase
                val originalLimit = sqlite.query("PRAGMA max_page_count").use { cursor ->
                    check(cursor.moveToFirst())
                    cursor.getLong(0)
                }
                val allocatedPages = sqlite.query("PRAGMA page_count").use { cursor ->
                    check(cursor.moveToFirst())
                    cursor.getLong(0)
                }
                sqlite.query("PRAGMA max_page_count = $allocatedPages").use { cursor ->
                    check(cursor.moveToFirst())
                    assertEquals(allocatedPages, cursor.getLong(0))
                }

                val failure = runCatching { repository.insertExpense(retryExpense) }.exceptionOrNull()
                assertTrue("Expected SQLiteFullException, got $failure", failure is SQLiteFullException)
                assertEquals(listOf(existingId), repository.getAllExpenses().first().map { it.id })

                sqlite.query("PRAGMA max_page_count = $originalLimit").use { cursor ->
                    check(cursor.moveToFirst())
                }
                val retryId = repository.insertExpense(retryExpense)
                assertEquals(listOf(retryId, existingId), repository.getAllExpenses().first().map { it.id })
            }
        } finally {
            database.close()
        }
    }
}
