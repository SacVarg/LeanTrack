package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.WeightPoint
import com.sacvarg.leantrack.fitness.TrendDirection
import com.sacvarg.leantrack.fitness.WeightTrendAnalyzer
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.ChartPlaceholder
import com.sacvarg.leantrack.ui.components.ChartSeries
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.LineChart
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.SelectChip
import com.sacvarg.leantrack.ui.components.StatTile
import com.sacvarg.leantrack.ui.theme.MacroColors
import com.sacvarg.leantrack.ui.util.Format
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ProgressScreen(vm: AppViewModel) {
    val today by vm.today.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val weights by vm.weights.collectAsStateWithLifecycle()
    val trend by vm.weightTrend.collectAsStateWithLifecycle()
    val insights by vm.insights.collectAsStateWithLifecycle()
    var weightText by rememberSaveable { mutableStateOf("") }
    var dayOffset by rememberSaveable { mutableIntStateOf(0) }
    var addMessage by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<WeightPoint?>(null) }

    val sorted = remember(weights) { weights.sortedBy { it.epochDay } }
    val chartPoints = remember(sorted, today) {
        // Show up to the last 120 days, but always keep at least the latest 10 entries.
        val cutoff = today.minusDays(119).toEpochDay()
        val recent = sorted.filter { it.epochDay >= cutoff }
        if (recent.size >= 10) recent else sorted.takeLast(10)
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text("Progress", style = MaterialTheme.typography.headlineSmall)
                Text("Trends matter more than any single weigh-in.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            SectionCard(title = "Weight trend", subtitle = if (chartPoints.isEmpty()) "No weigh-ins yet" else "${chartPoints.size} weigh-ins shown · goal ${Format.weight(profile.targetWeightKg)}") {
                if (chartPoints.size < 2) {
                    ChartPlaceholder(
                        text = if (chartPoints.isEmpty()) "Log your weight to see your trend" else "Log at least two weigh-ins to draw a trend line",
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                    )
                } else {
                    val xStart = chartPoints.first().epochDay.toFloat()
                    val rawPoints = chartPoints.map { (it.epochDay - chartPoints.first().epochDay).toFloat() to it.weightKg.toFloat() }
                    val smoothed = WeightTrendAnalyzer.smoothed(chartPoints)
                    val smoothPoints = smoothed.map { (it.epochDay - chartPoints.first().epochDay).toFloat() to it.weightKg.toFloat() }
                    val series = buildList {
                        add(ChartSeries("Weigh-ins", MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), rawPoints, showDots = sorted.size <= 45, fill = false))
                        if (smoothPoints.size >= 2) {
                            add(ChartSeries("7-day average", MaterialTheme.colorScheme.primary, smoothPoints, showDots = false, fill = true))
                        }
                    }
                    val first = chartPoints.first()
                    val last = chartPoints.last()
                    LineChart(
                        series = series,
                        yTarget = profile.targetWeightKg.toFloat(),
                        yTargetLabel = "Goal ${Format.oneDecimal(profile.targetWeightKg)} kg",
                        yFormat = { Format.oneDecimal(it.toDouble()) },
                        xLabels = listOf(Format.dateShort(first.date), Format.dateShort(first.date.plusDays((last.epochDay - first.epochDay) / 2)), Format.dateShort(last.date)),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    @Suppress("UNUSED_VARIABLE") val unused = xStart
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile(
                        label = "Latest",
                        value = trend.latestKg?.let { Format.oneDecimal(it) } ?: "—",
                        sub = trend.latestDateEpochDay?.let { "kg · ${Format.dateShort(LocalDate.ofEpochDay(it))}" } ?: "kg",
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "7-day change",
                        value = trend.weeklyChangeKg?.let { Format.signed(it) } ?: "—",
                        sub = "kg / week",
                        modifier = Modifier.weight(1f),
                        accent = when (trend.direction) {
                            TrendDirection.LOSING -> if (profile.goalDirection == GoalDirection.LOSE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            TrendDirection.GAINING -> if (profile.goalDirection == GoalDirection.GAIN) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                    StatTile(
                        label = "To goal",
                        value = trend.latestKg?.let { Format.oneDecimal(abs(it - profile.targetWeightKg)) } ?: "—",
                        sub = "kg left",
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Spacer(Modifier.height(8.dp))
                val directionText = when (trend.direction) {
                    TrendDirection.LOSING -> "Losing about ${Format.oneDecimal(abs(trend.weeklyChangeKg ?: 0.0))} kg per week"
                    TrendDirection.GAINING -> "Gaining about ${Format.oneDecimal(abs(trend.weeklyChangeKg ?: 0.0))} kg per week"
                    TrendDirection.STABLE -> "Weight is stable week to week"
                    TrendDirection.INSUFFICIENT -> "Keep logging weigh-ins — a trend appears after about two weeks"
                }
                Text(
                    "$directionText. Total change since first weigh-in: ${trend.totalChangeKg?.let { Format.signed(it) } ?: "—"} kg.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SectionCard(title = "Log a weigh-in", subtitle = "Weigh yourself under similar conditions (e.g. morning, before breakfast)") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SelectChip("Today", dayOffset == 0, { dayOffset = 0 }, Modifier.weight(1f))
                    SelectChip("Yesterday", dayOffset == 1, { dayOffset = 1 }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NumberField(
                        value = weightText,
                        onValueChange = { weightText = it },
                        label = "Weight",
                        suffix = "kg",
                        modifier = Modifier.weight(1f),
                        isError = addMessage != null && weightText.toDoubleOrNull() == null && weightText.isNotBlank(),
                    )
                    Button(
                        onClick = {
                            val kg = weightText.toDoubleOrNull()
                            if (kg == null) {
                                addMessage = "Enter a weight in kilograms (e.g. 72.4)"
                            } else {
                                val date = LocalDate.now().minusDays(dayOffset.toLong())
                                vm.addWeight(date, kg) { error ->
                                    addMessage = error ?: "Saved ${Format.weight(kg)} for ${Format.dateMedium(date)}"
                                    if (error == null) weightText = ""
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(54.dp),
                    ) { Text("Log") }
                }
                addMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        val recommendation = trend.recommendation
        item {
            SectionCard(title = "Adaptive plan check", subtitle = "A gentle, data-driven adjustment every two weeks") {
                when {
                    recommendation != null -> {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(recommendation.reason, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Based on ${recommendation.basedOnDays} days of data · weekly trend ${Format.signed(recommendation.weeklyChangeKg)} kg",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    vm.applyAdjustment(recommendation)
                                    addMessage = null
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    if (recommendation.deltaKcalPerDay < 0) "Adjust ${recommendation.deltaKcalPerDay} kcal/day"
                                    else "Adjust +${recommendation.deltaKcalPerDay} kcal/day"
                                )
                            }
                            OutlinedButton(onClick = { vm.declineAdjustment() }, shape = RoundedCornerShape(14.dp)) { Text("Keep current") }
                        }
                    }
                    trend.dataSufficientForAdvice -> {
                        Text(
                            "Your trend is being tracked. LeanTrack checks again after two weeks, or sooner if your weight trend changes direction.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> {
                        Text(
                            "Log at least 5 weigh-ins across 14 days and LeanTrack will compare your last 7 days with the 7 before it. If your real-world trend differs from your plan, it can suggest a change of up to ±200 kcal/day (never more often than every 14 days).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (profile.calorieAdjustment != 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill(
                            text = "Adaptive adjustment ${if (profile.calorieAdjustment > 0) "+" else ""}${profile.calorieAdjustment} kcal/day in your plan",
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { vm.resetAdjustment() }) { Text("Reset") }
                    }
                }
            }
        }

        item {
            val projection = remember(profile, plan) { WeightTrendAnalyzer.projection(profile, plan) }
            SectionCard(title = "Projected path", subtitle = "If you stay near your target calories") {
                if (projection.size < 2) {
                    ChartPlaceholder(
                        text = if (plan.direction == GoalDirection.MAINTAIN) "Maintaining weight — no projection needed"
                        else "Set a goal weight and pace in Plan to see a projection",
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                    )
                } else {
                    LineChart(
                        series = listOf(
                            ChartSeries(
                                label = "Projected weight",
                                color = MaterialTheme.colorScheme.tertiary,
                                points = projection.map { it.week.toFloat() to it.weightKg.toFloat() },
                                fill = true,
                            )
                        ),
                        yTarget = profile.targetWeightKg.toFloat(),
                        yTargetLabel = "Goal ${Format.oneDecimal(profile.targetWeightKg)} kg",
                        yFormat = { Format.oneDecimal(it.toDouble()) },
                        xLabels = listOf("Now", "${projection.last().week} wks"),
                        legend = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        plan.estimatedWeeks?.let { weeks ->
                            "About ${weeks.roundToInt()} weeks at ${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg/week" +
                                (plan.targetDate?.let { " · target date ${Format.dateLong(it)}" } ?: "")
                        } ?: "Projection shown for up to 52 weeks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SectionCard(title = "Insights", subtitle = "Your last 7 days at a glance") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile("Streak", "${insights.streakDays} ${if (insights.streakDays == 1) "day" else "days"}", Modifier.weight(1f), sub = "logging", accent = MaterialTheme.colorScheme.tertiary)
                    StatTile("Logged", "${insights.loggedDaysLast7}/7", Modifier.weight(1f), sub = "days this week")
                    StatTile("On target", "${insights.onTargetDays}", Modifier.weight(1f), sub = "within 10%")
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile(
                        label = "Avg calories",
                        value = insights.avgCaloriesLast7?.let { it.roundToInt().toString() } ?: "—",
                        sub = "per logged day",
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "Avg protein",
                        value = insights.avgProteinLast7?.let { "${it.roundToInt()} g" } ?: "—",
                        sub = "${insights.proteinTargetDays} days on target",
                        modifier = Modifier.weight(1f),
                        accent = MacroColors.protein,
                    )
                    StatTile(
                        label = "Avg fibre",
                        value = insights.avgFiberLast7?.let { "${it.roundToInt()} g" } ?: "—",
                        sub = "target ${plan.fiberG.roundToInt()} g",
                        modifier = Modifier.weight(1f),
                        accent = MacroColors.fiber,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile(
                        label = "30-day weight change",
                        value = insights.weightChange30dKg?.let { "${Format.signed(it)} kg" } ?: "—",
                        sub = "from weigh-ins",
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.tertiary,
                    )
                    StatTile(
                        label = "Days on plan",
                        value = insights.daysOnPlan.toString(),
                        sub = "since you started",
                        modifier = Modifier.weight(1f),
                    )
                }
                if (insights.loggedDaysLast7 < 4) {
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(
                        text = "Logging at least 4 days a week gives much more reliable insights. Partial days still count when you log what you actually ate.",
                        icon = Icons.Outlined.Insights,
                    )
                }
            }
        }

        item {
            SectionCard(title = "Weight history", subtitle = if (sorted.isEmpty()) "No entries yet" else "${sorted.size} entries") {
                if (sorted.isEmpty()) {
                    Text("Your weigh-ins will appear here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    sorted.asReversed().take(20).forEachIndexed { index, point ->
                        val previous = sorted.getOrNull(sorted.size - 2 - index)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.MonitorWeight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(Format.dateMedium(point.date), style = MaterialTheme.typography.bodyMedium)
                                if (point.date.year != LocalDate.now().year) {
                                    Text(point.date.year.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (previous != null) {
                                val delta = point.weightKg - previous.weightKg
                                Text(
                                    Format.signed(delta),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (delta < 0) MaterialTheme.colorScheme.primary else if (delta > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(Format.weight(point.weightKg), style = MaterialTheme.typography.titleSmall)
                            IconButton(onClick = { pendingDelete = point }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete ${Format.dateMedium(point.date)} weigh-in", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (sorted.size > 20) {
                        Text("Showing the 20 most recent entries.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    pendingDelete?.let { point ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete weigh-in?") },
            text = { Text("${Format.weight(point.weightKg)} on ${Format.dateLong(point.date)} will be removed. Your plan uses the remaining entries.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteWeight(point.epochDay)
                    pendingDelete = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}
