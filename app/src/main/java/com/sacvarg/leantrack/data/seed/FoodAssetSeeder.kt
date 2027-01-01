package com.sacvarg.leantrack.data.seed

import android.content.Context
import androidx.room.withTransaction
import com.sacvarg.leantrack.core.model.FoodAsset
import com.sacvarg.leantrack.core.model.NutritionManifest
import com.sacvarg.leantrack.core.model.toFood
import com.sacvarg.leantrack.data.db.FoodEntity
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.db.MetaEntity
import com.sacvarg.leantrack.data.db.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

sealed interface SeedState {
    data object Loading : SeedState
    data class Seeding(val progress: Float, val message: String) : SeedState
    data class Ready(val totalFoods: Int, val datasetGenerated: String) : SeedState
    data class Error(val message: String) : SeedState
}

/**
 * Loads `assets/nutrition/manifest.json` and every food JSON file into Room, then builds the FTS
 * index. Re-seeds when the manifest `dataset_version` changes. All records are pre-validated by
 * `tools/db/validate_food_db.py` and `NutritionAssetValidatorTest`.
 */
class FoodAssetSeeder(
    private val context: Context,
    private val db: LeanTrackDatabase,
    private val onProgress: (Float, String) -> Unit = { _, _ -> },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun loadManifest(): NutritionManifest = withContext(Dispatchers.IO) {
        val text = context.assets.open(ASSET_DIR + "/" + MANIFEST).bufferedReader().use { it.readText() }
        json.decodeFromString<NutritionManifest>(text)
    }

    suspend fun seedIfNeeded(progress: ((Float, String) -> Unit)? = null): Pair<Int, NutritionManifest> = withContext(Dispatchers.IO) {
        val onProgress = progress ?: this@FoodAssetSeeder.onProgress
        val manifest = loadManifest()
        val existingVersion = db.metaDao().get(KEY_DATASET_VERSION)?.toIntOrNull()
        val existingCount = db.foodDao().seedCount()
        if (existingVersion == manifest.datasetVersion && existingCount > 0) {
            return@withContext existingCount to manifest
        }
        onProgress(0.02f, "Reading nutrition database…")
        val entities = ArrayList<FoodEntity>(manifest.totalFoods + 8)
        val files = manifest.files
        files.forEachIndexed { index, entry ->
            val text = context.assets.open("$ASSET_DIR/${entry.file}").bufferedReader().use { it.readText() }
            val assets = json.decodeFromString<List<FoodAsset>>(text)
            assets.forEach { assetsItem -> entities += assetsItem.toFood().toEntity() }
            onProgress(0.05f + 0.55f * (index + 1) / files.size.coerceAtLeast(1), "Loading ${entry.file}…")
        }

        onProgress(0.65f, "Saving ${entities.size} foods on device…")
        db.withTransaction {
            // Replace only previously seeded rows so custom/discovered foods survive a dataset upgrade.
            db.openHelper.writableDatabase.execSQL("DELETE FROM foods WHERE origin = 'SEED'")
            entities.chunked(250).forEach { batch -> db.foodDao().insertAll(batch) }
            db.metaDao().put(MetaEntity(KEY_DATASET_VERSION, manifest.datasetVersion.toString()))
        }
        onProgress(0.85f, "Building search index…")
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL("DELETE FROM food_search")
            db.openHelper.writableDatabase.execSQL(
                "INSERT INTO food_search(food_id, name, aliases, regional, category) " +
                    "SELECT id, name, aliasesJson, regionalNamesJson, replace(category, '_', ' ') FROM foods"
            )
        }
        onProgress(1f, "Database ready")
        entities.size to manifest
    }

    companion object {
        const val ASSET_DIR = "nutrition"
        const val MANIFEST = "manifest.json"
        const val KEY_DATASET_VERSION = "dataset_version"
    }
}
