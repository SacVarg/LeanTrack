package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.fitness.WeightTrendAnalyzer
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.ChartPlaceholder
import com.sacvarg.leantrack.ui.components.ChartSeries
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.LineChart
import com.sacvarg.leantrack.ui.components.MacroBar
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.PrimaryButton
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.StatTile
import com.sacvarg.leantrack.ui.theme.MacroColors
import com.sacvarg.leantrack.ui.util.Format
import kotlin.math.roundToInt

@Composable
fun PlanScreen(vm: AppViewModel) {
    val profile by vm.profile.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val dailyTotals by vm.dailyTotals.collectAsStateWithLifecycle()
    var draft by remember(profile) { mutableStateOf(profile.toDraft()) }
    var showErrors by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val errors = remember(draft) { draft.validationErrors() }
    val todayTotals = dailyTotals[today.toEpochDay()] ?: DayTotals()

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text("Your plan", style = MaterialTheme.typography.headlineSmall)
                Text("Calculated from your profile and updated as your weight changes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            when (plan.direction) {
                                GoalDirection.LOSE -> "Fat-loss plan"
                                GoalDirection.GAIN -> "Lean-gain plan"
                                GoalDirection.MAINTAIN -> "Maintenance plan"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            when (plan.direction) {
                                GoalDirection.LOSE -> "A steady deficit that protects muscle"
                                GoalDirection.GAIN -> "A controlled surplus to build lean mass"
                                GoalDirection.MAINTAIN -> "Eating around your maintenance needs"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Pill(
                        text = if (plan.capped) "Pace capped" else "${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg/wk",
                        container = if (plan.capped) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
                        content = if (plan.capped) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Daily calorie target", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "${plan.targetKcal.roundToInt()}",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("kcal per day", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (plan.deficitKcal >= 0) "−${plan.deficitKcal.roundToInt()} kcal" else "+${(-plan.deficitKcal).roundToInt()} kcal",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            if (plan.deficitKcal >= 0) "from maintenance" else "above maintenance",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile("BMR", "${plan.bmr.roundToInt()}", Modifier.weight(1f), sub = "kcal at rest")
                    StatTile("Maintenance", "${plan.maintenanceKcal.roundToInt()}", Modifier.weight(1f), sub = "kcal / day", accent = MaterialTheme.colorScheme.onSurface)
                    StatTile("BMI", Format.oneDecimal(plan.bmi), Modifier.weight(1f), sub = plan.bmiCategory, accent = MaterialTheme.colorScheme.tertiary)
                }
                if (plan.warnings.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        plan.warnings.forEach { warning ->
                            Text("• $warning", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Timeline", subtitle = "Estimated from your current weight and pace") {
                val weeks = plan.estimatedWeeks
                if (weeks != null && weeks > 0) {
                    Text(
                        "About ${weeks.roundToInt()} weeks",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    plan.targetDate?.let {
                        Text("Estimated goal date: ${Format.dateLong(it)}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        "${Format.weight(profile.weightKg)} → ${Format.weight(profile.targetWeightKg)} at ${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg per week" +
                            if (plan.capped && plan.requestedPaceKgPerWeek > plan.effectivePaceKgPerWeek) {
                                " (requested ${Format.oneDecimal(plan.requestedPaceKgPerWeek)} kg/week was capped for safety)"
                            } else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    Text(
                        if (plan.direction == GoalDirection.MAINTAIN) "You're maintaining your current weight. Change your goal weight below to switch to fat loss or lean gain."
                        else "Set a goal weight below to see a timeline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val projection = remember(profile, plan) { WeightTrendAnalyzer.projection(profile, plan) }
                if (projection.size >= 2) {
                    Spacer(Modifier.height(12.dp))
                    LineChart(
                        series = listOf(
                            ChartSeries(
                                label = "Projected weight",
                                color = MaterialTheme.colorScheme.primary,
                                points = projection.map { it.week.toFloat() to it.weightKg.toFloat() },
                                fill = true,
                            )
                        ),
                        yTarget = profile.targetWeightKg.toFloat(),
                        yTargetLabel = "Goal ${Format.oneDecimal(profile.targetWeightKg)} kg",
                        yFormat = { Format.oneDecimal(it.toDouble()) },
                        xLabels = listOf("Now", "${projection.last().week} weeks"),
                        legend = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            SectionCard(title = "Macros & limits", subtitle = "Targets you're aiming for each day") {
                MacroBar("Protein", todayTotals.proteinG, plan.proteinG, MacroColors.protein)
                Spacer(Modifier.height(12.dp))
                MacroBar("Carbohydrates", todayTotals.carbsG, plan.carbsG, MacroColors.carbs)
                Spacer(Modifier.height(12.dp))
                MacroBar("Fat", todayTotals.fatG, plan.fatG, MacroColors.fat)
                Spacer(Modifier.height(12.dp))
                MacroBar("Fibre", todayTotals.fiberG, plan.fiberG, MacroColors.fiber)
                Spacer(Modifier.height(12.dp))
                MacroBar("Added sugar (limit)", todayTotals.sugarG, plan.addedSugarLimitG, MacroColors.sugar, isLimit = true)
                Spacer(Modifier.height(12.dp))
                MacroBar("Saturated fat (limit)", todayTotals.saturatedFatG, plan.saturatedFatLimitG, MacroColors.saturatedFat, isLimit = true)
                Spacer(Modifier.height(12.dp))
                MacroBar("Sodium (limit)", todayTotals.sodiumMg, plan.sodiumLimitMg, MacroColors.sodium, unit = "mg", isLimit = true)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile("Water", "${plan.waterMl.roundToInt()} ml", Modifier.weight(1f), sub = "daily goal", accent = MacroColors.water)
                    StatTile("Protein share", "${(plan.proteinG * 4 / plan.targetKcal * 100).roundToInt()}%", Modifier.weight(1f), sub = "of calories", accent = MacroColors.protein)
                    StatTile("Fat share", "${(plan.fatG * 9 / plan.targetKcal * 100).roundToInt()}%", Modifier.weight(1f), sub = "of calories", accent = MacroColors.fat)
                }
            }
        }

        item {
            SectionCard(title = "Adjust your plan", subtitle = "Change your goal weight, pace, routine or food preference") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(
                        value = draft.targetWeightKg,
                        onValueChange = { draft = draft.copy(targetWeightKg = it) },
                        label = "Goal weight",
                        suffix = "kg",
                        modifier = Modifier.fillMaxWidth(),
                        isError = showErrors && errors.containsKey("target"),
                        supportingText = (if (showErrors) errors["target"] else null) ?: "Current weight ${Format.weight(profile.weightKg)}",
                    )
                    PaceFields(draft, { draft = it })
                    ActivityFields(draft, { draft = it })
                    DietFields(draft, { draft = it })
                    if (showErrors && errors.isNotEmpty()) {
                        Text(
                            errors.values.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    message?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    PrimaryButton(
                        text = "Save plan changes",
                        onClick = {
                            showErrors = true
                            val updated = draft.toProfileOrNull(profile)
                            if (updated == null) {
                                message = null
                                return@PrimaryButton
                            }
                            vm.saveProfile(updated, addWeightIfChanged = false)
                            showErrors = false
                            message = "Plan updated. Your targets have been recalculated."
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (profile.calorieAdjustment != 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Adaptive adjustment", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Your target includes ${if (profile.calorieAdjustment > 0) "+" else ""}${profile.calorieAdjustment} kcal/day from weight-trend feedback.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = {
                                vm.resetAdjustment()
                                message = "Adaptive adjustment removed. Your target is back to the formula-based plan."
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "How this is calculated", subtitle = "Transparent maths, no black boxes") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "1. Resting energy (Mifflin–St Jeor): 10 × weight (kg) + 6.25 × height (cm) − 5 × age − 161 (female) or + 5 (male).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "2. Maintenance (TDEE) = BMR × activity factor (${Format.oneDecimal(profile.activityLevel.factor)} for ${profile.activityLevel.label.lowercase()}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "3. Pace: 1 kg of body weight ≈ 7,700 kcal, so a ${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg/week pace is about ${(plan.effectivePaceKgPerWeek * 7700 / 7).roundToInt()} kcal/day. Deficits are capped at 25% below maintenance and surpluses at 15% above. The daily target never drops below the safety floor (${plan.minSafeKcal.roundToInt()} kcal for your sex), and is rounded to the nearest 10 kcal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "4. Protein: ${Format.oneDecimal(profile.dietPreference.proteinFactor)} g per kg of current body weight (${profile.dietPreference.label.lowercase()} preference); fat is about ${(profile.dietPreference.fatFraction * 100).roundToInt()}% of target calories; carbohydrate fills the remainder. None of the macro targets go below safe minimums.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "5. Supporting targets: fibre 14 g per 1,000 kcal, added sugar under 10% of calories, saturated fat under 10% of calories, sodium under 2,000 mg, and water 35 ml per kg (1.5–4.5 L).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "6. Adaptive feedback: after 14 days and at least 5 weigh-ins, the average of your latest 7 days is compared with the previous 7 days. If progress is off-target, LeanTrack may suggest up to ±200 kcal/day (cumulative limit ±400), at most once every 14 days. You always choose whether to apply it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            InfoBanner(
                text = "LeanTrack provides general nutrition and weight-management guidance and is not medical advice. Consult a qualified professional before making significant dietary changes, especially if you are pregnant, breastfeeding, under 18, or managing a medical condition.",
                icon = Icons.Outlined.Calculate,
            )
        }
    }
}
