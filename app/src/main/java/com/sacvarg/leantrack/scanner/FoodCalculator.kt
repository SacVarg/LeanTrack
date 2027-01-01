package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.Nutrition
import kotlin.math.abs

/** Where the calorie figure came from, so the UI can mark estimates honestly. */
enum class EnergySource(val label: String) {
    DECLARED("Declared on label"),
    CONVERTED_FROM_KJ("Converted from kJ"),
    ESTIMATED_FROM_MACROS("Estimated from protein, carbs & fat"),
}

/**
 * Nullable nutrient values. Null means "not declared / unknown"; zero means a declared zero.
 * This is deliberately different from [Nutrition], whose numbers default to zero.
 */
data class NutrientValues(
    val caloriesKcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val saturatedFatG: Double? = null,
    val transFatG: Double? = null,
    val fiberG: Double? = null,
    val sugarG: Double? = null,
    val addedSugarG: Double? = null,
    val sodiumMg: Double? = null,
) {
    fun scaled(factor: Double): NutrientValues = NutrientValues(
        caloriesKcal = caloriesKcal?.times(factor),
        proteinG = proteinG?.times(factor),
        carbsG = carbsG?.times(factor),
        fatG = fatG?.times(factor),
        saturatedFatG = saturatedFatG?.times(factor),
        transFatG = transFatG?.times(factor),
        fiberG = fiberG?.times(factor),
        sugarG = sugarG?.times(factor),
        addedSugarG = addedSugarG?.times(factor),
        sodiumMg = sodiumMg?.times(factor),
    )

    fun hasAny(): Boolean = listOf(
        caloriesKcal, proteinG, carbsG, fatG, saturatedFatG, transFatG,
        fiberG, sugarG, addedSugarG, sodiumMg,
    ).any { it != null }

    /** Atwater estimate only when all three energy-yielding macros were declared. */
    fun macroCaloriesKcal(): Double? {
        val p = proteinG ?: return null
        val c = carbsG ?: return null
        val f = fatG ?: return null
        return 4.0 * p + 4.0 * c + 9.0 * f
    }

    /** Best available calorie figure for this record, preferring credible declared energy. */
    fun bestCaloriesKcal(): Double? {
        val declared = caloriesKcal
        val macro = macroCaloriesKcal()
        return when {
            declared != null && FoodCalculator.isDeclaredEnergyCredible(declared, proteinG, carbsG, fatG) -> declared
            macro != null -> macro
            else -> declared
        }
    }
}

/**
 * Canonical product facts used by the standalone Food Calorie Calculator.
 *
 * [per100] is the single normalized source for gram/ml calculations, and [perServing] /
 * [perPackage] are derived from it (or taken directly from the declared label when available).
 * Calculation paths never add per-serving and per-100 values together.
 */
data class CalorieProduct(
    val name: String = "",
    val brand: String? = null,
    /** "g" for solids, "ml" for liquids. */
    val basisUnit: String = "g",
    val per100: NutrientValues? = null,
    val perServing: NutrientValues? = null,
    val perPackage: NutrientValues? = null,
    val servingGrams: Double? = null,
    val servingsPerPackage: Double? = null,
    val packageGrams: Double? = null,
    val energySource: EnergySource = EnergySource.DECLARED,
    val confidence: String = "medium",
    val warnings: List<String> = emptyList(),
    val uncertainFields: Set<String> = emptySet(),
    val sourceLabel: String = "Manual entry",
    val isEstimate: Boolean = false,
    /** Original OCR text as a fallback reference for the label. */
    val originalLabelText: String? = null,
) {
    val unit: String get() = if (basisUnit == "ml") "ml" else "g"

    /** Package weight from net quantity, or serving size × servings per pack when unambiguous. */
    val resolvedPackageGrams: Double?
        get() = packageGrams?.takeIf { it > 0 }
            ?: (servingGrams?.takeIf { it > 0 }?.let { sg -> servingsPerPackage?.takeIf { it > 0 }?.let { sg * it } })

    /** Serving weight from the label, or package weight ÷ servings per pack when available. */
    val resolvedServingGrams: Double?
        get() = servingGrams?.takeIf { it > 0 }
            ?: resolvedPackageGrams?.let { pg -> servingsPerPackage?.takeIf { it > 0 }?.let { pg / it } }

    val resolvedServingsPerPackage: Double?
        get() = servingsPerPackage?.takeIf { it > 0 }
            ?: resolvedPackageGrams?.let { pg -> resolvedServingGrams?.takeIf { it > 0 }?.let { pg / it } }
}

/** Amount the user says they ate, independent of the label's nutrition basis. */
sealed interface ConsumptionAmount {
    data class Grams(val grams: Double) : ConsumptionAmount
    data class Servings(val count: Double) : ConsumptionAmount
    data class PackageFraction(val fraction: Double) : ConsumptionAmount
}

data class ConsumptionSummary(
    val valid: Boolean,
    val error: String? = null,
    val consumedGrams: Double? = null,
    val consumedServings: Double? = null,
    val consumed: NutrientValues? = null,
    val remainingGrams: Double? = null,
    val remainingCaloriesKcal: Double? = null,
    val remaining: NutrientValues? = null,
    val remainingFraction: Double? = null,
)

/**
 * Pure, reusable nutrition calculation engine shared by the scanner and the Food Calorie
 * Calculator screen.
 *
 * Core rules:
 * - 7,700 kcal/kg and Atwater 4/4/9 are only used for estimates and are marked as such.
 * - kJ is converted with 1 kcal = 4.184 kJ.
 * - Declared energy is preferred when credible; otherwise calories are estimated from macros.
 * - Missing values stay null (never silently zero); zero is preserved as zero.
 * - Calculations never mix per-serving and per-100 values in the same sum.
 */
object FoodCalculator {
    const val KJ_PER_KCAL = 4.184
    const val CREDIBLE_ENERGY_TOLERANCE = 0.40

    fun kcalFromKj(kj: Double): Double = kj / KJ_PER_KCAL

    fun caloriesFrom100g(kcalPer100G: Double, grams: Double): Double =
        kcalPer100G * grams / 100.0

    fun caloriesFromServing(kcalPerServing: Double, servings: Double): Double =
        kcalPerServing * servings

    fun caloriesFromPackage(kcalPer100G: Double, packageGrams: Double, fraction: Double = 1.0): Double =
        caloriesFrom100g(kcalPer100G, packageGrams * fraction)

    fun isDeclaredEnergyCredible(
        declaredKcal: Double,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?,
    ): Boolean {
        if (!declaredKcal.isFinite() || declaredKcal < 0.0 || declaredKcal > 900.0) return false
        val p = proteinG ?: return true
        val c = carbsG ?: return true
        val f = fatG ?: return true
        val macro = 4.0 * p + 4.0 * c + 9.0 * f
        if (declaredKcal < 40.0 || macro <= 0.0) return true
        return abs(macro - declaredKcal) / declaredKcal <= CREDIBLE_ENERGY_TOLERANCE
    }

    /** Builds canonical facts from a parsed label, preserving missing vs zero and kJ metadata. */
    fun fromParsedLabel(label: ParsedLabel, nameOverride: String? = null, brandOverride: String? = null): CalorieProduct {
        val warnings = label.warnings.toMutableList()
        val uncertain = label.uncertainFields.toMutableSet()
        val raw = label.detectedNutrients ?: NutrientValues(
            caloriesKcal = label.nutritionAsDetected.caloriesKcal.takeIf { label.fieldsFound > 0 },
            proteinG = label.nutritionAsDetected.proteinG.takeIf { label.fieldsFound > 0 },
            carbsG = label.nutritionAsDetected.carbsG.takeIf { label.fieldsFound > 0 },
            fatG = label.nutritionAsDetected.fatG.takeIf { label.fieldsFound > 0 },
            saturatedFatG = label.nutritionAsDetected.saturatedFatG,
            fiberG = label.nutritionAsDetected.fiberG,
            sugarG = label.nutritionAsDetected.sugarG,
            sodiumMg = label.nutritionAsDetected.sodiumMg,
        )
        val resolved = resolveEnergy(raw, if (label.energyFromKj) EnergySource.CONVERTED_FROM_KJ else EnergySource.DECLARED, warnings, uncertain)
        val serving = label.servingGrams?.takeIf { it > 0 }
        val servings = label.servingsPerPack?.takeIf { it > 0 }?.toDouble()
        val packageWeight = label.netQuantity?.takeIf { it > 0 }
            ?: (serving?.let { sg -> servings?.let { sg * it } })
        val unit = if (label.isLiquid) "ml" else "g"
        val basis = if (label.detectedBasis == LabelBasis.UNKNOWN) LabelBasis.PER_100G else label.detectedBasis

        var per100: NutrientValues? = null
        var perServing: NutrientValues? = null
        var perPackage: NutrientValues? = null
        when (basis) {
            LabelBasis.PER_100G, LabelBasis.PER_100ML -> per100 = resolved.values
            LabelBasis.PER_SERVING -> {
                perServing = resolved.values
                if (serving != null) per100 = resolved.values.scaled(100.0 / serving)
            }
            LabelBasis.PER_PACK -> {
                perPackage = resolved.values
                if (packageWeight != null) per100 = resolved.values.scaled(100.0 / packageWeight)
            }
            LabelBasis.UNKNOWN -> Unit
        }
        if (perServing == null && per100 != null && serving != null) {
            perServing = per100.scaled(serving / 100.0)
        }
        if (perPackage == null && per100 != null && packageWeight != null) {
            perPackage = per100.scaled(packageWeight / 100.0)
        }
        if (per100 == null && perServing != null && serving == null) {
            uncertain += "serving_size"
            warnings += "Enter the serving size (${unit}) to convert this per-serving label to per 100 ${unit}."
        }
        if (basis == LabelBasis.PER_PACK && packageWeight == null) {
            uncertain += "package_weight"
            warnings += "Enter the package weight (${unit}) to calculate calories for the whole pack."
        }
        if (label.dualColumns) {
            warnings += "Two nutrition columns were detected (per 100 ${unit} and per serving). LeanTrack used the ${if (label.detectedBasis == LabelBasis.PER_100G) "per 100 ${unit}" else "detected"} column — verify against the label."
        }
        return CalorieProduct(
            name = nameOverride?.trim().orEmpty().ifBlank { label.suggestedName.orEmpty().ifBlank { "Scanned product" } },
            brand = brandOverride?.trim()?.takeIf { it.isNotEmpty() },
            basisUnit = unit,
            per100 = per100,
            perServing = perServing,
            perPackage = perPackage,
            servingGrams = serving,
            servingsPerPackage = servings,
            packageGrams = packageWeight,
            energySource = resolved.source,
            confidence = label.confidence,
            warnings = warnings.distinct(),
            uncertainFields = uncertain,
            sourceLabel = "Nutrition label scan (on-device OCR)",
            isEstimate = resolved.source == EnergySource.ESTIMATED_FROM_MACROS,
            originalLabelText = label.rawText,
        )
    }

    /** Builds canonical facts from an offline/online food record (per 100 g/ml). */
    fun fromFood(food: Food, packageGrams: Double? = null, servingsPerPackage: Double? = null): CalorieProduct {
        val n = food.nutrition
        val values = NutrientValues(
            caloriesKcal = n.caloriesKcal,
            proteinG = n.proteinG,
            carbsG = n.carbsG,
            fatG = n.fatG,
            saturatedFatG = n.saturatedFatG,
            fiberG = n.fiberG,
            sugarG = n.sugarG,
            sodiumMg = n.sodiumMg,
        )
        val servingGrams = food.servingSizes.firstOrNull { it.grams > 0 && abs(it.grams - 100.0) > 0.01 }?.grams
            ?: food.servingSizes.firstOrNull()?.grams?.takeIf { it > 0 && it != 100.0 }
        val warnings = mutableListOf<String>()
        val uncertain = mutableSetOf<String>()
        val resolved = resolveEnergy(values, EnergySource.DECLARED, warnings, uncertain)
        val per100 = resolved.values
        val effectiveServing = servingGrams
        val perServing = effectiveServing?.let { per100.scaled(it / 100.0) }
        val packageG = packageGrams
        val perPackage = packageG?.let { per100.scaled(it / 100.0) }
        val resolvedServings = servingsPerPackage ?: if (packageG != null && effectiveServing != null) packageG / effectiveServing else null
        return CalorieProduct(
            name = food.name,
            brand = food.brand,
            basisUnit = food.basisUnit,
            per100 = per100,
            perServing = perServing,
            perPackage = perPackage,
            servingGrams = effectiveServing,
            servingsPerPackage = resolvedServings,
            packageGrams = packageG,
            energySource = resolved.source,
            confidence = food.confidence,
            warnings = warnings,
            uncertainFields = uncertain,
            sourceLabel = when {
                food.source.isNotBlank() -> food.source
                food.origin.name == "DISCOVERED" -> "Online food database"
                else -> "Offline food database"
            },
            isEstimate = food.energyDerived || resolved.source == EnergySource.ESTIMATED_FROM_MACROS,
        )
    }

    /** Builds canonical facts from manually entered values in the chosen basis. */
    fun fromManual(
        name: String,
        brand: String?,
        basis: LabelBasis,
        energyKcal: Double?,
        energyKj: Double? = null,
        proteinG: Double? = null,
        carbsG: Double? = null,
        fatG: Double? = null,
        saturatedFatG: Double? = null,
        transFatG: Double? = null,
        fiberG: Double? = null,
        sugarG: Double? = null,
        addedSugarG: Double? = null,
        sodiumMg: Double? = null,
        servingGrams: Double? = null,
        servingsPerPackage: Double? = null,
        packageGrams: Double? = null,
        isLiquid: Boolean = false,
    ): CalorieProduct {
        val warnings = mutableListOf<String>()
        val uncertain = mutableSetOf<String>()
        val declaredSource = when {
            energyKcal != null -> EnergySource.DECLARED
            energyKj != null -> EnergySource.CONVERTED_FROM_KJ
            else -> EnergySource.DECLARED
        }
        val raw = NutrientValues(
            caloriesKcal = energyKcal ?: energyKj?.let { kcalFromKj(it) },
            proteinG = proteinG,
            carbsG = carbsG,
            fatG = fatG,
            saturatedFatG = saturatedFatG,
            transFatG = transFatG,
            fiberG = fiberG,
            sugarG = sugarG,
            addedSugarG = addedSugarG,
            sodiumMg = sodiumMg,
        )
        val resolved = resolveEnergy(raw, declaredSource, warnings, uncertain)
        val unit = if (isLiquid) "ml" else "g"
        val serving = servingGrams?.takeIf { it > 0 }
        val servings = servingsPerPackage?.takeIf { it > 0 }
        val packageWeight = packageGrams?.takeIf { it > 0 } ?: (serving?.let { sg -> servings?.let { sg * it } })
        val normalizedBasis = when (basis) {
            LabelBasis.PER_100ML, LabelBasis.PER_100G -> if (isLiquid) LabelBasis.PER_100ML else LabelBasis.PER_100G
            else -> basis
        }
        var per100: NutrientValues? = null
        var perServing: NutrientValues? = null
        var perPackage: NutrientValues? = null
        when (normalizedBasis) {
            LabelBasis.PER_100G, LabelBasis.PER_100ML -> per100 = resolved.values
            LabelBasis.PER_SERVING -> {
                perServing = resolved.values
                if (serving != null) per100 = resolved.values.scaled(100.0 / serving)
                else {
                    uncertain += "serving_size"
                    warnings += "Add a serving size (${unit}) so per-serving values can be shown per 100 ${unit} and logged accurately."
                }
            }
            LabelBasis.PER_PACK -> {
                perPackage = resolved.values
                if (packageWeight != null) per100 = resolved.values.scaled(100.0 / packageWeight)
                else {
                    uncertain += "package_weight"
                    warnings += "Add a package weight (${unit}) to convert per-pack values."
                }
            }
            LabelBasis.UNKNOWN -> per100 = resolved.values
        }
        if (perServing == null && per100 != null && serving != null) perServing = per100.scaled(serving / 100.0)
        if (perPackage == null && per100 != null && packageWeight != null) perPackage = per100.scaled(packageWeight / 100.0)
        if (resolved.values.caloriesKcal == null && per100 != null && per100.caloriesKcal == null) {
            uncertain += "energy"
            warnings += "Enter calories (or energy in kJ) so the calculator can compute totals."
        }
        return CalorieProduct(
            name = name.trim().ifBlank { "Manual entry" }.take(120),
            brand = brand?.trim()?.takeIf { it.isNotEmpty() },
            basisUnit = unit,
            per100 = per100,
            perServing = perServing,
            perPackage = perPackage,
            servingGrams = serving,
            servingsPerPackage = servings,
            packageGrams = packageWeight,
            energySource = resolved.source,
            confidence = if (resolved.source == EnergySource.ESTIMATED_FROM_MACROS) "low" else "medium",
            warnings = warnings.distinct(),
            uncertainFields = uncertain,
            sourceLabel = "Manual entry",
            isEstimate = resolved.source == EnergySource.ESTIMATED_FROM_MACROS,
        )
    }

    private data class ResolvedEnergy(val values: NutrientValues, val source: EnergySource)

    private fun resolveEnergy(
        raw: NutrientValues,
        declaredSource: EnergySource,
        warnings: MutableList<String>,
        uncertain: MutableSet<String>,
    ): ResolvedEnergy {
        val declared = raw.caloriesKcal
        val macro = raw.macroCaloriesKcal()
        if (declared == null) {
            return if (macro != null) {
                warnings += "Energy was not declared; estimated from protein, carbs and fat (4/4/9 kcal per g)."
                uncertain += "energy"
                ResolvedEnergy(raw.copy(caloriesKcal = macro), EnergySource.ESTIMATED_FROM_MACROS)
            } else {
                uncertain += "energy"
                ResolvedEnergy(raw, declaredSource)
            }
        }
        if (!isDeclaredEnergyCredible(declared, raw.proteinG, raw.carbsG, raw.fatG)) {
            if (macro != null) {
                warnings += "Declared energy (${fmt1(declared)} kcal) does not match the macronutrients (${fmt1(macro)} kcal); using the macro estimate — check the label."
                uncertain += "energy"
                return ResolvedEnergy(raw.copy(caloriesKcal = macro), EnergySource.ESTIMATED_FROM_MACROS)
            }
            warnings += "Declared energy (${fmt1(declared)} kcal) looks unusual — check the label."
            uncertain += "energy"
        }
        return ResolvedEnergy(raw, declaredSource)
    }

    // -----------------------------------------------------------------------
    // Core calculation API
    // -----------------------------------------------------------------------

    fun servingCaloriesKcal(product: CalorieProduct): Double? =
        product.perServing?.bestCaloriesKcal()
            ?: product.per100?.bestCaloriesKcal()?.let { per100 -> product.resolvedServingGrams?.let { per100 * it / 100.0 } }

    fun packageCaloriesKcal(product: CalorieProduct): Double? =
        product.perPackage?.bestCaloriesKcal()
            ?: product.per100?.bestCaloriesKcal()?.let { per100 -> product.resolvedPackageGrams?.let { per100 * it / 100.0 } }

    fun caloriesPer100(product: CalorieProduct): Double? =
        product.per100?.bestCaloriesKcal()
            ?: product.perServing?.bestCaloriesKcal()?.let { s -> product.resolvedServingGrams?.let { s * 100.0 / it } }
            ?: product.perPackage?.bestCaloriesKcal()?.let { p -> product.resolvedPackageGrams?.let { p * 100.0 / it } }

    /** Grams/ml represented by the requested amount, or null when the label lacks the needed weight. */
    fun gramsFor(product: CalorieProduct, amount: ConsumptionAmount): Double? = when (amount) {
        is ConsumptionAmount.Grams -> amount.grams.takeIf { it.isFinite() && it > 0 }
        is ConsumptionAmount.Servings -> {
            val sg = product.resolvedServingGrams
            if (amount.count.isFinite() && amount.count > 0 && sg != null) amount.count * sg else null
        }
        is ConsumptionAmount.PackageFraction ->
            if (amount.fraction.isFinite() && amount.fraction > 0) product.resolvedPackageGrams?.let { it * amount.fraction } else null
    }

    fun calculateConsumedCalories(product: CalorieProduct, amount: ConsumptionAmount): Double? =
        calculateConsumedMacros(product, amount)?.bestCaloriesKcal()

    fun calculateConsumedMacros(product: CalorieProduct, amount: ConsumptionAmount): NutrientValues? {
        if (!(amount.let {
                when (it) {
                    is ConsumptionAmount.Grams -> it.grams
                    is ConsumptionAmount.Servings -> it.count
                    is ConsumptionAmount.PackageFraction -> it.fraction
                }
            }.isFinite() && amount.let {
                when (it) {
                    is ConsumptionAmount.Grams -> it.grams
                    is ConsumptionAmount.Servings -> it.count
                    is ConsumptionAmount.PackageFraction -> it.fraction
                }
            } > 0.0)) return null
        // Prefer the label's own per-serving / per-package record for those presets, otherwise
        // normalize through per-100 so the two bases are never summed or double counted.
        return when (amount) {
            is ConsumptionAmount.Servings -> {
                product.perServing?.let { it.scaled(amount.count) }
                    ?: product.per100?.let { per100 ->
                        product.resolvedServingGrams?.let { sg -> per100.scaled(amount.count * sg / 100.0) }
                    }
                    ?: product.perPackage?.let { pkg ->
                        product.resolvedServingsPerPackage?.let { n -> pkg.scaled(amount.count / n) }
                    }
            }
            is ConsumptionAmount.PackageFraction -> {
                product.perPackage?.let { it.scaled(amount.fraction) }
                    ?: product.per100?.let { per100 ->
                        product.resolvedPackageGrams?.let { pg -> per100.scaled(pg * amount.fraction / 100.0) }
                    }
            }
            is ConsumptionAmount.Grams -> {
                product.per100?.let { it.scaled(amount.grams / 100.0) }
                    ?: product.perServing?.let { s ->
                        product.resolvedServingGrams?.let { sg -> s.scaled(amount.grams / sg) }
                    }
                    ?: product.perPackage?.let { pkg ->
                        product.resolvedPackageGrams?.let { pg -> pkg.scaled(amount.grams / pg) }
                    }
            }
        }
    }

    fun summarize(product: CalorieProduct, amount: ConsumptionAmount): ConsumptionSummary {
        val amountValue = when (amount) {
            is ConsumptionAmount.Grams -> amount.grams
            is ConsumptionAmount.Servings -> amount.count
            is ConsumptionAmount.PackageFraction -> amount.fraction
        }
        if (!amountValue.isFinite() || amountValue <= 0.0) {
            return ConsumptionSummary(false, error = "Enter an amount greater than zero.")
        }
        val consumed = calculateConsumedMacros(product, amount)
            ?: return ConsumptionSummary(false, error = "Not enough label information for this amount yet.")
        val grams = gramsFor(product, amount)
        val packageGrams = product.resolvedPackageGrams
        val packageKcal = packageCaloriesKcal(product)
        val consumedKcal = consumed.bestCaloriesKcal() ?: 0.0
        val remainingGrams = if (grams != null && packageGrams != null) (packageGrams - grams).coerceAtLeast(0.0) else null
        val remainingKcal = if (packageKcal != null) (packageKcal - consumedKcal).coerceAtLeast(0.0) else null
        return ConsumptionSummary(
            valid = true,
            consumedGrams = grams,
            consumedServings = when (amount) {
                is ConsumptionAmount.Servings -> amount.count
                else -> grams?.let { g -> product.resolvedServingGrams?.let { g / it } }
            },
            consumed = consumed,
            remainingGrams = remainingGrams,
            remainingCaloriesKcal = remainingKcal,
            remaining = remainingGrams?.let { rg -> product.per100?.scaled(rg / 100.0) }
                ?: if (remainingKcal != null && packageKcal != null && packageKcal > 0.0 && product.perPackage != null) {
                    product.perPackage.scaled((remainingKcal / packageKcal).coerceIn(0.0, 1.0))
                } else null,
            remainingFraction = if (grams != null && packageGrams != null && packageGrams > 0.0) {
                ((packageGrams - grams) / packageGrams).coerceIn(0.0, 1.0)
            } else null,
        )
    }

    /** Fills in a missing package weight without rewriting any declared per-100/per-serving values. */
    fun withPackageWeight(product: CalorieProduct, packageGrams: Double): CalorieProduct {
        val pg = packageGrams.takeIf { it.isFinite() && it > 0 } ?: return product
        var p = product.copy(packageGrams = pg, warnings = product.warnings.filterNot { it.contains("package weight", ignoreCase = true) }, uncertainFields = product.uncertainFields - "package_weight")
        if (p.per100 == null) {
            val sg = p.servingGrams?.takeIf { it > 0 }
                ?: p.servingsPerPackage?.takeIf { it > 0 }?.let { pg / it }
            val perServing = p.perServing
            val perPackage = p.perPackage
            when {
                perPackage != null -> p = p.copy(
                    servingGrams = p.servingGrams ?: sg,
                    servingsPerPackage = p.servingsPerPackage ?: sg?.let { pg / it },
                    per100 = perPackage.scaled(100.0 / pg),
                    perServing = perServing ?: sg?.let { perPackage.scaled(it / pg) },
                )
                sg != null && perServing != null -> p = p.copy(
                    servingGrams = sg,
                    servingsPerPackage = p.servingsPerPackage ?: (pg / sg),
                    per100 = perServing.scaled(100.0 / sg),
                )
            }
        }
        val per100 = p.per100
        if (per100 != null) {
            p = p.copy(
                perPackage = p.perPackage ?: per100.scaled(pg / 100.0),
                perServing = p.perServing ?: p.resolvedServingGrams?.let { per100.scaled(it / 100.0) },
                servingsPerPackage = p.servingsPerPackage ?: p.resolvedServingGrams?.let { pg / it },
            )
        }
        return p
    }

    /** Fills in a missing serving weight; converts per-serving data to per-100 without double counting. */
    fun withServingWeight(product: CalorieProduct, servingGrams: Double): CalorieProduct {
        val sg = servingGrams.takeIf { it.isFinite() && it > 0 } ?: return product
        var p = product.copy(servingGrams = sg, uncertainFields = product.uncertainFields - "serving_size")
        if (p.per100 == null) {
            val perServing = p.perServing
            if (perServing != null) {
                p = p.copy(per100 = perServing.scaled(100.0 / sg))
            } else {
                val perPackage = p.perPackage
                val packageGrams = p.resolvedPackageGrams
                if (perPackage != null && packageGrams != null) {
                    p = p.copy(per100 = perPackage.scaled(100.0 / packageGrams))
                }
            }
        }
        val per100 = p.per100
        if (per100 != null) {
            p = p.copy(
                perServing = p.perServing ?: per100.scaled(sg / 100.0),
                perPackage = p.perPackage ?: p.resolvedPackageGrams?.let { per100.scaled(it / 100.0) },
                servingsPerPackage = p.servingsPerPackage ?: p.resolvedPackageGrams?.let { it / sg },
            )
        }
        return p
    }

    /** Converts calculator values into the nullable [Nutrition] model used by the diary snapshot. */
    fun toNutrition(values: NutrientValues?): Nutrition? = values?.let {
        Nutrition(
            caloriesKcal = it.caloriesKcal ?: return null,
            proteinG = it.proteinG ?: 0.0,
            carbsG = it.carbsG ?: 0.0,
            fatG = it.fatG ?: 0.0,
            saturatedFatG = it.saturatedFatG,
            fiberG = it.fiberG,
            sugarG = it.addedSugarG ?: it.sugarG,
            sodiumMg = it.sodiumMg,
        )
    }

    /** Builds the per-100 [Nutrition] snapshot used when logging a consumed portion to the diary. */
    fun per100Nutrition(product: CalorieProduct): Nutrition? {
        val per100 = product.per100 ?: return null
        val kcal = per100.bestCaloriesKcal() ?: return null
        return Nutrition(
            caloriesKcal = kcal,
            proteinG = per100.proteinG ?: 0.0,
            carbsG = per100.carbsG ?: 0.0,
            fatG = per100.fatG ?: 0.0,
            saturatedFatG = per100.saturatedFatG,
            fiberG = per100.fiberG,
            sugarG = per100.addedSugarG ?: per100.sugarG,
            sodiumMg = per100.sodiumMg,
        )
    }

    private fun fmt1(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)
}
