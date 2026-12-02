package com.tracker.expensetracker.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.CustomAppTheme
import com.tracker.expensetracker.domain.model.ThemeMode

@Composable
internal fun SettingsScreen(
    currency: AppCurrency,
    theme: CustomAppTheme,
    themeMode: ThemeMode,
    onOpenCurrency: () -> Unit,
    onOpenAppearance: () -> Unit,
    appLockSettings: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            SettingsItem(
                label = stringResource(R.string.settings_currency),
                summary = currency.displayName,
                icon = Icons.Default.Payments,
                onClick = onOpenCurrency,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingsItem(
                label = stringResource(R.string.settings_appearance),
                summary = stringResource(
                    R.string.settings_appearance_summary, theme.displayName, themeMode.displayName
                ),
                icon = Icons.Default.Palette,
                onClick = onOpenAppearance,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            appLockSettings()
        }
    }
}

@Composable
internal fun SettingsItem(
    label: String,
    summary: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(summary) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).animateContentSize(),
    )
}
