package com.tracker.expensetracker.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.domain.model.AnalyticsDates
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.calculateSpendingAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(AndroidJUnit4::class)
class AnalyticsAccessibilityDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun keyboardCanSelectMonthCategoryAndDayWithLargeText() {
        val january = LocalDate.of(2024, 1, 31)
        val february = LocalDate.of(2024, 2, 1)
        val dates = AnalyticsDates(january, february)
        val expenses = listOf(
            Expense(id = 1, title = "Dinner", amount = 40.0, category = ExpenseCategory.FOOD, date = january),
            Expense(id = 2, title = "Train", amount = 10.0, category = ExpenseCategory.TRANSPORT, date = february)
        )
        val spending = calculateSpendingAnalytics(expenses, dates)
        var opened: AnalyticsTransactionFilter? = null
        compose.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.8f)) {
                MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        AnalyticsScreen(
                            state = AnalyticsUiState(range = null, dates = dates, spending = spending),
                            currency = AppCurrency.INR,
                            onRangeSelected = {},
                            onCustomDatesSelected = {},
                            onViewTransactions = { opened = it },
                            modifier = Modifier.fillMaxSize().testTag("analytics")
                        )
                    }
                }
            }
        }
        val list = compose.onNodeWithTag("analytics")
        compose.onNodeWithText("Date range:", substring = true).assertIsDisplayed()
        list.performScrollToNode(hasText("Monthly spending"))
        compose.onNodeWithText("Monthly spending").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val januaryBar = compose.onNodeWithContentDescription("January 2024", substring = true)
        // Android 8 stays in touch mode until it receives a hardware-navigation key.
        compose.onRoot().performKeyInput { pressKey(Key.Tab) }
        januaryBar.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        januaryBar.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        januaryBar.assertIsSelected()
        compose.onNodeWithText("Selected month: January 2024", substring = true).assertExists()
        januaryBar.performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithContentDescription("February 2024", substring = true).assertIsFocused()
        list.performScrollToNode(hasText("View month transactions"))
        compose.onNodeWithText("View month transactions").performClick()
        compose.runOnIdle { assertEquals(AnalyticsTransactionFilter(AnalyticsDates(january, january)), opened) }

        list.performScrollToNode(hasText("Transportation"))
        val transportation = compose.onNodeWithText("Transportation")
        transportation.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        transportation.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        transportation.assertIsSelected()
        list.performScrollToNode(hasText("Selected category: Transportation", substring = true))
        compose.onNodeWithText("Selected category: Transportation", substring = true).assertExists()
        list.performScrollToNode(hasText("View category transactions"))
        compose.onNodeWithText("View category transactions").performClick()
        compose.runOnIdle { assertEquals(AnalyticsTransactionFilter(dates, ExpenseCategory.TRANSPORT), opened) }

        list.performScrollToNode(hasText("Previous day"))
        val previous = compose.onNodeWithText("Previous day")
        previous.performScrollTo().assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        previous.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Next day").assertIsEnabled()
        list.performScrollToNode(hasText("View day transactions"))
        compose.onNodeWithText("View day transactions").performClick()
        compose.runOnIdle { assertEquals(AnalyticsTransactionFilter(AnalyticsDates(january, january)), opened) }
    }

    @Test
    fun sameDayCustomRangeCanBeAppliedWithInrTotals() {
        val leapDay = LocalDate.of(2024, 2, 29)
        val dates = AnalyticsDates(leapDay, leapDay)
        val expenses = listOf(
            Expense(id = 1, title = "Dinner", amount = 40.0, category = ExpenseCategory.FOOD, date = leapDay)
        )
        val selected = mutableStateOf(AnalyticsUiState(dates = dates, spending = calculateSpendingAnalytics(expenses, dates)))
        val locale = Locale.FRANCE
        val expectedDate = leapDay.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        compose.setContent {
            val localized = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
            CompositionLocalProvider(LocalConfiguration provides localized) {
                MaterialTheme {
                    AnalyticsScreen(
                        state = selected.value,
                        currency = AppCurrency.INR,
                        onRangeSelected = {},
                        onCustomDatesSelected = { selected.value = selected.value.copy(range = null, dates = it) },
                        onViewTransactions = {},
                        modifier = Modifier.fillMaxSize().testTag("analytics")
                    )
                }
            }
        }
        compose.onNodeWithText("Date range: $expectedDate").assertIsDisplayed()
        compose.onNodeWithText("Custom dates").performClick()
        compose.onNodeWithText("Apply dates").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(null, selected.value.range)
            assertEquals(dates, selected.value.dates)
        }
        compose.onNodeWithTag("analytics").performScrollToNode(hasText("₹", substring = true))
        compose.onAllNodes(hasText("₹", substring = true), useUnmergedTree = true)[0].assertExists()
    }

    @Test
    fun defaultThemesKeepBarsAndTrendDistinctFromTheirBackgrounds() {
        for (scheme in listOf(lightColorScheme(), darkColorScheme())) {
            assertTrue(contrast(scheme.primary, scheme.surfaceVariant) >= 3f)
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.surfaceVariant) >= 3f)
            assertTrue(contrast(scheme.primary, scheme.surface) >= 3f)
        }
    }

    private fun contrast(first: Color, second: Color): Float {
        val lighter = maxOf(first.luminance(), second.luminance())
        val darker = minOf(first.luminance(), second.luminance())
        return (lighter + .05f) / (darker + .05f)
    }
}
