package com.tracker.expensetracker.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpense
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import com.tracker.expensetracker.ui.components.AddEditExpenseSheet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun RecurringExpensesScreen(viewModel: RecurringExpensesViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val controls = state.interaction
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    var pendingCancellation by rememberSaveable { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(enabled = !controls.busy, onClick = { viewModel.openEditor() }) {
                    Text(stringResource(R.string.recurring_add))
                }
                NotificationAccessSettings(
                    label = stringResource(R.string.recurring_notifications_settings),
                    title = stringResource(R.string.recurring_notifications_title),
                    rationale = stringResource(R.string.recurring_notifications_help),
                    onGranted = {},
                )
                if (controls.editor == null) controls.message?.let {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (state.schedules.isEmpty()) {
            item { Text(stringResource(R.string.recurring_empty)) }
        } else {
            item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.recurring_upcoming), style = MaterialTheme.typography.titleMedium)
                        if (state.upcoming.isEmpty()) {
                            Text(stringResource(R.string.recurring_no_upcoming))
                        }
                        state.upcoming.forEach { occurrence ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(occurrence.title)
                                    Text(occurrence.date.format(dateFormat), style = MaterialTheme.typography.bodySmall)
                                }
                                Text(state.currency.format(occurrence.amount))
                            }
                        }
                    }
                }
            }
        }
        items(state.schedules, key = { it.id }) { schedule ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            schedule.details.title,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(state.currency.format(schedule.details.amount))
                    }
                    Text(
                        stringResource(
                            R.string.recurring_category_and_cadence,
                            categoryName(schedule, state),
                            stringResource(schedule.details.cadence.label),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val status = when {
                        schedule.isComplete -> stringResource(R.string.recurring_complete)
                        schedule.paused -> stringResource(R.string.recurring_paused)
                        else -> stringResource(R.string.recurring_next_date, schedule.nextDate.format(dateFormat))
                    }
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                    schedule.details.endDate?.let { endDate ->
                        Text(stringResource(R.string.recurring_end_date_value, endDate.format(dateFormat)))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(enabled = !controls.busy, onClick = { viewModel.openEditor(schedule) }) {
                            Text(stringResource(R.string.recurring_edit))
                        }
                        if (!schedule.isComplete) {
                            TextButton(
                                enabled = !controls.busy,
                                onClick = { viewModel.setPaused(schedule.id, !schedule.paused) },
                            ) {
                                Text(stringResource(if (schedule.paused) R.string.recurring_resume else R.string.recurring_pause))
                            }
                        }
                        TextButton(enabled = !controls.busy, onClick = { pendingCancellation = schedule.id }) {
                            Text(stringResource(R.string.recurring_cancel_schedule))
                        }
                    }
                }
            }
        }
    }

    controls.editor?.let { editor ->
        RecurringExpenseSheet(
            state = state,
            schedule = editor.previous,
            onDismiss = viewModel::dismissEditor,
            onSave = viewModel::save,
        )
    }

    pendingCancellation?.let { id ->
        val schedule = state.schedules.firstOrNull { it.id == id }
        if (schedule != null) {
            AlertDialog(
                onDismissRequest = { pendingCancellation = null },
                title = { Text(stringResource(R.string.recurring_cancel_title)) },
                text = { Text(stringResource(R.string.recurring_cancel_detail, schedule.details.title)) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingCancellation = null
                        viewModel.cancel(id)
                    }) { Text(stringResource(R.string.recurring_cancel_schedule)) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingCancellation = null }) {
                        Text(stringResource(R.string.recurring_keep_schedule))
                    }
                },
            )
        }
    }
}

@Composable
private fun RecurringExpenseSheet(
    state: RecurringExpensesUiState,
    schedule: RecurringExpense?,
    onDismiss: () -> Unit,
    onSave: (RecurringExpenseDetails) -> Unit,
) {
    val previous = schedule?.details
    val editing = schedule != null
    var cadence by rememberSaveable(schedule?.id) { mutableStateOf(previous?.cadence ?: RecurrenceCadence.MONTHLY) }
    var endDate by rememberSaveable(schedule?.id) { mutableStateOf(previous?.endDate) }
    AddEditExpenseSheet(
        expenseToEdit = schedule?.let {
            Expense(
                id = it.id,
                title = it.details.title,
                amount = it.details.amount,
                category = state.categories.firstOrNull { category -> category.hasSameId(it.details.category) }
                    ?: it.details.category,
                date = it.details.startDate,
                notes = it.details.notes,
            )
        },
        categories = state.categories,
        currency = state.currency,
        onDismiss = onDismiss,
        onOpenAddCategory = null,
        heading = stringResource(if (editing) R.string.recurring_edit_title else R.string.recurring_add),
        actionLabel = stringResource(if (editing) R.string.recurring_save_changes else R.string.recurring_add_action),
        dateLabel = stringResource(R.string.recurring_start_date),
        isSaving = state.interaction.busy,
        additionalFields = { startDate ->
            Text(stringResource(R.string.recurring_frequency), style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RecurrenceCadence.entries) { option ->
                    FilterChip(
                        selected = cadence == option,
                        onClick = { cadence = option },
                        label = { Text(stringResource(option.label)) },
                    )
                }
            }
            RecurringEndDateFields(startDate, endDate) { endDate = it }
            state.interaction.message?.let {
                Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            }
        },
        onSave = { title, amount, category, date, notes ->
            onSave(RecurringExpenseDetails(title, amount, category, date, notes, cadence, endDate))
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringEndDateFields(
    startDate: LocalDate,
    endDate: LocalDate?,
    onChange: (LocalDate?) -> Unit,
) {
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    TextButton(onClick = { pickingDate = true }) {
        Text(
            if (endDate == null) stringResource(R.string.recurring_end_date_set)
            else stringResource(R.string.recurring_end_date_value, endDate.format(dateFormat))
        )
    }
    if (endDate != null) {
        Text(stringResource(R.string.recurring_end_date_inclusive), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { onChange(null) }) {
            Text(stringResource(R.string.recurring_end_date_clear))
        }
    }

    if (pickingDate) {
        val earliest = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val initial = maxOf(startDate, endDate ?: startDate)
        val selectableDates = remember(earliest) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= earliest
                override fun isSelectableYear(year: Int): Boolean = year >= startDate.year
            }
        }
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = selectableDates,
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { selected ->
                        onChange(Instant.ofEpochMilli(selected).atOffset(ZoneOffset.UTC).toLocalDate())
                    }
                    pickingDate = false
                }, enabled = picker.selectedDateMillis != null) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        ) { DatePicker(state = picker) }
    }
}

private fun categoryName(schedule: RecurringExpense, state: RecurringExpensesUiState): String =
    state.categories.firstOrNull { it.hasSameId(schedule.details.category) }?.displayName
        ?: schedule.details.category.displayName

@get:StringRes
private val RecurrenceCadence.label: Int
    get() = when (this) {
        RecurrenceCadence.DAILY -> R.string.recurring_daily
        RecurrenceCadence.WEEKLY -> R.string.recurring_weekly
        RecurrenceCadence.MONTHLY -> R.string.recurring_monthly
        RecurrenceCadence.YEARLY -> R.string.recurring_yearly
    }
