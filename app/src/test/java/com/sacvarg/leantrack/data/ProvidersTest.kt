package com.sacvarg.leantrack.data

import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.data.remote.BarcodeOutcome
import com.sacvarg.leantrack.data.remote.DiscoveryService
import com.sacvarg.leantrack.data.remote.OpenFoodFactsProvider
import com.sacvarg.leantrack.data.remote.ProviderSearchOutcome
import com.sacvarg.leantrack.data.remote.UsdaFoodDataProvider
import com.sacvarg.leantrack.core.model.DiscoveredFood
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** JVM tests for the two online providers and DiscoveryService sanitisation, using MockWebServer. */
class ProvidersTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun offJson(name: String = "Ragi Malt", kcal: Double = 380.0, code: String = "8901030865275") = """
        {"status":1,"product":{"code":"$code","product_name":"$name","brands":"MTR, Other","quantity":"500g",
        "serving_size":"30 g","nutriments":{"energy-kcal_100g":$kcal,"proteins_100g":8,"carbohydrates_100g":80,
        "fat_100g":2,"saturated-fat_100g":0.5,"fiber_100g":4,"sugars_100g":20,"sodium_100g":0.2}}}
    """.trimIndent()

    @Test
    fun openFoodFactsBarcodeParsesProductAndNutrients() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(offJson()))
        val provider = OpenFoodFactsProvider(client, baseUrl)
        val food = provider.findByBarcode("8901030865275")
        assertNotNull(food)
        food!!
        assertEquals("Ragi Malt", food.name)
        assertEquals("MTR", food.brand)
        assertEquals("openfoodfacts", food.providerId)
        assertEquals(380.0, food.nutrition.caloriesKcal, 0.001)
        assertEquals(8.0, food.nutrition.proteinG, 0.001)
        assertEquals(80.0, food.nutrition.carbsG, 0.001)
        assertEquals(2.0, food.nutrition.fatG, 0.001)
        assertEquals(4.0, food.nutrition.fiberG!!, 0.001)
        assertEquals(20.0, food.nutrition.sugarG!!, 0.001)
        assertEquals(200.0, food.nutrition.sodiumMg!!, 0.001)
        assertEquals(30.0, food.servingGrams!!, 0.001)
        assertEquals("per_100g", food.basis)
        assertEquals("8901030865275", food.barcode)
        assertTrue(food.sourceUrl.contains("8901030865275"))

        val request = server.takeRequest()
        assertTrue(request.path!!.startsWith("/api/v2/product/8901030865275.json"))
        assertTrue(request.path!!.contains("fields="))
    }

    @Test
    fun openFoodFactsRejectsMissingOrImplausibleData() = runBlocking {
        val provider = OpenFoodFactsProvider(client, baseUrl)
        // 404 → null
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(provider.findByBarcode("8901030865275"))
        // Implausible calories rejected at the provider
        server.enqueue(MockResponse().setResponseCode(200).setBody(offJson(kcal = 2500.0)))
        assertNull(provider.findByBarcode("8901030865275"))
        // Missing required macros rejected
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":1,"product":{"code":"8901030865275","product_name":"Mystery","nutriments":{"energy-kcal_100g":100}}}"""))
        assertNull(provider.findByBarcode("8901030865275"))
        // Not found status
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":0}"""))
        assertNull(provider.findByBarcode("8901030865275"))
    }

    @Test
    fun openFoodFactsSearchParsesProductsAndSkipsBadOnes() = runBlocking {
        val body = """
            {"products":[
              {"code":"8901030865275","product_name":"Good Ragi Malt","nutriments":{"energy-kcal_100g":380,"proteins_100g":8,"carbohydrates_100g":80,"fat_100g":2}},
              {"code":"8901030865276","product_name":"Bad Label","nutriments":{"energy-kcal_100g":4000,"proteins_100g":8,"carbohydrates_100g":80,"fat_100g":2}},
              {"code":"8901030865277","product_name":"X","nutriments":{"energy-kcal_100g":100,"proteins_100g":1,"carbohydrates_100g":1,"fat_100g":1}}
            ]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val provider = OpenFoodFactsProvider(client, baseUrl)
        val results = provider.search("ragi", 5)
        assertEquals(1, results.size)
        assertEquals("Good Ragi Malt", results.first().name)
        val request = server.takeRequest()
        assertTrue(request.path!!.startsWith("/cgi/search.pl?"))
        assertTrue(request.path!!.contains("search_terms=ragi"))
        assertTrue(request.path!!.contains("json=1"))
    }

    @Test
    fun usdaRequiresKeyAndParsesFdcNutrients() = runBlocking {
        val searchBody = """
            {"foods":[
              {"fdcId":170903,"description":"Flour, ragi (finger millet), whole-grain","brandOwner":"USDA",
               "servingSize":100,"servingSizeUnit":"g",
               "foodNutrients":[
                 {"nutrientId":1008,"value":336.0},
                 {"nutrientId":1003,"value":7.3},
                 {"nutrientId":1005,"value":72.6},
                 {"nutrientId":1004,"value":1.3},
                 {"nutrientId":1079,"value":3.5},
                 {"nutrientId":1258,"value":0.3}
               ]},
              {"fdcId":999,"description":"Broken entry","foodNutrients":[{"nutrientId":1008,"value":100}]}
            ]}
        """.trimIndent()

        var key = ""
        val provider = UsdaFoodDataProvider(client, baseUrl) { key }
        assertFalse(provider.isConfigured())
        assertTrue(provider.search("ragi", 5).isEmpty())
        assertEquals(0, server.requestCount)

        key = "TESTKEY"
        assertTrue(provider.isConfigured())
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        val results = provider.search("ragi", 5)
        assertEquals(1, results.size)
        val food = results.first()
        assertEquals("usda", food.providerId)
        assertEquals("170903", food.sourceId)
        assertTrue(food.name.startsWith("Flour, ragi"))
        assertEquals(336.0, food.nutrition.caloriesKcal, 0.001)
        assertEquals(7.3, food.nutrition.proteinG, 0.001)
        assertEquals(72.6, food.nutrition.carbsG, 0.001)
        assertEquals(1.3, food.nutrition.fatG, 0.001)
        assertEquals(3.5, food.nutrition.fiberG!!, 0.001)
        assertEquals(0.3, food.nutrition.saturatedFatG!!, 0.001)
        assertEquals(100.0, food.servingGrams!!, 0.001)
        assertTrue(food.sourceUrl.contains("170903"))

        val request = server.takeRequest()
        assertTrue(request.path!!.startsWith("/foods/search?"))
        assertTrue(request.path!!.contains("api_key=TESTKEY"))
        assertTrue(request.path!!.contains("query=ragi"))
    }

    @Test
    fun discoveryServicePrefersFirstProviderAndSanitises() = runBlocking {
        val off = OpenFoodFactsProvider(client, baseUrl)
        val usda = UsdaFoodDataProvider(client, baseUrl) { "KEY" }
        val service = DiscoveryService(listOf(usda, off))

        // USDA fails (server error → IOException), so OFF is tried next and succeeds.
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"products":[{"code":"8901030865275","product_name":"Ragi Malt","nutriments":{"energy-kcal_100g":380,"proteins_100g":8,"carbohydrates_100g":80,"fat_100g":2}}]}"""))
        val outcome = service.search("ragi malt")
        assertTrue(outcome is ProviderSearchOutcome.Success)
        outcome as ProviderSearchOutcome.Success
        assertEquals("openfoodfacts", outcome.providerId)
        assertEquals("Ragi Malt", outcome.results.first().name)

        // Barcode lookup finds the OFF product.
        server.enqueue(MockResponse().setResponseCode(200).setBody(offJson()))
        val barcode = service.findByBarcode(listOf("8901030865275"))
        assertTrue(barcode is BarcodeOutcome.Found)
        assertEquals("Ragi Malt", (barcode as BarcodeOutcome.Found).food.name)

        // All providers failing → Unavailable.
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(500))
        val unavailable = service.search("ragi")
        assertTrue(unavailable is ProviderSearchOutcome.Unavailable)

        // Sanitisation rules.
        val base = DiscoveredFood(
            providerId = "x", sourceId = "1", name = "  Test   Food  ",
            nutrition = Nutrition(caloriesKcal = 200.0, proteinG = 5.0, carbsG = 30.0, fatG = 6.0, saturatedFatG = 12.0),
            sourceUrl = "https://example.org", basis = "weird",
        )
        val clean = service.sanitize(base)
        assertNotNull(clean)
        assertEquals("Test Food", clean!!.name)
        assertNull("sat fat above fat must be dropped", clean.nutrition.saturatedFatG)
        assertEquals("per_100g", clean.basis)
        assertNull(service.sanitize(base.copy(nutrition = Nutrition(caloriesKcal = -5.0))))
        assertNull(service.sanitize(base.copy(nutrition = Nutrition(caloriesKcal = 901.0))))
        assertNull(service.sanitize(base.copy(name = " ")))
        assertNull(service.sanitize(base.copy(name = "A".repeat(200))))
        val liquid = service.sanitize(base.copy(basis = "per_100ml", barcode = "bad!"))
        assertNotNull(liquid)
        assertEquals("per_100ml", liquid!!.basis)
        assertNull(liquid.barcode)
    }
}
