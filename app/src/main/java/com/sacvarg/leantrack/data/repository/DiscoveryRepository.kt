package com.sacvarg.leantrack.data.repository

import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.data.db.DiscoveryDao
import com.sacvarg.leantrack.data.db.DiscoveryRequestEntity
import com.sacvarg.leantrack.data.db.DiscoveryStatus
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.db.toDomain
import com.sacvarg.leantrack.data.prefs.UserPreferences
import com.sacvarg.leantrack.data.remote.BarcodeOutcome
import com.sacvarg.leantrack.data.remote.DiscoveryService
import com.sacvarg.leantrack.data.remote.ProviderSearchOutcome
import com.sacvarg.leantrack.data.work.DiscoveryScheduler
import com.sacvarg.leantrack.scanner.BarcodeValidator
import com.sacvarg.leantrack.search.SearchText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

sealed interface EnqueueOutcome {
    data class Enqueued(val requestId: Long, val normalizedQuery: String) : EnqueueOutcome
    data object AlreadyPending : EnqueueOutcome
    data class AlreadyFound(val food: Food) : EnqueueOutcome
    data class Cooldown(val retryAfterMillis: Long) : EnqueueOutcome
    data class Skipped(val reason: String) : EnqueueOutcome
    data object Disabled : EnqueueOutcome
}

/**
 * Queue for opt-in online food discovery. Only the food search text is sent to the provider
 * (no account, device or personal data). Requests are de-duplicated and use a 30-day cooldown
 * after a "not found" result.
 */
class DiscoveryRepository(
    private val db: LeanTrackDatabase,
    private val prefs: UserPreferences,
    private val scheduler: DiscoveryScheduler,
    private val service: DiscoveryService,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.discoveryDao()

    fun normalizeKey(query: String): String = SearchText.canonicalTokens(query).joinToString(" ")

    fun observeLatest(query: String): Flow<DiscoveryRequestEntity?> {
        val key = normalizeKey(query)
        if (key.isBlank()) return flowOf(null)
        return dao.observeLatestFor(key)
    }

    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    suspend fun requestDiscovery(rawQuery: String, manual: Boolean = false): EnqueueOutcome {
        val query = rawQuery.trim()
        val key = normalizeKey(query)
        if (key.length < 2) return EnqueueOutcome.Skipped("Type a food name first.")
        if (!prefs.getSettings().discoveryEnabled) return EnqueueOutcome.Disabled
        val now = clock()
        val latest = dao.latestFor(key)
        if (latest != null) {
            when (latest.status) {
                DiscoveryStatus.PENDING -> return EnqueueOutcome.AlreadyPending
                DiscoveryStatus.COMPLETED -> {
                    val food = latest.resultFoodId?.let { db.foodDao().getById(it)?.toDomain() }
                    if (food != null) return EnqueueOutcome.AlreadyFound(food)
                }
                DiscoveryStatus.NOT_FOUND -> {
                    val elapsed = now - latest.updatedAt
                    if (!manual && elapsed < NOT_FOUND_COOLDOWN_MS) return EnqueueOutcome.Cooldown(NOT_FOUND_COOLDOWN_MS - elapsed)
                }
                DiscoveryStatus.FAILED -> {
                    val elapsed = now - latest.updatedAt
                    if (!manual && elapsed < FAILED_COOLDOWN_MS) return EnqueueOutcome.Cooldown(FAILED_COOLDOWN_MS - elapsed)
                }
            }
        }
        val id = dao.insert(
            DiscoveryRequestEntity(
                query = query,
                normalizedQuery = key,
                status = DiscoveryStatus.PENDING,
                createdAt = now,
                updatedAt = now,
            )
        )
        scheduler.enqueueNow()
        return EnqueueOutcome.Enqueued(id, key)
    }

    /** Online barcode lookup (Open Food Facts first). Returns NotFound when online lookup is disabled. */
    suspend fun lookupBarcodeOnline(rawBarcode: String): BarcodeOutcome {
        if (!prefs.getSettings().discoveryEnabled) {
            return BarcodeOutcome.NotFound(listOf("Online lookup is turned off in Settings"))
        }
        val candidates = BarcodeValidator.candidates(rawBarcode)
        if (candidates.isEmpty()) return BarcodeOutcome.NotFound(listOf("Unsupported barcode"))
        return service.findByBarcode(candidates)
    }

    companion object {
        const val NOT_FOUND_COOLDOWN_MS = 30L * 24 * 60 * 60 * 1000
        const val FAILED_COOLDOWN_MS = 24L * 60 * 60 * 1000
    }
}

data class DiscoveryProcessResult(
    val processed: Int,
    val completed: Int,
    val notFound: Int,
    val failed: Int,
    val pendingRemaining: Int,
) {
    val retryNeeded: Boolean get() = pendingRemaining > 0
}

/** Executes queued discovery requests. Called by [com.sacvarg.leantrack.data.work.FoodDiscoveryWorker]. */
class DiscoveryProcessor(
    private val dao: DiscoveryDao,
    private val foodRepository: FoodRepository,
    private val service: DiscoveryService,
    private val prefs: UserPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun processPending(limit: Int = 10): DiscoveryProcessResult {
        val pending = dao.pending(limit)
        if (!prefs.getSettings().discoveryEnabled) {
            pending.forEach { dao.updateStatus(it.id, DiscoveryStatus.FAILED, clock(), "Online discovery is turned off") }
            return DiscoveryProcessResult(0, 0, 0, pending.size, dao.pendingCount())
        }
        var completed = 0
        var notFound = 0
        var failed = 0
        for (request in pending) {
            val now = clock()
            val attempts = request.attempts + 1
            when (val outcome = service.search(request.query)) {
                is ProviderSearchOutcome.Success -> {
                    val food = foodRepository.upsertDiscovered(outcome.results.first(), outcome.providerName)
                    dao.updateResult(request.id, DiscoveryStatus.COMPLETED, outcome.providerId, food.id, now, null)
                    completed++
                }
                is ProviderSearchOutcome.NotFound -> {
                    dao.updateResult(request.id, DiscoveryStatus.NOT_FOUND, null, null, now, outcome.details.joinToString("; ").take(300))
                    notFound++
                }
                is ProviderSearchOutcome.Unavailable -> {
                    val detail = outcome.details.joinToString("; ").take(300)
                    dao.recordFailure(request.id, now, detail)
                    if (attempts >= MAX_ATTEMPTS) {
                        dao.updateStatus(request.id, DiscoveryStatus.FAILED, now, detail)
                        failed++
                    }
                }
            }
        }
        return DiscoveryProcessResult(
            processed = completed + notFound + failed,
            completed = completed,
            notFound = notFound,
            failed = failed,
            pendingRemaining = dao.pendingCount(),
        )
    }

    suspend fun failAllPending(reason: String) {
        val now = clock()
        dao.pending(50).forEach { dao.updateStatus(it.id, DiscoveryStatus.FAILED, now, reason) }
    }

    companion object {
        const val MAX_ATTEMPTS = 3
    }
}
