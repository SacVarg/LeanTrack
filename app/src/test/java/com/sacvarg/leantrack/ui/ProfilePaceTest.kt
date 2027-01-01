package com.sacvarg.leantrack.ui.screens

import com.sacvarg.leantrack.core.model.GoalDirection
import com.sacvarg.leantrack.core.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ProfilePaceTest {

    @Test
    fun `profile draft preserves every selected weekly target without clamping`() {
        val targets = listOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.2, 1.5, 2.0)
        for (target in targets) {
            val draft = ProfileDraft(
                name = "Asha",
                age = "30",
                heightCm = "160",
                weightKg = "50",
                targetWeightKg = "45",
                pace = target,
            )
            val profile = draft.toProfileOrNull(UserProfile(createdAtEpochDay = 10L, updatedAtEpochDay = 20L))
            assertNotNull(profile)
            assertEquals(target, profile!!.paceKgPerWeek, 1e-9)
            // Saving and restoring the draft keeps the exact target.
            assertEquals(target, profile.toDraft().pace, 1e-9)
            assertEquals(10L, profile.createdAtEpochDay)
            assertEquals(20L, profile.updatedAtEpochDay)
        }
    }

    @Test
    fun `profile draft keeps pace when goal is maintenance then returns to fat loss`() {
        val draft = ProfileDraft(
            age = "30",
            heightCm = "165",
            weightKg = "70",
            targetWeightKg = "70",
            pace = 1.5,
        )
        assertEquals(GoalDirection.MAINTAIN, draft.direction)
        val profile = draft.toProfileOrNull()!!
        assertEquals(1.5, profile.paceKgPerWeek, 1e-9)
        assertEquals("1.5", profile.toDraft().pace.toString())
        // Changing target weight back to fat loss still carries the selected pace.
        val losing = draft.copy(targetWeightKg = "62").toProfileOrNull()!!
        assertEquals(GoalDirection.LOSE, losing.goalDirection)
        assertEquals(1.5, losing.paceKgPerWeek, 1e-9)
    }
}
