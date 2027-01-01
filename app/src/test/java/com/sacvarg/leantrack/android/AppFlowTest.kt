package com.sacvarg.leantrack.android

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.MealType
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.core.model.ServingSize
import com.sacvarg.leantrack.core.model.ThemeMode
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.data.db.FtsIndex
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.prefs.UserPreferences
import com.sacvarg.leantrack.data.repository.DiaryRepository
import com.sacvarg.leantrack.data.repository.FoodRepository
import com.sacvarg.leantrack.data.repository.ProgressRepository
import com.sacvarg.leantrack.data.seed.FoodAssetSeeder
import com.sacvarg.leantrack.data.seed.SeedState
import com.sacvarg.leantrack.search.FoodSearchEngine
import com.sacvarg.leantrack.search.MatchType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Robolectric integration tests covering the real Room database, the bundled JSON assets,
 * the FTS index, search, the diary, progress and DataStore preferences on a phone-like runtime.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppFlowTest {

    private lateinit var context: Context
    private lateinit var db: LeanTrackDatabase
    private lateinit var fts: FtsIndex
    private lateinit var seeder: FoodAssetSeeder
    private lateinit var repo: FoodRepository
    private lateinit var diary: DiaryRepository
    private lateinit var progress: ProgressRepository
    private lateinit var prefs: UserPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = LeanTrackDatabase.inMemory(context)
        fts = FtsIndex(db)
        seeder = FoodAssetSeeder(context, db)
        repo = FoodRepository(db, seeder, fts, FoodSearchEngine())
        diary = DiaryRepository(db, repo)
        progress = ProgressRepository(db)
        prefs = UserPreferences(context)
        runBlocking { prefs.clearAll() }
    }

    @After
    fun tearDown() {
        runBlocking { prefs.clearAll() }
        db.close()
    }

    @Test
    fun seedsBundledDatabaseAndSearchesOffline() = runBlocking {
        repo.ensureSeeded()
        val state = repo.seedState.value
        assertTrue("Expected Ready but was $state", state is SeedState.Ready)
        state as SeedState.Ready

        val manifest = seeder.loadManifest()
        assertTrue("Dataset must have at least 1500 foods", manifest.totalFoods >= 1500)
        assertEquals(manifest.totalFoods, state.totalFoods)
        assertEquals(manifest.totalFoods, repo.totalFoods())
        // Every seeded row made it into Room and the FTS table was populated.
        assertEquals(manifest.totalFoods, db.foodDao().seedCount())
        assertTrue(fts.searchIds("biryani").isNotEmpty())

        // Typo-tolerant and regional search through repository (offline, no network).
        val biryani = repo.search("biriyani")
        assertTrue(biryani.results.isNotEmpty())
        assertTrue(biryani.results.any { it.food.name.contains("Biryani", ignoreCase = true) })
        assertFalse(biryani.shouldDiscover)

        val idli = repo.search("idli")
        assertTrue(idli.results.isNotEmpty())
        assertTrue(idli.results.first().food.name.contains("Idli", ignoreCase = true))
        assertTrue(idli.results.first().matchType == MatchType.EXACT || idli.results.first().matchType == MatchType.PREFIX || idli.results.first().matchType == MatchType.PARTIAL)

        val appam = repo.search("appam")
        assertTrue(appam.results.isNotEmpty())

        // Category filter and sort still apply to the visible result set.
        val fruit = repo.search("", category = "fruits", sort = com.sacvarg.leantrack.data.repository.FoodSort.NAME, limit = 10)
        assertTrue(fruit.results.isNotEmpty())
        assertTrue(fruit.results.all { it.food.category == "fruits" })
        val names = fruit.results.map { it.food.name.lowercase() }
        assertEquals(names.sorted(), names)

        // Unknown dish triggers the online discovery suggestion.
        val unknown = repo.search("zzzqqqxyz")
        assertTrue(unknown.shouldDiscover)

        // Custom food lifecycle: saved, searchable, then deleted.
        val custom = Food(
            id = "",
            name = "Amma's Special Puttu",
            category = "breakfast_tiffin",
            nutrition = Nutrition(caloriesKcal = 150.0, proteinG = 3.0, carbsG = 32.0, fatG = 1.0),
            servingSizes = listOf(ServingSize("1 cup", 120.0)),
            source = "Test",
        )
        val saved = repo.saveCustomFood(custom)
        assertTrue(saved.id.startsWith("custom:"))
        val found = repo.search("amma special puttu")
        assertTrue(found.results.any { it.food.id == saved.id })
        assertTrue(found.results.take(3).any { it.food.id == saved.id })

        repo.deleteCustomFood(saved.id)
        assertTrue(repo.search("amma special puttu").results.none { it.food.id == saved.id })

        // Custom food input validation: names are trimmed/collapsed and implausible values rejected.
        val spaced = repo.saveCustomFood(custom.copy(name = "  Amma's   Special   Puttu  "))
        assertEquals("Amma's Special Puttu", spaced.name)
        repo.deleteCustomFood(spaced.id)
        var rejected = false
        try { repo.saveCustomFood(custom.copy(name = "   ")) } catch (e: IllegalArgumentException) { rejected = true }
        assertTrue("blank name should be rejected", rejected)
        rejected = false
        try { repo.saveCustomFood(custom.copy(name = "A".repeat(121))) } catch (e: IllegalArgumentException) { rejected = true }
        assertTrue("over-long name should be rejected", rejected)
        rejected = false
        try { repo.saveCustomFood(custom.copy(nutrition = Nutrition(caloriesKcal = 400.0, proteinG = 140.0, carbsG = 10.0, fatG = 10.0))) } catch (e: IllegalArgumentException) { rejected = true }
        assertTrue("macros over 100 g should be rejected", rejected)
        rejected = false
        try { repo.saveCustomFood(custom.copy(servingSizes = listOf(ServingSize("1 cup", 0.0)))) } catch (e: IllegalArgumentException) { rejected = true }
        assertTrue("non-positive serving size should be rejected", rejected)

        // Re-running the seeder is a no-op (dataset version + count unchanged).
        val (againCount, _) = seeder.seedIfNeeded()
        assertEquals(manifest.totalFoods, againCount)
        assertEquals(manifest.totalFoods, repo.totalFoods())
    }

    @Test
    fun diarySnapshotPortionEditsProgressAndPreferences() = runBlocking {
        repo.ensureSeeded()
        val idli = repo.search("idli").results.first().food
        val day = LocalDate.of(2026, 1, 10).toEpochDay()

        val entryId = diary.addFood(idli, 150.0, MealType.BREAKFAST, day, "1 idli", 3.0)
        val entries = diary.observeEntries(day).first()
        assertEquals(1, entries.size)
        val entry = entries.first()
        assertEquals("1 idli", entry.servingLabel)
        assertEquals(3.0, entry.servingCount, 0.0001)
        assertEquals(idli.nutrition.caloriesKcal * 1.5, entry.caloriesKcal, 0.0001)
        assertEquals(idli.nutrition.proteinG * 1.5, entry.proteinG, 0.0001)

        val totals = diary.observeDailyTotals().first()[day]
        assertNotNull(totals)
        assertEquals(idli.nutrition.caloriesKcal * 1.5, totals!!.caloriesKcal, 0.0001)
        assertEquals(1, diary.observeEntryCounts().first()[day])

        // Editing the portion re-scales the entry.
        diary.updatePortion(entryId, 300.0, MealType.LUNCH, "1 idli", 6.0)
        val updated = diary.observeEntries(day).first().first()
        assertEquals(MealType.LUNCH, updated.meal)
        assertEquals(idli.nutrition.caloriesKcal * 3.0, updated.caloriesKcal, 0.0001)

        // Snapshot semantics: editing the underlying custom food does not rewrite diary history.
        val custom = repo.saveCustomFood(
            Food(
                id = "",
                name = "Snapshot Test Curry",
                nutrition = Nutrition(caloriesKcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0),
            )
        )
        val snapshotDay = day + 1
        diary.addFood(custom, 200.0, MealType.DINNER, snapshotDay, "1 bowl", 2.0)
        repo.saveCustomFood(custom.copy(nutrition = Nutrition(caloriesKcal = 400.0, proteinG = 20.0, carbsG = 40.0, fatG = 8.0)))
        val snapshot = diary.observeEntries(snapshotDay).first().first()
        assertEquals(200.0, snapshot.caloriesKcal, 0.0001)
        assertEquals(10.0, snapshot.proteinG, 0.0001)

        diary.deleteEntry(entryId)
        assertTrue(diary.observeEntries(day).first().isEmpty())

        // Weight upsert (same day replaces) and deletion.
        progress.upsertWeight(LocalDate.of(2026, 1, 1), 80.0)
        progress.upsertWeight(LocalDate.of(2026, 1, 1), 79.6)
        progress.upsertWeight(LocalDate.of(2026, 1, 8), 79.0)
        assertEquals(2, progress.observeWeights().first().size)
        assertEquals(79.6, progress.getWeights().first().weightKg, 0.0001)
        progress.deleteWeight(LocalDate.of(2026, 1, 8).toEpochDay())
        assertEquals(1, progress.getWeights().size)

        // Water log clamps at zero and accumulates.
        progress.addWater(day, 250)
        progress.addWater(day, 500)
        assertEquals(750, progress.observeWater(day).first())
        progress.addWater(day, -2000)
        assertEquals(0, progress.observeWater(day).first())

        // Preferences: profile, onboarding flag and settings round-trip.
        assertFalse(prefs.isOnboardingComplete())
        val profile = UserProfile(name = "Asha", weightKg = 70.0, targetWeightKg = 63.0)
        prefs.saveProfile(profile)
        prefs.completeOnboarding()
        assertTrue(prefs.isOnboardingComplete())
        assertEquals("Asha", prefs.getProfile().name)
        assertEquals(63.0, prefs.getProfile().targetWeightKg, 0.0001)

        val defaults = prefs.getSettings()
        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertTrue(defaults.discoveryEnabled)
        prefs.updateSettings { it.copy(themeMode = ThemeMode.DARK, discoveryEnabled = false, usdaApiKeyOverride = "  DEMO-KEY  ") }
        val saved = prefs.getSettings()
        assertEquals(ThemeMode.DARK, saved.themeMode)
        assertFalse(saved.discoveryEnabled)
        assertEquals("DEMO-KEY", saved.usdaApiKeyOverride)
        prefs.setLastAdjustmentDay(1234L)
        assertEquals(1234L, prefs.lastAdjustmentDayFlow.first())
        prefs.clearLastAdjustmentDay()
        assertEquals(null, prefs.lastAdjustmentDayFlow.first())
    }
}
