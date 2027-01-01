package com.tracker.expensetracker.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.domain.model.ForecastMethod
import com.tracker.expensetracker.domain.model.buildSpendingForecast
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ForecastHistoryDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun historyIsAvailableWhenOnlyThePartialStartingMonthHasTransactions() {
        val method = ForecastMethod.MOVING_AVERAGE
        val forecast = buildSpendingForecast(
            listOf(Expense(title = "Synthetic", amount = 10.0, category = ExpenseCategory.FOOD,
                date = LocalDate.of(2027, 4, 30))),
            emptyList(), LocalDate.of(2027, 7, 1), method,
        )
        val currency = AppCurrency.USD
        compose.setContent {
            ForecastScreen(ForecastUiState(method, forecast, null), currency, onMethodSelected = {})
        }

        compose.onNodeWithText("Show monthly history").performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        val zero = currency.format(BigDecimal.ZERO)
        for (row in listOf(
            "Mar 2027 · No records yet",
            "Apr 2027 · Partial starting month, excluded",
            "May 2027 · $zero",
            "Jun 2027 · $zero",
        )) {
            list.performScrollToNode(hasText(row))
            compose.onNodeWithText(row).assertIsDisplayed()
        }
    }
}
