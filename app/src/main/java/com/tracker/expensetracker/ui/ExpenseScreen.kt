package com.tracker.expensetracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.expensetracker.R
import com.tracker.expensetracker.ui.components.*

private enum class ExpenseTab(val label: Int, val title: Int, val icon: ImageVector) {
    HOME(R.string.navigation_home, R.string.dashboard_title, Icons.Default.Home),
    ANALYTICS(R.string.navigation_analytics, R.string.navigation_analytics, Icons.AutoMirrored.Filled.ShowChart),
    BUDGETS(R.string.navigation_budgets, R.string.navigation_budgets, Icons.Default.AccountBalanceWallet),
    RECURRING(R.string.recurring_navigation, R.string.recurring_screen_title, Icons.Default.Repeat),
    SETTINGS(R.string.navigation_settings, R.string.navigation_settings, Icons.Default.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpenseScreen(
    viewModel: ExpenseViewModel,
    budgetViewModel: BudgetViewModel,
    analyticsViewModel: AnalyticsViewModel,
    forecastViewModel: ForecastViewModel,
    dataBackupViewModel: DataBackupViewModel,
    recurringViewModel: RecurringExpensesViewModel,
    modifier: Modifier = Modifier,
    appLockSettings: @Composable () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val budgetState by budgetViewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(ExpenseTab.HOME) }
    var forecastOpen by rememberSaveable { mutableStateOf(false) }
    val showingForecast = selectedTab == ExpenseTab.ANALYTICS && forecastOpen
    val dashboardScroll = rememberLazyListState()
    val analyticsCharts = rememberSaveableStateHolder()
    BackHandler(enabled = selectedTab != ExpenseTab.HOME) { selectedTab = ExpenseTab.HOME }
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val newExpenseLabel = "New Expense"

    LaunchedEffect(uiState.userMessage) {
        uiState.userMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.onUserMessageShown()
        }
    }

    ExpenseNavigationLayout(
        selectedTab = selectedTab,
        onNavigate = { tab ->
            focusManager.clearFocus()
            if (tab != selectedTab) forecastOpen = false
            selectedTab = tab
        },
        modifier = modifier,
    ) { contentModifier, bottomBar ->
        Scaffold(
            modifier = contentModifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(selectedTab.title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (selectedTab == ExpenseTab.ANALYTICS && !showingForecast) {
                            TextButton(onClick = { forecastOpen = true }) {
                                Text(stringResource(R.string.forecast_action))
                            }
                        }
                        IconButton(onClick = viewModel::onOpenCategoryManager) {
                            Icon(
                                imageVector = Icons.Default.Category,
                                contentDescription = "Manage categories",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        DataBackupActions(dataBackupViewModel)
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            },
            bottomBar = bottomBar,
            floatingActionButton = {
                if (selectedTab == ExpenseTab.HOME) {
                    ExtendedFloatingActionButton(
                        onClick = viewModel::onOpenAddExpense,
                        modifier = Modifier.semantics { contentDescription = newExpenseLabel },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(20.dp),
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null
                            )
                        },
                        text = {
                            Text(
                                text = newExpenseLabel,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            if (selectedTab == ExpenseTab.BUDGETS) {
                BudgetScreen(
                    state = budgetState,
                    onSave = budgetViewModel::saveLimit,
                    onRemove = budgetViewModel::removeLimit,
                    onSaveAlertThresholds = budgetViewModel::saveAlertThresholds,
                    modifier = Modifier.fillMaxSize().padding(innerPadding)
                )
            } else if (showingForecast) {
                BackHandler { forecastOpen = false }
                val forecast by forecastViewModel.state.collectAsStateWithLifecycle()
                ForecastScreen(
                    state = forecast,
                    currency = uiState.currency,
                    onMethodSelected = forecastViewModel::selectMethod,
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                )
            } else if (selectedTab == ExpenseTab.ANALYTICS) {
                val analytics by analyticsViewModel.state.collectAsStateWithLifecycle()
                val transactions by analyticsViewModel.transactions.collectAsStateWithLifecycle()
                val contentModifier = Modifier.fillMaxSize().padding(innerPadding)
                val selectedTransactions = transactions
                if (selectedTransactions != null) {
                    BackHandler(onBack = analyticsViewModel::closeTransactions)
                    AnalyticsTransactionList(
                        transactions = selectedTransactions,
                        currency = uiState.currency,
                        onBack = analyticsViewModel::closeTransactions,
                        modifier = contentModifier
                    )
                } else {
                    analyticsCharts.SaveableStateProvider("analytics_charts") {
                        AnalyticsScreen(
                            state = analytics,
                            currency = uiState.currency,
                            onRangeSelected = analyticsViewModel::onRangeSelected,
                            onCustomDatesSelected = analyticsViewModel::onCustomDatesSelected,
                            onViewTransactions = analyticsViewModel::openTransactions,
                            modifier = contentModifier
                        )
                    }
                }
            } else if (selectedTab == ExpenseTab.RECURRING) {
                RecurringExpensesScreen(
                    viewModel = recurringViewModel,
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                )
            } else if (selectedTab == ExpenseTab.SETTINGS) {
                SettingsScreen(
                    currency = uiState.currency,
                    theme = uiState.theme,
                    themeMode = uiState.themeMode,
                    onOpenCurrency = viewModel::onOpenCurrencyDialog,
                    onOpenAppearance = viewModel::onOpenThemeDialog,
                    appLockSettings = appLockSettings,
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                )
            } else {
                LazyColumn(
                    state = dashboardScroll,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)
                ) {
                    item {
                        SummaryCard(
                            summary = uiState.summary,
                            currency = uiState.currency
                        )
                    }

                    budgetState.progress.firstOrNull { it.limit.categoryId == null }?.let { budget ->
                        item {
                            BudgetProgressBar("Monthly budget", budget, budgetState.currency)
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = uiState.searchQuery,
                                onValueChange = viewModel::onSearchQueryChanged,
                                label = { Text("Search titles and notes") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                            FilterChipRow(
                                currentFilter = uiState.filter,
                                selectedCategory = uiState.selectedCategory,
                                categories = uiState.categories,
                                onDateFilterSelected = viewModel::onDateFilterSelected,
                                onCategoryFilterSelected = viewModel::onCategoryFilterSelected
                            )
                            if (uiState.hasActiveFilters) {
                                TextButton(onClick = viewModel::onClearFilters) { Text("Clear filters") }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Transactions",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = pluralStringResource(
                                    R.plurals.transaction_entries,
                                    uiState.expenses.size,
                                    uiState.expenses.size
                                ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (uiState.expenses.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (uiState.hasActiveFilters) "No matching expenses" else "No expenses recorded",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.expenses,
                            key = { it.id }
                        ) { expense ->
                            ExpenseItemCard(
                                expense = expense,
                                currency = uiState.currency,
                                onClick = { viewModel.onOpenEditExpense(expense) },
                                onDelete = { viewModel.onDeleteExpense(expense) }
                            )
                        }
                    }

                }
            }

            if (uiState.isAddEditSheetOpen) {
                AddEditExpenseSheet(
                    expenseToEdit = uiState.editingExpense,
                    storageFull = uiState.isExpenseStorageFull,
                    categories = uiState.categories,
                    currency = uiState.currency,
                    onDismiss = { viewModel.onDismissSheet() },
                    onOpenAddCategory = { viewModel.onOpenAddCategory() },
                    onSave = { title, amount, category, date, notes ->
                        viewModel.onSaveExpense(title, amount, category, date, notes)
                    }
                )
            }

            if (uiState.isCurrencyDialogVisible) {
                CurrencySelectionDialog(
                    currentCurrency = uiState.currency,
                    onCurrencySelected = { viewModel.onSelectCurrency(it) },
                    onDismiss = { viewModel.onDismissCurrencyDialog() }
                )
            }

            val categoryEditor = uiState.categoryEditor
            if (categoryEditor != null) {
                CategoryEditorDialog(
                    state = categoryEditor,
                    onNameChanged = viewModel::onCategoryNameChanged,
                    onSave = viewModel::onSaveCategory,
                    onDismiss = viewModel::onDismissCategoryEditor
                )
            } else if (uiState.isCategoryManagerVisible) {
                CategoryManagerDialog(
                    categories = uiState.categories.filterNot { it.isBuiltIn },
                    onAdd = viewModel::onOpenAddCategory,
                    onEdit = viewModel::onOpenEditCategory,
                    onSetArchived = viewModel::onSetCategoryArchived,
                    onDismiss = viewModel::onDismissCategoryManager
                )
            }

            if (uiState.isThemeDialogVisible) {
                ThemeSelectionDialog(
                    currentTheme = uiState.theme,
                    currentMode = uiState.themeMode,
                    onThemeSelected = { viewModel.onSelectTheme(it) },
                    onModeSelected = { viewModel.onSelectThemeMode(it) },
                    onDismiss = { viewModel.onDismissThemeDialog() }
                )
            }
        }
    }
}

@Composable
private fun ExpenseNavigationLayout(
    selectedTab: ExpenseTab,
    onNavigate: (ExpenseTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier, @Composable () -> Unit) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val showRail = maxWidth >= 600.dp
        val showAllLabels = maxWidth >= 360.dp && LocalDensity.current.fontScale < 1.3f

        Row(Modifier.fillMaxSize()) {
            if (showRail) {
                NavigationRail {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ExpenseTab.entries.forEach { tab ->
                            val label = stringResource(tab.label)
                            NavigationRailItem(
                                selected = tab == selectedTab,
                                onClick = { onNavigate(tab) },
                                icon = { Icon(tab.icon, contentDescription = null) },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            }

            content(Modifier.weight(1f).fillMaxHeight()) {
                if (!showRail) {
                    NavigationBar {
                        ExpenseTab.entries.forEach { tab ->
                            val label = stringResource(tab.label)
                            val selected = tab == selectedTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onNavigate(tab) },
                                icon = {
                                    Icon(
                                        tab.icon,
                                        contentDescription = if (showAllLabels || selected) null else label,
                                    )
                                },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                alwaysShowLabel = showAllLabels,
                            )
                        }
                    }
                }
            }
        }
    }
}
