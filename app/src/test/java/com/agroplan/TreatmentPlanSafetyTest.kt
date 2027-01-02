package com.agroplan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TreatmentPlanSafetyTest {
    @Test
    fun restoresHistoricalTreatmentButRequiresLabelInputsAndDropsPlaceholderValues() {
        val source = JSONObject(
            """
            {
              "month": 2,
              "ar": "رش شتوي للحشرات القشرية",
              "activeIngredient": "Mineral oil",
              "tiers": {
                "best": {
                  "brandAr": "منتج تجريبي أ",
                  "unit": "ml",
                  "packSize": 1000,
                  "price": 220,
                  "rate": 15,
                  "placeholder": true
                }
              },
              "diy": [{"name": "unverified mix"}]
            }
            """.trimIndent()
        )

        val safe = TreatmentPlanSafety.sanitizeUnreviewedEntry(source)
        val labelProduct = safe.getJSONObject("tiers").getJSONObject("label")

        assertEquals("Mineral oil", safe.getString("activeIngredient"))
        assertEquals("رش شتوي للحشرات القشرية", safe.getString("ar"))
        assertTrue(safe.getBoolean("treatmentUnverified"))
        assertTrue(safe.getBoolean("labelCalculator"))
        assertEquals("ml", labelProduct.getString("unit"))
        assertTrue(labelProduct.getBoolean("placeholder"))
        assertTrue(labelProduct.getBoolean("unverifiedPlanData"))
        assertFalse(labelProduct.has("brandAr"))
        assertFalse(labelProduct.has("packSize"))
        assertFalse(labelProduct.has("price"))
        assertFalse(labelProduct.has("rate"))
        assertFalse(labelProduct.has("basis"))
        assertFalse(safe.has("diy"))
        val sanitizedAgain = TreatmentPlanSafety.sanitizeUnreviewedEntry(safe)
        assertTrue(sanitizedAgain.getJSONObject("tiers").has("label"))
        assertEquals("Mineral oil", sanitizedAgain.getString("activeIngredient"))
        assertEquals("Mineral oil", source.getString("activeIngredient"))
    }

    @Test
    fun retainsAgronomistReviewedTreatmentData() {
        val reviewed = JSONObject()
            .put("agronomistReviewed", true)
            .put("activeIngredient", "Reviewed ingredient")
            .put("phiDays", 7)

        val result = TreatmentPlanSafety.sanitizeUnreviewedEntry(reviewed)

        assertEquals("Reviewed ingredient", result.getString("activeIngredient"))
        assertEquals(7, result.getInt("phiDays"))
        assertEquals(KnowledgeVerification.PENDING_REVIEW.name, result.getString("verificationStatus"))
        assertEquals("", result.getString("sourceUrl"))
    }

    @Test
    fun preservesOfficialVerificationOnlyWhenAReportIsPresent() {
        val report = JSONObject()
            .put("status", KnowledgeVerification.OFFICIAL_VERIFIED.name)
            .put("sourceId", "moa")
        val verified = JSONObject()
            .put("activeIngredient", "Officially sourced ingredient")
            .put("verificationStatus", KnowledgeVerification.OFFICIAL_VERIFIED.name)
            .put("sourceReports", org.json.JSONArray().put(report))

        val result = TreatmentPlanSafety.sanitizeUnreviewedEntry(verified)

        assertEquals(
            KnowledgeVerification.OFFICIAL_VERIFIED.name,
            result.getString("verificationStatus")
        )
        assertEquals("Officially sourced ingredient", result.getString("activeIngredient"))
    }
}
