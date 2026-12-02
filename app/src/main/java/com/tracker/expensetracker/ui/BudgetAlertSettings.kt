package com.tracker.expensetracker.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.tracker.expensetracker.R
import com.tracker.expensetracker.data.repository.BudgetAlertPreferences
import com.tracker.expensetracker.domain.model.BudgetAlertThresholds
import com.tracker.expensetracker.notifications.BudgetAlertWorker

private enum class BudgetPermissionPrompt { RATIONALE, SETTINGS }

@Composable
fun BudgetAlertSettings() {
    NotificationAccessSettings(
        label = "Budget alert settings",
        title = "Budget alerts",
        rationale = stringResource(R.string.budget_alert_permission_help),
        onGranted = BudgetAlertWorker::schedule,
    )
}

@Composable
internal fun BudgetAlertThresholdSettings(
    thresholds: BudgetAlertThresholds,
    onSave: (BudgetAlertThresholds) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var nearLimit by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }

    TextButton(onClick = {
        nearLimit = thresholds.nearLimitPercent.toString()
        limit = thresholds.limitPercent.toString()
        invalid = false
        editing = true
    }) {
        Text(stringResource(R.string.budget_alert_thresholds))
    }
    if (!editing) return

    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(stringResource(R.string.budget_alert_thresholds)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.budget_alert_threshold_help))
                OutlinedTextField(
                    value = nearLimit,
                    onValueChange = {
                        nearLimit = it
                        invalid = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.budget_near_percent)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = invalid,
                )
                OutlinedTextField(
                    value = limit,
                    onValueChange = {
                        limit = it
                        invalid = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.budget_limit_percent)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = invalid,
                )
                if (invalid) {
                    Text(
                        stringResource(R.string.budget_alert_threshold_error),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val updated = BudgetAlertThresholds.fromPercentages(
                    nearLimit.trim().toIntOrNull(),
                    limit.trim().toIntOrNull(),
                )
                if (updated == null) {
                    invalid = true
                } else {
                    onSave(updated)
                    editing = false
                }
            }) { Text(stringResource(R.string.budget_alert_threshold_save)) }
        },
        dismissButton = {
            TextButton(onClick = { editing = false }) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
internal fun NotificationAccessSettings(
    label: String,
    title: String,
    rationale: String,
    onGranted: (Context) -> Unit,
) {
    val activity = LocalActivity.current ?: return
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.POST_NOTIFICATIONS
    } else null
    val requests = activity.getSharedPreferences(BudgetAlertPreferences.PREFS_NAME, Context.MODE_PRIVATE)
    var prompt by rememberSaveable { mutableStateOf<BudgetPermissionPrompt?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            onGranted(activity)
        } else if (permission != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
            prompt = BudgetPermissionPrompt.SETTINGS
        }
    }

    val requestPermission = {
        if (permission != null) {
            requests.edit { putBoolean("permission_requested", true) }
            launcher.launch(permission)
        }
    }

    TextButton(onClick = {
        when {
            permission == null ||
                ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED -> {
                activity.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
                )
            }
            ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) -> {
                prompt = BudgetPermissionPrompt.RATIONALE
            }
            requests.getBoolean("permission_requested", false) -> {
                prompt = BudgetPermissionPrompt.SETTINGS
            }
            else -> requestPermission()
        }
    }) {
        Text(label)
    }

    prompt?.let { activePrompt ->
        val requestsAccess = activePrompt == BudgetPermissionPrompt.RATIONALE
        AlertDialog(
            onDismissRequest = { prompt = null },
            title = { Text(title) },
            text = { Text(rationale) },
            confirmButton = {
                TextButton(onClick = {
                    prompt = null
                    if (requestsAccess) {
                        requestPermission()
                    } else {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", activity.packageName, null)
                            )
                        )
                    }
                }) { Text(if (requestsAccess) "Continue" else "Open settings") }
            },
            dismissButton = { TextButton(onClick = { prompt = null }) { Text("Cancel") } }
        )
    }
}
