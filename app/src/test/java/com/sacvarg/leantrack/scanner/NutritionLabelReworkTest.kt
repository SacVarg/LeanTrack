package com.sacvarg.leantrack.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Regression tests for the OCR preprocessing / spatial parser / validation rework. They run as
 * plain JVM unit tests (no Android framework), using representative nutrition-label fixtures.
 */
class NutritionLabelReworkTest {

    private fun fixture(name: String): String =
        javaClass.getResourceAsStream("/fixtures/$name")?.bufferedReader()?.use { it.readText() }
            ?: error("Missing test fixture: $name")

    @Test
    fun `indian label keeps decimals, added sugar, trans fat, salt and sodium separate`() {
        val label = NutritionLabelParser.parse(fixture("indian_per100.txt"))
        assertEquals(LabelBasis.PER_100G, label.detectedBasis)
        assertEquals(30.0, label.servingGrams!!, 0.001)
        assertEquals(10, label.servingsPerPack)
        val n = label.nutritionPer100!!
        assertEquals(520.0, n.caloriesKcal, 0.001)
        assertEquals(8.5, n.proteinG, 0.001)
        assertEquals(62.0, n.carbsG, 0.001)
        assertEquals(22.0, n.sugarG!!, 0.001)
        assertEquals(26.0, n.fatG, 0.001)
        assertEquals(12.0, n.saturatedFatG!!, 0.001)
        assertEquals(0.01, label.transFatG!!, 0.0001)
        assertEquals(3.2, n.fiberG!!, 0.001)
        assertEquals(400.0, n.sodiumMg!!, 0.001)
        assertEquals(1.0, label.saltG!!, 0.001)
        assertFalse(label.sodiumFromSalt)
        assertNull(label.addedSugarG)
        assertEquals("high", label.confidence)
        assertFalse(label.rawValues.any { it.rawText.contains("kcal kcal") })
    }

    @Test
    fun `chocolate label converts kJ alongside kcal and derives sodium only from salt`() {
        val label = NutritionLabelParser.parse(fixture("chocolate.txt"))
        val n = label.nutritionPer100!!
        assertEquals(550.0, n.caloriesKcal, 0.001)
        assertFalse(label.energyFromKj)
        assertTrue(label.rawValues.any { it.field == "energy_kj" && abs(it.normalizedValue - 2300.0 / 4.184) < 0.1 })
        assertEquals(25.0, label.addedSugarG!!, 0.001)
        assertEquals(0.01, label.transFatG!!, 0.0001)
        assertEquals(0.05, label.saltG!!, 0.001)
        assertTrue(label.sodiumFromSalt)
        assertEquals(20.0, n.sodiumMg!!, 0.001)
        assertTrue(label.warnings.any { it.contains("salt") })
    }

    @Test
    fun `biscuit dual-column label maps columns by boxes and never adds them together`() {
        val label = NutritionLabelParser.parse(fixture("biscuits_dual.txt"))
        assertTrue(label.dualColumns)
        assertEquals(25.0, label.servingGrams!!, 0.001)
        val n = label.nutritionPer100!!
        assertEquals(500.0, n.caloriesKcal, 0.001)
        assertEquals(6.0, n.proteinG, 0.001)
        assertEquals(65.0, n.carbsG, 0.001)
        assertEquals(24.0, n.fatG, 0.001)
        assertEquals(25.0, n.sugarG!!, 0.001)
        assertEquals(300.0, n.sodiumMg!!, 0.001)
        val perServing = label.nutrientsByBasis[LabelBasis.PER_SERVING]!!
        assertEquals(125.0, perServing.caloriesKcal!!, 0.001)
        assertEquals(1.5, perServing.proteinG!!, 0.001)
        assertEquals(75.0, perServing.sodiumMg!!, 0.001)
        // Columns are kept side by side, not summed.
        assertEquals(8, label.fieldsFound)
        assertTrue(label.warnings.any { it.contains("Two nutrition columns") })
        assertFalse(label.uncertainFields.contains("energy"))
    }

    @Test
    fun `chips label derives sodium from salt when sodium is absent`() {
        val label = NutritionLabelParser.parse(fixture("chips_salt.txt"))
        val n = label.nutritionPer100!!
        assertEquals(600.0, n.sodiumMg!!, 0.001)
        assertEquals(1.5, label.saltG!!, 0.001)
        assertTrue(label.sodiumFromSalt)
        assertTrue(label.warnings.any { it.contains("salt") })
        assertEquals(0.0, label.transFatG!!, 0.001)
    }

    @Test
    fun `us protein bar converts per-serving values and reads added sugars printed before alias`() {
        val label = NutritionLabelParser.parse(fixture("protein_bar_servings.txt"))
        assertEquals(LabelBasis.PER_SERVING, label.detectedBasis)
        assertEquals(60.0, label.servingGrams!!, 0.001)
        assertEquals(5, label.servingsPerPack)
        val n = label.nutritionPer100!!
        assertEquals(220.0 * 100.0 / 60.0, n.caloriesKcal, 0.01)
        assertEquals(20.0 * 100.0 / 60.0, n.proteinG, 0.01)
        assertEquals(5.0 * 100.0 / 60.0, n.fiberG!!, 0.01)
        assertEquals(3.0, label.addedSugarG!!, 0.01)
        assertEquals(0.0, label.transFatG!!, 0.001)
        assertTrue(label.uncertainFields.contains("energy"))
        assertTrue(label.warnings.any { it.contains("Energy unit was not printed") })
        assertTrue(label.confidence != "high")
    }

    @Test
    fun `cereal label with serving column first still selects per 100 values`() {
        val label = NutritionLabelParser.parse(fixture("cereal_serving_first.txt"))
        assertTrue(label.dualColumns)
        assertEquals(LabelBasis.PER_100G, label.detectedBasis)
        assertEquals(40.0, label.servingGrams!!, 0.001)
        val n = label.nutritionPer100!!
        assertEquals(375.0, n.caloriesKcal, 0.001)
        assertEquals(7.5, n.proteinG, 0.001)
        assertEquals(70.0, n.carbsG, 0.001)
        assertEquals(6.25, n.fatG, 0.001)
        assertEquals(250.0, n.sodiumMg!!, 0.001)
        assertEquals(150.0, label.nutrientsByBasis[LabelBasis.PER_SERVING]!!.caloriesKcal!!, 0.001)
    }

    @Test
    fun `us nutrition facts panel handles cups serving size and about servings per container`() {
        val label = NutritionLabelParser.parse(fixture("us_nutrition_facts.txt"))
        assertEquals(LabelBasis.PER_SERVING, label.detectedBasis)
        assertEquals(30.0, label.servingGrams!!, 0.001)
        assertEquals(8, label.servingsPerPack)
        val n = label.nutritionPer100!!
        assertEquals(400.0, n.caloriesKcal, 0.01)
        assertEquals(4.0 * 100.0 / 30.0, n.proteinG, 0.01)
        assertEquals(3.0 * 100.0 / 30.0, n.fiberG!!, 0.01)
        assertEquals(5.0 * 100.0 / 30.0, n.sugarG!!, 0.01)
        assertEquals(4.0, label.addedSugarG!!, 0.01)
        assertEquals(0.0, label.transFatG!!, 0.001)
        assertTrue(label.uncertainFields.contains("energy"))
    }

    @Test
    fun `ambiguous split decimal 0 01 g is never silently read as 1 g`() {
        val label = NutritionLabelParser.parse(fixture("ambiguous_decimal.txt"))
        assertEquals(0.01, label.transFatG!!, 0.0001)
        assertTrue(label.uncertainFields.contains("trans_fat"))
        assertTrue(
            label.validationIssues.any {
                it.code == "raw_value_uncertain" && it.field == "trans_fat"
            }
        )
        assertTrue(label.confidence != "high")
    }

    @Test
    fun `leading-zero OCR integer is interpreted as a decimal with warning instead of 1 g`() {
        val text = "Typical values per 100 g\nEnergy 400 kcal\nProtein 5 g\nCarbohydrate 50 g\nFat 20 g\nTrans fat 001 g"
        val label = NutritionLabelParser.parse(text)
        assertEquals(0.01, label.transFatG!!, 0.0001)
        assertTrue(label.uncertainFields.contains("trans_fat"))
        assertTrue(label.validationIssues.none { it.code == "trans_fat_suspicious" })
    }

    @Test
    fun `trans fat of 1 g is flagged as suspicious decimal hazard`() {
        val text = "Typical values per 100 g\nEnergy 400 kcal\nProtein 5 g\nCarbohydrate 50 g\nFat 20 g\nTrans fat 1.0 g"
        val label = NutritionLabelParser.parse(text)
        assertEquals(1.0, label.transFatG!!, 0.001)
        assertTrue(label.validationIssues.any { it.code == "trans_fat_suspicious" })
        assertFalse(label.confidence == "high")
    }

    @Test
    fun `kcal and kJ disagreement is reported without overwriting declared kcal`() {
        val text = """
            Typical values per 100 g
            Energy 500 kcal 1000 kJ
            Protein 10 g
            Carbohydrate 60 g
            Fat 20 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(500.0, label.nutritionPer100!!.caloriesKcal, 0.001)
        assertTrue(label.warnings.any { it.contains("do not agree") })
        assertTrue(label.uncertainFields.contains("energy"))
    }

    @Test
    fun `printed salt and sodium are both preserved and inconsistency is informational`() {
        val text = """
            Typical values per 100 g
            Energy 400 kcal
            Protein 5 g
            Carbohydrate 50 g
            Fat 20 g
            Sodium 200 mg
            Salt 1 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(200.0, label.nutritionPer100!!.sodiumMg!!, 0.001)
        assertEquals(1.0, label.saltG!!, 0.001)
        assertFalse(label.sodiumFromSalt)
        assertTrue(label.validationIssues.any { it.code == "salt_sodium_mismatch" })
    }

    @Test
    fun `blurry OCR with digit confusions and missing fields is parsed cautiously`() {
        val label = NutritionLabelParser.parse(fixture("blurry_incomplete_ocr.txt"))
        assertEquals(LabelBasis.PER_100G, label.detectedBasis)
        val n = label.nutritionPer100!!
        assertEquals(305.0, n.caloriesKcal, 0.001)
        assertEquals(10.5, n.proteinG, 0.001)
        assertEquals(45.5, n.carbsG, 0.001)
        assertEquals(9.5, n.fatG, 0.001)
        assertNull(n.sodiumMg)
        assertTrue(label.uncertainFields.contains("energy"))
        assertTrue(label.uncertainFields.contains("protein"))
        assertTrue(label.confidence != "high")
    }

    @Test
    fun `structured ocr layout uses element boxes for spatial column assignment`() {
        fun line(y: Float, vararg cells: Pair<String, Float>): OcrLine {
            val elements = cells.map { (text, left) ->
                OcrElement(text, OcrRect(left, y, left + text.length * 10f, y + 18f))
            }
            return OcrLine(
                text = cells.joinToString("   ") { it.first },
                box = OcrRect(
                    elements.minOf { it.box?.left ?: 0f },
                    y,
                    elements.maxOf { it.box?.right ?: 0f },
                    y + 18f,
                ),
                elements = elements,
            )
        }
        val layout = OcrLayout(
            blocks = listOf(
                OcrBlock(
                    text = "table",
                    lines = listOf(
                        line(0f, "Nutrient" to 0f, "per 100 g" to 250f, "per serving (30 g)" to 480f),
                        line(30f, "Energy" to 0f, "500 kcal" to 250f, "150 kcal" to 480f),
                        line(60f, "Protein" to 0f, "10 g" to 250f, "3 g" to 480f),
                        line(90f, "Carbohydrate" to 0f, "60 g" to 250f, "18 g" to 480f),
                        line(120f, "Fat" to 0f, "25 g" to 250f, "7.5 g" to 480f),
                    ),
                )
            ),
            imageWidth = 700,
            imageHeight = 160,
            variant = "structured",
        )
        val label = NutritionLabelParser.parse(layout, originalRawText = layout.text())
        assertTrue(label.dualColumns)
        assertEquals(LabelBasis.PER_100G, label.detectedBasis)
        assertEquals(30.0, label.servingGrams!!, 0.001)
        val n = label.nutritionPer100!!
        assertEquals(500.0, n.caloriesKcal, 0.001)
        assertEquals(10.0, n.proteinG, 0.001)
        assertEquals(60.0, n.carbsG, 0.001)
        assertEquals(25.0, n.fatG, 0.001)
        assertEquals(150.0, label.nutrientsByBasis[LabelBasis.PER_SERVING]!!.caloriesKcal!!, 0.001)
        assertEquals(3.0, label.nutrientsByBasis[LabelBasis.PER_SERVING]!!.proteinG!!, 0.001)
    }

    @Test
    fun `ocr layout from text preserves split cells and line boxes`() {
        val layout = OcrLayout.fromText("Energy  500 kcal\nProtein  10 g", variant = "test")
        val lines = layout.allLines()
        assertEquals(2, lines.size)
        assertEquals(2, lines[0].elements.size)
        assertEquals("Energy", lines[0].elements[0].text)
        assertEquals("500 kcal", lines[0].elements[1].text)
        assertTrue(lines[0].elements[1].box!!.left > lines[0].elements[0].box!!.right)
        assertTrue(lines[1].box!!.top > lines[0].box!!.top)
    }

    @Test
    fun `validation engine reports issues without mutating declared energy`() {
        val values = NutrientValues(
            caloriesKcal = 500.0,
            proteinG = 2.0,
            carbsG = 10.0,
            fatG = 1.0,
            saturatedFatG = 3.0,
            transFatG = 1.0,
        )
        val report = NutritionValidationEngine.validate(
            ValidationInput(
                selectedValues = values,
                per100Values = values,
                basis = LabelBasis.PER_100G,
                isLiquid = false,
                servingGrams = 120.0,
                servingsPerPack = 2,
                netQuantity = 100.0,
                dualColumns = false,
                energyFromKj = false,
                sodiumFromSalt = false,
                saltG = 1.0,
                rawValues = listOf(
                    LabelRawValue(
                        field = "trans_fat",
                        basis = LabelBasis.PER_100G,
                        rawText = "0 01 g",
                        rawNumber = "0.01",
                        rawUnit = "g",
                        value = 0.01,
                        normalizedValue = 0.01,
                        normalizedUnit = "g",
                        uncertain = true,
                        note = "split decimal",
                    )
                ),
                duplicateFields = mapOf("protein" to listOf(2.0, 3.0)),
            )
        )
        val codes = report.issues.map { it.code }.toSet()
        assertTrue(codes.contains("macro_energy_mismatch"))
        assertTrue(codes.contains("sat_fat_gt_total"))
        assertTrue(codes.contains("trans_fat_suspicious"))
        assertTrue(codes.contains("duplicate_nutrient"))
        assertTrue(codes.contains("raw_value_uncertain"))
        assertTrue(codes.contains("serving_larger_than_pack"))
        assertEquals(500.0, values.caloriesKcal!!, 0.001)
        assertTrue(report.uncertainFields.contains("energy"))
    }

    @Test
    fun `validation engine rejects negative values as errors`() {
        val values = NutrientValues(caloriesKcal = -10.0, proteinG = 1.0, carbsG = 1.0, fatG = 1.0)
        val report = NutritionValidationEngine.validate(
            ValidationInput(
                selectedValues = values,
                per100Values = values,
                basis = LabelBasis.PER_100G,
                isLiquid = false,
                servingGrams = null,
                servingsPerPack = null,
                netQuantity = null,
                dualColumns = false,
                energyFromKj = false,
                sodiumFromSalt = false,
            )
        )
        assertTrue(report.hasErrors)
        assertTrue(report.issues.any { it.code == "negative_value" && it.severity == ValidationSeverity.ERROR })
    }

    @Test
    fun `combiner flags disagreeing OCR passes instead of adding or silently choosing`() {
        val textA = """
            Typical values per 100 g
            Energy 500 kcal
            Protein 10 g
            Carbohydrate 60 g
            Fat 20 g
        """.trimIndent()
        val textB = textA.replace("500 kcal", "550 kcal")
        fun result(variant: String, text: String): OcrVariantResult {
            val layout = OcrLayout.fromText(text, variant)
            return OcrVariantResult(variant, layout, NutritionLabelParser.parse(layout, text))
        }
        val combined = NutritionOcrCombiner.combine(listOf(result("original", textA), result("enhanced_gray", textB)))
        assertTrue(combined.disagreementFields.contains("energy"))
        assertTrue(combined.parsed.uncertainFields.contains("energy"))
        assertTrue(combined.parsed.warnings.any { it.contains("OCR passes disagreed") })
        assertEquals("low", combined.parsed.confidence)
        val energy = combined.parsed.nutritionPer100!!.caloriesKcal!!
        assertTrue(energy == 500.0 || energy == 550.0)
    }

    @Test
    fun `combiner accepts consistent passes without disagreement warnings`() {
        val text = """
            Typical values per 100 g
            Energy 500 kcal
            Protein 10 g
            Carbohydrate 60 g
            Fat 20 g
        """.trimIndent()
        fun result(variant: String): OcrVariantResult {
            val layout = OcrLayout.fromText(text, variant)
            return OcrVariantResult(variant, layout, NutritionLabelParser.parse(layout, text))
        }
        val combined = NutritionOcrCombiner.combine(listOf(result("original"), result("enhanced_gray")))
        assertTrue(combined.disagreementFields.isEmpty())
        assertFalse(combined.parsed.uncertainFields.contains("energy"))
        assertFalse(combined.parsed.warnings.any { it.contains("OCR passes disagreed") })
    }

    @Test
    fun `diagnostics capture variants, conversions and raw values`() {
        val raw = """
            Typical values per 100 g
            Energy 2092 kJ
            Protein 10 g
            Carbohydrate 50 g
            Fat 20 g
            Salt 1.25 g
        """.trimIndent()
        val layout = OcrLayout.fromText(raw, "enhanced_gray")
        val parsed = NutritionLabelParser.parse(layout, originalRawText = layout.text())
        val variant = LabelScanDiagnosticsBuilder.variantDiagnostics("enhanced_gray", layout, parsed)
        val diag = LabelScanDiagnosticsBuilder.build(1000, 500, "enhanced_gray", listOf(variant), parsed)
        assertEquals("enhanced_gray", diag.selectedVariant)
        assertEquals(1, diag.variants.size)
        assertEquals(6, diag.variants[0].ocrLineCount)
        assertEquals("enhanced_gray", diag.variants[0].variant)
        assertTrue(diag.energyFromKj)
        assertTrue(diag.sodiumFromSalt)
        assertEquals(500.0, diag.parsedValues.first { it.field == "energy" }.normalizedValue!!, 0.01)
        assertTrue(diag.parsedValues.first { it.field == "energy" }.note!!.contains("kJ"))
        assertTrue(diag.parsedValues.first { it.field == "sodium" }.note!!.contains("salt"))
        assertTrue(diag.rawValues.any { it.field == "energy_kj" && it.normalizedUnit == "kcal" })
        assertNotNull(diag.rawValues.firstOrNull { it.field == "salt" })
    }
}
