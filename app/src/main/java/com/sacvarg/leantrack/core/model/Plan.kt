package com.sacvarg.leantrack.core.model

import java.time.LocalDate

/** Result of the energy/macro calculator for a profile. */
data class EnergyPlan(
    val bmr: Double,
    val tdee: Double,
    val maintenanceKcal: Double,
    val targetKcal: Double,
    val deficitKcal: Double,
    val capped: Boolean,
    val floorApplied: Boolean,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
    val fiberG: Double,
    val saturatedFatLimitG: Double,
    val addedSugarLimitG: Double,
    val waterMl: Double,
    val sodiumLimitMg: Double,
    val estimatedWeeks: Double?,
    val targetDate: LocalDate?,
    val bmi: Double,
    val bmiCategory: String,
    val goalBmi: Double,
    val warnings: List<String>,
    val direction: GoalDirection,
    val requestedPaceKgPerWeek: Double,
    val effectivePaceKgPerWeek: Double,
    val minSafeKcal: Double,
) {
    /** Percentage of the daily calorie target consumed (0..1+). */
    fun calorieProgress(consumedKcal: Double): Float =
        if (targetKcal > 0) (consumedKcal / targetKcal).toFloat().coerceIn(0f, 1.5f) else 0f

    fun remainingKcal(consumedKcal: Double): Double = targetKcal - consumedKcal
}

/** Progress for one macro or limit on a given day. */
data class MacroProgress(
    val label: String,
    val consumed: Double,
    val target: Double,
    val unit: String = "g",
) {
    val fraction: Float get() = if (target > 0) (consumed / target).toFloat().coerceIn(0f, 1.5f) else 0f
    val remaining: Double get() = (target - consumed).coerceAtLeast(0.0)
    val exceeded: Boolean get() = target > 0 && consumed > target * 1.05
}

/** One ingredient line of a curated recipe, used for the "how was this calculated" sheet. */
data class RecipeIngredient(val name: String, val grams: Double)

data class PlanProjectionPoint(val week: Int, val weightKg: Double)
