package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.PaceIntensity
import com.sacvarg.leantrack.core.model.SafetyStatus
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeeklyTargetSafetyTest {
    private val today = LocalDate.of(2026, 1, 1)

    private fun baseProfile(
        weight: Double = 80.0,
        height: Double = 175.0,
        target: Double = 70.0,
        age: Int = 30,
        sex: Sex = Sex.MALE,
        pace: Double = 0.5,
        activity: ActivityLevel = ActivityLevel.MODERATE,
    ) = UserProfile(
        sex = sex,
        age = age,
        heightCm = height,
        weightKg = weight,
        targetWeightKg = target,
        activityLevel = activity,
        paceKgPerWeek = pace,
    )

    @Test
    fun `all thirteen weekly options are offered`() {
        assertEquals(
            listOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.2, 1.5, 2.0),
            EnergyCalculator.WEEKLY_PACE_OPTIONS,
        )
        assertTrue(EnergyCalculator.GAIN_PACE_OPTIONS.all { it in 0.1..0.5 })
    }

    @Test
    fun `intensity bands match the requested ranges`() {
        assertEquals(PaceIntensity.GRADUAL, EnergyCalculator.intensityFor(0.1))
        assertEquals(PaceIntensity.GRADUAL, EnergyCalculator.intensityFor(0.3))
        assertEquals(PaceIntensity.MODERATE, EnergyCalculator.intensityFor(0.4))
        assertEquals(PaceIntensity.MODERATE, EnergyCalculator.intensityFor(0.6))
        assertEquals(PaceIntensity.FAST, EnergyCalculator.intensityFor(0.7))
        assertEquals(PaceIntensity.FAST, EnergyCalculator.intensityFor(1.0))
        assertEquals(PaceIntensity.AGGRESSIVE, EnergyCalculator.intensityFor(1.2))
        assertEquals(PaceIntensity.AGGRESSIVE, EnergyCalculator.intensityFor(2.0))
    }

    @Test
    fun `daily deficit uses 7700 kcal per kg per week`() {
        assertEquals(0.0, EnergyCalculator.dailyDeficitForPace(0.0), 0.001)
        assertEquals(110.0, EnergyCalculator.dailyDeficitForPace(0.1), 0.001)
        assertEquals(550.0, EnergyCalculator.dailyDeficitForPace(0.5), 0.001)
        assertEquals(2200.0, EnergyCalculator.dailyDeficitForPace(2.0), 0.001)
    }

    @Test
    fun `each option is preserved as desired pace and produces a finite plan`() {
        for (option in EnergyCalculator.WEEKLY_PACE_OPTIONS) {
            val plan = EnergyCalculator.calculate(baseProfile(pace = option), today)
            assertEquals(option, plan.requestedPaceKgPerWeek, 1e-9)
            assertEquals(option, plan.paceFromProfile(), 1e-9)
            assertTrue(plan.targetKcal.isFinite() && plan.targetKcal > 0.0)
            assertTrue(plan.recommendedTargetKcal.isFinite() && plan.recommendedTargetKcal > 0.0)
            assertEquals(option * 7700.0 / 7.0, plan.desiredDeficitKcal, 0.001)
        }
    }

    private fun com.sacvarg.leantrack.core.model.EnergyPlan.paceFromProfile(): Double = requestedPaceKgPerWeek

    @Test
    fun `desired goal and recommended safe target are distinct without silent override`() {
        // 80 kg at 2.0 kg/week is 2.5% of body weight/week — unsafe. Safe max is 0.8 kg/week.
        val profile = baseProfile(weight = 80.0, pace = 2.0)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(2.0, plan.requestedPaceKgPerWeek, 0.001)
        assertEquals(0.8, plan.maxSafePaceKgPerWeek, 0.001)
        assertEquals(0.8, plan.recommendedSafePaceKgPerWeek, 0.001)
        assertTrue(plan.effectivePaceKgPerWeek < 2.0)
        assertTrue(plan.capped)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertTrue(plan.desiredTargetKcal < plan.targetKcal)
        assertEquals(plan.targetKcal, plan.recommendedTargetKcal, 0.01)
        assertTrue(plan.warnings.any { it.contains("safe recommendation") || it.contains("Safe") || it.contains("capped") })
        assertTrue(plan.warnings.any { it.contains("1.0 kg") || it.contains("capped") })
    }

    @Test
    fun `one percent body weight limit triggers warning and safer suggestion`() {
        // 55 kg at 1.0 kg/week = 1.8% body weight/week; safe max is 0.55 kg/week.
        // Goal weight is kept at a healthy BMI (53 / 1.65² = 19.5) so only pace is unsafe.
        val profile = baseProfile(weight = 55.0, height = 165.0, target = 53.0, sex = Sex.FEMALE, pace = 1.0)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(1.0, plan.requestedPaceKgPerWeek, 0.001)
        assertEquals(0.55, plan.maxSafePaceKgPerWeek, 0.001)
        assertEquals(0.55, plan.recommendedSafePaceKgPerWeek, 0.001)
        assertTrue(plan.percentBodyWeightPerWeek > 1.0)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertTrue(plan.warnings.any { it.contains("1% guideline") || it.contains("1% of body weight") })
    }

    @Test
    fun `fast but feasible pace is caution not refused`() {
        // 90 kg at 0.8 kg/week = 0.89% body weight/week, within 1% and under 1 kg/week.
        val profile = baseProfile(weight = 90.0, height = 180.0, target = 80.0, pace = 0.8)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(0.8, plan.requestedPaceKgPerWeek, 0.001)
        assertEquals(PaceIntensity.FAST, plan.intensity)
        assertEquals(SafetyStatus.CAUTION, plan.safetyStatus)
        assertFalse(plan.refused)
        assertTrue(plan.warnings.any { it.contains("Fast pace") })
    }

    @Test
    fun `under 18 refuses fat loss deficit and keeps maintenance`() {
        val profile = baseProfile(weight = 70.0, height = 165.0, target = 60.0, age = 16, sex = Sex.FEMALE, pace = 0.5)
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.refused)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertEquals(0.0, plan.effectivePaceKgPerWeek, 0.001)
        assertEquals(plan.maintenanceKcal, plan.targetKcal, 1.0)
        assertEquals(plan.recommendedTargetKcal, plan.targetKcal, 1.0)
        assertEquals(0.5, plan.requestedPaceKgPerWeek, 0.001)
        assertTrue(plan.warnings.any { it.contains("under 18") || it.contains("adults") })
    }

    @Test
    fun `underweight current bmi refuses fat loss deficit`() {
        val profile = baseProfile(weight = 45.0, height = 170.0, target = 42.0, sex = Sex.FEMALE, pace = 0.2)
        assertTrue(planBmi(profile) < 18.5)
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.refused)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertEquals(0.0, plan.effectivePaceKgPerWeek, 0.001)
        assertEquals(plan.maintenanceKcal, plan.targetKcal, 5.0)
        assertEquals(0.0, plan.effectivePaceKgPerWeek, 1e-9)
        assertEquals(0.2, plan.requestedPaceKgPerWeek, 0.001)
        assertTrue(plan.warnings.any { it.contains("below the healthy range") })
    }

    @Test
    fun `underweight goal bmi refuses fat loss deficit`() {
        val profile = baseProfile(weight = 70.0, height = 180.0, target = 55.0, pace = 0.5)
        // 55 / 1.8^2 = 16.98
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.refused)
        assertTrue(plan.goalBmi < 18.5)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertEquals(0.5, plan.requestedPaceKgPerWeek, 0.001)
        assertTrue(plan.warnings.any { it.contains("goal weight gives a BMI") })
        assertTrue(plan.warnings.any { it.contains("won't set a fat-loss deficit") })
    }

    @Test
    fun `gain pace above half a kilo per week is flagged and recommends 0_5`() {
        val profile = baseProfile(weight = 65.0, height = 175.0, target = 72.0, pace = 1.0)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(GoalDirection.GAIN, plan.direction)
        assertEquals(1.0, plan.requestedPaceKgPerWeek, 0.001)
        assertEquals(0.5, plan.recommendedSafePaceKgPerWeek, 0.001)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertTrue(plan.effectivePaceKgPerWeek <= 0.5 + 0.03)
        assertTrue(plan.recommendedTargetKcal < plan.desiredTargetKcal)
        assertTrue(plan.warnings.any { it.contains("0.5 kg/week") })
    }

    @Test
    fun `maintain preserves selected pace for when user switches back`() {
        val profile = baseProfile(weight = 70.0, target = 70.0, pace = 1.2)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(GoalDirection.MAINTAIN, plan.direction)
        assertEquals(1.2, plan.requestedPaceKgPerWeek, 0.001)
        assertEquals(0.0, plan.effectivePaceKgPerWeek, 0.001)
        assertEquals(SafetyStatus.SAFE, plan.safetyStatus)
    }

    @Test
    fun `recommended safe target never falls below floor`() {
        val profile = baseProfile(weight = 45.0, height = 150.0, target = 38.0, age = 55, sex = Sex.FEMALE, pace = 1.0)
        val plan = EnergyCalculator.calculate(profile, today)
        // 38 / 1.5^2 = 16.9 -> refused, so recommended target stays at maintenance (above floor).
        assertTrue(plan.refused)
        assertTrue(plan.recommendedTargetKcal >= plan.minSafeKcal)
    }

    private fun planBmi(profile: UserProfile) = profile.bmi
}
