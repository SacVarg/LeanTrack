package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.core.model.WeightPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class InsightEngineTest {
    private val today = LocalDate.of(2026, 2, 20)
    private fun day(offset: Int) = today.plusDays(offset.toLong()).toEpochDay()

    @Test
    fun `streak counts consecutive days ending today`() {
        val logged = setOf(day(0), day(-1), day(-2), day(-4), day(-5))
        assertEquals(3, InsightEngine.computeStreak(logged, day(0)))
    }

    @Test
    fun `streak falls back to yesterday when today is not logged yet`() {
        val logged = setOf(day(-1), day(-2), day(-3))
        assertEquals(3, InsightEngine.computeStreak(logged, day(0)))
        assertEquals(0, InsightEngine.computeStreak(emptySet(), day(0)))
        assertEquals(0, InsightEngine.computeStreak(setOf(day(-2)), day(0)))
    }

    @Test
    fun `summarize averages over logged days in the last seven days`() {
        val daily = mapOf(
            day(0) to DayTotals(caloriesKcal = 2000.0, proteinG = 120.0, fiberG = 30.0),
            day(-1) to DayTotals(caloriesKcal = 1800.0, proteinG = 100.0, fiberG = 25.0),
            day(-9) to DayTotals(caloriesKcal = 3000.0, proteinG = 50.0, fiberG = 10.0),
        )
        val plan = EnergyCalculator.calculate(UserProfile(), today)
        val summary = InsightEngine.summarize(daily, emptyMap(), emptyList(), plan, today)
        assertEquals(2, summary.loggedDaysLast7)
        assertEquals(1900.0, summary.avgCaloriesLast7!!, 0.001)
        assertEquals(110.0, summary.avgProteinLast7!!, 0.001)
        assertEquals(27.5, summary.avgFiberLast7!!, 0.001)
        assertEquals(3, summary.daysOnPlan)
        assertEquals(2, summary.streakDays)
        // On-target days use plan target ±10 %; 2000 vs target ~1470..? -> check both sides
        assertEquals(0, summary.onTargetDays)
    }

    @Test
    fun `on target and protein target days are counted within tolerance`() {
        val profile = UserProfile()
        val plan = EnergyCalculator.calculate(profile, today)
        val hit = DayTotals(caloriesKcal = plan.targetKcal * 1.05, proteinG = plan.proteinG * 0.95, fiberG = 20.0)
        val miss = DayTotals(caloriesKcal = plan.targetKcal * 1.3, proteinG = plan.proteinG * 0.5, fiberG = 20.0)
        val daily = mapOf(day(0) to hit, day(-1) to miss)
        val summary = InsightEngine.summarize(daily, emptyMap(), emptyList(), plan, today)
        assertEquals(1, summary.onTargetDays)
        assertEquals(1, summary.proteinTargetDays)
    }

    @Test
    fun `weight change uses closest entry at or before thirty days ago as baseline`() {
        val weights = listOf(
            WeightPoint(day(-45), 80.0),
            WeightPoint(day(-31), 78.0),
            WeightPoint(day(-10), 76.0),
            WeightPoint(day(0), 75.0),
        )
        val summary = InsightEngine.summarize(emptyMap(), emptyMap(), weights, null, today)
        assertEquals(-3.0, summary.weightChange30dKg!!, 0.001)
    }

    @Test
    fun `no weight history or a single point yields null change`() {
        val summary = InsightEngine.summarize(emptyMap(), emptyMap(), listOf(WeightPoint(day(0), 70.0)), null, today)
        assertNull(summary.weightChange30dKg)
        assertNull(summary.avgCaloriesLast7)
    }

    @Test
    fun `entry counts contribute to streak even without totals`() {
        val summary = InsightEngine.summarize(emptyMap(), mapOf(day(0) to 2, day(-1) to 1), emptyList(), null, today)
        assertEquals(2, summary.streakDays)
        assertEquals(2, summary.loggedDaysLast7)
    }
}
