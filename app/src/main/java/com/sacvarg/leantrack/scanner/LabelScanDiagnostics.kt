package com.sacvarg.leantrack.scanner

/** One OCR line/box kept for development diagnostics. */
data class OcrLineDiagnostic(
    val text: String,
    val left: Float?,
    val top: Float?,
    val right: Float?,
    val bottom: Float?,
    val elements: Int,
)

/** OCR and parse details for a single preprocessing variant. */
data class VariantDiagnostics(
    val variant: String,
    val imageWidth: Int,
    val imageHeight: Int,
    val ocrBlockCount: Int,
    val ocrLineCount: Int,
    val ocrText: String,
    val lines: List<OcrLineDiagnostic>,
    val parsedFields: Int,
    val confidence: String,
    val detectedBasis: LabelBasis,
    val warnings: List<String>,
)

/** Nutrition values, conversions and warnings produced by the final combined parse. */
data class ParsedValueDiagnostic(
    val field: String,
    val normalizedValue: Double?,
    val unit: String,
    val rawText: String?,
    val basis: LabelBasis?,
    val uncertain: Boolean,
    val note: String?,
)

/**
 * Development-only diagnostics for the scanner. The diagnostics are shown in debug builds and are
 * deliberately never written to production logs (they can contain OCR text from the label).
 */
data class LabelScanDiagnostics(
    val imageWidth: Int,
    val imageHeight: Int,
    val exifOrientation: String = "normalized",
    val selectedVariant: String,
    val variants: List<VariantDiagnostics>,
    val detectedKeywords: List<String>,
    val detectedBasis: LabelBasis,
    val servingGrams: Double?,
    val servingsPerPack: Int?,
    val netQuantity: Double?,
    val energyFromKj: Boolean,
    val sodiumFromSalt: Boolean,
    val parsedValues: List<ParsedValueDiagnostic>,
    val rawValues: List<LabelRawValue>,
    val validationIssues: List<ValidationIssue>,
    val warnings: List<String>,
    val confidence: String,
)

object LabelScanDiagnosticsBuilder {
    fun variantDiagnostics(variant: String, layout: OcrLayout, parsed: ParsedLabel): VariantDiagnostics {
        val lines = layout.allLines().map { line ->
            val box = line.box
            OcrLineDiagnostic(
                text = line.text,
                left = box?.left,
                top = box?.top,
                right = box?.right,
                bottom = box?.bottom,
                elements = line.elements.size,
            )
        }
        return VariantDiagnostics(
            variant = variant,
            imageWidth = layout.imageWidth,
            imageHeight = layout.imageHeight,
            ocrBlockCount = layout.blocks.size,
            ocrLineCount = lines.size,
            ocrText = layout.text(),
            lines = lines,
            parsedFields = parsed.fieldsFound,
            confidence = parsed.confidence,
            detectedBasis = parsed.detectedBasis,
            warnings = parsed.warnings,
        )
    }

    fun build(
        imageWidth: Int,
        imageHeight: Int,
        selectedVariant: String,
        variants: List<VariantDiagnostics>,
        parsed: ParsedLabel,
    ): LabelScanDiagnostics {
        val nutrients: NutrientValues? = parsed.detectedNutrients ?: parsed.nutritionPer100?.let { n ->
            NutrientValues(
                caloriesKcal = n.caloriesKcal,
                proteinG = n.proteinG,
                carbsG = n.carbsG,
                fatG = n.fatG,
                saturatedFatG = n.saturatedFatG,
                fiberG = n.fiberG,
                sugarG = n.sugarG,
                sodiumMg = n.sodiumMg,
            )
        }
        val values = listOf(
            ParsedValueDiagnostic(
                field = "energy",
                normalizedValue = nutrients?.caloriesKcal,
                unit = "kcal",
                rawText = parsed.rawValues.firstOrNull { it.field == "energy" }?.rawText,
                basis = parsed.detectedBasis,
                uncertain = parsed.uncertainFields.contains("energy"),
                note = if (parsed.energyFromKj) "Converted from kJ (÷ 4.184)" else null,
            ),
            fieldValue("protein", "g", parsed, nutrients?.proteinG),
            fieldValue("carbs", "g", parsed, nutrients?.carbsG),
            fieldValue("fat", "g", parsed, nutrients?.fatG),
            fieldValue("saturated_fat", "g", parsed, nutrients?.saturatedFatG),
            fieldValue("trans_fat", "g", parsed, nutrients?.transFatG),
            fieldValue("fiber", "g", parsed, nutrients?.fiberG),
            fieldValue("sugar", "g", parsed, nutrients?.sugarG),
            fieldValue("added_sugar", "g", parsed, nutrients?.addedSugarG),
            fieldValue(
                "sodium",
                "mg",
                parsed,
                nutrients?.sodiumMg,
                note = if (parsed.sodiumFromSalt) "Estimated from salt (salt × 400)" else null,
            ),
        )
        return LabelScanDiagnostics(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            selectedVariant = selectedVariant,
            variants = variants,
            detectedKeywords = parsed.detectedKeywords,
            detectedBasis = parsed.detectedBasis,
            servingGrams = parsed.servingGrams,
            servingsPerPack = parsed.servingsPerPack,
            netQuantity = parsed.netQuantity,
            energyFromKj = parsed.energyFromKj,
            sodiumFromSalt = parsed.sodiumFromSalt,
            parsedValues = values,
            rawValues = parsed.rawValues,
            validationIssues = parsed.validationIssues,
            warnings = parsed.warnings,
            confidence = parsed.confidence,
        )
    }

    private fun fieldValue(
        field: String,
        unit: String,
        parsed: ParsedLabel,
        value: Double?,
        note: String? = null,
    ): ParsedValueDiagnostic {
        val raw = parsed.rawValues.firstOrNull { it.field == field || rawFieldMatches(it.field, field) }
        return ParsedValueDiagnostic(
            field = field,
            normalizedValue = value,
            unit = unit,
            rawText = raw?.rawText,
            basis = raw?.basis ?: parsed.detectedBasis,
            uncertain = parsed.uncertainFields.contains(field),
            note = note,
        )
    }

    private fun rawFieldMatches(rawField: String, key: String): Boolean = when (key) {
        "fat" -> rawField == "total_fat"
        "sugar" -> rawField == "sugar_total"
        else -> rawField == key
    }
}
