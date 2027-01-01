package com.sacvarg.leantrack.android

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.sacvarg.leantrack.core.model.DiscoveredFood
import com.sacvarg.leantrack.core.model.FoodOrigin
import com.sacvarg.leantrack.core.model.Nutrition
import com.sacvarg.leantrack.data.db.DiscoveryRequestEntity
import com.sacvarg.leantrack.data.db.DiscoveryStatus
import com.sacvarg.leantrack.data.db.FtsIndex
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.prefs.UserPreferences
import com.sacvarg.leantrack.data.remote.DiscoveryService
import com.sacvarg.leantrack.data.remote.NutritionProvider
import com.sacvarg.leantrack.data.remote.ProviderSearchOutcome
import com.sacvarg.leantrack.data.repository.DiscoveryProcessor
import com.sacvarg.leantrack.data.repository.DiscoveryRepository
import com.sacvarg.leantrack.data.repository.EnqueueOutcome
import com.sacvarg.leantrack.data.repository.FoodRepository
import com.sacvarg.leantrack.data.seed.FoodAssetSeeder
import com.sacvarg.leantrack.data.work.DiscoveryScheduler
import com.sacvarg.leantrack.search.FoodSearchEngine
import com.sacvarg.leantrack.search.SearchText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

private class FakeProvider(
    override val id: String = "fake",
    override val displayName: String = "Fake Provider",
    private val handler: suspend (String) -> List<DiscoveredFood>,
) : NutritionProvider {
    var configured: Boolean = true
    val queries = mutableListOf<String>()
    override suspend fun isConfigured(): Boolean = configured
    override suspend fun search(query: String, limit: Int): List<DiscoveredFood> {
        queries += query
        return handler(query).take(limit)
    }
    override suspend fun findByBarcode(barcode: String): DiscoveredFood? = null
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DiscoveryFlowTest {

    private lateinit var context: Context
    private lateinit var db: LeanTrackDatabase
    private lateinit var prefs: UserPreferences
    private lateinit var repo: FoodRepository
    private var now = 1_700_000_000_000L

    private val ragiMalt = DiscoveredFood(
        providerId = "fake",
        sourceId = "f1",
        name = "Ragi Malt Health Drink",
        brand = "TestBrand",
        basis = "per_100g",
        nutrition = Nutrition(caloriesKcal = 380.0, proteinG = 8.0, carbsG = 80.0, fatG = 2.0, fiberG = 4.0),
        servingGrams = 30.0,
        servingLabel = "30 g",
        barcode = "8901030865275",
        sourceUrl = "https://example.org/food/f1",
        confidence = "medium",
        category = "packaged_foods",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = LeanTrackDatabase.inMemory(context)
        val fts = FtsIndex(db)
        val seeder = FoodAssetSeeder(context, db)
        repo = FoodRepository(db, seeder, fts, FoodSearchEngine())
        prefs = UserPreferences(context)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(java.util.concurrent.Executors.newSingleThreadExecutor()).build(),
        )
        runBlocking {
            prefs.clearAll()
            repo.ensureSeeded()
        }
    }

    @After
    fun tearDown() {
        runBlocking { prefs.clearAll() }
        db.close()
    }

    private fun provider(configured: Boolean = true, search: suspend (String) -> List<DiscoveredFood>) =
        FakeProvider(handler = search).also { it.configured = configured }

    private fun processor(provider: FakeProvider): DiscoveryProcessor =
        DiscoveryProcessor(db.discoveryDao(), repo, DiscoveryService(listOf(provider)), prefs, clock = { now })

    private suspend fun enqueue(query: String): Long = db.discoveryDao().insert(
        DiscoveryRequestEntity(query = query, normalizedQuery = SearchText.canonicalTokens(query).joinToString(" "), createdAt = now, updatedAt = now)
    )

    @Test
    fun discoveryStoresSanitisedResultAndMakesItSearchable() = runBlocking {
        val provider = provider { listOf(ragiMalt) }
        val id = enqueue("ragi malt")
        val result = processor(provider).processPending()
        assertEquals(1, result.processed)
        assertEquals(1, result.completed)
        assertEquals(0, result.pendingRemaining)
        assertFalse(result.retryNeeded)
        assertEquals(listOf("ragi malt"), provider.queries)

        val row = db.discoveryDao().getById(id)
        assertNotNull(row)
        assertEquals(DiscoveryStatus.COMPLETED, row!!.status)
        assertEquals("fake", row.provider)
        assertEquals("discovered:fake:f1", row.resultFoodId)

        val stored = repo.getFood("discovered:fake:f1")
        assertNotNull(stored)
        assertEquals(FoodOrigin.DISCOVERED, stored!!.origin)
        assertEquals("Fake Provider (online discovery)", stored.source)
        assertEquals(380.0, stored.nutrition.caloriesKcal, 0.001)
        assertTrue(stored.isPackaged)
        assertEquals("8901030865275", stored.barcode)
        assertTrue(stored.aliases.any { it.contains("TestBrand") })

        // The discovered item is immediately searchable offline.
        val results = repo.search("ragi malt health drink")
        assertTrue(results.results.any { it.food.id == "discovered:fake:f1" })

        // A later request for the same food resolves from the local database via AlreadyFound.
        val discoveryRepo = DiscoveryRepository(db, prefs, DiscoveryScheduler(context), DiscoveryService(listOf(provider)), clock = { now })
        val again = discoveryRepo.requestDiscovery("ragi malt")
        assertTrue(again is EnqueueOutcome.AlreadyFound)
        assertEquals("discovered:fake:f1", (again as EnqueueOutcome.AlreadyFound).food.id)
        assertEquals(1, provider.queries.size) // no second network call
    }

    @Test
    fun invalidProviderDataIsRejectedAndNotFoundIsRemembered() = runBlocking {
        val provider = provider {
            listOf(
                ragiMalt.copy(name = "Impossible Cereal", nutrition = Nutrition(caloriesKcal = 5000.0, proteinG = 1.0, carbsG = 1.0, fatG = 1.0)),
                ragiMalt.copy(name = "Zero Food", nutrition = Nutrition(caloriesKcal = 0.0, proteinG = 0.0, carbsG = 0.0, fatG = 0.0)),
                ragiMalt.copy(name = "X", nutrition = Nutrition(caloriesKcal = 100.0, proteinG = 1.0, carbsG = 1.0, fatG = 1.0)),
            )
        }
        val id = enqueue("mystery powder")
        val result = processor(provider).processPending()
        assertEquals(1, result.notFound)
        assertEquals(0, result.completed)
        val row = db.discoveryDao().getById(id)!!
        assertEquals(DiscoveryStatus.NOT_FOUND, row.status)
        assertNull(row.resultFoodId)
        assertTrue(repo.search("mystery powder").results.none { it.food.origin == FoodOrigin.DISCOVERED })

        // Automatic retries are cooled down for 30 days after NOT_FOUND.
        val discoveryRepo = DiscoveryRepository(db, prefs, DiscoveryScheduler(context), DiscoveryService(listOf(provider)), clock = { now + 60_000 })
        val cooled = discoveryRepo.requestDiscovery("mystery powder")
        assertTrue(cooled is EnqueueOutcome.Cooldown)
        assertTrue((cooled as EnqueueOutcome.Cooldown).retryAfterMillis in 1..DiscoveryRepository.NOT_FOUND_COOLDOWN_MS)
        // After the cooldown elapses, an automatic request is allowed again.
        val laterRepo = DiscoveryRepository(db, prefs, DiscoveryScheduler(context), DiscoveryService(listOf(provider)), clock = { now + DiscoveryRepository.NOT_FOUND_COOLDOWN_MS + 1 })
        now += DiscoveryRepository.NOT_FOUND_COOLDOWN_MS + 1
        assertTrue(laterRepo.requestDiscovery("mystery powder") is EnqueueOutcome.Enqueued)
    }

    @Test
    fun providerFailuresRetryWithBackoffCapAndDisabledDiscoveryStopsWork() = runBlocking {
        val failing = provider { throw IOException("network down") }
        val id = enqueue("offline dish")
        val proc = processor(failing)
        // Three attempts are recorded before the request is parked as FAILED.
        val r1 = proc.processPending()
        assertEquals(0, r1.processed)
        assertTrue(r1.retryNeeded)
        assertEquals(DiscoveryStatus.PENDING, db.discoveryDao().getById(id)!!.status)
        assertEquals(1, db.discoveryDao().getById(id)!!.attempts)
        proc.processPending()
        assertEquals(DiscoveryStatus.PENDING, db.discoveryDao().getById(id)!!.status)
        val r3 = proc.processPending()
        assertEquals(1, r3.failed)
        assertEquals(0, r3.pendingRemaining)
        val failed = db.discoveryDao().getById(id)!!
        assertEquals(DiscoveryStatus.FAILED, failed.status)
        assertEquals(DiscoveryProcessor.MAX_ATTEMPTS, failed.attempts)

        // Failed requests are also cooled down automatically (24 h).
        val discoveryRepo = DiscoveryRepository(db, prefs, DiscoveryScheduler(context), DiscoveryService(listOf(failing)), clock = { now })
        assertTrue(discoveryRepo.requestDiscovery("offline dish") is EnqueueOutcome.Cooldown)

        // Turning discovery off parks new queued work instead of hitting the network.
        prefs.updateSettings { it.copy(discoveryEnabled = false) }
        val id2 = enqueue("another dish")
        val provider2 = provider { listOf(ragiMalt) }
        val result = processor(provider2).processPending()
        assertEquals(0, result.processed)
        assertEquals(1, result.failed)
        assertTrue(provider2.queries.isEmpty())
        assertEquals(DiscoveryStatus.FAILED, db.discoveryDao().getById(id2)!!.status)

        assertTrue(discoveryRepo.requestDiscovery("ragi malt") is EnqueueOutcome.Disabled)
        assertTrue(discoveryRepo.requestDiscovery("a") is EnqueueOutcome.Skipped)

        // Unconfigured providers are skipped and reported as unavailable.
        prefs.updateSettings { it.copy(discoveryEnabled = true) }
        val unconfigured = provider(configured = false) { listOf(ragiMalt) }
        val service = DiscoveryService(listOf(unconfigured))
        val outcome = service.search("ragi malt")
        assertTrue(outcome is ProviderSearchOutcome.Unavailable)
        assertTrue((outcome as ProviderSearchOutcome.Unavailable).details.any { it.contains("not configured") })
        assertTrue(unconfigured.queries.isEmpty())
    }
}
