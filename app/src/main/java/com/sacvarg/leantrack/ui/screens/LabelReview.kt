package com.sacvarg.leantrack.ui.screens

import android.content.pm.ApplicationInfo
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.scanner.ConsumptionCalculator
import com.sacvarg.leantrack.scanner.ConsumptionInput
import com.sacvarg.leantrack.scanner.LabelBasis
import com.sacvarg.leantrack.scanner.LabelScanDiagnostics
import com.sacvarg.leantrack.scanner.ParsedLabel
import com.sacvarg.leantrack.scanner.ValidationSeverity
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
    fullImage: android.graphics.Bitmap?,
    diagnostics: LabelScanDiagnostics?,
    vm: AppViewModel,
    onSaved: () -> Unit,
    onRescanLabel: () -> Unit,
    onRetryScan: () -> Unit,
    onRecrop: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val isDebuggable = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    val prefill = parsed.nutritionPer100 ?: parsed.nutritionAsDetected
    val detected = parsed.detectedNutrients
    val toPer100Scale = if (parsed.nutritionPer100 != null) {
        when (parsed.detectedBasis) {
            LabelBasis.PER_SERVING -> parsed.servingGrams?.takeIf { it > 0 }?.let { 100.0 / it } ?: 1.0
            LabelBasis.PER_PACK -> parsed.netQuantity?.takeIf { it > 0 }?.let { 100.0 / it } ?: 1.0
            else -> 1.0
        }
    } else 1.0
    val addedSugarPrefill = (detected?.addedSugarG ?: parsed.addedSugarG)?.times(toPer100Scale)
    val transFatPrefill = (detected?.transFatG ?: parsed.transFatG)?.times(toPer100Scale)
    val packagePrefill = parsed.netQuantity
        ?: parsed.servingGrams?.let { s -> parsed.servingsPerPack?.let { s * it } }
    var name by rememberSaveable(parsed, ocrText) { mutableStateOf(parsed.suggestedName.orEmpty().ifBlank { "" }) }
    var brand by rememberSaveable(parsed, ocrText) { mutableStateOf("") }
    var basis by rememberSaveable(parsed, ocrText) { mutableStateOf(if (parsed.isLiquid) "per_100ml" else "per_100g") }
    var kcal by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.caloriesKcal)) }
    var protein by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.proteinG)) }
    var carbs by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.carbsG)) }
    var fat by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.fatG)) }
    var satFat by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.saturatedFatG)) }
    var transFat by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(transFatPrefill)) }
    var fiber by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.fiberG)) }
    var sugar by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.sugarG)) }
    var addedSugar by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(addedSugarPrefill)) }
    var sodium by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(prefill.sodiumMg)) }
    var servingGrams by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(parsed.servingGrams)) }
    var servingLabel by rememberSaveable(parsed, ocrText) { mutableStateOf("1 serving") }
    var netQuantity by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(packagePrefill)) }
    var modeName by rememberSaveable(parsed, ocrText) { mutableStateOf(ConsumptionMode.AMOUNT.name) }
    var amountText by rememberSaveable(parsed, ocrText) { mutableStateOf(fmtNum(parsed.servingGrams ?: 100.0)) }
    var servingsText by rememberSaveable(parsed, ocrText) { mutableStateOf("1") }
    var percentText by rememberSaveable(parsed, ocrText) { mutableStateOf("100") }
    var mealName by rememberSaveable { mutableStateOf(MealType.suggestedForHour(java.time.LocalTime.now().hour).name) }
    var showRaw by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showImage by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editedFields by remember(parsed, ocrText) { mutableStateOf(setOf<String>()) }
    var userConfirmed by rememberSaveable(parsed, ocrText) { mutableStateOf(false) }

    val activeUncertain = parsed.uncertainFields - editedFields
    val needsExplicitConfirmation = activeUncertain.isNotEmpty() ||
        parsed.confidence == "low" ||
        parsed.nutritionPer100 == null ||
        parsed.validationIssues.any { it.severity != ValidationSeverity.INFO }
    fun markEdited(key: String) {
        if (key !in editedFields) editedFields = editedFields + key
    }
    fun uncertainNote(key: String, value: String): String? = when {
        activeUncertain.contains(key) -> "Low confidence or suspicious — check against the label photo"
        value.isBlank() -> "Not found on the label — add if printed"
        else -> null
    }
    fun uncertainError(key: String): Boolean = activeUncertain.contains(key)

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
                        contentDescription = "Cropped nutrition label — tap to view full photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showImage = true },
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
                if (fullImage != null || thumbnail != null) {
                    TextButton(onClick = { showImage = true }) { Text("Photo") }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onRetryScan) { Text("Retry OCR") }
                TextButton(onClick = onRecrop) { Text("Crop / improve") }
                TextButton(onClick = onRescanLabel) { Text("Rescan") }
            }
        }

        if (showImage) {
            val full = fullImage ?: thumbnail
            Dialog(onDismissRequest = { showImage = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text("Label photo", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Original on-device photo — compare it with the recognised values below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (full != null) {
                        Image(
                            bitmap = full.asImageBitmap(),
                            contentDescription = "Full nutrition label photo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(10.dp)),
                        )
                    } else {
                        Text("No photo is available for this scan.")
                    }
                    TextButton(onClick = { showImage = false }, modifier = Modifier.align(Alignment.End)) { Text("Close") }
                }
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
        if (needsExplicitConfirmation) {
            SectionCard(contentPadding = 14.dp) {
                Text("Confirm before saving", style = MaterialTheme.typography.titleSmall)
                Text(
                    "This scan has missing, low-confidence or suspicious values. Check the highlighted fields against the label photo or edit them; LeanTrack will not treat them as verified until you confirm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = userConfirmed, onCheckedChange = { userConfirmed = it })
                    Text(
                        "I checked the nutrition values against the label",
                        style = MaterialTheme.typography.bodySmall,
                    )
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

        SectionCard(title = "Nutrition per 100 $unit", subtitle = "Pre-filled from OCR — verify highlighted values against the pack", contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(
                    value = kcal,
                    onValueChange = { kcal = it; markEdited("energy") },
                    label = "Energy *",
                    suffix = "kcal",
                    isError = (showErrors && kcalError != null) || uncertainError("energy"),
                    supportingText = when {
                        showErrors && kcalError != null -> kcalError
                        activeUncertain.contains("energy") -> uncertainNote("energy", kcal)
                        kcal.isBlank() -> uncertainNote("energy", kcal)
                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        protein, { protein = it; markEdited("protein") }, "Protein", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("protein"), supportingText = uncertainNote("protein", protein),
                    )
                    NumberField(
                        carbs, { carbs = it; markEdited("carbs") }, "Carbs", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("carbs"), supportingText = uncertainNote("carbs", carbs),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        fat, { fat = it; markEdited("fat") }, "Total fat", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("fat"), supportingText = uncertainNote("fat", fat),
                    )
                    NumberField(
                        satFat, { satFat = it; markEdited("saturated_fat") }, "Saturated fat", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("saturated_fat"), supportingText = uncertainNote("saturated_fat", satFat),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        transFat, { transFat = it; markEdited("trans_fat") }, "Trans fat", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("trans_fat"), supportingText = uncertainNote("trans_fat", transFat),
                    )
                    NumberField(
                        fiber, { fiber = it; markEdited("fiber") }, "Fibre", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("fiber"), supportingText = uncertainNote("fiber", fiber),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(
                        sugar, { sugar = it; markEdited("sugar") }, "Total sugars", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("sugar"), supportingText = uncertainNote("sugar", sugar),
                    )
                    NumberField(
                        addedSugar, { addedSugar = it; markEdited("added_sugar") }, "Added sugars", Modifier.weight(1f),
                        suffix = "g", isError = uncertainError("added_sugar"), supportingText = uncertainNote("added_sugar", addedSugar),
                    )
                }
                NumberField(
                    sodium, { sodium = it; markEdited("sodium") }, "Sodium", Modifier.fillMaxWidth(),
                    suffix = "mg", isError = uncertainError("sodium"), supportingText = uncertainNote("sodium", sodium),
                )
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
                        { servingGrams = it; markEdited("serving_size") },
                        "Serving size",
                        Modifier.weight(1f),
                        suffix = unit,
                        supportingText = when {
                            servingG == null && servingGrams.isNotBlank() -> "Invalid number"
                            activeUncertain.contains("serving_size") -> "Check serving size against the label"
                            servingGrams.isBlank() -> "Not found on the label"
                            else -> null
                        },
                        isError = (servingGrams.isNotBlank() && servingG == null) || activeUncertain.contains("serving_size"),
                    )
                    NumberField(
                        netQuantity,
                        { netQuantity = it; markEdited("package_weight") },
                        "Package / net weight",
                        Modifier.weight(1f),
                        suffix = unit,
                        supportingText = when {
                            activeUncertain.contains("package_weight") -> "Check package weight"
                            netG == null && netQuantity.isNotBlank() -> "Invalid number"
                            netQuantity.isBlank() -> "Not found on the label"
                            else -> null
                        },
                        isError = activeUncertain.contains("package_weight") || (netQuantity.isNotBlank() && netG == null),
                    )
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
                if (needsExplicitConfirmation && !userConfirmed) {
                    error = "Please confirm that you checked the highlighted values against the label."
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
                        val verifiedByUser = !needsExplicitConfirmation || userConfirmed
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
                            confidence = if (parsed.nutritionPer100 != null && parsed.confidence == "high" && activeUncertain.isEmpty()) "medium" else "low",
                            verifiedDate = LocalDate.now().toString(),
                            verificationStatus = if (verifiedByUser) "user_verified_label" else null,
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

        if (isDebuggable && diagnostics != null) {
            TextButton(onClick = { showDiagnostics = !showDiagnostics }, modifier = Modifier.fillMaxWidth()) {
                Icon(if (showDiagnostics) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (showDiagnostics) "Hide development diagnostics" else "Show development diagnostics (debug only)")
            }
            if (showDiagnostics) {
                SectionCard(contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Scanner diagnostics", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Image ${diagnostics.imageWidth}×${diagnostics.imageHeight} · selected variant: ${diagnostics.selectedVariant}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Basis: ${diagnostics.detectedBasis.name} · energy from kJ: ${diagnostics.energyFromKj} · sodium from salt: ${diagnostics.sodiumFromSalt}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Serving: ${diagnostics.servingGrams ?: "—"} ${unit} · servings/pack: ${diagnostics.servingsPerPack ?: "—"} · net: ${diagnostics.netQuantity ?: "—"} ${unit}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Keywords: ${diagnostics.detectedKeywords.joinToString(", ").ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        diagnostics.parsedValues.forEach { v ->
                            Text(
                                "${v.field}: ${v.normalizedValue ?: "—"} ${v.unit} (raw ${v.rawText ?: "—"}${if (v.uncertain) ", uncertain" else ""}${v.note?.let { ", $it" } ?: ""})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        diagnostics.variants.forEach { variant ->
                            Text(
                                "Pass ${variant.variant}: ${variant.imageWidth}×${variant.imageHeight}, ${variant.ocrBlockCount} blocks, ${variant.ocrLineCount} lines, ${variant.parsedFields} fields, ${variant.confidence} confidence, basis ${variant.detectedBasis.name}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Text(
                                "  OCR: ${variant.ocrText.replace('\n', ' ').take(400).ifBlank { "—" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            variant.warnings.forEach { warning ->
                                Text("  ! $warning", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (diagnostics.rawValues.isNotEmpty()) {
                            Text("Raw printed values", style = MaterialTheme.typography.labelLarge)
                            diagnostics.rawValues.forEach { raw ->
                                Text(
                                    "${raw.field} [${raw.basis.name}]: \"${raw.rawText}\" → ${raw.normalizedValue} ${raw.normalizedUnit}${if (raw.uncertain) " ⚠" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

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
