package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Nutrition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionLabelParserTest {

    @Test
    fun `indian per 100 g label is parsed with high confidence`() {
        val text = """
            Nutrition Information
            Serving size: 30 g
            Servings per pack: 10
            Typical values per 100 g
            Energy 520 kcal
            Protein 8.5 g
            Carbohydrate 62.0 g
            of which Sugar 22 g
            Fat 26.0 g
            of which Saturated Fat 12.0 g
            Fibre 3.2 g
            Sodium 400 mg
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.PER_100G, label.detectedBasis)
        assertEquals(30.0, label.servingGrams!!, 0.001)
        assertEquals(10, label.servingsPerPack)
        assertEquals("per_100g", label.foodBasis)
        assertFalse(label.isLiquid)
        val n = label.nutritionPer100!!
        assertEquals(520.0, n.caloriesKcal, 0.001)
        assertEquals(8.5, n.proteinG, 0.001)
        assertEquals(62.0, n.carbsG, 0.001)
        assertEquals(26.0, n.fatG, 0.001)
        assertEquals(12.0, n.saturatedFatG!!, 0.001)
        assertEquals(3.2, n.fiberG!!, 0.001)
        assertEquals(22.0, n.sugarG!!, 0.001)
        assertEquals(400.0, n.sodiumMg!!, 0.001)
        assertEquals(8, label.fieldsFound)
        assertEquals("high", label.confidence)
    }

    @Test
    fun `per serving label is scaled to per 100 g`() {
        val text = """
            Nutrition Facts
            Serving size 1 bar (40 g)
            Amount per serving
            Calories 180 kcal
            Total Fat 7 g
            Saturated Fat 2 g
            Total Carbohydrate 24 g
            Total Sugars 10 g
            Protein 5 g
            Sodium 120 mg
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.PER_SERVING, label.detectedBasis)
        assertEquals(40.0, label.servingGrams!!, 0.001)
        val n = label.nutritionPer100!!
        // 180 / 40 * 100 = 450
        assertEquals(450.0, n.caloriesKcal, 0.001)
        assertEquals(12.5, n.proteinG, 0.001)
        assertEquals(60.0, n.carbsG, 0.001)
        assertEquals(17.5, n.fatG, 0.001)
        assertEquals(5.0, n.saturatedFatG!!, 0.001)
        assertEquals(25.0, n.sugarG!!, 0.001)
        assertEquals(300.0, n.sodiumMg!!, 0.001)
        assertEquals(180.0, label.nutritionAsDetected.caloriesKcal, 0.001)
    }

    @Test
    fun `per serving without serving size cannot convert`() {
        val text = """
            Amount per serving
            Energy 150 kcal
            Protein 3 g
            Carbohydrate 20 g
            Fat 6 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.PER_SERVING, label.detectedBasis)
        assertNull(label.nutritionPer100)
        assertTrue(label.warnings.any { it.contains("Serving size not found") })
        assertEquals(150.0, label.nutritionAsDetected.caloriesKcal, 0.001)
    }

    @Test
    fun `per pack label uses net quantity to convert`() {
        val text = """
            Nutrition per pack
            Net quantity: 200 g
            Energy 340 kcal
            Protein 10 g
            Carbohydrate 40 g
            Fat 14 g
            Saturated fat 6 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.PER_PACK, label.detectedBasis)
        assertEquals(200.0, label.netQuantity!!, 0.001)
        assertEquals("g", label.netUnit)
        val n = label.nutritionPer100!!
        assertEquals(170.0, n.caloriesKcal, 0.001)
        assertEquals(5.0, n.proteinG, 0.001)
        assertEquals(20.0, n.carbsG, 0.001)
        assertEquals(7.0, n.fatG, 0.001)
    }

    @Test
    fun `per pack label can use serving size times servings per pack`() {
        val text = """
            Nutrition per pack
            Serving size 25 g
            Servings per pack 4
            Energy 400 kcal
            Protein 8 g
            Carbohydrate 60 g
            Fat 16 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.PER_PACK, label.detectedBasis)
        assertNotNull(label.nutritionPer100)
        assertEquals(400.0, label.nutritionPer100!!.caloriesKcal, 0.001)
    }

    @Test
    fun `energy in kJ is converted to kcal`() {
        val text = """
            Typical values per 100 g
            Energy 2092 kJ
            Protein 10 g
            Carbohydrate 50 g
            Fat 20 g
            Sodium 0.5 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertTrue(label.energyFromKj)
        assertEquals(2092.0 / 4.184, label.nutritionPer100!!.caloriesKcal, 0.01)
        assertTrue(label.warnings.any { it.contains("kJ") })
        // sodium 0.5 g -> 500 mg
        assertEquals(500.0, label.nutritionPer100!!.sodiumMg!!, 0.001)
    }

    @Test
    fun `energy printed with unit before number is treated as kJ`() {
        val text = """
            Typical values per 100 g
            Energy (kJ) 1000
            Protein 5 g
            Carbohydrate 20 g
            Fat 10 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertTrue(label.energyFromKj)
        assertEquals(1000.0 / 4.184, label.nutritionPer100!!.caloriesKcal, 0.01)
    }

    @Test
    fun `sodium is estimated from salt`() {
        val text = """
            Typical values per 100 g
            Energy 450 kcal
            Protein 9 g
            Carbohydrate 55 g
            Fat 22 g
            Salt 1.25 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertTrue(label.sodiumFromSalt)
        assertEquals(500.0, label.nutritionPer100!!.sodiumMg!!, 0.001)
        assertTrue(label.warnings.any { it.contains("salt") })
    }

    @Test
    fun `dual column header prefers per 100 g column first`() {
        val text = """
            Typical values          per 100 g    per serve (30 g)
            Energy                  500 kcal     150 kcal
            Protein                 10 g         3 g
            Carbohydrate            60 g         18 g
            Fat                     25 g         7.5 g
            Saturated fat           10 g         3 g
            Fibre                   5 g          1.5 g
            Sodium                  400 mg       120 mg
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertTrue(label.dualColumns)
        val n = label.nutritionPer100!!
        assertEquals(500.0, n.caloriesKcal, 0.001)
        assertEquals(10.0, n.proteinG, 0.001)
        assertEquals(60.0, n.carbsG, 0.001)
        assertEquals(25.0, n.fatG, 0.001)
        assertEquals(10.0, n.saturatedFatG!!, 0.001)
        assertEquals(5.0, n.fiberG!!, 0.001)
        assertEquals(400.0, n.sodiumMg!!, 0.001)
        assertEquals(30.0, label.servingGrams!!, 0.001)
    }

    @Test
    fun `dual column header prefers per serve column when it comes first`() {
        val text = """
            Typical values          per serve (30 g)    per 100 g
            Energy                  150 kcal            500 kcal
            Protein                 3 g                 10 g
            Carbohydrate            18 g                60 g
            Fat                     7.5 g               25 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertTrue(label.dualColumns)
        val n = label.nutritionPer100!!
        assertEquals(500.0, n.caloriesKcal, 0.001)
        assertEquals(10.0, n.proteinG, 0.001)
        assertEquals(60.0, n.carbsG, 0.001)
        assertEquals(25.0, n.fatG, 0.001)
    }

    @Test
    fun `liquid label is detected and stored per 100 ml`() {
        val text = """
            Nutritional information
            Serving size: 250 ml
            Typical values per 100 ml
            Energy 42 kcal
            Protein 0 g
            Carbohydrate 10.6 g
            Fat 0 g
            Sugar 10.6 g
            Sodium 0 mg
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.PER_100ML, label.detectedBasis)
        assertTrue(label.isLiquid)
        assertEquals("per_100ml", label.foodBasis)
        assertEquals("ml", label.basisUnit)
    }

    @Test
    fun `unknown basis with values assumes per 100 g and warns`() {
        val text = """
            Energy 350 kcal
            Protein 12 g
            Carbohydrate 40 g
            Fat 15 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(LabelBasis.UNKNOWN, label.detectedBasis)
        assertTrue(label.nutritionPer100 != null)
        assertEquals(350.0, label.nutritionPer100!!.caloriesKcal, 0.001)
        assertTrue(label.warnings.any { it.contains("assumed to be per 100") })
        assertTrue(label.confidence in setOf("medium", "low"))
    }

    @Test
    fun `empty or garbage text produces no per-100 nutrition`() {
        val label = NutritionLabelParser.parse("   ")
        assertNull(label.nutritionPer100)
        assertEquals("low", label.confidence)
        assertTrue(label.warnings.any { it.contains("No nutrition values") })
        assertEquals(0, label.fieldsFound)
    }

    @Test
    fun `energy mismatch and out-of-range values lower confidence`() {
        val text = """
            Typical values per 100 g
            Energy 500 kcal
            Protein 2 g
            Carbohydrate 10 g
            Fat 1 g
            Saturated fat 3 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertTrue(label.warnings.any { it.contains("differs from the macronutrient") })
        assertTrue(label.warnings.any { it.contains("Saturated fat is higher") })
        assertTrue(label.confidence != "high")
    }

    @Test
    fun `added sugar does not override total sugar when both appear`() {
        val text = """
            Typical values per 100 g
            Energy 400 kcal
            Protein 5 g
            Carbohydrate 70 g
            Total sugars 30 g
            Added sugars 10 g
            Fat 10 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals(30.0, label.nutritionPer100!!.sugarG!!, 0.001)
    }

    @Test
    fun `preprocessing fixes OCR digit confusions and decimal commas`() {
        val text = """
            Typical values per 100 g
            Energy 3O5 kcal
            Protein 1O.5 g
            Carbohydrate 45,5 g
            Fat 9,5 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        val n = label.nutritionPer100!!
        assertEquals(305.0, n.caloriesKcal, 0.001)
        assertEquals(10.5, n.proteinG, 0.001)
        assertEquals(45.5, n.carbsG, 0.001)
        assertEquals(9.5, n.fatG, 0.001)
    }

    @Test
    fun `product name is guessed from first non-table line`() {
        val text = """
            Crunchy Peanut Butter
            Nutrition Information
            Typical values per 100 g
            Energy 600 kcal
            Protein 25 g
            Carbohydrate 20 g
            Fat 50 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(text)
        assertEquals("Crunchy Peanut Butter", label.suggestedName)
    }

    @Test
    fun `per 100 g with only energy still converts but has low confidence`() {
        val label = NutritionLabelParser.parse("Typical values per 100 g\nEnergy 120 kcal")
        assertEquals(120.0, label.nutritionPer100!!.caloriesKcal, 0.001)
        assertEquals("low", label.confidence)
        assertTrue(label.warnings.any { it.contains("Not found on the label") })
    }

    @Test
    fun `consumption math for scanned label`() {
        val label = NutritionLabelParser.parse(
            """
            Serving size: 30 g
            Typical values per 100 g
            Energy 500 kcal
            Protein 10 g
            Carbohydrate 60 g
            Fat 25 g
            """.trimIndent()
        )
        val result = ConsumptionCalculator.compute(
            label.nutritionPer100!!, "per_100g", ConsumptionInput.Servings(2.0, label.servingGrams!!), label.servingGrams
        )
        assertEquals(60.0, result.grams, 0.001)
        assertEquals(300.0, result.nutrition.caloriesKcal, 0.001)
        assertEquals(2.0, result.servings!!, 0.001)
    }
}
