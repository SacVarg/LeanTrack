package com.sacvarg.leantrack.scanner

import com.sacvarg.leantrack.core.model.Nutrition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumptionCalculatorTest {
    private val per100 = Nutrition(
        caloriesKcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 10.0,
        saturatedFatG = 4.0, fiberG = 2.0, sugarG = 5.0, sodiumMg = 300.0,
    )

    @Test
    fun `grams scale linearly and keep optional fields`() {
        val result = ConsumptionCalculator.compute(per100, "per_100g", ConsumptionInput.Grams(150.0), 50.0)
        assertTrue(result.valid)
        assertEquals(150.0, result.grams, 0.001)
        assertEquals(1.5, result.factor, 0.001)
        assertEquals(300.0, result.nutrition.caloriesKcal, 0.001)
        assertEquals(15.0, result.nutrition.proteinG, 0.001)
        assertEquals(6.0, result.nutrition.saturatedFatG!!, 0.001)
        assertEquals(450.0, result.nutrition.sodiumMg!!, 0.001)
        assertEquals(3.0, result.servings!!, 0.001)
    }

    @Test
    fun `servings multiply by serving weight`() {
        val result = ConsumptionCalculator.compute(per100, "per_100g", ConsumptionInput.Servings(2.5, 40.0), 40.0)
        assertEquals(100.0, result.grams, 0.001)
        assertEquals(200.0, result.nutrition.caloriesKcal, 0.001)
        assertEquals(2.5, result.servings!!, 0.001)
    }

    @Test
    fun `millilitres are treated as grams`() {
        val result = ConsumptionCalculator.compute(per100, "per_100ml", ConsumptionInput.Milliliters(250.0), 250.0)
        assertEquals(250.0, result.grams, 0.001)
        assertEquals(500.0, result.nutrition.caloriesKcal, 0.001)
        assertEquals(1.0, result.servings!!, 0.001)
    }

    @Test
    fun `percent of pack uses net weight`() {
        val result = ConsumptionCalculator.compute(per100, "per_100g", ConsumptionInput.PercentOfPack(25.0, 200.0), null)
        assertEquals(50.0, result.grams, 0.001)
        assertEquals(100.0, result.nutrition.caloriesKcal, 0.001)
        assertNull(result.servings)
    }

    @Test
    fun `servings are null when serving weight is unknown`() {
        val result = ConsumptionCalculator.compute(per100, "per_100g", ConsumptionInput.Grams(80.0), null)
        assertTrue(result.valid)
        assertNull(result.servings)
    }

    @Test
    fun `zero negative NaN and huge amounts are rejected`() {
        for (bad in listOf(0.0, -5.0, Double.NaN, 100_001.0)) {
            val result = ConsumptionCalculator.compute(per100, "per_100g", ConsumptionInput.Grams(bad))
            assertFalse(result.valid)
            assertNull(result.servings)
            assertEquals(0.0, result.nutrition.caloriesKcal, 0.0)
            assertTrue(result.error != null)
        }
        val badServings = ConsumptionCalculator.compute(per100, "per_100g", ConsumptionInput.Servings(0.0, 30.0))
        assertFalse(badServings.valid)
    }

    @Test
    fun `helper conversions round trip`() {
        assertEquals(120.0, ConsumptionCalculator.gramsForServings(4.0, 30.0), 0.001)
        assertEquals(4.0, ConsumptionCalculator.servingsForGrams(120.0, 30.0), 0.001)
        assertEquals(0.0, ConsumptionCalculator.servingsForGrams(120.0, 0.0), 0.001)
    }
}
