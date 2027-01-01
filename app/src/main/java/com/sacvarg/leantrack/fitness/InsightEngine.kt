package com.sacvarg.leantrack.fitness

import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.EnergyPlan
import com.sacvarg.leantrack.core.model.WeightPoint
import java.time.LocalDate
import kotlin.math.abs

data class InsightSummary(
    val streakDays: Int = 0,
    val loggedDaysLast7: Int = 0,
    val avgCaloriesLast7: Double? = null,
    val avgProteinLast7: Double? = null,
    val avgFiberLast7: Double? = null,
    val proteinTargetDays: Int = 0,
    val onTargetDays: Int = 0,
    val weightChange30dKg: Double? = null,
    val daysOnPlan: Int = 0,
)

/** Small pure analytics helpers used by Home, Progress and Plan screens. */
object InsightEngine {
    /** Consecutive logged days ending today (or yesterday, if today has not been logged yet). */
    fun computeStreak(loggedDays: Set<Long>, todayEpochDay: Long): Int {
        var cursor = if (todayEpochDay in loggedDays) todayEpochDay else todayEpochDay - 1
        var streak = 0
        while (cursor in loggedDays) {
            streak++
            cursor--
        }
        return streak
    }

    /**
     * @param dailyByDay totals per epoch day (only days with at least one entry need to be present)
     * @param entryCountByDay number of diary rows per epoch day (optional, for a more robust streak)
     */
    fun summarize(
        dailyByDay: Map<Long, DayTotals>,
        entryCountByDay: Map<Long, Int> = emptyMap(),
        weights: List<WeightPoint> = emptyList(),
        plan: EnergyPlan? = null,
        today: LocalDate = LocalDate.now(),
    ): InsightSummary {
        val todayDay = today.toEpochDay()
        val loggedDays = dailyByDay.filterValues { it.caloriesKcal > 0 }.keys + entryCountByDay.filterValues { it > 0 }.keys
        val last7 = (todayDay - 6)..todayDay
        val loggedLast7 = last7.filter { it in loggedDays }

        fun avg(selector: (DayTotals) -> Double): Double? =
            if (loggedLast7.isEmpty()) null
            else loggedLast7.sumOf { selector(dailyByDay[it] ?: DayTotals()) } / loggedLast7.size

        val sortedWeights = weights.filter { it.epochDay <= todayDay && it.weightKg > 0 }.sortedBy { it.epochDay }
        var weightChange30: Double? = null
        if (sortedWeights.isNotEmpty()) {
            val latest = sortedWeights.last()
            val baseline = sortedWeights.lastOrNull { it.epochDay <= todayDay - 30 } ?: sortedWeights.first()
            if (baseline.epochDay < latest.epochDay) weightChange30 = latest.weightKg - baseline.weightKg
        }

        return InsightSummary(
            streakDays = computeStreak(loggedDays, todayDay),
            loggedDaysLast7 = loggedLast7.size,
            avgCaloriesLast7 = avg { it.caloriesKcal },
            avgProteinLast7 = avg { it.proteinG },
            avgFiberLast7 = avg { it.fiberG },
            proteinTargetDays = if (plan != null && plan.proteinG > 0) {
                loggedLast7.count { (dailyByDay[it]?.proteinG ?: 0.0) >= plan.proteinG * 0.9 }
            } else 0,
            onTargetDays = if (plan != null && plan.targetKcal > 0) {
                loggedLast7.count { day ->
                    abs((dailyByDay[day]?.caloriesKcal ?: 0.0) - plan.targetKcal) <= plan.targetKcal * 0.10
                }
            } else 0,
            weightChange30dKg = weightChange30,
            daysOnPlan = loggedDays.size,
        )
    }
}
