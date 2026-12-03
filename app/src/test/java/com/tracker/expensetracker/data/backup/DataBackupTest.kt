package com.tracker.expensetracker.data.backup

import com.tracker.expensetracker.data.local.entity.BudgetEntity
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.ThemeMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import java.io.StringWriter
import java.security.GeneralSecurityException
import java.time.LocalDate

class DataBackupTest {
    private val coffee = ExpenseEntity(
        id = 1,
        title = "Coffee",
        amount = 4.5,
        category = ExpenseCategory.FOOD,
        date = LocalDate.of(2026, 11, 28),
    )
    private val settings = BackupPreferences(AppCurrency.INR, CustomAppTheme.DYNAMIC, ThemeMode.SYSTEM)

    @Test
    fun csvUsesSpreadsheetCompatibleNumbersAndEscapesUntrustedText() {
        val expense = coffee.copy(title = " =SUM(1,2)", notes = "₹50, \"cash\"\nsecond line")
        val csv = StringWriter().apply { writeExpenseCsv(listOf(expense), AppCurrency.INR) }.toString()

        assertEquals(
            "\uFEFFDate,Title,Amount,Currency,Category,Notes\r\n" +
                "2026-11-28,\"' =SUM(1,2)\",4.5,INR,\"Food & Dining\",\"₹50, \"\"cash\"\"\nsecond line\"\r\n",
            csv,
        )
    }

    @Test
    fun csvNeutralizesFormulaPrefixesInEveryEditableColumn() {
        val prefixes = listOf("=", "+", "-", "@", "＝", "＋", "－", "＠", "  =", "\t", "\r", "\n")
        for (prefix in prefixes) {
            val value = prefix + "1, \"quoted\""
            val expense = coffee.copy(
                title = value,
                category = coffee.category.copy(displayName = value),
                notes = value,
            )
            val csv = StringWriter().apply { writeExpenseCsv(listOf(expense), AppCurrency.INR) }.toString()
            val quoted = "\"'" + prefix + "1, \"\"quoted\"\"\""

            assertEquals(
                "CSV row with prefix " + prefix.toCharArray().map { it.code },
                "\uFEFFDate,Title,Amount,Currency,Category,Notes\r\n" +
                    listOf("2026-11-28", quoted, "4.5", "INR", quoted, quoted).joinToString(",") + "\r\n",
                csv,
            )
        }
    }

    @Test
    fun readsVersionOneBackupProducedOutsideTheApp() {
        // Synthetic format v1 document generated independently using Node's PBKDF2 and AES-GCM.
        val file = checkNotNull(javaClass.getResourceAsStream("/backup/legacy-v1.json")).use { it.readBytes() }

        val snapshot = BackupCodec.decode(file, "synthetic legacy fixture".toCharArray())

        assertEquals(
            BackupSnapshot(
                expenses = listOf(coffee),
                categories = emptyList(),
                budgets = listOf(BudgetEntity("", 250.0)),
                preferences = settings,
                formatVersion = 1,
            ),
            snapshot,
        )
    }

    @Test
    fun rejectsAnUnsupportedFormatBeforeReadingTheEncryptedPayload() {
        val file = """{"format":"expense-tracker-backup","version":3}""".toByteArray()

        assertThrows(UnsupportedBackupVersionException::class.java) {
            BackupCodec.decode(file, "synthetic legacy fixture".toCharArray())
        }
    }

    @Test
    fun restoreKeepsLocalConflictsAndOnlyAddsMissingCopies() {
        val localCategory = CategoryEntity("COFFEE", "Local label", 0xFF000000)
        val remoteCategory = localCategory.copy(id = "coffee", displayName = "Backup label")
        val localBudgets = listOf(BudgetEntity("", 400.0), BudgetEntity("COFFEE", 100.0))
        val local = BackupSnapshot(listOf(coffee), listOf(localCategory), localBudgets, settings)
        val backup = BackupSnapshot(
            expenses = listOf(coffee.copy(id = 8), coffee.copy(id = 9), coffee.copy(title = "Lunch")),
            categories = listOf(remoteCategory),
            budgets = listOf(BudgetEntity("", 600.0), BudgetEntity("coffee", 250.0), BudgetEntity("FOOD", 200.0)),
            preferences = settings,
        )

        val plan = planRestore(local, backup)
        val preview = previewRestore(local, backup)

        assertEquals(RestorePreviewCounts(3, 2), preview.expenses)
        assertEquals(1, preview.expenses.alreadyPresent)
        assertEquals(RestorePreviewCounts(1, 0, 1), preview.categories)
        assertEquals(RestorePreviewCounts(3, 1, 2), preview.budgets)
        assertFalse(preview.changesPreferences)

        assertEquals(listOf(coffee.copy(id = 0), coffee.copy(id = 0, title = "Lunch")), plan.expenses)
        assertTrue(plan.categories.isEmpty())
        assertEquals(listOf(BudgetEntity("FOOD", 200.0)), plan.budgets)
        val after = local.copy(expenses = local.expenses + plan.expenses, budgets = local.budgets + plan.budgets)
        assertEquals(RestorePlan(emptyList(), emptyList(), emptyList()), planRestore(after, backup))
    }

    @Test
    fun encryptedBackupRoundTripsOverallAndCategoryBudgets() {
        val snapshot = BackupSnapshot(
            expenses = listOf(coffee),
            categories = emptyList(),
            budgets = listOf(BudgetEntity("", 250.0), BudgetEntity("FOOD", 100.0)),
            preferences = settings,
        )
        val password = "sample Passphrase 123".toCharArray()

        val document = BackupCodec.encode(snapshot, password)

        assertEquals(snapshot, BackupCodec.decode(document, password))
    }

    @Test
    fun encryptedBackupRejectsWhitespaceOnlyBudgetScope() {
        val snapshot = BackupSnapshot(
            expenses = emptyList(),
            categories = emptyList(),
            budgets = listOf(BudgetEntity(" ", 250.0)),
            preferences = settings,
        )
        val password = "sample Passphrase 123".toCharArray()
        val document = BackupCodec.encode(snapshot, password)

        assertThrows(InvalidBackupException::class.java) { BackupCodec.decode(document, password) }
    }

    @Test
    fun versionTwoRetainsScheduleIdentityAndRejectsDanglingOrDuplicateReferences() {
        val password = "sample Passphrase 123".toCharArray()
        val date = coffee.date
        val category = ExpenseCategory("CUSTOM_ITEM", "Custom item", 0xFF123456)
        val rule = RecurringExpenseEntity(
            title = "Recurring expense", amount = 5.5, category = category,
            startDate = date, notes = "", cadence = "DAILY", nextDate = date.plusDays(1),
            lastPostedDate = date, endDate = date.plusDays(1),
        )
        val schedule = BackupSchedule(rule, listOf(date))
        val snapshot = BackupSnapshot(listOf(coffee), listOf(CategoryEntity.fromDomainModel(category)),
            listOf(BudgetEntity(category.id, 50.0)), settings, listOf(schedule))
        assertEquals(snapshot, BackupCodec.decode(BackupCodec.encode(snapshot, password), password))

        for (invalid in listOf(
            snapshot.copy(categories = emptyList()),
            snapshot.copy(schedules = listOf(schedule, schedule)),
            snapshot.copy(schedules = listOf(schedule.copy(occurrences = listOf(date, date)))),
            snapshot.copy(schedules = listOf(schedule.copy(occurrences = listOf(date.plusDays(1))))),
        )) {
            val file = BackupCodec.encode(invalid, password)
            assertThrows(InvalidBackupException::class.java) { BackupCodec.decode(file, password) }
        }
    }

    @Test
    fun versionTwoAuthenticatesTheFormatVersionAndRejectsTruncatedAndOversizedFiles() {
        val password = "sample Passphrase 123".toCharArray()
        val snapshot = BackupSnapshot(listOf(coffee), emptyList(), emptyList(), settings)
        val file = BackupCodec.encode(snapshot, password)
        val relabeled = JSONObject(file.toString(Charsets.UTF_8)).put("version", 1)
        assertThrows(GeneralSecurityException::class.java) {
            BackupCodec.decode(relabeled.toString().toByteArray(), password)
        }
        assertThrows(InvalidBackupException::class.java) {
            BackupCodec.decode(file.copyOf(file.size / 2), password)
        }
        assertThrows(BackupTooLargeException::class.java) {
            BackupCodec.decode(ByteArray(BackupCodec.MAX_DOCUMENT_BYTES + 1), password)
        }
    }

    @Test
    fun mergeKeepsEditedScheduleAndCombinesOccurrenceHistory() {
        val start = coffee.date
        val rule = RecurringExpenseEntity(
            id = 17, title = "Local title", amount = 5.5, category = ExpenseCategory.FOOD,
            startDate = start, notes = "", cadence = "DAILY", nextDate = start.plusDays(1),
            lastPostedDate = start,
        )
        val original = BackupSchedule(rule, listOf(start))
        val incoming = BackupSchedule(
            rule.copy(id = 0, title = "Backup title", nextDate = start.plusDays(2), lastPostedDate = start.plusDays(1)),
            listOf(start, start.plusDays(1)),
        )
        val local = BackupSnapshot(emptyList(), emptyList(), emptyList(), settings, listOf(original))
        val backup = local.copy(schedules = listOf(incoming))
        val preview = previewRestore(local, backup)
        assertEquals(RestorePreviewCounts(1, 0, 1), preview.schedules)
        val merge = planRestore(local, backup).schedules.single()
        assertEquals(rule.id, merge.rule.id)
        assertEquals(rule.title, merge.rule.title)
        assertEquals(incoming.rule.nextDate, merge.rule.nextDate)
        assertEquals(incoming.occurrences, merge.occurrences)
        assertTrue(planRestore(local.copy(schedules = listOf(merge)), backup).schedules.isEmpty())
    }

    @Test
    fun encryptedPayloadUsesFreshParametersAndRejectsTampering() {
        val plaintext = "sample expense metadata".toByteArray()
        val password = "sample Passphrase 123".toCharArray()
        val first = BackupEncryption.encrypt(plaintext, password)
        val second = BackupEncryption.encrypt(plaintext, password)

        assertFalse(first.salt.contentEquals(second.salt))
        assertFalse(first.iv.contentEquals(second.iv))
        assertArrayEquals(plaintext, BackupEncryption.decrypt(first, password))
        assertThrows(GeneralSecurityException::class.java) {
            BackupEncryption.decrypt(first, "different passphrase".toCharArray())
        }

        first.ciphertext[0] = (first.ciphertext[0].toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) {
            BackupEncryption.decrypt(first, password)
        }
    }
}
