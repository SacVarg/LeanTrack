package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Nutrition

sealed interface ConsumptionInput {
    /** Amount in grams (or ml for liquids). */
    data class Grams(val grams: Double) : ConsumptionInput
    /** Amount in millilitres (treated as 1 ml ≈ 1 g, documented limitation). */
    data class Milliliters(val ml: Double) : ConsumptionInput
    /** Number of servings; [servingGrams] is the weight of one serving. */
    data class Servings(val count: Double, val servingGrams: Double) : ConsumptionInput
    /** Percentage of a pack; [netGrams] is the net weight/volume of a full pack. */
    data class PercentOfPack(val percent: Double, val netGrams: Double) : ConsumptionInput
}

enum class ConsumptionUnit(val label: String) {
    GRAMS("grams"),
    MILLILITERS("ml"),
    SERVINGS("servings"),
    PERCENT_PACK("% of pack"),
}

data class ConsumptionResult(
    val grams: Double,
    val factor: Double,
    val nutrition: Nutrition,
    /** Equivalent number of servings, when serving weight is known. */
    val servings: Double?,
    val valid: Boolean,
    val error: String? = null,
)

/**
 * Converts a user-chosen consumption amount into grams and scales per-100 nutrition accordingly.
 * This is the same maths used by the diary (servings, grams, % of pack) and the label scanner.
 */
object ConsumptionCalculator {
    fun compute(
        nutritionPer100: Nutrition,
        basis: String,
        input: ConsumptionInput,
        servingGrams: Double? = null,
    ): ConsumptionResult {
        val grams: Double = when (input) {
            is ConsumptionInput.Grams -> input.grams
            is ConsumptionInput.Milliliters -> input.ml
            is ConsumptionInput.Servings -> input.count * input.servingGrams
            is ConsumptionInput.PercentOfPack -> input.netGrams * input.percent / 100.0
        }
        if (grams.isNaN() || grams <= 0.0 || grams > 100_000.0) {
            return ConsumptionResult(0.0, 0.0, Nutrition.ZERO, null, valid = false, error = "Enter an amount greater than zero.")
        }
        val factor = grams / 100.0
        val unitServing = servingGrams?.takeIf { it > 0 }
        val servings = if (input is ConsumptionInput.Servings) input.count else unitServing?.let { grams / it }
        return ConsumptionResult(
            grams = grams,
            factor = factor,
            nutrition = nutritionPer100.scaled(factor),
            servings = servings,
            valid = true,
        )
    }

    /** Diary helper: quantity from a serving count and serving weight in the food's basis unit. */
    fun gramsForServings(count: Double, servingGrams: Double): Double = count * servingGrams

    /** Diary helper: how many servings a gram amount represents. */
    fun servingsForGrams(grams: Double, servingGrams: Double): Double =
        if (servingGrams > 0) grams / servingGrams else 0.0
}
