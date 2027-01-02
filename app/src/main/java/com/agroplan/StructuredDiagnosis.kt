package com.agroplan

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class FindingCategory(val id: String, val isHazard: Boolean = false) {
    PEST("pest", true),
    FUNGAL("fungal", true),
    BACTERIAL("bacterial", true),
    VIRAL("viral", true),
    PERSISTENT_WILTING("persistent_wilting", true),
    THIRST("thirst"),
    FERTILIZATION("fertilization"),
    OVERCROWDING("overcrowding"),
    OTHER("other")
}

data class DiagnosisFinding(
    val label: String,
    val x: Float?,
    val y: Float?,
    val details: String,
    val treatment: String,
    val alternatives: List<String>,
    val category: FindingCategory = FindingCategory.OTHER,
    val severity: String = "",
    val confidencePercent: Int? = null,
    val confirmed: Boolean = false,
    val boundingBox: NormalizedImageRect? = null
)

data class StructuredDiagnosis(
    val crop: String,
    val disease: String,
    val symptoms: String,
    val summary: String,
    val activeIngredient: String,
    val findings: List<DiagnosisFinding>,
    val noHazardFound: Boolean = false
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
        val box = item.optJSONArray("bbox")?.let { coordinates ->
            if (coordinates.length() < 4) return@let null
            val left = coordinates.optDouble(0, Double.NaN)
            val top = coordinates.optDouble(1, Double.NaN)
            val right = coordinates.optDouble(2, Double.NaN)
            val bottom = coordinates.optDouble(3, Double.NaN)
            if (listOf(left, top, right, bottom).all { it.isFinite() && it in 0.0..1.0 } &&
                right > left && bottom > top
            ) {
                NormalizedImageRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
            } else null
        }
        val hasPosition = xValue.isFinite() && yValue.isFinite() &&
            xValue in 0.0..1.0 && yValue in 0.0..1.0
        val pointX = if (hasPosition) xValue.toFloat() else box?.let { (it.left + it.right) / 2f }
        val pointY = if (hasPosition) yValue.toFloat() else box?.let { (it.top + it.bottom) / 2f }
        val alternatives = item.optJSONArray("alternatives")?.let { list ->
            (0 until list.length()).mapNotNull { list.optString(it).trim().takeIf { value -> value.isNotBlank() } }
        }.orEmpty()
        val label = item.optString("label").trim().ifBlank { root.optString("diagnosis", fallbackLabel) }
        val details = item.optString("details").trim()
        val categoryText = item.optString("category").ifBlank { item.optString("kind") }
        val confidenceValue = item.optDouble("confidence", Double.NaN)
        val confidencePercent = if (confidenceValue.isFinite() && confidenceValue in 0.0..100.0) {
            (if (confidenceValue <= 1.0) confidenceValue * 100.0 else confidenceValue).toInt().coerceIn(0, 100)
        } else null
        DiagnosisFinding(
            label = label,
            x = pointX,
            y = pointY,
            details = details,
            treatment = item.optString("treatment").trim(),
            alternatives = alternatives,
            category = classifyFindingCategory(categoryText, label, details),
            severity = item.optString("severity").trim(),
            confidencePercent = confidencePercent,
            confirmed = item.optBoolean("confirmed") ||
                item.optString("status").equals("confirmed", ignoreCase = true),
            boundingBox = box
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
        },
        noHazardFound = root.optBoolean("no_hazard") ||
            indicatesNoVisibleHazard("$disease ${root.optString("summary")} $summary")
    )
}

const val NO_VISIBLE_HAZARD_AR = "مفيش إصابة ظاهرة في الصورة دي"
const val CLOSEUP_PHOTOS_REQUEST_AR = "مش متأكد من التشخيص؛ ابعت صورة قريبة لوش وضهر الورقة."

fun gateCameraDiagnosis(diagnosis: StructuredDiagnosis): StructuredDiagnosis {
    val safeFindings = diagnosis.findings.map { finding ->
        finding.copy(details = "", treatment = "", alternatives = emptyList())
    }
    val hazards = safeFindings.filter { it.category.isHazard }
    val notes = safeFindings.filterNot { it.category.isHazard }
    val noHazard = diagnosis.noHazardFound ||
        indicatesNoVisibleHazard("${diagnosis.disease} ${diagnosis.summary}") ||
        hazards.isEmpty() && notes.any { it.category != FindingCategory.OTHER }
    if (noHazard) {
        return diagnosis.copy(
            disease = NO_VISIBLE_HAZARD_AR,
            symptoms = "",
            summary = NO_VISIBLE_HAZARD_AR,
            activeIngredient = "",
            findings = notes,
            noHazardFound = true
        )
    }

    val uncertain = hazards.isEmpty() || hazards.any {
        it.confidencePercent == null || it.confidencePercent < 60
    }
    val safeSummary = if (uncertain) {
        CLOSEUP_PHOTOS_REQUEST_AR
    } else {
        "علامات محتملة تحتاج مراجعة مهندس زراعي محلي؛ لا توجد توصية مبيد معتمدة."
    }
    return diagnosis.copy(
        symptoms = "",
        summary = safeSummary,
        activeIngredient = "",
        findings = safeFindings,
        noHazardFound = false
    )
}

fun refineCameraDiagnosis(
    diagnosis: StructuredDiagnosis,
    closeup: StructuredDiagnosis
): StructuredDiagnosis {
    var closeupIndex = 0
    val refined = diagnosis.findings.map { finding ->
        if (!finding.category.isHazard) return@map finding
        if (finding.x == null || finding.y == null) return@map finding.copy(confidencePercent = null)
        val observation = closeup.findings.getOrNull(closeupIndex++)
            ?: return@map finding.copy(confidencePercent = null)
        finding.copy(
            severity = observation.severity.ifBlank { finding.severity },
            confidencePercent = observation.confidencePercent,
            confirmed = observation.confirmed
        )
    }
    return gateCameraDiagnosis(diagnosis.copy(findings = refined))
}

private fun classifyFindingCategory(rawCategory: String, label: String, details: String): FindingCategory {
    val text = "$rawCategory $label $details".lowercase()
    return when {
        listOf("persistent_wilting", "persistent wilting", "ذبول مستمر").any(text::contains) ->
            FindingCategory.PERSISTENT_WILTING
        listOf("pest", "insect", "aphid", "worm", "المن", "ديدان", "حشرة", "آفة").any(text::contains) ->
            FindingCategory.PEST
        listOf("fungal", "fungus", "mildew", "fungi", "فطري", "فطر").any(text::contains) ->
            FindingCategory.FUNGAL
        listOf("bacterial", "bacteria", "بكتيري", "بكتيريا").any(text::contains) ->
            FindingCategory.BACTERIAL
        listOf("viral", "virus", "فيروسي", "فيروس").any(text::contains) ->
            FindingCategory.VIRAL
        listOf("thirst", "water stress", "عطش").any(text::contains) -> FindingCategory.THIRST
        listOf("fertilization", "fertilizer", "nutrition", "تسميد", "تغذية").any(text::contains) ->
            FindingCategory.FERTILIZATION
        listOf("overcrowding", "crowded leaves", "زحمة ورق", "ازدحام").any(text::contains) ->
            FindingCategory.OVERCROWDING
        else -> FindingCategory.OTHER
    }
}

private fun indicatesNoVisibleHazard(text: String): Boolean {
    val normalized = text.lowercase()
    return listOf(
        "مفيش إصابة",
        "لا توجد إصابة",
        "لا تظهر إصابة",
        "سليم",
        "healthy",
        "no visible disease",
        "no visible pest",
        "no hazard",
        "no disease detected"
    ).any(normalized::contains)
}
