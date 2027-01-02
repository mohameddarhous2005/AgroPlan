package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class UiSettingsTest {
    @Test
    fun defaultsPreserveSystemThemeAndBalancedPerformance() {
        val repository = UiSettingsRepository(TestUiSettingsStorage())

        assertEquals(UiSettings(), repository.load())
        assertFalse(repository.load().powerSaver)
        assertEquals(6L, repository.load().visualProfile().weatherPollingIntervalHours)
        assertEquals(14L, repository.load().visualProfile().planReviewIntervalDays)
        assertEquals(VisualExperienceMode.STANDARD, repository.load().experienceMode)
        assertTrue(repository.load().visualProfile().animationsEnabled)
        assertFalse(repository.load().visualProfile().visualEffectsEnabled)
        assertTrue(ThemeMode.SYSTEM.isDark(systemIsDark = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemIsDark = false))
    }

    @Test
    fun settingsPersistAcrossRepositoryInstances() {
        val storage = TestUiSettingsStorage()
        val settings = UiSettings(
            performanceMode = PerformanceMode.ULTRA,
            powerSaver = true,
            themeMode = ThemeMode.HIGH_CONTRAST_LIGHT,
            experienceMode = VisualExperienceMode.AERIAL_FARM,
            seasonPreview = SeasonPreview.AUTUMN
        )

        UiSettingsRepository(storage).save(settings)

        assertEquals(settings, UiSettingsRepository(storage).load())
    }

    @Test
    fun updatesApplyImmediatelyAndAdjustPowerAwareProfile() {
        val repository = UiSettingsRepository(TestUiSettingsStorage())

        val switched = repository.update {
            it.copy(
                performanceMode = PerformanceMode.LITE,
                powerSaver = true,
                themeMode = ThemeMode.HIGH_CONTRAST_LIGHT,
                experienceMode = VisualExperienceMode.NEON_GARDEN,
                seasonPreview = SeasonPreview.WINTER
            )
        }

        assertEquals(PerformanceMode.LITE, switched.performanceMode)
        assertEquals(ThemeMode.HIGH_CONTRAST_LIGHT, switched.themeMode)
        assertEquals(VisualExperienceMode.NEON_GARDEN, switched.experienceMode)
        assertEquals(SeasonPreview.WINTER, switched.seasonPreview)
        assertFalse(switched.visualProfile().animationsEnabled)
        assertFalse(switched.visualProfile().heavyEffectsEnabled)
        assertEquals(0, switched.visualProfile().durationMillis(500))
        assertEquals(12L, switched.visualProfile().weatherPollingIntervalHours)
        assertEquals(30L, switched.visualProfile().planReviewIntervalDays)
        assertEquals(switched, repository.load())
    }

    @Test
    fun performanceProfilesScaleEffectsAndPowerSaverShortensMotion() {
        val ultra = UiSettings(
            performanceMode = PerformanceMode.ULTRA,
            experienceMode = VisualExperienceMode.FOUR_SEASONS
        ).visualProfile()
        val balanced = UiSettings(experienceMode = VisualExperienceMode.LIVE_SKY).visualProfile()
        val lite = UiSettings(
            performanceMode = PerformanceMode.LITE,
            experienceMode = VisualExperienceMode.LIVE_SKY
        ).visualProfile()
        val saver = UiSettings(
            performanceMode = PerformanceMode.ULTRA,
            powerSaver = true,
            experienceMode = VisualExperienceMode.FOUR_SEASONS
        ).visualProfile()

        assertTrue(ultra.animationsEnabled)
        assertTrue(ultra.heavyEffectsEnabled)
        assertTrue(balanced.animationsEnabled)
        assertFalse(balanced.heavyEffectsEnabled)
        assertFalse(lite.animationsEnabled)
        assertFalse(lite.visualEffectsEnabled)
        assertTrue(saver.animationDurationScale < ultra.animationDurationScale)
        assertFalse(saver.visualEffectsEnabled)
    }

    @Test
    fun themeChoicesAndUiPreferencesAreNotPlotScoped() {
        assertTrue(ThemeMode.DARK_GLOWING.isDark(systemIsDark = false))
        assertFalse(ThemeMode.HIGH_CONTRAST_LIGHT.isDark(systemIsDark = true))
        assertFalse(isPlotScopedPreference(UiSettingsRepository.KEY_PERFORMANCE_MODE))
        assertFalse(isPlotScopedPreference(UiSettingsRepository.KEY_POWER_SAVER))
        assertFalse(isPlotScopedPreference(UiSettingsRepository.KEY_THEME_MODE))
        assertFalse(isPlotScopedPreference(UiSettingsRepository.KEY_EXPERIENCE_MODE))
        assertFalse(isPlotScopedPreference(UiSettingsRepository.KEY_SEASON_PREVIEW))
    }

    @Test
    fun allSixExperienceModesPersistAndPowerOverrideStopsMotion() {
        val storage = TestUiSettingsStorage()
        val repository = UiSettingsRepository(storage)

        VisualExperienceMode.entries.forEach { mode ->
            assertEquals(mode, repository.save(UiSettings(experienceMode = mode)).experienceMode)
            assertEquals(mode, repository.load().experienceMode)
        }
        val stopped = repository.save(
            UiSettings(
                experienceMode = VisualExperienceMode.NEON_GARDEN,
                powerSaver = true
            )
        )
        assertFalse(stopped.visualProfile().animationsEnabled)
        assertFalse(stopped.visualProfile().visualEffectsEnabled)
    }

    @Test
    fun autoSeasonUsesHemisphereAndManualPreviewOverridesDate() {
        val northernSpring = LocalDate.of(2027, 4, 10)

        assertEquals(FarmSeason.SPRING, FarmSeasonLogic.season(northernSpring, 30.0, SeasonPreview.AUTO))
        assertEquals(FarmSeason.AUTUMN, FarmSeasonLogic.season(northernSpring, -33.0, SeasonPreview.AUTO))
        assertEquals(FarmSeason.WINTER, FarmSeasonLogic.season(northernSpring, 30.0, SeasonPreview.WINTER))
    }

    private class TestUiSettingsStorage : UiSettingsStorage {
        private val strings = mutableMapOf<String, String>()
        private val booleans = mutableMapOf<String, Boolean>()

        override fun getString(key: String): String? = strings[key]
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            booleans[key] ?: defaultValue
        override fun putString(key: String, value: String) {
            strings[key] = value
        }
        override fun putBoolean(key: String, value: Boolean) {
            booleans[key] = value
        }
    }
}
