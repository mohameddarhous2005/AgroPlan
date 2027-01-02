package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class AgroBrainAlertSafetyTest {
    private fun alert(
        source: String,
        plotId: String = "",
        reports: List<OfficialSourceReport> = emptyList()
    ) = OutbreakAlert(
        id = "alert-1",
        crop = "مانجو",
        title = "بلاغ ميداني",
        month = 2,
        description = "ملاحظة",
        prevention = "فحص بصري",
        source = source,
        ts = 1L,
        area = "الشرقية",
        plotId = plotId,
        sources = reports
    )

    @Test
    fun manualReportsAreBoundToTheirPlot() {
        assertEquals("plot-1", AgroBrain.scopeAlertForPlot(alert("manual"), "plot-1").plotId)
        assertThrows(IllegalArgumentException::class.java) {
            AgroBrain.scopeAlertForPlot(alert("manual", plotId = "plot-2"), "plot-1")
        }
    }

    @Test
    fun onlySourcedOfficialAlertsCanBeSavedAsOfficial() {
        assertThrows(IllegalArgumentException::class.java) {
            AgroBrain.scopeAlertForPlot(alert("ai"), "plot-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgroBrain.scopeAlertForPlot(alert("official", plotId = "plot-1"), "plot-1")
        }

        val report = OfficialSourceReport(
            sourceId = "moa",
            sourceName = "Egyptian Ministry of Agriculture",
            url = "https://moa.gov.eg/report",
            publicationDate = "2026-02-20",
            summary = "Official source report",
            verifiedAt = 100L,
            status = KnowledgeVerification.OFFICIAL_VERIFIED
        )
        assertThrows(IllegalArgumentException::class.java) {
            AgroBrain.scopeAlertForPlot(
                alert("official", "plot-1", listOf(report.copy(url = "https://evil.invalid/report"))),
                "plot-1"
            )
        }
        assertEquals(
            "plot-1",
            AgroBrain.scopeAlertForPlot(alert("official", "plot-1", listOf(report)), "plot-1").plotId
        )
    }

    @Test
    fun importedOfficialAlertIsDemotedUntilItCanBeReviewedAgain() {
        val report = OfficialSourceReport(
            sourceId = "moa",
            sourceName = "Egyptian Ministry of Agriculture",
            url = "https://moa.gov.eg/report",
            publicationDate = "2026-02-20",
            summary = "Imported report",
            verifiedAt = 100L,
            status = KnowledgeVerification.OFFICIAL_VERIFIED
        )

        val imported = AgroBrain.importedAlertForReview(alert("official", "plot-1", listOf(report)))

        assertEquals("manual", imported.source)
        assertEquals(KnowledgeVerification.PENDING_REVIEW, imported.sources.single().status)
        assertEquals(0L, imported.sources.single().verifiedAt)
    }

    @Test
    fun legacyLearningAndAdviceAreScopedToFirstPlotWithoutPromotingOldAlerts() {
        val root = JSONObject()
            .put(
                "entries",
                JSONArray().put(JSONObject().put("id", "old-entry").put("source", "manual"))
            )
            .put(
                "alerts",
                JSONArray().put(JSONObject().put("id", "old-ai").put("source", "ai"))
            )
            .put("cropAdvice", JSONObject().put("mango", JSONObject().put("text", "old advice")))
            .put("marketForecast", JSONObject().put("text", "old forecast").put("ts", 1L))

        AgroBrain.migrateUnscopedDataToPlot(root, "plot-1")

        assertEquals("plot-1", root.getJSONArray("entries").getJSONObject(0).getString("plotId"))
        assertFalse(root.getJSONArray("alerts").getJSONObject(0).has("plotId"))
        assertEquals("old advice", root.getJSONObject("cropAdvice").getJSONObject("plot-1|mango").getString("text"))
        assertEquals("old forecast", root.getJSONObject("marketForecast").getJSONObject("plot-1").getString("text"))
    }
}
