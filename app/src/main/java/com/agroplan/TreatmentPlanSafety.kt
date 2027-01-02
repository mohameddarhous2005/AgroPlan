package com.agroplan

import org.json.JSONObject

object TreatmentPlanSafety {
    fun sanitizeUnreviewedEntry(entry: JSONObject): JSONObject {
        val copy = JSONObject(entry.toString())
        if (copy.optBoolean("agronomistReviewed", false) ||
            copy.optBoolean("treatmentUnverified", false)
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
