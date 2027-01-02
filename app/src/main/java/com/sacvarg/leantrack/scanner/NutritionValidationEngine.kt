package com.sacvarg.leantrack.scanner

import kotlin.math.abs
import kotlin.math.max

enum class ValidationSeverity { INFO, WARNING, ERROR }

/** A single validation finding. [field] uses the same keys as [ParsedLabel.uncertainFields]. */
data class ValidationIssue(
    val code: String,
    val message: String,
    val field: String? = null,
    val severity: ValidationSeverity = ValidationSeverity.WARNING,
) {
    val blocksVerification: Boolean get() = severity != ValidationSeverity.INFO
}

data class ValidationReport(
    val issues: List<ValidationIssue> = emptyList(),
) {
    val warnings: List<String> get() = issues.map { it.message }.distinct()
    val uncertainFields: Set<String> get() = issues.filter { it.blocksVerification }.mapNotNull { it.field }.toSet()
    val hasErrors: Boolean get() = issues.any { it.severity == ValidationSeverity.ERROR }
}

/**
 * Original printed value and unit next to its normalized value. This is kept so the review UI and
 * diagnostics can always show what the label actually said (e.g. kJ -> kcal, salt -> sodium).
 */
data class LabelRawValue(
    val field: String,
    val basis: LabelBasis,
    val rawText: String,
    val rawNumber: String?,
    val rawUnit: String?,
    val value: Double,
    val normalizedValue: Double,
    val normalizedUnit: String,
    val uncertain: Boolean = false,
    val note: String? = null,
)

data class ValidationInput(
    val selectedValues: NutrientValues,
    val per100Values: NutrientValues?,
    val perServingValues: NutrientValues? = null,
    val perPackValues: NutrientValues? = null,
    val basis: LabelBasis,
    val isLiquid: Boolean,
    val servingGrams: Double?,
    val servingsPerPack: Int?,
    val netQuantity: Double?,
    val dualColumns: Boolean,
    val energyFromKj: Boolean,
    val sodiumFromSalt: Boolean,
    val saltG: Double? = null,
    val rawValues: List<LabelRawValue> = emptyList(),
    val duplicateFields: Map<String, List<Double>> = emptyMap(),
    val parseIssues: List<ValidationIssue> = emptyList(),
    val headerServingGrams: Double? = null,
)

/**
 * Independent nutrition validation layer. It never edits or overwrites a declared manufacturer
 * value; it only reports suspicious/decimal/basis issues so the parser and review UI can ask the
 * user to confirm.
 */
object NutritionValidationEngine {
    const val MACRO_ENERGY_TOLERANCE = 0.35
    const val TRANS_FAT_SUSPICIOUS_G = 1.0

    fun validate(input: ValidationInput): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        issues += input.parseIssues

        val check = input.per100Values ?: input.selectedValues

        // Negative values and serving/pack metadata validity.
        fun nonNegative(field: String, label: String, value: Double?) {
            if (value != null && value < 0.0) {
                issues += ValidationIssue(
                    code = "negative_value",
                    field = field,
                    severity = ValidationSeverity.ERROR,
                    message = "$label is negative — check the label and correct it.",
                )
            }
        }
        nonNegative("energy", "Energy", check.caloriesKcal)
        nonNegative("protein", "Protein", check.proteinG)
        nonNegative("carbs", "Carbohydrate", check.carbsG)
        nonNegative("fat", "Fat", check.fatG)
        nonNegative("saturated_fat", "Saturated fat", check.saturatedFatG)
        nonNegative("trans_fat", "Trans fat", check.transFatG)
        nonNegative("fiber", "Fibre", check.fiberG)
        nonNegative("sugar", "Sugar", check.sugarG)
        nonNegative("added_sugar", "Added sugar", check.addedSugarG)
        nonNegative("sodium", "Sodium", check.sodiumMg)

        val serving = input.servingGrams
        if (serving != null && (!serving.isFinite() || serving <= 0.0)) {
            issues += ValidationIssue(
                code = "invalid_serving_size",
                field = "serving_size",
                severity = ValidationSeverity.ERROR,
                message = "Serving size must be greater than zero.",
            )
        }
        if (input.servingsPerPack != null && input.servingsPerPack <= 0) {
            issues += ValidationIssue(
                code = "invalid_servings_per_pack",
                field = "servings_per_pack",
                severity = ValidationSeverity.ERROR,
                message = "Servings per pack must be greater than zero.",
            )
        }
        val net = input.netQuantity
        if (net != null && (!net.isFinite() || net <= 0.0)) {
            issues += ValidationIssue(
                code = "invalid_package_weight",
                field = "package_weight",
                severity = ValidationSeverity.ERROR,
                message = "Net/package weight must be greater than zero.",
            )
        }
        if (serving != null && serving > 0.0 && net != null && net > 0.0 && serving > net + 0.01) {
            issues += ValidationIssue(
                code = "serving_larger_than_pack",
                field = "serving_size",
                message = "Serving size (${fmt(serving)}) is larger than the package weight (${fmt(net)}) — check both.",
            )
        }
        if (serving != null && serving > 0.0 && input.servingsPerPack != null && input.servingsPerPack > 0 && net != null && net > 0.0) {
            val expectedNet = serving * input.servingsPerPack
            val tolerance = max(2.0, expectedNet * 0.15)
            if (abs(expectedNet - net) > tolerance) {
                issues += ValidationIssue(
                    code = "serving_pack_inconsistent",
                    field = "servings_per_pack",
                    severity = ValidationSeverity.INFO,
                    message = "Serving size × servings per pack (${fmt(expectedNet)}) differs from the printed net quantity (${fmt(net)}).",
                )
            }
        }
        val headerServing = input.headerServingGrams
        if (headerServing != null && headerServing > 0.0 && serving != null && serving > 0.0) {
            val tolerance = max(0.5, max(headerServing, serving) * 0.08)
            if (abs(headerServing - serving) > tolerance) {
                issues += ValidationIssue(
                    code = "serving_header_mismatch",
                    field = "serving_size",
                    message = "Column header serving size (${fmt(headerServing)}) differs from serving size (${fmt(serving)}) — check which column you are using.",
                )
            }
        }

        // Range/plausibility checks on the normalized per-100 record (or selected basis).
        val maxAmount = if (input.basis == LabelBasis.PER_100G || input.basis == LabelBasis.PER_100ML || input.per100Values != null) 100.5 else 100_000.0
        fun range(field: String, label: String, value: Double?, maxValue: Double) {
            if (value == null || !value.isFinite()) return
            if (value < 0.0 || value > maxValue) {
                issues += ValidationIssue(
                    code = "value_out_of_range",
                    field = field,
                    message = "$label looks unusual (${fmt(value)}) — please check.",
                )
            }
        }
        range("energy", "Energy", check.caloriesKcal, 900.0)
        range("protein", "Protein", check.proteinG, maxAmount)
        range("carbs", "Carbohydrate", check.carbsG, maxAmount)
        range("fat", "Fat", check.fatG, maxAmount)
        range("saturated_fat", "Saturated fat", check.saturatedFatG, maxAmount)
        range("trans_fat", "Trans fat", check.transFatG, maxAmount)
        range("fiber", "Fibre", check.fiberG, maxAmount)
        range("sugar", "Sugar", check.sugarG, maxAmount)
        range("added_sugar", "Added sugar", check.addedSugarG, maxAmount)
        range("sodium", "Sodium", check.sodiumMg, if (input.per100Values != null || input.basis == LabelBasis.PER_100G || input.basis == LabelBasis.PER_100ML) 5_000.0 else 100_000.0)

        // Component relationships.
        val sat = check.saturatedFatG
        val trans = check.transFatG
        val fat = check.fatG
        if (sat != null && fat != null && sat > fat + 0.6) {
            issues += ValidationIssue(
                code = "sat_fat_gt_total",
                field = "saturated_fat",
                message = "Saturated fat is higher than total fat — check the values.",
            )
        }
        if (trans != null && fat != null && trans > fat + 0.6) {
            issues += ValidationIssue(
                code = "trans_fat_gt_total",
                field = "trans_fat",
                message = "Trans fat is higher than total fat — check the values.",
            )
        }
        if (sat != null && trans != null && fat != null && sat + trans > fat + max(1.0, fat * 0.1)) {
            issues += ValidationIssue(
                code = "sub_fats_gt_total",
                field = "saturated_fat",
                severity = ValidationSeverity.INFO,
                message = "Saturated + trans fat is higher than total fat — check which fat rows the label prints.",
            )
        }
        val sugar = check.sugarG
        val carbs = check.carbsG
        if (sugar != null && carbs != null && sugar > carbs + max(1.0, carbs * 0.05)) {
            issues += ValidationIssue(
                code = "sugar_gt_carbs",
                field = "sugar",
                message = "Sugar is higher than total carbohydrate — check the values.",
            )
        }
        val added = check.addedSugarG
        if (added != null && sugar != null && added > sugar + 0.6) {
            issues += ValidationIssue(
                code = "added_sugar_gt_total",
                field = "added_sugar",
                message = "Added sugar is higher than total sugar — check the values.",
            )
        }
        if (trans != null && trans >= TRANS_FAT_SUSPICIOUS_G) {
            issues += ValidationIssue(
                code = "trans_fat_suspicious",
                field = "trans_fat",
                message = "Trans fat (${fmt(trans)} g) is unusually high — check whether a decimal point was missed (for example 0.01 g vs 1 g).",
            )
        }

        // Macro-energy sanity check. Declared energy is never replaced here.
        val declared = check.caloriesKcal
        val macro = check.macroCaloriesKcal()
        if (declared != null && macro != null && declared >= 40.0 && macro > 0.0) {
            val deviation = abs(macro - declared) / declared
            if (deviation > MACRO_ENERGY_TOLERANCE) {
                issues += ValidationIssue(
                    code = "macro_energy_mismatch",
                    field = "energy",
                    message = "Printed energy (${fmt(declared)} kcal) differs from the macronutrient estimate (${fmt(macro)} kcal) — this can happen with fibre or sugar alcohols, but double-check the values.",
                )
            }
        }

        // Duplicate rows / conflicting values.
        input.duplicateFields.forEach { (field, values) ->
            if (values.distinctBy { (it * 1000.0).toLong() }.size > 1) {
                issues += ValidationIssue(
                    code = "duplicate_nutrient",
                    field = field,
                    message = "Duplicate ${fieldLabel(field)} entries with different values were found — LeanTrack kept the clearest row; confirm against the pack.",
                )
            } else if (values.size > 1) {
                issues += ValidationIssue(
                    code = "duplicate_nutrient",
                    field = field,
                    severity = ValidationSeverity.INFO,
                    message = "The label appears to repeat ${fieldLabel(field)}; the matching value was used.",
                )
            }
        }

        // Salt and sodium are separate concepts, but if both are printed they should roughly agree.
        val salt = input.saltG
        val sodium = check.sodiumMg
        if (salt != null && salt > 0.0 && sodium != null && sodium >= 0.0 && !input.sodiumFromSalt) {
            val expectedSodium = salt * 400.0
            val tolerance = max(50.0, expectedSodium * 0.25)
            if (abs(expectedSodium - sodium) > tolerance) {
                issues += ValidationIssue(
                    code = "salt_sodium_mismatch",
                    field = "sodium",
                    severity = ValidationSeverity.INFO,
                    message = "Printed sodium (${fmt(sodium)} mg) and salt (${fmt(salt)} g) do not closely match (salt × 400 ≈ ${fmt(expectedSodium)} mg) — both were preserved separately.",
                )
            }
        }

        // Per-serving column consistency against the per-100 column.
        val perServing = input.perServingValues
        val per100 = input.per100Values
        if (input.dualColumns && perServing != null && per100 != null && serving != null && serving > 0.0) {
            val factor = serving / 100.0
            val mismatches = mutableListOf<String>()
            fun compare(field: String, label: String, a: Double?, b: Double?) {
                if (a == null || b == null) return
                val expected = b * factor
                val tolerance = max(0.5, max(abs(expected), abs(a)) * 0.20)
                if (abs(a - expected) > tolerance) mismatches += label
            }
            compare("energy", "energy", perServing.caloriesKcal, per100.caloriesKcal)
            compare("protein", "protein", perServing.proteinG, per100.proteinG)
            compare("carbs", "carbohydrate", perServing.carbsG, per100.carbsG)
            compare("fat", "fat", perServing.fatG, per100.fatG)
            compare("saturated_fat", "saturated fat", perServing.saturatedFatG, per100.saturatedFatG)
            compare("trans_fat", "trans fat", perServing.transFatG, per100.transFatG)
            compare("fiber", "fibre", perServing.fiberG, per100.fiberG)
            compare("sugar", "sugar", perServing.sugarG, per100.sugarG)
            compare("added_sugar", "added sugar", perServing.addedSugarG, per100.addedSugarG)
            compare("sodium", "sodium", perServing.sodiumMg, per100.sodiumMg)
            if (mismatches.isNotEmpty()) {
                issues += ValidationIssue(
                    code = "column_basis_mismatch",
                    field = "serving_size",
                    message = "Per-serving and per-100 columns do not scale consistently for ${mismatches.joinToString(", ")} — verify the serving size/column mapping.",
                )
            }
        }

        // Raw OCR value issues (missing units, ambiguities, conversions).
        input.rawValues.filter { it.uncertain }.forEach { raw ->
            val field = fieldKeyForRaw(raw.field)
            issues += ValidationIssue(
                code = "raw_value_uncertain",
                field = field,
                message = "${fieldLabel(field)} value \"${raw.rawText}\" needs confirmation${raw.note?.let { ": $it" } ?: "."}",
            )
        }

        return ValidationReport(issues.distinctBy { it.code to it.field to it.message })
    }

    private fun fieldKeyForRaw(rawField: String): String = when (rawField) {
        "energy_kcal", "energy_kj" -> "energy"
        "total_fat" -> "fat"
        "sugar_total" -> "sugar"
        "added_sugar" -> "added_sugar"
        "saturated_fat" -> "saturated_fat"
        "trans_fat" -> "trans_fat"
        "fiber", "protein", "carbs", "sodium", "salt", "serving_size", "package_weight" -> rawField
        else -> rawField
    }

    private fun fieldLabel(field: String): String = when (field) {
        "energy" -> "energy"
        "protein" -> "protein"
        "carbs" -> "carbohydrate"
        "fat" -> "total fat"
        "saturated_fat" -> "saturated fat"
        "trans_fat" -> "trans fat"
        "fiber" -> "fibre"
        "sugar" -> "total sugar"
        "added_sugar" -> "added sugar"
        "sodium" -> "sodium"
        "salt" -> "salt"
        "serving_size" -> "serving size"
        "package_weight" -> "package/weight"
        else -> field
    }

    private fun fmt(value: Double): String =
        if (abs(value - value.toLong()) < 0.005) value.toLong().toString()
        else String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}
