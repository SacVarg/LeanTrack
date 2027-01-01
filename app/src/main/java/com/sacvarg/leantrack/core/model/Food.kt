package com.sacvarg.leantrack.core.model

/** Domain model for a food available to the diary (seeded, discovered or custom). */
data class Food(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val regionalNames: List<String> = emptyList(),
    val category: String = "curries_dishes",
    val cuisine: String = "indian",
    val region: String? = null,
    val preparation: String? = null,
    val foodState: String? = null,
    val nutritionBasis: String = "per_100g",
    val nutrition: Nutrition = Nutrition(),
    val servingSizes: List<ServingSize> = emptyList(),
    val source: String = "",
    val sourceId: String = "",
    val sourceUrl: String = "",
    val confidence: String = "medium",
    val verifiedDate: String = "",
    val verificationStatus: String? = null,
    val isPackaged: Boolean = false,
    val barcode: String? = null,
    val brand: String? = null,
    val origin: FoodOrigin = FoodOrigin.SEED,
    val timesSelected: Int = 0,
    val lastSelectedAt: Long? = null,
    val energyDerived: Boolean = false,
    val method: String? = null,
) {
    val isPer100Ml: Boolean get() = nutritionBasis == "per_100ml"
    val basisUnit: String get() = if (isPer100Ml) "ml" else "g"
    val defaultServing: ServingSize
        get() = servingSizes.firstOrNull() ?: ServingSize(if (isPer100Ml) "100 ml" else "100 g", 100.0)
    val categoryEnum: FoodCategory get() = FoodCategory.fromKey(category)
}

fun FoodAsset.toFood(): Food = Food(
    id = id,
    name = name,
    aliases = aliases,
    regionalNames = regionalNames,
    category = category,
    cuisine = cuisine,
    region = region,
    preparation = preparation,
    foodState = foodState,
    nutritionBasis = nutritionBasis,
    nutrition = nutrition,
    servingSizes = servingSizes,
    source = source,
    sourceId = sourceId,
    sourceUrl = sourceUrl,
    confidence = confidence,
    verifiedDate = verifiedDate,
    verificationStatus = verificationStatus,
    isPackaged = isPackaged,
    barcode = barcode,
    brand = brand,
    origin = FoodOrigin.SEED,
    energyDerived = energyDerived,
    method = method,
)

/** A nutrition record returned by an online provider (USDA FDC or Open Food Facts). */
data class DiscoveredFood(
    val providerId: String,
    val sourceId: String,
    val name: String,
    val brand: String? = null,
    val basis: String = "per_100g",
    val nutrition: Nutrition,
    val servingGrams: Double? = null,
    val servingLabel: String? = null,
    val barcode: String? = null,
    val sourceUrl: String,
    val confidence: String = "medium",
    val aliases: List<String> = emptyList(),
    val category: String? = null,
)

data class DailyTotals(
    val dateEpochDay: Long,
    val totals: DayTotals,
    val entryCount: Int,
)
