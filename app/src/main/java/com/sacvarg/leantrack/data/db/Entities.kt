package com.sacvarg.leantrack.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sacvarg.leantrack.core.model.DayTotals
import com.sacvarg.leantrack.core.model.DiaryEntry
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val dbJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

// ---------------------------------------------------------------------------
// Foods + full-text search index
// ---------------------------------------------------------------------------

@Entity(
    tableName = "foods",
    indices = [Index("barcode"), Index("name"), Index("origin")],
)
data class FoodEntity(
    @PrimaryKey val id: String,
    val name: String,
    val aliasesJson: String,
    val regionalNamesJson: String,
    val category: String,
    val cuisine: String,
    val region: String?,
    val preparation: String?,
    val foodState: String?,
    val nutritionBasis: String,
    val caloriesKcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val saturatedFatG: Double?,
    val fiberG: Double?,
    val sugarG: Double?,
    val sodiumMg: Double?,
    val servingSizesJson: String,
    val source: String,
    val sourceId: String,
    val sourceUrl: String,
    val confidence: String,
    val verifiedDate: String,
    val verificationStatus: String?,
    val isPackaged: Boolean,
    val barcode: String?,
    val brand: String?,
    val origin: String,
    val energyDerived: Boolean,
    val method: String?,
    val timesSelected: Int = 0,
    val lastSelectedAt: Long? = null,
    val createdAt: Long = 0L,
)

/**
 * Stand-alone FTS4 table (unicode61 tokenizer) kept in sync manually by [com.sacvarg.leantrack.data.db.FtsIndex].
 * `rowid` is assigned by SQLite when rows are inserted with raw SQL.
 */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "food_search")
data class FoodFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long = 0L,
    @ColumnInfo(name = "food_id") val foodId: String = "",
    val name: String = "",
    val aliases: String = "",
    val regional: String = "",
    val category: String = "",
)

fun FoodEntity.toDomain(): Food = Food(
    id = id,
    name = name,
    aliases = runCatching { dbJson.decodeFromString<List<String>>(aliasesJson) }.getOrDefault(emptyList()),
    regionalNames = runCatching { dbJson.decodeFromString<List<String>>(regionalNamesJson) }.getOrDefault(emptyList()),
    category = category,
    cuisine = cuisine,
    region = region,
    preparation = preparation,
    foodState = foodState,
    nutritionBasis = nutritionBasis,
    nutrition = Nutrition(
        caloriesKcal = caloriesKcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
        saturatedFatG = saturatedFatG,
        fiberG = fiberG,
        sugarG = sugarG,
        sodiumMg = sodiumMg,
    ),
    servingSizes = runCatching { dbJson.decodeFromString<List<ServingSize>>(servingSizesJson) }.getOrDefault(emptyList()),
    source = source,
    sourceId = sourceId,
    sourceUrl = sourceUrl,
    confidence = confidence,
    verifiedDate = verifiedDate,
    verificationStatus = verificationStatus,
    isPackaged = isPackaged,
    barcode = barcode,
    brand = brand,
    origin = runCatching { FoodOrigin.valueOf(origin) }.getOrDefault(FoodOrigin.SEED),
    timesSelected = timesSelected,
    lastSelectedAt = lastSelectedAt,
    energyDerived = energyDerived,
    method = method,
)

fun Food.toEntity(now: Long = System.currentTimeMillis()): FoodEntity = FoodEntity(
    id = id,
    name = name,
    aliasesJson = dbJson.encodeToString(aliases),
    regionalNamesJson = dbJson.encodeToString(regionalNames),
    category = category,
    cuisine = cuisine,
    region = region,
    preparation = preparation,
    foodState = foodState,
    nutritionBasis = nutritionBasis,
    caloriesKcal = nutrition.caloriesKcal,
    proteinG = nutrition.proteinG,
    carbsG = nutrition.carbsG,
    fatG = nutrition.fatG,
    saturatedFatG = nutrition.saturatedFatG,
    fiberG = nutrition.fiberG,
    sugarG = nutrition.sugarG,
    sodiumMg = nutrition.sodiumMg,
    servingSizesJson = dbJson.encodeToString(if (servingSizes.isEmpty()) listOf(ServingSize("100 g", 100.0)) else servingSizes),
    source = source,
    sourceId = sourceId,
    sourceUrl = sourceUrl,
    confidence = confidence,
    verifiedDate = verifiedDate,
    verificationStatus = verificationStatus,
    isPackaged = isPackaged,
    barcode = barcode,
    brand = brand,
    origin = origin.name,
    energyDerived = energyDerived,
    method = method,
    timesSelected = timesSelected,
    lastSelectedAt = lastSelectedAt,
    createdAt = now,
)

// ---------------------------------------------------------------------------
// Diary
// ---------------------------------------------------------------------------

@Entity(tableName = "diary_entries", indices = [Index("dateEpochDay"), Index("foodId")])
data class DiaryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dateEpochDay: Long,
    val meal: String,
    val foodId: String?,
    val foodName: String,
    val brand: String?,
    /** "per_100g" or "per_100ml" — the basis of the per-100 values stored below. */
    val basis: String,
    val quantityGrams: Double,
    val servingLabel: String,
    val servingCount: Double,
    val per100Calories: Double,
    val per100Protein: Double,
    val per100Carbs: Double,
    val per100Fat: Double,
    val per100SatFat: Double?,
    val per100Fiber: Double?,
    val per100Sugar: Double?,
    val per100Sodium: Double?,
    val createdAt: Long = System.currentTimeMillis(),
)

fun DiaryEntryEntity.toDomain(): DiaryEntry {
    val factor = quantityGrams / 100.0
    val per100 = Nutrition(
        caloriesKcal = per100Calories,
        proteinG = per100Protein,
        carbsG = per100Carbs,
        fatG = per100Fat,
        saturatedFatG = per100SatFat,
        fiberG = per100Fiber,
        sugarG = per100Sugar,
        sodiumMg = per100Sodium,
    )
    return DiaryEntry(
        id = id,
        dateEpochDay = dateEpochDay,
        meal = MealType.fromKey(meal),
        foodId = foodId,
        foodName = foodName,
        brand = brand,
        quantityGrams = quantityGrams,
        servingLabel = servingLabel,
        servingCount = servingCount,
        basis = basis,
        nutrition = per100.scaled(factor),
    )
}

/** Aggregated diary totals per day, produced by SQL GROUP BY. */
data class DailyTotalsRow(
    @ColumnInfo(name = "day") val day: Long,
    val calories: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val fiber: Double,
    val sugar: Double,
    val saturatedFat: Double,
    val sodium: Double,
    @ColumnInfo(name = "entryCount") val entryCount: Int,
) {
    fun toDayTotals(): DayTotals = DayTotals(
        caloriesKcal = calories,
        proteinG = protein,
        carbsG = carbs,
        fatG = fat,
        fiberG = fiber,
        sugarG = sugar,
        saturatedFatG = saturatedFat,
        sodiumMg = sodium,
    )
}

// ---------------------------------------------------------------------------
// Weight & water
// ---------------------------------------------------------------------------

@Entity(tableName = "weight_entries")
data class WeightEntryEntity(
    @PrimaryKey val dateEpochDay: Long,
    val weightKg: Double,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "water_logs")
data class WaterLogEntity(
    @PrimaryKey val dateEpochDay: Long,
    val ml: Int,
)

// ---------------------------------------------------------------------------
// Online discovery requests
// ---------------------------------------------------------------------------

object DiscoveryStatus {
    const val PENDING = "PENDING"
    const val COMPLETED = "COMPLETED"
    const val NOT_FOUND = "NOT_FOUND"
    const val FAILED = "FAILED"
}

@Entity(tableName = "discovery_requests", indices = [Index("normalizedQuery"), Index("status")])
data class DiscoveryRequestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val query: String,
    val normalizedQuery: String,
    val status: String = DiscoveryStatus.PENDING,
    val provider: String? = null,
    val resultFoodId: String? = null,
    val attempts: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val lastAttemptAt: Long? = null,
    val error: String? = null,
)

// ---------------------------------------------------------------------------
// App metadata (dataset version, etc.)
// ---------------------------------------------------------------------------

@Entity(tableName = "app_meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)
