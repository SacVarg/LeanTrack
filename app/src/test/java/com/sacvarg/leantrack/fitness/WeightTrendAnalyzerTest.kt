package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.EnergyPlan
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.core.model.WeightPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeightTrendAnalyzerTest {
    private val today = LocalDate.of(2026, 3, 15)
    private fun day(offset: Int) = today.plusDays(offset.toLong()).toEpochDay()

    private val loseProfile = UserProfile(
        sex = Sex.MALE, age = 35, heightCm = 178.0, weightKg = 95.0,
        targetWeightKg = 85.0, activityLevel = ActivityLevel.MODERATE, paceKgPerWeek = 0.5,
    )

    @Test
    fun `empty entries gives empty summary`() {
        val summary = WeightTrendAnalyzer.summarize(emptyList(), loseProfile, today)
        assertNull(summary.latestKg)
        assertEquals(TrendDirection.INSUFFICIENT, summary.direction)
        assertNull(summary.recommendation)
        assertTrue(!summary.dataSufficientForAdvice)
    }

    @Test
    fun `fewer than five entries never produces advice`() {
        val entries = listOf(
            WeightPoint(day(-14), 96.0),
            WeightPoint(day(-10), 95.6),
            WeightPoint(day(-3), 95.0),
            WeightPoint(day(0), 94.8),
        )
        val summary = WeightTrendAnalyzer.summarize(entries, loseProfile, today)
        assertNull(summary.recommendation)
        assertTrue(!summary.dataSufficientForAdvice)
        assertEquals(94.8, summary.latestKg!!, 0.0001)
        assertEquals(96.0, summary.startKg!!, 0.0001)
        assertEquals(-1.2, summary.totalChangeKg!!, 0.0001)
    }

    @Test
    fun `less than fourteen days of data never produces advice`() {
        val entries = (0..8).map { WeightPoint(day(-it + 1), 95.0 + it * 0.1) }
        val summary = WeightTrendAnalyzer.summarize(entries, loseProfile, today)
        assertNull(summary.recommendation)
        assertTrue(!summary.dataSufficientForAdvice)
    }

    @Test
    fun `stalled loss recommends eating 150 kcal less`() {
        // Previous week avg 95.0, recent week avg 95.0 -> weekly change 0 vs expected -0.5
        val entries = listOf(
            WeightPoint(day(-14), 95.2), WeightPoint(day(-12), 95.1),
            WeightPoint(day(-10), 95.0), WeightPoint(day(-8), 94.9),
            WeightPoint(day(-5), 95.1), WeightPoint(day(-3), 95.0),
            WeightPoint(day(-1), 94.9), WeightPoint(day(0), 95.0),
        )
        val summary = WeightTrendAnalyzer.summarize(entries, loseProfile, today)
        assertTrue(summary.dataSufficientForAdvice)
        val rec = summary.recommendation
        assertNotNull(rec)
        assertEquals(-150, rec!!.deltaKcalPerDay)
        assertEquals(-150, rec.newTotalAdjustmentKcal)
        assertTrue(rec.reason.contains("Trimming"))
        assertEquals(TrendDirection.STABLE, summary.direction)
    }

    @Test
    fun `losing faster than planned recommends eating more`() {
        val entries = listOf(
            WeightPoint(day(-14), 97.0), WeightPoint(day(-11), 96.5),
            WeightPoint(day(-8), 95.9), WeightPoint(day(-6), 95.0),
            WeightPoint(day(-4), 94.2), WeightPoint(day(-2), 93.5),
        )
        val summary = WeightTrendAnalyzer.summarize(entries, loseProfile, today)
        val rec = summary.recommendation
        assertNotNull(rec)
        assertEquals(100, rec!!.deltaKcalPerDay)
        assertTrue(rec.weeklyChangeKg < -0.6)
        assertEquals(TrendDirection.LOSING, summary.direction)
    }

    @Test
    fun `on-pace loss produces no recommendation`() {
        val entries = listOf(
            WeightPoint(day(-14), 95.6), WeightPoint(day(-12), 95.4),
            WeightPoint(day(-10), 95.2), WeightPoint(day(-8), 95.0),
            WeightPoint(day(-5), 94.7), WeightPoint(day(-3), 94.5),
            WeightPoint(day(-1), 94.3), WeightPoint(day(0), 94.2),
        )
        val summary = WeightTrendAnalyzer.summarize(entries, loseProfile, today)
        assertTrue(summary.dataSufficientForAdvice)
        assertNull(summary.recommendation)
        assertEquals(TrendDirection.LOSING, summary.direction)
    }

    @Test
    fun `recommendations are suppressed within fourteen days of a previous adjustment`() {
        val entries = listOf(
            WeightPoint(day(-14), 95.2), WeightPoint(day(-12), 95.1),
            WeightPoint(day(-10), 95.0), WeightPoint(day(-8), 94.9),
            WeightPoint(day(-5), 95.1), WeightPoint(day(-3), 95.0),
            WeightPoint(day(-1), 95.0), WeightPoint(day(0), 95.0),
        )
        val recent = WeightTrendAnalyzer.summarize(entries, loseProfile, today, lastAdjustmentEpochDay = day(-13))
        assertNull(recent.recommendation)
        val old = WeightTrendAnalyzer.summarize(entries, loseProfile, today, lastAdjustmentEpochDay = day(-14))
        assertNotNull(old.recommendation)
    }

    @Test
    fun `cumulative adjustment is clamped to plus or minus 400`() {
        val stalled = listOf(
            WeightPoint(day(-14), 95.2), WeightPoint(day(-12), 95.1),
            WeightPoint(day(-10), 95.0), WeightPoint(day(-8), 94.9),
            WeightPoint(day(-5), 95.1), WeightPoint(day(-3), 95.0),
            WeightPoint(day(-1), 94.9), WeightPoint(day(0), 95.0),
        )
        val atLimit = loseProfile.copy(calorieAdjustment = -400)
        assertNull(WeightTrendAnalyzer.summarize(stalled, atLimit, today).recommendation)

        val nearLimit = loseProfile.copy(calorieAdjustment = -300)
        val rec = WeightTrendAnalyzer.summarize(stalled, nearLimit, today).recommendation
        assertNotNull(rec)
        assertEquals(-100, rec!!.deltaKcalPerDay)
        assertEquals(-400, rec.newTotalAdjustmentKcal)
    }

    @Test
    fun `recommendation never pushes target below the safe floor`() {
        val tiny = UserProfile(
            sex = Sex.FEMALE, age = 55, heightCm = 150.0, weightKg = 54.0,
            targetWeightKg = 50.0, activityLevel = ActivityLevel.SEDENTARY, paceKgPerWeek = 0.5,
        )
        // Female BMR = 540 + 937.5 - 275 - 161 = 1041.5; TDEE = 1249.8 -> target 700 -> floored at 1200
        val entries = listOf(
            WeightPoint(day(-14), 54.2), WeightPoint(day(-11), 54.2),
            WeightPoint(day(-8), 54.2), WeightPoint(day(-5), 54.2),
            WeightPoint(day(-3), 54.2), WeightPoint(day(0), 54.2),
        )
        val summary = WeightTrendAnalyzer.summarize(entries, tiny, today)
        assertNotNull(summary.weeklyChangeKg)
        // target already at the floor -> cannot reduce further
        assertNull(summary.recommendation)
    }

    @Test
    fun `gain and maintain directions respond to the trend`() {
        val gainProfile = loseProfile.copy(targetWeightKg = 102.0, paceKgPerWeek = 0.3)
        val flat = listOf(
            WeightPoint(day(-14), 95.0), WeightPoint(day(-11), 95.0),
            WeightPoint(day(-8), 95.0), WeightPoint(day(-5), 95.0),
            WeightPoint(day(-2), 95.0), WeightPoint(day(0), 95.0),
        )
        val gainRec = WeightTrendAnalyzer.summarize(flat, gainProfile, today).recommendation
        assertNotNull(gainRec)
        assertEquals(150, gainRec!!.deltaKcalPerDay)

        val maintainProfile = loseProfile.copy(targetWeightKg = 95.0)
        val gaining = listOf(
            WeightPoint(day(-14), 94.5), WeightPoint(day(-11), 94.7),
            WeightPoint(day(-8), 94.9), WeightPoint(day(-5), 95.1),
            WeightPoint(day(-2), 95.3), WeightPoint(day(0), 95.5),
        )
        val maintainRec = WeightTrendAnalyzer.summarize(gaining, maintainProfile, today).recommendation
        assertNotNull(maintainRec)
        assertEquals(-100, maintainRec!!.deltaKcalPerDay)
    }

    @Test
    fun `smoothed averages trailing seven days`() {
        val entries = listOf(
            WeightPoint(day(-8), 100.0),
            WeightPoint(day(-2), 90.0),
            WeightPoint(day(0), 100.0),
        )
        val smoothed = WeightTrendAnalyzer.smoothed(entries)
        assertEquals(3, smoothed.size)
        assertEquals(100.0, smoothed[0].weightKg, 0.0001)
        assertEquals(95.0, smoothed[1].weightKg, 0.0001)
        assertEquals((90.0 + 100.0) / 2, smoothed[2].weightKg, 0.0001)
    }

    @Test
    fun `projection interpolates from current weight to target`() {
        val plan: EnergyPlan = EnergyCalculator.calculate(loseProfile, today)
        val points = WeightTrendAnalyzer.projection(loseProfile, plan, maxWeeks = 52)
        assertTrue(points.size > 10)
        assertEquals(95.0, points.first().weightKg, 0.001)
        assertEquals(0, points.first().week)
        // 10 kg at 0.5 kg/week = 20 weeks
        assertEquals(20, points.last().week)
        assertEquals(85.0, points.last().weightKg, 0.001)
    }

    @Test
    fun `projection is empty for maintenance or zero pace`() {
        val same = loseProfile.copy(targetWeightKg = 95.0)
        val plan = EnergyCalculator.calculate(same, today)
        assertTrue(WeightTrendAnalyzer.projection(same, plan).isEmpty())
    }
}
