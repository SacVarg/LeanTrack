package com.sacvarg.leantrack.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sacvarg.leantrack.AppContainer
import com.sacvarg.leantrack.core.model.EnergyPlan
import com.sacvarg.leantrack.core.model.NutritionManifest
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.core.model.WeightPoint
import com.sacvarg.leantrack.data.prefs.AppSettings
import com.sacvarg.leantrack.data.seed.SeedState
import com.sacvarg.leantrack.fitness.AdaptiveRecommendation
import com.sacvarg.leantrack.fitness.EnergyCalculator
import com.sacvarg.leantrack.fitness.InsightEngine
import com.sacvarg.leantrack.fitness.InsightSummary
import com.sacvarg.leantrack.fitness.WeightTrendAnalyzer
import com.sacvarg.leantrack.fitness.WeightTrendSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class MainTab(val label: String) {
    HOME("Home"),
    DIARY("Diary"),
    PROGRESS("Progress"),
    PLAN("Plan"),
    PROFILE("Profile"),
}

class AppViewModel(val container: AppContainer) : ViewModel() {

    val seedState: StateFlow<SeedState> = container.foodRepository.seedState

    val profile: StateFlow<UserProfile> = container.prefs.profileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserProfile())

    val settings: StateFlow<AppSettings> = container.prefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** `null` while DataStore is still loading, so the UI can show a splash instead of flashing onboarding. */
    val onboardingComplete: StateFlow<Boolean?> = container.prefs.onboardingCompleteFlow
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val today: StateFlow<LocalDate> = MutableStateFlow(LocalDate.now())

    val selectedTab: StateFlow<MainTab> = MutableStateFlow(MainTab.HOME)

    val plan: StateFlow<EnergyPlan> = profile
        .map { EnergyCalculator.calculate(it, LocalDate.now()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, EnergyCalculator.calculate(UserProfile(), LocalDate.now()))

    val weights: StateFlow<List<WeightPoint>> = container.progressRepository.observeWeights()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val dailyTotals = container.diaryRepository.observeDailyTotals()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val entryCounts = container.diaryRepository.observeEntryCounts()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val insights: StateFlow<InsightSummary> = combine(dailyTotals, entryCounts, weights, plan, today) { daily, counts, w, p, day ->
        InsightEngine.summarize(daily, counts, w, p, day)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, InsightSummary())

    val weightTrend: StateFlow<WeightTrendSummary> = combine(
        weights, profile, container.prefs.lastAdjustmentDayFlow, today
    ) { w, p, lastAdjustment, day ->
        WeightTrendAnalyzer.summarize(w, p, day, lastAdjustment)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WeightTrendSummary())

    val discoveryPending: StateFlow<Int> = container.discoveryRepository.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val manifest: StateFlow<NutritionManifest?> = flow {
        emit(runCatching { container.seeder.loadManifest() }.getOrNull())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun refreshToday() {
        (today as MutableStateFlow).value = LocalDate.now()
        viewModelScope.launch { container.foodRepository.ensureSeeded() }
    }

    fun selectTab(tab: MainTab) {
        (selectedTab as MutableStateFlow).value = tab
    }

    fun saveProfile(updated: UserProfile, addWeightIfChanged: Boolean = true, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            container.prefs.saveProfile(updated)
            if (addWeightIfChanged) {
                val latest = container.progressRepository.getWeights().lastOrNull()
                val day = LocalDate.now()
                if (latest == null || kotlin.math.abs(latest.weightKg - updated.weightKg) >= 0.05) {
                    container.progressRepository.upsertWeight(day, updated.weightKg)
                }
            }
            onDone?.invoke()
        }
    }

    fun completeOnboarding(profile0: UserProfile) {
        viewModelScope.launch {
            val day = LocalDate.now()
            val profile = profile0.copy(createdAtEpochDay = day.toEpochDay(), updatedAtEpochDay = day.toEpochDay())
            container.prefs.saveProfile(profile)
            container.progressRepository.upsertWeight(day, profile.weightKg)
            container.prefs.completeOnboarding()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { container.prefs.updateSettings(transform) }
    }

    fun addWeight(date: LocalDate, weightKg: Double, onDone: (String?) -> Unit = {}) {
        viewModelScope.launch {
            if (weightKg !in 20.0..400.0) {
                onDone("Enter a weight between 20 and 400 kg")
                return@launch
            }
            if (date.isAfter(LocalDate.now())) {
                onDone("You can't record a weight for a future date")
                return@launch
            }
            container.progressRepository.upsertWeight(date, weightKg)
            val latest = container.progressRepository.getWeights().lastOrNull()
            val current = profile.value
            if (latest != null && kotlin.math.abs(latest.weightKg - current.weightKg) >= 0.05) {
                // The profile always reflects the most recent weigh-in so the plan stays current.
                container.prefs.saveProfile(
                    current.copy(weightKg = latest.weightKg, updatedAtEpochDay = LocalDate.now().toEpochDay())
                )
            }
            onDone(null)
        }
    }

    fun deleteWeight(epochDay: Long) {
        viewModelScope.launch {
            container.progressRepository.deleteWeight(epochDay)
            val remaining = container.progressRepository.getWeights()
            val latest = remaining.lastOrNull() ?: return@launch
            val current = profile.value
            if (kotlin.math.abs(latest.weightKg - current.weightKg) >= 0.05) {
                container.prefs.saveProfile(current.copy(weightKg = latest.weightKg, updatedAtEpochDay = LocalDate.now().toEpochDay()))
            }
        }
    }

    fun addWater(date: LocalDate, deltaMl: Int) {
        viewModelScope.launch { container.progressRepository.addWater(date.toEpochDay(), deltaMl) }
    }

    fun applyAdjustment(recommendation: AdaptiveRecommendation) {
        viewModelScope.launch {
            val day = LocalDate.now()
            val current = profile.value
            container.prefs.saveProfile(
                current.copy(calorieAdjustment = recommendation.newTotalAdjustmentKcal, updatedAtEpochDay = day.toEpochDay())
            )
            container.prefs.setLastAdjustmentDay(day.toEpochDay())
        }
    }

    fun declineAdjustment() {
        viewModelScope.launch { container.prefs.setLastAdjustmentDay(LocalDate.now().toEpochDay()) }
    }

    fun resetAdjustment() {
        viewModelScope.launch {
            container.prefs.saveProfile(profile.value.copy(calorieAdjustment = 0, updatedAtEpochDay = LocalDate.now().toEpochDay()))
            container.prefs.clearLastAdjustmentDay()
        }
    }

    val waterToday: Flow<Int> get() = container.progressRepository.observeWater(LocalDate.now().toEpochDay())

    /** JSON backup of all user data; the caller chooses where to write it. */
    suspend fun exportBackup(): String = container.exportBackupJson()

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AppViewModel(container) as T
        }
    }
}
