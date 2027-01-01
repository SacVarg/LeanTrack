package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.data.prefs.AppSettings
import com.sacvarg.leantrack.data.seed.SeedState
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.CalorieRing
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.MacroBar
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.StatTile
import com.sacvarg.leantrack.ui.theme.MacroColors
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    vm: AppViewModel,
    onAddFood: (MealType) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenCalculator: () -> Unit,
) {
    val today by vm.today.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val dailyTotals by vm.dailyTotals.collectAsStateWithLifecycle()
    val insights by vm.insights.collectAsStateWithLifecycle()
    val weightTrend by vm.weightTrend.collectAsStateWithLifecycle()
    val seedState by vm.seedState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val entries by remember(today) { vm.container.diaryRepository.observeEntries(today.toEpochDay()) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val water by remember(today) { vm.container.progressRepository.observeWater(today.toEpochDay()) }
        .collectAsStateWithLifecycle(initialValue = 0)
    val totals = dailyTotals[today.toEpochDay()] ?: DayTotals()
    val pendingDiscovery by vm.discoveryPending.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var weightInput by rememberSaveable { mutableStateOf("") }
    var weightMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = greeting(LocalTime.now().hour, profile.name),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        Format.dateLong(today),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (insights.streakDays > 0) {
                    Pill(
                        text = "🔥 ${insights.streakDays} day streak",
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }

        if (seedState is SeedState.Seeding) {
            item {
                SectionCard(contentPadding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text((seedState as SeedState.Seeding).message, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (seedState as SeedState.Seeding).progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    )
                }
            }
        }
        if (seedState is SeedState.Error) {
            item {
                SectionCard(contentPadding = 14.dp) {
                    Text("Food database could not be loaded", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                    Text((seedState as SeedState.Error).message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { scope.launch { vm.container.foodRepository.ensureSeeded() } }) { Text("Try again") }
                }
            }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Today's energy", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when (plan.direction) {
                                com.sacvarg.leantrack.core.model.GoalDirection.LOSE -> "Fat-loss target"
                                com.sacvarg.leantrack.core.model.GoalDirection.GAIN -> "Lean-gain target"
                                else -> "Maintenance target"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Pill(
                        text = Format.kcal(totals.caloriesKcal),
                        container = MaterialTheme.colorScheme.surfaceVariant,
                        content = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CalorieRing(consumedKcal = totals.caloriesKcal, targetKcal = plan.targetKcal)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile(
                        label = "Target",
                        value = "${plan.targetKcal.roundToInt()}",
                        sub = "kcal / day",
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "Maintenance",
                        value = "${plan.maintenanceKcal.roundToInt()}",
                        sub = "kcal / day",
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.onSurface,
                    )
                    StatTile(
                        label = if (plan.deficitKcal >= 0) "Deficit" else "Surplus",
                        value = "${kotlin.math.abs(plan.deficitKcal).roundToInt()}",
                        sub = "kcal / day",
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                QuickAction("Search food", Icons.Outlined.Search, onOpenSearch, Modifier.weight(1f))
                QuickAction("Scan label", Icons.Outlined.CameraAlt, onOpenScanner, Modifier.weight(1f))
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onOpenCalculator)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Calculate, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Food Calorie Calculator", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(
                        "Scan a label, search foods or enter values — see whole pack, per serving and your portion",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                }
            }
        }

        val recommendation = weightTrend.recommendation
        if (recommendation != null) {
            item {
                SectionCard(
                    title = "A small adjustment may help",
                    subtitle = "Based on your last two weeks of weigh-ins",
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(recommendation.reason, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { vm.applyAdjustment(recommendation) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (recommendation.deltaKcalPerDay < 0) "Eat ${-recommendation.deltaKcalPerDay} kcal less"
                                else "Eat ${recommendation.deltaKcalPerDay} kcal more"
                            )
                        }
                        OutlinedButton(onClick = { vm.declineAdjustment() }, shape = RoundedCornerShape(14.dp)) { Text("Not now") }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Macros", actionLabel = "Details in Diary", onAction = { vm.selectTab(com.sacvarg.leantrack.ui.MainTab.DIARY) }) {
                MacroBar("Protein", totals.proteinG, plan.proteinG, MacroColors.protein)
                Spacer(Modifier.height(12.dp))
                MacroBar("Carbohydrates", totals.carbsG, plan.carbsG, MacroColors.carbs)
                Spacer(Modifier.height(12.dp))
                MacroBar("Fat", totals.fatG, plan.fatG, MacroColors.fat)
            }
        }

        item {
            SectionCard(title = "Fibre & limits", subtitle = "Targets to reach and limits to stay under") {
                MacroBar("Fibre", totals.fiberG, plan.fiberG, MacroColors.fiber)
                Spacer(Modifier.height(12.dp))
                MacroBar("Added sugar (max)", totals.sugarG, plan.addedSugarLimitG, MacroColors.sugar, isLimit = true)
                Spacer(Modifier.height(12.dp))
                MacroBar("Saturated fat (max)", totals.saturatedFatG, plan.saturatedFatLimitG, MacroColors.saturatedFat, isLimit = true)
                Spacer(Modifier.height(12.dp))
                MacroBar("Sodium (max)", totals.sodiumMg, plan.sodiumLimitMg, MacroColors.sodium, unit = "mg", isLimit = true)
            }
        }

        item {
            SectionCard(title = "Meals", subtitle = "Tap a meal to add food") {
                MealType.entries.forEachIndexed { index, meal ->
                    val mealTotals = entries.filter { it.meal == meal }
                    val mealKcal = mealTotals.sumOf { it.caloriesKcal }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onAddFood(meal) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(mealEmoji(meal), style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(meal.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (mealTotals.isEmpty()) "Nothing logged yet"
                                else mealTotals.joinToString(", ") { it.foodName },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Format.kcal(mealKcal), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text("+ Add", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (index < MealType.entries.lastIndex) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)))
                    }
                }
            }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WaterDrop, contentDescription = null, tint = MacroColors.water, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Water", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(
                        "${Format.ml(water)} / ${plan.waterMl.roundToInt()} ml",
                        style = MaterialTheme.typography.labelLarge,
                        color = MacroColors.water,
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { if (plan.waterMl > 0) (water / plan.waterMl).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp)),
                    color = MacroColors.water,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WaterButton("-250", Icons.Filled.Remove, Modifier.weight(1f)) { vm.addWater(today, -250) }
                    WaterButton("+250 ml", Icons.Filled.Add, Modifier.weight(1f)) { vm.addWater(today, 250) }
                    WaterButton("+500 ml", Icons.Filled.Add, Modifier.weight(1f)) { vm.addWater(today, 500) }
                }
            }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Scale, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Weight", style = MaterialTheme.typography.titleMedium)
                        val latest = weightTrend.latestKg
                        Text(
                            if (latest != null) "Latest ${Format.weight(latest)}"
                                + (weightTrend.weeklyChangeKg?.let { " · 7-day ${Format.signed(it)} kg" } ?: "")
                            else "Log your first weigh-in",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { vm.selectTab(com.sacvarg.leantrack.ui.MainTab.PROGRESS) }) { Text("Progress") }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = weightInput,
                        onValueChange = { new ->
                            val filtered = new.replace(',', '.').filter { it.isDigit() || it == '.' }
                            if (filtered.length <= 6) weightInput = filtered
                        },
                        label = { Text("Today's weight") },
                        suffix = { Text("kg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val kg = weightInput.toDoubleOrNull()
                            if (kg == null) {
                                weightMessage = "Enter a valid weight"
                            } else {
                                vm.addWeight(today, kg) { error ->
                                    weightMessage = error ?: "Weight saved"
                                    if (error == null) weightInput = ""
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Log") }
                }
                weightMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }

        item {
            SectionCard(title = "Your week", actionLabel = "All insights", onAction = { vm.selectTab(com.sacvarg.leantrack.ui.MainTab.PROGRESS) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile(
                        label = "Logged",
                        value = "${insights.loggedDaysLast7}/7",
                        sub = "days this week",
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "Avg calories",
                        value = insights.avgCaloriesLast7?.let { it.roundToInt().toString() } ?: "—",
                        sub = "per logged day",
                        modifier = Modifier.weight(1f),
                        accent = MaterialTheme.colorScheme.tertiary,
                    )
                    StatTile(
                        label = "On target",
                        value = "${insights.onTargetDays}",
                        sub = "days within 10%",
                        modifier = Modifier.weight(1f),
                        accent = if (plan.targetKcal > 0) MaterialTheme.colorScheme.primary else Color.Gray,
                    )
                }
                if (insights.loggedDaysLast7 == 0) {
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(
                        text = "Log your first meal to start your streak. Consistency matters more than perfection.",
                        icon = Icons.Outlined.Restaurant,
                    )
                }
            }
        }

        if (settings.discoveryEnabled && pendingDiscovery > 0) {
            item {
                InfoBanner(
                    text = "Looking up foods online in the background. Results will appear in search.",
                    icon = Icons.Outlined.AutoAwesome,
                )
            }
        }
    }
}

private fun greeting(hour: Int, name: String): String {
    val part = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Hello"
    }
    val trimmed = name.trim()
    return if (trimmed.isEmpty()) part else "$part, ${trimmed.substringBefore(' ')}"
}

fun mealEmoji(meal: MealType): String = when (meal) {
    MealType.BREAKFAST -> "🌅"
    MealType.LUNCH -> "☀️"
    MealType.SNACKS -> "🍎"
    MealType.DINNER -> "🌙"
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun WaterButton(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        modifier = modifier,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
