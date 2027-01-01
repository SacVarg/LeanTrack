package com.sacvarg.leantrack.data.repository

import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.DiaryEntry
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.data.db.DiaryEntryEntity
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.db.toDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Local food diary. Each entry snapshots the per-100 g/ml nutrition so later edits to a food never rewrite history. */
class DiaryRepository(
    private val db: LeanTrackDatabase,
    private val foodRepository: FoodRepository,
) {
    private val dao = db.diaryDao()

    fun observeEntries(dayEpochDay: Long): Flow<List<DiaryEntry>> =
        dao.observeForDay(dayEpochDay).map { list -> list.map { it.toDomain() } }

    fun observeAllEntries(): Flow<List<DiaryEntry>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeDailyTotals(): Flow<Map<Long, DayTotals>> =
        dao.observeDailyTotals().map { rows ->
            val map = LinkedHashMap<Long, DayTotals>(rows.size)
            rows.forEach { map[it.day] = it.toDayTotals() }
            map
        }

    fun observeEntryCounts(): Flow<Map<Long, Int>> =
        dao.observeEntryCounts().map { rows -> rows.associate { it.day to it.entryCount } }

    suspend fun getEntry(id: Long): DiaryEntry? = dao.getById(id)?.toDomain()

    suspend fun addFood(
        food: Food,
        quantityGrams: Double,
        meal: MealType,
        dateEpochDay: Long,
        servingLabel: String,
        servingCount: Double,
    ): Long {
        require(quantityGrams > 0.0 && quantityGrams <= 100_000.0) { "Quantity must be greater than zero" }
        val n = food.nutrition
        val entity = DiaryEntryEntity(
            dateEpochDay = dateEpochDay,
            meal = meal.key,
            foodId = food.id,
            foodName = food.name,
            brand = food.brand,
            basis = food.nutritionBasis,
            quantityGrams = quantityGrams,
            servingLabel = servingLabel,
            servingCount = servingCount,
            per100Calories = n.caloriesKcal,
            per100Protein = n.proteinG,
            per100Carbs = n.carbsG,
            per100Fat = n.fatG,
            per100SatFat = n.saturatedFatG,
            per100Fiber = n.fiberG,
            per100Sugar = n.sugarG,
            per100Sodium = n.sodiumMg,
        )
        val id = dao.insert(entity)
        foodRepository.recordSelection(food.id)
        return id
    }

    suspend fun updatePortion(
        entryId: Long,
        quantityGrams: Double,
        meal: MealType,
        servingLabel: String,
        servingCount: Double,
    ) {
        require(quantityGrams > 0.0 && quantityGrams <= 100_000.0) { "Quantity must be greater than zero" }
        dao.updatePortion(entryId, quantityGrams, servingLabel, servingCount, meal.key)
    }

    suspend fun deleteEntry(entryId: Long) = dao.deleteById(entryId)

    suspend fun deleteAllEntries() = dao.deleteAll()
}
