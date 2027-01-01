package com.sacvarg.leantrack.android

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.SafetyStatus
import com.sacvarg.leantrack.core.model.UserProfile
import com.sacvarg.leantrack.data.prefs.UserPreferences
import com.sacvarg.leantrack.fitness.EnergyCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Verifies the onboarding/profile weekly pace survives a DataStore save + restore and still drives
 * the calorie plan with safety checks rather than being silently clamped on the way in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WeeklyTargetPersistenceTest {

    private lateinit var context: Context
    private lateinit var prefs: UserPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = UserPreferences(context)
        runBlocking { prefs.clearAll() }
    }

    @After
    fun tearDown() {
        runBlocking { prefs.clearAll() }
    }

    @Test
    fun everyWeeklyPaceSurvivesSaveRestoreAndDrivesThePlan() = runBlocking {
        val base = UserProfile(
            name = "Asha",
            age = 32,
            heightCm = 165.0,
            weightKg = 70.0,
            targetWeightKg = 64.0,
            paceKgPerWeek = 0.5,
            createdAtEpochDay = 100L,
            updatedAtEpochDay = 200L,
        )
        for (pace in EnergyCalculator.WEEKLY_PACE_OPTIONS) {
            prefs.saveProfile(base.copy(paceKgPerWeek = pace))
            // A fresh preferences instance simulates an app restart reading the same DataStore.
            val restored = UserPreferences(context).getProfile()
            assertEquals(base.name, restored.name)
            assertEquals(base.weightKg, restored.weightKg, 1e-9)
            assertEquals(pace, restored.paceKgPerWeek, 1e-9)
            assertEquals(GoalDirection.LOSE, restored.goalDirection)
            val plan = EnergyCalculator.calculate(restored, LocalDate.of(2026, 1, 1))
            assertEquals(pace, plan.requestedPaceKgPerWeek, 1e-9)
            assertEquals(pace * 7700.0 / 7.0, plan.desiredDeficitKcal, 0.001)
            assertTrue(plan.targetKcal >= plan.minSafeKcal)
            if (plan.safetyStatus == SafetyStatus.SAFE) {
                // Target rounding can shift the effective pace by a few grams per week.
                assertTrue(kotlin.math.abs(plan.effectivePaceKgPerWeek - pace) < 0.05)
            }
        }
    }

    @Test
    fun unsafePaceIsPersistedExactlyWhilePlanExposesSaferRecommendation() = runBlocking {
        val profile = UserProfile(
            name = "Ravi",
            age = 28,
            heightCm = 175.0,
            weightKg = 60.0,
            targetWeightKg = 58.0,
            paceKgPerWeek = 1.5,
            createdAtEpochDay = 1L,
            updatedAtEpochDay = 2L,
        )
        prefs.saveProfile(profile)
        prefs.completeOnboarding()
        val restored = UserPreferences(context).getProfile()
        assertEquals(1.5, restored.paceKgPerWeek, 1e-9)
        assertTrue(prefs.isOnboardingComplete())
        val plan = EnergyCalculator.calculate(restored, LocalDate.of(2026, 1, 1))
        assertEquals(1.5, plan.requestedPaceKgPerWeek, 1e-9)
        assertEquals(0.6, plan.maxSafePaceKgPerWeek, 1e-9)
        assertEquals(0.6, plan.recommendedSafePaceKgPerWeek, 1e-9)
        assertEquals(SafetyStatus.UNSAFE, plan.safetyStatus)
        assertTrue(plan.effectivePaceKgPerWeek < plan.requestedPaceKgPerWeek)
        assertTrue(plan.recommendedTargetKcal > plan.desiredTargetKcal)
    }
}
