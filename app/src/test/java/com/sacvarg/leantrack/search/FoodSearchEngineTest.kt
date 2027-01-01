package com.sacvarg.leantrack.search

import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSearchEngineTest {
    private val engine = FoodSearchEngine()

    private fun food(
        id: String,
        name: String,
        aliases: List<String> = emptyList(),
        regional: List<String> = emptyList(),
        category: String = "curries_dishes",
        cuisine: String = "indian",
        region: String? = "kerala",
        confidence: String = "medium",
        timesSelected: Int = 0,
        origin: FoodOrigin = FoodOrigin.SEED,
        kcal: Double = 100.0,
        protein: Double = 5.0,
    ) = Food(
        id = id, name = name, aliases = aliases, regionalNames = regional, category = category,
        cuisine = cuisine, region = region, confidence = confidence, timesSelected = timesSelected,
        origin = origin, nutritionBasis = "per_100g",
        nutrition = Nutrition(caloriesKcal = kcal, proteinG = protein, carbsG = 10.0, fatG = 5.0),
        servingSizes = listOf(ServingSize("1 cup", 150.0)),
    )

    private val foods = listOf(
        food("lt:kerala_parotta", "Kerala Parotta", aliases = listOf("Porotta", "Malabar Parotta", "Parotta"), regional = listOf("Porotta"), kcal = 295.5),
        food("lt:thalassery_chicken_biryani", "Thalassery Chicken Biryani (Malabar Biryani)", aliases = listOf("Thalassery biriyani", "Malabar biryani", "Chicken biryani Kerala style"), kcal = 153.1),
        food("lt:malabar_beef_biryani", "Malabar Beef Biryani", aliases = listOf("Beef biryani", "Beef biriyani"), kcal = 154.0),
        food("lt:kerala_kappa", "Kerala Kappa (Boiled Tapioca)", aliases = listOf("Kappa", "Tapioca cooked"), regional = listOf("Kappa"), kcal = 57.0),
        food("lt:kerala_moru_curry", "Kerala Moru Curry (Spiced Yogurt Curry)", aliases = listOf("Moru curry", "Buttermilk curry"), kcal = 74.2),
        food("lt:kappa_fish_curry", "Kappa and Fish Curry", aliases = listOf("Kappa meen curry"), kcal = 77.7),
        food("lt:white_rice_cooked", "White Rice, cooked", aliases = listOf("Cooked rice", "Choru", "Steamed rice"), kcal = 132.0),
        food("lt:cabbage_thoran", "Cabbage Thoran", aliases = listOf("Muttakose thoran", "Thoran"), category = "vegetables", kcal = 89.5),
        food("lt:idiyappam", "Idiyappam (String Hoppers)", aliases = listOf("Idiyappam", "String hoppers", "Noolappam"), category = "breakfast_tiffin", kcal = 175.9),
        food("lt:egg", "Egg, whole, raw", aliases = listOf("Egg", "Anda", "Mutta"), category = "dairy_eggs", kcal = 143.0, protein = 12.6),
        food("usda:banana", "Banana, raw", aliases = listOf("Banana", "Kela", "Pazham"), category = "fruits", confidence = "high", kcal = 89.0, protein = 1.1),
        food("lt:chicken_curry", "Kerala Chicken Curry", aliases = listOf("Nadan chicken curry", "Kozhi curry"), kcal = 111.6, protein = 14.0),
        food("lt:sulaimani", "Sulaimani Tea", aliases = listOf("Sulaimani", "Malabar tea"), category = "beverages", kcal = 16.2),
    )

    private fun names(query: String, ftsIds: Set<String> = emptySet(), limit: Int = 10) =
        engine.search(engine.index(foods), query, limit = limit, ftsIds = ftsIds).results.map { it.food.id }

    @Test
    fun `exact name ranks first`() {
        val results = engine.search("Kerala Parotta", foods).results
        assertEquals("lt:kerala_parotta", results.first().food.id)
        assertEquals(MatchType.EXACT, results.first().matchType)
        assertTrue(results.first().score >= 1000.0)
    }

    @Test
    fun `misspelled regional name resolves to canonical food`() {
        // "porotta" is a synonym of parotta and an alias of Kerala Parotta
        val result = engine.search("porotta", foods).results.first()
        assertEquals("lt:kerala_parotta", result.food.id)
        assertTrue(result.matchType == MatchType.ALIAS || result.matchType == MatchType.EXACT)
    }

    @Test
    fun `synonym biriyani matches biryani dishes`() {
        val ids = names("chicken biriyani")
        assertTrue(ids.isNotEmpty())
        assertEquals("lt:thalassery_chicken_biryani", ids.first())
        // "chicken biriyani" must not surface the beef biryani through a spurious token match.
        assertFalse("lt:malabar_beef_biryani" in ids)
        // A generic "biriyani" query finds both, with the curated chicken biryani first.
        val generic = names("biriyani")
        assertTrue("lt:thalassery_chicken_biryani" in generic)
        assertTrue("lt:malabar_beef_biryani" in generic)
    }

    @Test
    fun `multi word synonym maps thayir to curd and kappa to tapioca`() {
        assertEquals(listOf("curd"), SearchText.canonicalTokens("thayir"))
        assertEquals(listOf("okra"), SearchText.canonicalTokens("ladies finger"))
        assertEquals(listOf("tapioca"), SearchText.canonicalTokens("kappa"))
        assertEquals(listOf("rice"), SearchText.canonicalTokens("rice"))
        // singularisation
        assertEquals(listOf("banana"), SearchText.canonicalTokens("bananas"))
        assertEquals(listOf("dosa"), SearchText.canonicalTokens("dosas"))
        // words ending in ss/us/is/as stay intact
        assertEquals(listOf("glass"), SearchText.canonicalTokens("glass"))
        assertEquals(listOf("citrus"), SearchText.canonicalTokens("citrus"))
    }

    @Test
    fun `normalisation strips punctuation and diacritics but keeps indic scripts`() {
        assertEquals("kerala parotta", SearchText.normalize("  Kerala   Parotta!! "))
        assertEquals("creme brulee", SearchText.normalize("Crème Brûlée"))
        assertEquals("കപ്പ", SearchText.normalize("കപ്പ"))
        val malayalam = food("test:ml", "കപ്പ കറി", aliases = listOf("Kappa curry"))
        val hits = engine.search("കപ്പ കറി", listOf(malayalam) + foods).results
        assertEquals("test:ml", hits.first().food.id)
    }

    @Test
    fun `prefix and partial matches outrank fuzzy matches`() {
        val results = engine.search("chick", foods).results
        assertTrue(results.isNotEmpty())
        assertEquals("lt:chicken_curry", results.first().food.id)
        assertTrue(results.first().score > 450.0)
    }

    @Test
    fun `typo query yields approximate results and message`() {
        val response = engine.search("parottaa", foods)
        assertTrue(response.results.isNotEmpty())
        assertEquals("lt:kerala_parotta", response.results.first().food.id)
        assertTrue(response.approximate)
        assertTrue(response.message!!.contains("approximate", ignoreCase = true))
    }

    @Test
    fun `garbage query returns empty and shouldDiscover`() {
        val response = engine.search("zzxxqq", foods)
        assertTrue(response.results.isEmpty())
        assertTrue(response.shouldDiscover)
        assertTrue(response.message!!.contains("No match"))
        assertEquals("", engine.search("   ", foods).normalizedQuery)
        assertTrue(engine.search("   ", foods).results.isEmpty())
    }

    @Test
    fun `strong exact match does not trigger discovery`() {
        val response = engine.search("Kerala Parotta", foods)
        assertFalse(response.shouldDiscover)
        // A short query should not trigger discovery even with no hits.
        assertFalse(engine.search("zz", foods).shouldDiscover)
    }

    @Test
    fun `weak single-token category or partial result triggers discovery`() {
        val response = engine.search("quinoa salad xyz", foods)
        // No good match -> discovery suggested (query >= 3 chars)
        assertTrue(response.shouldDiscover)
    }

    @Test
    fun `category fallback finds foods by category label`() {
        val results = engine.search("beverages", foods).results
        assertTrue(results.any { it.food.id == "lt:sulaimani" })
        assertEquals(MatchType.CATEGORY, results.first().matchType)
        assertTrue(results.first().score < 400.0)
    }

    @Test
    fun `fts hit boosts score and breaks near ties`() {
        val plain = engine.search("kappa", foods).results
        val boosted = engine.search("kappa", foods, ftsIds = setOf("lt:kappa_fish_curry")).results
        assertTrue(boosted.first { it.food.id == "lt:kappa_fish_curry" }.score >
            plain.first { it.food.id == "lt:kappa_fish_curry" }.score)
    }

    @Test
    fun `usage history boosts frequently selected foods`() {
        val lowUsage = food("a:1", "Oats Porridge", timesSelected = 0)
        val highUsage = food("a:2", "Oats Porridge", timesSelected = 12)
        val results = engine.search("oats porridge", listOf(lowUsage, highUsage)).results
        assertEquals("a:2", results.first().food.id)
    }

    @Test
    fun `confidence and custom foods get modest boosts`() {
        val low = food("b:1", "Tomato Soup", confidence = "low")
        val high = food("b:2", "Tomato Soup", confidence = "high")
        val custom = food("b:3", "Tomato Soup", confidence = "low", origin = FoodOrigin.CUSTOM)
        val results = engine.search("tomato soup", listOf(low, high, custom)).results
        val byId = results.associateBy { it.food.id }
        assertTrue(byId["b:2"]!!.score > byId["b:1"]!!.score)
        assertTrue(byId["b:3"]!!.score > byId["b:1"]!!.score)
    }

    @Test
    fun `alias match reports matched alias`() {
        val top = engine.search("choru", foods).results.first()
        assertEquals("lt:white_rice_cooked", top.food.id)
        assertEquals("Choru", top.matchedOn)
    }

    @Test
    fun `limit is respected and ordering is stable`() {
        val results = engine.search("kerala", foods, limit = 3).results
        assertEquals(3, results.size)
        assertTrue(results.zipWithNext().all { (a, b) -> a.score >= b.score })
    }

    @Test
    fun `singular and plural queries are equivalent`() {
        assertEquals(names("banana"), names("bananas"))
        assertEquals(names("egg"), names("eggs"))
    }

    @Test
    fun `levenshtein and similarity behave correctly`() {
        assertEquals(3, FoodSearchEngine.levenshtein("kitten", "sitting"))
        assertEquals(1.0, FoodSearchEngine.similarity("abc", "abc"), 0.0)
        assertEquals(0.0, FoodSearchEngine.similarity("abc", "xyz"), 0.0)
    }
}
