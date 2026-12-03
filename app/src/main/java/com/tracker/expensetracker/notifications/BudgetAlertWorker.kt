package com.tracker.expensetracker.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.MainActivity
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.BudgetAlertLevel
import com.tracker.expensetracker.domain.model.calculateBudgetProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.YearMonth
import java.util.concurrent.TimeUnit

class BudgetAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = workLock.withLock { checkAlerts() }

    private suspend fun checkAlerts(): Result {
        if (!canPost(applicationContext)) return Result.success()
        val app = applicationContext as ExpenseTrackerApplication
        val month = YearMonth.now()
        val settings = app.container.budgetAlertPreferences
        val reachedThresholds = try {
            val limits = app.container.budgetRepository.observeLimits().first()
            if (limits.isEmpty()) return Result.success()
            val expenses = app.container.expenseRepository
                .getExpensesByDateRange(month.atDay(1), month.atEndOfMonth()).first()
            calculateBudgetProgress(month, limits, expenses, settings.currentThresholds())
                .filter { it.alertLevel != null }
        } catch (_: SQLiteException) {
            return if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
        if (reachedThresholds.isEmpty()) return Result.success()

        val manager = app.getSystemService(NotificationManager::class.java) ?: return Result.success()
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                app.getString(R.string.budget_alert_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        val openApp = PendingIntent.getActivity(
            app,
            0,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        for (budget in reachedThresholds) {
            val level = budget.alertLevel ?: continue
            val scope = budget.limit.categoryId
            if (!settings.shouldNotify(month, scope, level)) continue
            if (!canPost(app)) break

            val title = when (level) {
                BudgetAlertLevel.NEAR_LIMIT ->
                    if (scope == null) R.string.budget_near_monthly else R.string.budget_near_category
                BudgetAlertLevel.LIMIT ->
                    if (scope == null) R.string.budget_limit_monthly else R.string.budget_limit_category
            }
            val notification = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(app.getString(title))
                .setContentText(app.getString(R.string.budget_alert_body))
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build()
            try {
                // A stable tag keeps a retry from producing a second copy.
                manager.notify(settings.notificationTag(month, scope, level), NOTIFICATION_ID, notification)
                settings.recordAlert(month, scope, level)
            } catch (_: SecurityException) {
                // Permission can be revoked between the check and posting.
                break
            }
        }
        return Result.success()
    }

    companion object {
        const val CHANNEL_ID = "budget_alerts"
        private const val NOTIFICATION_ID = 1
        private val workLock = Mutex()

        fun canPost(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return false

            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        fun schedule(context: Context) {
            if (!canPost(context)) return
            val workManager = WorkManager.getInstance(context)
            workManager.enqueueUniquePeriodicWork(
                "budget_alerts_daily",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BudgetAlertWorker>(1, TimeUnit.DAYS).build(),
            )
            workManager.enqueueUniqueWork(
                "budget_alerts",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<BudgetAlertWorker>().build(),
            )
        }
    }
}
