package com.tracker.expensetracker.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.Executor

class RecurringCalendarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                val pending = goAsync()
                RecurringExpenseWorker.afterScheduleChange(context).result.addListener(
                    pending::finish,
                    Executor { it.run() },
                )
            }
        }
    }
}
