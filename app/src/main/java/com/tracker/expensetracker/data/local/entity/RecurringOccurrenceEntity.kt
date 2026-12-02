package com.tracker.expensetracker.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import java.time.LocalDate

@Entity(
    tableName = "recurring_occurrences",
    primaryKeys = ["scheduleId", "occurrenceDate"],
    foreignKeys = [
        ForeignKey(
            entity = RecurringExpenseEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduleId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class RecurringOccurrenceEntity(
    val scheduleId: Long,
    val occurrenceDate: LocalDate,
)
