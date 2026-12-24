package com.tracker.expensetracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tracker.expensetracker.R
import com.tracker.expensetracker.domain.model.AnalyticsDates
import com.tracker.expensetracker.domain.model.AnalyticsRange
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.CategorySpending
import com.tracker.expensetracker.domain.model.SpendingPoint
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyticsScreen(
    state: AnalyticsUiState,
    currency: AppCurrency,
    onRangeSelected: (AnalyticsRange) -> Unit,
    onCustomDatesSelected: (AnalyticsDates) -> Unit,
    onViewTransactions: (AnalyticsTransactionFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val spending = state.spending
    val dates = state.dates
    if (showDatePicker && dates != null) {
        AnalyticsDateDialog(
            dates = dates,
            onApply = {
                onCustomDatesSelected(it)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            FlowRow(
                Modifier.fillMaxWidth().focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnalyticsRange.entries.forEach { range ->
                    FilterChip(
                        selected = state.range == range,
                        onClick = { onRangeSelected(range) },
                        label = { Text(range.label) }
                    )
                }
                FilterChip(
                    selected = state.range == null,
                    onClick = { showDatePicker = true },
                    enabled = dates != null,
                    label = { Text(stringResource(R.string.analytics_custom_dates)) }
                )
            }
            if (dates != null) {
                Text(
                    stringResource(R.string.analytics_active_range, analyticsDateLabel(dates)),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        if (spending == null || dates == null) {
            item { Text("Loading spending…") }
        } else if (spending.categories.isEmpty()) {
            item { Text("No spending in this period", style = MaterialTheme.typography.bodyLarge) }
        } else {
            item {
                AnalyticsCard("Total spending") {
                    Text(currency.format(spending.total), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.analytics_daily_average, currency.format(spending.dailyAverage)))
                }
            }
            item {
                AnalyticsCard("Monthly spending") {
                    MonthlyBars(spending.months, currency) { month ->
                        val monthDates = AnalyticsDates(
                            maxOf(dates.start, month.atDay(1)),
                            minOf(dates.end, month.atEndOfMonth())
                        )
                        onViewTransactions(AnalyticsTransactionFilter(monthDates))
                    }
                }
            }
            item {
                AnalyticsCard("Spending by category") {
                    CategoryBreakdown(spending.categories, spending.total, currency) { selected ->
                        onViewTransactions(AnalyticsTransactionFilter(dates, selected.category))
                    }
                }
            }
            item {
                AnalyticsCard("Daily spending") {
                    DailyTrend(spending.days, currency) { day ->
                        onViewTransactions(AnalyticsTransactionFilter(AnalyticsDates(day, day)))
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun MonthlyBars(
    points: List<SpendingPoint<YearMonth>>,
    currency: AppCurrency,
    onViewMonth: (YearMonth) -> Unit
) {
    var selectedIndex by rememberSaveable(points.first().period.toString(), points.last().period.toString()) {
        mutableIntStateOf(points.lastIndex)
    }
    val max = remember(points) { points.maxOf { it.amount } }
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.surfaceVariant
    val locale = LocalConfiguration.current.locales[0]
    val shortMonth = DateTimeFormatter.ofPattern("LLL", locale)
    val monthPattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMM")
    val fullMonth = DateTimeFormatter.ofPattern(monthPattern, locale)
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        itemsIndexed(points, key = { _, point -> point.period.toString() }) { index, point ->
            val selected = index == selectedIndex
            val description = stringResource(
                R.string.analytics_detail,
                point.period.atDay(1).format(fullMonth),
                currency.format(point.amount)
            )
            Column(
                Modifier.width(56.dp)
                    .selectable(selected, role = Role.RadioButton, onClick = { selectedIndex = index })
                    .semantics { contentDescription = description }
                    .padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.width(24.dp).height(96.dp).background(track, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(chartFraction(point.amount, max))
                            .background(if (selected) active else inactive, RoundedCornerShape(6.dp))
                    )
                }
                Text(
                    point.period.format(shortMonth),
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelMedium
                )
                RadioButton(selected = selected, onClick = null, modifier = Modifier.size(20.dp))
            }
        }
    }
    val detail = points[selectedIndex.coerceIn(points.indices)]
    ChartSelection(R.string.analytics_selected_month, detail.period.atDay(1).format(fullMonth), currency.format(detail.amount))
    Text("Totals include days within the selected range.", style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = { onViewMonth(detail.period) }) {
        Text(stringResource(R.string.analytics_month_transactions))
    }
}

@Composable
private fun CategoryBreakdown(
    categories: List<CategorySpending>,
    total: BigDecimal,
    currency: AppCurrency,
    onViewCategory: (CategorySpending) -> Unit
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = categories.firstOrNull { it.category.id == selectedId }
    val circleWeights = remember(categories, total) { categories.map { chartFraction(it.amount, total) } }
    val onArcSelected = { index: Int ->
        val id = categories[index].category.id
        selectedId = if (selectedId == id) null else id
    }

    val chartDescription = stringResource(R.string.analytics_category_chart_description)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.size(176.dp)
                .semantics {
                    role = Role.Image
                    contentDescription = chartDescription
                }
                .pointerInput(categories, circleWeights, selectedId) {
                    detectTapGestures { point ->
                        val x = point.x - size.width / 2f
                        val y = point.y - size.height / 2f
                        val radius = minOf(size.width, size.height) / 2f
                        val distance = hypot(x, y)
                        if (distance in (radius * 0.68f)..radius) {
                            val portion = ((Math.toDegrees(atan2(y, x).toDouble()) + 450.0) % 360.0) / 360.0
                            var boundary = 0f
                            val index = circleWeights.indexOfFirst { weight ->
                                boundary += weight
                                portion < boundary
                            }
                            onArcSelected(if (index >= 0) index else categories.lastIndex)
                        }
                    }
                }
        ) {
            val stroke = size.minDimension * 0.16f
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            var start = -90f
            categories.forEachIndexed { index, spending ->
                val sweep = if (index == categories.lastIndex) 270f - start else circleWeights[index] * 360f
                drawArc(
                    color = Color(spending.category.colorHex).copy(
                        alpha = if (selected == null || spending.category.id == selectedId) 1f else 0.30f
                    ),
                    startAngle = start,
                    sweepAngle = sweep.coerceAtLeast(0f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke)
                )
                start += sweep
            }
        }
        Text(
            currency.format(selected?.amount ?: total),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(104.dp).clearAndSetSemantics {},
            textAlign = TextAlign.Center
        )
    }

    val selectedLabel = selected?.category?.displayName ?: stringResource(R.string.analytics_all_categories)
    ChartSelection(R.string.analytics_selected_category, selectedLabel, currency.format(selected?.amount ?: total))

    Column(Modifier.selectableGroup().focusGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        categories.forEachIndexed { index, spending ->
            val color = Color(spending.category.colorHex)
            Row(
                Modifier.fillMaxWidth()
                    .selectable(
                        selected = spending.category.id == selectedId,
                        role = Role.RadioButton,
                        onClick = { onArcSelected(index) }
                    )
                    .heightIn(min = 48.dp)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(12.dp).background(color, CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(spending.category.displayName)
                    Text(currency.format(spending.amount), style = MaterialTheme.typography.bodyMedium)
                }
                RadioButton(selected = spending.category.id == selectedId, onClick = null, modifier = Modifier.size(20.dp))
            }
        }
    }
    if (selected != null) {
        TextButton(onClick = { onViewCategory(selected) }) {
            Text(stringResource(R.string.analytics_category_transactions))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyTrend(
    points: List<SpendingPoint<LocalDate>>,
    currency: AppCurrency,
    onViewDay: (LocalDate) -> Unit
) {
    var selectedIndex by rememberSaveable(points.first().period.toString(), points.last().period.toString()) {
        mutableIntStateOf(points.lastIndex)
    }
    val selected = selectedIndex.coerceIn(points.indices)
    val max = remember(points) { points.maxOf { it.amount } }
    val line = MaterialTheme.colorScheme.primary
    val guides = MaterialTheme.colorScheme.outlineVariant
    val fractions = remember(points, max) { points.map { chartFraction(it.amount, max) } }

    val locale = LocalConfiguration.current.locales[0]
    val shortPattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd")
    val shortDay = DateTimeFormatter.ofPattern(shortPattern, locale)
    val detailDate = analyticsDateFormatter()
    val chartDescription = stringResource(R.string.analytics_daily_chart_description)
    Text(stringResource(R.string.analytics_peak_day, currency.format(max)), style = MaterialTheme.typography.bodyMedium)
    Canvas(
        Modifier.fillMaxWidth().height(104.dp)
            .semantics {
                role = Role.Image
                contentDescription = chartDescription
            }
            .pointerInput(points) {
                detectTapGestures { position ->
                    val inset = 5.dp.toPx()
                    val ratio = (position.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)
                    selectedIndex = (ratio * points.lastIndex).roundToInt().coerceIn(points.indices)
                }
            }
    ) {
        val padding = 5.dp.toPx()
        val usableWidth = (size.width - 2 * padding).coerceAtLeast(0f)
        val usableHeight = (size.height - 2 * padding).coerceAtLeast(0f)
        fun position(index: Int): Offset {
            val x = if (points.size == 1) size.width / 2 else padding + usableWidth * index / points.lastIndex
            return Offset(x, padding + usableHeight * (1f - fractions[index]))
        }
        listOf(0f, 0.5f, 1f).forEach { guide ->
            val y = padding + usableHeight * guide
            drawLine(guides, Offset(padding, y), Offset(size.width - padding, y))
        }
        val trend = Path()
        points.indices.forEach { index ->
            val point = position(index)
            if (index == 0) trend.moveTo(point.x, point.y) else trend.lineTo(point.x, point.y)
        }
        drawPath(trend, line, style = Stroke(2.dp.toPx()))
        drawCircle(line, radius = 4.dp.toPx(), center = position(selected))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(points.first().period.format(shortDay), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall)
        if (points.size > 1) {
            Text(points.last().period.format(shortDay), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall)
        }
    }
    val point = points[selected]
    ChartSelection(R.string.analytics_selected_day, point.period.format(detailDate), currency.format(point.amount))
    FlowRow(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = selected > 0, onClick = { selectedIndex = selected - 1 }) {
            Text(stringResource(R.string.analytics_previous_day))
        }
        TextButton(enabled = selected < points.lastIndex, onClick = { selectedIndex = selected + 1 }) {
            Text(stringResource(R.string.analytics_next_day))
        }
    }
    TextButton(onClick = { onViewDay(point.period) }) {
        Text(stringResource(R.string.analytics_day_transactions))
    }
}

private fun chartFraction(value: BigDecimal, max: BigDecimal): Float =
    if (max.signum() == 0) 0f else value.divide(max, MathContext.DECIMAL64).toFloat().coerceIn(0f, 1f)

@Composable
private fun ChartSelection(label: Int, period: String, amount: String) {
    Text(
        stringResource(label, period, amount),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium
    )
}
