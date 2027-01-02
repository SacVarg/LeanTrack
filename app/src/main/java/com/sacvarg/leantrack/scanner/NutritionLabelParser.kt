package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Nutrition
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class LabelBasis(val label: String) {
    PER_100G("per 100 g"),
    PER_100ML("per 100 ml"),
    PER_SERVING("per serving"),
    PER_PACK("per pack"),
    UNKNOWN("unknown basis"),
}

/**
 * Result of parsing a nutrition label. All values are normalised to per 100 g / 100 ml whenever
 * a serving size, net quantity or explicit per-100 header made that possible. Printed values and
 * units are retained in [rawValues]; each detected column is retained in [nutrientsByBasis].
 */
data class ParsedLabel(
    val detectedBasis: LabelBasis = LabelBasis.UNKNOWN,
    /** Values as printed on the label (in the detected/selected basis). */
    val nutritionAsDetected: Nutrition = Nutrition.ZERO,
    /** Values converted to per 100 g / 100 ml, or null if conversion was impossible. */
    val nutritionPer100: Nutrition? = null,
    val isLiquid: Boolean = false,
    val servingGrams: Double? = null,
    val servingsPerPack: Int? = null,
    val netQuantity: Double? = null,
    val netUnit: String? = null,
    val dualColumns: Boolean = false,
    val energyFromKj: Boolean = false,
    val sodiumFromSalt: Boolean = false,
    val fieldsFound: Int = 0,
    val confidence: String = "low",
    val warnings: List<String> = emptyList(),
    val suggestedName: String? = null,
    val rawText: String = "",
    /** Individual OCR fields with null for "not found" (distinct from a declared zero). */
    val detectedNutrients: NutrientValues? = null,
    val addedSugarG: Double? = null,
    val transFatG: Double? = null,
    /** Salt is a separate printed concept from sodium; sodium is only derived when it is absent. */
    val saltG: Double? = null,
    /** Every nutrition column that was read, kept separately so columns are never added together. */
    val nutrientsByBasis: Map<LabelBasis, NutrientValues> = emptyMap(),
    /** Original printed number/unit alongside normalized values (including kJ -> kcal). */
    val rawValues: List<LabelRawValue> = emptyList(),
    val validationIssues: List<ValidationIssue> = emptyList(),
    val detectedKeywords: List<String> = emptyList(),
    /** Field keys whose OCR value is missing or looks uncertain and deserves review. */
    val uncertainFields: Set<String> = emptySet(),
) {
    val foodBasis: String get() = if (isLiquid) "per_100ml" else "per_100g"
    val basisUnit: String get() = if (isLiquid) "ml" else "g"
}

/**
 * Pure-Kotlin spatial nutrition-label parser used after on-device ML Kit OCR.
 *
 * It consumes structured [OcrLayout] boxes/elements (or builds a synthetic spatial layout from
 * plain text for backwards compatibility), detects nutrient aliases and column headers, associates
 * values by row + column geometry, carefully normalizes decimals/units, and runs the independent
 * [NutritionValidationEngine]. It never guesses missing nutrients or overwrites declared energy.
 */
object NutritionLabelParser {
    private const val KJ_PER_KCAL = 4.184
    private const val SODIUM_MG_PER_G_SALT = 400.0

    private val PER_100 = Regex("""per\s*100\s*(g|gm|gms|grams?|ml)\b""", RegexOption.IGNORE_CASE)
    private val PER_SERVING = Regex("""per\s*(serving|serve|portion)(?:\s*\([^)]*\))?(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val PER_PACK = Regex("""(?<!servings )per\s*(pack|package|pouch|bottle|sachet|container|box)\b""", RegexOption.IGNORE_CASE)
    private val SERVING_SIZE = Regex(
        """serv(?:ing)?s?\s*(?:size)?\s*[:\-]?\s*(?:approx\.?\s*)?(?:1\s*)?(\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVING_SIZE_ALT = Regex("""(\d+(?:\.\d+)?)\s*(g|gm|gms|ml)\s*per\s*(?:serving|serve)\b""", RegexOption.IGNORE_CASE)
    private val SERVING_SIZE_PAREN = Regex(
        """serv(?:ing)?s?\s*size[^\n]*?\((\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVING_EQUALS = Regex(
        """1\s*(?:serving|serve)\s*(?:=|:|is)?\s*\(?(\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\)?""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVING_PER_SERVE_PAREN = Regex(
        """per\s*(?:serve|serving)\s*\((\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVINGS_PER_PACK = Regex(
        """servings?\s*per\s*(?:pack|container|package|box|pouch|bottle|jar)\s*[:\-]?\s*(?:approx\.?\s*|about\s*)?(\d+(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE,
    )
    private val NET_QTY = Regex(
        """net\s*(?:qty|quantity|content|wt\.?|weight|vol\.?|volume)?\s*[:\-]?\s*(\d+(?:\.\d+)?)\s*(kg|g|gm|gms|grams?|ml|l|litre|liter|litres|liters)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val BASIS_OR_SERVING_PHRASE = Regex(
        """(?i)(?:per\s*100\s*(?:g|gm|gms|grams?|ml)\b|per\s*(?:serving|serve|portion)\s*(?:\([^)]*\))?\b|(?<!servings )per\s*(?:pack|package|pouch|bottle|sachet|container|box)\b|serv(?:ing)?s?\s*size[^\n]*?\([^)]*\)|serv(?:ing)?s?\s*size\s*[:\-]?\s*(?:approx\.?\s*)?(?:1\s*)?\d+(?:\.\d+)?\s*(?:g|gm|gms|grams?|ml)\b)"""
    )

    private val NUTRIENT_ALIAS_REGEX = Regex(
        """(?i)\b(?:added\s+sugars?|added\s+sucrose|saturated\s+(?:fat(?:ty\s+acids?)?|fatty\s+acid)|sat\.?\s*fat|sfa|trans\s+(?:fat(?:ty\s+acids?)?|fatty\s+acid)|tfa|polyunsaturated\s+fat(?:ty\s+acids?)?|polyunsaturates?|monounsaturated\s+fat(?:ty\s+acids?)?|monounsaturates?|cholesterol|interesterified\s+fat|omega[\s-]*[36]|dietary\s+(?:fibre|fiber)|crude\s+(?:fibre|fiber)|fibre|fiber|proteins?|total\s+carbohydrates?|carbohydrates?|total\s+carbs?|carbs?|carb\.?|total\s+sugars?|sugars?|sucrose|sodium|salt|energy(?:\s+value)?|calorific\s+value|calories|total\s+fats?|fats?)\b"""
    )

    private val NUMERIC_TOKEN = Regex(
        """(?<![A-Za-z0-9])(?:[0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)*|[OoIl|Ss]+[.,][0-9OoIl|Ss]+)"""
    )

    private val POST_UNIT = Regex(
        """^(kcal|k\.?cal|calories?|kilojoules?|kj|k\.?j|milligrams?|mg|grams?|gms|gm|g|millilitres?|milliliters?|ml|%)(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )

    private enum class UnitKind(val rawLabel: String) {
        KCAL("kcal"), KJ("kJ"), G("g"), MG("mg"), ML("ml"), NONE(""), PERCENT("%"), OTHER("")
    }

    private enum class NutrientField(val key: String, val unit: String) {
        ENERGY("energy", "kcal"),
        PROTEIN("protein", "g"),
        CARBS("carbs", "g"),
        FAT("fat", "g"),
        SATURATED_FAT("saturated_fat", "g"),
        TRANS_FAT("trans_fat", "g"),
        FIBER("fiber", "g"),
        SUGAR("sugar", "g"),
        ADDED_SUGAR("added_sugar", "g"),
        SODIUM("sodium", "mg"),
        SALT("salt", "g"),
    }

    private enum class MatchKind { NUTRIENT, IGNORED }

    private data class AliasMatch(
        val field: NutrientField?,
        val range: IntRange,
        val raw: String,
        val kind: MatchKind,
    )

    private data class NormalizedNumber(
        val value: Double,
        val normalized: String,
        val uncertain: Boolean,
        val notes: List<String>,
        val correctedOcr: Boolean,
    )

    private data class NumberToken(
        val value: Double?,
        val unit: UnitKind,
        val rawToken: String,
        val rawNumber: String?,
        val rawUnit: String?,
        val start: Int,
        val end: Int,
        val xCenter: Float?,
        val uncertain: Boolean = false,
        val notes: List<String> = emptyList(),
        val correctedOcr: Boolean = false,
        val unitBefore: Boolean = false,
    )

    private data class HeaderColumn(
        val basis: LabelBasis,
        val left: Float,
        val right: Float,
        val center: Float,
        val order: Int,
        val rowIndex: Int,
        val rawText: String,
    )

    private data class RowSegment(
        val text: String,
        val start: Int,
        val box: OcrRect?,
        val lineBox: OcrRect?,
    )

    private data class ParsedRow(
        val index: Int,
        val lines: List<OcrLine>,
        val box: OcrRect?,
        val segments: List<RowSegment>,
        val text: String,
    ) {
        fun xCenterForRange(start: Int, end: Int): Float? {
            if (segments.isEmpty()) return null
            val seg = segments.firstOrNull { start >= it.start && start <= it.start + it.text.length }
                ?: segments.minByOrNull { abs(it.start - start) }
                ?: return null
            val box = seg.box ?: seg.lineBox ?: return null
            if (!box.isUsable()) return box.centerX
            if (seg.text.isEmpty()) return box.centerX
            val localStart = (start - seg.start).coerceIn(0, seg.text.length)
            val localEnd = (end - seg.start).coerceIn(localStart, seg.text.length)
            val fraction = ((localStart + localEnd) / 2f) / seg.text.length.toFloat()
            return box.left + box.width * fraction.coerceIn(0f, 1f)
        }

        fun xLeftForRange(start: Int): Float? {
            if (segments.isEmpty()) return null
            val seg = segments.firstOrNull { start >= it.start && start <= it.start + it.text.length }
                ?: segments.minByOrNull { abs(it.start - start) }
                ?: return null
            val box = seg.box ?: seg.lineBox ?: return null
            if (!box.isUsable()) return box.left
            if (seg.text.isEmpty()) return box.left
            val local = (start - seg.start).coerceIn(0, seg.text.length)
            val fraction = local.toFloat() / seg.text.length.toFloat()
            return box.left + box.width * fraction
        }

        fun xRightForRange(end: Int): Float? {
            if (segments.isEmpty()) return null
            val seg = segments.firstOrNull { end >= it.start && end <= it.start + it.text.length }
                ?: segments.minByOrNull { abs(it.start - end) }
                ?: return null
            val box = seg.box ?: seg.lineBox ?: return null
            if (!box.isUsable()) return box.right
            if (seg.text.isEmpty()) return box.right
            val local = (end - seg.start).coerceIn(0, seg.text.length)
            val fraction = local.toFloat() / seg.text.length.toFloat()
            return box.left + box.width * fraction
        }
    }

    private data class FieldValue(
        val value: Double,
        val token: NumberToken,
        val normalizedUnit: String,
        val rawFieldName: String,
    )

    // ---------------------------------------------------------------------------
    // Public parsing entry points
    // ---------------------------------------------------------------------------

    fun parse(rawText: String): ParsedLabel {
        val layout = OcrLayout.fromText(normalizeUnicode(rawText), variant = "text")
        return parse(layout, originalRawText = rawText)
    }

    fun parse(layout: OcrLayout, originalRawText: String? = null): ParsedLabel {
        val rawText = originalRawText ?: layout.text()
        val warnings = mutableListOf<String>()
        val parserIssues = mutableListOf<ValidationIssue>()

        val rows = buildRows(layout)
        val plainText = normalizeUnicode(layout.text().ifBlank { rawText })
        val metadataText = plainText.lines().joinToString("\n") { digitFixNumbers(normalizeNumericSpacing(it)) }

        // ---- Serving / pack metadata ------------------------------------------
        val servingMatch = SERVING_SIZE.find(metadataText)
            ?: SERVING_SIZE_PAREN.find(metadataText)
            ?: SERVING_EQUALS.find(metadataText)
            ?: SERVING_PER_SERVE_PAREN.find(metadataText)
            ?: SERVING_SIZE_ALT.find(metadataText)
        var servingGrams = servingMatch?.groupValues?.get(1)?.toDoubleOrNull()
        var servingUnit: String? = servingMatch?.groupValues?.get(2)?.let { normalizeUnit(it) }
        if (servingGrams != null && servingGrams <= 0.0) {
            parserIssues += ValidationIssue(
                code = "invalid_serving_size",
                field = "serving_size",
                severity = ValidationSeverity.ERROR,
                message = "Serving size must be greater than zero.",
            )
            servingGrams = null
            servingUnit = null
        }
        val servingsDouble = SERVINGS_PER_PACK.find(metadataText)?.groupValues?.get(1)?.toDoubleOrNull()
        if (servingsDouble != null && servingsDouble <= 0.0) {
            parserIssues += ValidationIssue(
                code = "invalid_servings_per_pack",
                field = "servings_per_pack",
                severity = ValidationSeverity.ERROR,
                message = "Servings per pack must be greater than zero.",
            )
        }
        val servingsPerPack = servingsDouble?.toInt()?.takeIf { it > 0 }

        val netMatch = NET_QTY.find(metadataText)
        var netQuantity: Double? = null
        var netUnit: String? = null
        if (netMatch != null) {
            val rawUnit = netMatch.groupValues[2].lowercase()
            val v = netMatch.groupValues[1].toDoubleOrNull() ?: 0.0
            netQuantity = when {
                rawUnit == "kg" -> v * 1000.0
                rawUnit == "l" || rawUnit.startsWith("litre") || rawUnit.startsWith("liter") -> v * 1000.0
                else -> v
            }
            netUnit = when {
                rawUnit == "ml" || rawUnit == "l" || rawUnit.startsWith("litre") || rawUnit.startsWith("liter") -> "ml"
                else -> "g"
            }
            if (netQuantity != null && netQuantity <= 0.0) {
                parserIssues += ValidationIssue(
                    code = "invalid_package_weight",
                    field = "package_weight",
                    severity = ValidationSeverity.ERROR,
                    message = "Net/package weight must be greater than zero.",
                )
            }
        }

        // ---- Column headers and basis detection --------------------------------
        val rawHeaders = collectHeaders(rows)
        val firstData = rows.indexOfFirst { rowHasNutrientData(it) }
        val usableHeaders = if (firstData >= 0) rawHeaders.filter { it.rowIndex <= firstData } else rawHeaders
        val headerBases = usableHeaders.map { it.basis }.distinct()
        val columnsForMapping: List<HeaderColumn> = when {
            headerBases.size <= 1 -> usableHeaders.take(1)
            usableHeaders.map { it.rowIndex }.distinct().size == 1 -> usableHeaders
            else -> emptyList()
        }
        val xMappedColumns = columnsForMapping.size >= 2 && columnsForMapping.map { it.basis }.distinct().size >= 2

        val per100Match = PER_100.find(metadataText)
        val per100Unit = per100Match?.groupValues?.get(1)?.let { normalizeUnit(it) }
            ?: if (headerBases.contains(LabelBasis.PER_100ML)) "ml" else null
        val perServingMatch = PER_SERVING.find(metadataText)
        val perPackMatch = PER_PACK.find(metadataText)

        val detectedBasisFromHeaders = when {
            headerBases.contains(LabelBasis.PER_100ML) -> LabelBasis.PER_100ML
            headerBases.contains(LabelBasis.PER_100G) -> LabelBasis.PER_100G
            headerBases.contains(LabelBasis.PER_SERVING) -> LabelBasis.PER_SERVING
            headerBases.contains(LabelBasis.PER_PACK) -> LabelBasis.PER_PACK
            else -> null
        }
        val detectedBasis = detectedBasisFromHeaders ?: when {
            per100Match != null -> if (per100Unit == "ml") LabelBasis.PER_100ML else LabelBasis.PER_100G
            perServingMatch != null -> LabelBasis.PER_SERVING
            perPackMatch != null -> LabelBasis.PER_PACK
            else -> LabelBasis.UNKNOWN
        }

        val headerSource = usableHeaders.firstOrNull()?.let { first ->
            rows.getOrNull(first.rowIndex)?.let { digitFixNumbers(it.text) }
        }
        val combinedHeaderRow = rows.firstOrNull { row ->
            val t = digitFixNumbers(row.text)
            PER_100.containsMatchIn(t) && (PER_SERVING.containsMatchIn(t) || PER_PACK.containsMatchIn(t))
        }
        val combinedText = combinedHeaderRow?.let { digitFixNumbers(it.text) }
        val head = metadataText.take(250)
        val headPer100 = PER_100.find(head)
        val headOther = PER_SERVING.find(head) ?: PER_PACK.find(head)
        val dualColumns = combinedText != null || xMappedColumns ||
            headerBases.size >= 2 || (headPer100 != null && headOther != null)

        val per100First: Boolean = when {
            combinedText != null -> {
                val a = PER_100.find(combinedText)?.range?.first ?: 0
                val b = (PER_SERVING.find(combinedText) ?: PER_PACK.find(combinedText))?.range?.first ?: Int.MAX_VALUE
                a < b
            }
            headPer100 != null && headOther != null -> headPer100.range.first < headOther.range.first
            usableHeaders.any { it.basis == LabelBasis.PER_100G || it.basis == LabelBasis.PER_100ML } -> {
                val per100Header = usableHeaders.firstOrNull { it.basis == LabelBasis.PER_100G || it.basis == LabelBasis.PER_100ML }
                val other = usableHeaders.firstOrNull { it.basis == LabelBasis.PER_SERVING || it.basis == LabelBasis.PER_PACK }
                if (per100Header != null && other != null) {
                    if (per100Header.rowIndex != other.rowIndex) per100Header.rowIndex < other.rowIndex
                    else per100Header.left <= other.left
                } else true
            }
            else -> true
        }
        val fallbackOtherBasis = when {
            headerBases.contains(LabelBasis.PER_SERVING) -> LabelBasis.PER_SERVING
            headerBases.contains(LabelBasis.PER_PACK) -> LabelBasis.PER_PACK
            perServingMatch != null -> LabelBasis.PER_SERVING
            perPackMatch != null -> LabelBasis.PER_PACK
            else -> LabelBasis.PER_SERVING
        }
        val per100Basis = if (headerBases.contains(LabelBasis.PER_100ML) || per100Unit == "ml") LabelBasis.PER_100ML else LabelBasis.PER_100G

        fun assignBasis(token: NumberToken, entryIndex: Int, entrySize: Int): LabelBasis {
            if (xMappedColumns) {
                val x = token.xCenter
                if (x != null) {
                    return columnsForMapping.minByOrNull { col ->
                        when {
                            x < col.left -> col.left - x
                            x > col.right -> x - col.right
                            else -> 0f
                        } + abs(x - col.center) * 0.05f
                    }?.basis ?: per100Basis
                }
            }
            if (columnsForMapping.size == 1) return columnsForMapping[0].basis
            if (dualColumns) {
                val first = if (per100First) per100Basis else fallbackOtherBasis
                val second = if (per100First) fallbackOtherBasis else per100Basis
                return if (entrySize >= 2) {
                    if (entryIndex % 2 == 0) first else second
                } else {
                    if (per100First) per100Basis else fallbackOtherBasis
                }
            }
            return when (detectedBasis) {
                LabelBasis.PER_100G -> LabelBasis.PER_100G
                LabelBasis.PER_100ML -> LabelBasis.PER_100ML
                LabelBasis.PER_SERVING -> LabelBasis.PER_SERVING
                LabelBasis.PER_PACK -> LabelBasis.PER_PACK
                LabelBasis.UNKNOWN -> LabelBasis.UNKNOWN
            }
        }

        // ---- Nutrient extraction ------------------------------------------------
        val fieldsByBasis = linkedMapOf<LabelBasis, MutableMap<NutrientField, FieldValue>>()
        val rawValues = mutableListOf<LabelRawValue>()
        val duplicateMap = linkedMapOf<String, MutableList<Double>>()
        val keywords = mutableListOf<String>()
        val energyFromKjByBasis = mutableMapOf<LabelBasis, Boolean>()

        fun rawTokenText(token: NumberToken): String = when {
            token.unitBefore && !token.rawUnit.isNullOrBlank() -> "${token.rawUnit} ${token.rawToken}"
            else -> token.rawToken
        }

        fun recordRaw(
            basis: LabelBasis,
            field: NutrientField,
            rawFieldName: String,
            token: NumberToken,
            normalizedValue: Double,
            normalizedUnit: String,
        ) {
            rawValues += LabelRawValue(
                field = rawFieldName,
                basis = basis,
                rawText = rawTokenText(token),
                rawNumber = token.rawNumber,
                rawUnit = token.rawUnit,
                value = token.value ?: Double.NaN,
                normalizedValue = normalizedValue,
                normalizedUnit = normalizedUnit,
                uncertain = token.uncertain,
                note = token.notes.joinToString("; ").takeIf { it.isNotBlank() },
            )
        }

        fun recordField(
            basis: LabelBasis,
            field: NutrientField,
            normalizedValue: Double,
            normalizedUnit: String,
            rawFieldName: String,
            token: NumberToken,
        ) {
            val basisFields = fieldsByBasis.getOrPut(basis) { linkedMapOf() }
            val existing = basisFields[field]
            if (existing != null) {
                val values = duplicateMap.getOrPut(field.key) { mutableListOf() }
                if (values.isEmpty()) values.add(existing.value)
                values.add(normalizedValue)
            } else {
                basisFields[field] = FieldValue(normalizedValue, token, normalizedUnit, rawFieldName)
            }
            recordRaw(basis, field, rawFieldName, token, normalizedValue, normalizedUnit)
        }

        for (row in rows) {
            val excluded = excludedRanges(row.text)
            val allTokens = extractAllTokens(row, excluded)
            val matches = aliasMatches(row.text)
            if (matches.isEmpty()) continue
            for ((matchIndex, match) in matches.withIndex()) {
                val field = match.field ?: continue
                if (match.kind != MatchKind.NUTRIENT) continue
                val tailStart = match.range.last + 1
                val tail = row.text.substring(min(row.text.length, tailStart)).trimStart().lowercase()
                if (field == NutrientField.ENERGY && (tail.startsWith("from fat") || tail.startsWith("derived from fat"))) continue
                keywords += match.raw.lowercase()
                val nextStart = matches.getOrNull(matchIndex + 1)?.range?.first ?: row.text.length
                val tailTokens = allTokens.filter { it.start >= tailStart && it.start < nextStart && it.unit != UnitKind.PERCENT }
                // US labels often print "Includes 8 g Added Sugars" with the value before the alias.
                val precedingTokens = if (tailTokens.isEmpty() && field == NutrientField.ADDED_SUGAR) {
                    val prevEnd = matches.getOrNull(matchIndex - 1)?.range?.last?.plus(1) ?: 0
                    allTokens.filter {
                        it.end <= match.range.first && it.start >= prevEnd && it.unit != UnitKind.PERCENT
                    }.takeLast(4)
                } else emptyList()
                val spanTokens = tailTokens.ifEmpty { precedingTokens }
                if (spanTokens.isEmpty()) continue
                spanTokens.filter { it.value == null }.forEach { bad ->
                    parserIssues += ValidationIssue(
                        code = "ambiguous_number",
                        field = field.key,
                        message = "Could not reliably read ${fieldLabel(field.key)} value \"${bad.rawToken}\" — confirm against the label.",
                    )
                }
                val validTokens = spanTokens.filter { it.value != null }.sortedBy { it.start }
                if (validTokens.isEmpty()) continue
                val grouped = linkedMapOf<LabelBasis, MutableList<NumberToken>>()
                validTokens.forEachIndexed { idx, tok ->
                    val basis = assignBasis(tok, idx, validTokens.size)
                    grouped.getOrPut(basis) { mutableListOf() }.add(tok)
                }
                for ((basis, group) in grouped) {
                    when (field) {
                        NutrientField.ENERGY -> {
                            val kcalCandidates = group.filter { it.unit == UnitKind.KCAL || it.unit == UnitKind.NONE }
                            val kjCandidates = group.filter { it.unit == UnitKind.KJ }
                            val kcalTok = kcalCandidates.minWithOrNull(
                                compareBy<NumberToken>({ if (it.unit == UnitKind.KCAL) 0 else 1 }, { if (it.uncertain) 1 else 0 }, { it.start })
                            )
                            val kjTok = kjCandidates.minWithOrNull(
                                compareBy<NumberToken>({ if (it.uncertain) 1 else 0 }, { it.start })
                            )
                            if (kcalTok != null && kcalTok.value != null) {
                                val effective = if (kcalTok.unit == UnitKind.NONE) {
                                    kcalTok.copy(
                                        unit = UnitKind.KCAL,
                                        uncertain = true,
                                        notes = (kcalTok.notes + "No unit printed; assumed kcal.").distinct(),
                                    )
                                } else kcalTok
                                recordField(basis, field, effective.value!!, "kcal", "energy", effective)
                                energyFromKjByBasis[basis] = false
                                if (kjTok != null && kjTok.value != null) {
                                    val kjKcal = kjTok.value / KJ_PER_KCAL
                                    recordRaw(basis, field, "energy_kj", kjTok, kjKcal, "kcal")
                                    val tolerance = max(5.0, effective.value!! * 0.10)
                                    if (abs(kjKcal - effective.value!!) > tolerance) {
                                        parserIssues += ValidationIssue(
                                            code = "energy_unit_mismatch",
                                            field = "energy",
                                            message = "Printed kcal (${fmt(effective.value!!)}) and kJ (${fmt(kjTok.value)}) do not agree (1 kcal = 4.184 kJ) — check the energy row.",
                                        )
                                    }
                                }
                                if (kcalCandidates.size > 1) {
                                    val other = kcalCandidates.firstOrNull { it !== kcalTok }
                                    other?.value?.let { v ->
                                        val values = duplicateMap.getOrPut(field.key) { mutableListOf() }
                                        if (values.isEmpty()) values.add(effective.value!!)
                                        values.add(v)
                                    }
                                }
                            } else if (kjTok != null && kjTok.value != null) {
                                val kcal = kjTok.value / KJ_PER_KCAL
                                recordField(basis, field, kcal, "kcal", "energy_kj", kjTok)
                                energyFromKjByBasis[basis] = true
                            }
                        }
                        NutrientField.SODIUM -> {
                            val candidates = group.filter { it.unit == UnitKind.MG || it.unit == UnitKind.G || it.unit == UnitKind.NONE }
                            val tok = candidates.minWithOrNull(
                                compareBy<NumberToken>(
                                    { when (it.unit) { UnitKind.MG -> 0; UnitKind.G -> 1; else -> 2 } },
                                    { if (it.uncertain) 1 else 0 },
                                    { it.start },
                                )
                            )
                            if (tok != null && tok.value != null) {
                                val (mg, effective) = when (tok.unit) {
                                    UnitKind.G -> tok.value * 1000.0 to tok
                                    UnitKind.MG -> tok.value to tok
                                    else -> tok.value to tok.copy(
                                        unit = UnitKind.MG,
                                        uncertain = true,
                                        notes = (tok.notes + "No unit printed; assumed mg.").distinct(),
                                    )
                                }
                                recordField(basis, field, mg, "mg", "sodium", effective)
                            }
                            if (candidates.isEmpty() && group.isNotEmpty()) {
                                parserIssues += ValidationIssue(
                                    code = "unsupported_unit",
                                    field = "sodium",
                                    message = "Sodium uses an unsupported unit; verify and enter it manually if needed.",
                                )
                            }
                        }
                        NutrientField.SALT -> {
                            val candidates = group.filter { it.unit == UnitKind.G || it.unit == UnitKind.MG || it.unit == UnitKind.NONE }
                            val tok = candidates.minWithOrNull(
                                compareBy<NumberToken>(
                                    { when (it.unit) { UnitKind.G -> 0; UnitKind.MG -> 1; else -> 2 } },
                                    { if (it.uncertain) 1 else 0 },
                                    { it.start },
                                )
                            )
                            if (tok != null && tok.value != null) {
                                val (grams, effective) = when (tok.unit) {
                                    UnitKind.MG -> tok.value / 1000.0 to tok
                                    UnitKind.G -> tok.value to tok
                                    else -> tok.value to tok.copy(
                                        unit = UnitKind.G,
                                        uncertain = true,
                                        notes = (tok.notes + "No unit printed; assumed g.").distinct(),
                                    )
                                }
                                recordField(basis, field, grams, "g", "salt", effective)
                            } else if (candidates.isEmpty() && group.isNotEmpty()) {
                                parserIssues += ValidationIssue(
                                    code = "unsupported_unit",
                                    field = "salt",
                                    message = "Salt uses an unsupported unit; verify and enter it manually if needed.",
                                )
                            }
                        }
                        else -> {
                            val candidates = group.filter { it.unit == UnitKind.G || it.unit == UnitKind.NONE }
                            val tok = candidates.minWithOrNull(
                                compareBy<NumberToken>(
                                    { if (it.unit == UnitKind.G) 0 else 1 },
                                    { if (it.uncertain) 1 else 0 },
                                    { it.start },
                                )
                            )
                            if (tok != null && tok.value != null) {
                                val effective = if (tok.unit == UnitKind.NONE) {
                                    tok.copy(
                                        unit = UnitKind.G,
                                        uncertain = true,
                                        notes = (tok.notes + "No unit printed; assumed g.").distinct(),
                                    )
                                } else tok
                                recordField(basis, field, tok.value, "g", rawFieldNameFor(field), effective)
                            } else if (candidates.isEmpty() && group.isNotEmpty()) {
                                parserIssues += ValidationIssue(
                                    code = "unsupported_unit",
                                    field = field.key,
                                    message = "${fieldLabel(field.key)} uses an unsupported unit; verify and enter it manually if needed.",
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- Build per-basis values (salt -> sodium only when sodium is absent) --
        val nutrientsByBasis = linkedMapOf<LabelBasis, NutrientValues>()
        val saltByBasis = mutableMapOf<LabelBasis, Double>()
        val sodiumFromSaltByBasis = mutableMapOf<LabelBasis, Boolean>()
        for ((basis, fields) in fieldsByBasis) {
            val salt = fields[NutrientField.SALT]?.value
            val sodiumDirect = fields[NutrientField.SODIUM]?.value
            val sodium = sodiumDirect ?: salt?.times(SODIUM_MG_PER_G_SALT)
            saltByBasis[basis] = salt ?: Double.NaN
            sodiumFromSaltByBasis[basis] = sodiumDirect == null && salt != null
            nutrientsByBasis[basis] = NutrientValues(
                caloriesKcal = fields[NutrientField.ENERGY]?.value,
                proteinG = fields[NutrientField.PROTEIN]?.value,
                carbsG = fields[NutrientField.CARBS]?.value,
                fatG = fields[NutrientField.FAT]?.value,
                saturatedFatG = fields[NutrientField.SATURATED_FAT]?.value,
                transFatG = fields[NutrientField.TRANS_FAT]?.value,
                fiberG = fields[NutrientField.FIBER]?.value,
                sugarG = fields[NutrientField.SUGAR]?.value,
                addedSugarG = fields[NutrientField.ADDED_SUGAR]?.value,
                sodiumMg = sodium,
            )
        }

        val preferredKeys = when (detectedBasis) {
            LabelBasis.PER_100G -> listOf(LabelBasis.PER_100G, LabelBasis.PER_100ML)
            LabelBasis.PER_100ML -> listOf(LabelBasis.PER_100ML, LabelBasis.PER_100G)
            LabelBasis.PER_SERVING -> listOf(LabelBasis.PER_SERVING)
            LabelBasis.PER_PACK -> listOf(LabelBasis.PER_PACK)
            LabelBasis.UNKNOWN -> emptyList()
        }
        val selectedKey = preferredKeys.firstOrNull { fieldsByBasis[it]?.isNotEmpty() == true }
            ?: fieldsByBasis.entries.firstOrNull { it.value.isNotEmpty() }?.key
        val selectedFields = selectedKey?.let { fieldsByBasis[it] }.orEmpty()
        val effectiveBasis = when {
            selectedKey != null && selectedKey != LabelBasis.UNKNOWN -> selectedKey
            detectedBasis != LabelBasis.UNKNOWN -> detectedBasis
            else -> LabelBasis.UNKNOWN
        }
        val selectedValues = selectedKey?.let { nutrientsByBasis[it] } ?: NutrientValues()
        val energyFromKj = selectedKey?.let { energyFromKjByBasis[it] } == true
        val sodiumFromSalt = selectedKey?.let { sodiumFromSaltByBasis[it] } == true
        val selectedSalt = selectedKey?.let { saltByBasis[it] }?.takeIf { !it.isNaN() }

        // ---- Determine liquid vs solid ------------------------------------------
        val isLiquid = per100Unit == "ml" ||
            headerBases.contains(LabelBasis.PER_100ML) ||
            (per100Unit == null && detectedBasis != LabelBasis.PER_100G && (
                servingUnit == "ml" || (servingUnit == null && netUnit == "ml")
                )) ||
            (per100Match == null && detectedBasis == LabelBasis.UNKNOWN && servingUnit == "ml")

        // ---- Convert to per 100 g / ml ------------------------------------------
        var per100Values: NutrientValues? = null
        if (selectedKey == null) {
            warnings += "No nutrition values were recognised. Try a clearer, closer photo of the nutrition panel."
        } else {
            when (effectiveBasis) {
                LabelBasis.PER_100G, LabelBasis.PER_100ML -> per100Values = selectedValues
                LabelBasis.PER_SERVING -> {
                    if (servingGrams != null && servingGrams > 0.0) {
                        per100Values = selectedValues.scaled(100.0 / servingGrams)
                    } else {
                        warnings += "Serving size not found, so per-serving values could not be converted to per 100 ${if (isLiquid) "ml" else "g"}."
                    }
                }
                LabelBasis.PER_PACK -> {
                    val packGrams = netQuantity ?: (servingGrams?.let { s -> servingsPerPack?.let { s * it } })
                    if (packGrams != null && packGrams > 0.0) {
                        per100Values = selectedValues.scaled(100.0 / packGrams)
                    } else {
                        warnings += "Per-pack values need the net quantity or serving size × servings per pack to convert to per 100 ${if (isLiquid) "ml" else "g"}."
                    }
                }
                LabelBasis.UNKNOWN -> {
                    if (selectedValues.hasAny()) {
                        per100Values = selectedValues
                        warnings += "Basis not detected — values were assumed to be per 100 ${if (isLiquid) "ml" else "g"}."
                    } else {
                        per100Values = null
                        warnings += "No nutrition values were recognised. Try a clearer, closer photo of the nutrition panel."
                    }
                }
            }
        }

        // ---- Validation and warnings -------------------------------------------
        val coreMissing = buildList {
            if (selectedValues.caloriesKcal == null) add("energy")
            if (selectedValues.proteinG == null) add("protein")
            if (selectedValues.carbsG == null) add("carbohydrate")
            if (selectedValues.fatG == null) add("fat")
        }
        if (coreMissing.isNotEmpty()) warnings += "Not found on the label: ${coreMissing.joinToString(", ")}."
        if (energyFromKj) warnings += "Energy was converted from kJ (÷ 4.184)."
        if (sodiumFromSalt) warnings += "Sodium was estimated from salt (salt ÷ 2.5)."
        if (netQuantity == null && servingsPerPack == null && servingGrams == null &&
            effectiveBasis != LabelBasis.PER_100G && effectiveBasis != LabelBasis.PER_100ML
        ) {
            warnings += "Serving details were not found on the label."
        }
        val selectedEnergyMissingUnit = rawValues.any { it.field == "energy" && it.basis == selectedKey && it.rawUnit == null }
        if (selectedEnergyMissingUnit) warnings += "Energy unit was not printed; the number was assumed to be kcal."

        val validationReport = NutritionValidationEngine.validate(
            ValidationInput(
                selectedValues = selectedValues,
                per100Values = per100Values,
                perServingValues = nutrientsByBasis[LabelBasis.PER_SERVING] ?: if (effectiveBasis == LabelBasis.PER_SERVING) selectedValues else null,
                perPackValues = nutrientsByBasis[LabelBasis.PER_PACK] ?: if (effectiveBasis == LabelBasis.PER_PACK) selectedValues else null,
                basis = effectiveBasis,
                isLiquid = isLiquid,
                servingGrams = servingGrams,
                servingsPerPack = servingsPerPack,
                netQuantity = netQuantity,
                dualColumns = dualColumns,
                energyFromKj = energyFromKj,
                sodiumFromSalt = sodiumFromSalt,
                saltG = selectedSalt,
                rawValues = rawValues,
                duplicateFields = duplicateMap,
                parseIssues = parserIssues,
                headerServingGrams = SERVING_PER_SERVE_PAREN.find(metadataText)?.groupValues?.get(1)?.toDoubleOrNull(),
            )
        )
        warnings += validationReport.warnings

        if (labelContainsNoNumbers(rawText) && normalizeUnicode(rawText).isNotBlank()) {
            warnings += "No clear nutrition numbers were recognised — try a closer, sharper photo or enter the values manually."
        }
        if (dualColumns) {
            warnings += "Two nutrition columns were detected (e.g. per 100 g and per serving); LeanTrack used the ${effectiveBasis.label} column. Compare with the label photo."
        }

        val energyMismatch = validationReport.issues.any { it.code == "macro_energy_mismatch" }
        val unusualCodes = setOf(
            "value_out_of_range", "sat_fat_gt_total", "trans_fat_gt_total", "sugar_gt_carbs",
            "added_sugar_gt_total", "negative_value", "trans_fat_suspicious", "duplicate_nutrient",
            "column_basis_mismatch", "invalid_serving_size", "invalid_package_weight",
            "serving_larger_than_pack", "invalid_servings_per_pack",
        )
        val unusual = validationReport.issues.any { it.code in unusualCodes && it.severity != ValidationSeverity.INFO }

        val uncertain = mutableSetOf<String>()
        if (selectedValues.caloriesKcal == null) uncertain += "energy"
        if (selectedValues.proteinG == null) uncertain += "protein"
        if (selectedValues.carbsG == null) uncertain += "carbs"
        if (selectedValues.fatG == null) uncertain += "fat"
        uncertain += validationReport.uncertainFields
        if (effectiveBasis == LabelBasis.PER_SERVING && servingGrams == null) uncertain += "serving_size"
        if (effectiveBasis == LabelBasis.PER_PACK && netQuantity == null &&
            (servingGrams == null || servingsPerPack == null)
        ) uncertain += "package_weight"

        val fieldsFound = listOf(
            selectedValues.caloriesKcal, selectedValues.proteinG, selectedValues.carbsG,
            selectedValues.fatG, selectedValues.saturatedFatG, selectedValues.fiberG,
            selectedValues.sugarG, selectedValues.sodiumMg,
        ).count { it != null }
        val coreFound = 4 - coreMissing.size
        val basisReliable = effectiveBasis != LabelBasis.UNKNOWN && per100Values != null
        val confidence = when {
            fieldsFound >= 5 && coreFound == 4 && basisReliable && !energyMismatch && !unusual && uncertain.isEmpty() -> "high"
            fieldsFound >= 4 && coreFound >= 3 && !unusual -> "medium"
            else -> "low"
        }

        val nutritionAsDetected = toNutrition(selectedValues)
        val nutritionPer100 = per100Values?.let { toNutrition(it) }

        return ParsedLabel(
            detectedBasis = effectiveBasis,
            nutritionAsDetected = nutritionAsDetected,
            nutritionPer100 = nutritionPer100,
            isLiquid = isLiquid,
            servingGrams = servingGrams,
            servingsPerPack = servingsPerPack,
            netQuantity = netQuantity,
            netUnit = netUnit,
            dualColumns = dualColumns,
            energyFromKj = energyFromKj,
            sodiumFromSalt = sodiumFromSalt,
            fieldsFound = fieldsFound,
            confidence = confidence,
            warnings = warnings.distinct(),
            suggestedName = guessProductName(rawText),
            rawText = rawText,
            detectedNutrients = selectedValues,
            addedSugarG = selectedValues.addedSugarG,
            transFatG = selectedValues.transFatG,
            saltG = selectedSalt,
            nutrientsByBasis = nutrientsByBasis,
            rawValues = rawValues,
            validationIssues = validationReport.issues,
            detectedKeywords = keywords.distinct(),
            uncertainFields = uncertain,
        )
    }

    private fun toNutrition(values: NutrientValues): Nutrition = Nutrition(
        caloriesKcal = values.caloriesKcal ?: 0.0,
        proteinG = values.proteinG ?: 0.0,
        carbsG = values.carbsG ?: 0.0,
        fatG = values.fatG ?: 0.0,
        saturatedFatG = values.saturatedFatG,
        fiberG = values.fiberG,
        sugarG = values.sugarG,
        sodiumMg = values.sodiumMg,
    )

    private fun rawFieldNameFor(field: NutrientField): String = when (field) {
        NutrientField.ENERGY -> "energy"
        NutrientField.PROTEIN -> "protein"
        NutrientField.CARBS -> "carbs"
        NutrientField.FAT -> "total_fat"
        NutrientField.SATURATED_FAT -> "saturated_fat"
        NutrientField.TRANS_FAT -> "trans_fat"
        NutrientField.FIBER -> "fiber"
        NutrientField.SUGAR -> "sugar_total"
        NutrientField.ADDED_SUGAR -> "added_sugar"
        NutrientField.SODIUM -> "sodium"
        NutrientField.SALT -> "salt"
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
        "package_weight" -> "package weight"
        else -> field
    }

    private fun labelContainsNoNumbers(raw: String): Boolean = !raw.any { it.isDigit() }

    private fun normalizeUnit(raw: String): String =
        if (raw.lowercase().startsWith("ml")) "ml" else "g"

    private fun fmt(value: Double): String =
        if (abs(value - value.toLong()) < 0.005) value.toLong().toString()
        else String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    // ---------------------------------------------------------------------------
    // Layout / OCR helpers
    // ---------------------------------------------------------------------------

    private data class PositionedLine(
        val order: Int,
        val line: OcrLine,
        val box: OcrRect?,
        val top: Float,
        val bottom: Float,
        val left: Float,
    )

    private fun buildRows(layout: OcrLayout): List<ParsedRow> {
        val lines = layout.allLines().filter { it.text.isNotBlank() || it.elements.any { e -> e.text.isNotBlank() } }
        if (lines.isEmpty()) return emptyList()
        val positioned = lines.mapIndexed { i, line ->
            val box = line.box?.takeIf { it.isUsable() } ?: line.elements.mapNotNull { it.box?.takeIf { b -> b.isUsable() } }
                .reduceOrNull { a, b -> a.union(b) }
            val height = box?.height?.takeIf { it > 0f } ?: 20f
            val top = box?.top ?: (i * 24f)
            PositionedLine(
                order = i,
                line = line,
                box = box,
                top = top,
                bottom = top + height,
                left = box?.left ?: 0f,
            )
        }.sortedWith(compareBy<PositionedLine>({ it.top }, { it.left }, { it.order }))

        val groups = mutableListOf<MutableList<PositionedLine>>()
        for (p in positioned) {
            val last = groups.lastOrNull()
            if (last != null) {
                val gTop = last.minOf { it.top }
                val gBottom = last.maxOf { it.bottom }
                val overlap = min(gBottom, p.bottom) - max(gTop, p.top)
                val minHeight = min(gBottom - gTop, p.bottom - p.top).coerceAtLeast(1f)
                if (overlap >= minHeight * 0.5f) {
                    last += p
                    continue
                }
            }
            groups += mutableListOf(p)
        }

        return groups.mapIndexed { rowIndex, group ->
            val ordered = group.sortedWith(compareBy<PositionedLine>({ it.left }, { it.order }))
            val sb = StringBuilder()
            val segments = mutableListOf<RowSegment>()
            var rowBox: OcrRect? = null
            for (p in ordered) {
                if (sb.isNotEmpty()) sb.append("   ")
                val elements = p.line.elements.filter { it.text.isNotBlank() }
                if (elements.isNotEmpty() && elements.all { it.box?.isUsable() == true }) {
                    elements.forEachIndexed { idx, el ->
                        if (idx > 0) sb.append("   ")
                        val start = sb.length
                        sb.append(el.text)
                        segments += RowSegment(el.text, start, el.box, p.box)
                    }
                } else {
                    val text = p.line.text.ifBlank { elements.joinToString(" ") { it.text } }
                    val start = sb.length
                    sb.append(text)
                    segments += RowSegment(text, start, p.box, p.box)
                }
                if (p.box != null) rowBox = rowBox?.union(p.box) ?: p.box
            }
            ParsedRow(
                index = rowIndex,
                lines = ordered.map { it.line },
                box = rowBox,
                segments = segments,
                text = sb.toString(),
            )
        }
    }

    private fun rangesOverlap(a: IntRange, b: IntRange): Boolean =
        a.first <= b.last && b.first <= a.last

    private fun collectHeaders(rows: List<ParsedRow>): List<HeaderColumn> {
        val result = mutableListOf<HeaderColumn>()
        rows.forEachIndexed { rowIdx, row ->
            val text = normalizeOcrDigitsSameLength(row.text)
            val found = mutableListOf<Pair<MatchResult, LabelBasis>>()
            PER_100.findAll(text).forEach { m ->
                val unit = normalizeUnit(m.groupValues[1])
                found += m to (if (unit == "ml") LabelBasis.PER_100ML else LabelBasis.PER_100G)
            }
            PER_SERVING.findAll(text).forEach { m -> found += m to LabelBasis.PER_SERVING }
            PER_PACK.findAll(text).forEach { m -> found += m to LabelBasis.PER_PACK }
            // Keep the longest non-overlapping matches (e.g. "per serve (30 g)" over a duplicate).
            val sorted = found.sortedWith(
                compareByDescending<Pair<MatchResult, LabelBasis>> { it.first.range.last - it.first.range.first }
                    .thenBy { it.first.range.first }
            )
            val kept = mutableListOf<Pair<MatchResult, LabelBasis>>()
            for (candidate in sorted) {
                if (kept.none { rangesOverlap(it.first.range, candidate.first.range) }) kept += candidate
            }
            kept.sortedBy { it.first.range.first }.forEachIndexed { colIdx, pair ->
                val match = pair.first
                val basis = pair.second
                val start = match.range.first
                val end = match.range.last + 1
                val left = row.xLeftForRange(start) ?: (start * 10f)
                val right = row.xRightForRange(end) ?: (end * 10f)
                result += HeaderColumn(
                    basis = basis,
                    left = min(left, right),
                    right = max(left, right),
                    center = (left + right) / 2f,
                    order = colIdx,
                    rowIndex = rowIdx,
                    rawText = match.value,
                )
            }
        }
        return result
    }

    private fun rowHasNutrientData(row: ParsedRow): Boolean {
        val matches = aliasMatches(row.text)
        if (matches.none { it.kind == MatchKind.NUTRIENT }) return false
        return row.text.any { it.isDigit() }
    }

    private fun excludedRanges(text: String): List<IntRange> {
        val normalized = normalizeOcrDigitsSameLength(text)
        val ranges = mutableListOf<IntRange>()
        listOf(
            PER_100, PER_SERVING, PER_PACK, SERVING_SIZE, SERVING_SIZE_PAREN,
            SERVING_EQUALS, SERVING_PER_SERVE_PAREN, SERVING_SIZE_ALT,
            SERVINGS_PER_PACK, NET_QTY,
        ).forEach { regex ->
            regex.findAll(normalized).forEach { ranges += it.range }
        }
        return ranges
    }

    private fun normalizeNumericSpacing(line: String): String =
        Regex("""(\d)\s*([.,])\s*(\d)""").replace(line, "$1$2$3")

    private fun normalizeOcrDigitsSameLength(text: String): String {
        val out = StringBuilder(text)
        SCAN_NUMBER.findAll(text).forEach { m ->
            var hasDigit = m.value.any { it.isDigit() }
            for (i in m.range) {
                val c = text[i]
                val replacement = when (c) {
                    'O', 'o' -> '0'
                    'I', 'l', '|' -> '1'
                    'S', 's' -> '5'
                    else -> null
                }
                if (replacement != null) {
                    out.setCharAt(i, replacement)
                    hasDigit = true
                }
            }
        }
        return out.toString()
    }

    private fun digitFixNumbers(line: String): String {
        val normalized = normalizeNumericSpacing(line)
        val out = StringBuilder()
        var cursor = 0
        var changed = false
        SCAN_NUMBER.findAll(normalized).forEach { m ->
            val parsed = sanitizeNumber(m.value, line) ?: return@forEach
            if (parsed.normalized != m.value) {
                out.append(normalized, cursor, m.range.first)
                out.append(parsed.normalized)
                cursor = m.range.last + 1
                changed = true
            }
        }
        if (!changed) return normalized
        out.append(normalized, cursor, normalized.length)
        return out.toString()
    }

    private val SCAN_NUMBER = Regex(
        """(?<![A-Za-z0-9])(?=[0-9OoIl|Ss.,]*[0-9])([0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)*)"""
    )

    private fun sanitizeNumber(raw: String, context: String): NormalizedNumber? {
        val original = raw
        var s = raw
        var corrected = false
        val mapped = buildString {
            for (c in s) {
                val r = when (c) {
                    'O', 'o' -> { corrected = true; '0' }
                    'I', 'l', '|' -> { corrected = true; '1' }
                    'S', 's' -> { corrected = true; '5' }
                    else -> c
                }
                append(r)
            }
        }
        s = mapped
        if (s.none { it.isDigit() }) return null
        val notes = mutableListOf<String>()
        if (corrected) notes += "OCR digit confusion corrected."
        var uncertain = corrected || original.any { it in "Ss" }
        if (original.any { it in "Ss" }) uncertain = true

        val dotCount = s.count { it == '.' }
        val commaCount = s.count { it == ',' }
        var decimal: String = s
        when {
            dotCount >= 1 && commaCount >= 1 -> {
                val lastDot = s.lastIndexOf('.')
                val lastComma = s.lastIndexOf(',')
                val decimalSep = if (lastDot > lastComma) '.' else ','
                decimal = buildString {
                    for (i in s.indices) {
                        val c = s[i]
                        when {
                            c == decimalSep -> append('.')
                            c == '.' || c == ',' -> Unit
                            else -> append(c)
                        }
                    }
                }
            }
            dotCount > 1 || commaCount > 1 -> {
                notes += "Multiple decimal separators — value is ambiguous."
                uncertain = true
                val lastSep = s.indexOfLast { it == '.' || it == ',' }
                val digitsAfter = s.length - lastSep - 1
                decimal = if (digitsAfter in 1..2) {
                    s.substring(0, lastSep).filter { it.isDigit() } + "." + s.substring(lastSep + 1).filter { it.isDigit() }
                } else {
                    s.filter { it.isDigit() }
                }
            }
            commaCount == 1 -> {
                val idx = s.indexOf(',')
                val before = s.substring(0, idx)
                val after = s.substring(idx + 1)
                decimal = if (after.length <= 2 || before == "0" || before.isEmpty()) {
                    "$before.$after"
                } else {
                    // "1,200" is more likely thousands grouping.
                    before + after
                }
            }
            else -> decimal = s
        }
        if (decimal.count { it == '.' } > 1) {
            notes += "Unreadable decimal number."
            return NormalizedNumber(Double.NaN, original, true, notes, corrected)
        }
        // A multi-digit integer starting with zero (e.g. "001" or "01") is almost certainly a
        // printed decimal whose point was lost in OCR. Never silently turn it into 1 or 5;
        // interpret it as 0.01 / 0.1 and keep it flagged for confirmation.
        if (!decimal.contains('.') && decimal.length > 1 && decimal.startsWith("0")) {
            val interpreted = "0." + decimal.drop(1)
            val interpretedValue = interpreted.toDoubleOrNull()
            if (interpretedValue != null && interpretedValue.isFinite()) {
                uncertain = true
                notes += "Leading zero may indicate a missed decimal point; read as $interpreted, not ${decimal.trimStart('0').ifEmpty { "0" }} — confirm against the label."
                return NormalizedNumber(interpretedValue, interpreted, true, notes, corrected)
            }
        }
        val value = decimal.toDoubleOrNull()
        if (value == null || !value.isFinite()) {
            notes += "Could not read as a number."
            return NormalizedNumber(Double.NaN, decimal, true, notes, corrected)
        }
        return NormalizedNumber(value, decimal, uncertain, notes, corrected)
    }

    private fun unitKind(raw: String?): UnitKind {
        val u = raw?.lowercase()?.trim() ?: return UnitKind.NONE
        return when {
            u == "kcal" || u == "kcal" || u == "k.cal" || u == "cal" || u == "cals" ||
                u == "calorie" || u == "calories" -> UnitKind.KCAL
            u == "kj" || u == "k.j" || u.startsWith("kilojoule") -> UnitKind.KJ
            u == "mg" || u.startsWith("milligram") -> UnitKind.MG
            u == "g" || u == "gm" || u == "gms" || u.startsWith("gram") -> UnitKind.G
            u == "ml" || u.startsWith("millilit") -> UnitKind.ML
            u == "%" -> UnitKind.PERCENT
            else -> UnitKind.OTHER
        }
    }

    private fun extractAllTokens(row: ParsedRow, excluded: List<IntRange>): List<NumberToken> {
        val text = normalizeOcrDigitsSameLength(row.text)
        // normalizeOcrDigitsSameLength only maps characters inside numeric tokens; lengths match.
        val raw = mutableListOf<NumberToken>()
        var searchFrom = 0
        while (searchFrom < text.length) {
            val m = SCAN_NUMBER.find(text, searchFrom) ?: break
            val start = m.range.first
            val endNumber = m.range.last + 1
            searchFrom = max(endNumber, start + 1)

            val afterRaw = row.text.substring(endNumber)
            val leadingWs = afterRaw.takeWhile { it == ' ' || it == '\t' }
            val afterTrim = afterRaw.drop(leadingWs.length)
            val unitMatch = POST_UNIT.find(afterTrim)
            var rawUnit: String? = unitMatch?.value
            var unitEnd = endNumber
            var unitBefore = false
            if (unitMatch != null) {
                unitEnd = endNumber + leadingWs.length + unitMatch.value.length
            } else {
                val before = row.text.substring(max(0, start - 14), start)
                val beforeClean = before.trimEnd()
                if (Regex("""(?:\(|\[)?\s*k\.?j\s*(?:\)|\])?$""", RegexOption.IGNORE_CASE).containsMatchIn(beforeClean)) {
                    rawUnit = "kJ"
                    unitBefore = true
                } else if (Regex("""(?:\(|\[)?\s*k\.?cal\s*(?:\)|\])?$""", RegexOption.IGNORE_CASE).containsMatchIn(beforeClean)) {
                    rawUnit = "kcal"
                    unitBefore = true
                } else if (Regex("""(?:\(|\[)?\s*mg\s*(?:\)|\])?$""", RegexOption.IGNORE_CASE).containsMatchIn(beforeClean)) {
                    rawUnit = "mg"
                    unitBefore = true
                }
            }
            searchFrom = max(searchFrom, unitEnd)

            val overlapsExcluded = excluded.any { r ->
                start <= r.last && unitEnd - 1 >= r.first
            }
            if (overlapsExcluded) continue

            val rawNumber = row.text.substring(start, endNumber)
            val unit = unitKind(rawUnit)
            val parsed = sanitizeNumber(rawNumber, row.text)
            val value = parsed?.takeIf { !it.value.isNaN() }?.value
            raw += NumberToken(
                value = value,
                unit = unit,
                rawToken = row.text.substring(start, unitEnd).trim(),
                rawNumber = rawNumber,
                rawUnit = rawUnit,
                start = start,
                end = unitEnd,
                xCenter = row.xCenterForRange(start, unitEnd),
                uncertain = parsed?.uncertain ?: true,
                notes = parsed?.notes.orEmpty(),
                correctedOcr = parsed?.correctedOcr ?: false,
                unitBefore = unitBefore,
            )
        }

        // Detect split decimal numbers such as "0 01 g" (often a lost decimal point in OCR) and
        // merge them as an uncertain 0.01 g rather than ever silently reading 1 g.
        val merged = mutableListOf<NumberToken>()
        var i = 0
        while (i < raw.size) {
            val cur = raw[i]
            val next = raw.getOrNull(i + 1)
            val curDigits = cur.rawNumber?.let { normalizeOcrDigitsSameLength(it) }
            val nextNumber = next?.rawNumber?.let { normalizeOcrDigitsSameLength(it) }
            if (cur.unit == UnitKind.NONE && curDigits == "0" && cur.value == 0.0 &&
                next != null && nextNumber != null && Regex("""0\d+""").matches(nextNumber) &&
                next.value != null && row.text.substring(cur.end, next.start).all { it == ' ' || it == '.' || it == ',' }
            ) {
                val combinedDigits = nextNumber
                val value = sanitizeNumber("0.$combinedDigits", row.text)?.value
                if (value != null && !value.isNaN()) {
                    merged += next.copy(
                        value = value,
                        rawToken = row.text.substring(cur.start, next.end).trim(),
                        rawNumber = "0.$combinedDigits",
                        start = cur.start,
                        end = next.end,
                        uncertain = true,
                        notes = (next.notes + "Possible split decimal (for example 0 01 g); read as 0.$combinedDigits g — confirm against the label.").distinct(),
                    )
                    i += 2
                    continue
                }
            }
            merged += cur
            i += 1
        }
        return merged
    }

    private fun aliasMatches(text: String): List<AliasMatch> {
        val out = mutableListOf<AliasMatch>()
        NUTRIENT_ALIAS_REGEX.findAll(text).forEach { m ->
            val raw = m.value
            val lower = raw.lowercase()
            val before = if (m.range.first >= 5) text.substring(max(0, m.range.first - 10), m.range.first).lowercase() else ""
            val field: NutrientField? = when {
                lower.startsWith("added") -> NutrientField.ADDED_SUGAR
                lower.startsWith("saturat") || lower.startsWith("sat") || lower == "sfa" -> NutrientField.SATURATED_FAT
                lower.startsWith("trans") || lower == "tfa" -> NutrientField.TRANS_FAT
                lower.startsWith("polyunsat") || lower.startsWith("monounsat") ||
                    lower.startsWith("cholesterol") || lower.startsWith("interesterified") ||
                    lower.startsWith("omega") -> null
                lower.startsWith("dietary") || lower.startsWith("crude") ||
                    lower.startsWith("fibre") || lower.startsWith("fiber") -> NutrientField.FIBER
                lower.startsWith("protein") -> NutrientField.PROTEIN
                lower.startsWith("total carb") || lower.startsWith("carb") -> NutrientField.CARBS
                lower.startsWith("total sugar") || lower.startsWith("sugar") || lower == "sucrose" -> NutrientField.SUGAR
                lower == "sodium" -> NutrientField.SODIUM
                lower == "salt" -> NutrientField.SALT
                lower.startsWith("energy") || lower.startsWith("calorific") || lower.startsWith("calorie") -> NutrientField.ENERGY
                lower.startsWith("total fat") || lower == "fat" || lower == "fats" -> NutrientField.FAT
                else -> null
            }
            var kind = if (field == null) MatchKind.IGNORED else MatchKind.NUTRIENT
            if (field == NutrientField.ENERGY && Regex("""(?:derived\s+)?from\s+$""", RegexOption.IGNORE_CASE).containsMatchIn(before)) {
                kind = MatchKind.IGNORED
            }
            if (field == NutrientField.FAT && Regex("""(?:derived\s+)?from\s+$""", RegexOption.IGNORE_CASE).containsMatchIn(before)) {
                kind = MatchKind.IGNORED
            }
            out += AliasMatch(field, m.range, raw, kind)
        }
        return out
    }

    private fun normalizeUnicode(raw: String): String = raw
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\u00A0', ' ')
        .replace("\u200B", "")
        .replace('–', '-')
        .replace('—', '-')
        .replace('−', '-')

    private val HEADER_NOISE = listOf(
        "nutrition", "nutritional", "serving", "per 100", "per serve", "amount", "typical", "ingredients",
        "energy", "protein", "carbohydrate", "fat", "sugar", "sodium", "salt", "fibre", "fiber", "values",
        "contains", "net ", "best before", "manufactured", "marketed", "fssai", "customer care",
        "calorie", "kcal", "kj", "amount per", "total ",
    )

    private fun guessProductName(raw: String): String? {
        val lines = raw.replace("\r\n", "\n").split('\n').map { it.trim() }.filter { it.length >= 3 }
        for (line in lines.take(8)) {
            val lower = line.lowercase()
            if (HEADER_NOISE.any { lower.contains(it) }) continue
            val letters = line.count { it.isLetter() }
            if (letters < 3 || letters < line.length * 0.5) continue
            if (line.length > 60) continue
            return line
        }
        return null
    }
}
