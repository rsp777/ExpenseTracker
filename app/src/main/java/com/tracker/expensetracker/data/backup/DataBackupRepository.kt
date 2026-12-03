package com.tracker.expensetracker.data.backup

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.tracker.expensetracker.data.local.ExpenseDatabase
import com.tracker.expensetracker.data.local.entity.PortableSettingsEntity
import com.tracker.expensetracker.data.local.entity.RecurringOccurrenceEntity
import com.tracker.expensetracker.data.repository.PortableSettingsRepository
import com.tracker.expensetracker.domain.repository.ExpenseRepository
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit

class DataBackupRepository(
    private val context: Context,
    private val database: ExpenseDatabase,
    private val expenses: ExpenseRepository,
    private val settings: PortableSettingsRepository,
    private val onDataChanged: () -> Unit,
) {
    data class RestoreResult(
        val expenses: Int,
        val categories: Int,
        val budgets: Int,
        val schedules: Int = 0,
        val replaced: Boolean = false,
    )

    internal enum class RestoreMode { MERGE, REPLACE }

    internal sealed interface RestoreOutcome {
        data class Applied(val result: RestoreResult) : RestoreOutcome
        class ReviewAgain(val prepared: PreparedRestore) : RestoreOutcome
    }

    suspend fun saveCsv(destination: Uri) = withContext(Dispatchers.IO) {
        val entries = expenses.getAllExpenses().first().map(ExpenseEntity::fromDomainModel)
        val currency = settings.read().currency()
        writeTo(destination) { output ->
            val writer = output.bufferedWriter()
            writer.writeExpenseCsv(entries, currency)
            writer.flush()
        }
    }

    suspend fun createShareableCsv(): Uri = withContext(Dispatchers.IO) {
        val entries = expenses.getAllExpenses().first().map(ExpenseEntity::fromDomainModel)
        val currency = settings.read().currency()
        createShareableFile("expenses-", ".csv") { file ->
            file.bufferedWriter().use { it.writeExpenseCsv(entries, currency) }
        }
    }

    suspend fun createShareableBackup(password: CharArray): Uri = withContext(Dispatchers.IO) {
        val document = createBackupDocument(password)
        createShareableFile("expense-tracker-backup-", ".json") { it.writeBytes(document) }
    }

    private fun createShareableFile(prefix: String, extension: String, write: (File) -> Unit): Uri {
        val directory = File(context.cacheDir, "expense_exports")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        val expiry = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        directory.listFiles()?.forEach { if (it.isFile && it.lastModified() < expiry) it.delete() }
        val file = File.createTempFile(prefix, extension, directory)
        return try {
            write(file)
            FileProvider.getUriForFile(context, "${context.packageName}.expense-exports", file)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    suspend fun saveBackup(destination: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        val document = createBackupDocument(password)
        writeTo(destination) { it.write(document) }
    }

    private suspend fun createBackupDocument(password: CharArray): ByteArray {
        val snapshot = database.withTransaction { readSnapshot() }
        return BackupCodec.encode(snapshot.withExportCategoryReferences(), password)
    }

    internal suspend fun prepareRestore(source: Uri, password: CharArray): PreparedRestore =
        withContext(Dispatchers.IO) {
            val backup = BackupCodec.decode(readDocument(source), password)
            database.withTransaction { prepareRestore(backup, readSnapshot()) }
        }

    internal suspend fun restoreBackup(prepared: PreparedRestore, mode: RestoreMode): RestoreOutcome =
        withContext(Dispatchers.IO) {
            val backup = prepared.snapshot
            val outcome = database.withTransaction {
                val local = readSnapshot()
                if (local != prepared.baseline) {
                    return@withTransaction RestoreOutcome.ReviewAgain(prepareRestore(backup, local))
                }
                val replacing = mode == RestoreMode.REPLACE
                if (replacing && backup.formatVersion != BackupCodec.VERSION) throw UnsupportedBackupVersionException()
                val plan = if (replacing) replacementPlan(backup) else planRestore(local, backup)
                if (replacing) {
                    database.recurringExpenseDao().clear()
                    database.expenseDao().clear()
                    database.budgetDao().clear()
                    database.categoryDao().clear()
                }
                apply(plan)
                val preferences = backup.settingsForRestore(local)
                database.portableSettingsDao().save(
                    PortableSettingsEntity(
                        currencyCode = preferences.currency.code,
                        themeId = preferences.theme.id,
                        themeModeName = preferences.themeMode.name,
                        nearLimitPercent = preferences.thresholds.nearLimitPercent,
                        limitPercent = preferences.thresholds.limitPercent,
                    )
                )
                RestoreOutcome.Applied(
                    RestoreResult(
                        plan.expenses.size, plan.categories.size, plan.budgets.size,
                        plan.schedules.count { it.rule.id == 0L }, replaced = replacing,
                    )
                )
            }
            if (outcome is RestoreOutcome.Applied) onDataChanged()
            outcome
        }

    private suspend fun apply(plan: RestorePlan) {
        database.categoryDao().insertCategories(plan.categories)
        database.expenseDao().insertRestoredExpenses(plan.expenses)
        for (budget in plan.budgets) database.budgetDao().upsert(budget)
        val recurring = database.recurringExpenseDao()
        for ((rule, dates) in plan.schedules) {
            val id = if (rule.id == 0L) recurring.insert(rule) else {
                recurring.update(rule)
                rule.id
            }
            recurring.insertOccurrences(dates.map { RecurringOccurrenceEntity(id, it) })
        }
    }

    private suspend fun readSnapshot(): BackupSnapshot {
        val preferences = settings.read()
        val recurring = database.recurringExpenseDao()
        val occurrences = recurring.getOccurrences().groupBy { it.scheduleId }
        return BackupSnapshot(
            expenses = database.expenseDao().getAllExpenses().first(),
            categories = database.categoryDao().getAllCategories().first(),
            budgets = database.budgetDao().observeLimits().first(),
            preferences = BackupPreferences(
                preferences.currency(), preferences.theme(), preferences.themeMode(), preferences.thresholds(),
            ),
            schedules = recurring.observeSchedules().first().map { rule ->
                BackupSchedule(rule, occurrences[rule.id].orEmpty().map { it.occurrenceDate })
            },
        )
    }

    private fun writeTo(uri: Uri, write: (OutputStream) -> Unit) {
        require(uri.scheme == "content")
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        stream.use(write)
    }

    private fun readDocument(uri: Uri): ByteArray {
        require(uri.scheme == "content")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
        return input.use { stream ->
            val bytes = ByteArrayOutputStream()
            val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = stream.read(chunk)
                if (count == -1) break
                if (bytes.size() + count > BackupCodec.MAX_DOCUMENT_BYTES) throw BackupTooLargeException()
                bytes.write(chunk, 0, count)
            }
            bytes.toByteArray()
        }
    }
}
