package com.tracker.expensetracker.domain.model

import java.text.DecimalFormatSymbols
import java.util.Locale

private val plainDecimal = Regex("""[+]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")
private val ambiguousComma = Regex("""[+]?[1-9][0-9]{0,2},[0-9]{3}""")

internal fun parsePositiveAmount(input: String, locale: Locale): Double? {
    val decimalSeparator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    val digits = buildString {
        input.trim().forEach { character ->
            append(character.digitToIntOrNull()?.digitToChar() ?: character)
        }
    }

    // A single comma could be a thousands separator outside decimal-comma locales.
    if (decimalSeparator != ',' && ambiguousComma.matches(digits)) return null

    val decimal = digits.replace(',', '.').replace(decimalSeparator, '.')
    if (!plainDecimal.matches(decimal)) return null

    return decimal.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
}
