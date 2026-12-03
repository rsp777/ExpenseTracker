package com.tracker.expensetracker.data.backup

import com.tracker.expensetracker.data.local.entity.BudgetEntity
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.ThemeMode
import java.time.LocalDate
import java.util.Locale

internal data class BackupPreferences(
    val currency: AppCurrency,
    val theme: CustomAppTheme,
    val themeMode: ThemeMode,
    val thresholds: BudgetAlertThresholds = BudgetAlertThresholds(),
)

internal data class BackupSchedule(val rule: RecurringExpenseEntity, val occurrences: List<LocalDate>)

internal data class BackupSnapshot(
    val expenses: List<ExpenseEntity>,
    val categories: List<CategoryEntity>,
    val budgets: List<BudgetEntity>,
    val preferences: BackupPreferences,
    val schedules: List<BackupSchedule> = emptyList(),
    val formatVersion: Int = BackupCodec.VERSION,
) {
    fun withExportCategoryReferences(): BackupSnapshot {
        val known = ExpenseCategory.DEFAULT_CATEGORIES.mapTo(hashSetOf()) { normalizedId(it.id) }
        categories.forEach { known.add(normalizedId(it.id)) }
        // Historical entries keep their category snapshots even if their category was removed.
        val referenced = expenses.map { it.category } + schedules.map { it.rule.category } +
            budgets.filter { it.scopeId.isNotEmpty() }.map {
                ExpenseCategory.fromNameOrId(it.scopeId).copy(id = it.scopeId)
            }
        val archived = referenced.filter { known.add(normalizedId(it.id)) }
            .map { CategoryEntity.fromDomainModel(it.copy(isDefault = false, isArchived = true)) }
        return copy(categories = categories + archived)
    }
}

internal data class RestorePlan(
    val expenses: List<ExpenseEntity>,
    val categories: List<CategoryEntity>,
    val budgets: List<BudgetEntity>,
    val schedules: List<BackupSchedule> = emptyList(),
)

internal fun planRestore(local: BackupSnapshot, backup: BackupSnapshot): RestorePlan {
    val categoryIds = local.categories.mapTo(hashSetOf()) { normalizedId(it.id) }
    val newCategories = backup.categories.filter { categoryIds.add(normalizedId(it.id)) }
    val budgetIds = local.budgets.mapTo(hashSetOf()) { normalizedId(it.scopeId) }
    val newBudgets = backup.budgets.filter { budgetIds.add(normalizedId(it.scopeId)) }

    val remainingMatches = local.expenses.groupingBy { it.restoreKey() }.eachCount().toMutableMap()
    val newExpenses = buildList {
        for (expense in backup.expenses) {
            val key = expense.restoreKey()
            val remaining = remainingMatches[key] ?: 0
            if (remaining > 0) {
                remainingMatches[key] = remaining - 1
            } else {
                add(expense.copy(id = 0))
            }
        }
    }
    val localSchedules = local.schedules.associateBy { it.rule.backupId }
    val schedules = backup.schedules.mapNotNull { incoming ->
        val existing = localSchedules[incoming.rule.backupId]
        if (existing == null) incoming.copy(rule = incoming.rule.copy(id = 0))
        else existing.mergeHistory(incoming).takeIf { it != existing }
    }
    return RestorePlan(newExpenses, newCategories, newBudgets, schedules)
}

private fun BackupSchedule.mergeHistory(incoming: BackupSchedule): BackupSchedule {
    val lastPosted = listOfNotNull(rule.lastPostedDate, incoming.rule.lastPostedDate).maxOrNull()
    val next = if (lastPosted != null && lastPosted >= rule.nextDate) {
        RecurrenceCadence.valueOf(rule.cadence).firstOnOrAfter(rule.startDate, lastPosted.plusDays(1))
    } else {
        rule.nextDate
    }
    return BackupSchedule(
        rule.copy(lastPostedDate = lastPosted, nextDate = next),
        (occurrences + incoming.occurrences).toSortedSet().toList(),
    )
}

internal fun replacementPlan(backup: BackupSnapshot): RestorePlan {
    val categoryIds = backup.categories.mapTo(hashSetOf()) { normalizedId(it.id) }
    val builtIns = ExpenseCategory.DEFAULT_CATEGORIES
        .filter { categoryIds.add(normalizedId(it.id)) }
        .map(CategoryEntity::fromDomainModel)
    return RestorePlan(
        backup.expenses,
        backup.categories + builtIns,
        backup.budgets,
        backup.schedules.map { it.copy(rule = it.rule.copy(id = 0)) },
    )
}

data class RestorePreviewCounts(val total: Int, val added: Int, val conflicts: Int = 0) {
    val alreadyPresent: Int get() = total - added - conflicts
}

data class RestoreRecordCounts(val expenses: Int, val categories: Int, val budgets: Int, val schedules: Int)

data class RestorePreview(
    val formatVersion: Int,
    val expenses: RestorePreviewCounts,
    val categories: RestorePreviewCounts,
    val budgets: RestorePreviewCounts,
    val schedules: RestorePreviewCounts,
    val changesPreferences: Boolean,
    val currentRecords: RestoreRecordCounts,
    val replacementRecords: RestoreRecordCounts?,
)

internal class PreparedRestore(val snapshot: BackupSnapshot, val baseline: BackupSnapshot, val preview: RestorePreview)

internal fun prepareRestore(backup: BackupSnapshot, local: BackupSnapshot) =
    PreparedRestore(backup, local, previewRestore(local, backup))

internal fun BackupSnapshot.settingsForRestore(local: BackupSnapshot) =
    if (formatVersion == BackupCodec.LEGACY_VERSION) preferences.copy(thresholds = local.preferences.thresholds)
    else preferences

internal fun previewRestore(local: BackupSnapshot, backup: BackupSnapshot): RestorePreview {
    val plan = planRestore(local, backup)
    val localCategories = local.categories.associateBy { normalizedId(it.id) }
    val localBudgets = local.budgets.associateBy { normalizedId(it.scopeId) }
    val localSchedules = local.schedules.associateBy { it.rule.backupId }
    val categoryConflicts = backup.categories.count { incoming ->
        val id = normalizedId(incoming.id)
        localCategories[id]?.let { it.copy(id = id) != incoming.copy(id = id) } == true
    }
    val budgetConflicts = backup.budgets.count { incoming ->
        localBudgets[normalizedId(incoming.scopeId)]?.let { it.amount != incoming.amount } == true
    }
    val scheduleConflicts = backup.schedules.count { incoming ->
        localSchedules[incoming.rule.backupId]?.rule?.let { existing ->
            existing.definition() != incoming.rule.definition()
        } == true
    }
    val replacement = if (backup.formatVersion == BackupCodec.VERSION) replacementPlan(backup) else null
    return RestorePreview(
        formatVersion = backup.formatVersion,
        expenses = RestorePreviewCounts(backup.expenses.size, plan.expenses.size),
        categories = RestorePreviewCounts(backup.categories.size, plan.categories.size, categoryConflicts),
        budgets = RestorePreviewCounts(backup.budgets.size, plan.budgets.size, budgetConflicts),
        schedules = RestorePreviewCounts(
            backup.schedules.size,
            backup.schedules.count { it.rule.backupId !in localSchedules },
            scheduleConflicts,
        ),
        changesPreferences = local.preferences != backup.settingsForRestore(local),
        currentRecords = RestoreRecordCounts(local.expenses.size, local.categories.size, local.budgets.size, local.schedules.size),
        replacementRecords = replacement?.let {
            RestoreRecordCounts(it.expenses.size, it.categories.size, it.budgets.size, it.schedules.size)
        },
    )
}

internal fun normalizedId(id: String): String = id.uppercase(Locale.ROOT)

private fun ExpenseEntity.restoreKey() = copy(id = 0, category = category.restoreIdentity())

private fun RecurringExpenseEntity.definition() = copy(
    id = 0,
    category = category.restoreIdentity(),
    nextDate = startDate,
    lastPostedDate = null,
)

private fun ExpenseCategory.restoreIdentity() = copy(
    id = normalizedId(id),
    displayName = "",
    colorHex = 0,
    iconName = "",
    isDefault = false,
    isArchived = false,
)
