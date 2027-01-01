package com.sacvarg.leantrack.data.repository

import com.sacvarg.leantrack.core.model.WeightPoint
import com.sacvarg.leantrack.data.db.LeanTrackDatabase
import com.sacvarg.leantrack.data.db.WaterLogEntity
import com.sacvarg.leantrack.data.db.WeightEntryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** Weight history and daily water log. */
class ProgressRepository(private val db: LeanTrackDatabase) {
    private val weightDao = db.weightDao()
    private val waterDao = db.waterDao()

    fun observeWeights(): Flow<List<WeightPoint>> =
        weightDao.observeAll().map { list -> list.map { WeightPoint(it.dateEpochDay, it.weightKg) } }

    suspend fun getWeights(): List<WeightPoint> = weightDao.getAll().map { WeightPoint(it.dateEpochDay, it.weightKg) }

    suspend fun upsertWeight(date: LocalDate, weightKg: Double, note: String? = null) {
        require(weightKg in 20.0..400.0) { "Enter a weight between 20 and 400 kg" }
        weightDao.upsert(WeightEntryEntity(date.toEpochDay(), weightKg, note))
    }

    suspend fun deleteWeight(epochDay: Long) = weightDao.deleteByDay(epochDay)

    fun observeWater(dayEpochDay: Long): Flow<Int> =
        waterDao.observeForDay(dayEpochDay).map { it ?: 0 }

    suspend fun addWater(dayEpochDay: Long, deltaMl: Int) {
        val current = waterDao.getForDay(dayEpochDay)?.ml ?: 0
        val next = (current + deltaMl).coerceIn(0, 15_000)
        waterDao.upsert(WaterLogEntity(dayEpochDay, next))
    }

    suspend fun setWater(dayEpochDay: Long, ml: Int) {
        waterDao.upsert(WaterLogEntity(dayEpochDay, ml.coerceIn(0, 15_000)))
    }
}
