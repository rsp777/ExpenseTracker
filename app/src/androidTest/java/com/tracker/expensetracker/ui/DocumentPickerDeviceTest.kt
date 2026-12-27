package com.tracker.expensetracker.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.tracker.expensetracker.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class DocumentPickerDeviceTest {
    @get:Rule
    val app = createAndroidComposeRule<MainActivity>()

    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun csvSaveOpensDocumentPickerAndCancellationReturnsToBackupControls() {
        openBackupControls()
        app.onNodeWithText("Save transactions as CSV").performScrollTo().performClick()
        cancelDocumentPicker()
    }

    @Test
    fun encryptedBackupCreationOpensDocumentPickerAfterPassphraseConfirmation() {
        openBackupControls()
        app.onNodeWithText("Create encrypted backup").performScrollTo().performClick()
        val saveLocation = app.onNodeWithText("Choose save location")
        val passphrase = AnnotatedString("Synthetic regression phrase 2026")
        for (label in listOf("Backup passphrase", "Confirm passphrase")) {
            app.onNode(hasText(label) and hasSetTextAction())
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.SetText) { it(passphrase) }
        }
        saveLocation.performClick()
        cancelDocumentPicker()
    }

    @Test
    fun encryptedRestoreOpensDocumentPickerAndCancellationReturnsToBackupControls() {
        openBackupControls()
        app.onNodeWithText("Restore encrypted backup").performScrollTo().performClick()
        cancelDocumentPicker()
    }

    private fun openBackupControls() {
        app.onNodeWithContentDescription("Export and backup").performClick()
        app.onNodeWithText("Export and backup").assertIsDisplayed()
    }

    private fun cancelDocumentPicker() {
        val picker = By.pkg(DOCUMENT_PROVIDER)
        assertTrue("Android should show the document picker.",
            device.wait(Until.hasObject(picker), WAIT_FOR_SYSTEM_UI_MS))
        device.waitForIdle()
        device.executeShellCommand("input keyevent KEYCODE_BACK")
        assertTrue("The document picker should close after one Back press.",
            device.wait(Until.gone(picker), WAIT_FOR_SYSTEM_UI_MS))
        val backupControls = app.onNodeWithText("Export and backup")
        app.waitUntil(WAIT_FOR_SYSTEM_UI_MS) { backupControls.isDisplayed() }
        backupControls.assertIsDisplayed()
    }

    private companion object {
        const val WAIT_FOR_SYSTEM_UI_MS = 30_000L
        val DOCUMENT_PROVIDER: Pattern = Pattern.compile(".*\\.documentsui")
    }
}
