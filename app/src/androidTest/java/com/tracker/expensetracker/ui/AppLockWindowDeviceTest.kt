package com.tracker.expensetracker.ui

import android.content.Context
import android.os.Build
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.tracker.expensetracker.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLockWindowDeviceTest {
    @Test
    fun activityRestoresSecureWindowWhenRelockedAndKeepsItAcrossRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue("Use the disposable regression application.", context.packageName.endsWith(".regression110qa"))
        val device = UiDevice.getInstance(instrumentation)
        val preferences = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE)
        val previousMode = preferences.getString("mode", null)
        assertTrue(preferences.edit().putString("mode", "IMMEDIATE").commit())

        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitForLockScreen(device)
                assertSecureWindow(scenario, true)
                scenario.onActivity { activity ->
                    // Feed the success callback on the test application to verify its actual window flags.
                    val appLock = ViewModelProvider(activity)[AppLockViewModel::class.java]
                    val request = checkNotNull(appLock.beginAuthentication(AppLockAuthentication.UNLOCK))
                    appLock.authenticationSucceeded(request)
                }
                assertTrue(device.wait(Until.hasObject(By.desc("New Expense")), 10_000))
                assertSecureWindow(scenario, Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    device.findObject(By.desc("New Expense")).click()
                    assertTrue(device.wait(Until.hasObject(By.text("Add Expense")), 10_000))
                    scenario.onActivity { activity ->
                        val mainWindow = activity.window.decorView
                        val editorWindow = WindowInspector.getGlobalWindowViews().single { view ->
                            view !== mainWindow && view.hasWindowFocus()
                        }
                        val editorLayout = editorWindow.layoutParams as WindowManager.LayoutParams
                        val initialAlpha = editorLayout.alpha
                        val initialSecureFlag = editorLayout.flags and WindowManager.LayoutParams.FLAG_SECURE
                        try {
                            activity.onTopResumedActivityChanged(false)
                            assertEquals(0f, activity.window.attributes.alpha, 0f)
                            assertEquals(0f, editorLayout.alpha, 0f)
                            assertTrue((editorLayout.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
                        } finally {
                            activity.onTopResumedActivityChanged(true)
                        }
                        assertEquals(initialAlpha, editorLayout.alpha, 0f)
                        assertEquals(initialSecureFlag, editorLayout.flags and WindowManager.LayoutParams.FLAG_SECURE)
                    }
                    assertTrue(device.wait(Until.hasObject(By.text("Add Expense")), 10_000))
                    assertSecureWindow(scenario, Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
                    device.pressBack()
                    assertTrue(device.wait(Until.hasObject(By.desc("New Expense")), 10_000))
                }

                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                waitForLockScreen(device)
                assertSecureWindow(scenario, true)
                scenario.recreate()
                waitForLockScreen(device)
                assertSecureWindow(scenario, true)
            }
        } finally {
            assertTrue(preferences.edit().putString("mode", previousMode).commit())
        }
    }

    private fun waitForLockScreen(device: UiDevice) {
        assertTrue(device.wait(Until.hasObject(By.text("Expense Tracker is locked")), 10_000))
    }

    private fun assertSecureWindow(scenario: ActivityScenario<MainActivity>, expected: Boolean) {
        scenario.onActivity { activity ->
            val secure = (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            assertEquals(expected, secure)
        }
    }
}
