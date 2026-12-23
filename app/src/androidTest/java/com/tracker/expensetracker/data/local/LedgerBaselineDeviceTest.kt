package com.tracker.expensetracker.data.local

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.SystemClock
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import java.time.LocalDate
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LedgerBaselineDeviceTest {
    @Test
    fun seedAndMeasureLedger() = runBlocking(Dispatchers.IO) {
        val registry = InstrumentationRegistry.getInstrumentation()
        val rowsArgument = InstrumentationRegistry.getArguments().getString("ledgerRows")
        assumeTrue("The ledger baseline is opt-in.", rowsArgument != null)
        val rows = requireNotNull(rowsArgument?.toIntOrNull())
        require(rows == 10_000 || rows == 50_000) { "Use a ledger size of 10000 or 50000." }

        val context = registry.targetContext
        check(context.packageName == "com.tracker.expensetracker.baseline31qa") {
            "The ledger benchmark replaces expenses only in the disposable baseline app."
        }
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            "Build the minified release APK with gradle/ledger-baseline.init.gradle."
        }

        val database = ExpenseDatabase.getInstance(context)
        val dao = database.expenseDao()
        val repository = (context.applicationContext as ExpenseTrackerApplication)
            .container.expenseRepository
        val today = LocalDate.now()
        val categories = ExpenseCategory.DEFAULT_CATEGORIES
        database.withTransaction {
            dao.clear()
            (0 until rows).chunked(1_000).forEach { batch ->
                dao.insertRestoredExpenses(batch.map { index ->
                    ExpenseEntity(
                        title = "Synthetic expense ${index + 1}",
                        amount = (index % 250 + 1) / 2.0,
                        category = categories[index % categories.size],
                        date = today.minusDays((index % 365).toLong()),
                        notes = "Ledger baseline",
                    )
                })
            }
        }

        val rangeStart = today.minusDays(29)
        val expectedRangeRows = (0 until rows).count { it % 365 < 30 }
        val temporaryExpense = Expense(
            title = "Synthetic save sample",
            amount = 12.34,
            category = categories.first(),
            date = today,
        )
        val saveSamples = mutableListOf<Double>()
        val querySamples = mutableListOf<Double>()

        repeat(105) { iteration ->
            val saveStart = SystemClock.elapsedRealtimeNanos()
            val id = repository.insertExpense(temporaryExpense)
            val saveMs = millisecondsSince(saveStart)
            check(id > 0)
            repository.deleteExpenseById(id)

            val queryStart = SystemClock.elapsedRealtimeNanos()
            val result = repository.getExpensesByDateRange(rangeStart, today).first()
            val queryMs = millisecondsSince(queryStart)
            check(result.size == expectedRangeRows)

            if (iteration >= 5) {
                saveSamples += saveMs
                querySamples += queryMs
            }
        }

        val metrics = Bundle().apply {
            putInt("ledgerRows", rows)
            putInt("rangeRows", expectedRangeRows)
            putInt("samplesPerOperation", saveSamples.size)
            putPercentiles("save", saveSamples)
            putPercentiles("query30Days", querySamples)
        }
        registry.sendStatus(2, metrics)
    }

    private fun millisecondsSince(start: Long): Double =
        (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0

    private fun Bundle.putPercentiles(prefix: String, samples: List<Double>) {
        val sorted = samples.sorted()
        for (percentile in listOf(50, 95, 99)) {
            val index = ceil(sorted.size * percentile / 100.0).toInt() - 1
            putDouble("${prefix}P${percentile}Ms", sorted[index])
        }
    }
}
