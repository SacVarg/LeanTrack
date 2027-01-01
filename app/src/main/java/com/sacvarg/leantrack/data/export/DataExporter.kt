package com.sacvarg.leantrack.data.export

import com.sacvarg.leantrack.core.model.DiaryEntry
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.core.model.ThemeMode
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.core.model.WeightPoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Everything that goes into a personal backup, already read from Room + DataStore. */
data class BackupSnapshot(
    val appVersion: String,
    val exportedAtMillis: Long,
    val profile: UserProfile,
    val diary: List<DiaryEntry>,
    val weights: List<WeightPoint>,
    val water: List<Pair<Long, Int>>,
    val customFoods: List<Food>,
    val themeMode: ThemeMode,
    val discoveryEnabled: Boolean,
)

@Serializable
data class BackupPreferences(
    val themeMode: String,
    val discoveryEnabled: Boolean,
)

@Serializable
data class BackupDiaryEntry(
    val date: String,
    val meal: String,
    val foodId: String?,
    val foodName: String,
    val brand: String?,
    val basis: String,
    val quantityGrams: Double,
    val servingLabel: String,
    val servingCount: Double,
    val caloriesKcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val saturatedFatG: Double?,
    val fiberG: Double?,
    val sugarG: Double?,
    val sodiumMg: Double?,
)

@Serializable
data class BackupWeight(val date: String, val weightKg: Double)

@Serializable
data class BackupWater(val date: String, val ml: Int)

@Serializable
data class BackupFood(
    val name: String,
    val category: String,
    val cuisine: String,
    val basis: String,
    val caloriesKcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val saturatedFatG: Double?,
    val fiberG: Double?,
    val sugarG: Double?,
    val sodiumMg: Double?,
    val servingSizes: List<ServingSize>,
    val barcode: String?,
    val brand: String?,
    val source: String,
)

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val schemaVersion: Int = SCHEMA_VERSION,
    val appVersion: String,
    val exportedAt: String,
    val profile: UserProfile,
    val diary: List<BackupDiaryEntry>,
    val weights: List<BackupWeight>,
    val water: List<BackupWater>,
    val customFoods: List<BackupFood>,
    val preferences: BackupPreferences,
) {
    companion object {
        const val FORMAT = "leantrack-backup"
        const val SCHEMA_VERSION = 1
    }
}

/**
 * Builds a human-readable JSON export of the user's own LeanTrack data (profile, diary, weigh-ins,
 * water, custom foods and app preferences). The optional USDA API key and scan images are never
 * included. The JSON is written only to a destination the user explicitly chooses.
 */
object DataExporter {
    const val MIME_TYPE = "application/json"

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun fileName(date: LocalDate = LocalDate.now()): String = "leantrack-backup-$date.json"

    fun build(snapshot: BackupSnapshot): BackupFile = BackupFile(
        appVersion = snapshot.appVersion,
        exportedAt = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(snapshot.exportedAtMillis)),
        profile = snapshot.profile,
        diary = snapshot.diary.sortedWith(compareBy({ it.dateEpochDay }, { it.id })).map { it.toBackup() },
        weights = snapshot.weights.sortedBy { it.epochDay }.map {
            BackupWeight(date = LocalDate.ofEpochDay(it.epochDay).toString(), weightKg = it.weightKg)
        },
        water = snapshot.water
            .filter { it.second > 0 }
            .sortedBy { it.first }
            .map { BackupWater(date = LocalDate.ofEpochDay(it.first).toString(), ml = it.second) },
        customFoods = snapshot.customFoods.sortedBy { it.name.lowercase() }.map { it.toBackup() },
        preferences = BackupPreferences(
            themeMode = snapshot.themeMode.name.lowercase(),
            discoveryEnabled = snapshot.discoveryEnabled,
        ),
    )

    fun toJson(snapshot: BackupSnapshot): String = json.encodeToString(build(snapshot))

    private fun DiaryEntry.toBackup() = BackupDiaryEntry(
        date = LocalDate.ofEpochDay(dateEpochDay).toString(),
        meal = meal.key,
        foodId = foodId,
        foodName = foodName,
        brand = brand,
        basis = basis,
        quantityGrams = quantityGrams,
        servingLabel = servingLabel,
        servingCount = servingCount,
        caloriesKcal = round2(caloriesKcal),
        proteinG = round2(proteinG),
        carbsG = round2(carbsG),
        fatG = round2(fatG),
        saturatedFatG = saturatedFatG?.let(::round2),
        fiberG = fiberG?.let(::round2),
        sugarG = sugarG?.let(::round2),
        sodiumMg = sodiumMg?.let(::round2),
    )

    private fun Food.toBackup() = BackupFood(
        name = name,
        category = category,
        cuisine = cuisine,
        basis = nutritionBasis,
        caloriesKcal = round2(nutrition.caloriesKcal),
        proteinG = round2(nutrition.proteinG),
        carbsG = round2(nutrition.carbsG),
        fatG = round2(nutrition.fatG),
        saturatedFatG = nutrition.saturatedFatG?.let(::round2),
        fiberG = nutrition.fiberG?.let(::round2),
        sugarG = nutrition.sugarG?.let(::round2),
        sodiumMg = nutrition.sodiumMg?.let(::round2),
        servingSizes = servingSizes,
        barcode = barcode,
        brand = brand,
        source = source,
    )

    private fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0
}
