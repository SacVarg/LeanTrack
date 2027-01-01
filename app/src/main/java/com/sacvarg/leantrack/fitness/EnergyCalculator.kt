package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.EnergyPlan
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.UserProfile
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure, deterministic energy and macro calculator.
 *
 * BMR uses the Mifflin-St Jeor equation, maintenance uses the activity multiplier, and the
 * calorie target applies the requested pace with a 25 % deficit cap and absolute floors
 * (1,200 kcal for women, 1,500 kcal for men). Exercise burn is intentionally NOT added back.
 */
object EnergyCalculator {
    const val KCAL_PER_KG_FAT = 7700.0
    const val MAX_DEFICIT_FRACTION = 0.25
    const val MAX_SURPLUS_FRACTION = 0.15
    const val FEMALE_FLOOR_KCAL = 1200.0
    const val MALE_FLOOR_KCAL = 1500.0
    const val MAX_ADJUSTMENT_KCAL = 400
    const val PROTEIN_MAX_ENERGY_FRACTION = 0.35

    fun bmr(sex: Sex, weightKg: Double, heightCm: Double, age: Int): Double {
        val base = 10.0 * weightKg + 6.25 * heightCm - 5.0 * age
        return when (sex) {
            Sex.MALE -> base + 5.0
            Sex.FEMALE -> base - 161.0
        }.coerceAtLeast(0.0)
    }

    fun tdee(sex: Sex, weightKg: Double, heightCm: Double, age: Int, activity: ActivityLevel): Double =
        bmr(sex, weightKg, heightCm, age) * activity.factor

    fun floorKcal(sex: Sex): Double = if (sex == Sex.MALE) MALE_FLOOR_KCAL else FEMALE_FLOOR_KCAL

    /** Recommended pace bounds (kg/week) for a profile, also capped at 1 % of body weight. */
    fun safePaceRange(profile: UserProfile): ClosedFloatingPointRange<Double> = when (profile.goalDirection) {
        GoalDirection.LOSE -> 0.25..min(1.0, max(0.25, profile.weightKg * 0.01))
        GoalDirection.GAIN -> 0.2..0.5
        GoalDirection.MAINTAIN -> 0.0..0.0
    }

    /** BMI category using WHO Asia-Pacific (Indian) cut-offs. */
    fun bmiCategory(bmi: Double): String = when {
        bmi <= 0.0 -> "Unknown"
        bmi < 18.5 -> "Underweight"
        bmi < 23.0 -> "Normal"
        bmi < 25.0 -> "Overweight"
        bmi < 30.0 -> "Obese"
        else -> "Obese (high risk)"
    }

    fun calculate(profile: UserProfile, today: LocalDate = LocalDate.now()): EnergyPlan {
        val warnings = mutableListOf<String>()
        val bmr = bmr(profile.sex, profile.weightKg, profile.heightCm, profile.age)
        val maintenance = bmr * profile.activityLevel.factor
        val direction = profile.goalDirection
        val floor = floorKcal(profile.sex)
        val requestedPace = profile.paceKgPerWeek.coerceIn(0.0, 1.5)
        var capped = false
        var floorApplied = false

        val rawDelta = requestedPace * KCAL_PER_KG_FAT / 7.0
        val delta = when (direction) {
            GoalDirection.LOSE -> {
                val cap = maintenance * MAX_DEFICIT_FRACTION
                if (rawDelta > cap + 1e-6) {
                    capped = true
                    -cap
                } else {
                    -rawDelta
                }
            }
            GoalDirection.GAIN -> {
                val cap = maintenance * MAX_SURPLUS_FRACTION
                if (rawDelta > cap + 1e-6) {
                    capped = true
                    cap
                } else {
                    rawDelta
                }
            }
            GoalDirection.MAINTAIN -> 0.0
        }

        val adjustment = profile.calorieAdjustment.coerceIn(-MAX_ADJUSTMENT_KCAL, MAX_ADJUSTMENT_KCAL)
        var targetRaw = maintenance + delta + adjustment
        if (targetRaw < floor) {
            targetRaw = floor
            floorApplied = true
        }
        val targetKcal = (targetRaw / 10.0).roundToInt() * 10.0

        val effectiveDelta = targetKcal - maintenance
        val effectivePace = when (direction) {
            GoalDirection.LOSE -> max(0.0, -effectiveDelta) * 7.0 / KCAL_PER_KG_FAT
            GoalDirection.GAIN -> max(0.0, effectiveDelta) * 7.0 / KCAL_PER_KG_FAT
            GoalDirection.MAINTAIN -> 0.0
        }

        // ---- Macros ----------------------------------------------------------
        val proteinFactor = profile.dietPreference.proteinFactor
        val proteinG = min(proteinFactor * profile.weightKg, targetKcal * PROTEIN_MAX_ENERGY_FRACTION / 4.0)
        val fatG = (targetKcal * profile.dietPreference.fatFraction / 9.0)
        var carbsG = (targetKcal - proteinG * 4.0 - fatG * 9.0) / 4.0
        var finalFatG = fatG
        if (carbsG < 50.0) {
            carbsG = 50.0
            finalFatG = max(0.0, (targetKcal - proteinG * 4.0 - carbsG * 4.0) / 9.0)
        }

        val fiberG = 14.0 * targetKcal / 1000.0
        val saturatedFatLimitG = targetKcal * 0.10 / 9.0
        val addedSugarLimitG = targetKcal * 0.10 / 4.0
        val waterMl = (35.0 * profile.weightKg).coerceIn(1500.0, 4500.0)
        val waterRounded = (waterMl / 50.0).roundToInt() * 50.0

        // ---- Timeline --------------------------------------------------------
        val toChange = abs(profile.targetWeightKg - profile.weightKg)
        val estimatedWeeks: Double? = when {
            direction == GoalDirection.MAINTAIN || toChange < 0.2 -> 0.0
            effectivePace <= 0.02 -> null
            else -> toChange / effectivePace
        }
        val targetDate: LocalDate? = estimatedWeeks?.let { today.plusDays((it * 7.0).roundToLong()) }

        // ---- Contextual notes ------------------------------------------------
        if (direction == GoalDirection.MAINTAIN && toChange < 0.2) {
            warnings += "Your target weight matches your current weight, so LeanTrack is planning maintenance."
        }
        if (direction == GoalDirection.LOSE && requestedPace > 1.0) {
            warnings += "Losing more than 1 kg per week is hard to sustain — LeanTrack capped your pace."
        } else if (capped) {
            warnings += if (direction == GoalDirection.LOSE) {
                "Pace capped at 25% below maintenance for safe, sustainable fat loss."
            } else {
                "Surplus capped at 15% above maintenance to limit fat gain."
            }
        }
        if (floorApplied) {
            warnings += "Target kept at the safe minimum of ${floor.toInt()} kcal/day. Consider medical advice before eating less."
        }
        if (adjustment != 0) {
            warnings += "Includes your adaptive adjustment of ${if (adjustment > 0) "+" else ""}$adjustment kcal/day."
        }
        val goalBmi = if (profile.heightCm > 0) {
            profile.targetWeightKg / ((profile.heightCm / 100.0) * (profile.heightCm / 100.0))
        } else 0.0
        if (direction == GoalDirection.LOSE && goalBmi > 0 && goalBmi < 18.5) {
            warnings += "Your goal weight gives a BMI of ${"%.1f".format(goalBmi)}, below the healthy range (18.5)."
        }
        if (profile.age < 18) {
            warnings += "LeanTrack is designed for adults. Please talk to a doctor or dietitian before dieting."
        }
        if (profile.bmi >= 30) {
            warnings += "With a BMI of ${"%.1f".format(profile.bmi)}, a check-up with a doctor before starting is a good idea."
        }

        return EnergyPlan(
            bmr = bmr,
            tdee = maintenance,
            maintenanceKcal = maintenance,
            targetKcal = targetKcal,
            deficitKcal = maintenance - targetKcal,
            capped = capped,
            floorApplied = floorApplied,
            proteinG = proteinG,
            fatG = finalFatG,
            carbsG = carbsG,
            fiberG = fiberG,
            saturatedFatLimitG = saturatedFatLimitG,
            addedSugarLimitG = addedSugarLimitG,
            waterMl = waterRounded,
            sodiumLimitMg = 2000.0,
            estimatedWeeks = estimatedWeeks,
            targetDate = targetDate,
            bmi = profile.bmi,
            bmiCategory = bmiCategory(profile.bmi),
            goalBmi = goalBmi,
            warnings = warnings,
            direction = direction,
            requestedPaceKgPerWeek = requestedPace,
            effectivePaceKgPerWeek = effectivePace,
            minSafeKcal = floor,
        )
    }
}
