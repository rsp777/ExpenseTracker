package com.tracker.expensetracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class AmountInputTest {
    @Test
    fun acceptsLocalizedDecimalAndExistingDotInput() {
        assertEquals(12.5, parsePositiveAmount("12,50", Locale.GERMANY))
        assertEquals(12.5, parsePositiveAmount("12,50", Locale.US))
        assertEquals(12.5, parsePositiveAmount(" 12.50 ", Locale.US))
        assertEquals(0.5, parsePositiveAmount(".5", Locale.GERMANY))
        assertEquals(0.00001, parsePositiveAmount("0.00001", Locale.GERMANY))
        assertEquals(12.5, parsePositiveAmount("١٢٫٥٠", Locale.forLanguageTag("ar-EG")))
    }

    @Test
    fun rejectsInvalidAndAmbiguousAmounts() {
        for (input in listOf("", "0,00", "-12,50", "12,5,0", "1,234.50", "1 234,50", "NaN", "Infinity", "1e3")) {
            assertNull(input, parsePositiveAmount(input, Locale.GERMANY))
        }
        assertNull(parsePositiveAmount("1,234", Locale.US))
        assertEquals(1.234, parsePositiveAmount("1,234", Locale.GERMANY))
        assertNull(parsePositiveAmount("9".repeat(400), Locale.US))
    }
}
