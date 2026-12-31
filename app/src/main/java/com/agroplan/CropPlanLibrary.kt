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
    val aliases: List<String>
)

data class CropSpacing(
    val ar: String,
    val en: String,
    val caveatAr: String,
    val sourceTitle: String,
    val sourceUrl: String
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
                aliases = aliases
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
        val annual = root.getJSONObject("annualTemplates").getJSONArray(item.template)
        if (annual.length() != 12) throw IOException("Crop template '${item.template}' must contain 12 months")
        val plan = JSONArray()
        for (index in 0 until 12) {
            val task = annual.getJSONArray(index)
            val titleAr = task.getString(0)
            val titleEn = task.getString(1)
            plan.put(
                JSONObject()
                    .put("month", index + 1)
                    .put("ar", titleAr)
                    .put("en", titleEn)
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
            .put("planSource", "starter-library")
            .put("varieties", JSONArray())
            .put("plan", plan)
            .put("plantingSteps", steps)
            .put("extras", JSONArray())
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
            .put("plan", plan)
            .put("plantingSteps", stepCopies)
            .put("extras", JSONArray())
    }

    fun spacing(context: Context, cropId: String): CropSpacing? {
        val entry = database(context).getJSONObject("seasonalSpacing").optJSONObject(cropId) ?: return null
        return CropSpacing(
            ar = entry.optString("ar"),
            en = entry.optString("en"),
            caveatAr = entry.optString("caveatAr"),
            sourceTitle = entry.optString("sourceTitle"),
            sourceUrl = entry.optString("sourceUrl")
        )
    }
}
