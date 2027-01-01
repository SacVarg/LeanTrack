package com.sacvarg.leantrack.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Database(
    entities = [
        FoodEntity::class,
        FoodFtsEntity::class,
        DiaryEntryEntity::class,
        WeightEntryEntity::class,
        WaterLogEntity::class,
        DiscoveryRequestEntity::class,
        MetaEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class LeanTrackDatabase : RoomDatabase() {
    abstract fun foodDao(): FoodDao
    abstract fun diaryDao(): DiaryDao
    abstract fun weightDao(): WeightDao
    abstract fun waterDao(): WaterDao
    abstract fun discoveryDao(): DiscoveryDao
    abstract fun metaDao(): MetaDao

    companion object {
        const val NAME = "leantrack.db"

        fun create(context: Context): LeanTrackDatabase =
            Room.databaseBuilder(context.applicationContext, LeanTrackDatabase::class.java, NAME)
                .fallbackToDestructiveMigration()
                .build()

        fun inMemory(context: Context): LeanTrackDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, LeanTrackDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}

/**
 * Manual synchronisation of the FTS4 `food_search` table. The FTS table is an index only —
 * the `foods` table is the source of truth — and every insert/update/delete of a food must be
 * followed by the matching call here. Queries use unicode61 tokenisation with prefix matching.
 */
class FtsIndex(private val db: LeanTrackDatabase) {
    suspend fun upsert(entity: FoodEntity) = withContext(Dispatchers.IO) {
        val w = db.openHelper.writableDatabase
        w.execSQL("DELETE FROM food_search WHERE food_id = ?", arrayOf<Any>(entity.id))
        w.execSQL(
            "INSERT INTO food_search(food_id, name, aliases, regional, category) VALUES (?, ?, ?, ?, ?)",
            arrayOf<Any>(entity.id, entity.name, entity.aliasesJson, entity.regionalNamesJson, entity.category.replace('_', ' ')),
        )
    }

    suspend fun delete(foodId: String) = withContext(Dispatchers.IO) {
        db.openHelper.writableDatabase.execSQL("DELETE FROM food_search WHERE food_id = ?", arrayOf<Any>(foodId))
    }

    /** Rebuilds the whole index from `foods` in one statement. Call inside or outside a transaction. */
    suspend fun rebuild() = withContext(Dispatchers.IO) {
        val w = db.openHelper.writableDatabase
        w.execSQL("DELETE FROM food_search")
        w.execSQL(
            "INSERT INTO food_search(food_id, name, aliases, regional, category) " +
                "SELECT id, name, aliasesJson, regionalNamesJson, replace(category, '_', ' ') FROM foods"
        )
    }

    /**
     * Returns ids of foods whose name/aliases/regional/category match all query tokens (prefix
     * matching). Tokens are sanitised to letters/digits so FTS query syntax cannot be injected.
     */
    suspend fun searchIds(query: String, limit: Int = 100): Set<String> = withContext(Dispatchers.IO) {
        val tokens = com.sacvarg.leantrack.search.SearchText.normalize(query)
            .split(' ')
            .filter { it.length >= 2 }
            .distinct()
            .take(5)
        if (tokens.isEmpty()) return@withContext emptySet()
        val match = tokens.joinToString(" AND ") { "$it*" }
        val result = LinkedHashSet<String>()
        db.openHelper.readableDatabase.query(
            "SELECT food_id FROM food_search WHERE food_search MATCH ? LIMIT ?",
            arrayOf<Any>(match, limit),
        ).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getString(0)
        }
        result
    }
}
