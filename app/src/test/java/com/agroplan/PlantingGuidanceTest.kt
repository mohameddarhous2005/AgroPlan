package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlantingGuidanceTest {
    @Test
    fun legacyPlantingMonthValuesRemainUsableAfterWizardUpgrade() {
        assertEquals(3, PlantingMonthCatalog.parseLegacyMonth("March"))
        assertEquals(3, PlantingMonthCatalog.parseLegacyMonth("مارس"))
        assertEquals(9, PlantingMonthCatalog.parseLegacyMonth("2025-09-01"))
        assertEquals(4, PlantingMonthCatalog.parseLegacyMonth("٠٤"))
        assertNull(PlantingMonthCatalog.parseLegacyMonth("2025-13-01"))
        assertNull(PlantingMonthCatalog.parseLegacyMonth("not a month"))
    }

    @Test
    fun plantingWindowsDistinguishGuidanceFromOutOfSeasonMonths() {
        val mango = PlantingMonthCatalog.forCrop("mango")!!

        assertEquals(PlantingMonthStatus.OPTIMAL, mango.status(11))
        assertEquals(PlantingMonthStatus.ACCEPTABLE, mango.status(1))
        assertEquals(PlantingMonthStatus.OUT_OF_SEASON, mango.status(7))
    }

    @Test
    fun sensitiveCropSalinityStepRequiresLabResultOrExplicitAcknowledgement() {
        val initial = PlantingWizardState(
            step = 3,
            salinity = "tested",
            salinitySeverity = "unknown"
        )

        assertFalse(PlantingWizardLogic.canAdvance(initial, "banana"))
        assertTrue(PlantingWizardLogic.canAdvance(initial.copy(salinityResponsibilityConfirmed = true), "banana"))
        assertTrue(PlantingWizardLogic.canAdvance(initial.copy(salinityEc = "1.2", salinityPh = "7.1"), "banana"))
    }

    @Test
    fun highSalinityBlocksSuitabilityUnlessUserConfirmsOverride() {
        val highSalinity = PlantingWizardState(step = 6, salinitySeverity = "high")

        assertFalse(PlantingWizardLogic.canAdvance(highSalinity, "banana"))
        assertTrue(PlantingWizardLogic.canAdvance(highSalinity.copy(suitabilityOverrideConfirmed = true), "banana"))
    }

    @Test
    fun regionalSalinityDoesNotInventAPlotSpecificNumber() {
        val result = RegionalSalinityEstimator.estimate(null)

        assertNull(result.risk)
        assertTrue(result.messageAr.contains("تحليل"))
        assertTrue(result.messageEn.contains("test"))
    }

    @Test
    fun customVarietyNotesWithTreatmentAdviceAreRejected() {
        assertNull(PlantingGuidanceLogic.safeCustomVarietyNote("استخدم مبيداً بجرعة 5 مل"))
        assertEquals("راقب نمو الشتلة", PlantingGuidanceLogic.safeCustomVarietyNote(" راقب نمو الشتلة "))
    }
}
