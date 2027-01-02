package com.agroplan

import org.json.JSONObject

object TreatmentPlanSafety {
    fun sanitizeUnreviewedEntry(entry: JSONObject): JSONObject {
        val copy = JSONObject(entry.toString())
        if (!copy.has("sourceName")) copy.put("sourceName", "AgroPlan historical library")
        if (!copy.has("sourceUrl")) copy.put("sourceUrl", "")
        if (!copy.has("publicationDate")) copy.put("publicationDate", "")
        if (!copy.has("lastVerifiedDate")) copy.put("lastVerifiedDate", "")
        if (!copy.has("verificationStatus")) copy.put("verificationStatus", KnowledgeVerification.PENDING_REVIEW.name)
        val verifiedReports = copy.optJSONArray("sourceReports")
        val reportsVerified = verifiedReports != null && verifiedReports.length() > 0 &&
            (0 until verifiedReports.length()).all { index ->
                verifiedReports.optJSONObject(index)?.optString("status") == KnowledgeVerification.OFFICIAL_VERIFIED.name
            }
        if (copy.optBoolean("agronomistReviewed", false) ||
            copy.optBoolean("treatmentUnverified", false) ||
            copy.optString("verificationStatus") == KnowledgeVerification.OFFICIAL_VERIFIED.name && reportsVerified
        ) return copy

        val hasChemicalData = copy.optString("activeIngredient").isNotBlank() ||
            copy.has("tiers") || copy.has("diy")
        if (hasChemicalData) {
            copy.put("labelCalculator", true)
            copy.put("treatmentUnverified", true)
            val originalTiers = copy.optJSONObject("tiers")
            val sampleProduct = originalTiers?.optJSONObject("best")
                ?: originalTiers?.optJSONObject("mid")
                ?: originalTiers?.optJSONObject("budget")
            if (sampleProduct != null) {
                copy.put(
                    "tiers",
                    JSONObject().put(
                        "label",
                        JSONObject()
                            .put("unit", sampleProduct.optString("unit", "ml"))
                            .put("placeholder", true)
                            .put("unverifiedPlanData", true)
                    )
                )
            } else {
                copy.remove("tiers")
            }
            copy.remove("diy")
        }
        return copy
    }
}
