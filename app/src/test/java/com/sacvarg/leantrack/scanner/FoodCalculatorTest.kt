package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.Nutrition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodCalculatorTest {

    @Test
    fun `whole package calculation from per 100 g`() {
        // 150 g at 520 kcal/100 g = 780 kcal
        assertEquals(780.0, FoodCalculator.caloriesFrom100g(520.0, 150.0), 0.001)
        assertEquals(780.0, FoodCalculator.caloriesFromPackage(520.0, 150.0), 0.001)
    }

    @Test
    fun `serving and package calculation from per serving label`() {
        // 30 g serving, 156 kcal per serving, 5 servings = 780 kcal
        assertEquals(780.0, FoodCalculator.caloriesFromServing(156.0, 5.0), 0.001)
        assertEquals(260.0, FoodCalculator.caloriesFromServing(156.0, 5.0 / 3.0), 0.01)
    }

    @Test
    fun `parsed per serving label computes whole pack, serving and custom portion`() {
        val label = NutritionLabelParser.parse(
            """
            Serving size 30 g
            Servings per pack 5
            Typical values per serving
            Energy 156 kcal
            Protein 3 g
            Carbohydrate 18 g
            Fat 8 g
            Sugar 6 g
            Sodium 90 mg
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        assertEquals("g", product.basisUnit)
        assertEquals(30.0, product.resolvedServingGrams!!, 0.001)
        assertEquals(150.0, product.resolvedPackageGrams!!, 0.001)
        assertEquals(5.0, product.resolvedServingsPerPackage!!, 0.001)
        assertEquals(156.0, FoodCalculator.servingCaloriesKcal(product)!!, 0.001)
        assertEquals(780.0, FoodCalculator.packageCaloriesKcal(product)!!, 0.5)
        assertEquals(520.0, product.per100!!.caloriesKcal!!, 0.001)
        assertEquals(10.0, product.per100!!.proteinG!!, 0.001)
        assertEquals(780.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.PackageFraction(1.0))!!, 0.5)
        assertEquals(390.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.PackageFraction(0.5))!!, 0.5)
        assertEquals(156.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Servings(1.0))!!, 0.001)
        assertEquals(78.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Servings(0.5))!!, 0.001)
        val custom = FoodCalculator.calculateConsumedMacros(product, ConsumptionAmount.Grams(60.0))!!
        assertEquals(312.0, custom.caloriesKcal!!, 0.5)
        assertEquals(6.0, custom.proteinG!!, 0.001)
        assertEquals(36.0, custom.carbsG!!, 0.001)
        assertEquals(16.0, custom.fatG!!, 0.001)
    }

    @Test
    fun `dual column label never double counts per serving and per 100 g`() {
        val label = NutritionLabelParser.parse(
            """
            Typical values          per 100 g    per serve (30 g)
            Energy                  520 kcal     156 kcal
            Protein                 8 g          2.4 g
            Carbohydrate            62 g         18.6 g
            Fat                     26 g         7.8 g
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        assertEquals(520.0, FoodCalculator.caloriesPer100(product)!!, 0.001)
        // 30 g eaten is one serving: must be 156 kcal, not 156 + 520 or similar.
        assertEquals(156.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Grams(30.0))!!, 0.001)
        assertEquals(156.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Servings(1.0))!!, 0.001)
        assertEquals(780.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Grams(150.0))!!, 0.001)
    }

    @Test
    fun `kJ only label is converted and marked`() {
        val label = NutritionLabelParser.parse(
            """
            Typical values per 100 g
            Energy 418.4 kJ
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        assertEquals(EnergySource.CONVERTED_FROM_KJ, product.energySource)
        assertEquals(100.0, product.per100!!.caloriesKcal!!, 0.01)
        assertFalse(product.isEstimate)
    }

    @Test
    fun `manual kJ entry is supported`() {
        val product = FoodCalculator.fromManual(
            name = "Juice",
            brand = null,
            basis = LabelBasis.PER_100ML,
            energyKcal = null,
            energyKj = 836.8,
            isLiquid = true,
        )
        assertEquals("ml", product.unit)
        assertEquals(EnergySource.CONVERTED_FROM_KJ, product.energySource)
        assertEquals(200.0, product.per100!!.caloriesKcal!!, 0.01)
    }

    @Test
    fun `missing values stay null and declared zero stays zero`() {
        val label = NutritionLabelParser.parse(
            """
            Typical values per 100 g
            Energy 400 kcal
            Protein 5 g
            Carbohydrate 70 g
            Fat 10 g
            Sugar 0 g
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        val per100 = product.per100!!
        assertEquals(0.0, per100.sugarG!!, 0.001)
        assertNull(per100.fiberG)
        assertNull(per100.saturatedFatG)
        assertNull(per100.addedSugarG)
        // The nutrition snapshot used for diary logging keeps nullable fats/fibre as null.
        val snapshot = FoodCalculator.per100Nutrition(product)!!
        assertEquals(0.0, snapshot.sugarG!!, 0.001)
        assertNull(snapshot.fiberG)
        assertNull(snapshot.saturatedFatG)
    }

    @Test
    fun `credible declared energy is preferred over macro estimate`() {
        val product = FoodCalculator.fromManual(
            name = "Bar",
            brand = null,
            basis = LabelBasis.PER_100G,
            energyKcal = 420.0,
            proteinG = 10.0,
            carbsG = 50.0,
            fatG = 20.0,
        )
        assertEquals(EnergySource.DECLARED, product.energySource)
        assertEquals(420.0, product.per100!!.caloriesKcal!!, 0.001)
        assertTrue(product.warnings.isEmpty() || product.warnings.none { it.contains("does not match") })
    }

    @Test
    fun `implausible declared energy falls back to macro estimate and warns`() {
        val product = FoodCalculator.fromManual(
            name = "Mislabelled bar",
            brand = null,
            basis = LabelBasis.PER_100G,
            energyKcal = 600.0,
            proteinG = 2.0,
            carbsG = 10.0,
            fatG = 1.0,
        )
        assertEquals(EnergySource.ESTIMATED_FROM_MACROS, product.energySource)
        assertTrue(product.isEstimate)
        // 4*2 + 4*10 + 9*1 = 57 kcal
        assertEquals(57.0, product.per100!!.caloriesKcal!!, 0.001)
        assertTrue(product.warnings.any { it.contains("does not match") })
        assertTrue(product.uncertainFields.contains("energy"))
    }

    @Test
    fun `missing energy is derived from macros and marked as estimate`() {
        val product = FoodCalculator.fromManual(
            name = "Energy missing",
            brand = null,
            basis = LabelBasis.PER_100G,
            energyKcal = null,
            proteinG = 10.0,
            carbsG = 20.0,
            fatG = 5.0,
        )
        assertEquals(EnergySource.ESTIMATED_FROM_MACROS, product.energySource)
        assertTrue(product.isEstimate)
        assertEquals(165.0, product.per100!!.caloriesKcal!!, 0.001)
        assertTrue(product.warnings.any { it.contains("estimated from protein") })
    }

    @Test
    fun `package weight absent asks for it and can be filled in`() {
        val label = NutritionLabelParser.parse(
            """
            Serving size 30 g
            Typical values per 100 g
            Energy 520 kcal
            Protein 8 g
            Carbohydrate 62 g
            Fat 26 g
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        assertNull(product.resolvedPackageGrams)
        assertNull(FoodCalculator.packageCaloriesKcal(product))
        val updated = FoodCalculator.withPackageWeight(product, 150.0)
        assertEquals(150.0, updated.resolvedPackageGrams!!, 0.001)
        assertEquals(780.0, FoodCalculator.packageCaloriesKcal(updated)!!, 0.001)
        assertEquals(5.0, updated.resolvedServingsPerPackage!!, 0.001)
        val summary = FoodCalculator.summarize(updated, ConsumptionAmount.Servings(1.0))
        assertTrue(summary.valid)
        assertEquals(30.0, summary.consumedGrams!!, 0.001)
        assertEquals(156.0, summary.consumed!!.caloriesKcal!!, 0.001)
        assertEquals(120.0, summary.remainingGrams!!, 0.001)
        assertEquals(624.0, summary.remainingCaloriesKcal!!, 0.001)
    }

    @Test
    fun `per serving label without serving size asks for serving weight before logging`() {
        val label = NutritionLabelParser.parse(
            """
            Amount per serving
            Energy 150 kcal
            Protein 3 g
            Carbohydrate 20 g
            Fat 6 g
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        assertNull(product.resolvedServingGrams)
        assertNull(product.per100)
        // Per-serving calories still work for 1 serving, but grams are unknown.
        assertEquals(150.0, FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Servings(1.0))!!, 0.001)
        val summary = FoodCalculator.summarize(product, ConsumptionAmount.Servings(1.0))
        assertTrue(summary.valid)
        assertNull(summary.consumedGrams)
        assertNull(FoodCalculator.per100Nutrition(product))
        val withServing = FoodCalculator.withServingWeight(product, 40.0)
        assertEquals(40.0, withServing.resolvedServingGrams!!, 0.001)
        assertEquals(375.0, withServing.per100!!.caloriesKcal!!, 0.001)
        assertEquals(150.0, FoodCalculator.calculateConsumedCalories(withServing, ConsumptionAmount.Servings(1.0))!!, 0.001)
        assertEquals(7.5, FoodCalculator.per100Nutrition(withServing)!!.proteinG, 0.001)
    }

    @Test
    fun `added sugar and trans fat are parsed and scaled`() {
        val label = NutritionLabelParser.parse(
            """
            Typical values per 100 g
            Energy 450 kcal
            Protein 5 g
            Carbohydrate 60 g
            Total sugars 20 g
            Added sugars 12 g
            Fat 22 g
            Saturated fat 8 g
            Trans fat 0.5 g
            """.trimIndent()
        )
        assertEquals(20.0, label.nutritionPer100!!.sugarG!!, 0.001)
        assertEquals(12.0, label.addedSugarG!!, 0.001)
        assertEquals(0.5, label.transFatG!!, 0.001)
        val product = FoodCalculator.fromParsedLabel(label)
        val consumed = FoodCalculator.calculateConsumedMacros(product, ConsumptionAmount.Grams(50.0))!!
        assertEquals(10.0, consumed.sugarG!!, 0.001)
        assertEquals(6.0, consumed.addedSugarG!!, 0.001)
        assertEquals(0.25, consumed.transFatG!!, 0.001)
    }

    @Test
    fun `food database record calculates package and remaining values`() {
        val food = Food(
            id = "test:1",
            name = "Biscuits",
            nutritionBasis = "per_100g",
            nutrition = Nutrition(
                caloriesKcal = 500.0,
                proteinG = 6.0,
                carbsG = 65.0,
                fatG = 24.0,
                sugarG = 30.0,
            ),
            servingSizes = listOf(com.sacvarg.leantrack.core.model.ServingSize("2 biscuits", 25.0)),
        )
        val product = FoodCalculator.fromFood(food, packageGrams = 200.0)
        assertEquals(25.0, product.resolvedServingGrams!!, 0.001)
        assertEquals(1000.0, FoodCalculator.packageCaloriesKcal(product)!!, 0.001)
        assertEquals(125.0, FoodCalculator.servingCaloriesKcal(product)!!, 0.001)
        val summary = FoodCalculator.summarize(product, ConsumptionAmount.Servings(2.0))
        assertTrue(summary.valid)
        assertEquals(50.0, summary.consumedGrams!!, 0.001)
        assertEquals(250.0, summary.consumed!!.caloriesKcal!!, 0.001)
        assertEquals(150.0, summary.remainingGrams!!, 0.001)
        assertEquals(750.0, summary.remainingCaloriesKcal!!, 0.001)
        assertEquals(15.0, summary.consumed!!.sugarG!!, 0.001)
    }

    @Test
    fun `invalid and zero amounts are rejected`() {
        val product = FoodCalculator.fromManual(
            name = "Test",
            brand = null,
            basis = LabelBasis.PER_100G,
            energyKcal = 100.0,
            proteinG = 1.0,
            carbsG = 1.0,
            fatG = 1.0,
            packageGrams = 100.0,
        )
        assertFalse(FoodCalculator.summarize(product, ConsumptionAmount.Grams(0.0)).valid)
        assertFalse(FoodCalculator.summarize(product, ConsumptionAmount.Grams(-5.0)).valid)
        assertTrue(FoodCalculator.calculateConsumedCalories(product, ConsumptionAmount.Grams(0.0)) == null)
        assertTrue(FoodCalculator.calculateConsumedMacros(product, ConsumptionAmount.Servings(Double.NaN)) == null)
    }

    @Test
    fun `per pack label without net weight can add package weight and log portions`() {
        val label = NutritionLabelParser.parse(
            """
            Typical values per pack
            Energy 300 kcal
            Protein 6 g
            Carbohydrate 40 g
            Fat 12 g
            """.trimIndent()
        )
        val product = FoodCalculator.fromParsedLabel(label)
        assertEquals(LabelBasis.PER_PACK, label.detectedBasis)
        assertNull(product.per100)
        assertEquals(300.0, FoodCalculator.packageCaloriesKcal(product)!!, 0.001)
        assertNull(product.resolvedPackageGrams)
        assertTrue(product.uncertainFields.contains("package_weight"))
        val updated = FoodCalculator.withPackageWeight(product, 150.0)
        assertEquals(200.0, updated.per100!!.caloriesKcal!!, 0.001)
        assertEquals(300.0, FoodCalculator.packageCaloriesKcal(updated)!!, 0.001)
        val half = FoodCalculator.summarize(updated, ConsumptionAmount.PackageFraction(0.5))
        assertTrue(half.valid)
        assertEquals(75.0, half.consumedGrams!!, 0.001)
        assertEquals(150.0, half.consumed!!.caloriesKcal!!, 0.001)
        assertEquals(75.0, half.remainingGrams!!, 0.001)
        assertEquals(150.0, half.remainingCaloriesKcal!!, 0.001)
        assertNotNull(FoodCalculator.per100Nutrition(updated))
    }

    @Test
    fun `parsed label retains original text and warns on dual columns`() {
        val raw = """
            Typical values          per 100 g    per serve (30 g)
            Energy                  500 kcal     150 kcal
            Protein                 10 g         3 g
            Carbohydrate            60 g         18 g
            Fat                     25 g         7.5 g
        """.trimIndent()
        val label = NutritionLabelParser.parse(raw)
        val product = FoodCalculator.fromParsedLabel(label)
        assertEquals(raw, product.originalLabelText)
        assertTrue(product.warnings.any { it.contains("Two nutrition columns") })
        assertNotNull(label.uncertainFields)
    }
}
