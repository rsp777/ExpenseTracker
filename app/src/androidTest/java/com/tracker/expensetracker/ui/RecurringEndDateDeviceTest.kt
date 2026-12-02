package com.tracker.expensetracker.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.MainActivity
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.RecurrenceCadence
import com.tracker.expensetracker.domain.model.RecurringExpenseDetails
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RecurringEndDateDeviceTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    @Test
    fun endDatePickerSavesAnInclusiveEndOnAnExistingSchedule() {
        assumeTrue(app.activity.packageName.endsWith(".regression110qa"))
        val application = app.activity.application as ExpenseTrackerApplication
        val repository = application.container.recurringExpenseRepository
        val today = LocalDate.now()
        val start = today.plusDays(3)
        val title = "Future test subscription"
        val fixtureId = runBlocking {
            assertTrue(repository.observeSchedules().first().isEmpty())
            assertTrue(repository.save(
                null,
                RecurringExpenseDetails(title, 12.5, ExpenseCategory.OTHER, start, "", RecurrenceCadence.DAILY),
                today,
            ))
            repository.observeSchedules().first().single().id
        }
        try {
            val navigation = app.activity.getString(R.string.recurring_navigation)
            app.onNode(hasClickAction() and (hasText(navigation) or hasContentDescription(navigation))).performClick()
            val upcoming = app.activity.getString(R.string.recurring_upcoming)
            val edit = app.activity.getString(R.string.recurring_edit)
            app.onNodeWithText(upcoming).assertIsDisplayed()
            app.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(edit))
            app.onNodeWithText(edit).performClick()

            app.onNodeWithText(app.activity.getString(R.string.recurring_end_date_set))
                .performScrollTo()
                .performClick()
            app.onNodeWithText(app.activity.getString(android.R.string.ok)).performClick()
            app.onNodeWithText(app.activity.getString(R.string.recurring_end_date_inclusive))
                .performScrollTo()
                .assertIsDisplayed()
            app.onNodeWithText(app.activity.getString(R.string.recurring_save_changes))
                .performScrollTo()
                .performClick()

            val updated = runBlocking {
                withTimeout(5_000) {
                    repository.observeSchedules().first { rows ->
                        rows.any { it.id == fixtureId && it.details.endDate != null }
                    }.single()
                }
            }
            assertEquals(start, updated.details.endDate)
            assertEquals(start, updated.nextDate)
        } finally {
            runBlocking { repository.cancel(fixtureId) }
        }
    }
}
