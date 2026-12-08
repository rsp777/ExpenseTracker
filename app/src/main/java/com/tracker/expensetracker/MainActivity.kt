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
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.tracker.expensetracker.ui.RecurringExpensesViewModel
import com.tracker.expensetracker.ui.theme.ExpenseTrackerTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val viewModel: ExpenseViewModel by viewModels { ExpenseViewModel.Factory }
    private val budgetViewModel: BudgetViewModel by viewModels { BudgetViewModel.Factory }
    private val analyticsViewModel: AnalyticsViewModel by viewModels { AnalyticsViewModel.Factory }
    private val dataBackupViewModel: DataBackupViewModel by viewModels { DataBackupViewModel.Factory }
    private val appLockViewModel: AppLockViewModel by viewModels()
    private var hasInteractiveWindow by mutableStateOf(false)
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
                    obscureContent = !hasInteractiveWindow && lockState.session.isEnabled,
                    onUnlock = { appLockPrompt.authenticate(AppLockAuthentication.UNLOCK) },
                    onOpenSecuritySettings = ::openSecuritySettings,
                ) {
                    ExpenseScreen(
                        viewModel = viewModel,
                        budgetViewModel = budgetViewModel,
                        analyticsViewModel = analyticsViewModel,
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
        if (protection.blockCapture || (protection.hideRecents && !hasInteractiveWindow)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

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
        recurringViewModel.refreshDate()
        BudgetAlertWorker.schedule(applicationContext)
    }
}
