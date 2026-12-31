package com.agroplan

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class DiagnosisFinding(
    val label: String,
    val x: Float?,
    val y: Float?,
    val details: String,
    val treatment: String,
    val alternatives: List<String>
)

data class StructuredDiagnosis(
    val crop: String,
    val disease: String,
    val symptoms: String,
    val summary: String,
    val activeIngredient: String,
    val findings: List<DiagnosisFinding>
)

fun parseStructuredDiagnosis(rawText: String, fallbackLabel: String): StructuredDiagnosis {
    val jsonStart = rawText.indexOf('{')
    val jsonEnd = rawText.lastIndexOf('}')
    val root = if (jsonStart >= 0 && jsonEnd > jsonStart) {
        try {
            JSONObject(rawText.substring(jsonStart, jsonEnd + 1))
        } catch (_: JSONException) {
            null
        }
    } else {
        null
    }

    if (root == null) {
        val text = rawText.trim()
        return StructuredDiagnosis(
            crop = fallbackLabel,
            disease = fallbackLabel,
            symptoms = "",
            summary = text,
            activeIngredient = "",
            findings = listOf(DiagnosisFinding(fallbackLabel, null, null, text, "", emptyList()))
        )
    }

    val findingsJson = root.optJSONArray("findings") ?: JSONArray()
    val findings = (0 until findingsJson.length()).mapNotNull { index ->
        val item = findingsJson.optJSONObject(index) ?: return@mapNotNull null
        val xValue = item.optDouble("x", Double.NaN)
        val yValue = item.optDouble("y", Double.NaN)
        val hasPosition = xValue.isFinite() && yValue.isFinite() &&
            xValue in 0.0..1.0 && yValue in 0.0..1.0
        val alternatives = item.optJSONArray("alternatives")?.let { list ->
            (0 until list.length()).mapNotNull { list.optString(it).trim().takeIf { value -> value.isNotBlank() } }
        }.orEmpty()
        DiagnosisFinding(
            label = item.optString("label").trim().ifBlank { root.optString("diagnosis", fallbackLabel) },
            x = if (hasPosition) xValue.toFloat() else null,
            y = if (hasPosition) yValue.toFloat() else null,
            details = item.optString("details").trim(),
            treatment = item.optString("treatment").trim(),
            alternatives = alternatives
        )
    }.take(20)

    val disease = root.optString("diagnosis").trim().ifBlank { root.optString("disease", fallbackLabel).trim() }
    val summary = root.optString("summary").trim().ifBlank { rawText.trim() }
    return StructuredDiagnosis(
        crop = root.optString("crop").trim().ifBlank { fallbackLabel },
        disease = disease,
        symptoms = root.optString("symptoms").trim(),
        summary = summary,
        activeIngredient = root.optString("active_ingredient").trim(),
        findings = findings.ifEmpty {
            listOf(
                DiagnosisFinding(
                    disease,
                    null,
                    null,
                    root.optString("symptoms").trim().ifBlank { summary },
                    root.optString("treatment").trim(),
                    emptyList()
                )
            )
        }
    )
}
