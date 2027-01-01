package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.EnergyPlan
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.PlanProjectionPoint
import com.sacvarg.leantrack.core.model.WeightPoint
import com.sacvarg.leantrack.core.model.UserProfile
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class TrendDirection { LOSING, GAINING, STABLE, INSUFFICIENT }

data class AdaptiveRecommendation(
    /** Suggested change to the daily calorie target. Negative = eat less, positive = eat more. */
    val deltaKcalPerDay: Int,
    /** New cumulative adaptive adjustment, clamped to ±400 kcal/day. */
    val newTotalAdjustmentKcal: Int,
    val reason: String,
    val basedOnDays: Int,
    val weeklyChangeKg: Double,
)

data class WeightTrendSummary(
    val latestKg: Double? = null,
    val latestDateEpochDay: Long? = null,
    val startKg: Double? = null,
    val totalChangeKg: Double? = null,
    val recentAvgKg: Double? = null,
    val previousAvgKg: Double? = null,
    /** Average recent 7-day window minus average previous 7-day window (kg/week). */
    val weeklyChangeKg: Double? = null,
    val daysCovered: Int = 0,
    val entryCount: Int = 0,
    val direction: TrendDirection = TrendDirection.INSUFFICIENT,
    val recommendation: AdaptiveRecommendation? = null,
    /** True once there are at least ~2 weeks of reasonably frequent weigh-ins. */
    val dataSufficientForAdvice: Boolean = false,
)

/**
 * Analyses body-weight entries. Adaptive calorie advice is only produced from at least 14 days of
 * data (and at least 5 weigh-ins), comparing the latest 7 calendar days with the 7 days before it.
 * Recommendations are at most ±200 kcal, cumulative ±400 kcal, and never more often than every 14
 * days. This deliberately ignores noisy day-to-day fluctuations.
 */
object WeightTrendAnalyzer {
    const val MIN_DAYS_FOR_ADVICE = 14
    const val MIN_ENTRIES_FOR_ADVICE = 5
    const val MIN_DAYS_BETWEEN_ADJUSTMENTS = 14
    const val MAX_STEP_KCAL = 200
    const val MAX_CUMULATIVE_KCAL = 400

    fun summarize(
        entries: List<WeightPoint>,
        profile: UserProfile,
        today: LocalDate,
        lastAdjustmentEpochDay: Long? = null,
    ): WeightTrendSummary {
        val todayDay = today.toEpochDay()
        val sorted = entries.filter { it.epochDay <= todayDay && it.weightKg > 0 }.sortedBy { it.epochDay }
        if (sorted.isEmpty()) return WeightTrendSummary()

        val latest = sorted.last()
        val first = sorted.first()
        val recentStart = todayDay - 6
        val previousStart = todayDay - 13
        val previousEnd = todayDay - 7
        val recentWindow = sorted.filter { it.epochDay in recentStart..todayDay }
        val previousWindow = sorted.filter { it.epochDay in previousStart..previousEnd }
        val recentAvg = recentWindow.takeIf { it.isNotEmpty() }?.map { it.weightKg }?.average()
        val previousAvg = previousWindow.takeIf { it.isNotEmpty() }?.map { it.weightKg }?.average()
        val weeklyChange = if (recentAvg != null && previousAvg != null) recentAvg - previousAvg else null
        val daysCovered = (todayDay - first.epochDay + 1).toInt()

        val sufficient = daysCovered >= MIN_DAYS_FOR_ADVICE &&
            sorted.size >= MIN_ENTRIES_FOR_ADVICE &&
            recentWindow.size >= 2 &&
            previousWindow.size >= 2

        val direction = when {
            !sufficient || weeklyChange == null -> TrendDirection.INSUFFICIENT
            weeklyChange <= -0.15 -> TrendDirection.LOSING
            weeklyChange >= 0.15 -> TrendDirection.GAINING
            else -> TrendDirection.STABLE
        }

        var recommendation: AdaptiveRecommendation? = null
        if (sufficient && weeklyChange != null) {
            val sinceAdjustment = lastAdjustmentEpochDay?.let { todayDay - it }
            val canAdjust = sinceAdjustment == null || sinceAdjustment >= MIN_DAYS_BETWEEN_ADJUSTMENTS
            if (canAdjust) {
                recommendation = recommend(profile, weeklyChange, daysCovered)
            }
        }

        return WeightTrendSummary(
            latestKg = latest.weightKg,
            latestDateEpochDay = latest.epochDay,
            startKg = first.weightKg,
            totalChangeKg = latest.weightKg - first.weightKg,
            recentAvgKg = recentAvg,
            previousAvgKg = previousAvg,
            weeklyChangeKg = weeklyChange,
            daysCovered = daysCovered,
            entryCount = sorted.size,
            direction = direction,
            recommendation = recommendation,
            dataSufficientForAdvice = sufficient,
        )
    }

    private fun recommend(profile: UserProfile, weeklyChange: Double, daysCovered: Int): AdaptiveRecommendation? {
        val direction = profile.goalDirection
        val currentAdjustment = profile.calorieAdjustment.coerceIn(-MAX_CUMULATIVE_KCAL, MAX_CUMULATIVE_KCAL)
        val tdee = EnergyCalculator.tdee(profile.sex, profile.weightKg, profile.heightCm, profile.age, profile.activityLevel)
        val floor = EnergyCalculator.floorKcal(profile.sex)
        val pace = profile.paceKgPerWeek
        val currentTarget = (tdee - pace * EnergyCalculator.KCAL_PER_KG_FAT / 7.0 + currentAdjustment)

        var desiredDelta = 0
        var reason = ""

        when (direction) {
            GoalDirection.LOSE -> {
                val expected = -pace.coerceAtLeast(0.1)
                val deviation = weeklyChange - expected // positive = losing slower than planned
                desiredDelta = when {
                    deviation > 0.25 -> -150
                    deviation < -0.35 -> 100
                    else -> 0
                }
                reason = when {
                    desiredDelta < 0 -> "Your 7-day average is changing ${signed(weeklyChange)} kg/week versus a plan of ${signed(expected)} kg/week. Trimming ${-desiredDelta} kcal/day should restart progress."
                    desiredDelta > 0 -> "You're losing faster than planned (${signed(weeklyChange)} kg/week). Adding $desiredDelta kcal/day helps protect muscle and energy."
                    else -> ""
                }
            }
            GoalDirection.GAIN -> {
                val expected = pace.coerceAtLeast(0.1)
                val deviation = weeklyChange - expected
                desiredDelta = when {
                    deviation < -0.2 -> 150
                    deviation > 0.3 -> -100
                    else -> 0
                }
                reason = when {
                    desiredDelta > 0 -> "Your weight is changing ${signed(weeklyChange)} kg/week versus a target of ${signed(expected)} kg/week. Adding $desiredDelta kcal/day supports your lean gain."
                    desiredDelta < 0 -> "You're gaining faster than planned (${signed(weeklyChange)} kg/week). Trimming ${-desiredDelta} kcal/day keeps the gain leaner."
                    else -> ""
                }
            }
            GoalDirection.MAINTAIN -> {
                desiredDelta = when {
                    weeklyChange > 0.4 -> -100
                    weeklyChange < -0.4 -> 100
                    else -> 0
                }
                reason = when {
                    desiredDelta < 0 -> "Your 7-day average rose ${signed(weeklyChange)} kg/week. Trimming ${-desiredDelta} kcal/day helps hold your maintenance weight."
                    desiredDelta > 0 -> "Your 7-day average fell ${signed(weeklyChange)} kg/week. Adding $desiredDelta kcal/day helps hold your maintenance weight."
                    else -> ""
                }
            }
        }

        if (desiredDelta == 0) return null
        desiredDelta = desiredDelta.coerceIn(-MAX_STEP_KCAL, MAX_STEP_KCAL)
        var newTotal = (currentAdjustment + desiredDelta).coerceIn(-MAX_CUMULATIVE_KCAL, MAX_CUMULATIVE_KCAL)
        var actualDelta = newTotal - currentAdjustment
        if (actualDelta == 0) return null

        // Never recommend a target below the safe calorie floor.
        if (direction == GoalDirection.LOSE && desiredDelta < 0) {
            val headroom = (currentTarget - floor).toInt()
            if (headroom <= 0) return null
            if (-actualDelta > headroom) {
                actualDelta = -headroom
                newTotal = currentAdjustment + actualDelta
            }
            if (actualDelta >= 0) return null
        }
        return AdaptiveRecommendation(
            deltaKcalPerDay = actualDelta,
            newTotalAdjustmentKcal = newTotal,
            reason = reason,
            basedOnDays = daysCovered,
            weeklyChangeKg = weeklyChange,
        )
    }

    private fun signed(value: Double): String {
        val rounded = (kotlin.math.round(value * 100.0) / 100.0)
        return if (rounded > 0) "+$rounded" else rounded.toString()
    }

    /** Trailing 7-calendar-day moving average for each recorded weigh-in (for chart smoothing). */
    fun smoothed(entries: List<WeightPoint>): List<WeightPoint> {
        val sorted = entries.sortedBy { it.epochDay }
        return sorted.map { point ->
            val window = sorted.filter { it.epochDay in (point.epochDay - 6)..point.epochDay }
            WeightPoint(point.epochDay, window.map { it.weightKg }.average())
        }
    }

    /**
     * Generates a smooth weekly projection from the latest weight to the target, or null when
     * there is no meaningful weight change / pace.
     */
    fun projection(profile: UserProfile, plan: EnergyPlan, maxWeeks: Int = 52): List<PlanProjectionPoint> {
        val pace = plan.effectivePaceKgPerWeek
        val change = profile.targetWeightKg - profile.weightKg
        if (abs(change) < 0.2 || pace <= 0.02) return emptyList()
        val weeksNeeded = min(maxWeeks.toDouble(), abs(change) / pace)
        val points = mutableListOf(PlanProjectionPoint(0, profile.weightKg))
        val wholeWeeks = kotlin.math.ceil(weeksNeeded).toInt().coerceAtLeast(1)
        val step = if (wholeWeeks > 26) 2 else 1
        var week = step
        while (week <= wholeWeeks) {
            val fraction = min(1.0, week / weeksNeeded)
            points += PlanProjectionPoint(week, profile.weightKg + change * fraction)
            week += step
        }
        return points
    }
}
