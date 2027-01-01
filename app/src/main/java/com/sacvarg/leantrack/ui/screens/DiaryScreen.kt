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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.DiaryEntry
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.BarChart
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.EmptyState
import com.sacvarg.leantrack.ui.components.MacroBar
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.theme.MacroColors
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DiaryScreen(
    vm: AppViewModel,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    onAddFood: (LocalDate, MealType) -> Unit,
) {
    val today by vm.today.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val dailyTotals by vm.dailyTotals.collectAsStateWithLifecycle()
    val entries by remember(date) { vm.container.diaryRepository.observeEntries(date.toEpochDay()) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val totals = dailyTotals[date.toEpochDay()] ?: DayTotals()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<DiaryEntry?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { onDateChange(date.minusDays(1)) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day")
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(Format.relativeDay(date, today), style = MaterialTheme.typography.titleLarge)
                    Text(Format.dateLong(date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(
                    onClick = { onDateChange(date.plusDays(1)) },
                    enabled = date < today,
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day")
                }
            }
            if (date != today) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { onDateChange(today) }) { Text("Jump to today") }
                }
            }
        }

        item {
            SectionCard {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Energy", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                "${totals.caloriesKcal.roundToInt()}",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                " / ${plan.targetKcal.roundToInt()} kcal",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                    val remaining = plan.targetKcal - totals.caloriesKcal
                    Text(
                        text = if (remaining >= 0) "${remaining.roundToInt()} left" else "${(-remaining).roundToInt()} over",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (remaining >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { if (plan.targetKcal > 0) (totals.caloriesKcal / plan.targetKcal).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp)),
                    color = if (totals.caloriesKcal > plan.targetKcal * 1.05) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                MacroBar("Protein", totals.proteinG, plan.proteinG, MacroColors.protein)
                Spacer(Modifier.height(10.dp))
                MacroBar("Carbs", totals.carbsG, plan.carbsG, MacroColors.carbs)
                Spacer(Modifier.height(10.dp))
                MacroBar("Fat", totals.fatG, plan.fatG, MacroColors.fat)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MiniStat("Fibre", "${Format.grams(totals.fiberG)} / ${plan.fiberG.roundToInt()} g", totals.fiberG <= plan.fiberG * 1.05)
                    MiniStat("Sugar", "${Format.grams(totals.sugarG)} / ${plan.addedSugarLimitG.roundToInt()} g", totals.sugarG <= plan.addedSugarLimitG * 1.05)
                    MiniStat("Sat fat", "${Format.grams(totals.saturatedFatG)} / ${plan.saturatedFatLimitG.roundToInt()} g", totals.saturatedFatG <= plan.saturatedFatLimitG * 1.05)
                    MiniStat("Sodium", "${totals.sodiumMg.roundToInt()} / ${plan.sodiumLimitMg.roundToInt()}", totals.sodiumMg <= plan.sodiumLimitMg * 1.05)
                }
            }
        }

        item {
            val week = (6 downTo 0).map { date.minusDays(it.toLong()) }
            SectionCard(title = "This week", subtitle = "Calories per day against your target") {
                BarChart(
                    values = week.map { dailyTotals[it.toEpochDay()]?.caloriesKcal?.toFloat() ?: 0f },
                    labels = week.map { it.format(DateTimeFormatter.ofPattern("EE", Locale.getDefault())).take(2) },
                    target = plan.targetKcal.toFloat(),
                    barColor = MaterialTheme.colorScheme.primary,
                )
            }
        }

        item {
            MealHeader(MealType.BREAKFAST, entries, onAddFood = { onAddFood(date, MealType.BREAKFAST) })
            entries.filter { it.meal == MealType.BREAKFAST }.forEach { entry ->
                EntryRow(entry, onEdit = { editing = entry })
            }
        }
        item {
            MealHeader(MealType.LUNCH, entries, onAddFood = { onAddFood(date, MealType.LUNCH) })
            entries.filter { it.meal == MealType.LUNCH }.forEach { entry ->
                EntryRow(entry, onEdit = { editing = entry })
            }
        }
        item {
            MealHeader(MealType.SNACKS, entries, onAddFood = { onAddFood(date, MealType.SNACKS) })
            entries.filter { it.meal == MealType.SNACKS }.forEach { entry ->
                EntryRow(entry, onEdit = { editing = entry })
            }
        }
        item {
            MealHeader(MealType.DINNER, entries, onAddFood = { onAddFood(date, MealType.DINNER) })
            entries.filter { it.meal == MealType.DINNER }.forEach { entry ->
                EntryRow(entry, onEdit = { editing = entry })
            }
        }

        if (entries.isEmpty()) {
            item {
                SectionCard {
                    EmptyState(
                        icon = Icons.Outlined.Restaurant,
                        title = "Nothing logged yet",
                        message = "Search 2,500+ foods, scan a label, or create your own dish to fill this day.",
                        actionLabel = "Add food",
                        onAction = { onAddFood(date, MealType.suggestedForHour(java.time.LocalTime.now().hour)) },
                    )
                }
            }
        }
    }

    editing?.let { entry ->
        EntryEditDialog(
            entry = entry,
            onDismiss = { editing = null },
            onSave = { grams, meal ->
                scope.launch {
                    val per100 = if (entry.quantityGrams > 0) entry.nutrition.scaled(100.0 / entry.quantityGrams) else entry.nutrition
                    val perServing = entry.servingCount.takeIf { it > 0 }?.let { entry.quantityGrams / it } ?: 100.0
                    val servings = grams / perServing
                    vm.container.diaryRepository.updatePortion(entry.id, grams, meal, entry.servingLabel, servings)
                    // keep entry snapshot consistent if the user edited a scanned food's amount
                    editing = null
                }
            },
            onDelete = {
                scope.launch {
                    vm.container.diaryRepository.deleteEntry(entry.id)
                    editing = null
                }
            },
        )
    }
}

@Composable
private fun MealHeader(meal: MealType, entries: List<DiaryEntry>, onAddFood: () -> Unit) {
    val kcal = entries.filter { it.meal == meal }.sumOf { it.caloriesKcal }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(mealEmoji(meal), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(8.dp))
        Text(meal.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text(Format.kcal(kcal), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onAddFood) { Text("+ Add") }
    }
}

@Composable
private fun EntryRow(entry: DiaryEntry, onEdit: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onEdit)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.foodName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val servingText = buildString {
                if (!entry.brand.isNullOrBlank()) append(entry.brand).append(" · ")
                append(Format.grams(entry.quantityGrams)).append(" ").append(if (entry.basis == "per_100ml") "ml" else "g")
                if (entry.servingCount > 0.01 && entry.servingCount != 1.0) {
                    append(" · ").append(Format.grams(entry.servingCount)).append(" × ").append(entry.servingLabel)
                }
            }
            Text(servingText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "P ${Format.grams(entry.proteinG)} g · C ${Format.grams(entry.carbsG)} g · F ${Format.grams(entry.fatG)} g",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("${entry.caloriesKcal.roundToInt()}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("kcal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, ok: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun EntryEditDialog(
    entry: DiaryEntry,
    onDismiss: () -> Unit,
    onSave: (grams: Double, meal: MealType) -> Unit,
    onDelete: () -> Unit,
) {
    var gramsText by remember(entry.id) {
        mutableStateOf(if (entry.quantityGrams % 1.0 == 0.0) entry.quantityGrams.toInt().toString() else Format.oneDecimal(entry.quantityGrams))
    }
    var meal by remember(entry.id) { mutableStateOf(entry.meal) }
    val per100Factor = 100.0 / entry.quantityGrams.coerceAtLeast(1.0)
    val grams = gramsText.toDoubleOrNull()
    val kcal = grams?.let { entry.caloriesKcal * it / entry.quantityGrams } ?: 0.0
    val unit = if (entry.basis == "per_100ml") "ml" else "g"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.foodName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!entry.brand.isNullOrBlank()) {
                    Text(entry.brand, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NumberField(
                    value = gramsText,
                    onValueChange = { gramsText = it },
                    label = "Amount ($unit)",
                    suffix = unit,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (entry.servingCount > 0 && entry.quantityGrams > 0) {
                    val servingG = entry.quantityGrams / entry.servingCount
                    Text(
                        "1 ${entry.servingLabel} ≈ ${Format.grams(servingG)} $unit",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Meal", style = MaterialTheme.typography.labelLarge)
                ChipGroup(
                    options = MealType.entries.toList(),
                    selected = meal,
                    onSelect = { meal = it },
                    label = { it.label },
                )
                Text(
                    if (grams != null) "≈ ${kcal.roundToInt()} kcal · P ${Format.grams(entry.proteinG * (grams / entry.quantityGrams))} g · C ${Format.grams(entry.carbsG * (grams / entry.quantityGrams))} g · F ${Format.grams(entry.fatG * (grams / entry.quantityGrams))} g"
                    else "Enter an amount to see calories",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { grams?.let { onSave(it, meal) } },
                enabled = grams != null && grams in 0.1..100_000.0,
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
