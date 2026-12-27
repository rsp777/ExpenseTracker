package com.tracker.expensetracker.data.backup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.data.backup.DataBackupRepository.RestoreMode
import com.tracker.expensetracker.data.backup.DataBackupRepository.RestoreOutcome
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.local.entity.BudgetEntity
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.data.repository.ExpenseRepositoryImpl
import com.tracker.expensetracker.data.repository.PortableSettingsRepository
import com.tracker.expensetracker.data.repository.RecurringExpenseRepositoryImpl
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import com.tracker.expensetracker.domain.model.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.GeneralSecurityException
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DataBackupDeviceTest {
    private val day = LocalDate.of(2026, 11, 28)
    private val category = ExpenseCategory("TEST", "Test category", 0xFF137355)
    private val archived = CategoryEntity.fromDomainModel(category.copy(isArchived = true))
    private val expense = ExpenseEntity(title = "Synthetic expense", amount = 12.25, date = day, category = category)
    private val schedule = RecurringExpenseDetails(
        "Synthetic schedule", 3.5, category, day, "test schedule", RecurrenceCadence.DAILY, day.plusDays(1),
    )
    private val budget = BudgetEntity("", 250.0)

    @Test
    fun previewsAndMergesAnEncryptedBackupWithoutOverwritingOrDuplicatingData() = runBlocking {
        withRestoreFixture { source, target, document ->
            seedSource(source)
            val existing = expense.copy(title = "Device-local expense")
            target.db.expenseDao().insertExpense(existing)
            target.db.budgetDao().upsert(budget.copy(amount = 100.0))
            source.repository.saveBackup(document.uri, document.password)
            assertFalse(document.file.readText().contains(expense.title))

            val wrongPassphrase = runCatching {
                target.repository.prepareRestore(document.uri, "Incorrect passphrase".toCharArray())
            }.exceptionOrNull()
            assertTrue(wrongPassphrase is GeneralSecurityException)

            val prepared = target.repository.prepareRestore(document.uri, document.password)
            assertEquals(2, prepared.preview.formatVersion)
            assertEquals(RestorePreviewCounts(2, 2), prepared.preview.expenses)
            assertEquals(RestorePreviewCounts(1, 1), prepared.preview.categories)
            assertEquals(RestorePreviewCounts(1, 0, 1), prepared.preview.budgets)
            assertEquals(RestorePreviewCounts(1, 1), prepared.preview.schedules)
            assertTrue(prepared.preview.changesPreferences)
            assertEquals(listOf(existing.title), target.db.expenseDao().getAllExpenses().first().map { it.title })
            assertEquals(AppCurrency.USD, target.settings.read().currency())
            assertTrue(target.db.recurringExpenseDao().observeSchedules().first().isEmpty())

            val result = target.repository.restoreBackup(prepared, RestoreMode.MERGE) as RestoreOutcome.Applied
            assertEquals(DataBackupRepository.RestoreResult(2, 1, 0, 1), result.result)
            assertEquals(setOf(existing.title, expense.title, schedule.title),
                target.db.expenseDao().getAllExpenses().first().map { it.title }.toSet())
            assertEquals(archived, target.db.categoryDao().getCategoryById(category.id))
            assertEquals(listOf(budget.copy(amount = 100.0)), target.db.budgetDao().observeLimits().first())
            assertEquals(source.settings.read(), target.settings.read())
            assertEquals(AppCurrency.INR, withTimeout(5_000) { target.settings.currency.first { it == AppCurrency.INR } })
            val restoredSchedule = target.db.recurringExpenseDao().observeSchedules().first().single()
            assertEquals(source.db.recurringExpenseDao().observeSchedules().first().single().backupId, restoredSchedule.backupId)
            assertEquals(listOf(day), target.db.recurringExpenseDao().getOccurrences().map { it.occurrenceDate })
            assertEquals(0, RecurringExpenseRepositoryImpl(target.db).postDueExpenses(day))

            val repeated = target.repository.prepareRestore(document.uri, document.password)
            assertEquals(2, repeated.preview.expenses.alreadyPresent)
            assertEquals(1, repeated.preview.schedules.alreadyPresent)
            assertFalse(repeated.preview.changesPreferences)
            val idempotent = target.repository.restoreBackup(repeated, RestoreMode.MERGE) as RestoreOutcome.Applied
            assertEquals(DataBackupRepository.RestoreResult(0, 0, 0), idempotent.result)
            assertEquals(1, target.db.recurringExpenseDao().observeSchedules().first().size)
        }
    }

    @Test
    fun requiresFreshReviewBeforeReplacingAllRecordsAndPortableSettings() = runBlocking {
        withRestoreFixture { source, target, document ->
            seedSource(source)
            seedLocal(target)
            source.repository.saveBackup(document.uri, document.password)
            val firstReview = target.repository.prepareRestore(document.uri, document.password)
            assertEquals(1, firstReview.preview.currentRecords.expenses)
            assertEquals(2, firstReview.preview.replacementRecords?.expenses)
            target.db.expenseDao().insertExpense(expense.copy(title = "Added while reviewing"))

            val stale = target.repository.restoreBackup(firstReview, RestoreMode.REPLACE) as RestoreOutcome.ReviewAgain
            assertEquals(2, stale.prepared.preview.currentRecords.expenses)
            assertEquals(2, target.db.expenseDao().getAllExpenses().first().size)
            assertEquals(AppCurrency.EUR, target.settings.read().currency())

            val applied = target.repository.restoreBackup(stale.prepared, RestoreMode.REPLACE) as RestoreOutcome.Applied
            assertTrue(applied.result.replaced)
            assertEquals(setOf(expense.title, schedule.title), target.db.expenseDao().getAllExpenses().first().map { it.title }.toSet())
            assertEquals(listOf(budget), target.db.budgetDao().observeLimits().first())
            assertEquals(schedule.title, target.db.recurringExpenseDao().observeSchedules().first().single().title)
            assertEquals(listOf(day), target.db.recurringExpenseDao().getOccurrences().map { it.occurrenceDate })
            assertEquals(source.settings.read(), target.settings.read())
        }
    }

    @Test
    fun rollsBackAllTablesAndSettingsAfterAnInterruptedOrFailedReplacement() = runBlocking {
        withRestoreFixture { source, target, document ->
            seedSource(source)
            seedLocal(target)
            source.repository.saveBackup(document.uri, document.password)
            val before = target.repository.prepareRestore(document.uri, document.password)
            val sqlite = target.db.openHelper.writableDatabase
            sqlite.execSQL(
                """
                CREATE TRIGGER reject_settings BEFORE UPDATE ON portable_settings
                BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END
                """.trimIndent()
            )
            val failure = runCatching { target.repository.restoreBackup(before, RestoreMode.REPLACE) }.exceptionOrNull()
            assertTrue(failure is SQLiteException)
            assertEquals(before.baseline, target.repository.prepareRestore(document.uri, document.password).baseline)

            sqlite.execSQL("DROP TRIGGER reject_settings")
            val interrupted = runCatching {
                target.db.withTransaction {
                    val result = target.repository.restoreBackup(before, RestoreMode.REPLACE)
                    assertTrue(result is RestoreOutcome.Applied)
                    throw CancellationException("Synthetic interruption before commit")
                }
            }.exceptionOrNull()
            assertTrue(interrupted is CancellationException)
            assertEquals(before.baseline, target.repository.prepareRestore(document.uri, document.password).baseline)
            assertTrue(target.repository.restoreBackup(before, RestoreMode.REPLACE) is RestoreOutcome.Applied)
        }
    }

    @Test
    fun authenticVersionOneFileMergesAndPreservesSchedulesAndThresholds() = runBlocking {
        withRestoreFixture { _, target, document ->
            seedLocal(target)
            val baseline = target.settings.read()
            val scheduled = target.db.recurringExpenseDao().observeSchedules().first()
            val snapshot = BackupSnapshot(
                listOf(expense.copy(id = 29)), listOf(archived), listOf(budget),
                BackupPreferences(AppCurrency.INR, CustomAppTheme.EMERALD_FINANCE, ThemeMode.DARK),
                formatVersion = BackupCodec.LEGACY_VERSION,
            )
            document.file.writeBytes(BackupCodec.encode(snapshot, document.password))
            val prepared = target.repository.prepareRestore(document.uri, document.password)
            assertEquals(1, prepared.preview.formatVersion)
            assertEquals(null, prepared.preview.replacementRecords)
            assertTrue(runCatching {
                target.repository.restoreBackup(prepared, RestoreMode.REPLACE)
            }.exceptionOrNull() is UnsupportedBackupVersionException)

            assertTrue(target.repository.restoreBackup(prepared, RestoreMode.MERGE) is RestoreOutcome.Applied)
            assertEquals(scheduled, target.db.recurringExpenseDao().observeSchedules().first())
            assertEquals(baseline.thresholds(), target.settings.read().thresholds())
            assertEquals(AppCurrency.INR, target.settings.read().currency())
        }
    }

    @Test
    fun rejectsUnsupportedVersionsAndAuthenticatedInvalidPayloads() {
        val password = "Test Backup Passphrase".toCharArray()
        val versioned = """{"format":"expense-tracker-backup","version":99}"""
        assertThrows(UnsupportedBackupVersionException::class.java) {
            BackupCodec.decode(versioned.toByteArray(), password)
        }
        val encrypted = BackupEncryption.encrypt("""{"expenses":[]}""".toByteArray(), password)
        val encoder = Base64.getEncoder()
        val document = JSONObject()
            .put("format", "expense-tracker-backup")
            .put("version", 1)
            .put("salt", encoder.encodeToString(encrypted.salt))
            .put("iv", encoder.encodeToString(encrypted.iv))
            .put("ciphertext", encoder.encodeToString(encrypted.ciphertext))
        assertThrows(InvalidBackupException::class.java) {
            BackupCodec.decode(document.toString().toByteArray(), password)
        }
    }

    @Test
    fun rejectsExcessivelyNestedDocumentsBeforeParsingPayloads() {
        val nested = "{\"unused\":" + "[".repeat(1000) + "0" + "]".repeat(1000) + "}"
        assertThrows(InvalidBackupException::class.java) {
            BackupCodec.decode(nested.toByteArray(), "Test Backup Passphrase".toCharArray())
        }
    }


    private suspend fun seedSource(source: Fixture) {
        source.db.categoryDao().insertCategory(archived)
        source.db.expenseDao().insertExpense(expense)
        source.db.budgetDao().upsert(budget)
        val schedules = RecurringExpenseRepositoryImpl(source.db)
        assertTrue(schedules.save(null, schedule, day))
        assertEquals(1, schedules.postDueExpenses(day))
        source.settings.update {
            it.copy(currencyCode = AppCurrency.INR.code, themeId = CustomAppTheme.EMERALD_FINANCE.id,
                themeModeName = ThemeMode.DARK.name, nearLimitPercent = 55, limitPercent = 90)
        }
    }

    private suspend fun seedLocal(target: Fixture) {
        target.db.expenseDao().insertExpense(expense.copy(title = "Local expense"))
        target.db.categoryDao().insertCategory(CategoryEntity("LOCAL", "Local category", 0xFF112233))
        target.db.budgetDao().upsert(BudgetEntity("LOCAL", 40.0))
        val schedules = RecurringExpenseRepositoryImpl(target.db)
        assertTrue(schedules.save(null, schedule.copy(title = "Local schedule", category = ExpenseCategory.FOOD), day))
        target.settings.update {
            it.copy(currencyCode = AppCurrency.EUR.code, nearLimitPercent = 60, limitPercent = 95)
        }
        assertEquals(BudgetAlertThresholds(60, 95), target.settings.read().thresholds())
    }

    private suspend fun withRestoreFixture(block: suspend (Fixture, Fixture, Document) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "expense_exports").apply { mkdirs() }
        val file = File.createTempFile("backup-device-test-", ".json", directory)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.expense-exports", file)
        val password = "Test Backup Passphrase".toCharArray()
        val scope = CoroutineScope(Dispatchers.Default)
        val prefix = UUID.randomUUID().toString()
        val source = fixture(context, "$prefix-source", scope)
        val target = fixture(context, "$prefix-target", scope)
        try {
            block(source, target, Document(file, uri, password))
        } finally {
            withContext(NonCancellable) { scope.coroutineContext.job.cancelAndJoin() }
            source.db.close()
            target.db.close()
            file.delete()
            context.deleteSharedPreferences("$prefix-source")
            context.deleteSharedPreferences("$prefix-target")
            password.fill('\u0000')
        }
    }

    private fun fixture(context: Context, name: String, scope: CoroutineScope): Fixture {
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(ignored: String?, mode: Int): SharedPreferences =
                context.getSharedPreferences(name, mode)
        }
        val database = Room.inMemoryDatabaseBuilder(context, ExpenseDatabase::class.java).build()
        val settings = PortableSettingsRepository(isolated, database, scope)
        return Fixture(
            database,
            settings,
            DataBackupRepository(
                context, database, ExpenseRepositoryImpl(database.expenseDao(), database.categoryDao()), settings, {},
            ),
        )
    }

    private class Fixture(val db: ExpenseDatabase, val settings: PortableSettingsRepository, val repository: DataBackupRepository)
    private class Document(val file: File, val uri: Uri, val password: CharArray)
}
