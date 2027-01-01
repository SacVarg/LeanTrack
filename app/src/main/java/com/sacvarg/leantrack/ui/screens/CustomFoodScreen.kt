@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.ChipGroup
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.NumberField
import com.sacvarg.leantrack.ui.components.PrimaryButton
import com.sacvarg.leantrack.ui.components.SectionCard
import com.sacvarg.leantrack.ui.components.SelectChip
import com.sacvarg.leantrack.ui.components.TextInputField
import com.sacvarg.leantrack.ui.util.Format
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun CustomFoodScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onLogged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    var basis by rememberSaveable { mutableStateOf("per_100g") }
    var category by rememberSaveable { mutableStateOf(FoodCategory.CURRIES_DISHES.key) }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var satFat by rememberSaveable { mutableStateOf("") }
    var fiber by rememberSaveable { mutableStateOf("") }
    var sugar by rememberSaveable { mutableStateOf("") }
    var sodium by rememberSaveable { mutableStateOf("") }
    var servingLabel by rememberSaveable { mutableStateOf("1 serving") }
    var servingGrams by rememberSaveable { mutableStateOf("100") }
    var amountText by rememberSaveable { mutableStateOf("100") }
    var mealName by rememberSaveable { mutableStateOf(MealType.suggestedForHour(java.time.LocalTime.now().hour).name) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }

    val meal = MealType.valueOf(mealName)
    val unit = if (basis == "per_100ml") "ml" else "g"
    val kcalValue = kcal.toDoubleOrNull()
    val proteinValue = protein.toDoubleOrNull() ?: 0.0
    val carbsValue = carbs.toDoubleOrNull() ?: 0.0
    val fatValue = fat.toDoubleOrNull() ?: 0.0
    val satValue = satFat.toDoubleOrNull()
    val fiberValue = fiber.toDoubleOrNull()
    val sugarValue = sugar.toDoubleOrNull()
    val sodiumValue = sodium.toDoubleOrNull()
    val servingGValue = servingGrams.toDoubleOrNull()
    val amountValue = amountText.toDoubleOrNull()

    val nameError = if (name.isBlank()) "Give this food a name" else null
    val kcalError = when {
        kcal.isBlank() -> "Calories are required"
        kcalValue == null || kcalValue !in 0.0..900.0 -> "Enter 0–900 kcal per 100 $unit"
        else -> null
    }
    val macroError = when {
        proteinValue !in 0.0..100.5 || carbsValue !in 0.0..100.5 || fatValue !in 0.0..100.5 -> "Macros must be 0–100 g per 100 $unit"
        satValue != null && satValue !in 0.0..100.5 -> "Saturated fat must be 0–100 g"
        fiberValue != null && fiberValue !in 0.0..100.5 -> "Fibre must be 0–100 g"
        sugarValue != null && sugarValue !in 0.0..100.5 -> "Sugar must be 0–100 g"
        sodiumValue != null && sodiumValue !in 0.0..100_000.0 -> "Sodium must be 0–100000 mg"
        else -> null
    }
    val servingError = when {
        servingLabel.isBlank() -> "Add a serving name"
        servingGValue == null || servingGValue !in 1.0..5000.0 -> "Serving size must be 1–5000 $unit"
        else -> null
    }
    val amountError = if (amountValue == null || amountValue !in 0.1..100_000.0) "Enter an amount greater than zero" else null
    val canSave = nameError == null && kcalError == null && macroError == null && servingError == null

    val previewKcal = if (kcalValue != null && amountValue != null) kcalValue * amountValue / 100.0 else null

    fun buildFood(): Food {
        val nutrition = Nutrition(
            caloriesKcal = kcalValue ?: 0.0,
            proteinG = proteinValue,
            carbsG = carbsValue,
            fatG = fatValue,
            saturatedFatG = satValue,
            fiberG = fiberValue,
            sugarG = sugarValue,
            sodiumMg = sodiumValue,
        )
        return Food(
            id = "custom:${System.currentTimeMillis()}",
            name = name.trim(),
            aliases = emptyList(),
            category = category,
            cuisine = "custom",
            nutritionBasis = basis,
            nutrition = nutrition,
            servingSizes = listOf(
                ServingSize(servingLabel.trim(), servingGValue ?: 100.0),
                ServingSize("100 $unit", 100.0),
            ).distinctBy { it.grams },
            source = "User-entered custom food",
            sourceId = "custom",
            sourceUrl = "",
            confidence = "medium",
            verifiedDate = LocalDate.now().toString(),
            verificationStatus = "user_entered",
            isPackaged = category == FoodCategory.PACKAGED_FOODS.key,
            brand = brand.trim().takeIf { it.isNotEmpty() },
            origin = FoodOrigin.CUSTOM,
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Custom food") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            InfoBanner(
                text = "Enter values per 100 g or 100 ml as printed on the pack, or per 100 g of your home recipe. Custom foods stay on this device and are labelled “My food”.",
            )

            SectionCard(title = "What is it?") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextInputField(
                        value = name,
                        onValueChange = { name = it },
                        label = "Name *",
                        modifier = Modifier.fillMaxWidth(),
                        isError = showErrors && nameError != null,
                        supportingText = if (showErrors) nameError else null,
                    )
                    TextInputField(
                        value = brand,
                        onValueChange = { brand = it },
                        label = "Brand (optional)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Basis", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip("Per 100 g", basis == "per_100g", { basis = "per_100g"; servingGrams = if (servingGValue == null || servingGValue > 5000) "100" else servingGrams }, Modifier.weight(1f))
                        SelectChip("Per 100 ml (drinks)", basis == "per_100ml", { basis = "per_100ml" }, Modifier.weight(1f))
                    }
                    Text("Category", style = MaterialTheme.typography.labelLarge)
                    ChipGroup(
                        options = FoodCategory.entries.toList(),
                        selected = FoodCategory.fromKey(category),
                        onSelect = { category = it.key },
                        label = { "${it.emoji} ${it.label}" },
                    )
                }
            }

            SectionCard(title = "Nutrition per 100 $unit", subtitle = "Required: energy, protein, carbs, fat. Fill the rest when the label shows them.") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        value = kcal,
                        onValueChange = { kcal = it },
                        label = "Energy *",
                        suffix = "kcal",
                        isError = showErrors && kcalError != null,
                        supportingText = if (showErrors) kcalError else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(protein, { protein = it }, "Protein *", Modifier.weight(1f), suffix = "g")
                        NumberField(carbs, { carbs = it }, "Carbs *", Modifier.weight(1f), suffix = "g")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(fat, { fat = it }, "Fat *", Modifier.weight(1f), suffix = "g")
                        NumberField(satFat, { satFat = it }, "Saturated", Modifier.weight(1f), suffix = "g")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(fiber, { fiber = it }, "Fibre", Modifier.weight(1f), suffix = "g")
                        NumberField(sugar, { sugar = it }, "Sugar", Modifier.weight(1f), suffix = "g")
                    }
                    NumberField(sodium, { sodium = it }, "Sodium", Modifier.fillMaxWidth(), suffix = "mg")
                    if (showErrors && macroError != null) {
                        Text(macroError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (kcalValue != null && proteinValue == 0.0 && carbsValue == 0.0 && fatValue == 0.0) {
                        Text(
                            "Tip: if the label only gives energy, you can leave macros at 0 — but macros drive your protein goal, so filling them in is more useful.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            SectionCard(title = "Serving size") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextInputField(
                        value = servingLabel,
                        onValueChange = { servingLabel = it },
                        label = "Serving name (e.g. 1 bowl, 1 piece)",
                        modifier = Modifier.fillMaxWidth(),
                        isError = showErrors && servingError != null,
                        supportingText = if (showErrors) servingError else null,
                    )
                    NumberField(
                        value = servingGrams,
                        onValueChange = { servingGrams = it },
                        label = "One serving weighs",
                        suffix = unit,
                        modifier = Modifier.fillMaxWidth(),
                        isError = showErrors && servingError != null,
                    )
                }
            }

            SectionCard(title = "Add to today's diary", subtitle = "Save the food and log a portion right away") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            label = "Amount",
                            suffix = unit,
                            modifier = Modifier.weight(1f),
                            isError = showErrors && amountError != null,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                            Text(
                                previewKcal?.let { "${it.roundToInt()} kcal" } ?: "— kcal",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                previewKcal?.let { p ->
                                    val f = (amountValue ?: 0.0) / 100.0
                                    "P ${Format.grams(proteinValue * f)} · C ${Format.grams(carbsValue * f)} · F ${Format.grams(fatValue * f)} g"
                                } ?: "Enter an amount",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Text("Meal", style = MaterialTheme.typography.labelLarge)
                    ChipGroup(
                        options = MealType.entries.toList(),
                        selected = meal,
                        onSelect = { mealName = it.name },
                        label = { it.label },
                    )
                }
            }

            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            PrimaryButton(
                text = if (previewKcal != null) "Save & add to diary · ${previewKcal.roundToInt()} kcal" else "Save & add to diary",
                onClick = {
                    showErrors = true
                    if (!canSave || amountError != null || amountValue == null) {
                        error = "Please fix the highlighted fields before saving."
                        return@PrimaryButton
                    }
                    error = null
                    saving = true
                    scope.launch {
                        try {
                            val food = vm.container.foodRepository.saveCustomFood(buildFood())
                            vm.container.diaryRepository.addFood(
                                food = food,
                                quantityGrams = amountValue,
                                meal = meal,
                                dateEpochDay = LocalDate.now().toEpochDay(),
                                servingLabel = servingLabel.trim(),
                                servingCount = if ((servingGValue ?: 0.0) > 0) amountValue / servingGValue!! else 0.0,
                            )
                            saving = false
                            onLogged()
                        } catch (e: Exception) {
                            saving = false
                            error = e.message ?: "Could not save this food"
                        }
                    }
                },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "LeanTrack does not send custom foods anywhere. They are stored only in the app's local database.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}
