package com.agroplan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

data class CropLibraryItem(
    val id: String,
    val ar: String,
    val en: String,
    val icon: String,
    val template: String,
    val planting: String,
    val aliases: List<String>,
    val spacing: CropSpacing?
)

data class SpacingRange(val min: Double, val max: Double)

data class CropSpacing(
    val ar: String,
    val en: String,
    val caveatAr: String,
    val sourceTitle: String,
    val sourceUrl: String,
    val publicationDate: String = "",
    val lastVerifiedDate: String = "",
    val verificationStatus: String = KnowledgeVerification.PENDING_REVIEW.name,
    val betweenPitsM: SpacingRange? = null,
    val betweenRowsM: SpacingRange? = null
)

object CropPlanLibrary {
    private const val ASSET = "crops_plans_db.json"
    @Volatile private var cachedDatabase: JSONObject? = null

    @Synchronized
    private fun database(context: Context): JSONObject {
        cachedDatabase?.let { return it }
        val json = context.applicationContext.assets.open(ASSET).bufferedReader().use { it.readText() }
        val parsed = JSONObject(json)
        if (parsed.optInt("version") != 1) throw IOException("Unsupported crop-plan library version")
        cachedDatabase = parsed
        return parsed
    }

    fun items(context: Context): List<CropLibraryItem> {
        val trees = database(context).getJSONArray("trees")
        return (0 until trees.length()).map { index ->
            val item = trees.getJSONObject(index)
            val aliases = item.optJSONArray("aliases")?.let { values ->
                (0 until values.length()).map(values::getString)
            }.orEmpty()
            CropLibraryItem(
                id = item.getString("id"),
                ar = item.getString("ar"),
                en = item.getString("en"),
                icon = item.optString("icon", "🌱"),
                template = item.getString("template"),
                planting = item.optString("planting", "orchard"),
                aliases = aliases,
                spacing = spacingFromTree(item.optJSONObject("spacing"))
            )
        }
    }

    fun search(context: Context, query: String): List<CropLibraryItem> {
        val needle = AgroBrain.normalizeAr(query)
        if (needle.isBlank()) return emptyList()
        return items(context).filter { item ->
            (listOf(item.ar, item.en) + item.aliases)
                .any { AgroBrain.normalizeAr(it).contains(needle) }
        }.take(8)
    }

    fun buildCrop(
        context: Context,
        item: CropLibraryItem,
        idOverride: String = item.id
    ): JSONObject {
        val root = database(context)
        val plan = JSONArray()
        val bundledPlan = bundledPlan(context, item.id)
        if (bundledPlan != null) {
            for (index in 0 until bundledPlan.length()) {
                val entry = bundledPlan.optJSONObject(index) ?: continue
                plan.put(TreatmentPlanSafety.sanitizeUnreviewedEntry(entry))
            }
        } else {
            val annual = root.getJSONObject("annualTemplates").getJSONArray(item.template)
            if (annual.length() != 12) throw IOException("Crop template '${item.template}' must contain 12 months")
            for (index in 0 until 12) {
                val task = annual.getJSONArray(index)
                plan.put(
                    JSONObject()
                        .put("month", index + 1)
                        .put("ar", task.getString(0))
                        .put("en", task.getString(1))
                        .put("whyAr", "متابعة وخدمة حسب مرحلة النمو؛ لا تُستخدم مبيدات تلقائياً.")
                        .put("whyEn", "Monitor and care by growth stage; no automatic pesticide application.")
                        .put("activeIngredient", "")
                        .put("priority", "essential")
                        .put("irrigation", "")
                        .put("matureOnly", false)
                        .put("expectedAr", "")
                        .put("expectedEn", "")
                )
            }
        }
        val planting = root.getJSONObject("plantingSteps").getJSONArray(item.planting)
        val steps = JSONArray()
        for (index in 0 until planting.length()) {
            val step = planting.getJSONArray(index)
            steps.put(
                JSONObject()
                    .put("step", index + 1)
                    .put("ar", step.getString(0))
                    .put("en", step.getString(1))
            )
        }
        return JSONObject()
            .put("id", idOverride)
            .put("ar", item.ar)
            .put("en", item.en)
            .put("icon", item.icon)
            .put("isCustom", true)
            .put("planSource", if (bundledPlan != null) "bundled-plan" else "starter-library")
            .put("varieties", JSONArray())
            .put("careCategories", JSONArray(MonthlyCarePlanLogic.CATEGORY_IDS))
            .put("plan", plan)
            .put("plantingSteps", steps)
            .put("plantingSpacingAr", item.spacing?.let(::formatSpacingAr).orEmpty())
            .put("plantingSpacingEn", item.spacing?.let(::formatSpacingEn).orEmpty())
            .put("plantingSpacingCaveatAr", item.spacing?.caveatAr.orEmpty())
            .put("plantingSpacingSource", item.spacing?.sourceTitle.orEmpty())
            .put("spacingSourceUrl", item.spacing?.sourceUrl.orEmpty())
            .put("spacingPublicationDate", item.spacing?.publicationDate.orEmpty())
            .put("spacingLastVerifiedDate", item.spacing?.lastVerifiedDate.orEmpty())
            .put("spacingVerificationStatus", item.spacing?.verificationStatus ?: KnowledgeVerification.PENDING_REVIEW.name)
            .put("extras", JSONArray())
    }

    private fun bundledPlan(context: Context, cropId: String): JSONArray? {
        val plans = JSONArray(context.applicationContext.assets.open("plans.json").bufferedReader().use { it.readText() })
        val crop = (0 until plans.length())
            .mapNotNull(plans::optJSONObject)
            .firstOrNull { it.optString("id") == cropId }
        return crop?.optJSONArray("plan")
    }

    fun buildManualCrop(context: Context, name: String, icon: String, id: String): JSONObject {
        val item = search(context, name).firstOrNull()
        if (item != null) return buildCrop(context, item, id)

        val plan = JSONArray()
        for (month in 1..12) {
            plan.put(
                JSONObject()
                    .put("month", month)
                    .put("ar", "فحص وخدمة $name — الشهر $month")
                    .put("en", "Scout and care for $name — month $month")
                    .put("whyAr", "خطة عامة قابلة للتحرير؛ حدّد الخدمة وفق الصنف والإرشاد المحلي.")
                    .put("whyEn", "Editable starter plan; adapt care to cultivar and local extension advice.")
                    .put("activeIngredient", "")
                    .put("priority", "essential")
                    .put("irrigation", "")
                    .put("matureOnly", false)
                    .put("expectedAr", "")
                    .put("expectedEn", "")
            )
        }
        val steps = database(context).getJSONObject("plantingSteps").getJSONArray("orchard")
        val stepCopies = JSONArray()
        for (index in 0 until steps.length()) {
            val pair = steps.getJSONArray(index)
            stepCopies.put(JSONObject().put("step", index + 1).put("ar", pair.getString(0)).put("en", pair.getString(1)))
        }
        return JSONObject()
            .put("id", id)
            .put("ar", name)
            .put("en", name)
            .put("icon", icon)
            .put("isCustom", true)
            .put("planSource", "manual-template")
            .put("varieties", JSONArray())
            .put("careCategories", JSONArray(MonthlyCarePlanLogic.CATEGORY_IDS))
            .put("plan", plan)
            .put("plantingSteps", stepCopies)
            .put("extras", JSONArray())
    }

    fun attachSpacing(context: Context, crop: JSONObject): JSONObject {
        val spacing = spacing(context, crop.optString("id")) ?: return crop
        crop.put("plantingSpacingAr", formatSpacingAr(spacing))
            .put("plantingSpacingEn", formatSpacingEn(spacing))
            .put("plantingSpacingCaveatAr", spacing.caveatAr)
            .put("plantingSpacingSource", spacing.sourceTitle)
            .put("spacingSourceUrl", spacing.sourceUrl)
            .put("spacingPublicationDate", spacing.publicationDate)
            .put("spacingLastVerifiedDate", spacing.lastVerifiedDate)
            .put("spacingVerificationStatus", spacing.verificationStatus)
        return crop
    }

    fun spacing(context: Context, cropId: String): CropSpacing? {
        val tree = database(context).getJSONArray("trees").let { trees ->
            (0 until trees.length()).map(trees::getJSONObject).firstOrNull { it.optString("id") == cropId }
        }
        tree?.optJSONObject("spacing")?.let { return spacingFromTree(it) }
        val entry = database(context).getJSONObject("seasonalSpacing").optJSONObject(cropId) ?: return null
        return CropSpacing(
            ar = entry.optString("ar"),
            en = entry.optString("en"),
            caveatAr = entry.optString("caveatAr"),
            sourceTitle = entry.optString("sourceTitle"),
            sourceUrl = entry.optString("sourceUrl"),
            publicationDate = entry.optString("publicationDate"),
            lastVerifiedDate = entry.optString("lastVerifiedDate"),
            verificationStatus = entry.optString("verificationStatus", KnowledgeVerification.PENDING_REVIEW.name)
        )
    }

    private fun spacingFromTree(entry: JSONObject?): CropSpacing? {
        entry ?: return null
        val pits = entry.optJSONObject("betweenPitsM")?.let(::rangeFromJson) ?: return null
        val rows = entry.optJSONObject("betweenRowsM")?.let(::rangeFromJson) ?: return null
        return CropSpacing(
            ar = "",
            en = "",
            caveatAr = entry.optString("caveatAr"),
            sourceTitle = entry.optString("sourceTitle"),
            sourceUrl = entry.optString("sourceUrl"),
            publicationDate = entry.optString("publicationDate"),
            lastVerifiedDate = entry.optString("lastVerifiedDate"),
            verificationStatus = entry.optString("verificationStatus", KnowledgeVerification.PENDING_REVIEW.name),
            betweenPitsM = pits,
            betweenRowsM = rows
        )
    }

    private fun rangeFromJson(value: JSONObject): SpacingRange? {
        val min = value.optDouble("min", Double.NaN)
        val max = value.optDouble("max", Double.NaN)
        if (!min.isFinite() || !max.isFinite() || min <= 0.0 || max < min) return null
        return SpacingRange(min, max)
    }

    private fun formatSpacingAr(spacing: CropSpacing): String =
        "بين الجور: ${formatRange(spacing.betweenPitsM)} م × بين الخطوط: ${formatRange(spacing.betweenRowsM)} م"

    private fun formatSpacingEn(spacing: CropSpacing): String =
        "Between plants: ${formatRange(spacing.betweenPitsM)} m × rows: ${formatRange(spacing.betweenRowsM)} m"

    private fun formatRange(range: SpacingRange?): String {
        range ?: return "—"
        fun format(value: Double): String = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
        return if (range.min == range.max) format(range.min) else "${format(range.min)}–${format(range.max)}"
    }
}
