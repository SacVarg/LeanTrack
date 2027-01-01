package com.sacvarg.leantrack.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodDao {
    @Query("SELECT * FROM foods ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<FoodEntity>

    @Query("SELECT * FROM foods ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<FoodEntity>>

    @Query("SELECT COUNT(*) FROM foods")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM foods WHERE origin = 'SEED'")
    suspend fun seedCount(): Int

    @Query("SELECT * FROM foods WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE barcode IN (:codes) LIMIT 1")
    suspend fun findByBarcodes(codes: List<String>): FoodEntity?

    @Query("SELECT * FROM foods WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE origin != 'SEED' ORDER BY createdAt DESC")
    fun observeUserFoods(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM foods WHERE origin = 'CUSTOM' ORDER BY createdAt ASC")
    suspend fun getCustomFoods(): List<FoodEntity>

    @Query("SELECT * FROM foods WHERE lastSelectedAt IS NOT NULL ORDER BY lastSelectedAt DESC LIMIT :limit")
    fun observeRecentlyUsed(limit: Int = 12): Flow<List<FoodEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(foods: List<FoodEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(food: FoodEntity)

    @Query("UPDATE foods SET timesSelected = timesSelected + 1, lastSelectedAt = :now WHERE id = :id")
    suspend fun recordSelection(id: String, now: Long)

    @Query("DELETE FROM foods WHERE id = :id AND origin = 'CUSTOM'")
    suspend fun deleteCustom(id: String)
}

@Dao
interface DiaryDao {
    @Query("SELECT * FROM diary_entries WHERE dateEpochDay = :day ORDER BY createdAt ASC, id ASC")
    fun observeForDay(day: Long): Flow<List<DiaryEntryEntity>>

    @Query("SELECT * FROM diary_entries ORDER BY dateEpochDay DESC, createdAt ASC")
    fun observeAll(): Flow<List<DiaryEntryEntity>>

    @Query("SELECT * FROM diary_entries WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DiaryEntryEntity?

    @Insert
    suspend fun insert(entry: DiaryEntryEntity): Long

    @Update
    suspend fun update(entry: DiaryEntryEntity)

    @Query("UPDATE diary_entries SET quantityGrams = :grams, servingLabel = :servingLabel, servingCount = :servingCount, meal = :meal WHERE id = :id")
    suspend fun updatePortion(id: Long, grams: Double, servingLabel: String, servingCount: Double, meal: String)

    @Query("DELETE FROM diary_entries WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM diary_entries WHERE foodId = :foodId")
    suspend fun deleteByFoodId(foodId: String)

    @Query("DELETE FROM diary_entries")
    suspend fun deleteAll()

    @Query("SELECT dateEpochDay AS day, COUNT(*) AS entryCount FROM diary_entries GROUP BY dateEpochDay")
    fun observeEntryCounts(): Flow<List<DayCountRow>>

    @Query(
        """
        SELECT dateEpochDay AS day,
            COALESCE(SUM(per100Calories * quantityGrams / 100.0), 0.0) AS calories,
            COALESCE(SUM(per100Protein * quantityGrams / 100.0), 0.0) AS protein,
            COALESCE(SUM(per100Carbs * quantityGrams / 100.0), 0.0) AS carbs,
            COALESCE(SUM(per100Fat * quantityGrams / 100.0), 0.0) AS fat,
            COALESCE(SUM(COALESCE(per100Fiber, 0.0) * quantityGrams / 100.0), 0.0) AS fiber,
            COALESCE(SUM(COALESCE(per100Sugar, 0.0) * quantityGrams / 100.0), 0.0) AS sugar,
            COALESCE(SUM(COALESCE(per100SatFat, 0.0) * quantityGrams / 100.0), 0.0) AS saturatedFat,
            COALESCE(SUM(COALESCE(per100Sodium, 0.0) * quantityGrams / 100.0), 0.0) AS sodium,
            COUNT(*) AS entryCount
        FROM diary_entries
        GROUP BY dateEpochDay
        ORDER BY dateEpochDay ASC
        """
    )
    fun observeDailyTotals(): Flow<List<DailyTotalsRow>>
}

data class DayCountRow(
    val day: Long,
    val entryCount: Int,
)

@Dao
interface WeightDao {
    @Query("SELECT * FROM weight_entries ORDER BY dateEpochDay ASC")
    fun observeAll(): Flow<List<WeightEntryEntity>>

    @Query("SELECT * FROM weight_entries ORDER BY dateEpochDay ASC")
    suspend fun getAll(): List<WeightEntryEntity>

    @Query("SELECT * FROM weight_entries WHERE dateEpochDay = :day LIMIT 1")
    suspend fun getByDay(day: Long): WeightEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WeightEntryEntity)

    @Query("DELETE FROM weight_entries WHERE dateEpochDay = :day")
    suspend fun deleteByDay(day: Long)

    @Query("DELETE FROM weight_entries")
    suspend fun deleteAll()
}

@Dao
interface WaterDao {
    @Query("SELECT ml FROM water_logs WHERE dateEpochDay = :day LIMIT 1")
    fun observeForDay(day: Long): Flow<Int?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WaterLogEntity)

    @Query("SELECT * FROM water_logs WHERE dateEpochDay = :day LIMIT 1")
    suspend fun getForDay(day: Long): WaterLogEntity?

    @Query("SELECT * FROM water_logs ORDER BY dateEpochDay ASC")
    suspend fun getAll(): List<WaterLogEntity>
}

@Dao
interface DiscoveryDao {
    @Query("SELECT * FROM discovery_requests WHERE normalizedQuery = :key ORDER BY id DESC LIMIT 1")
    suspend fun latestFor(key: String): DiscoveryRequestEntity?

    @Query("SELECT * FROM discovery_requests WHERE normalizedQuery = :key ORDER BY id DESC LIMIT 1")
    fun observeLatestFor(key: String): Flow<DiscoveryRequestEntity?>

    @Query("SELECT * FROM discovery_requests WHERE status = 'PENDING' ORDER BY id ASC LIMIT :limit")
    suspend fun pending(limit: Int): List<DiscoveryRequestEntity>

    @Query("SELECT * FROM discovery_requests WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DiscoveryRequestEntity?

    @Query("SELECT COUNT(*) FROM discovery_requests WHERE status = 'PENDING'")
    suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM discovery_requests WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Insert
    suspend fun insert(request: DiscoveryRequestEntity): Long

    @Query(
        "UPDATE discovery_requests SET status = :status, provider = :provider, resultFoodId = :foodId, " +
            "updatedAt = :now, lastAttemptAt = :now, error = :error WHERE id = :id"
    )
    suspend fun updateResult(id: Long, status: String, provider: String?, foodId: String?, now: Long, error: String?)

    @Query("UPDATE discovery_requests SET attempts = attempts + 1, lastAttemptAt = :now, error = :error WHERE id = :id")
    suspend fun recordFailure(id: Long, now: Long, error: String?)

    @Query("UPDATE discovery_requests SET status = :status, updatedAt = :now, error = :error WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, now: Long, error: String?)

    @Query("DELETE FROM discovery_requests")
    suspend fun deleteAll()
}

@Dao
interface MetaDao {
    @Query("SELECT value FROM app_meta WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(meta: MetaEntity)
}
