package com.sacvarg.leantrack.data.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.sacvarg.leantrack.LeanTrackApp

/**
 * Processes queued online discovery requests. Runs only when a network is available; WorkManager
 * retries with exponential backoff (30 s, 60 s, 120 s …) when providers are unreachable.
 */
class FoodDiscoveryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LeanTrackApp ?: return Result.failure()
        val container = app.container
        return try {
            val result = container.discoveryProcessor.processPending()
            if (result.retryNeeded && runAttemptCount < MAX_WORK_ATTEMPTS) {
                Result.retry()
            } else {
                if (result.retryNeeded) container.discoveryProcessor.failAllPending("Could not reach the online provider")
                Result.success()
            }
        } catch (e: Exception) {
            if (runAttemptCount < MAX_WORK_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val MAX_WORK_ATTEMPTS = 4
    }
}
