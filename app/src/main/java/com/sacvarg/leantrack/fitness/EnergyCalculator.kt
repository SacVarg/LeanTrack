package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.EnergyPlan
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.PaceIntensity
import com.sacvarg.leantrack.core.model.SafetyStatus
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
 * calorie target applies the requested pace with a 25 % deficit cap, a 1 % body-weight/week
 * guideline, an upper cap of 1.0 kg/week for fat loss, and absolute floors (1,200 kcal for
 * women, 1,500 kcal for men). Exercise burn is intentionally NOT added back.
 *
 * The user's desired pace is always preserved in [EnergyPlan.requestedPaceKgPerWeek] and is never
 * silently rewritten. When it is unsafe or infeasible, [EnergyPlan.effectivePaceKgPerWeek] and
 * [EnergyPlan.targetKcal] use a safer limit and the plan exposes both the desired and recommended
 * targets together with explicit warnings.
 */
object EnergyCalculator {
    const val KCAL_PER_KG_FAT = 7700.0
    const val MAX_DEFICIT_FRACTION = 0.25
    const val MAX_SURPLUS_FRACTION = 0.15
    const val FEMALE_FLOOR_KCAL = 1200.0
    const val MALE_FLOOR_KCAL = 1500.0
    const val MAX_ADJUSTMENT_KCAL = 400
    const val PROTEIN_MAX_ENERGY_FRACTION = 0.35
    const val MAX_LOSS_KG_PER_WEEK = 1.0
    const val MAX_BODY_WEIGHT_FRACTION_PER_WEEK = 0.01
    const val MIN_SAFE_LOSS_KG_PER_WEEK = 0.1

    /** Discrete weekly loss targets offered by the pace scale (kg/week). */
    val WEEKLY_PACE_OPTIONS: List<Double> = listOf(
        0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.2, 1.5, 2.0,
    )

    /** Weekly lean-gain targets remain deliberately conservative. */
    val GAIN_PACE_OPTIONS: List<Double> = listOf(0.1, 0.2, 0.3, 0.4, 0.5)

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

    /** Theoretical daily deficit (positive) produced by a weekly pace at 7,700 kcal/kg. */
    fun dailyDeficitForPace(paceKgPerWeek: Double): Double =
        paceKgPerWeek.coerceAtLeast(0.0) * KCAL_PER_KG_FAT / 7.0

    fun intensityFor(paceKgPerWeek: Double): PaceIntensity = when {
        paceKgPerWeek <= 0.3 + 1e-9 -> PaceIntensity.GRADUAL
        paceKgPerWeek <= 0.6 + 1e-9 -> PaceIntensity.MODERATE
        paceKgPerWeek <= 1.0 + 1e-9 -> PaceIntensity.FAST
        else -> PaceIntensity.AGGRESSIVE
    }

    /** Recommended pace bounds (kg/week) for a profile, also capped at 1 % of body weight. */
    fun safePaceRange(profile: UserProfile): ClosedFloatingPointRange<Double> = when (profile.goalDirection) {
        GoalDirection.LOSE -> 0.25..min(1.0, max(0.25, profile.weightKg * 0.01))
        GoalDirection.GAIN -> 0.2..0.5
        GoalDirection.MAINTAIN -> 0.0..0.0
    }

    /**
     * Largest fat-loss pace considered safe for this profile (1 % of body weight per week, never
     * above 1.0 kg/week). Returns 0 when a deficit should be refused entirely (under 18, already
     * underweight, or a goal weight in the underweight BMI range).
     */
    fun maxSafeLossPace(profile: UserProfile, goalBmi: Double = goalBmi(profile)): Double {
        if (profile.weightKg <= 0.0) return 0.0
        if (profile.age < 18) return 0.0
        if (profile.bmi < 18.5) return 0.0
        if (profile.goalDirection == GoalDirection.LOSE && goalBmi > 0.0 && goalBmi < 18.5) return 0.0
        return min(MAX_LOSS_KG_PER_WEEK, max(MIN_SAFE_LOSS_KG_PER_WEEK, profile.weightKg * MAX_BODY_WEIGHT_FRACTION_PER_WEEK))
    }

    fun goalBmi(profile: UserProfile): Double =
        if (profile.heightCm > 0) profile.targetWeightKg / ((profile.heightCm / 100.0) * (profile.heightCm / 100.0)) else 0.0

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
        // Keep an out-of-range persisted value visible rather than silently rewriting it.
        val requestedPace = profile.paceKgPerWeek.takeIf { it.isFinite() }?.coerceAtLeast(0.0)?.coerceAtMost(2.0) ?: 0.0
        val adjustment = profile.calorieAdjustment.coerceIn(-MAX_ADJUSTMENT_KCAL, MAX_ADJUSTMENT_KCAL)
        val goalBmiValue = goalBmi(profile)
        val intensity = intensityFor(requestedPace)
        val percentBodyWeight = if (profile.weightKg > 0) requestedPace / profile.weightKg * 100.0 else 0.0
        val maxSafePace = when (direction) {
            GoalDirection.LOSE -> maxSafeLossPace(profile, goalBmiValue)
            GoalDirection.GAIN -> 0.5
            GoalDirection.MAINTAIN -> 0.0
        }
        val refused = direction == GoalDirection.LOSE && maxSafePace <= 0.0

        val rawPaceDelta = requestedPace * KCAL_PER_KG_FAT / 7.0
        val signedDesiredDelta = when (direction) {
            GoalDirection.LOSE -> -rawPaceDelta
            GoalDirection.GAIN -> rawPaceDelta
            GoalDirection.MAINTAIN -> 0.0
        }
        val desiredRawTarget = maintenance + signedDesiredDelta + adjustment
        val desiredTargetKcal = (max(0.0, desiredRawTarget) / 10.0).roundToInt() * 10.0
        val desiredDeficitKcal = -signedDesiredDelta

        var capped = false
        var floorApplied = false
        var deficitCapHit = false
        var floorCapHit = false

        // Effective pace after the 1 % body-weight / 1 kg-per-week safety limits.
        val effectiveLimitedPace = when (direction) {
            GoalDirection.LOSE -> if (refused) 0.0 else min(requestedPace, maxSafePace)
            GoalDirection.GAIN -> requestedPace
            GoalDirection.MAINTAIN -> 0.0
        }
        if (direction == GoalDirection.LOSE && !refused && requestedPace > effectiveLimitedPace + 1e-9) capped = true
        if (refused) capped = true

        val rawDelta = effectiveLimitedPace * KCAL_PER_KG_FAT / 7.0
        val delta = when (direction) {
            GoalDirection.LOSE -> {
                val cap = maintenance * MAX_DEFICIT_FRACTION
                if (rawDelta > cap + 1e-6) {
                    deficitCapHit = true
                    capped = true
                    -cap
                } else {
                    -rawDelta
                }
            }
            GoalDirection.GAIN -> {
                val cap = maintenance * MAX_SURPLUS_FRACTION
                if (rawDelta > cap + 1e-6) {
                    deficitCapHit = true
                    capped = true
                    cap
                } else {
                    rawDelta
                }
            }
            GoalDirection.MAINTAIN -> 0.0
        }

        var targetRaw = maintenance + delta + adjustment
        if (targetRaw < floor) {
            targetRaw = floor
            floorApplied = true
            if (direction == GoalDirection.LOSE && !refused) floorCapHit = true
        }
        val targetKcal = (targetRaw / 10.0).roundToInt() * 10.0

        val effectiveDelta = targetKcal - maintenance
        val effectivePace = when {
            refused || direction == GoalDirection.MAINTAIN -> 0.0
            direction == GoalDirection.LOSE -> max(0.0, -effectiveDelta) * 7.0 / KCAL_PER_KG_FAT
            else -> max(0.0, effectiveDelta) * 7.0 / KCAL_PER_KG_FAT
        }

        // App's recommended safe target (uses the slower safe pace when the desired pace is unsafe).
        val recommendedSafePace = when (direction) {
            GoalDirection.LOSE -> if (refused) 0.0 else min(requestedPace, maxSafePace)
            GoalDirection.GAIN -> min(requestedPace, 0.5)
            GoalDirection.MAINTAIN -> 0.0
        }
        val recommendedRawDelta = recommendedSafePace * KCAL_PER_KG_FAT / 7.0
        val recommendedDelta = when (direction) {
            GoalDirection.LOSE -> -min(recommendedRawDelta, maintenance * MAX_DEFICIT_FRACTION)
            GoalDirection.GAIN -> min(recommendedRawDelta, maintenance * MAX_SURPLUS_FRACTION)
            GoalDirection.MAINTAIN -> 0.0
        }
        val recommendedRaw = max(floor, maintenance + recommendedDelta + adjustment)
        val recommendedTargetKcal = (recommendedRaw / 10.0).roundToInt() * 10.0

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
            refused || effectivePace <= 0.02 -> null
            else -> toChange / effectivePace
        }
        val targetDate: LocalDate? = estimatedWeeks?.let { today.plusDays((it * 7.0).roundToLong()) }

        // ---- Safety status and contextual notes ------------------------------
        val safetyStatus: SafetyStatus = when {
            refused -> SafetyStatus.UNSAFE
            direction == GoalDirection.LOSE && (
                requestedPace > MAX_LOSS_KG_PER_WEEK + 1e-9 ||
                    requestedPace > maxSafePace + 1e-9 ||
                    floorCapHit
                ) -> SafetyStatus.UNSAFE
            direction == GoalDirection.GAIN && (capped || requestedPace > 0.5 + 1e-9) -> SafetyStatus.UNSAFE
            direction == GoalDirection.LOSE && (
                intensity == PaceIntensity.FAST ||
                    deficitCapHit ||
                    percentBodyWeight > 1.0 + 1e-9 ||
                    profile.age >= 65 ||
                    profile.bmi >= 30
                ) -> SafetyStatus.CAUTION
            else -> SafetyStatus.SAFE
        }

        if (direction == GoalDirection.MAINTAIN && toChange < 0.2) {
            warnings += "Your target weight matches your current weight, so LeanTrack is planning maintenance."
        }
        if (refused) {
            when {
                profile.age < 18 -> warnings += "LeanTrack won't set a fat-loss deficit for anyone under 18. Your target stays at maintenance — please talk to a doctor or dietitian."
                profile.bmi < 18.5 -> warnings += "Your current BMI (${fmt1(profile.bmi)}) is below the healthy range, so LeanTrack won't set a fat-loss deficit. Your target stays at maintenance."
                goalBmiValue > 0.0 && goalBmiValue < 18.5 -> warnings += "Your goal weight gives a BMI of ${fmt1(goalBmiValue)}, below the healthy range (18.5), so LeanTrack won't set a fat-loss deficit toward it. Consider a higher goal weight or ask a health professional."
            }
        }
        if (direction == GoalDirection.LOSE && requestedPace > 1.0) {
            warnings += "Losing more than 1 kg per week is hard to sustain — LeanTrack capped your pace."
        } else if (deficitCapHit) {
            warnings += if (direction == GoalDirection.LOSE) {
                "Pace capped at 25% below maintenance for safe, sustainable fat loss."
            } else {
                "Surplus capped at 15% above maintenance to limit fat gain."
            }
        }
        if (floorApplied) {
            warnings += "Target kept at the safe minimum of ${floor.toInt()} kcal/day. Consider medical advice before eating less."
        }
        if (direction == GoalDirection.LOSE && !refused) {
            if (requestedPace > 1.0 && intensity == PaceIntensity.AGGRESSIVE) {
                warnings += "An aggressive pace above 1.0 kg/week isn't auto-recommended. The safe recommendation is ${fmt1(recommendedSafePace)} kg/week (about ${recommendedTargetKcal.roundToInt()} kcal/day)."
            } else if (requestedPace > maxSafePace + 1e-9) {
                warnings += "At ${fmt1(percentBodyWeight)}% of body weight per week, your pace is above the 1% guideline (${fmt1(maxSafePace)} kg/week). The safe recommendation is ${fmt1(recommendedSafePace)} kg/week (about ${recommendedTargetKcal.roundToInt()} kcal/day)."
            } else if (intensity == PaceIntensity.FAST) {
                warnings += "Fast pace (0.7–1.0 kg/week): harder to sustain — monitor energy, hunger and recovery. A moderate pace is easier to keep."
            }
            if (profile.age >= 65) {
                warnings += "At 65 or older, check with a doctor before starting a calorie deficit."
            }
        }
        if (direction == GoalDirection.GAIN && requestedPace > 0.5 + 1e-9) {
            warnings += "Gaining faster than 0.5 kg/week usually adds more fat than muscle. ${fmt1(recommendedSafePace)} kg/week is a safer target."
        }
        if (adjustment != 0) {
            warnings += "Includes your adaptive adjustment of ${if (adjustment > 0) "+" else ""}$adjustment kcal/day."
        }
        if (direction == GoalDirection.LOSE && goalBmiValue > 0 && goalBmiValue < 18.5) {
            warnings += "Your goal weight gives a BMI of ${fmt1(goalBmiValue)}, below the healthy range (18.5)."
        }
        if (profile.age < 18) {
            warnings += "LeanTrack is designed for adults. Please talk to a doctor or dietitian before dieting."
        }
        if (profile.bmi >= 30) {
            warnings += "With a BMI of ${fmt1(profile.bmi)}, a check-up with a doctor before starting is a good idea."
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
            goalBmi = goalBmiValue,
            warnings = warnings.distinct(),
            direction = direction,
            requestedPaceKgPerWeek = requestedPace,
            effectivePaceKgPerWeek = effectivePace,
            minSafeKcal = floor,
            intensity = intensity,
            maxSafePaceKgPerWeek = maxSafePace,
            recommendedSafePaceKgPerWeek = recommendedSafePace,
            desiredTargetKcal = desiredTargetKcal,
            desiredDeficitKcal = desiredDeficitKcal,
            recommendedTargetKcal = recommendedTargetKcal,
            percentBodyWeightPerWeek = percentBodyWeight,
            safetyStatus = safetyStatus,
            refused = refused,
        )
    }

    private fun fmt1(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)
}
