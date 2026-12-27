package com.tracker.expensetracker.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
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

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val device get() = UiDevice.getInstance(instrumentation)
    private val appPackage get() = instrumentation.targetContext.packageName

    @Test
    fun csvSaveOpensDocumentPickerAndCancellationReturnsToBackupControls() {
        openBackupControls()
        tapAppText("Save transactions as CSV")
        cancelDocumentPicker()
    }

    @Test
    fun encryptedBackupCreationOpensDocumentPickerAfterPassphraseConfirmation() {
        openBackupControls()
        tapAppText("Create encrypted backup")
        tapAppText("Backup passphrase")
        device.executeShellCommand("input text Synthetic%sregression%sphrase%s2026")
        tapAppText("Confirm passphrase")
        device.executeShellCommand("input text Synthetic%sregression%sphrase%s2026")
        val saveLocation = By.pkg(appPackage).text("Choose save location")
        if (device.wait(Until.findObject(saveLocation), 1_000L) == null) {
            // The landscape keyboard can cover the dialog actions.
            device.pressBack()
        }
        waitForControl(saveLocation).click()
        cancelDocumentPicker()
    }

    @Test
    fun encryptedRestoreOpensDocumentPickerAndCancellationReturnsToBackupControls() {
        openBackupControls()
        tapAppText("Restore encrypted backup")
        cancelDocumentPicker()
    }

    private fun openBackupControls() {
        waitForControl(By.pkg(appPackage).desc("Export and backup")).click()
        waitForControl(By.pkg(appPackage).text("Export and backup"))
    }

    private fun tapAppText(text: String) {
        val selector = By.pkg(appPackage).text(text)
        val visible = device.wait(Until.findObject(selector), 1_000L)
        val control = visible ?: device.findObject(By.pkg(appPackage).scrollable(true))
            ?.scrollUntil(Direction.DOWN, Until.findObject(selector))
        (control ?: waitForControl(selector)).click()
    }

    private fun cancelDocumentPicker() {
        val picker = By.pkg(DOCUMENT_PROVIDER)
        waitForControl(picker)
        device.waitForIdle()
        device.executeShellCommand("input keyevent KEYCODE_BACK")
        assertTrue("The document picker should close after one Back press.",
            device.wait(Until.gone(picker), WAIT_FOR_SYSTEM_UI_MS))
        val backupControls = app.onNodeWithText("Export and backup")
        app.waitUntil(WAIT_FOR_SYSTEM_UI_MS) { backupControls.isDisplayed() }
        backupControls.assertIsDisplayed()
    }

    private fun waitForControl(selector: BySelector): UiObject2 =
        device.wait(Until.findObject(selector), WAIT_FOR_SYSTEM_UI_MS)
            ?: throw AssertionError("Expected to find $selector")

    private companion object {
        const val WAIT_FOR_SYSTEM_UI_MS = 30_000L
        val DOCUMENT_PROVIDER: Pattern = Pattern.compile(".*\\.documentsui")
    }
}
