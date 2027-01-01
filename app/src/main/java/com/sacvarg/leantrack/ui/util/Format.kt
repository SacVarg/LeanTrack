package com.sacvarg.leantrack.ui.util

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Format {
    fun kcal(value: Double): String = "${value.roundToInt()} kcal"
    fun kcalShort(value: Double): String = value.roundToInt().toString()

    /** Grams/millilitres with adaptive precision (at most one decimal below 100). */
    fun grams(value: Double): String = when {
        value.isNaN() -> "—"
        abs(value) >= 100 -> value.roundToInt().toString()
        abs(value - value.roundToInt()) < 0.05 -> value.roundToInt().toString()
        else -> String.format(Locale.US, "%.1f", value)
    }

    fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)

    fun signed(value: Double, decimals: Int = 1): String {
        val f = if (decimals == 1) "%.1f" else "%.2f"
        val text = String.format(Locale.US, f, value)
        return if (value > 0) "+$text" else text
    }

    fun weight(value: Double): String = String.format(Locale.US, "%.1f kg", value)

    fun ml(value: Int): String = if (value >= 1000) String.format(Locale.US, "%.2f L", value / 1000.0) else "$value ml"

    fun percent(fraction: Float): String = "${(fraction * 100).roundToInt()}%"

    fun dateMedium(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))
    fun dateLong(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault()))
    fun dateShort(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))

    fun relativeDay(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        today.plusDays(1) -> "Tomorrow"
        else -> dateMedium(date)
    }

    fun dateFromIso(iso: String?): LocalDate? = runCatching { iso?.let { LocalDate.parse(it) } }.getOrNull()
}
