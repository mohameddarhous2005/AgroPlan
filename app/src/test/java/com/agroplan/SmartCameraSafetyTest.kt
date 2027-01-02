package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCameraSafetyTest {
    @Test
    fun parsesCandidateBoundingBoxesForOriginalResolutionCrops() {
        val diagnosis = parseStructuredDiagnosis(
            """{"diagnosis":"مرض فطري","findings":[{"label":"بقعة","category":"fungal","bbox":[0.2,0.3,0.6,0.7]}]}""",
            "مانجو"
        )

        assertEquals(NormalizedImageRect(0.2f, 0.3f, 0.6f, 0.7f), diagnosis.findings.single().boundingBox)
        assertEquals(0.4f, diagnosis.findings.single().x!!, 0.0001f)
        assertEquals(0.5f, diagnosis.findings.single().y!!, 0.0001f)
    }

    @Test
    fun noVisibleHazardUsesExactArabicMessageAndKeepsOnlySideNotes() {
        val diagnosis = StructuredDiagnosis(
            crop = "مانجو",
            disease = "عطش",
            symptoms = "الورقة متدلية",
            summary = "مفيش إصابة",
            activeIngredient = "unsafe suggestion",
            findings = listOf(
                DiagnosisFinding(
                    label = "عطش",
                    x = 0.6f,
                    y = 0.4f,
                    details = "note",
                    treatment = "unsafe suggestion",
                    alternatives = listOf("unsafe alternative"),
                    category = FindingCategory.THIRST
                )
            )
        )

        val safe = gateCameraDiagnosis(diagnosis)

        assertTrue(safe.noHazardFound)
        assertEquals(NO_VISIBLE_HAZARD_AR, safe.summary)
        assertEquals(NO_VISIBLE_HAZARD_AR, safe.disease)
        assertTrue(safe.activeIngredient.isEmpty())
        assertEquals(FindingCategory.THIRST, safe.findings.single().category)
        assertTrue(safe.findings.single().treatment.isEmpty())
    }

    @Test
    fun uncertainHazardCannotKeepMedicineDosageOrAiTreatment() {
        val diagnosis = StructuredDiagnosis(
            crop = "مانجو",
            disease = "إصابة فطرية محتملة",
            symptoms = "spots",
            summary = "use unsafe medicine",
            activeIngredient = "invented ingredient",
            findings = listOf(
                DiagnosisFinding(
                    label = "مرض فطري",
                    x = 0.4f,
                    y = 0.5f,
                    details = "apply 10 ml",
                    treatment = "invented treatment 10 ml",
                    alternatives = listOf("invented alternative"),
                    category = FindingCategory.FUNGAL,
                    confidencePercent = 45
                )
            )
        )

        val safe = gateCameraDiagnosis(diagnosis)

        assertFalse(safe.noHazardFound)
        assertEquals(CLOSEUP_PHOTOS_REQUEST_AR, safe.summary)
        assertTrue(safe.activeIngredient.isEmpty())
        assertTrue(safe.findings.single().details.isEmpty())
        assertTrue(safe.findings.single().treatment.isEmpty())
        assertTrue(safe.findings.single().alternatives.isEmpty())
    }
}
