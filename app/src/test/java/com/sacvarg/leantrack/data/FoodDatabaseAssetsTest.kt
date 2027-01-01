package com.sacvarg.leantrack.data

import com.sacvarg.leantrack.core.model.FoodAsset
import com.sacvarg.leantrack.core.model.NutritionManifest
import com.sacvarg.leantrack.core.model.toFood
import com.sacvarg.leantrack.search.FoodSearchEngine
import com.sacvarg.leantrack.search.MatchType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Validates the bundled nutrition assets without Android: manifest consistency, record quality and
 * real search behaviour over the complete dataset. The same invariants are enforced by
 * `tools/db/validate_food_db.py`.
 */
class FoodDatabaseAssetsTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val assetDir = listOf(File("src/main/assets/nutrition"), File("app/src/main/assets/nutrition"))
        .firstOrNull { it.isDirectory } ?: error("Nutrition assets not found from ${File(".").absolutePath}")

    private val manifest: NutritionManifest by lazy {
        json.decodeFromString(File(assetDir, "manifest.json").readText())
    }

    private val assets: List<FoodAsset> by lazy {
        manifest.files.flatMap { entry ->
            json.decodeFromString<List<FoodAsset>>(File(assetDir, entry.file).readText())
        }
    }

    @Test
    fun `manifest lists at least 1500 foods and matches the json files`() {
        assertTrue("Expected at least 1500 foods, found ${manifest.totalFoods}", manifest.totalFoods >= 1500)
        assertEquals(manifest.totalFoods, manifest.files.sumOf { it.count })
        assertEquals(manifest.totalFoods, assets.size)
        assertTrue(manifest.datasetVersion >= 1)
        assertTrue(manifest.generated.isNotBlank())
    }

    @Test
    fun `ids are unique and every record is traceable`() {
        val ids = assets.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        val sources = assets.map { it.source }.toSet()
        assertTrue("Expected multiple sources", sources.size >= 4)
        assertTrue(sources.any { it.contains("IFCT") })
        assertTrue(sources.any { it.contains("INDB") })
        assertTrue(sources.any { it.contains("USDA") })
        assertTrue(sources.any { it.contains("Open Food Facts") })
        for (a in assets) {
            assertTrue("${a.id} name blank", a.name.isNotBlank())
            assertTrue("${a.id} source blank", a.source.isNotBlank())
            assertTrue("${a.id} source id blank", a.sourceId.isNotBlank())
            assertTrue("${a.id} bad confidence ${a.confidence}", a.confidence in setOf("high", "medium", "low"))
            assertTrue("${a.id} bad basis ${a.nutritionBasis}", a.nutritionBasis in setOf("per_100g", "per_100ml"))
        }
    }

    @Test
    fun `nutrition values are non-negative and plausible`() {
        for (a in assets) {
            val n = a.nutrition
            assertTrue("${a.id} negative kcal", n.caloriesKcal >= 0.0)
            assertTrue("${a.id} kcal too high: ${n.caloriesKcal}", n.caloriesKcal <= 910.0)
            assertTrue("${a.id} protein out of range", n.proteinG >= 0.0 && n.proteinG <= 100.5)
            assertTrue("${a.id} carbs out of range", n.carbsG >= 0.0 && n.carbsG <= 100.5)
            assertTrue("${a.id} fat out of range", n.fatG >= 0.0 && n.fatG <= 100.5)
            n.saturatedFatG?.let { assertTrue("${a.id} sat fat", it >= 0.0 && it <= n.fatG + 1.0) }
            n.fiberG?.let { assertTrue("${a.id} fiber", it >= 0.0 && it <= 100.0) }
            n.sugarG?.let { assertTrue("${a.id} sugar", it >= 0.0 && it <= 100.0) }
            n.sodiumMg?.let { assertTrue("${a.id} sodium", it >= 0.0 && it <= 40_000.0) }
        }
    }

    @Test
    fun `packaged foods carry barcodes and brands are optional`() {
        val packaged = assets.filter { it.category == "packaged_foods" }
        assertTrue(packaged.isNotEmpty())
        val withBarcode = packaged.filter { !it.barcode.isNullOrBlank() }
        assertTrue(withBarcode.size > packaged.size * 0.8)
        for (a in withBarcode) {
            assertTrue("${a.id} barcode not 8-14 digits: ${a.barcode}", a.barcode!!.length in 8..14)
        }
    }

    @Test
    fun `kerala regional dishes exist with aliases and servings`() {
        val kerala = assets.filter { it.region.equals("Kerala", ignoreCase = true) }
        assertTrue(kerala.size >= 30)
        assertTrue(kerala.any { it.name.contains("Parotta") })
        assertTrue(kerala.any { it.aliases.any { a -> a.contains("Porotta", ignoreCase = true) } })
        assertTrue(assets.all { it.servingSizes.isNotEmpty() })
    }

    @Test
    fun `real dataset search finds regional foods by English and local names`() {
        val engine = FoodSearchEngine()
        val index = engine.index(assets.map { it.toFood() })

        val porotta = engine.search(index, "porotta").results
        assertTrue(porotta.isNotEmpty())
        assertTrue(porotta.first().food.name.contains("Parotta", ignoreCase = true))

        val biriyani = engine.search(index, "chicken biriyani").results
        assertTrue(biriyani.isNotEmpty())
        assertTrue(biriyani.take(5).any { it.food.name.contains("Chicken", ignoreCase = true) && it.food.name.contains("Biryani", ignoreCase = true) })

        val kappa = engine.search(index, "kappa").results
        assertTrue(kappa.isNotEmpty())
        assertTrue(kappa.first().food.name.contains("Kappa", ignoreCase = true) || kappa.first().food.name.contains("Tapioca", ignoreCase = true))

        val thayir = engine.search(index, "thayir").results
        assertTrue(thayir.isNotEmpty())
        assertTrue(thayir.first().food.name.contains("Curd", ignoreCase = true) || thayir.first().food.name.contains("Yogurt", ignoreCase = true))

        val rice = engine.search(index, "choru").results
        assertTrue(rice.isNotEmpty())
        assertTrue(rice.first().food.name.contains("Rice", ignoreCase = true))

        val dal = engine.search(index, "dal").results
        assertTrue(dal.size >= 5)
    }

    @Test
    fun `exact names and aliases rank above partial matches in the real dataset`() {
        val engine = FoodSearchEngine()
        val index = engine.index(assets.map { it.toFood() })
        val exact = engine.search(index, "Sulaimani Tea").results.first()
        assertEquals(MatchType.EXACT, exact.matchType)
        assertEquals(1000.0, exact.score, 80.0)

        val idly = engine.search(index, "idly").results.first()
        assertTrue(idly.food.name.contains("Idli", ignoreCase = true) || idly.food.name.contains("Idly", ignoreCase = true))
    }

    @Test
    fun `unknown food produces no strong offline match and triggers discovery`() {
        val engine = FoodSearchEngine()
        val index = engine.index(assets.map { it.toFood() })
        val response = engine.search(index, "quinoa dragonfruit smoothie xyz")
        assertEquals(false, response.results.firstOrNull()?.score?.let { it >= 500.0 } ?: false)
        assertTrue(response.shouldDiscover)
    }

    @Test
    fun `search performance is acceptable for on-device use`() {
        val engine = FoodSearchEngine()
        val index = engine.index(assets.map { it.toFood() })
        // warm up
        engine.search(index, "rice")
        val start = System.nanoTime()
        repeat(20) { engine.search(index, listOf("dal", "chicken curry", "banana", "dosa", "paneer")[it % 5]) }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("20 searches over ${assets.size} foods took ${elapsedMs}ms", elapsedMs < 8_000)
    }

    @Test
    fun `source distribution is broad and documented`() {
        val bySource = assets.groupingBy { it.source }.eachCount()
        assertTrue(bySource.size >= 5)
        // Recipe calculations are derived from IFCT and tagged accordingly.
        assertTrue(bySource.keys.any { it.contains("recipe", ignoreCase = true) })
        val barcoded = assets.count { !it.barcode.isNullOrBlank() }
        assertTrue(barcoded >= 500)
        assertNotNull(assets.firstOrNull { it.energyDerived })
        assertFalse(assets.any { it.name.contains("  ") })
    }
}
