package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.ConfidenceBadge
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.Pill
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.SelectChip
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class PortionMode(val label: String) { SERVINGS("Servings"), AMOUNT("Grams / ml") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodDetailSheet(
    food: Food,
    dateEpochDay: Long,
    initialMeal: MealType,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
    onDeleted: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        FoodDetailContent(food, dateEpochDay, initialMeal, vm, onAdded = onAdded, onDeleted = onDeleted, onDismiss = onDismiss)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodDetailContent(
    food: Food,
    dateEpochDay: Long,
    initialMeal: MealType,
    vm: AppViewModel,
    onAdded: () -> Unit,
    onDeleted: (() -> Unit)? = null,
    onDismiss: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val servings = remember(food.id) {
        food.servingSizes.ifEmpty { listOf(ServingSize("100 ${food.basisUnit}", 100.0)) }
    }
    var modeName by rememberSaveable(food.id) { mutableStateOf(PortionMode.SERVINGS.name) }
    val mode = PortionMode.valueOf(modeName)
    var servingIndex by rememberSaveable(food.id) { mutableIntStateOf(0) }
    var countText by rememberSaveable(food.id) { mutableStateOf("1") }
    var amountText by rememberSaveable(food.id) { mutableStateOf(servings.firstOrNull()?.grams?.let { Format.grams(it) } ?: "100") }
    var mealName by rememberSaveable(food.id) { mutableStateOf(initialMeal.name) }
    val meal = MealType.valueOf(mealName)
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val selectedServing = servings.getOrElse(servingIndex) { servings.first() }
    val count = countText.toDoubleOrNull()
    val amount = amountText.toDoubleOrNull()
    val totalGrams: Double? = when (mode) {
        PortionMode.SERVINGS -> count?.let { it * selectedServing.grams }
        PortionMode.AMOUNT -> amount
    }
    val validAmount = totalGrams != null && totalGrams in 0.1..100_000.0
    val scaled = if (validAmount) food.nutrition.scaled(totalGrams!! / 100.0) else Nutrition.ZERO
    val servingLabel = when (mode) {
        PortionMode.SERVINGS -> selectedServing.label
        PortionMode.AMOUNT -> "Custom amount"
    }
    val servingCount = when (mode) {
        PortionMode.SERVINGS -> count ?: 0.0
        PortionMode.AMOUNT -> if (selectedServing.grams > 0) (amount ?: 0.0) / selectedServing.grams else 0.0
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp)
            .navigationBarsPadding()
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(food.name, style = MaterialTheme.typography.headlineSmall)
            val subtitle = buildList {
                if (!food.brand.isNullOrBlank()) add(food.brand!!)
                add(FoodCategory.fromKey(food.category).label)
                if (!food.cuisine.isBlank()) add(food.cuisine.replaceFirstChar { it.uppercase() })
                if (!food.region.isNullOrBlank()) add(food.region!!)
            }.joinToString(" · ")
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ConfidenceBadge(food.confidence)
            Pill(food.source)
            if (food.energyDerived) Pill("Energy calculated", container = MaterialTheme.colorScheme.tertiaryContainer, content = MaterialTheme.colorScheme.onTertiaryContainer)
            if (food.origin == FoodOrigin.CUSTOM) Pill("My food", container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer)
            if (food.origin == FoodOrigin.DISCOVERED) Pill("Online", container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
            if (food.isPackaged) Pill("Packaged")
            if (!food.barcode.isNullOrBlank()) Pill("Barcode ${food.barcode}")
        }
        if (food.aliases.isNotEmpty() || food.regionalNames.isNotEmpty()) {
            Text(
                "Also known as: " + (food.aliases + food.regionalNames).distinct().take(6).joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = "Amount", contentPadding = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PortionMode.entries.forEach { m ->
                    SelectChip(label = m.label, selected = mode == m, onClick = { modeName = m.name }, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            if (mode == PortionMode.SERVINGS) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    servings.forEachIndexed { index, serving ->
                        SelectChip(
                            label = "${serving.label} (${Format.grams(serving.grams)} ${food.basisUnit})",
                            selected = index == servingIndex,
                            onClick = { servingIndex = index },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepButton("-") { countText = adjustNumber(countText, -1.0, 0.25) }
                    StepButton("-0.5") { countText = adjustNumber(countText, -0.5, 0.25) }
                    NumberField(
                        value = countText,
                        onValueChange = { countText = it },
                        label = "Servings",
                        modifier = Modifier.weight(1f),
                    )
                    StepButton("+0.5") { countText = adjustNumber(countText, 0.5, 0.25) }
                    StepButton("+") { countText = adjustNumber(countText, 1.0, 0.25) }
                }
            } else {
                NumberField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = "Amount in ${if (food.isPer100Ml) "millilitres" else "grams"}",
                    suffix = food.basisUnit,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (servings.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Reference: ${servings.joinToString(" · ") { "${it.label} = ${Format.grams(it.grams)} ${food.basisUnit}" }.take(120)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (validAmount) "${Format.grams(totalGrams!!)} ${food.basisUnit} selected" else "Enter a valid amount",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (validAmount && servingCount > 0.01) {
                        Text(
                            "≈ ${Format.grams(servingCount)} × ${servings.firstOrNull()?.label ?: "serving"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }
                Text(
                    "${scaled.caloriesKcal.roundToInt()} kcal",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MiniMacro("Protein", scaled.proteinG, MacroProtein)
                MiniMacro("Carbs", scaled.carbsG, MacroCarbs)
                MiniMacro("Fat", scaled.fatG, MacroFat)
                MiniMacro("Fibre", scaled.fiberG ?: 0.0, MacroFiber)
            }
        }

        SectionCard(title = "Meal", contentPadding = 14.dp) {
            ChipGroup(
                options = MealType.entries.toList(),
                selected = meal,
                onSelect = { mealName = it.name },
                label = { it.label },
            )
        }

        SectionCard(title = "Nutrition", subtitle = "Per 100 ${food.basisUnit} and for your amount", contentPadding = 14.dp) {
            NutritionRow("Energy", "${Format.kcal(food.nutrition.caloriesKcal)}", "${scaled.caloriesKcal.roundToInt()} kcal", bold = true)
            NutritionRow("Protein", "${Format.grams(food.nutrition.proteinG)} g", "${Format.grams(scaled.proteinG)} g")
            NutritionRow("Carbohydrate", "${Format.grams(food.nutrition.carbsG)} g", "${Format.grams(scaled.carbsG)} g")
            NutritionRow("Fat", "${Format.grams(food.nutrition.fatG)} g", "${Format.grams(scaled.fatG)} g")
            food.nutrition.saturatedFatG?.let { NutritionRow("Saturated fat", "${Format.grams(it)} g", "${Format.grams(scaled.saturatedFatG ?: 0.0)} g") }
            food.nutrition.fiberG?.let { NutritionRow("Fibre", "${Format.grams(it)} g", "${Format.grams(scaled.fiberG ?: 0.0)} g") }
            food.nutrition.sugarG?.let { NutritionRow("Sugar", "${Format.grams(it)} g", "${Format.grams(scaled.sugarG ?: 0.0)} g") }
            food.nutrition.sodiumMg?.let { NutritionRow("Sodium", "${it.roundToInt()} mg", "${(scaled.sodiumMg ?: 0.0).roundToInt()} mg") }
        }

        SectionCard(title = "Data source", contentPadding = 14.dp) {
            Text(food.source, style = MaterialTheme.typography.bodyMedium)
            if (food.sourceId.isNotBlank()) {
                Text("Record ${food.sourceId}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (food.verifiedDate.isNotBlank()) {
                Text("Verified ${food.verifiedDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!food.method.isNullOrBlank()) {
                Text("Method: ${food.method}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (food.sourceUrl.isNotBlank()) {
                TextButton(
                    onClick = { runCatching { uriHandler.openUri(food.sourceUrl) } },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.width(16.dp).height(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("View source")
                }
            }
            if (food.origin == FoodOrigin.DISCOVERED) {
                Text(
                    "This record was fetched from an online provider. Crowd-sourced data can be incomplete — check the label when accuracy matters.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

        Button(
            onClick = {
                if (!validAmount || totalGrams == null) {
                    errorMessage = "Enter an amount greater than zero"
                    return@Button
                }
                saving = true
                scope.launch {
                    try {
                        vm.container.diaryRepository.addFood(
                            food = food,
                            quantityGrams = totalGrams,
                            meal = meal,
                            dateEpochDay = dateEpochDay,
                            servingLabel = servingLabel,
                            servingCount = servingCount,
                        )
                        saving = false
                        onAdded()
                    } catch (e: Exception) {
                        saving = false
                        errorMessage = e.message ?: "Could not add this food"
                    }
                }
            },
            enabled = validAmount && !saving,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(
                if (validAmount) "Add to ${meal.label.lowercase()} · ${scaled.caloriesKcal.roundToInt()} kcal" else "Add to diary",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        if (food.origin == FoodOrigin.CUSTOM) {
            TextButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(4.dp))
                Text("Delete this custom food", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete custom food?") },
            text = { Text("“${food.name}” will be removed from your foods. Diary entries already logged are kept.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            vm.container.foodRepository.deleteCustomFood(food.id)
                            if (onDeleted != null) onDeleted() else onDismiss()
                        }
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } },
        )
    }
}

private val MacroProtein = androidx.compose.ui.graphics.Color(0xFF2F7ED8)
private val MacroCarbs = androidx.compose.ui.graphics.Color(0xFFD98A1F)
private val MacroFat = androidx.compose.ui.graphics.Color(0xFF8E5BC9)
private val MacroFiber = androidx.compose.ui.graphics.Color(0xFF2E9E6B)

@Composable
private fun MiniMacro(label: String, value: Double, color: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${Format.grams(value)} g", style = MaterialTheme.typography.titleSmall, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NutritionRow(label: String, per100: String, amount: String, bold: Boolean = false) {
    Column {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                per100,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(88.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
            Text(
                amount,
                style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(88.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.height(44.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

private fun adjustNumber(current: String, delta: Double, step: Double): String {
    val base = current.toDoubleOrNull() ?: 1.0
    var next = base + delta
    if (next < step) next = step
    // Snap to quarter steps when stepping from a standard value.
    if (step == 0.25) next = kotlin.math.round(next * 4.0) / 4.0
    return if (next % 1.0 == 0.0) next.toInt().toString() else Format.oneDecimal(next).trimEnd('0').trimEnd('.')
}
