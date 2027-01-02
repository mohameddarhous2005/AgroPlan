package com.agroplan

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.work.WorkManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

private const val PLOT_LIST_KEY = "farm_plots_v1"
private const val ACTIVE_PLOT_KEY = "farm_active_plot_id"
private const val PLOT_DATA_PREFIX = "plot_data_"
private const val LEGACY_PLOT_ID = "legacy_farm"
private const val PLOT_SCHEMA_VERSION = 1

private fun plotDataKey(plotId: String, key: String): String =
    "$PLOT_DATA_PREFIX${plotId}_$key"

internal fun isPlotScopedPreference(key: String): Boolean =
    key == "custom_crops_v1" ||
    key in setOf(
        "ledger_v1",
        "scan_logs_v1",
        "field_photo_diary_v1",
        "treatment_proposals_v1",
        "official_updates_v1",
        "official_update_backups_v1",
        "farm_learning_v1",
        "follow_meta_v1",
        "weather_notices_v1",
        "photo_history_cleanup_error",
        "region_id",
        FarmLocation.PREFERENCE_KEY,
        "w_temp",
        "w_wind",
        "w_rain"
    ) ||
        key.startsWith("crop_") ||
        key.startsWith("plant_") ||
        key.startsWith("fert_") ||
        key.startsWith("area_f_") ||
        key.startsWith("area_k_") ||
        key.startsWith("trees_") ||
        key.startsWith("tank_l_") ||
        key.startsWith("water_l_") ||
        key.startsWith("low_") ||
        key.startsWith("young_") ||
        key.startsWith("var_") ||
        key.startsWith("done_") ||
        key.startsWith("skip_") ||
        key.startsWith("phi_") ||
        key.startsWith("tier_") ||
        key.startsWith("diy_") ||
        key.startsWith("rate_") ||
        key.startsWith("pack_") ||
        key.startsWith("price_") ||
        key.startsWith("basis_") ||
        key.startsWith("alt_name_") ||
        key.startsWith("alt_price_") ||
        key.startsWith("extra_disease_") ||
        key.startsWith("extra_treat_") ||
        key.startsWith("follow_status_") ||
        key.startsWith("plan_review_") ||
        key.startsWith("weather_alert_") ||
        key.startsWith("banana_w_")

private fun copyPreference(editor: SharedPreferences.Editor, key: String, value: Any?) {
    when (value) {
        is String -> editor.putString(key, value)
        is Boolean -> editor.putBoolean(key, value)
        is Int -> editor.putInt(key, value)
        is Long -> editor.putLong(key, value)
        is Float -> editor.putFloat(key, value)
        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toMutableSet())
    }
}

object PlotStore {
    private fun raw(context: Context): SharedPreferences =
        context.getSharedPreferences("agro", Context.MODE_PRIVATE)

    @Synchronized
    fun initialize(context: Context): PlotNotebook {
        val preferences = raw(context)
        var notebook = read(preferences)
        if (notebook.plots.isEmpty()) {
            val oldPlotData = preferences.all.filterKeys(::isPlotScopedPreference)
                .filterKeys { it != "photo_history_cleanup_error" }
            if (PlotNotebookMigration.hasSavedFarmRecords(oldPlotData)) {
                val legacyRecords = oldPlotData
                notebook = PlotNotebook.restore(
                    emptyList(),
                    null,
                    legacyRecords.keys
                )
                val editor = preferences.edit()
                legacyRecords.forEach { (key, value) ->
                    copyPreference(editor, plotDataKey(LEGACY_PLOT_ID, key), value)
                    editor.remove(key)
                }
                editor
                    .putString(PLOT_LIST_KEY, serialize(notebook))
                    .putString(ACTIVE_PLOT_KEY, LEGACY_PLOT_ID)
                    .apply()
            }
        }
        if (notebook.plots.isNotEmpty() && notebook.activePlotId == null) {
            notebook.select(notebook.plots.first().id)
            persist(preferences, notebook)
        }
        val brainMigrationPlot = notebook.plots.firstOrNull { it.id == LEGACY_PLOT_ID }
            ?: notebook.plots.singleOrNull()
        brainMigrationPlot?.let { AgroBrain.migrateUnscopedDataToPlot(context, it.id) }
        return notebook
    }

    fun load(context: Context): PlotNotebook = read(raw(context))

    fun migrateLegacyCatalog(context: Context, catalog: List<JSONObject>) {
        val preferences = raw(context)
        if (preferences.getBoolean("legacy_crop_catalog_migrated_v1", false)) return
        val legacyPlot = read(preferences).plots.firstOrNull { it.id == LEGACY_PLOT_ID } ?: return
        val plotContext = inPlot(context, legacyPlot.id) ?: return
        val existing = try {
            JSONArray(plotContext.prefs().getString("custom_crops_v1", "[]") ?: "[]")
        } catch (e: Exception) {
            throw IllegalStateException("Could not migrate existing plot crops; stored data was left unchanged.", e)
        }
        val knownIds = (0 until existing.length())
            .mapNotNull { existing.optJSONObject(it)?.optString("id") }
            .toMutableSet()
        catalog.forEach { crop ->
            if (knownIds.add(crop.optString("id"))) {
                existing.put(JSONObject(crop.toString()).put("isCustom", true))
            }
        }
        preferences.edit()
            .putString(plotDataKey(legacyPlot.id, "custom_crops_v1"), existing.toString())
            .putBoolean("legacy_crop_catalog_migrated_v1", true)
            .apply()
    }

    fun create(context: Context, nameAr: String, nameEn: String): FarmPlot {
        val preferences = raw(context)
        val notebook = read(preferences)
        val wasEmpty = notebook.plots.isEmpty()
        val plot = notebook.create(nameAr, nameEn)
        if (wasEmpty) {
            val oldSettings = preferences.all.filterKeys {
                it == "region_id" || it == FarmLocation.PREFERENCE_KEY ||
                    it == "w_temp" || it == "w_wind" ||
                    it == "w_rain" || it.startsWith("weather_alert_")
            }
            val editor = preferences.edit()
                .putString(PLOT_LIST_KEY, serialize(notebook))
                .putString(ACTIVE_PLOT_KEY, plot.id)
            oldSettings.forEach { (key, value) ->
                copyPreference(editor, plotDataKey(plot.id, key), value)
                editor.remove(key)
            }
            editor.apply()
            AgroBrain.migrateUnscopedDataToPlot(context, plot.id)
        } else {
            persist(preferences, notebook)
        }
        return plot
    }

    fun rename(context: Context, plotId: String, nameAr: String, nameEn: String): FarmPlot {
        val preferences = raw(context)
        val notebook = read(preferences)
        val plot = notebook.rename(plotId, nameAr, nameEn)
        persist(preferences, notebook)
        return plot
    }

    fun select(context: Context, plotId: String) {
        val preferences = raw(context)
        val notebook = read(preferences)
        notebook.select(plotId)
        persist(preferences, notebook)
    }

    fun delete(context: Context, plotId: String): Boolean {
        require(plotId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid plot ID" }
        val preferences = raw(context)
        val notebook = read(preferences)
        if (!notebook.delete(plotId)) return false
        val editor = preferences.edit()
        preferences.all.keys
            .filter { it.startsWith("$PLOT_DATA_PREFIX${plotId}_") }
            .forEach { editor.remove(it) }
        editor.putString(PLOT_LIST_KEY, serialize(notebook))
        notebook.activePlotId?.let { editor.putString(ACTIVE_PLOT_KEY, it) }
            ?: editor.remove(ACTIVE_PLOT_KEY)
        editor.apply()
        WorkManager.getInstance(context).cancelAllWorkByTag("plot_$plotId")
        listOf(
            File(context.filesDir, "ai_scan_logs/$plotId"),
            File(context.filesDir, "field_diary/$plotId"),
            File(context.filesDir, "plan_backups/$plotId")
        ).forEach { directory ->
            if (directory.exists() && !directory.deleteRecursively()) {
                throw IOException("Could not delete plot files from ${directory.name}")
            }
        }
        return true
    }

    fun activePlotId(context: Context): String? =
        (context as? BoundPlotContext)?.plotId
            ?: raw(context).getString(ACTIVE_PLOT_KEY, null)
                ?.takeIf { id -> read(raw(context)).plots.any { it.id == id } }

    fun inPlot(context: Context, plotId: String): Context? {
        require(plotId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid plot ID" }
        return load(context).plots.firstOrNull { it.id == plotId }
            ?.let { BoundPlotContext(context, it.id) }
    }

    private fun read(preferences: SharedPreferences): PlotNotebook {
        val plots = try {
            val raw = preferences.getString(PLOT_LIST_KEY, null)
            if (raw.isNullOrBlank()) {
                emptyList()
            } else {
                val rows = if (raw.trimStart().startsWith("[")) {
                    JSONArray(raw)
                } else {
                    val notebook = JSONObject(raw)
                    val schema = notebook.optInt("schemaVersion", 0)
                    check(schema <= PLOT_SCHEMA_VERSION) { "Unsupported farm plot schema version: $schema" }
                    notebook.optJSONArray("plots") ?: JSONArray()
                }
                (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONObject(index) ?: return@mapNotNull null
                    val id = row.optString("id")
                    if (id.isBlank()) return@mapNotNull null
                    check(id.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid plot ID" }
                    FarmPlot(
                        id = id,
                        nameAr = row.optString("nameAr"),
                        nameEn = row.optString("nameEn"),
                        createdAt = row.optLong("createdAt")
                    )
                }
            }
        } catch (e: Exception) {
            throw IllegalStateException("Could not read farm plots; stored data was left unchanged.", e)
        }
        return PlotNotebook(
            plots = plots,
            activePlotId = preferences.getString(ACTIVE_PLOT_KEY, null)
                ?.takeIf { id -> plots.any { it.id == id } }
        )
    }

    private fun persist(preferences: SharedPreferences, notebook: PlotNotebook) {
        val editor = preferences.edit().putString(PLOT_LIST_KEY, serialize(notebook))
        notebook.activePlotId?.let { editor.putString(ACTIVE_PLOT_KEY, it) }
            ?: editor.remove(ACTIVE_PLOT_KEY)
        editor.apply()
    }

    private fun serialize(notebook: PlotNotebook): String =
        JSONObject()
            .put("schemaVersion", PLOT_SCHEMA_VERSION)
            .put("plots", JSONArray().apply {
                notebook.plots.forEach { plot ->
                    put(
                        JSONObject()
                            .put("id", plot.id)
                            .put("nameAr", plot.nameAr)
                            .put("nameEn", plot.nameEn)
                            .put("createdAt", plot.createdAt)
                    )
                }
            }).toString()
}

private class BoundPlotContext(base: Context, val plotId: String) : ContextWrapper(base)

fun Context.prefs(): SharedPreferences =
    PlotScopedPreferences(this, getSharedPreferences("agro", Context.MODE_PRIVATE))

private class PlotScopedPreferences(
    private val context: Context,
    private val delegate: SharedPreferences
) : SharedPreferences by delegate {
    private fun scopedKey(key: String): String {
        if (!isPlotScopedPreference(key)) return key
        val plotId = PlotStore.activePlotId(context) ?: return key
        return plotDataKey(plotId, key)
    }

    override fun getAll(): MutableMap<String, *> {
        val plotId = PlotStore.activePlotId(context)
        val prefix = plotId?.let { "$PLOT_DATA_PREFIX${it}_" }
        val values = delegate.all.filterKeys {
            !isPlotScopedPreference(it) && !it.startsWith(PLOT_DATA_PREFIX)
        }.toMutableMap()
        if (prefix != null) {
            delegate.all.forEach { (key, value) ->
                if (key.startsWith(prefix)) values[key.removePrefix(prefix)] = value
            }
        }
        return values
    }

    override fun getString(key: String?, defValue: String?): String? =
        delegate.getString(key?.let(::scopedKey), defValue)

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        delegate.getStringSet(key?.let(::scopedKey), defValues)

    override fun getInt(key: String?, defValue: Int): Int =
        delegate.getInt(key?.let(::scopedKey), defValue)

    override fun getLong(key: String?, defValue: Long): Long =
        delegate.getLong(key?.let(::scopedKey), defValue)

    override fun getFloat(key: String?, defValue: Float): Float =
        delegate.getFloat(key?.let(::scopedKey), defValue)

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        delegate.getBoolean(key?.let(::scopedKey), defValue)

    override fun contains(key: String?): Boolean =
        delegate.contains(key?.let(::scopedKey))

    override fun edit(): SharedPreferences.Editor =
        PlotScopedEditor(delegate.edit(), ::scopedKey)
}

private class PlotScopedEditor(
    private val delegate: SharedPreferences.Editor,
    private val scopedKey: (String) -> String
) : SharedPreferences.Editor by delegate {
    override fun putString(key: String?, value: String?): SharedPreferences.Editor =
        delegate.putString(key?.let(scopedKey), value)

    override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor =
        delegate.putStringSet(key?.let(scopedKey), values)

    override fun putInt(key: String?, value: Int): SharedPreferences.Editor =
        delegate.putInt(key?.let(scopedKey), value)

    override fun putLong(key: String?, value: Long): SharedPreferences.Editor =
        delegate.putLong(key?.let(scopedKey), value)

    override fun putFloat(key: String?, value: Float): SharedPreferences.Editor =
        delegate.putFloat(key?.let(scopedKey), value)

    override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
        delegate.putBoolean(key?.let(scopedKey), value)

    override fun remove(key: String?): SharedPreferences.Editor =
        delegate.remove(key?.let(scopedKey))
}
