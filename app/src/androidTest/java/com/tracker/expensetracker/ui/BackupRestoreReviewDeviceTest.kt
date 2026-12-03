package com.tracker.expensetracker.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.R
import com.tracker.expensetracker.data.backup.DataBackupRepository.RestoreMode
import com.tracker.expensetracker.data.backup.RestorePreview
import com.tracker.expensetracker.data.backup.RestorePreviewCounts
import com.tracker.expensetracker.data.backup.RestoreRecordCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRestoreReviewDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preview = RestorePreview(
        formatVersion = 2,
        expenses = RestorePreviewCounts(1, 1),
        categories = RestorePreviewCounts(1, 0, 1),
        budgets = RestorePreviewCounts(0, 0),
        schedules = RestorePreviewCounts(0, 0),
        changesPreferences = false,
        currentRecords = RestoreRecordCounts(2, 3, 1, 1),
        replacementRecords = RestoreRecordCounts(1, 1, 0, 0),
    )

    @Test
    fun replaceRequiresTheSecondConfirmationAndCanBeCancelled() {
        val requests = mutableListOf<RestoreMode>()
        compose.setContent {
            BackupRestoreReview(preview, needsReview = false, onConfirm = { requests.add(it) }, onDismiss = {})
        }

        val review = compose.onNodeWithText(context.getString(R.string.backup_review_replacement))
        review.performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.backup_replace_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(android.R.string.cancel)).performClick()
        compose.onNodeWithText(context.getString(R.string.backup_preview_title)).assertIsDisplayed()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }

        review.performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.backup_replace_confirm)).performClick()
        compose.runOnIdle { assertEquals(listOf(RestoreMode.REPLACE), requests) }
    }

    @Test
    fun versionOneOnlyOffersMerge() {
        val legacy = preview.copy(formatVersion = 1, replacementRecords = null)
        val requests = mutableListOf<RestoreMode>()
        compose.setContent {
            BackupRestoreReview(legacy, needsReview = false, onConfirm = { requests.add(it) }, onDismiss = {})
        }

        compose.onNodeWithText(context.getString(R.string.backup_review_replacement)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.backup_preview_merge)).performClick()
        compose.runOnIdle { assertEquals(listOf(RestoreMode.MERGE), requests) }
    }
}
