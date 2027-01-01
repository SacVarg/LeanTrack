package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.DietPreference
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.PaceIntensity
import com.sacvarg.leantrack.core.model.SafetyStatus
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.fitness.EnergyCalculator
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.ChoiceRow
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.TextInputField
import com.sacvarg.leantrack.ui.util.Format
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Editable string-backed profile used by onboarding and the profile editor. */
data class ProfileDraft(
    val name: String = "",
    val sex: Sex = Sex.FEMALE,
    val age: String = "30",
    val heightCm: String = "160",
    val weightKg: String = "70",
    val targetWeightKg: String = "62",
    val activity: ActivityLevel = ActivityLevel.LIGHT,
    val diet: DietPreference = DietPreference.BALANCED,
    val pace: Double = 0.5,
) {
    val ageValue: Int? get() = age.toIntOrNull()
    val heightValue: Double? get() = heightCm.toDoubleOrNull()
    val weightValue: Double? get() = weightKg.toDoubleOrNull()
    val targetValue: Double? get() = targetWeightKg.toDoubleOrNull()

    val direction: GoalDirection?
        get() {
            val w = weightValue ?: return null
            val t = targetValue ?: return null
            return when {
                t < w - 0.4 -> GoalDirection.LOSE
                t > w + 0.4 -> GoalDirection.GAIN
                else -> GoalDirection.MAINTAIN
            }
        }

    /** Upper safe fat-loss limit for display (1 % of body weight/week, max 1.0 kg/week). */
    val maxSafePace: Double
        get() {
            val w = weightValue ?: 70.0
            return min(EnergyCalculator.MAX_LOSS_KG_PER_WEEK, max(0.1, w * 0.01))
        }
}

fun UserProfile.toDraft(): ProfileDraft = ProfileDraft(
    name = name,
    sex = sex,
    age = age.toString(),
    heightCm = if (heightCm % 1.0 == 0.0) heightCm.toInt().toString() else heightCm.toString(),
    weightKg = if (weightKg % 1.0 == 0.0) weightKg.toInt().toString() else weightKg.toString(),
    targetWeightKg = if (targetWeightKg % 1.0 == 0.0) targetWeightKg.toInt().toString() else targetWeightKg.toString(),
    activity = activityLevel,
    diet = dietPreference,
    pace = paceKgPerWeek,
)

fun ProfileDraft.validationErrors(): Map<String, String> {
    val errors = LinkedHashMap<String, String>()
    val age = ageValue
    if (age == null || age !in 18..100) errors["age"] = "Enter an age between 18 and 100"
    val h = heightValue
    if (h == null || h !in 120.0..230.0) errors["height"] = "Height must be 120–230 cm"
    val w = weightValue
    if (w == null || w !in 30.0..300.0) errors["weight"] = "Weight must be 30–300 kg"
    val t = targetValue
    if (t == null || t !in 30.0..300.0) errors["target"] = "Target must be 30–300 kg"
    if (t != null && h != null && h in 120.0..230.0) {
        val goalBmi = t / ((h / 100.0) * (h / 100.0))
        if (goalBmi < 15.0) errors["target"] = "That goal weight is dangerously low for your height"
        if (goalBmi > 60.0) errors["target"] = "That goal weight looks unusually high — please check"
    }
    return errors
}

fun ProfileDraft.toProfileOrNull(existing: UserProfile? = null): UserProfile? {
    if (validationErrors().isNotEmpty()) return null
    val w = weightValue!!
    val t = targetValue!!
    val direction = direction ?: GoalDirection.MAINTAIN
    // Preserve the exact pace the user selected (including when the goal is maintenance, so
    // switching back to fat loss keeps their preference). Safety limits are applied transparently
    // by EnergyCalculator and shown as desired-vs-recommended values instead of being rewritten.
    val selectedPace = if (pace.isFinite()) pace.coerceIn(0.0, 2.0) else 0.5
    return UserProfile(
        name = name.trim().take(40),
        sex = sex,
        age = ageValue!!,
        heightCm = heightValue!!,
        weightKg = w,
        targetWeightKg = t,
        activityLevel = activity,
        paceKgPerWeek = selectedPace,
        dietPreference = diet,
        calorieAdjustment = existing?.calorieAdjustment ?: 0,
        createdAtEpochDay = existing?.createdAtEpochDay ?: 0L,
        updatedAtEpochDay = existing?.updatedAtEpochDay ?: 0L,
    )
}

@Composable
fun NameSexAgeFields(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit, errors: Map<String, String>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextInputField(
            value = draft.name,
            onValueChange = { onChange(draft.copy(name = it)) },
            label = "Name (optional)",
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Sex", style = MaterialTheme.typography.labelLarge)
        ChipGroup(options = Sex.entries.toList(), selected = draft.sex, onSelect = { onChange(draft.copy(sex = it)) }, label = { it.label })
        NumberField(
            value = draft.age,
            onValueChange = { onChange(draft.copy(age = it)) },
            label = "Age",
            suffix = "years",
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
            isError = errors.containsKey("age"),
            supportingText = errors["age"],
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun BodyFields(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit, errors: Map<String, String>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                value = draft.heightCm,
                onValueChange = { onChange(draft.copy(heightCm = it)) },
                label = "Height",
                suffix = "cm",
                isError = errors.containsKey("height"),
                modifier = Modifier.weight(1f),
            )
            NumberField(
                value = draft.weightKg,
                onValueChange = { onChange(draft.copy(weightKg = it)) },
                label = "Current weight",
                suffix = "kg",
                isError = errors.containsKey("weight"),
                modifier = Modifier.weight(1f),
            )
        }
        errors["height"]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        errors["weight"]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        NumberField(
            value = draft.targetWeightKg,
            onValueChange = { onChange(draft.copy(targetWeightKg = it)) },
            label = "Goal weight",
            suffix = "kg",
            isError = errors.containsKey("target"),
            supportingText = errors["target"] ?: "A realistic target you can maintain",
            modifier = Modifier.fillMaxWidth(),
        )
        val direction = draft.direction
        if (direction != null) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Your plan: ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Pill(
                    text = when (direction) {
                        GoalDirection.LOSE -> "Fat loss"
                        GoalDirection.GAIN -> "Lean gain"
                        GoalDirection.MAINTAIN -> "Maintain weight"
                    },
                    container = MaterialTheme.colorScheme.primaryContainer,
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
fun ActivityFields(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Activity level", style = MaterialTheme.typography.labelLarge)
        ActivityLevel.entries.forEach { level ->
            ChoiceRow(
                title = level.label,
                subtitle = level.description,
                selected = draft.activity == level,
                onClick = { onChange(draft.copy(activity = level)) },
            )
        }
    }
}

@Composable
fun DietFields(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Food preference", style = MaterialTheme.typography.labelLarge)
        Text(
            "Used only to set protein and fat targets — LeanTrack never restricts what you log.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChipGroup(options = DietPreference.entries.toList(), selected = draft.diet, onSelect = { onChange(draft.copy(diet = it)) }, label = { it.label })
    }
}

@Composable
fun PaceFields(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit) {
    val direction = draft.direction
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Weekly pace", style = MaterialTheme.typography.labelLarge)
        when (direction) {
            GoalDirection.LOSE, GoalDirection.GAIN -> {
                val isLoss = direction == GoalDirection.LOSE
                val baseOptions = if (isLoss) EnergyCalculator.WEEKLY_PACE_OPTIONS else EnergyCalculator.GAIN_PACE_OPTIONS
                // Keep a legacy or out-of-band saved pace visible on the slider instead of snapping
                // the thumb to a different value than the one shown and stored.
                val options = if (baseOptions.any { abs(it - draft.pace) < 1e-6 }) baseOptions else (baseOptions + draft.pace).sorted()
                val draftPlan = draft.toProfileOrNull()
                val plan = draftPlan?.let { EnergyCalculator.calculate(it) }
                val selectedIndex = options.indices.minByOrNull { abs(options[it] - draft.pace) } ?: 0
                val intensity = EnergyCalculator.intensityFor(draft.pace)
                val dailyDelta = EnergyCalculator.dailyDeficitForPace(draft.pace)
                val pct = if ((draft.weightValue ?: 0.0) > 0) draft.pace / draft.weightValue!! * 100.0 else 0.0
                val safety = plan?.safetyStatus
                val boxContainer = if (safety == SafetyStatus.UNSAFE) {
                    MaterialTheme.colorScheme.errorContainer
                } else if (safety == SafetyStatus.CAUTION) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
                val boxContent = if (safety == SafetyStatus.UNSAFE) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else if (safety == SafetyStatus.CAUTION) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }

                // Prominent selected value and intensity category.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(boxContainer)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (isLoss) "Your desired fat-loss pace" else "Your desired lean-gain pace",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = boxContent.copy(alpha = 0.85f),
                                )
                                Text(
                                    "${Format.oneDecimal(draft.pace)} kg / week",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = boxContent,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (isLoss) {
                                Pill(
                                    text = intensity.label,
                                    container = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                                    content = boxContent,
                                )
                            }
                        }
                        Text(
                            "≈ ${dailyDelta.roundToInt()} kcal/day ${if (isLoss) "deficit" else "surplus"} · ${Format.oneDecimal(pct)}% of body weight per week",
                            style = MaterialTheme.typography.bodySmall,
                            color = boxContent.copy(alpha = 0.9f),
                        )
                        Text(
                            if (isLoss) "Gradual is 0.1–0.3, Moderate 0.4–0.6, Fast 0.7–1.0, Aggressive above 1.0 kg/week."
                            else "0.2–0.5 kg/week limits fat gain while building muscle.",
                            style = MaterialTheme.typography.labelSmall,
                            color = boxContent.copy(alpha = 0.8f),
                        )
                    }
                }

                Slider(
                    value = selectedIndex.toFloat(),
                    onValueChange = { raw ->
                        val index = raw.roundToInt().coerceIn(options.indices)
                        val next = options[index]
                        if (next != draft.pace) onChange(draft.copy(pace = next))
                    },
                    valueRange = 0f..(options.lastIndex).toFloat(),
                    steps = (options.size - 2).coerceAtLeast(0),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isLoss) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("0.1", "0.5", "1.0", "1.5", "2.0").forEach { mark ->
                            Text(mark, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // Intensity band legend with the active band highlighted.
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PaceIntensity.entries.forEach { band ->
                            val active = band == intensity
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    band.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Text(
                                    band.rangeLabel.substringBefore(" kg").replace("Above", ">"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (plan != null) {
                    val recommendationDiffers = abs(plan.recommendedSafePaceKgPerWeek - plan.requestedPaceKgPerWeek) > 0.001 ||
                        abs(plan.recommendedTargetKcal - plan.targetKcal) > 1.0
                    val differsFromEffective = abs(plan.effectivePaceKgPerWeek - plan.requestedPaceKgPerWeek) > 0.02
                    // Pick an available slider option at or below the safe recommendation so applying it
                    // can never leave the requested pace above LeanTrack's limit.
                    val recommendedOption = options
                        .filter { it > 0.0 && it <= plan.recommendedSafePaceKgPerWeek + 1e-9 }
                        .maxOrNull()
                        ?: options.firstOrNull { it > 0.0 }
                        ?: plan.recommendedSafePaceKgPerWeek
                    when (plan.safetyStatus) {
                        SafetyStatus.SAFE -> Text(
                            "Feasible and within the safe range. LeanTrack caps deficits at 25% below maintenance and never below ${plan.minSafeKcal.roundToInt()} kcal/day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SafetyStatus.CAUTION -> InfoBanner(
                            text = if (isLoss) {
                                "Use caution at ${Format.oneDecimal(draft.pace)} kg/week (${Format.oneDecimal(pct)}% of body weight/week). " +
                                    "Suggested safer pace: ${Format.oneDecimal(recommendedOption)} kg/week · recommended safe target ${plan.recommendedTargetKcal.roundToInt()} kcal/day."
                            } else {
                                "Gaining faster than 0.5 kg/week usually adds more fat than muscle. Suggested target: ${Format.oneDecimal(plan.recommendedSafePaceKgPerWeek)} kg/week."
                            },
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        SafetyStatus.UNSAFE -> InfoBanner(
                            text = when {
                                plan.refused -> "LeanTrack won't prescribe this fat-loss deficit. " +
                                    "App's recommended safe target: ${plan.recommendedTargetKcal.roundToInt()} kcal/day (maintenance). " +
                                    "Please choose a safer goal with a qualified health professional."
                                isLoss -> "This pace is faster than LeanTrack's safe limit for you (${Format.oneDecimal(plan.maxSafePaceKgPerWeek)} kg/week, 1% of body weight). " +
                                    "Your desired goal is ${Format.oneDecimal(plan.requestedPaceKgPerWeek)} kg/week, while the app's recommended safe target is " +
                                    "${plan.recommendedTargetKcal.roundToInt()} kcal/day at ${Format.oneDecimal(recommendedOption)} kg/week."
                                else -> "This surplus is above LeanTrack's safe recommendation. " +
                                    "App's recommended safe target: ${plan.recommendedTargetKcal.roundToInt()} kcal/day at ${Format.oneDecimal(plan.recommendedSafePaceKgPerWeek)} kg/week."
                            },
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    if (recommendationDiffers && plan.recommendedSafePaceKgPerWeek > 0.0 && !plan.refused) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Your slider stays at ${Format.oneDecimal(plan.requestedPaceKgPerWeek)} kg/week — nothing is changed silently.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        TextButton(
                            onClick = { onChange(draft.copy(pace = recommendedOption)) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Text("Use recommended ${Format.oneDecimal(recommendedOption)} kg/week")
                        }
                    }
                    if (plan.refused && plan.goalBmi > 0.0 && plan.goalBmi < 18.5 && draft.heightValue != null) {
                        val minHealthy = 18.5 * (draft.heightValue!! / 100.0) * (draft.heightValue!! / 100.0)
                        Text(
                            "For your height, a goal weight of at least ${Format.oneDecimal(minHealthy)} kg stays in the healthy BMI range (18.5+).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!differsFromEffective && plan.floorApplied) {
                        Text(
                            "The calorie floor (${plan.minSafeKcal.roundToInt()} kcal/day) is active for this profile.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            else -> {
                if (direction == null) {
                    Text(
                        "Enter valid current and goal weights to choose a weekly pace.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "You'll eat around your maintenance calories. Add a different goal weight to switch to fat loss or lean gain. " +
                            "Your saved weekly pace (${Format.oneDecimal(draft.pace)} kg/week) will be used when you switch back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Compact summary of the calculated plan, shown while editing. */
@Composable
fun PlanPreviewCard(draft: ProfileDraft) {
    val profile = draft.toProfileOrNull() ?: return
    val plan = EnergyCalculator.calculate(profile)
    val hasWarnings = plan.warnings.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewStat("Daily target", "${plan.targetKcal.toInt()} kcal", Modifier.weight(1f))
            PreviewStat("Maintenance", "${plan.maintenanceKcal.toInt()} kcal", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewStat("Protein", "${plan.proteinG.roundToInt()} g", Modifier.weight(1f))
            PreviewStat("Carbs", "${plan.carbsG.roundToInt()} g", Modifier.weight(1f))
            PreviewStat("Fat", "${plan.fatG.roundToInt()} g", Modifier.weight(1f))
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("BMI ${Format.oneDecimal(plan.bmi)} · ${plan.bmiCategory}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            plan.estimatedWeeks?.let { weeks ->
                if (weeks > 0) {
                    Text(
                        "· about ${weeks.roundToInt()} weeks to goal",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (plan.direction == GoalDirection.LOSE || plan.direction == GoalDirection.GAIN) {
            val differs = abs(plan.requestedPaceKgPerWeek - plan.effectivePaceKgPerWeek) > 0.02
            Text(
                if (differs) {
                    "Desired ${Format.oneDecimal(plan.requestedPaceKgPerWeek)} kg/week → safe plan ${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg/week (${plan.targetKcal.roundToInt()} kcal/day)"
                } else {
                    "${plan.intensity.label} pace · ${Format.oneDecimal(plan.percentBodyWeightPerWeek)}% of body weight/week · ${plan.safetyStatus.label}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = when (plan.safetyStatus) {
                    SafetyStatus.UNSAFE -> MaterialTheme.colorScheme.error
                    SafetyStatus.CAUTION -> MaterialTheme.colorScheme.tertiary
                    SafetyStatus.SAFE -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        if (hasWarnings) {
            plan.warnings.forEach { warning ->
                Text("• $warning", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun PreviewStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
