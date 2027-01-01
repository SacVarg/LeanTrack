package com.sacvarg.leantrack.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.scanner.ConsumptionCalculator
import com.sacvarg.leantrack.scanner.ConsumptionInput
import com.sacvarg.leantrack.scanner.LabelBasis
import com.sacvarg.leantrack.scanner.ParsedLabel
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

private enum class ConsumptionMode(val label: String) { AMOUNT("Grams / ml"), SERVINGS("Servings"), PERCENT("Share of pack") }

@Composable
fun LabelReview(
    parsed: ParsedLabel,
    ocrText: String,
    thumbnail: android.graphics.Bitmap?,
    vm: AppViewModel,
    onSaved: () -> Unit,
    onRescanLabel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val prefill = parsed.nutritionPer100 ?: parsed.nutritionAsDetected
    var name by rememberSaveable(parsed, ocrText) { mutableStateOf(parsed.suggestedName.orEmpty().ifBlank { "" }) }
    var brand by rememberSaveable(parsed, ocrText) { mutableStateOf("") }
    var basis by rememberSaveable(parsed, ocrText) { mutableStateOf(if (parsed.isLiquid) "per_100ml" else "per_100g") }
    var kcal by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.caloriesKcal)) }
    var protein by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.proteinG)) }
    var carbs by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.carbsG)) }
    var fat by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.fatG)) }
    var satFat by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.saturatedFatG)) }
    var fiber by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.fiberG)) }
    var sugar by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.sugarG)) }
    var sodium by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.sodiumMg)) }
    var servingGrams by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(parsed.servingGrams)) }
    var servingLabel by rememberSaveable(parsed, ocrText) { mutableStateOf("1 serving") }
    var netQuantity by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(parsed.netQuantity)) }
    var modeName by rememberSaveable(parsed, ocrText) { mutableStateOf(ConsumptionMode.AMOUNT.name) }
    var amountText by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(parsed.servingGrams ?: 100.0)) }
    var servingsText by rememberSaveable(parsed, ocrText) { mutableStateOf("1") }
    var percentText by rememberSaveable(parsed, ocrText) { mutableStateOf("100") }
    var mealName by rememberSaveable { mutableStateOf(MealType.suggestedForHour(java.time.LocalTime.now().hour).name) }
    var showRaw by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val unit = if (basis == "per_100ml") "ml" else "g"
    val nutritionPer100 = Nutrition(
        caloriesKcal = kcal.toDoubleOrNull() ?: 0.0,
        proteinG = protein.toDoubleOrNull() ?: 0.0,
        carbsG = carbs.toDoubleOrNull() ?: 0.0,
        fatG = fat.toDoubleOrNull() ?: 0.0,
        saturatedFatG = satFat.toDoubleOrNull(),
        fiberG = fiber.toDoubleOrNull(),
        sugarG = sugar.toDoubleOrNull(),
        sodiumMg = sodium.toDoubleOrNull(),
    )
    val kcalError = when {
        kcal.isBlank() -> "Calories are required"
        nutritionPer100.caloriesKcal !in 0.0..900.0 -> "Enter 0–900 kcal per 100 $unit"
        else -> null
    }
    val macroError = when {
        protein.isNotBlank() && nutritionPer100.proteinG !in 0.0..100.5 -> "Protein must be 0–100 g"
        carbs.isNotBlank() && nutritionPer100.carbsG !in 0.0..100.5 -> "Carbs must be 0–100 g"
        fat.isNotBlank() && nutritionPer100.fatG !in 0.0..100.5 -> "Fat must be 0–100 g"
        else -> null
    }
    val canSave = name.isNotBlank() && kcalError == null && macroError == null

    val servingG = servingGrams.toDoubleOrNull()
    val netG = netQuantity.toDoubleOrNull()
    val mode = ConsumptionMode.valueOf(modeName)
    val input: ConsumptionInput? = when (mode) {
        ConsumptionMode.AMOUNT -> amountText.toDoubleOrNull()?.let { ConsumptionInput.Grams(it) }
        ConsumptionMode.SERVINGS -> {
            val c = servingsText.toDoubleOrNull()
            if (c != null && servingG != null && servingG > 0) ConsumptionInput.Servings(c, servingG) else null
        }
        ConsumptionMode.PERCENT -> {
            val p = percentText.toDoubleOrNull()
            if (p != null && netG != null && netG > 0) ConsumptionInput.PercentOfPack(p, netG) else null
        }
    }
    val consumption = input?.let { ConsumptionCalculator.compute(nutritionPer100, basis, it, servingG) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(contentPadding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                thumbnail?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Cropped nutrition label",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Label scanned", style = MaterialTheme.typography.titleMedium)
                    val basisText = when (parsed.detectedBasis) {
                        LabelBasis.PER_100G -> "Values detected per 100 g"
                        LabelBasis.PER_100ML -> "Values detected per 100 ml"
                        LabelBasis.PER_SERVING -> "Values detected per serving"
                        LabelBasis.PER_PACK -> "Values detected per pack"
                        LabelBasis.UNKNOWN -> "Basis not stated on label"
                    }
                    Text(basisText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${parsed.fieldsFound} nutrient field${if (parsed.fieldsFound == 1) "" else "s"} read · ${parsed.confidence} confidence",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                TextButton(onClick = onRescanLabel) { Text("Rescan") }
            }
        }

        if (parsed.nutritionPer100 == null) {
            InfoBanner(
                text = "LeanTrack could not convert this label to per 100 $unit (the serving size or net quantity was missing). The numbers below are as printed — please check against the label and adjust before saving.",
                icon = Icons.Outlined.Info,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
        if (parsed.warnings.isNotEmpty()) {
            SectionCard(contentPadding = 14.dp) {
                Text("Check these details", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                parsed.warnings.forEach { w ->
                    Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        SectionCard(title = "Product", contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInputField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Product name *",
                    modifier = Modifier.fillMaxWidth(),
                    isError = showErrors && name.isBlank(),
                    supportingText = if (showErrors && name.isBlank()) "Give this food a name" else null,
                )
                TextInputField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = "Brand (optional)",
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip("Per 100 g", basis == "per_100g", { basis = "per_100g" }, Modifier.weight(1f))
                    SelectChip("Per 100 ml", basis == "per_100ml", { basis = "per_100ml" }, Modifier.weight(1f))
                }
            }
        }

        SectionCard(title = "Nutrition per 100 $unit", subtitle = "Pre-filled from OCR — verify each value against the pack", contentPadding = 14.dp) {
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
                    NumberField(protein, { protein = it }, "Protein", Modifier.weight(1f), suffix = "g")
                    NumberField(carbs, { carbs = it }, "Carbs", Modifier.weight(1f), suffix = "g")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(fat, { fat = it }, "Fat", Modifier.weight(1f), suffix = "g")
                    NumberField(satFat, { satFat = it }, "Saturated fat", Modifier.weight(1f), suffix = "g")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(fiber, { fiber = it }, "Fibre", Modifier.weight(1f), suffix = "g")
                    NumberField(sugar, { sugar = it }, "Sugar", Modifier.weight(1f), suffix = "g")
                }
                NumberField(sodium, { sodium = it }, "Sodium", Modifier.fillMaxWidth(), suffix = "mg")
                if (showErrors && macroError != null) {
                    Text(macroError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        SectionCard(title = "Serving & pack", contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        servingGrams,
                        { servingGrams = it },
                        "Serving size",
                        Modifier.weight(1f),
                        suffix = unit,
                        supportingText = if (servingG == null && servingGrams.isNotBlank()) "Invalid number" else null,
                        isError = servingGrams.isNotBlank() && servingG == null,
                    )
                    NumberField(netQuantity, { netQuantity = it }, "Net quantity", Modifier.weight(1f), suffix = unit)
                }
                TextInputField(servingLabel, { servingLabel = it }, "Serving name (e.g. 1 pack, 1 bowl)", Modifier.fillMaxWidth())
            }
        }

        SectionCard(title = "How much will you eat?", subtitle = "Calculate the nutrition for your portion", contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConsumptionMode.entries.forEach { m ->
                        val enabled = when (m) {
                            ConsumptionMode.AMOUNT -> true
                            ConsumptionMode.SERVINGS -> servingG != null && servingG > 0
                            ConsumptionMode.PERCENT -> netG != null && netG > 0
                        }
                        SelectChip(m.label, mode == m, { modeName = m.name }, Modifier.weight(1f), enabled = enabled)
                    }
                }
                when (mode) {
                    ConsumptionMode.AMOUNT -> NumberField(amountText, { amountText = it }, "Amount eaten", Modifier.fillMaxWidth(), suffix = unit)
                    ConsumptionMode.SERVINGS -> NumberField(servingsText, { servingsText = it }, "Servings eaten", Modifier.fillMaxWidth(), suffix = "× ${Format.grams(servingG ?: 0.0)} $unit")
                    ConsumptionMode.PERCENT -> NumberField(percentText, { percentText = it }, "Share of pack eaten", Modifier.fillMaxWidth(), suffix = "% of ${Format.grams(netG ?: 0.0)} $unit")
                }
                val c = consumption
                if (c != null && c.valid) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${Format.grams(c.grams)} $unit eaten" + (c.servings?.takeIf { it > 0.01 }?.let { " · ${Format.grams(it)} serving${if (it >= 1.995) "s" else ""}" } ?: ""),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    "P ${Format.grams(c.nutrition.proteinG)} g · C ${Format.grams(c.nutrition.carbsG)} g · F ${Format.grams(c.nutrition.fatG)} g" +
                                        (c.nutrition.fiberG?.let { " · Fibre ${Format.grams(it)} g" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                            Text(
                                "${c.nutrition.caloriesKcal.roundToInt()} kcal",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else {
                    Text(
                        when (mode) {
                            ConsumptionMode.SERVINGS -> "Enter a serving size above to use servings."
                            ConsumptionMode.PERCENT -> "Enter the net quantity above to use share of pack."
                            ConsumptionMode.AMOUNT -> "Enter an amount greater than zero."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Meal", style = MaterialTheme.typography.labelLarge)
                ChipGroup(
                    options = MealType.entries.toList(),
                    selected = MealType.valueOf(mealName),
                    onSelect = { mealName = it.name },
                    label = { it.label },
                )
            }
        }

        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

        PrimaryButton(
            text = if (consumption?.valid == true) "Save & log · ${consumption.nutrition.caloriesKcal.roundToInt()} kcal" else "Save & log to diary",
            onClick = {
                showErrors = true
                val c = consumption
                if (!canSave) {
                    error = "Please fix the highlighted fields before saving."
                    return@PrimaryButton
                }
                if (c == null || !c.valid) {
                    error = c?.error ?: "Choose an amount to log."
                    return@PrimaryButton
                }
                error = null
                saving = true
                scope.launch {
                    try {
                        val zeroId = "custom:scan:${System.currentTimeMillis()}"
                        val servings = buildList {
                            add(ServingSize(servingLabel.trim().ifBlank { "1 serving" }, servingG ?: 100.0))
                            add(ServingSize("100 $unit", 100.0))
                        }.distinctBy { it.grams }
                        val food = Food(
                            id = zeroId,
                            name = name.trim(),
                            aliases = emptyList(),
                            category = FoodCategory.PACKAGED_FOODS.key,
                            cuisine = "packaged",
                            region = null,
                            nutritionBasis = basis,
                            nutrition = nutritionPer100,
                            servingSizes = servings,
                            source = "Nutrition label scan (on-device OCR, user verified)",
                            sourceId = "label-scan",
                            sourceUrl = "",
                            confidence = if (parsed.nutritionPer100 != null && parsed.confidence == "high") "medium" else "low",
                            verifiedDate = LocalDate.now().toString(),
                            verificationStatus = "user_verified_label",
                            isPackaged = true,
                            brand = brand.trim().takeIf { it.isNotEmpty() },
                            origin = FoodOrigin.CUSTOM,
                            method = "Parsed from nutrition label OCR; user reviewed before saving",
                        )
                        val saved = vm.container.foodRepository.saveCustomFood(food)
                        vm.container.diaryRepository.addFood(
                            food = saved,
                            quantityGrams = c.grams,
                            meal = MealType.valueOf(mealName),
                            dateEpochDay = LocalDate.now().toEpochDay(),
                            servingLabel = servingLabel.trim().ifBlank { "serving" },
                            servingCount = c.servings ?: 0.0,
                        )
                        saving = false
                        onSaved()
                    } catch (e: Exception) {
                        saving = false
                        error = e.message ?: "Could not save the scanned food"
                    }
                }
            },
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        )

        TextButton(onClick = { showRaw = !showRaw }, modifier = Modifier.fillMaxWidth()) {
            Icon(if (showRaw) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(if (showRaw) "Hide recognised text" else "Show recognised text")
        }
        if (showRaw) {
            SectionCard(contentPadding = 14.dp) {
                Text(
                    ocrText.ifBlank { "No text was recognised." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private fun fmtNum(value: Double?): String {
    if (value == null || value.isNaN()) return ""
    if (kotlin.math.abs(value - value.roundToInt()) < 0.005) return value.roundToInt().toString()
    return String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}
