package com.tracker.expensetracker

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.tracker.expensetracker.notifications.BudgetAlertWorker
import com.tracker.expensetracker.notifications.RecurringExpenseWorker
import com.tracker.expensetracker.ui.AnalyticsViewModel
import com.tracker.expensetracker.ui.AppLockAuthentication
import com.tracker.expensetracker.ui.AppLockGate
import com.tracker.expensetracker.ui.AppLockPrompt
import com.tracker.expensetracker.ui.AppLockSettingsAction
import com.tracker.expensetracker.ui.AppLockViewModel
import com.tracker.expensetracker.ui.AppLockWindowProtection
import com.tracker.expensetracker.ui.BudgetViewModel
import com.tracker.expensetracker.ui.DataBackupViewModel
import com.tracker.expensetracker.ui.ExpenseScreen
import com.tracker.expensetracker.ui.ExpenseViewModel
import com.tracker.expensetracker.ui.ForecastViewModel
import com.tracker.expensetracker.ui.RecurringExpensesViewModel
import com.tracker.expensetracker.ui.theme.ExpenseTrackerTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val viewModel: ExpenseViewModel by viewModels { ExpenseViewModel.Factory }
    private val budgetViewModel: BudgetViewModel by viewModels { BudgetViewModel.Factory }
    private val analyticsViewModel: AnalyticsViewModel by viewModels { AnalyticsViewModel.Factory }
    private val forecastViewModel: ForecastViewModel by viewModels { ForecastViewModel.Factory }
    private val dataBackupViewModel: DataBackupViewModel by viewModels { DataBackupViewModel.Factory }
    private val appLockViewModel: AppLockViewModel by viewModels()
    private var hasInteractiveWindow = false
    private val concealedWindows = mutableMapOf<View, ConcealedWindow>()
    private val recurringViewModel: RecurringExpensesViewModel by viewModels { RecurringExpensesViewModel.Factory }

    private val calendarChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refreshCalendar()
            if (intent.action == Intent.ACTION_DATE_CHANGED) {
                RecurringExpenseWorker.afterScheduleChange(applicationContext)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyAppLockWindowProtection(appLockViewModel.state.value.windowProtection(supportsRecentsProtection))
        enableEdgeToEdge()
        val appLockPrompt = AppLockPrompt(this, appLockViewModel)
        lifecycleScope.launch {
            appLockViewModel.state.map { it.windowProtection(supportsRecentsProtection) }
                .distinctUntilChanged().collect(::applyAppLockWindowProtection)
        }
        setContent {
            val lockState by appLockViewModel.state.collectAsStateWithLifecycle()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            ExpenseTrackerTheme(
                customTheme = uiState.theme,
                themeMode = uiState.themeMode
            ) {
                AppLockGate(
                    state = lockState,
                    onUnlock = { appLockPrompt.authenticate(AppLockAuthentication.UNLOCK) },
                    onOpenSecuritySettings = ::openSecuritySettings,
                ) {
                    ExpenseScreen(
                        viewModel = viewModel,
                        budgetViewModel = budgetViewModel,
                        analyticsViewModel = analyticsViewModel,
                        forecastViewModel = forecastViewModel,
                        dataBackupViewModel = dataBackupViewModel,
                        recurringViewModel = recurringViewModel,
                        appLockSettings = {
                            AppLockSettingsAction(
                                state = lockState,
                                onAuthentication = appLockPrompt::authenticate,
                                onTimeoutSelected = appLockViewModel::changeTimeout,
                                onOpenSecuritySettings = ::openSecuritySettings,
                                onClearMessage = appLockViewModel::clearMessage,
                            )
                        },
                    )
                }
            }
        }
    }

    override fun onStart() {
        appLockViewModel.onForeground(SystemClock.elapsedRealtime())
        applyAppLockWindowProtection(appLockViewModel.state.value.windowProtection(supportsRecentsProtection))
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            calendarChanges,
            IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStop() {
        unregisterReceiver(calendarChanges)
        appLockViewModel.onBackground(SystemClock.elapsedRealtime(), isChangingConfigurations)
        applyAppLockWindowProtection(appLockViewModel.state.value.windowProtection(supportsRecentsProtection))
        super.onStop()
    }

    private val supportsRecentsProtection: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    private fun applyAppLockWindowProtection(protection: AppLockWindowProtection) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!protection.hideRecents)
        }
        val concealContent = protection.hideRecents && !hasInteractiveWindow
        setAppWindowsConcealed(concealContent)
        if (protection.blockCapture || concealContent) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun setAppWindowsConcealed(concealed: Boolean) {
        if (!concealed) {
            for ((view, previous) in concealedWindows) {
                view.importantForAccessibility = previous.accessibility
                if (!view.isAttachedToWindow) continue
                val layout = view.layoutParams as? WindowManager.LayoutParams ?: continue
                layout.alpha = previous.alpha
                if (!previous.secure) layout.flags = layout.flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                windowManager.updateViewLayout(view, layout)
            }
            concealedWindows.clear()
            return
        }

        val decor = window.decorView
        val activityToken = (decor.layoutParams as? WindowManager.LayoutParams)?.token
        val windows = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WindowInspector.getGlobalWindowViews()
        } else {
            listOf(decor)
        }
        for (view in windows) {
            if (!view.isAttachedToWindow || view in concealedWindows) continue
            val layout = view.layoutParams as? WindowManager.LayoutParams ?: continue
            val attachedToActivity = activityToken != null && layout.token == activityToken ||
                decor.windowToken != null && view.applicationWindowToken == decor.windowToken
            if (view !== decor && !attachedToActivity) continue

            val secure = (layout.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            concealedWindows[view] = ConcealedWindow(layout.alpha, view.importantForAccessibility, secure)
            // A dialog or sheet has its own surface that Overview can keep rendering.
            layout.alpha = 0f
            layout.flags = layout.flags or WindowManager.LayoutParams.FLAG_SECURE
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            windowManager.updateViewLayout(view, layout)
        }
    }

    private data class ConcealedWindow(val alpha: Float, val accessibility: Int, val secure: Boolean)

    private fun openSecuritySettings() {
        try {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) updateInteractiveWindow(true)
        refreshCalendar()
        RecurringExpenseWorker.schedule(applicationContext)
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        // Overview can keep drawing a live task while the activity is still resumed.
        updateInteractiveWindow(isTopResumedActivity)
    }

    override fun onPause() {
        updateInteractiveWindow(false)
        super.onPause()
    }

    private fun updateInteractiveWindow(interactive: Boolean) {
        hasInteractiveWindow = interactive
        applyAppLockWindowProtection(appLockViewModel.state.value.windowProtection(supportsRecentsProtection))
    }

    private fun refreshCalendar() {
        viewModel.refreshDate()
        budgetViewModel.refreshMonth()
        analyticsViewModel.refreshDate()
        forecastViewModel.refreshDate()
        recurringViewModel.refreshDate()
        BudgetAlertWorker.schedule(applicationContext)
    }
}
