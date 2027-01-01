package com.sacvarg.leantrack.core.model

import java.time.LocalDate

/** Weekly-pace intensity bands shown in onboarding, profile and the plan screen. */
enum class PaceIntensity(val label: String, val rangeLabel: String) {
    GRADUAL("Gradual", "0.1–0.3 kg/week"),
    MODERATE("Moderate", "0.4–0.6 kg/week"),
    FAST("Fast", "0.7–1.0 kg/week"),
    AGGRESSIVE("Aggressive", "Above 1.0 kg/week"),
}

/** Overall feasibility assessment of the user's desired weekly pace. */
enum class SafetyStatus(val label: String) {
    SAFE("Within safe range"),
    CAUTION("Use caution"),
    UNSAFE("Not recommended"),
}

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
    /** Intensity band of the user's desired pace. */
    val intensity: PaceIntensity = PaceIntensity.MODERATE,
    /** Largest weekly change LeanTrack considers safe for this profile (0 when loss is refused). */
    val maxSafePaceKgPerWeek: Double = 1.0,
    /** The slower pace LeanTrack recommends instead of an unsafe desired pace. */
    val recommendedSafePaceKgPerWeek: Double = 0.5,
    /** Daily calorie target implied by the user's desired pace before safety limits (theoretical). */
    val desiredTargetKcal: Double = 0.0,
    /** Theoretical daily deficit/surplus for the desired pace, before caps and floors. */
    val desiredDeficitKcal: Double = 0.0,
    /** Daily calorie target using the app's recommended safe pace. */
    val recommendedTargetKcal: Double = 0.0,
    /** Requested weekly pace as a percentage of current body weight. */
    val percentBodyWeightPerWeek: Double = 0.0,
    val safetyStatus: SafetyStatus = SafetyStatus.SAFE,
    /** True when LeanTrack refuses to prescribe a fat-loss deficit (e.g. underweight or minor). */
    val refused: Boolean = false,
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
