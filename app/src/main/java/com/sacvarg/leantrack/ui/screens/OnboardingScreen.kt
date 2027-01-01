package com.sacvarg.leantrack.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.PrimaryButton
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.SecondaryButton
import com.sacvarg.leantrack.ui.util.Format
import kotlin.math.roundToInt

private const val STEP_COUNT = 5

@Composable
fun OnboardingScreen(vm: AppViewModel) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(ProfileDraft()) }
    var showErrors by remember { mutableStateOf(false) }
    val errors = remember(draft) { draft.validationErrors() }
    val profile = remember(draft) { draft.toProfileOrNull() }

    BackHandler(enabled = step > 0) { step-- }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background, tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (step > 0) {
                        SecondaryButton(
                            text = "Back",
                            onClick = { step-- },
                            modifier = Modifier.weight(1f),
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                        )
                    }
                    PrimaryButton(
                        text = when (step) {
                            0 -> "Get started"
                            STEP_COUNT - 1 -> "Start tracking"
                            else -> "Continue"
                        },
                        onClick = {
                            when (step) {
                                0 -> step = 1
                                STEP_COUNT - 1 -> profile?.let { vm.completeOnboarding(it) }
                                else -> {
                                    if (errors.isNotEmpty()) {
                                        showErrors = true
                                    } else {
                                        showErrors = false
                                        step++
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(if (step > 0) 1.4f else 1f),
                        enabled = step != STEP_COUNT - 1 || profile != null,
                        icon = if (step == STEP_COUNT - 1) Icons.Filled.CheckCircle else null,
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            if (step > 0) {
                LinearProgressIndicator(
                    progress = { step / (STEP_COUNT - 1).toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Step $step of ${STEP_COUNT - 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            AnimatedContent(targetState = step, label = "onboarding-step") { current ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (current) {
                        0 -> WelcomeStep()
                        1 -> {
                            Text("About you", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "These details drive your calorie and protein targets. Nothing leaves your phone.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SectionCard(title = "Personal details") {
                                NameSexAgeFields(draft, { draft = it }, if (showErrors) errors else emptyMap())
                            }
                            SectionCard(title = "Body measurements") {
                                BodyFields(draft, { draft = it }, if (showErrors) errors else emptyMap())
                            }
                        }
                        2 -> {
                            Text("Your routine", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "Activity level sets your maintenance calories; food preference adjusts the protein and fat split.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SectionCard { ActivityFields(draft, { draft = it }) }
                            SectionCard { DietFields(draft, { draft = it }) }
                        }
                        3 -> {
                            Text("Choose your pace", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "A steady pace protects muscle and is easier to keep. You can change this any time.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SectionCard { PaceFields(draft, { draft = it }) }
                            SectionCard(title = "Live preview") { PlanPreviewCard(draft) }
                        }
                        else -> {
                            Text(
                                when (profile?.goalDirection) {
                                    com.sacvarg.leantrack.core.model.GoalDirection.LOSE -> "Your fat-loss plan"
                                    com.sacvarg.leantrack.core.model.GoalDirection.GAIN -> "Your lean-gain plan"
                                    com.sacvarg.leantrack.core.model.GoalDirection.MAINTAIN -> "Your maintenance plan"
                                    null -> "Your plan"
                                },
                                style = MaterialTheme.typography.headlineMedium,
                            )
                            if (profile == null) {
                                Text("Please go back and check your details.", color = MaterialTheme.colorScheme.error)
                            } else {
                                val plan = remember(profile) { com.sacvarg.leantrack.fitness.EnergyCalculator.calculate(profile) }
                                FinalPlanSummary(profile, plan)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(92.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Flag, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("LeanTrack", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Text("Sustainable nutrition, built for Indian kitchens", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(22.dp))
        FeatureRow(Icons.Outlined.Restaurant, "2,500+ foods, offline", "Idli, dosa, porotta, thoran, biryani, packaged labels and more — with sources and confidence on every entry.")
        FeatureRow(Icons.Outlined.AutoAwesome, "A plan that adapts", "Calories, protein and a realistic timeline — recalculated from your 7-day weight trend every two weeks.")
        FeatureRow(Icons.Outlined.Lock, "Private by design", "No account, no ads, no tracking. Your diary and weight history stay on this device.")
        Spacer(Modifier.height(6.dp))
        Text(
            "LeanTrack offers general nutrition guidance and is not a substitute for medical advice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, body: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FinalPlanSummary(profile: com.sacvarg.leantrack.core.model.UserProfile, plan: com.sacvarg.leantrack.core.model.EnergyPlan) {
    if (plan.direction != com.sacvarg.leantrack.core.model.GoalDirection.MAINTAIN) {
        SectionCard(title = "Your goal vs LeanTrack's recommendation") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryLine(
                    label = "Your desired pace",
                    value = "${Format.oneDecimal(plan.requestedPaceKgPerWeek)} kg/week",
                    sub = "Theoretical ${kotlin.math.abs(plan.desiredDeficitKcal).roundToInt()} kcal/day ${if (plan.direction == com.sacvarg.leantrack.core.model.GoalDirection.LOSE) "deficit" else "surplus"} · desired target ${plan.desiredTargetKcal.roundToInt()} kcal",
                )
                SummaryLine(
                    label = "App's safe plan",
                    value = "${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg/week",
                    sub = "Recommended safe target ${plan.recommendedTargetKcal.roundToInt()} kcal/day · ${plan.safetyStatus.label}",
                )
                if (plan.safetyStatus != com.sacvarg.leantrack.core.model.SafetyStatus.SAFE) {
                    Text(
                        "Your slider selection is kept as ${Format.oneDecimal(plan.requestedPaceKgPerWeek)} kg/week; nothing was changed silently. The plan below uses the safer effective pace.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
    SectionCard(title = "Daily targets") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryLine("Calories", "${plan.targetKcal.roundToInt()} kcal", "maintenance ${plan.maintenanceKcal.roundToInt()} kcal")
            SummaryLine("Protein", "${plan.proteinG.roundToInt()} g", "${(plan.proteinG * 4 / plan.targetKcal * 100).roundToInt()}% of calories")
            SummaryLine("Carbohydrates", "${plan.carbsG.roundToInt()} g", "${(plan.carbsG * 4 / plan.targetKcal * 100).roundToInt()}% of calories")
            SummaryLine("Fat", "${plan.fatG.roundToInt()} g", "${(plan.fatG * 9 / plan.targetKcal * 100).roundToInt()}% of calories")
            SummaryLine("Fibre", "${plan.fiberG.roundToInt()} g", "${plan.waterMl.roundToInt()} ml water")
        }
    }
    SectionCard(title = "Timeline") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val weeks = plan.estimatedWeeks
            if (weeks != null && weeks > 0) {
                Text(
                    "About ${weeks.roundToInt()} weeks at ${Format.oneDecimal(plan.effectivePaceKgPerWeek)} kg/week",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                plan.targetDate?.let {
                    Text("Estimated goal date: ${Format.dateLong(it)}", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Text(
                    if (plan.direction == com.sacvarg.leantrack.core.model.GoalDirection.MAINTAIN) "Maintaining your current weight"
                    else "Enter a pace and goal weight to see a timeline",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                "BMI ${Format.oneDecimal(plan.bmi)} (${plan.bmiCategory}) · goal BMI ${Format.oneDecimal(plan.goalBmi)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (plan.warnings.isNotEmpty()) {
        SectionCard(title = "Good to know") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.warnings.forEach { warning ->
                    Text("• $warning", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    SectionCard(title = "How we calculate") {
        Text(
            "Mifflin-St Jeor BMR × activity factor gives maintenance. Your pace sets a deficit (capped at 25% below maintenance, never under ${plan.minSafeKcal.roundToInt()} kcal). Protein is set per kg of body weight, fat as a share of calories, and the rest comes from carbs.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SummaryLine(label: String, value: String, sub: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}
