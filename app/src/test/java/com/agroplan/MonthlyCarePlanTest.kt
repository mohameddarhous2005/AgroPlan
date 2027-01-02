package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthlyCarePlanTest {
    @Test
    fun everyMonthHasFourCareCategoriesAndShowsSavedTasksWithoutInventingSprays() {
        val categories = MonthlyCarePlanLogic.categories(
            cropId = "mango",
            month = 4,
            savedTasks = listOf("فحص موثق"),
            salinitySeverity = "unknown",
            salinityConcern = ""
        )

        assertEquals(MonthlyCarePlanLogic.CATEGORY_IDS, categories.map { it.id })
        val spray = categories.single { it.id == MonthlyCarePlanLogic.SPRAY }
        assertTrue(spray.bodyAr.contains("فحص موثق"))
        assertTrue(spray.bodyAr.contains("ملصق"))
        assertFalse(spray.bodyAr.contains("جرعة"))
    }

    @Test
    fun suspectedSalinityWarnsAgainstLeachingUntilTestingAndDrainageAreConfirmed() {
        val irrigation = MonthlyCarePlanLogic.categories(
            cropId = "banana",
            month = 7,
            savedTasks = emptyList(),
            salinitySeverity = "high",
            salinityConcern = "suspected"
        ).single { it.id == MonthlyCarePlanLogic.IRRIGATION }

        assertTrue(irrigation.bodyAr.contains("لا تعمل غسيلاً"))
        assertTrue(irrigation.bodyEn.contains("Do not leach"))
    }

    @Test
    fun cropSpecificOperationsStayGeneralAndHaveGlossaryTerms() {
        val mango = MonthlyCarePlanLogic.categories(
            cropId = "mango",
            month = 4,
            savedTasks = emptyList(),
            salinitySeverity = "unknown",
            salinityConcern = ""
        ).single { it.id == MonthlyCarePlanLogic.OPERATIONS }

        assertTrue(mango.bodyAr.contains("تجنب إزعاج الأزهار"))
        assertTrue(mango.glossaryTerms.contains(AgroGlossary.FLOWERING))
        assertTrue(mango.glossaryTerms.contains(AgroGlossary.FRUIT_SET))
    }
}
