package com.tracker.expensetracker.data.repository

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.domain.model.AnalyticsDates
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.calculateSpendingAnalytics
import com.tracker.expensetracker.ui.AnalyticsScreen
import com.tracker.expensetracker.ui.AnalyticsUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class IndexedAnalyticsDeviceTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val start = LocalDate.of(2026, 1, 1)

    @Test
    fun indexedQueryPreservesDecimalTotalsAndArchivedIdentity() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        try {
            val category = ExpenseCategory.FOOD.copy(
                id = "Café:::Trips",
                displayName = "Archived travel",
                isDefault = false,
                isArchived = true
            )
            val earlier = category.copy(id = "CAFÉ:::TRIPS", displayName = "Before rename", isArchived = false)
            database.categoryDao().insertCategory(CategoryEntity.fromDomainModel(category))
            val expenses = listOf(
                ExpenseEntity(title = "First", amount = 0.1, category = earlier, date = start),
                ExpenseEntity(title = "Second", amount = 0.1, category = earlier, date = start),
                ExpenseEntity(title = "Third", amount = 0.2, category = category, date = start.plusDays(2)),
                ExpenseEntity(title = "Outside", amount = 100.0, category = category, date = start.minusDays(1)),
                ExpenseEntity(title = "Invalid", amount = Double.POSITIVE_INFINITY, category = category, date = start)
            )
            database.expenseDao().insertRestoredExpenses(expenses)
            val repository = ExpenseRepositoryImpl(database.expenseDao(), database.categoryDao())
            val dates = AnalyticsDates(start, start.plusDays(2))
            val actual = repository.observeSpendingAnalytics(dates).first()
            assertEquals(0, actual.total.compareTo(BigDecimal("0.4")))
            assertEquals(0, actual.dailyAverage.compareTo(actual.total.divide(BigDecimal("3"), java.math.MathContext.DECIMAL128)))
            assertEquals(0, actual.days[1].amount.signum())
            assertEquals(0, actual.months.single().amount.compareTo(actual.total))
            assertEquals("Archived travel", actual.categories.single().category.displayName)
            assertTrue(actual.categories.single().category.isArchived)
            assertTrue(repository.observeSpendingAnalytics(AnalyticsDates(start.plusDays(3), start.plusDays(3)))
                .first().categories.isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun recordQueryAndFirstDrawForLargeHistories() {
        val requested = mutableStateOf<RenderSample?>(null)
        val lastDrawn = AtomicInteger(-1)
        val drawNanos = AtomicLong()
        compose.setContent {
            MaterialTheme {
                requested.value?.let { sample ->
                    key(sample.id) {
                        AnalyticsScreen(
                            state = sample.state,
                            currency = AppCurrency.INR,
                            onRangeSelected = {},
                            onCustomDatesSelected = {},
                            onViewTransactions = {},
                            modifier = Modifier.fillMaxSize().drawWithContent {
                                drawContent()
                                if (lastDrawn.get() != sample.id) {
                                    drawNanos.set(SystemClock.elapsedRealtimeNanos() - sample.started)
                                    lastDrawn.set(sample.id)
                                }
                            }
                        )
                    }
                }
            }
        }
        var id = 0
        val dates = AnalyticsDates(start.plusDays(15), start.plusDays(104))
        for (size in listOf(10_000, 50_000)) {
            val name = "analytics-benchmark-${UUID.randomUUID()}.db"
            val database = Room.databaseBuilder(context, ExpenseDatabase::class.java, name).build()
            try {
                val fixture = List(size) { index ->
                    ExpenseEntity(
                        title = "Synthetic expense $index",
                        amount = (index % 59 + 1) / 10.0,
                        category = ExpenseCategory.DEFAULT_CATEGORIES[index % 5],
                        date = start.plusDays((index % 180).toLong())
                    )
                }
                runBlocking { database.expenseDao().insertRestoredExpenses(fixture) }
                val expected = calculateSpendingAnalytics(fixture.map { it.toDomainModel() }, dates)
                val repository = ExpenseRepositoryImpl(database.expenseDao(), database.categoryDao())
                val queryTimes = mutableListOf<Long>()
                val frameTimes = mutableListOf<Long>()
                repeat(23) { iteration ->
                    val begin = SystemClock.elapsedRealtimeNanos()
                    val spending = runBlocking { repository.observeSpendingAnalytics(dates).first() }
                    val query = SystemClock.elapsedRealtimeNanos() - begin
                    assertEquals(0, spending.total.compareTo(expected.total))

                    val sampleId = id++
                    compose.runOnUiThread {
                        requested.value = RenderSample(sampleId, AnalyticsUiState(null, dates, spending), SystemClock.elapsedRealtimeNanos())
                    }
                    compose.waitUntil(timeoutMillis = 10_000) { lastDrawn.get() == sampleId }
                    if (iteration >= 3) {
                        queryTimes += query
                        frameTimes += drawNanos.get()
                    }
                }
                val summary = "rows=$size query=${percentiles(queryTimes)} first_draw=${percentiles(frameTimes)}"
                InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                    putString("analytics_latency", summary)
                })
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }
    }

    private fun percentiles(nanos: List<Long>): String {
        val sorted = nanos.sorted()
        fun at(quantile: Double) = sorted[ceil(sorted.size * quantile).toInt() - 1] / 1_000_000.0
        return String.format(Locale.ROOT, "P50 %.2f ms, P95 %.2f ms", at(.5), at(.95))
    }

    private data class RenderSample(val id: Int, val state: AnalyticsUiState, val started: Long)
}
