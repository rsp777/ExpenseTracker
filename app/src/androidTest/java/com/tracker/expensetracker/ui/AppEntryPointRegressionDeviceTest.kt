package com.tracker.expensetracker.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.tracker.expensetracker.BuildConfig
import com.tracker.expensetracker.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class AppEntryPointRegressionDeviceTest {
    @get:Rule
    val app = createAndroidComposeRule<MainActivity>()

    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun csvSaveOpensDocumentPickerAndCancellationReturnsToBackupControls() {
        openBackupControls()
        app.onNodeWithText("Save transactions as CSV").performClick()
        cancelDocumentPicker()
    }

    @Test
    fun encryptedBackupCreationOpensDocumentPickerAfterPassphraseConfirmation() {
        openBackupControls()
        app.onNodeWithText("Create encrypted backup").performClick()
        val passphrase = AnnotatedString("Synthetic regression phrase 2026")
        app.onNodeWithText("Backup passphrase").performSemanticsAction(SemanticsActions.SetText) { setText ->
            assertTrue(setText(passphrase))
        }
        app.onNodeWithText("Confirm passphrase").performSemanticsAction(SemanticsActions.SetText) { setText ->
            assertTrue(setText(passphrase))
        }
        app.onNodeWithText("Choose save location").performClick()
        cancelDocumentPicker()
    }

    @Test
    fun encryptedRestoreOpensDocumentPickerAndCancellationReturnsToBackupControls() {
        openBackupControls()
        app.onNodeWithText("Restore encrypted backup").performClick()
        cancelDocumentPicker()
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun budgetAlertSettingsOpensAndroidNotificationPermissionOnFreshInstall() {
        val activity = app.activity
        val prefs = activity.getSharedPreferences("budget_alerts", Context.MODE_PRIVATE)
        assumeTrue(
            "Run on the clean, isolated regression install with notifications ungranted.",
            activity.packageName.endsWith(".regression110qa") &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED &&
                !prefs.getBoolean("permission_requested", false)
        )
        app.onNodeWithText("Budgets").performClick()
        app.onNodeWithText("Budget alert settings").performClick()
        assertTrue("Android should show the notification permission surface.",
            device.wait(Until.hasObject(By.res(PERMISSION_ALLOW_BUTTON)), WAIT_FOR_SYSTEM_UI_MS))
        device.pressBack()
        app.onNodeWithText("Budget alert settings").assertIsDisplayed()
    }

    @Test
    fun homeHasPrimaryActionsAndBuildVersionAppearsInAppearance() {
        app.onNodeWithText("Search titles and notes").assertIsDisplayed()
        app.onNodeWithContentDescription("New Expense").assertIsDisplayed()
        app.onAllNodes(hasText("Version ${BuildConfig.VERSION_NAME}")).assertCountEquals(0)
        app.onNodeWithContentDescription("Appearance").performClick()
        app.onAllNodes(hasText("Version ${BuildConfig.VERSION_NAME}")).assertCountEquals(1)
    }

    private fun openBackupControls() {
        app.onNodeWithContentDescription("Export and backup").performClick()
    }

    private fun cancelDocumentPicker() {
        val picker = By.pkg(DOCUMENT_PROVIDER)
        assertTrue("Android should show the document picker.",
            device.wait(Until.hasObject(picker), WAIT_FOR_SYSTEM_UI_MS))

        device.executeShellCommand("input keyevent KEYCODE_BACK")
        assertTrue("The document picker should close after one Back press.",
            device.wait(Until.gone(picker), WAIT_FOR_SYSTEM_UI_MS))

        val appPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        val backupControl = By.pkg(appPackage).text("Share transactions as CSV")
        assertTrue("The backup controls should reappear after the picker closes.",
            device.wait(Until.hasObject(backupControl), WAIT_FOR_SYSTEM_UI_MS))
        app.onNodeWithText("Share transactions as CSV").assertIsDisplayed()
    }

    private companion object {
        const val WAIT_FOR_SYSTEM_UI_MS = 10_000L
        val DOCUMENT_PROVIDER: Pattern = Pattern.compile(".*\\.documentsui")
        val PERMISSION_ALLOW_BUTTON: Pattern = Pattern.compile(".*:id/permission_allow_button")
    }
}
