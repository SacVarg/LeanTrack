package com.sacvarg.leantrack.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

// ---------------------------------------------------------------------------
// Nutrition
// ---------------------------------------------------------------------------

@Serializable
data class Nutrition(
    @SerialName("calories_kcal") val caloriesKcal: Double = 0.0,
    @SerialName("protein_g") val proteinG: Double = 0.0,
    @SerialName("carbs_g") val carbsG: Double = 0.0,
    @SerialName("fat_g") val fatG: Double = 0.0,
    @SerialName("saturated_fat_g") val saturatedFatG: Double? = null,
    @SerialName("fiber_g") val fiberG: Double? = null,
    @SerialName("sugar_g") val sugarG: Double? = null,
    @SerialName("sodium_mg") val sodiumMg: Double? = null,
) {
    fun scaled(factor: Double): Nutrition = Nutrition(
        caloriesKcal = caloriesKcal * factor,
        proteinG = proteinG * factor,
        carbsG = carbsG * factor,
        fatG = fatG * factor,
        saturatedFatG = saturatedFatG?.times(factor),
        fiberG = fiberG?.times(factor),
        sugarG = sugarG?.times(factor),
        sodiumMg = sodiumMg?.times(factor),
    )

    operator fun plus(other: Nutrition): Nutrition = Nutrition(
        caloriesKcal = caloriesKcal + other.caloriesKcal,
        proteinG = proteinG + other.proteinG,
        carbsG = carbsG + other.carbsG,
        fatG = fatG + other.fatG,
        saturatedFatG = plusNullable(saturatedFatG, other.saturatedFatG),
        fiberG = plusNullable(fiberG, other.fiberG),
        sugarG = plusNullable(sugarG, other.sugarG),
        sodiumMg = plusNullable(sodiumMg, other.sodiumMg),
    )

    companion object {
        val ZERO = Nutrition()

        private fun plusNullable(a: Double?, b: Double?): Double? = when {
            a == null && b == null -> null
            a == null -> b
            b == null -> a
            else -> a + b
        }
    }
}

@Serializable
data class ServingSize(
    val label: String,
    val grams: Double = 100.0,
)

@Serializable
data class NutritionManifest(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("dataset_version") val datasetVersion: Int = 1,
    val name: String = "",
    val generated: String = "",
    @SerialName("total_foods") val totalFoods: Int = 0,
    val files: List<ManifestFile> = emptyList(),
)

@Serializable
data class ManifestFile(
    val file: String,
    val count: Int = 0,
    val bytes: Long = 0,
)

/** Mirrors one record in the bundled nutrition JSON assets (see tools/db/README.md). */
@Serializable
data class FoodAsset(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    @SerialName("regional_names") val regionalNames: List<String> = emptyList(),
    val category: String = "curries_dishes",
    val cuisine: String = "indian",
    val region: String? = null,
    val preparation: String? = null,
    @SerialName("food_state") val foodState: String? = null,
    @SerialName("nutrition_basis") val nutritionBasis: String = "per_100g",
    val nutrition: Nutrition = Nutrition(),
    @SerialName("serving_sizes") val servingSizes: List<ServingSize> = emptyList(),
    val source: String = "",
    @SerialName("source_id") val sourceId: String = "",
    @SerialName("source_url") val sourceUrl: String = "",
    val confidence: String = "medium",
    @SerialName("verified_date") val verifiedDate: String = "",
    @SerialName("verification_status") val verificationStatus: String? = null,
    @SerialName("is_packaged") val isPackaged: Boolean = false,
    val barcode: String? = null,
    val brand: String? = null,
    @SerialName("energy_derived") val energyDerived: Boolean = false,
    val method: String? = null,
)

// ---------------------------------------------------------------------------
// Enumerations
// ---------------------------------------------------------------------------

enum class FoodCategory(val key: String, val label: String, val emoji: String) {
    RICE_GRAINS_BREADS("rice_grains_breads", "Rice, Grains & Breads", "🍚"),
    DAL_LEGUMES("dal_legumes", "Dal & Legumes", "🫘"),
    VEGETABLES("vegetables", "Vegetables", "🥬"),
    FRUITS("fruits", "Fruits", "🍎"),
    NUTS_SEEDS("nuts_seeds", "Nuts & Seeds", "🥜"),
    DAIRY_EGGS("dairy_eggs", "Dairy & Eggs", "🥛"),
    MEAT_SEAFOOD("meat_seafood", "Meat & Seafood", "🐟"),
    CURRIES_DISHES("curries_dishes", "Curries & Dishes", "🍛"),
    BREAKFAST_TIFFIN("breakfast_tiffin", "Breakfast & Tiffin", "🥞"),
    SNACKS_SWEETS("snacks_sweets", "Snacks & Sweets", "🍬"),
    BEVERAGES("beverages", "Beverages", "🥤"),
    FATS_OILS_SPICES("fats_oils_spices", "Fats, Oils & Spices", "🧈"),
    PACKAGED_FOODS("packaged_foods", "Packaged Foods", "🛒"),
    INTERNATIONAL("international", "International", "🌍");

    companion object {
        fun fromKey(key: String?): FoodCategory =
            entries.firstOrNull { it.key == key } ?: CURRIES_DISHES
    }
}

enum class MealType(val key: String, val label: String) {
    BREAKFAST("breakfast", "Breakfast"),
    LUNCH("lunch", "Lunch"),
    DINNER("dinner", "Dinner"),
    SNACKS("snacks", "Snacks");

    companion object {
        fun fromKey(key: String?): MealType =
            entries.firstOrNull { it.key == key } ?: BREAKFAST

        /** Picks a sensible default meal based on the time of day (24h clock). */
        fun suggestedForHour(hour: Int): MealType = when (hour) {
            in 4..10 -> BREAKFAST
            in 11..14 -> LUNCH
            in 15..17 -> SNACKS
            in 18..23 -> DINNER
            else -> SNACKS
        }
    }
}

enum class Sex(val label: String) {
    FEMALE("Female"),
    MALE("Male"),
}

enum class ActivityLevel(val label: String, val factor: Double, val description: String) {
    SEDENTARY("Sedentary", 1.2, "Desk job, little or no exercise"),
    LIGHT("Lightly active", 1.375, "Light exercise 1–3 days a week"),
    MODERATE("Moderately active", 1.55, "Moderate exercise 3–5 days a week"),
    ACTIVE("Very active", 1.725, "Hard exercise 6–7 days a week"),
    ATHLETE("Athlete", 1.9, "Physical job or twice-daily training");

    companion object {
        fun fromName(name: String?): ActivityLevel =
            entries.firstOrNull { it.name == name } ?: LIGHT
    }
}

enum class DietPreference(val label: String, val proteinFactor: Double, val fatFraction: Double) {
    BALANCED("Balanced", 1.8, 0.25),
    HIGH_PROTEIN("High protein", 2.2, 0.25),
    VEGETARIAN("Vegetarian", 1.8, 0.25),
    VEGAN("Vegan", 1.8, 0.27),
    LOW_CARB("Lower carb", 2.0, 0.32);

    companion object {
        fun fromName(name: String?): DietPreference =
            entries.firstOrNull { it.name == name } ?: BALANCED
    }
}

enum class GoalDirection(val label: String) {
    LOSE("Fat loss"),
    MAINTAIN("Maintain"),
    GAIN("Lean gain"),
}

enum class FoodOrigin { SEED, DISCOVERED, CUSTOM }

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

// ---------------------------------------------------------------------------
// User profile
// ---------------------------------------------------------------------------

@Serializable
data class UserProfile(
    val name: String = "",
    val sex: Sex = Sex.FEMALE,
    val age: Int = 30,
    val heightCm: Double = 160.0,
    val weightKg: Double = 70.0,
    val targetWeightKg: Double = 62.0,
    val activityLevel: ActivityLevel = ActivityLevel.LIGHT,
    val paceKgPerWeek: Double = 0.5,
    val dietPreference: DietPreference = DietPreference.BALANCED,
    /** Adaptive adjustment suggested from weight trend (-400..+400 kcal/day). */
    val calorieAdjustment: Int = 0,
    val createdAtEpochDay: Long = 0L,
    val updatedAtEpochDay: Long = 0L,
) {
    val goalDirection: GoalDirection
        get() = when {
            targetWeightKg < weightKg - 0.4 -> GoalDirection.LOSE
            targetWeightKg > weightKg + 0.4 -> GoalDirection.GAIN
            else -> GoalDirection.MAINTAIN
        }

    val bmi: Double
        get() = if (heightCm > 0) weightKg / ((heightCm / 100.0) * (heightCm / 100.0)) else 0.0
}

data class WeightPoint(
    val epochDay: Long,
    val weightKg: Double,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
}

// ---------------------------------------------------------------------------
// Diary & discovery domain helpers
// ---------------------------------------------------------------------------

data class DayTotals(
    val caloriesKcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fiberG: Double = 0.0,
    val sugarG: Double = 0.0,
    val saturatedFatG: Double = 0.0,
    val sodiumMg: Double = 0.0,
) {
    companion object {
        fun from(entries: List<DiaryEntry>) = DayTotals(
            caloriesKcal = entries.sumOf { it.caloriesKcal },
            proteinG = entries.sumOf { it.proteinG },
            carbsG = entries.sumOf { it.carbsG },
            fatG = entries.sumOf { it.fatG },
            fiberG = entries.sumOf { it.fiberG ?: 0.0 },
            sugarG = entries.sumOf { it.sugarG ?: 0.0 },
            saturatedFatG = entries.sumOf { it.saturatedFatG ?: 0.0 },
            sodiumMg = entries.sumOf { it.sodiumMg ?: 0.0 },
        )
    }
}

/** Plain view of a diary row used by UI and progress calculations. */
data class DiaryEntry(
    val id: Long,
    val dateEpochDay: Long,
    val meal: MealType,
    val foodId: String?,
    val foodName: String,
    val brand: String?,
    val quantityGrams: Double,
    val servingLabel: String,
    val servingCount: Double,
    val basis: String,
    val nutrition: Nutrition,
) {
    val caloriesKcal: Double get() = nutrition.caloriesKcal
    val proteinG: Double get() = nutrition.proteinG
    val carbsG: Double get() = nutrition.carbsG
    val fatG: Double get() = nutrition.fatG
    val saturatedFatG: Double? get() = nutrition.saturatedFatG
    val fiberG: Double? get() = nutrition.fiberG
    val sugarG: Double? get() = nutrition.sugarG
    val sodiumMg: Double? get() = nutrition.sodiumMg
}
