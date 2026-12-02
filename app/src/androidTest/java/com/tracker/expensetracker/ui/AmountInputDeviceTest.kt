package com.tracker.expensetracker.ui

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tracker.expensetracker.domain.model.AppCurrency
import com.tracker.expensetracker.domain.model.Expense
import com.tracker.expensetracker.domain.model.ExpenseCategory
import com.tracker.expensetracker.ui.components.AddEditExpenseSheet
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class AmountInputDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun expenseEditorSavesDecimalCommaAmount() {
        var savedAmount: Double? = null
        val existing = Expense(
            title = "Test expense",
            amount = 5.0,
            category = ExpenseCategory.FOOD,
            date = LocalDate.of(2026, 1, 1),
        )
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.GERMANY) }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MaterialTheme {
                    AddEditExpenseSheet(
                        expenseToEdit = existing,
                        categories = listOf(ExpenseCategory.FOOD),
                        currency = AppCurrency.EUR,
                        onDismiss = {},
                        onOpenAddCategory = null,
                        onSave = { _, amount, _, _, _ -> savedAmount = amount },
                    )
                }
            }
        }

        compose.onNodeWithText("Amount (€)").performTextReplacement("12,50")
        compose.onNodeWithText("Save Changes").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(12.5, savedAmount) }
    }

    @Test
    fun budgetEditorSavesDecimalCommaFromAnAlternateKeyboard() {
        var savedAmount: Double? = null
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.US) }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MaterialTheme {
                    BudgetScreen(
                        state = BudgetUiState(currency = AppCurrency.EUR),
                        onSave = { _, amount -> savedAmount = amount; true },
                        onRemove = { false },
                    )
                }
            }
        }

        compose.onNodeWithText("Set monthly limit").performClick()
        compose.onNodeWithText("Monthly limit (€)").performTextReplacement("12,50")
        compose.onNodeWithText("Save limit").performClick()
        compose.runOnIdle { assertEquals(12.5, savedAmount) }
    }
}
