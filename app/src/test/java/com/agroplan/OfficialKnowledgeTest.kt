package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialKnowledgeTest {
    private val moaFeed = OfficialSource(
        id = "moa",
        name = "Egyptian Ministry of Agriculture",
        url = "https://moa.gov.eg/",
        allowedHost = "moa.gov.eg",
        feedUrl = "https://moa.gov.eg/official-feed.json",
        enabled = true
    )

    @Test
    fun officialUrlsRequireHttpsAndRejectLookalikeHosts() {
        assertTrue(OfficialSourceRegistry.isAllowedHttpsUrl("https://moa.gov.eg/reports/1", "moa.gov.eg"))
        assertTrue(OfficialSourceRegistry.isAllowedHttpsUrl("https://sub.moa.gov.eg/report", "moa.gov.eg"))
        assertFalse(OfficialSourceRegistry.isAllowedHttpsUrl("http://moa.gov.eg/report", "moa.gov.eg"))
        assertFalse(OfficialSourceRegistry.isAllowedHttpsUrl("https://moa.gov.eg.example.invalid/report", "moa.gov.eg"))
        assertFalse(OfficialSourceRegistry.isAllowedHttpsUrl("https://moa.gov.eg@evil.invalid/report", "moa.gov.eg"))
    }

    @Test
    fun feedQueuesOnlyActivePlotCropsAndLeavesReportsPendingUntilLiveVerified() {
        val raw = """
            {
              "updates": [
                {
                  "id": "mango-update",
                  "cropId": "mango",
                  "cropName": "مانجو",
                  "kind": "treatment",
                  "month": 4,
                  "entryKey": "Bloom scouting",
                  "currentValue": "Existing entry",
                  "proposedValue": "Source-reported entry",
                  "reason": "An official page was updated.",
                  "sources": [{
                    "sourceId": "moa",
                    "sourceName": "Egyptian Ministry of Agriculture",
                    "url": "https://moa.gov.eg/reports/1",
                    "publicationDate": "2026-02-20",
                    "summary": "A dated official report."
                  }]
                },
                {
                  "id": "banana-other-plot",
                  "cropId": "banana",
                  "kind": "outbreak",
                  "proposedValue": "Issue",
                  "sources": [{
                    "sourceId": "moa",
                    "sourceName": "Egyptian Ministry of Agriculture",
                    "url": "https://moa.gov.eg/reports/2",
                    "publicationDate": "2026-02-20",
                    "summary": "A dated official report."
                  }]
                },
                {
                  "id": "no-source",
                  "cropId": "mango",
                  "kind": "outbreak",
                  "proposedValue": "Unsupported issue"
                }
              ]
            }
        """.trimIndent()

        val updates = OfficialUpdateParser.decodeFeed(
            raw,
            plotId = "plot-1",
            activeCropIds = setOf("mango"),
            source = moaFeed
        )

        assertEquals(1, updates.size)
        assertEquals("plot-1", updates.single().plotId)
        assertEquals("mango", updates.single().cropId)
        assertEquals(KnowledgeVerification.PENDING_REVIEW, updates.single().sources.single().status)
    }

    @Test
    fun equalAllocationIsExactAndCustomVarietyCountIsNotLimitedToThree() {
        val allocations = PlantingWizardLogic.allocateArea(1.25, 5)

        assertEquals(5, allocations.size)
        assertEquals(1.25, allocations.sum(), 0.000001)
        assertTrue(allocations.all { it > 0 })
    }

    @Test
    fun structuredSprayCardsDoNotDisplayAiMedicineOrDosageText() {
        val result = StructuredAiCardParser.sprayAdvice(
            """{"issue":"Leaf spots","action":"Use invented pesticide at 10 ml","timing":"Inspect after rain","warning":"No active ingredient or dosage is verified","activeIngredient":"invented"}"""
        )

        assertEquals("Leaf spots", result.issue)
        assertEquals("", result.action)
        assertEquals("Inspect after rain", result.timing)
        assertEquals("", result.warning)
    }

    @Test
    fun cropRecommendationsProduceAtMostThreeCleanCards() {
        val result = StructuredAiCardParser.cropRecommendations(
            """{"recommendations":[{"name":"Tomato","harvestMonth":"May","reason":"Apply pesticide at 5 ml","warning":"Dose is unverified"},{"name":"Potato"},{"name":"Onion"},{"name":"Extra"}]}"""
        )

        assertEquals(3, result.size)
        assertEquals("Tomato", result.first().name)
        assertEquals("May", result.first().harvestMonth)
        assertEquals("", result.first().reason)
        assertEquals("", result.first().warning)
    }
}
