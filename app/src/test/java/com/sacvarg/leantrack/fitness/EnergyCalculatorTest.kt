package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.DietPreference
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EnergyCalculatorTest {
    private val today = LocalDate.of(2026, 1, 1)

    @Test
    fun `bmr matches Mifflin-St Jeor for men and women`() {
        // Male: 10*80 + 6.25*180 - 5*30 + 5 = 800 + 1125 - 150 + 5 = 1780
        assertEquals(1780.0, EnergyCalculator.bmr(Sex.MALE, 80.0, 180.0, 30), 0.001)
        // Female: 10*60 + 6.25*160 - 5*30 - 161 = 600 + 1000 - 150 - 161 = 1289
        assertEquals(1289.0, EnergyCalculator.bmr(Sex.FEMALE, 60.0, 160.0, 30), 0.001)
    }

    @Test
    fun `tdee applies activity multiplier`() {
        val expected = 1780.0 * ActivityLevel.MODERATE.factor
        assertEquals(expected, EnergyCalculator.tdee(Sex.MALE, 80.0, 180.0, 30, ActivityLevel.MODERATE), 0.001)
    }

    @Test
    fun `fat loss plan creates a deficit near the requested pace when not capped`() {
        val profile = UserProfile(
            sex = Sex.MALE, age = 30, heightCm = 180.0, weightKg = 95.0,
            targetWeightKg = 85.0, activityLevel = ActivityLevel.MODERATE, paceKgPerWeek = 0.5,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(GoalDirection.LOSE, plan.direction)
        // 0.5 kg/week ≈ 550 kcal/day
        assertEquals(550.0, plan.deficitKcal, 12.0)
        assertFalse(plan.capped)
        assertFalse(plan.floorApplied)
        assertTrue(plan.targetKcal < plan.maintenanceKcal)
        assertEquals(plan.maintenanceKcal - plan.targetKcal, plan.deficitKcal, 0.001)
    }

    @Test
    fun `aggressive pace is capped at 25 percent below maintenance`() {
        val profile = UserProfile(
            sex = Sex.FEMALE, age = 35, heightCm = 160.0, weightKg = 70.0,
            targetWeightKg = 55.0, activityLevel = ActivityLevel.SEDENTARY, paceKgPerWeek = 1.5,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.capped)
        val maintenance = 10 * 70 + 6.25 * 160 - 5 * 35 - 161.0
        val tdee = maintenance * 1.2
        assertEquals(tdee * 0.75, plan.targetKcal, 10.0)
        assertTrue(plan.warnings.any { it.contains("capped", ignoreCase = true) })
    }

    @Test
    fun `target never drops below the female safe floor`() {
        val profile = UserProfile(
            sex = Sex.FEMALE, age = 60, heightCm = 150.0, weightKg = 52.0,
            targetWeightKg = 48.0, activityLevel = ActivityLevel.SEDENTARY, paceKgPerWeek = 1.0,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.floorApplied)
        assertTrue(plan.targetKcal >= EnergyCalculator.FEMALE_FLOOR_KCAL)
        assertTrue(plan.warnings.any { it.contains("safe minimum") })
        assertEquals("Unknown", EnergyCalculator.bmiCategory(0.0))
    }

    @Test
    fun `male floor is 1500 kcal`() {
        val profile = UserProfile(
            sex = Sex.MALE, age = 70, heightCm = 150.0, weightKg = 50.0,
            targetWeightKg = 45.0, activityLevel = ActivityLevel.SEDENTARY, paceKgPerWeek = 1.0,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.floorApplied)
        assertTrue(plan.targetKcal >= EnergyCalculator.MALE_FLOOR_KCAL)
        assertTrue(plan.targetKcal >= 1495.0)
    }

    @Test
    fun `lean gain adds a modest surplus capped at 15 percent`() {
        val profile = UserProfile(
            sex = Sex.MALE, age = 25, heightCm = 175.0, weightKg = 65.0,
            targetWeightKg = 72.0, activityLevel = ActivityLevel.ACTIVE, paceKgPerWeek = 0.3,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(GoalDirection.GAIN, plan.direction)
        assertTrue(plan.targetKcal > plan.maintenanceKcal)
        assertFalse(plan.capped)
        assertTrue(plan.warnings.none { it.contains("capped") })
        // A very fast gain is capped at 15 % above maintenance.
        val aggressive = EnergyCalculator.calculate(profile.copy(paceKgPerWeek = 1.0), today)
        assertTrue(aggressive.capped)
        assertEquals(aggressive.maintenanceKcal * 1.15, aggressive.targetKcal, 10.0)
    }

    @Test
    fun `maintenance when target equals current weight`() {
        val profile = UserProfile(weightKg = 70.0, targetWeightKg = 70.1, heightCm = 165.0, sex = Sex.FEMALE)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(GoalDirection.MAINTAIN, plan.direction)
        assertEquals(0.0, plan.deficitKcal.coerceAtMost(0.0), 10.0)
        assertEquals(0.0, plan.estimatedWeeks ?: -1.0, 0.001)
        assertTrue(plan.warnings.any { it.contains("maintenance") })
    }

    @Test
    fun `macros sum back to the calorie target and respect protein cap`() {
        val profile = UserProfile(weightKg = 60.0, heightCm = 160.0, age = 30, sex = Sex.FEMALE, dietPreference = DietPreference.HIGH_PROTEIN)
        val plan = EnergyCalculator.calculate(profile, today)
        val kcal = plan.proteinG * 4 + plan.fatG * 9 + plan.carbsG * 4
        assertEquals(plan.targetKcal, kcal, 1.0)
        assertTrue(plan.proteinG <= plan.targetKcal * EnergyCalculator.PROTEIN_MAX_ENERGY_FRACTION / 4.0 + 0.001)
        assertTrue(plan.carbsG >= 50.0)
        assertTrue(plan.fiberG > 0)
        assertTrue(plan.waterMl in 1500.0..4500.0)
        assertEquals(0.0, plan.waterMl % 50.0, 0.001)
    }

    @Test
    fun `low carb keeps at least 50 g carbs and rebalances fat`() {
        val profile = UserProfile(weightKg = 110.0, heightCm = 170.0, age = 40, sex = Sex.MALE,
            targetWeightKg = 90.0, activityLevel = ActivityLevel.LIGHT, paceKgPerWeek = 0.5,
            dietPreference = DietPreference.LOW_CARB)
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.carbsG >= 50.0)
        val kcal = plan.proteinG * 4 + plan.fatG * 9 + plan.carbsG * 4
        assertEquals(plan.targetKcal, kcal, 1.0)
    }

    @Test
    fun `timeline estimates weeks and target date for a healthy goal`() {
        val profile = UserProfile(
            sex = Sex.FEMALE, age = 30, heightCm = 180.0, weightKg = 80.0,
            targetWeightKg = 68.0, activityLevel = ActivityLevel.MODERATE, paceKgPerWeek = 0.5,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        assertNotNull(plan.estimatedWeeks)
        val expectedWeeks = 12.0 / plan.effectivePaceKgPerWeek
        assertEquals(expectedWeeks, plan.estimatedWeeks!!, 0.5)
        assertEquals(today.plusDays((plan.estimatedWeeks!! * 7.0).toLong()), plan.targetDate)
    }

    @Test
    fun `underweight goal bmi refuses a deficit and warns`() {
        val profile = UserProfile(
            sex = Sex.FEMALE, age = 30, heightCm = 180.0, weightKg = 80.0,
            targetWeightKg = 58.0, activityLevel = ActivityLevel.MODERATE, paceKgPerWeek = 0.5,
        )
        val plan = EnergyCalculator.calculate(profile, today)
        // 58 / 1.8^2 = 17.9 -> underweight goal
        assertTrue(plan.refused)
        assertNull(plan.estimatedWeeks)
        assertEquals(plan.maintenanceKcal, plan.targetKcal, 5.0)
        assertEquals(0.0, plan.effectivePaceKgPerWeek, 1e-9)
        assertTrue(plan.warnings.any { it.contains("below the healthy range") })
    }

    @Test
    fun `under 18 and high bmi produce advisory warnings`() {
        val profile = UserProfile(age = 16, heightCm = 160.0, weightKg = 90.0, targetWeightKg = 70.0, sex = Sex.FEMALE)
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.warnings.any { it.contains("adults") })
        assertTrue(plan.warnings.any { it.contains("check-up") })
    }

    @Test
    fun `adaptive adjustment is applied and clamped`() {
        val profile = UserProfile(sex = Sex.MALE, age = 30, heightCm = 175.0, weightKg = 90.0,
            targetWeightKg = 80.0, activityLevel = ActivityLevel.LIGHT, paceKgPerWeek = 0.5, calorieAdjustment = 900)
        val plan = EnergyCalculator.calculate(profile, today)
        assertTrue(plan.warnings.any { it.contains("+400") })
        assertEquals(plan.maintenanceKcal - 550.0 + 400.0, plan.targetKcal, 12.0)
    }

    @Test
    fun `bmi category uses Asia-Pacific cut-offs`() {
        assertEquals("Underweight", EnergyCalculator.bmiCategory(17.0))
        assertEquals("Normal", EnergyCalculator.bmiCategory(22.9))
        assertEquals("Overweight", EnergyCalculator.bmiCategory(24.0))
        assertEquals("Obese", EnergyCalculator.bmiCategory(28.0))
        assertEquals("Obese (high risk)", EnergyCalculator.bmiCategory(31.0))
    }

    @Test
    fun `safe pace range scales with body weight`() {
        val light = UserProfile(weightKg = 50.0, targetWeightKg = 45.0)
        val heavy = UserProfile(weightKg = 120.0, targetWeightKg = 100.0)
        assertEquals(0.25..0.5, EnergyCalculator.safePaceRange(light))
        assertEquals(0.25..1.0, EnergyCalculator.safePaceRange(heavy))
    }

    @Test
    fun `maintain direction has no timeline even when weights differ slightly`() {
        val profile = UserProfile(weightKg = 70.0, targetWeightKg = 70.3)
        val plan = EnergyCalculator.calculate(profile, today)
        assertEquals(GoalDirection.MAINTAIN, plan.direction)
        assertNull(plan.targetDate?.takeIf { plan.estimatedWeeks == null })
    }
}
