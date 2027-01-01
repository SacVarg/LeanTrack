package com.sacvarg.leantrack.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sacvarg.leantrack.core.model.ThemeMode
import com.sacvarg.leantrack.core.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "leantrack_prefs")

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val discoveryEnabled: Boolean = true,
    /** User-supplied USDA API key override (stored on-device only). */
    val usdaApiKeyOverride: String = "",
)

/**
 * On-device preferences: user profile, onboarding flag, theme, online-discovery toggle and the
 * optional USDA API key. Nothing here ever leaves the device except the food search text sent to
 * the chosen provider when online discovery is enabled.
 */
class UserPreferences(context: Context) {
    private val dataStore = context.applicationContext.dataStore
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val profileFlow: Flow<UserProfile> = dataStore.data.map { prefs ->
        val raw = prefs[PROFILE_JSON]
        if (raw.isNullOrBlank()) UserProfile() else runCatching { json.decodeFromString<UserProfile>(raw) }.getOrDefault(UserProfile())
    }

    val onboardingCompleteFlow: Flow<Boolean> = dataStore.data.map { it[ONBOARDING_COMPLETE] ?: false }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            themeMode = runCatching { ThemeMode.valueOf(prefs[THEME_MODE] ?: ThemeMode.SYSTEM.name) }.getOrDefault(ThemeMode.SYSTEM),
            discoveryEnabled = prefs[DISCOVERY_ENABLED] ?: true,
            usdaApiKeyOverride = prefs[USDA_API_KEY] ?: "",
        )
    }

    val lastAdjustmentDayFlow: Flow<Long?> = dataStore.data.map { it[LAST_ADJUSTMENT_DAY]?.takeIf { d -> d >= 0 } }

    suspend fun getProfile(): UserProfile = profileFlow.first()

    suspend fun saveProfile(profile: UserProfile) {
        dataStore.edit { it[PROFILE_JSON] = json.encodeToString(profile) }
    }

    suspend fun completeOnboarding() {
        dataStore.edit { it[ONBOARDING_COMPLETE] = true }
    }

    suspend fun isOnboardingComplete(): Boolean = onboardingCompleteFlow.first()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val current = AppSettings(
                themeMode = runCatching { ThemeMode.valueOf(prefs[THEME_MODE] ?: ThemeMode.SYSTEM.name) }.getOrDefault(ThemeMode.SYSTEM),
                discoveryEnabled = prefs[DISCOVERY_ENABLED] ?: true,
                usdaApiKeyOverride = prefs[USDA_API_KEY] ?: "",
            )
            val next = transform(current)
            prefs[THEME_MODE] = next.themeMode.name
            prefs[DISCOVERY_ENABLED] = next.discoveryEnabled
            prefs[USDA_API_KEY] = next.usdaApiKeyOverride.trim()
        }
    }

    val settings: Flow<AppSettings> get() = settingsFlow

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun usdaApiKeyOverride(): String = dataStore.data.first()[USDA_API_KEY] ?: ""

    suspend fun setLastAdjustmentDay(epochDay: Long) {
        dataStore.edit { it[LAST_ADJUSTMENT_DAY] = epochDay }
    }

    suspend fun clearLastAdjustmentDay() {
        dataStore.edit { it.remove(LAST_ADJUSTMENT_DAY) }
    }

    /** Test helper: wipes every preference. */
    suspend fun clearAll() {
        dataStore.edit { it.clear() }
    }

    private companion object {
        val PROFILE_JSON = stringPreferencesKey("profile_json")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DISCOVERY_ENABLED = booleanPreferencesKey("discovery_enabled")
        val USDA_API_KEY = stringPreferencesKey("usda_api_key")
        val LAST_ADJUSTMENT_DAY = longPreferencesKey("last_adjustment_day")
    }
}
