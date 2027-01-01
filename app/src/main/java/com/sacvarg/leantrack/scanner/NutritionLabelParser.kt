package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Nutrition
import kotlin.math.abs

enum class LabelBasis(val label: String) {
    PER_100G("per 100 g"),
    PER_100ML("per 100 ml"),
    PER_SERVING("per serving"),
    PER_PACK("per pack"),
    UNKNOWN("unknown basis"),
}

/**
 * Result of parsing an Indian nutrition label. All values are normalised to per 100 g / 100 ml
 * whenever a serving size, net quantity or explicit per-100 header made that possible.
 */
data class ParsedLabel(
    val detectedBasis: LabelBasis = LabelBasis.UNKNOWN,
    /** Values as printed on the label (in the detected basis). */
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
    /** Field keys whose OCR value is missing or looks uncertain and deserves review. */
    val uncertainFields: Set<String> = emptySet(),
) {
    /** Food basis string for storage ("per_100g" or "per_100ml"). */
    val foodBasis: String get() = if (isLiquid) "per_100ml" else "per_100g"
    val basisUnit: String get() = if (isLiquid) "ml" else "g"
}

/**
 * Pure-Kotlin parser for nutrition facts panels (used after on-device ML Kit OCR).
 *
 * Handles labels declared per 100 g / 100 ml / per serving / per pack, dual "per 100 g | per
 * serve" columns, kcal and kJ energy, sodium in mg or g, and sodium estimated from salt
 * (sodium mg = salt g × 400). It never guesses missing nutrients: they stay null and the
 * confidence drops with explanatory warnings.
 */
object NutritionLabelParser {
    private const val KJ_PER_KCAL = 4.184
    private const val SODIUM_MG_PER_G_SALT = 400.0

    private val PER_100 = Regex("""per\s*100\s*(g|gm|gms|grams?|ml)\b""", RegexOption.IGNORE_CASE)
    private val PER_SERVING = Regex("""per\s*(serving|serve|portion)\b""", RegexOption.IGNORE_CASE)
    private val PER_PACK = Regex("""(?<!servings )per\s*(pack|package|pouch|bottle|sachet)\b""", RegexOption.IGNORE_CASE)
    private val SERVING_SIZE = Regex(
        """serv(?:ing)?s?\s*(?:size)?\s*[:\-]?\s*(?:approx\.?\s*)?(?:1\s*)?(\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVING_SIZE_ALT = Regex("""(\d+(?:\.\d+)?)\s*(g|gm|gms|ml)\s*per\s*(?:serving|serve)\b""", RegexOption.IGNORE_CASE)
    private val SERVING_SIZE_PAREN = Regex(
        """serv(?:ing)?s?\s*size[^\n]*?\((\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVING_PER_SERVE_PAREN = Regex(
        """per\s*(?:serve|serving)\s*\((\d+(?:\.\d+)?)\s*(g|gm|gms|grams?|ml)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val SERVINGS_PER_PACK = Regex(
        """servings?\s*per\s*(?:pack|container|package|box|pouch|bottle|jar)\s*[:\-]?\s*(?:approx\.?\s*)?(\d+(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE,
    )
    private val NET_QTY = Regex(
        """net\s*(?:qty|quantity|content|wt\.?|weight|vol\.?|volume)?\s*[:\-]?\s*(\d+(?:\.\d+)?)\s*(kg|g|gm|gms|grams?|ml|l|litre|liter|litres|liters)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMBER_TOKEN = Regex(
        """(\d+(?:\.\d+)?)\s*(kcal|kj|mg|gm|gms|grams?|g|ml|millilitres?|milliliters?|%)?""",
        RegexOption.IGNORE_CASE,
    )
    private val PER_100_IN_LINE = Regex("""per\s*100\s*(?:g|gm|gms|grams?|ml)\b""", RegexOption.IGNORE_CASE)
    private val PER_SERVING_IN_LINE = Regex("""per\s*(?:serving|serve|portion)\b""", RegexOption.IGNORE_CASE)

    private data class NumberToken(val value: Double, val unit: String)

    fun parse(rawText: String): ParsedLabel {
        val warnings = mutableListOf<String>()
        val text = preprocess(rawText)
        val lower = text.lowercase()
        val lines = lower.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

        // ---- Serving / pack metadata ------------------------------------------
        val servingMatch = SERVING_SIZE.find(text) ?: SERVING_SIZE_PAREN.find(text)
            ?: SERVING_PER_SERVE_PAREN.find(text) ?: SERVING_SIZE_ALT.find(text)
        var servingGrams: Double? = servingMatch?.let { toDouble(it.groupValues[1]) }
        var servingUnit: String? = servingMatch?.let { normalizeUnit(it.groupValues[2]) }
        val detectedServing = servingGrams
        if (detectedServing != null && detectedServing <= 0) {
            servingGrams = null
            servingUnit = null
        }
        val servingsPerPack = SERVINGS_PER_PACK.find(text)?.groupValues?.get(1)?.let { toDouble(it) }?.toInt()?.takeIf { it > 0 }

        val netMatch = NET_QTY.find(text)
        var netQuantity: Double? = null
        var netUnit: String? = null
        if (netMatch != null) {
            val rawUnit = netMatch.groupValues[2].lowercase()
            val v = toDouble(netMatch.groupValues[1]) ?: 0.0
            netQuantity = when {
                rawUnit == "kg" -> v * 1000.0
                rawUnit == "l" || rawUnit.startsWith("litre") || rawUnit.startsWith("liter") -> v * 1000.0
                else -> v
            }
            netUnit = when {
                rawUnit == "ml" || rawUnit == "l" || rawUnit.startsWith("litre") || rawUnit.startsWith("liter") -> "ml"
                else -> "g"
            }
        }

        // ---- Basis detection ---------------------------------------------------
        val per100Match = PER_100.find(text)
        val per100Unit = per100Match?.groupValues?.get(1)?.let { normalizeUnit(it) }
        val perServingMatch = PER_SERVING.find(text)
        val perPackMatch = PER_PACK.find(text)

        // Dual-column headers ("per 100 g | per serve") only count when the two headings appear on
        // the same header line, or both within the first 250 characters of the label. A stray
        // "per 100 g" in the footer of a per-serving label must not flip the column choice.
        val combinedHeader = lines.find { l ->
            PER_100.containsMatchIn(l) && (PER_SERVING.containsMatchIn(l) || PER_PACK.containsMatchIn(l))
        }
        val dualColumns: Boolean
        val per100First: Boolean
        if (combinedHeader != null) {
            dualColumns = true
            val a = PER_100.find(combinedHeader)!!.range.first
            val b = (PER_SERVING.find(combinedHeader) ?: PER_PACK.find(combinedHeader))!!.range.first
            per100First = a < b
        } else {
            val head = text.take(250)
            val a = PER_100.find(head)
            val b = PER_SERVING.find(head) ?: PER_PACK.find(head)
            if (a != null && b != null) {
                dualColumns = true
                per100First = a.range.first < b.range.first
            } else {
                dualColumns = false
                per100First = true
            }
        }
        val detectedBasis = when {
            per100Match != null -> if (per100Unit == "ml") LabelBasis.PER_100ML else LabelBasis.PER_100G
            perServingMatch != null -> LabelBasis.PER_SERVING
            perPackMatch != null -> LabelBasis.PER_PACK
            else -> LabelBasis.UNKNOWN
        }

        // ---- Nutrient extraction ------------------------------------------------
        var energyKcal: Double? = null
        var energyFromKj = false

        var protein: Double? = null
        var carbs: Double? = null
        var fat: Double? = null
        var saturated: Double? = null
        var transFat: Double? = null
        var fiber: Double? = null
        var sugar: Double? = null
        var sugarFromAdded = false
        var addedSugar: Double? = null
        var sodiumMg: Double? = null
        var sodiumFromSalt = false

        fun pick(tokens: List<NumberToken>): Double? {
            if (tokens.isEmpty()) return null
            val index = if (dualColumns && tokens.size >= 2) (if (per100First) 0 else 1) else 0
            return tokens.getOrNull(index)?.value
        }

        for (line in lines) {
            if (line.contains("energy") || line.contains("calorie") || line.contains("kcal")) {
                if (energyKcal == null && !line.contains("from fat")) {
                    val cleaned = stripPerPhrases(line)
                    val tokens = numberOf(cleaned)
                    val kcalTokens = tokens.filter { it.unit == "kcal" }
                    val kjTokens = tokens.filter { it.unit == "kj" }
                    val plain = tokens.filter { it.unit == "" }
                    if (kcalTokens.isNotEmpty()) {
                        energyKcal = pick(kcalTokens)
                    } else if (kjTokens.isNotEmpty()) {
                        energyKcal = pick(kjTokens)?.div(KJ_PER_KCAL)
                        energyFromKj = true
                    } else if (line.contains("kj") && plain.isNotEmpty()) {
                        // Unit printed before the number, e.g. "Energy (kJ) 500".
                        energyKcal = pick(plain)?.div(KJ_PER_KCAL)
                        energyFromKj = true
                    } else if (plain.isNotEmpty()) {
                        energyKcal = pick(plain)
                        warnings += "Energy unit was not printed; the number was assumed to be kcal."
                    }
                }
                // A "energy ... kcal" line never contains macros on typical labels.
                continue
            }

            when {
                line.contains("saturat") -> {
                    if (saturated == null && !line.contains("trans")) saturated = pick(gramTokens(stripPerPhrases(line)))
                }
                line.contains("trans") -> {
                    if (transFat == null && !line.contains("saturated")) transFat = pick(gramTokens(stripPerPhrases(line)))
                }
                line.contains("polyunsat") || line.contains("monounsat") ||
                    line.contains("omega") || line.contains("cholesterol") -> Unit
                line.contains("sodium") -> {
                    if (sodiumMg == null) {
                        val tokens = numberOf(stripPerPhrases(line))
                        val mgTokens = tokens.filter { it.unit == "mg" }
                        val gTokens = tokens.filter { it.unit == "g" }
                        sodiumMg = when {
                            mgTokens.isNotEmpty() -> pick(mgTokens)
                            gTokens.isNotEmpty() -> pick(gTokens)?.times(1000.0)
                            else -> pick(tokens.filter { it.unit == "" })
                        }
                        sodiumFromSalt = false
                    }
                }
                line.contains("salt") && !line.contains("unsalted") -> {
                    if (sodiumMg == null) {
                        val tokens = numberOf(stripPerPhrases(line))
                        val gTokens = tokens.filter { it.unit == "g" }
                        val mgTokens = tokens.filter { it.unit == "mg" }
                        val saltG = when {
                            mgTokens.isNotEmpty() -> pick(mgTokens)?.div(1000.0)
                            gTokens.isNotEmpty() -> pick(gTokens)
                            else -> pick(tokens.filter { it.unit == "" })
                        }
                        if (saltG != null) {
                            sodiumMg = saltG * SODIUM_MG_PER_G_SALT
                            sodiumFromSalt = true
                        }
                    }
                }
                line.contains("fibre") || line.contains("fiber") -> {
                    if (fiber == null) fiber = pick(gramTokens(stripPerPhrases(line)))
                }
                line.contains("protein") -> {
                    if (protein == null) protein = pick(gramTokens(stripPerPhrases(line)))
                }
                line.contains("sugar") || line.contains("sucrose") -> {
                    val added = line.contains("added")
                    val value = pick(gramTokens(stripPerPhrases(line)))
                    if (value != null) {
                        if (added) {
                            if (addedSugar == null) addedSugar = value
                            if (sugar == null) {
                                sugar = value
                                sugarFromAdded = true
                            }
                        } else if (sugar == null || sugarFromAdded) {
                            sugar = value
                            sugarFromAdded = false
                        }
                    }
                }
                line.contains("carbohydrate") || line.contains("carbs") || line.contains("carb.") -> {
                    if (carbs == null) carbs = pick(gramTokens(stripPerPhrases(line)))
                }
                line.contains("fat") -> {
                    if (fat == null) fat = pick(gramTokens(stripPerPhrases(line)))
                }
            }
        }
        // A label may print only "Salt" in the nutrition table — already handled above.

        val asDetected = Nutrition(
            caloriesKcal = energyKcal ?: 0.0,
            proteinG = protein ?: 0.0,
            carbsG = carbs ?: 0.0,
            fatG = fat ?: 0.0,
            saturatedFatG = saturated,
            fiberG = fiber,
            sugarG = sugar,
            sodiumMg = sodiumMg,
        )

        // ---- Determine liquid vs solid ------------------------------------------
        val isLiquid = per100Unit == "ml" ||
            (per100Unit == null && detectedBasis != LabelBasis.PER_100G && (
                servingUnit == "ml" || (servingUnit == null && netUnit == "ml")
                )) ||
            (per100Match == null && detectedBasis == LabelBasis.UNKNOWN && servingUnit == "ml")

        // ---- Convert to per 100 g / ml ------------------------------------------
        var per100: Nutrition? = null
        var servingGramsFor100: Double? = servingGrams
        when (detectedBasis) {
            LabelBasis.PER_100G, LabelBasis.PER_100ML -> per100 = asDetected
            LabelBasis.PER_SERVING -> {
                if (servingGrams != null && servingGrams > 0) {
                    per100 = asDetected.scaled(100.0 / servingGrams)
                } else {
                    warnings += "Serving size not found, so per-serving values could not be converted to per 100 ${if (isLiquid) "ml" else "g"}."
                }
            }
            LabelBasis.PER_PACK -> {
                val packGrams = netQuantity ?: (servingGrams?.let { s -> servingsPerPack?.let { s * it } })
                if (packGrams != null && packGrams > 0) {
                    per100 = asDetected.scaled(100.0 / packGrams)
                    if (servingGrams == null && netMatch == null) servingGramsFor100 = null
                } else {
                    warnings += "Per-pack values need the net quantity or serving size × servings per pack to convert to per 100 ${if (isLiquid) "ml" else "g"}."
                }
            }
            LabelBasis.UNKNOWN -> {
                val anyValue = listOf(energyKcal, protein, carbs, fat, saturated, fiber, sugar, sodiumMg).any { it != null }
                per100 = if (anyValue) asDetected else null
                if (anyValue) {
                    warnings += "Basis not detected — values were assumed to be per 100 ${if (isLiquid) "ml" else "g"}."
                } else {
                    warnings += "No nutrition values were recognised. Try a clearer, closer photo of the nutrition panel."
                }
            }
        }

        // ---- Validation, warnings and confidence --------------------------------
        val coreMissing = buildList {
            if (energyKcal == null) add("energy")
            if (protein == null) add("protein")
            if (carbs == null) add("carbohydrate")
            if (fat == null) add("fat")
        }
        if (coreMissing.isNotEmpty()) warnings += "Not found on the label: ${coreMissing.joinToString(", ")}."
        if (energyFromKj) warnings += "Energy was converted from kJ (÷ 4.184)."
        if (sodiumFromSalt) warnings += "Sodium was estimated from salt (salt ÷ 2.5)."
        if (netQuantity == null && servingsPerPack == null && servingGrams == null && detectedBasis != LabelBasis.PER_100G && detectedBasis != LabelBasis.PER_100ML) {
            warnings += "Serving details were not found on the label."
        }

        val macroKcal = 4.0 * (protein ?: 0.0) + 4.0 * (carbs ?: 0.0) + 9.0 * (fat ?: 0.0)
        var energyMismatch = false
        if (energyKcal != null && energyKcal >= 40 && protein != null && carbs != null && fat != null && macroKcal > 0) {
            val deviation = abs(macroKcal - energyKcal) / energyKcal
            if (deviation > 0.35) {
                energyMismatch = true
                warnings += "Printed energy (${fmt(energyKcal)} kcal) differs from the macronutrient estimate (${fmt(macroKcal)} kcal) — this can happen with fibre or sugar alcohols, but double-check the values."
            }
        }
        val uncertain = mutableSetOf<String>()
        if (energyKcal == null) uncertain += "energy"
        if (protein == null) uncertain += "protein"
        if (carbs == null) uncertain += "carbs"
        if (fat == null) uncertain += "fat"
        if (energyMismatch) uncertain += "energy"
        var unusual = false
        fun checkRange(name: String, key: String, value: Double?, max: Double) {
            if (value != null && (value < 0 || value > max)) {
                unusual = true
                uncertain += key
                warnings += "$name looks unusual (${fmt(value)}) — please check."
            }
        }
        checkRange("Energy", "energy", energyKcal, 900.0)
        checkRange("Protein", "protein", protein, 100.0)
        checkRange("Carbohydrate", "carbs", carbs, 100.0)
        checkRange("Fat", "fat", fat, 100.0)
        checkRange("Saturated fat", "saturated_fat", saturated, 100.0)
        checkRange("Trans fat", "trans_fat", transFat, 100.0)
        checkRange("Fibre", "fiber", fiber, 100.0)
        checkRange("Sugar", "sugar", sugar, 100.0)
        checkRange("Added sugar", "added_sugar", addedSugar, 100.0)
        if (saturated != null && fat != null && saturated > fat + 0.6) {
            unusual = true
            uncertain += "saturated_fat"
            warnings += "Saturated fat is higher than total fat — check the values."
        }
        if (labelContainsNoNumbers(rawText) && text.isNotBlank()) {
            warnings += "No clear nutrition numbers were recognised — try a closer, sharper photo or enter the values manually."
        }
        if (dualColumns) {
            warnings += "Two nutrition columns were detected (e.g. per 100 g and per serving); LeanTrack read the ${if (per100First) "first (per 100)" else "second (per serving)"} column. Compare with the label photo."
        }

        val fieldsFound = listOf(energyKcal, protein, carbs, fat, saturated, fiber, sugar, sodiumMg).count { it != null }
        val coreFound = 4 - coreMissing.size
        val basisReliable = detectedBasis != LabelBasis.UNKNOWN && per100 != null
        val confidence = when {
            fieldsFound >= 5 && coreFound == 4 && basisReliable && !energyMismatch && !unusual -> "high"
            fieldsFound >= 4 && coreFound >= 3 && !unusual -> "medium"
            else -> "low"
        }

        return ParsedLabel(
            detectedBasis = detectedBasis,
            nutritionAsDetected = asDetected,
            nutritionPer100 = per100,
            isLiquid = isLiquid,
            servingGrams = servingGramsFor100,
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
            detectedNutrients = NutrientValues(
                caloriesKcal = energyKcal,
                proteinG = protein,
                carbsG = carbs,
                fatG = fat,
                saturatedFatG = saturated,
                transFatG = transFat,
                fiberG = fiber,
                sugarG = sugar,
                addedSugarG = addedSugar,
                sodiumMg = sodiumMg,
            ),
            addedSugarG = addedSugar,
            transFatG = transFat,
            uncertainFields = uncertain,
        )
    }

    private fun labelContainsNoNumbers(raw: String): Boolean = !raw.any { it.isDigit() }

    // ---------------------------------------------------------------------------

    private fun preprocess(raw: String): String {
        var s = raw.replace("\r\n", "\n").replace('\r', '\n')
            .replace("\u00A0", " ").replace("\u200B", "")
            .replace('–', '-').replace('—', '-').replace('−', '-')
        // OCR digit fixes: O/l/I between digits.
        s = Regex("""(?<=\d)[oO](?=\.?\d)""").replace(s, "0")
        s = Regex("""(?<=\d)[lI|](?=\.?\d)""").replace(s, "1")
        // Decimal comma "1,5" -> "1.5" (only when exactly one/two digits follow and no thousands group).
        s = Regex("""(\d),(\d{1,2})(?!\d)""").replace(s, "$1.$2")
        // Put "of which ..." onto its own line so sub-nutrients parse independently.
        s = Regex("""\s+of\s+which\s+""", RegexOption.IGNORE_CASE).replace(s, "\nof which ")
        // Normalise common unit spellings and casing for kcal/kJ.
        s = Regex("""\bk\.?cal\b""", RegexOption.IGNORE_CASE).replace(s, "kcal")
        s = Regex("""\bcalories\b""", RegexOption.IGNORE_CASE).replace(s, "calories")
        return s
    }

    private fun stripPerPhrases(line: String): String {
        var s = PER_100_IN_LINE.replace(line, " ")
        s = PER_SERVING_IN_LINE.replace(s, " ")
        s = Regex("""per\s*100\s*ml\b""", RegexOption.IGNORE_CASE).replace(s, " ")
        return s
    }

    private fun numberOf(line: String): List<NumberToken> {
        // Remove "of which", "approx.", percentages are kept then filtered out by unit "%".
        return NUMBER_TOKEN.findAll(line).mapNotNull { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val unitRaw = m.groupValues[2].lowercase()
            val unit = when {
                unitRaw == "kcal" -> "kcal"
                unitRaw == "kj" -> "kj"
                unitRaw == "mg" -> "mg"
                unitRaw == "%" -> "%"
                unitRaw == "ml" || unitRaw.startsWith("millilit") -> "ml"
                unitRaw == "g" || unitRaw == "gm" || unitRaw == "gms" || unitRaw.startsWith("gram") -> "g"
                else -> ""
            }
            NumberToken(value, unit)
        }.filter { it.unit != "%" }.toList()
    }

    private fun gramTokens(line: String): List<NumberToken> {
        val all = numberOf(line)
        val g = all.filter { it.unit == "g" }
        return if (g.isNotEmpty()) g else all.filter { it.unit == "" }
    }

    private fun normalizeUnit(raw: String): String =
        if (raw.lowercase().startsWith("ml")) "ml" else "g"

    private fun toDouble(raw: String): Double? = raw.trim().toDoubleOrNull()

    private fun fmt(value: Double): String =
        if (abs(value - value.toLong()) < 0.005) value.toLong().toString() else String.format(java.util.Locale.US, "%.1f", value)

    private val HEADER_NOISE = listOf(
        "nutrition", "nutritional", "serving", "per 100", "per serve", "amount", "typical", "ingredients",
        "energy", "protein", "carbohydrate", "fat", "sugar", "sodium", "salt", "fibre", "fiber", "values",
        "contains", "net ", "best before", "manufactured", "marketed", "fssai", "customer care",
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
