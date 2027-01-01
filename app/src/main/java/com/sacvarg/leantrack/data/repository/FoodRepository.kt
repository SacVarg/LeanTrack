package com.sacvarg.leantrack.data.repository

import com.sacvarg.leantrack.core.model.DiscoveredFood
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.data.db.FoodEntity
import com.sacvarg.leantrack.data.db.FtsIndex
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.db.toDomain
import com.sacvarg.leantrack.data.db.toEntity
import com.sacvarg.leantrack.data.seed.FoodAssetSeeder
import com.sacvarg.leantrack.data.seed.SeedState
import com.sacvarg.leantrack.scanner.BarcodeValidator
import com.sacvarg.leantrack.search.FoodIndex
import com.sacvarg.leantrack.search.FoodMatch
import com.sacvarg.leantrack.search.FoodSearchEngine
import com.sacvarg.leantrack.search.MatchType
import com.sacvarg.leantrack.search.SearchResponse
import com.sacvarg.leantrack.search.SearchText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

enum class FoodSort(val label: String) {
    RELEVANCE("Best match"),
    CALORIES_ASC("Lowest calories"),
    PROTEIN_DESC("Highest protein"),
    NAME("A–Z"),
}

/**
 * Offline food catalog backed by Room, with an in-memory search index of all foods for fast,
 * typo-tolerant search and the FTS4 table in Room used as a pre-filter / ranking boost.
 */
class FoodRepository(
    private val db: LeanTrackDatabase,
    private val seeder: FoodAssetSeeder,
    private val fts: FtsIndex,
    private val engine: FoodSearchEngine = FoodSearchEngine(),
) {
    private val foodDao = db.foodDao()
    private val mutex = Mutex()
    private var foods: List<Food> = emptyList()
    private var index: FoodIndex? = null
    private var loaded = false

    private val _seedState = MutableStateFlow<SeedState>(SeedState.Loading)
    val seedState: StateFlow<SeedState> = _seedState.asStateFlow()

    suspend fun ensureSeeded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return
            try {
                val (count, manifest) = seeder.seedIfNeeded { progress, message ->
                    _seedState.value = SeedState.Seeding(progress, message)
                }
                reloadLocked()
                loaded = true
                _seedState.value = SeedState.Ready(count, manifest.generated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _seedState.value = SeedState.Error(e.message ?: "Could not load the food database")
            }
        }
    }

    /** Reloads all foods from Room into the in-memory search index. Safe to call after external writes. */
    suspend fun refresh() {
        mutex.withLock {
            if (!loaded && _seedState.value !is SeedState.Ready) return
            reloadLocked()
        }
    }

    private suspend fun reloadLocked() {
        val list = foodDao.getAll().map { it.toDomain() }
        foods = list
        index = engine.index(list)
    }

    suspend fun totalFoods(): Int {
        ensureSeeded()
        return foods.size
    }

    suspend fun search(
        query: String,
        category: String? = null,
        sort: FoodSort = FoodSort.RELEVANCE,
        limit: Int = 60,
    ): SearchResponse {
        ensureSeeded()
        val idx = index ?: return SearchResponse(query, "", emptyList())
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            val all = idx.foods.asSequence()
                .filter { category == null || it.category == category }
                .map { FoodMatch(it, 0.0, MatchType.CATEGORY, "") }
                .toList()
            return SearchResponse(query, "", sortMatches(all, sort).take(limit), shouldDiscover = false)
        }
        val ftsIds = runCatching { fts.searchIds(trimmed, 120) }.getOrDefault(emptySet())
        val response = engine.search(idx, trimmed, limit = 240, ftsIds = ftsIds)
        var results = response.results
        if (category != null) results = results.filter { it.food.category == category }
        results = sortMatches(results, sort).take(limit)
        return response.copy(results = results)
    }

    private fun sortMatches(matches: List<FoodMatch>, sort: FoodSort): List<FoodMatch> = when (sort) {
        FoodSort.RELEVANCE -> matches
        FoodSort.CALORIES_ASC -> matches.sortedWith(compareBy({ it.food.nutrition.caloriesKcal }, { it.food.name.lowercase() }))
        FoodSort.PROTEIN_DESC -> matches.sortedWith(compareByDescending<FoodMatch> { it.food.nutrition.proteinG }.thenBy { it.food.name.lowercase() })
        FoodSort.NAME -> matches.sortedBy { it.food.name.lowercase() }
    }

    suspend fun getFood(id: String): Food? {
        ensureSeeded()
        return foods.firstOrNull { it.id == id } ?: foodDao.getById(id)?.toDomain()
    }

    suspend fun findByBarcode(raw: String): Food? {
        ensureSeeded()
        val candidates = BarcodeValidator.candidates(raw)
        if (candidates.isEmpty()) return null
        return foodDao.findByBarcodes(candidates)?.toDomain()
    }

    /** Remembers that a food was logged so frequently used foods rank higher and appear in recents. */
    suspend fun recordSelection(foodId: String) {
        val now = System.currentTimeMillis()
        foodDao.recordSelection(foodId, now)
        val current = foods
        val idx = current.indexOfFirst { it.id == foodId }
        if (idx >= 0) {
            val updated = current[idx].copy(timesSelected = current[idx].timesSelected + 1, lastSelectedAt = now)
            foods = current.toMutableList().also { it[idx] = updated }
        }
    }

    fun observeRecentlyUsed(limit: Int = 12): Flow<List<Food>> =
        foodDao.observeRecentlyUsed(limit).map { list -> list.map { it.toDomain() } }

    fun observeUserFoods(): Flow<List<Food>> =
        foodDao.observeUserFoods().map { list -> list.map { it.toDomain() } }

    /** Saves a user-created or label-scanned food and updates the search index. */
    suspend fun saveCustomFood(food: Food): Food {
        ensureSeeded()
        val cleanName = food.name.trim().replace(Regex("\\s+"), " ")
        require(cleanName.isNotEmpty()) { "Food name is required" }
        require(cleanName.length <= 120) { "Food name is too long (120 characters max)" }
        val n = food.nutrition
        require(n.caloriesKcal in 0.0..900.0) { "Calories must be between 0 and 900 kcal per 100 g/ml" }
        require(n.proteinG in 0.0..100.0 && n.carbsG in 0.0..100.0 && n.fatG in 0.0..100.0) {
            "Protein, carbohydrate and fat must each be between 0 and 100 g per 100 g/ml"
        }
        require(n.saturatedFatG == null || n.saturatedFatG in 0.0..100.0) { "Saturated fat must be between 0 and 100 g" }
        require(n.fiberG == null || n.fiberG in 0.0..100.0) { "Fibre must be between 0 and 100 g" }
        require(n.sugarG == null || n.sugarG in 0.0..100.0) { "Sugar must be between 0 and 100 g" }
        require(n.sodiumMg == null || n.sodiumMg in 0.0..10_000.0) { "Sodium must be between 0 and 10,000 mg" }
        require(food.servingSizes.all { it.grams > 0.0 && it.grams <= 5_000.0 }) {
            "Serving sizes must be greater than 0 and at most 5,000 g/ml"
        }
        val custom = food.copy(
            id = food.id.ifBlank { "custom:${System.currentTimeMillis()}" },
            name = cleanName,
            origin = FoodOrigin.CUSTOM,
        )
        val entity = custom.toEntity().copy(timesSelected = food.timesSelected, lastSelectedAt = food.lastSelectedAt)
        foodDao.upsert(entity)
        fts.upsert(entity)
        replaceInCache(custom)
        return custom
    }

    suspend fun deleteCustomFood(id: String) {
        val existing = foodDao.getById(id) ?: return
        if (existing.origin != FoodOrigin.CUSTOM.name) return
        foodDao.deleteCustom(id)
        fts.delete(id)
        foods = foods.filterNot { it.id == id }
        index = engine.index(foods)
    }

    /**
     * Stores a validated online discovery as origin DISCOVERED. Never overwrites a SEED food or a
     * food with a higher confidence that already matches by barcode or name; returns the food that
     * should be used in the diary (existing or newly inserted).
     */
    suspend fun upsertDiscovered(food: DiscoveredFood, providerName: String): Food {
        ensureSeeded()
        val id = "discovered:${food.providerId}:${food.sourceId}"
        val existingById = foods.firstOrNull { it.id == id } ?: foodDao.getById(id)?.toDomain()
        if (existingById != null && existingById.origin != FoodOrigin.DISCOVERED) return existingById

        // Same barcode already in the bundled database (or scanned before) — keep the better record.
        if (food.barcode != null) {
            val byBarcode = findByBarcode(food.barcode)
            if (byBarcode != null && byBarcode.id != id && confidenceRank(byBarcode.confidence) >= confidenceRank(food.confidence)) {
                return byBarcode
            }
        }
        // Exact normalised name match in the seed set: prefer the curated record.
        val normName = SearchText.normalize(food.name)
        val sameName = foods.firstOrNull { it.origin != FoodOrigin.DISCOVERED && SearchText.normalize(it.name) == normName }
        if (sameName != null) return sameName

        val isLiquid = food.basis == "per_100ml"
        val unit = if (isLiquid) "ml" else "g"
        val category = food.category ?: "packaged_foods"
        val servings = buildList {
            add(ServingSize("100 $unit", 100.0))
            val sg = food.servingGrams
            if (sg != null && sg > 0) add(ServingSize(food.servingLabel ?: "1 serving", sg))
        }
        val aliases = buildList {
            addAll(food.aliases)
            if (!food.brand.isNullOrBlank()) add("${food.brand} ${food.name}")
            if (existingById != null) addAll(existingById.aliases)
        }.map { it.trim() }.filter { it.isNotEmpty() && SearchText.normalize(it) != normName }.distinct().take(12)

        val newFood = Food(
            id = id,
            name = food.name,
            aliases = aliases,
            regionalNames = emptyList(),
            category = category,
            cuisine = if (category == "international") "international" else "packaged",
            region = null,
            preparation = null,
            foodState = null,
            nutritionBasis = if (isLiquid) "per_100ml" else "per_100g",
            nutrition = food.nutrition,
            servingSizes = servings,
            source = "$providerName (online discovery)",
            sourceId = food.sourceId,
            sourceUrl = food.sourceUrl,
            confidence = food.confidence,
            verifiedDate = LocalDate.now().toString(),
            verificationStatus = "online_discovery",
            isPackaged = category == "packaged_foods" || food.barcode != null,
            barcode = food.barcode,
            brand = food.brand,
            origin = FoodOrigin.DISCOVERED,
            timesSelected = existingById?.timesSelected ?: 0,
            lastSelectedAt = existingById?.lastSelectedAt,
        )
        val createdAt = existingById?.let { foodDao.getById(id)?.createdAt } ?: System.currentTimeMillis()
        val entity = newFood.toEntity().copy(timesSelected = newFood.timesSelected, lastSelectedAt = newFood.lastSelectedAt, createdAt = createdAt)
        foodDao.upsert(entity)
        fts.upsert(entity)
        replaceInCache(newFood)
        return newFood
    }

    private fun replaceInCache(food: Food) {
        val next = foods.filterNot { it.id == food.id } + food
        foods = next
        index = engine.index(next)
    }

    private fun confidenceRank(confidence: String): Int = when (confidence) {
        "high" -> 3
        "medium" -> 2
        else -> 1
    }

    /** Builds an entity without wiping usage history (used when editing a custom food). */
    suspend fun findEntity(id: String): FoodEntity? = foodDao.getById(id)
}
