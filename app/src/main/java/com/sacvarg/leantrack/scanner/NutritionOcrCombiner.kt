package com.sacvarg.leantrack.scanner

/** Result of running OCR + parsing on one preprocessing variant. */
data class OcrVariantResult(
    val variant: String,
    val layout: OcrLayout,
    val parsed: ParsedLabel,
)

data class CombinedLabelScan(
    val parsed: ParsedLabel,
    val selectedVariant: String,
    val disagreementFields: Set<String>,
)

private data class ScoredVariant(
    val result: OcrVariantResult,
    val base: Double,
    val conflicts: Int,
)

/**
 * Combines several controlled preprocessing passes. It never adds columns together and never
 * silently prefers a value two passes disagree on: the highest-quality consistent candidate is
 * selected and any inter-pass disagreement is surfaced as an uncertain field for manual review.
 */
object NutritionOcrCombiner {
    private val coreKeys = listOf("energy", "protein", "carbs", "fat")
    private val allKeys = listOf(
        "energy", "protein", "carbs", "fat", "saturated_fat", "trans_fat",
        "fiber", "sugar", "added_sugar", "sodium",
    )

    fun combine(results: List<OcrVariantResult>): CombinedLabelScan {
        require(results.isNotEmpty()) { "At least one OCR variant is required" }
        if (results.size == 1) {
            return CombinedLabelScan(results[0].parsed, results[0].variant, emptySet())
        }

        val scored = results.map { result ->
            val parsed = result.parsed
            val values = valuesOf(parsed)
            val fields = parsed.fieldsFound.coerceAtLeast(allKeys.count { values[it] != null })
            val coreFound = coreKeys.count { values[it] != null }
            val confidenceBonus = when (parsed.confidence) {
                "high" -> 25.0
                "medium" -> 10.0
                else -> 0.0
            }
            val errorCount = parsed.validationIssues.count { it.severity == ValidationSeverity.ERROR }
            val warningCount = parsed.validationIssues.count { it.severity == ValidationSeverity.WARNING }
            val base = fields * 10.0 + coreFound * 15.0 + confidenceBonus +
                (if (parsed.nutritionPer100 != null) 12.0 else 0.0) -
                parsed.uncertainFields.size * 3.0 - errorCount * 12.0 - warningCount * 1.5
            var conflicts = 0
            results.forEach { other ->
                if (other === result) return@forEach
                val otherValues = valuesOf(other.parsed)
                allKeys.forEach { key ->
                    val a = values[key]
                    val b = otherValues[key]
                    if (a != null && b != null && !roughlyEqual(a, b, 0.02)) conflicts += 1
                }
            }
            ScoredVariant(result, base, conflicts)
        }
        val best = scored.maxWithOrNull(
            compareBy<ScoredVariant>(
                { it.base - it.conflicts * 4.0 },
                { it.result.parsed.fieldsFound },
                { it.result.variant == "original" },
            )
        )!!.result

        val disagreement = linkedSetOf<String>()
        val details = mutableListOf<String>()
        val bestValues = valuesOf(best.parsed)
        allKeys.forEach { key ->
            val observed = results.mapNotNull { r -> valuesOf(r.parsed)[key]?.let { key to it } }
            val distinct = mutableListOf<Double>()
            observed.forEach { (_, v) ->
                if (distinct.none { roughlyEqual(it, v, 0.02) }) distinct += v
            }
            if (distinct.size > 1) {
                disagreement += key
                val labels = labelFor(key)
                details += "$labels (${distinct.joinToString(" vs ") { fmt(it) }})"
            }
        }

        val selected = best.parsed
        val coreConflict = disagreement.any { it in coreKeys }
        val newConfidence = when {
            coreConflict -> "low"
            disagreement.isNotEmpty() && selected.confidence == "high" -> "medium"
            else -> selected.confidence
        }
        val extraWarnings = mutableListOf<String>()
        if (disagreement.isNotEmpty()) {
            extraWarnings += "OCR passes disagreed on ${details.joinToString("; ")} — check these values against the label photo."
        }
        val combined = selected.copy(
            confidence = newConfidence,
            uncertainFields = selected.uncertainFields + disagreement,
            warnings = (selected.warnings + extraWarnings).distinct(),
        )
        return CombinedLabelScan(combined, best.variant, disagreement)
    }

    private fun valuesOf(parsed: ParsedLabel): Map<String, Double?> {
        val n: NutrientValues = parsed.detectedNutrients ?: parsed.nutritionPer100?.let { nutrition ->
            NutrientValues(
                caloriesKcal = nutrition.caloriesKcal,
                proteinG = nutrition.proteinG,
                carbsG = nutrition.carbsG,
                fatG = nutrition.fatG,
                saturatedFatG = nutrition.saturatedFatG,
                fiberG = nutrition.fiberG,
                sugarG = nutrition.sugarG,
                sodiumMg = nutrition.sodiumMg,
            )
        } ?: NutrientValues()
        return linkedMapOf(
            "energy" to n.caloriesKcal,
            "protein" to n.proteinG,
            "carbs" to n.carbsG,
            "fat" to n.fatG,
            "saturated_fat" to n.saturatedFatG,
            "trans_fat" to n.transFatG,
            "fiber" to n.fiberG,
            "sugar" to n.sugarG,
            "added_sugar" to n.addedSugarG,
            "sodium" to n.sodiumMg,
        )
    }

    private fun labelFor(key: String): String = when (key) {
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
        else -> key
    }

    private fun fmt(value: Double): String =
        if (kotlin.math.abs(value - value.toLong()) < 0.005) value.toLong().toString()
        else String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}
