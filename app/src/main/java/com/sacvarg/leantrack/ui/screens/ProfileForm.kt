package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sacvarg.leantrack.core.model.ActivityLevel
import com.sacvarg.leantrack.core.model.DietPreference
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.Sex
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.fitness.EnergyCalculator
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.ChoiceRow
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.TextInputField
import com.sacvarg.leantrack.ui.util.Format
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

    val maxSafePace: Double
        get() {
            val w = weightValue ?: 70.0
            return min(1.0, max(0.25, w * 0.01))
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
    val safePace = when (direction) {
        GoalDirection.LOSE -> pace.coerceIn(0.25, min(1.0, max(0.25, w * 0.01)))
        GoalDirection.GAIN -> pace.coerceIn(0.2, 0.5)
        GoalDirection.MAINTAIN -> 0.0
    }
    return UserProfile(
        name = name.trim().take(40),
        sex = sex,
        age = ageValue!!,
        heightCm = heightValue!!,
        weightKg = w,
        targetWeightKg = t,
        activityLevel = activity,
        paceKgPerWeek = safePace,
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
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Pace", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                when (direction) {
                    GoalDirection.GAIN -> "${Format.oneDecimal(draft.pace)} kg/week gain"
                    GoalDirection.LOSE -> "${Format.oneDecimal(draft.pace)} kg/week loss"
                    else -> "Maintain"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        when (direction) {
            GoalDirection.LOSE -> {
                val max = draft.maxSafePace.toFloat().coerceAtLeast(0.25f)
                Slider(
                    value = draft.pace.toFloat().coerceIn(0.25f, max),
                    onValueChange = { v -> onChange(draft.copy(pace = (v * 4).roundToInt() / 4.0)) },
                    valueRange = 0.25f..max,
                    steps = 2,
                )
                Text(
                    "0.25–1.0 kg per week is generally safe; slower is easier to sustain. LeanTrack caps deficits at 25% below maintenance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GoalDirection.GAIN -> {
                Slider(
                    value = draft.pace.toFloat().coerceIn(0.2f, 0.5f),
                    onValueChange = { v -> onChange(draft.copy(pace = (v * 10).roundToInt() / 10.0)) },
                    valueRange = 0.2f..0.5f,
                    steps = 2,
                )
                Text(
                    "0.2–0.5 kg per week limits fat gain while building muscle. Surplus is capped at 15% above maintenance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                Text(
                    "You'll eat around your maintenance calories. Add a different goal weight to switch to fat loss or lean gain.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
