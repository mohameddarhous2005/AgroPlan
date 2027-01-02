package com.agroplan

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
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

data class UiSettings(
    val performanceMode: PerformanceMode = PerformanceMode.BALANCED,
    val powerSaver: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
) {
    fun visualProfile(): UiVisualProfile = UiVisualProfile(
        animationsEnabled = performanceMode != PerformanceMode.LITE,
        visualEffectsEnabled = performanceMode != PerformanceMode.LITE && !powerSaver,
        heavyEffectsEnabled = performanceMode == PerformanceMode.ULTRA && !powerSaver,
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
        themeMode = ThemeMode.fromStoredValue(storage.getString(KEY_THEME_MODE))
    )

    fun save(settings: UiSettings): UiSettings {
        storage.putString(KEY_PERFORMANCE_MODE, settings.performanceMode.storedValue)
        storage.putBoolean(KEY_POWER_SAVER, settings.powerSaver)
        storage.putString(KEY_THEME_MODE, settings.themeMode.storedValue)
        return settings
    }

    fun update(transform: (UiSettings) -> UiSettings): UiSettings =
        save(transform(load()))

    companion object {
        const val KEY_PERFORMANCE_MODE = "ui_performance_mode"
        const val KEY_POWER_SAVER = "ui_power_saver"
        const val KEY_THEME_MODE = "ui_theme_mode"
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
