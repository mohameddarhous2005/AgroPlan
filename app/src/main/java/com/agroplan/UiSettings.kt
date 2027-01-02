package com.agroplan

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import java.time.LocalDate
import kotlin.math.roundToInt

enum class PerformanceMode(val storedValue: String) {
    ULTRA("ultra"),
    BALANCED("balanced"),
    LITE("lite");

    companion object {
        fun fromStoredValue(value: String?): PerformanceMode =
            entries.firstOrNull { it.storedValue == value } ?: BALANCED
    }
}

enum class ThemeMode(val storedValue: String) {
    SYSTEM("system"),
    DARK_GLOWING("dark_glowing"),
    HIGH_CONTRAST_LIGHT("high_contrast_light");

    fun isDark(systemIsDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemIsDark
        DARK_GLOWING -> true
        HIGH_CONTRAST_LIGHT -> false
    }

    companion object {
        fun fromStoredValue(value: String?): ThemeMode =
            entries.firstOrNull { it.storedValue == value } ?: SYSTEM
    }
}

enum class VisualExperienceMode(val storedValue: String) {
    STANDARD("standard"),
    FOUR_SEASONS("four_seasons"),
    LIVE_SKY("live_sky"),
    AERIAL_FARM("aerial_farm"),
    NEON_GARDEN("neon_garden"),
    WARM_HARVEST("warm_harvest");

    companion object {
        fun fromStoredValue(value: String?): VisualExperienceMode =
            entries.firstOrNull { it.storedValue == value } ?: STANDARD
    }
}

enum class SeasonPreview(val storedValue: String) {
    AUTO("auto"),
    SPRING("spring"),
    SUMMER("summer"),
    AUTUMN("autumn"),
    WINTER("winter");

    companion object {
        fun fromStoredValue(value: String?): SeasonPreview =
            entries.firstOrNull { it.storedValue == value } ?: AUTO
    }
}

enum class FarmSeason { SPRING, SUMMER, AUTUMN, WINTER }

object FarmSeasonLogic {
    fun season(date: LocalDate, latitude: Double, preview: SeasonPreview): FarmSeason {
        when (preview) {
            SeasonPreview.SPRING -> return FarmSeason.SPRING
            SeasonPreview.SUMMER -> return FarmSeason.SUMMER
            SeasonPreview.AUTUMN -> return FarmSeason.AUTUMN
            SeasonPreview.WINTER -> return FarmSeason.WINTER
            SeasonPreview.AUTO -> Unit
        }
        val northernSeason = when (date.monthValue) {
            3, 4, 5 -> FarmSeason.SPRING
            6, 7, 8 -> FarmSeason.SUMMER
            9, 10, 11 -> FarmSeason.AUTUMN
            else -> FarmSeason.WINTER
        }
        if (latitude >= 0.0) return northernSeason
        return when (northernSeason) {
            FarmSeason.SPRING -> FarmSeason.AUTUMN
            FarmSeason.SUMMER -> FarmSeason.WINTER
            FarmSeason.AUTUMN -> FarmSeason.SPRING
            FarmSeason.WINTER -> FarmSeason.SUMMER
        }
    }
}

data class UiSettings(
    val performanceMode: PerformanceMode = PerformanceMode.BALANCED,
    val powerSaver: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val experienceMode: VisualExperienceMode = VisualExperienceMode.STANDARD,
    val seasonPreview: SeasonPreview = SeasonPreview.AUTO
) {
    fun visualProfile(): UiVisualProfile = UiVisualProfile(
        animationsEnabled = performanceMode != PerformanceMode.LITE && !powerSaver,
        visualEffectsEnabled = experienceMode != VisualExperienceMode.STANDARD &&
            performanceMode != PerformanceMode.LITE && !powerSaver,
        heavyEffectsEnabled = experienceMode in setOf(
            VisualExperienceMode.FOUR_SEASONS,
            VisualExperienceMode.LIVE_SKY,
            VisualExperienceMode.NEON_GARDEN
        ) && performanceMode == PerformanceMode.ULTRA && !powerSaver,
        animationDurationScale = when (performanceMode) {
            PerformanceMode.ULTRA -> 1f
            PerformanceMode.BALANCED -> 0.72f
            PerformanceMode.LITE -> 0f
        } * if (powerSaver) 0.55f else 1f,
        weatherPollingIntervalHours = if (powerSaver) 12L else 6L,
        planReviewIntervalDays = if (powerSaver) 30L else 14L
    )
}

data class UiVisualProfile(
    val animationsEnabled: Boolean,
    val visualEffectsEnabled: Boolean,
    val heavyEffectsEnabled: Boolean,
    val animationDurationScale: Float,
    val weatherPollingIntervalHours: Long,
    val planReviewIntervalDays: Long
) {
    fun durationMillis(baseDurationMillis: Int): Int =
        if (!animationsEnabled) 0
        else (baseDurationMillis * animationDurationScale).roundToInt().coerceAtLeast(1)
}

internal interface UiSettingsStorage {
    fun getString(key: String): String?
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putString(key: String, value: String)
    fun putBoolean(key: String, value: Boolean)
}

internal class UiSettingsRepository(private val storage: UiSettingsStorage) {
    fun load(): UiSettings = UiSettings(
        performanceMode = PerformanceMode.fromStoredValue(storage.getString(KEY_PERFORMANCE_MODE)),
        powerSaver = storage.getBoolean(KEY_POWER_SAVER, false),
        themeMode = ThemeMode.fromStoredValue(storage.getString(KEY_THEME_MODE)),
        experienceMode = VisualExperienceMode.fromStoredValue(storage.getString(KEY_EXPERIENCE_MODE)),
        seasonPreview = SeasonPreview.fromStoredValue(storage.getString(KEY_SEASON_PREVIEW))
    )

    fun save(settings: UiSettings): UiSettings {
        storage.putString(KEY_PERFORMANCE_MODE, settings.performanceMode.storedValue)
        storage.putBoolean(KEY_POWER_SAVER, settings.powerSaver)
        storage.putString(KEY_THEME_MODE, settings.themeMode.storedValue)
        storage.putString(KEY_EXPERIENCE_MODE, settings.experienceMode.storedValue)
        storage.putString(KEY_SEASON_PREVIEW, settings.seasonPreview.storedValue)
        return settings
    }

    fun update(transform: (UiSettings) -> UiSettings): UiSettings =
        save(transform(load()))

    companion object {
        const val KEY_PERFORMANCE_MODE = "ui_performance_mode"
        const val KEY_POWER_SAVER = "ui_power_saver"
        const val KEY_THEME_MODE = "ui_theme_mode"
        const val KEY_EXPERIENCE_MODE = "ui_experience_mode"
        const val KEY_SEASON_PREVIEW = "ui_season_preview"
    }
}

private class SharedPreferencesUiSettingsStorage(
    private val preferences: SharedPreferences
) : UiSettingsStorage {
    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        preferences.getBoolean(key, defaultValue)

    override fun putString(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    override fun putBoolean(key: String, value: Boolean) {
        preferences.edit().putBoolean(key, value).apply()
    }
}

internal fun Context.uiSettingsRepository(): UiSettingsRepository =
    UiSettingsRepository(SharedPreferencesUiSettingsStorage(prefs()))

val LocalUiSettings = staticCompositionLocalOf { UiSettings() }
