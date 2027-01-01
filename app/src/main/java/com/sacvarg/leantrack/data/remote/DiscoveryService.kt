package com.sacvarg.leantrack.data.remote

import com.sacvarg.leantrack.core.model.DiscoveredFood
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.scanner.BarcodeValidator
import com.sacvarg.leantrack.search.FoodSearchEngine
import com.sacvarg.leantrack.search.SearchText
import kotlinx.coroutines.CancellationException

sealed interface ProviderSearchOutcome {
    data class Success(
        val results: List<DiscoveredFood>,
        val providerId: String,
        val providerName: String,
    ) : ProviderSearchOutcome

    /** At least one provider responded but had no usable match. */
    data class NotFound(val details: List<String>) : ProviderSearchOutcome

    /** No provider could be queried (all unconfigured or network errors) — worth retrying. */
    data class Unavailable(val details: List<String>) : ProviderSearchOutcome
}

sealed interface BarcodeOutcome {
    data class Found(val food: DiscoveredFood, val providerId: String, val providerName: String) : BarcodeOutcome
    data class NotFound(val details: List<String>) : BarcodeOutcome
    data class Unavailable(val details: List<String>) : BarcodeOutcome
}

/**
 * Queries the configured online providers in order and sanitises every result before it can be
 * stored locally. Providers are tried in the order supplied (Open Food Facts first for Indian
 * packaged products, then USDA FoodData Central for whole foods).
 */
class DiscoveryService(private val providers: List<NutritionProvider>) {

    suspend fun search(query: String): ProviderSearchOutcome {
        val details = mutableListOf<String>()
        var anyResponded = false
        for (provider in providers) {
            if (!provider.isConfigured()) {
                details += "${provider.displayName}: not configured"
                continue
            }
            try {
                val cleaned = provider.search(query, 5).mapNotNull { sanitize(it) }
                anyResponded = true
                if (cleaned.isNotEmpty()) {
                    val q = SearchText.normalize(query)
                    val sorted = cleaned.sortedWith(
                        compareByDescending<DiscoveredFood> { FoodSearchEngine.similarity(q, SearchText.normalize(it.name)) }
                            .thenByDescending { it.nutrition.fiberG != null }
                    )
                    return ProviderSearchOutcome.Success(sorted, provider.id, provider.displayName)
                }
                details += "${provider.displayName}: no usable match"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                details += "${provider.displayName}: ${e.message ?: "network error"}"
            }
        }
        return if (anyResponded) ProviderSearchOutcome.NotFound(details) else ProviderSearchOutcome.Unavailable(details)
    }

    suspend fun findByBarcode(candidates: List<String>): BarcodeOutcome {
        val details = mutableListOf<String>()
        var anyResponded = false
        for (provider in providers) {
            if (!provider.isConfigured()) continue
            for (code in candidates) {
                try {
                    val food = provider.findByBarcode(code)
                    anyResponded = true
                    if (food != null) {
                        val clean = sanitize(food)
                        if (clean != null) return BarcodeOutcome.Found(clean, provider.id, provider.displayName)
                        details += "${provider.displayName}: product data incomplete"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    details += "${provider.displayName}: ${e.message ?: "network error"}"
                }
            }
        }
        return if (anyResponded) BarcodeOutcome.NotFound(details) else BarcodeOutcome.Unavailable(details)
    }

    /** Validates and normalises provider data; returns null when the record is not trustworthy. */
    fun sanitize(food: DiscoveredFood): DiscoveredFood? {
        val name = food.name.trim().replace(Regex("\\s+"), " ")
        if (name.length !in 2..90) return null
        val n = food.nutrition
        if (!n.caloriesKcal.isFinite() || n.caloriesKcal !in 0.0..900.0) return null
        if (!n.proteinG.isFinite() || n.proteinG !in 0.0..100.0) return null
        if (!n.carbsG.isFinite() || n.carbsG !in 0.0..100.0) return null
        if (!n.fatG.isFinite() || n.fatG !in 0.0..100.0) return null
        if (n.caloriesKcal == 0.0 && n.proteinG + n.carbsG + n.fatG == 0.0) return null

        var sat = n.saturatedFatG?.takeIf { it.isFinite() && it in 0.0..100.0 }
        if (sat != null && sat > n.fatG + 0.5) sat = null
        val fiber = n.fiberG?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val sugar = n.sugarG?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val sodium = n.sodiumMg?.takeIf { it.isFinite() && it in 0.0..40_000.0 }
        val serving = food.servingGrams?.takeIf { it.isFinite() && it in 1.0..3000.0 }
        val basis = if (food.basis == "per_100ml") "per_100ml" else "per_100g"
        val barcode = food.barcode?.let { BarcodeValidator.clean(it) }?.takeIf { it.length in 8..14 }
        val cleanNutrition = Nutrition(
            caloriesKcal = n.caloriesKcal,
            proteinG = n.proteinG,
            carbsG = n.carbsG,
            fatG = n.fatG,
            saturatedFatG = sat,
            fiberG = fiber,
            sugarG = sugar,
            sodiumMg = sodium,
        )
        return food.copy(
            name = name,
            basis = basis,
            nutrition = cleanNutrition,
            servingGrams = serving,
            servingLabel = food.servingLabel?.trim()?.takeIf { it.isNotEmpty() } ?: serving?.let { "${it.toInt()} ${if (basis == "per_100ml") "ml" else "g"}" },
            barcode = barcode,
            aliases = food.aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(10),
            sourceId = food.sourceId.trim().ifBlank { name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') },
        )
    }
}
