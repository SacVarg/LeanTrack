package com.sacvarg.leantrack.data.remote

import com.sacvarg.leantrack.core.model.DiscoveredFood
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.scanner.BarcodeValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A source of nutrition information used only for opt-in online discovery and barcode fallback. */
interface NutritionProvider {
    val id: String
    val displayName: String

    /** False when required configuration (e.g. a USDA API key) is missing. */
    suspend fun isConfigured(): Boolean

    /** Text search. Implementations throw [IOException] on network/server failure. */
    suspend fun search(query: String, limit: Int = 5): List<DiscoveredFood>

    /** Barcode lookup (8–14 digit codes). Throws [IOException] on network/server failure. */
    suspend fun findByBarcode(barcode: String): DiscoveredFood?
}

const val LEANTRACK_USER_AGENT = "LeanTrack/1.0 (Android; com.sacvarg.leantrack)"

internal val providerJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun JsonObject.str(key: String): String? {
    val el = this[key] ?: return null
    if (el is JsonNull || el !is JsonPrimitive) return null
    return el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

internal fun JsonObject.dbl(key: String): Double? {
    val el = this[key] ?: return null
    if (el is JsonNull || el !is JsonPrimitive) return null
    return el.doubleOrNull ?: el.contentOrNull?.trim()?.toDoubleOrNull()
}

internal fun JsonObject.intVal(key: String): Int? = dbl(key)?.toInt()
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

internal suspend fun OkHttpClient.getJson(url: String, notFoundIsNull: Boolean = false): JsonElement? =
    withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LEANTRACK_USER_AGENT)
            .header("Accept", "application/json")
            .build()
        newCall(request).execute().use { response ->
            if (response.code == 404 && notFoundIsNull) return@withContext null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) throw IOException("Empty response")
            try {
                providerJson.parseToJsonElement(body)
            } catch (e: Exception) {
                throw IOException("Malformed JSON response", e)
            }
        }
    }

/** Parses "30 g", "1 cup (240 ml)", "250ml" into grams/ml (1 ml ≈ 1 g). */
internal fun parseQuantityString(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val match = Regex("""(\d+(?:\.\d+)?)\s*(kg|g|gm|grams?|ml|l|litres?|liters?)\b""", RegexOption.IGNORE_CASE).find(raw) ?: return null
    val value = match.groupValues[1].toDoubleOrNull() ?: return null
    return when (match.groupValues[2].lowercase()) {
        "kg", "l", "litre", "liter", "litres", "liters" -> value * 1000.0
        else -> value
    }
}

// ---------------------------------------------------------------------------
// Open Food Facts
// ---------------------------------------------------------------------------

/**
 * Open Food Facts (world instance). Search uses the public legacy CGI endpoint (same endpoint
 * that produced `tools/db/curated/off_products.json`); barcode lookup uses API v2. Products are
 * crowd-sourced, so results are stored with `medium`/`low` confidence only.
 */
class OpenFoodFactsProvider(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : NutritionProvider {
    override val id: String = "openfoodfacts"
    override val displayName: String = "Open Food Facts"

    override suspend fun isConfigured(): Boolean = true

    override suspend fun search(query: String, limit: Int): List<DiscoveredFood> {
        val url = "$baseUrl/cgi/search.pl".toHttpUrl().newBuilder()
            .addQueryParameter("search_terms", query)
            .addQueryParameter("search_simple", "1")
            .addQueryParameter("action", "process")
            .addQueryParameter("json", "1")
            .addQueryParameter("page_size", limit.coerceIn(1, 20).toString())
            .addQueryParameter("fields", PRODUCT_FIELDS)
            .build()
            .toString()
        val root = client.getJson(url) as? JsonObject ?: return emptyList()
        val products = root.arr("products") ?: return emptyList()
        return products.mapNotNull { el -> (el as? JsonObject)?.let { parseProduct(it, null) } }.take(limit)
    }

    override suspend fun findByBarcode(barcode: String): DiscoveredFood? {
        val code = BarcodeValidator.clean(barcode)
        if (code.isEmpty()) return null
        val url = "$baseUrl/api/v2/product/$code.json?fields=$PRODUCT_FIELDS"
        val root = client.getJson(url, notFoundIsNull = true) as? JsonObject ?: return null
        if (root.str("status") != "1") return null
        val product = root.obj("product") ?: return null
        return parseProduct(product, code)
    }

    private fun parseProduct(obj: JsonObject, codeHint: String?): DiscoveredFood? {
        val code = BarcodeValidator.clean(obj.str("code") ?: codeHint ?: "").takeIf { it.length in 8..14 }
        val rawName = obj.str("product_name") ?: obj.str("product_name_en") ?: obj.str("generic_name") ?: return null
        val name = rawName.replace(Regex("\\s+"), " ").trim()
        if (name.length < 2) return null
        val brand = obj.str("brands")?.substringBefore(",")?.trim()?.takeIf { it.isNotEmpty() }
        val n = obj.obj("nutriments") ?: return null

        val kcal = n.dbl("energy-kcal_100g")
            ?: n.dbl("energy-kj_100g")?.div(4.184)
            ?: n.dbl("energy_100g")?.div(4.184)
            ?: return null
        val protein = n.dbl("proteins_100g") ?: return null
        val carbs = n.dbl("carbohydrates_100g") ?: return null
        val fat = n.dbl("fat_100g") ?: return null
        if (kcal !in 0.0..900.0 || protein !in 0.0..100.0 || carbs !in 0.0..100.0 || fat !in 0.0..100.0) return null
        if (kcal == 0.0 && protein + carbs + fat == 0.0) return null

        var sat = n.dbl("saturated-fat_100g")?.takeIf { it in 0.0..100.0 }
        if (sat != null && sat > fat + 0.5) sat = null
        val fiber = n.dbl("fiber_100g")?.takeIf { it in 0.0..100.0 }
        val sugar = n.dbl("sugars_100g")?.takeIf { it in 0.0..100.0 }
        val sodium = (n.dbl("sodium_100g")?.times(1000.0) ?: n.dbl("salt_100g")?.times(400.0))?.takeIf { it in 0.0..40_000.0 }

        val quantity = obj.str("quantity")
        val unit = obj.str("product_quantity_unit")?.lowercase()
        val isLiquid = unit == "ml" || (unit == null && quantity != null && Regex("""\d\s*(ml|cl|l)\b""", RegexOption.IGNORE_CASE).containsMatchIn(quantity))
        val servingGrams = n.dbl("serving_quantity")?.takeIf { it in 1.0..3000.0 }
            ?: (obj.dbl("serving_quantity")?.takeIf { it in 1.0..3000.0 })
            ?: parseQuantityString(obj.str("serving_size"))?.takeIf { it in 1.0..3000.0 }
        val servingLabel = obj.str("serving_size")?.takeIf { it.length <= 30 } ?: servingGrams?.let { "${trimNumber(it)} ${if (isLiquid) "ml" else "g"}" }

        val nutrition = Nutrition(
            caloriesKcal = kcal,
            proteinG = protein,
            carbsG = carbs,
            fatG = fat,
            saturatedFatG = sat,
            fiberG = fiber,
            sugarG = sugar,
            sodiumMg = sodium,
        )
        return DiscoveredFood(
            providerId = id,
            sourceId = code ?: name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'),
            name = name,
            brand = brand,
            basis = if (isLiquid) "per_100ml" else "per_100g",
            nutrition = nutrition,
            servingGrams = servingGrams,
            servingLabel = servingLabel,
            barcode = code,
            sourceUrl = if (code != null) "https://world.openfoodfacts.org/product/$code" else "https://world.openfoodfacts.org/",
            confidence = "medium",
            aliases = listOfNotNull(brand?.let { "$it $name" }),
            category = "packaged_foods",
        )
    }

    private fun trimNumber(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    companion object {
        const val DEFAULT_BASE_URL = "https://world.openfoodfacts.org"
        private const val PRODUCT_FIELDS =
            "code,product_name,product_name_en,generic_name,brands,nutriments,serving_quantity,serving_size,quantity,product_quantity_unit"
    }
}

// ---------------------------------------------------------------------------
// USDA FoodData Central
// ---------------------------------------------------------------------------

/**
 * USDA FoodData Central search provider. Requires a free API key (api.data.gov), supplied through
 * `USDA_API_KEY` at build time or in LeanTrack settings. Without a key this provider stays silent.
 */
class UsdaFoodDataProvider(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val apiKeyProvider: suspend () -> String = { "" },
) : NutritionProvider {
    override val id: String = "usda"
    override val displayName: String = "USDA FoodData Central"

    override suspend fun isConfigured(): Boolean = apiKeyProvider().isNotBlank()

    override suspend fun search(query: String, limit: Int): List<DiscoveredFood> {
        val apiKey = apiKeyProvider()
        if (apiKey.isBlank()) return emptyList()
        val url = "$baseUrl/foods/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("dataType", "Foundation,SR Legacy,Survey (FNDDS)")
            .addQueryParameter("pageSize", limit.coerceIn(1, 25).toString())
            .addQueryParameter("api_key", apiKey)
            .build()
            .toString()
        val root = client.getJson(url) as? JsonObject ?: return emptyList()
        val foods = root.arr("foods") ?: return emptyList()
        return foods.mapNotNull { el -> (el as? JsonObject)?.let { parseFood(it) } }.take(limit)
    }

    override suspend fun findByBarcode(barcode: String): DiscoveredFood? = null

    private fun parseFood(obj: JsonObject): DiscoveredFood? {
        val fdcId = obj.str("fdcId") ?: return null
        val name = obj.str("description")?.replace(Regex("\\s+"), " ")?.takeIf { it.length >= 2 } ?: return null
        val brand = obj.str("brandOwner") ?: obj.str("brandName")
        val nutrients = obj.arr("foodNutrients") ?: return null

        val byId = HashMap<Int, Double>()
        val byNumber = HashMap<String, Double>()
        for (el in nutrients) {
            val item = el as? JsonObject ?: continue
            val value = item.dbl("value") ?: continue
            item.intVal("nutrientId")?.let { byId[it] = value }
            item.str("nutrientNumber")?.let { byNumber[it] = value }
        }

        fun byNum(number: String): Double? = byNumber[number]
        val kcal = byId[1008] ?: byId[2047] ?: byId[2048] ?: byNum("208") ?: return null
        val protein = byId[1003] ?: byNum("203") ?: return null
        val carbs = byId[1005] ?: byNum("205") ?: return null
        val fat = byId[1004] ?: byNum("204") ?: return null
        if (kcal !in 0.0..910.0 || protein !in 0.0..100.0 || carbs !in 0.0..100.0 || fat !in 0.0..100.0) return null
        var sat = (byId[1258] ?: byNum("606"))?.takeIf { it in 0.0..100.0 }
        if (sat != null && sat > fat + 0.5) sat = null
        val fiber = (byId[1079] ?: byNum("291"))?.takeIf { it in 0.0..100.0 }
        val sugar = (byId[2000] ?: byNum("269"))?.takeIf { it in 0.0..100.0 }
        val sodium = (byId[1093] ?: byNum("307"))?.takeIf { it in 0.0..40_000.0 }

        val servingSize = obj.dbl("servingSize")?.takeIf { it in 1.0..3000.0 }
        val servingUnit = obj.str("servingSizeUnit")?.lowercase()
        val isLiquid = servingUnit == "ml" || servingUnit == "fl oz"
        val servingGrams = if (servingUnit == null || servingUnit == "g" || servingUnit == "grm" || servingUnit == "ml") servingSize else null

        return DiscoveredFood(
            providerId = id,
            sourceId = fdcId,
            name = name,
            brand = brand,
            basis = if (isLiquid) "per_100ml" else "per_100g",
            nutrition = Nutrition(
                caloriesKcal = kcal,
                proteinG = protein,
                carbsG = carbs,
                fatG = fat,
                saturatedFatG = sat,
                fiberG = fiber,
                sugarG = sugar,
                sodiumMg = sodium,
            ),
            servingGrams = servingGrams,
            servingLabel = if (servingGrams != null) "${if (servingGrams == servingGrams.toLong().toDouble()) servingGrams.toLong() else servingGrams} ${if (isLiquid) "ml" else "g"}" else null,
            barcode = null,
            sourceUrl = "https://fdc.nal.usda.gov/food-details/$fdcId/nutrients",
            confidence = "medium",
            aliases = emptyList(),
            category = "international",
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.nal.usda.gov/fdc/v1"
    }
}
