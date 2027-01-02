package com.agroplan

import java.util.UUID

data class FarmPlot(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val createdAt: Long
) {
    fun displayName(arabic: Boolean): String =
        (if (arabic) nameAr else nameEn).ifBlank { if (arabic) nameEn else nameAr }
}

class PlotNotebook(
    plots: List<FarmPlot> = emptyList(),
    activePlotId: String? = null,
    private val plotRecords: MutableMap<String, MutableMap<String, String>> = mutableMapOf()
) {
    private val storedPlots = plots.toMutableList()
    var activePlotId: String? = activePlotId?.takeIf { id -> storedPlots.any { it.id == id } }
        private set

    val plots: List<FarmPlot>
        get() = storedPlots.toList()

    fun create(
        nameAr: String,
        nameEn: String,
        id: String = UUID.randomUUID().toString(),
        createdAt: Long = System.currentTimeMillis()
    ): FarmPlot {
        require(nameAr.isNotBlank() || nameEn.isNotBlank()) { "Plot name is required" }
        require(storedPlots.none { it.id == id }) { "Plot ID must be unique" }
        val plot = FarmPlot(id, nameAr.trim(), nameEn.trim(), createdAt)
        storedPlots.add(plot)
        activePlotId = plot.id
        return plot
    }

    fun rename(plotId: String, nameAr: String, nameEn: String): FarmPlot {
        require(nameAr.isNotBlank() || nameEn.isNotBlank()) { "Plot name is required" }
        val index = storedPlots.indexOfFirst { it.id == plotId }
        require(index >= 0) { "Plot does not exist" }
        return storedPlots[index].copy(nameAr = nameAr.trim(), nameEn = nameEn.trim())
            .also { storedPlots[index] = it }
    }

    fun select(plotId: String?) {
        require(plotId == null || storedPlots.any { it.id == plotId }) { "Plot does not exist" }
        activePlotId = plotId
    }

    fun delete(plotId: String): Boolean {
        val removed = storedPlots.removeAll { it.id == plotId }
        if (removed) {
            plotRecords.remove(plotId)
            if (activePlotId == plotId) activePlotId = storedPlots.firstOrNull()?.id
        }
        return removed
    }

    fun putRecord(plotId: String, key: String, value: String) {
        require(storedPlots.any { it.id == plotId }) { "Plot does not exist" }
        require(key.isNotBlank()) { "Record key is required" }
        plotRecords.getOrPut(plotId) { mutableMapOf() }[key] = value
    }

    fun record(plotId: String, key: String): String? = plotRecords[plotId]?.get(key)

    fun records(plotId: String): Map<String, String> = plotRecords[plotId]?.toMap().orEmpty()

    companion object {
        fun restore(
            plots: List<FarmPlot>,
            activePlotId: String?,
            legacyRecordKeys: Set<String>
        ): PlotNotebook {
            if (plots.isNotEmpty() || legacyRecordKeys.isEmpty()) {
                return PlotNotebook(plots, activePlotId)
            }
            val legacyPlot = FarmPlot("legacy_farm", "مزرعتي", "My farm", 0L)
            return PlotNotebook(listOf(legacyPlot), legacyPlot.id)
        }
    }
}

object PlotNotebookMigration {
    private val metadataOnlyKeys = setOf(
        "photo_history_cleanup_error",
        "region_id",
        FarmLocation.PREFERENCE_KEY,
        "w_temp",
        "w_wind",
        "w_rain",
        "weather_alert_due_at",
        "weather_alert_cycle",
        "plan_review_due_at",
        "plan_review_cycle",
        "plan_review_last_ts",
        "plan_review_last_error",
        "plan_review_proposals_added",
        "auto_outbreak_ts"
    )
    private val emptyableLists = setOf(
        "custom_crops_v1",
        "ledger_v1",
        "scan_logs_v1",
        "field_photo_diary_v1",
        "treatment_proposals_v1"
    )

    fun hasSavedFarmRecords(records: Map<String, Any?>): Boolean =
        records.any { (key, value) ->
            when {
                key in metadataOnlyKeys || key.startsWith("weather_alert_") -> false
                key in emptyableLists && value is String ->
                    value.filterNot { it.isWhitespace() } != "[]"
                else -> true
            }
        }
}
