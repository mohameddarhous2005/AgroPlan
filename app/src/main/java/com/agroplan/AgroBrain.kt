package com.agroplan

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BrainEntry(
    val id: String,
    val crop: String,
    val disease: String,
    val symptoms: String,
    val treatment: String,
    val activeIngredient: String,
    val source: String, // "ai", "manual", "sync"
    val provider: String,
    val ts: Long,
    val visualSymptoms: String = "",
    val plotId: String = ""
)

data class OutbreakAlert(
    val id: String,
    val crop: String,
    val title: String,
    val month: Int,
    val description: String,
    val prevention: String,
    val source: String, // "ai", "manual", "sync"
    val ts: Long,
    val area: String = "",
    val plotId: String = "",
    val sources: List<OfficialSourceReport> = emptyList()
)

data class BrainStats(
    val entriesCount: Int,
    val alertsCount: Int,
    val cachedAdviceCount: Int,
    val lastDriveSync: Long,
    val lastServerSync: Long,
    val driveLinked: Boolean,
    val serverLinked: Boolean
)

private fun sourceReportJson(report: OfficialSourceReport): JSONObject = JSONObject()
    .put("sourceId", report.sourceId)
    .put("sourceName", report.sourceName)
    .put("url", report.url)
    .put("publicationDate", report.publicationDate)
    .put("summary", report.summary)
    .put("verifiedAt", report.verifiedAt)
    .put("status", report.status.name)

private fun parseSourceReports(rows: JSONArray?): List<OfficialSourceReport> {
    if (rows == null) return emptyList()
    return (0 until rows.length()).mapNotNull { index ->
        rows.optJSONObject(index)?.let { row ->
            OfficialSourceReport(
                sourceId = row.optString("sourceId"),
                sourceName = row.optString("sourceName"),
                url = row.optString("url"),
                publicationDate = row.optString("publicationDate"),
                summary = row.optString("summary"),
                verifiedAt = row.optLong("verifiedAt"),
                status = runCatching { KnowledgeVerification.valueOf(row.optString("status")) }
                    .getOrDefault(KnowledgeVerification.PENDING_REVIEW)
            )
        }
    }
}

object AgroBrain {
    private const val FILE_NAME = "agro_brain_v1.json"
    private const val PREF_DRIVE_URI = "brain_drive_uri"
    private const val PREF_SYNC_URL = "brain_sync_url"
    private const val PREF_SYNC_TOKEN = "brain_sync_token"
    private const val PREF_LAST_DRIVE_SYNC = "brain_last_drive_sync"
    private const val PREF_LAST_SERVER_SYNC = "brain_last_server_sync"
    private const val MAX_ENTRIES = 400
    private const val MAX_ALERTS = 120

    private val lock = Any()

    private fun brainFile(ctx: Context): File = File(ctx.filesDir, FILE_NAME)

    private fun emptyRoot(): JSONObject = JSONObject()
        .put("version", 1)
        .put("updatedAt", System.currentTimeMillis())
        .put("entries", JSONArray())
        .put("alerts", JSONArray())
        .put("cropAdvice", JSONObject())
        .put("marketForecast", JSONObject())

    private fun loadRootUnlocked(ctx: Context): JSONObject {
        val f = brainFile(ctx)
        if (!f.exists()) return emptyRoot()
        return try {
            val obj = JSONObject(f.readText())
            if (!obj.has("entries")) obj.put("entries", JSONArray())
            if (!obj.has("alerts")) obj.put("alerts", JSONArray())
            if (!obj.has("cropAdvice")) obj.put("cropAdvice", JSONObject())
            if (!obj.has("marketForecast")) obj.put("marketForecast", JSONObject())
            obj
        } catch (_: Exception) {
            emptyRoot()
        }
    }

    private fun saveRootUnlocked(ctx: Context, root: JSONObject) {
        root.put("updatedAt", System.currentTimeMillis())
        val f = brainFile(ctx)
        val tmp = File(ctx.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(root.toString())
        if (tmp.exists() && !tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
    }

    private fun loadRoot(ctx: Context): JSONObject = synchronized(lock) { loadRootUnlocked(ctx) }

    private inline fun updateRoot(ctx: Context, block: (JSONObject) -> Unit) = synchronized(lock) {
        val root = loadRootUnlocked(ctx)
        block(root)
        saveRootUnlocked(ctx, root)
    }

    fun exportJson(ctx: Context): String = AiRouter.sanitizeExportJson(ctx, loadRoot(ctx)).toString(2)

    fun getDriveUri(ctx: Context): String = ctx.prefs().getString(PREF_DRIVE_URI, "") ?: ""
    fun saveDriveUri(ctx: Context, uriStr: String) = ctx.prefs().edit().putString(PREF_DRIVE_URI, uriStr).apply()

    fun getSyncUrl(ctx: Context): String = ctx.prefs().getString(PREF_SYNC_URL, "") ?: ""
    fun getSyncToken(ctx: Context): String = ctx.prefs().getString(PREF_SYNC_TOKEN, "") ?: ""
    fun saveSyncConfig(ctx: Context, url: String, token: String) {
        ctx.prefs().edit()
            .putString(PREF_SYNC_URL, url.trim())
            .putString(PREF_SYNC_TOKEN, token.trim())
            .apply()
    }

    fun getStats(ctx: Context): BrainStats {
        val p = ctx.prefs()
        val plotId = PlotStore.activePlotId(ctx).orEmpty()
        val adviceCount = loadRoot(ctx).optJSONObject("cropAdvice")?.let { map ->
            map.keys().asSequence().count { key -> key.startsWith("$plotId|") || plotId == "legacy_farm" && !key.contains("|") }
        } ?: 0
        return BrainStats(
            entriesCount = getEntries(ctx).size,
            alertsCount = getAlerts(ctx).size + getManualReports(ctx).size,
            cachedAdviceCount = adviceCount,
            lastDriveSync = p.getLong(PREF_LAST_DRIVE_SYNC, 0L),
            lastServerSync = p.getLong(PREF_LAST_SERVER_SYNC, 0L),
            driveLinked = getDriveUri(ctx).isNotBlank() || isDirectDriveEnabled(ctx),
            serverLinked = getSyncUrl(ctx).isNotBlank()
        )
    }

    fun formatTime(ts: Long): String {
        if (ts <= 0L) return "—"
        return SimpleDateFormat("dd/MM HH:mm", Locale.ENGLISH).format(Date(ts))
    }

    fun normalizeAr(raw: String): String {
        return raw.lowercase(Locale.ENGLISH)
            .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun entryFromJson(o: JSONObject): BrainEntry = BrainEntry(
        id = o.optString("id", UUID.randomUUID().toString()),
        crop = o.optString("crop", ""),
        disease = o.optString("disease", ""),
        symptoms = o.optString("symptoms", ""),
        treatment = o.optString("treatment", ""),
        activeIngredient = o.optString("activeIngredient", ""),
        source = o.optString("source", "manual"),
        provider = o.optString("provider", ""),
        ts = o.optLong("ts", 0L),
        visualSymptoms = o.optString("visualSymptoms", ""),
        plotId = o.optString("plotId")
    )

    private fun entryToJson(e: BrainEntry): JSONObject = JSONObject()
        .put("id", e.id)
        .put("crop", e.crop)
        .put("disease", e.disease)
        .put("symptoms", e.symptoms)
        .put("treatment", e.treatment)
        .put("activeIngredient", e.activeIngredient)
        .put("source", e.source)
        .put("provider", e.provider)
        .put("ts", e.ts)
        .put("visualSymptoms", e.visualSymptoms)
        .put("plotId", e.plotId)

    private fun alertFromJson(o: JSONObject): OutbreakAlert = OutbreakAlert(
        id = o.optString("id", UUID.randomUUID().toString()),
        crop = o.optString("crop", "عام"),
        title = o.optString("title", ""),
        month = o.optInt("month", 0),
        description = o.optString("description", ""),
        prevention = o.optString("prevention", ""),
        source = o.optString("source", "manual"),
        ts = o.optLong("ts", 0L),
        area = o.optString("area", ""),
        plotId = o.optString("plotId"),
        sources = parseSourceReports(o.optJSONArray("sources"))
    )

    private fun alertToJson(a: OutbreakAlert): JSONObject = JSONObject()
        .put("id", a.id)
        .put("crop", a.crop)
        .put("title", a.title)
        .put("month", a.month)
        .put("description", a.description)
        .put("prevention", a.prevention)
        .put("source", a.source)
        .put("ts", a.ts)
        .put("area", a.area)
        .put("plotId", a.plotId)
        .put("sources", JSONArray().apply { a.sources.forEach { put(sourceReportJson(it)) } })

    fun getEntries(ctx: Context): List<BrainEntry> {
        val activePlotId = PlotStore.activePlotId(ctx) ?: return emptyList()
        val arr = loadRoot(ctx).optJSONArray("entries") ?: return emptyList()
        return (0 until arr.length())
            .mapNotNull { arr.optJSONObject(it)?.let(::entryFromJson) }
            .filter { it.plotId == activePlotId }
            .sortedByDescending { it.ts }
    }

    fun getAlerts(ctx: Context): List<OutbreakAlert> {
        val activePlotId = PlotStore.activePlotId(ctx) ?: return emptyList()
        val arr = loadRoot(ctx).optJSONArray("alerts") ?: return emptyList()
        return (0 until arr.length())
            .mapNotNull { arr.optJSONObject(it)?.let(::alertFromJson) }
            .filter {
                it.plotId == activePlotId && it.source == "official" && it.sources.isNotEmpty() &&
                    it.sources.all(::isTrustedOfficialReport)
            }
            .sortedByDescending { it.ts }
    }

    fun getManualReports(ctx: Context): List<OutbreakAlert> {
        val activePlotId = PlotStore.activePlotId(ctx) ?: return emptyList()
        val arr = loadRoot(ctx).optJSONArray("alerts") ?: return emptyList()
        return (0 until arr.length())
            .mapNotNull { arr.optJSONObject(it)?.let(::alertFromJson) }
            .filter { it.plotId == activePlotId && it.source == "manual" }
            .sortedByDescending { it.ts }
    }

    fun addEntry(ctx: Context, entry: BrainEntry) {
        val plotId = entry.plotId.ifBlank { PlotStore.activePlotId(ctx).orEmpty() }
        require(plotId.isNotBlank()) { "Learned cases must belong to an existing farm plot." }
        val scopedEntry = entry.copy(plotId = plotId)
        updateRoot(ctx) { root ->
            val arr = root.optJSONArray("entries")
            val existing = (0 until (arr?.length() ?: 0))
                .mapNotNull { arr?.optJSONObject(it)?.let(::entryFromJson) }
            val merged = mergeEntryLists(existing, listOf(scopedEntry))
            root.put("entries", JSONArray().apply { merged.forEach { put(entryToJson(it)) } })
        }
    }

    fun deleteEntry(ctx: Context, id: String) {
        updateRoot(ctx) { root ->
            val arr = root.optJSONArray("entries") ?: return@updateRoot
            val out = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") != id) out.put(o)
            }
            root.put("entries", out)
        }
    }

    fun addAlert(ctx: Context, alert: OutbreakAlert) {
        val plotId = PlotStore.activePlotId(ctx)
            ?: throw IllegalStateException("An outbreak alert must belong to an existing farm plot.")
        val scopedAlert = scopeAlertForPlot(alert, plotId)
        updateRoot(ctx) { root ->
            val arr = root.optJSONArray("alerts")
            val existing = (0 until (arr?.length() ?: 0))
                .mapNotNull { arr?.optJSONObject(it)?.let(::alertFromJson) }
            val merged = mergeAlertLists(existing, listOf(scopedAlert))
            root.put("alerts", JSONArray().apply { merged.forEach { put(alertToJson(it)) } })
        }
    }

    fun migrateUnscopedDataToPlot(ctx: Context, plotId: String) {
        require(plotId.isNotBlank())
        val root = loadRoot(ctx)
        val hasUnscopedEntries = root.optJSONArray("entries")?.let { rows ->
            (0 until rows.length()).any { rows.optJSONObject(it)?.optString("plotId").isNullOrBlank() }
        } == true
        val hasUnscopedReports = root.optJSONArray("alerts")?.let { rows ->
            (0 until rows.length()).any {
                rows.optJSONObject(it)?.let { row ->
                    row.optString("plotId").isBlank() && row.optString("source") == "manual"
                } == true
            }
        } == true
        val hasUnscopedAdvice = root.optJSONObject("cropAdvice")?.keys()?.asSequence()
            ?.any { !it.contains("|") } == true
        val hasUnscopedForecast = root.optJSONObject("marketForecast")?.has("text") == true
        if (!hasUnscopedEntries && !hasUnscopedReports && !hasUnscopedAdvice && !hasUnscopedForecast) return
        updateRoot(ctx) { root -> migrateUnscopedDataToPlot(root, plotId) }
    }

    internal fun migrateUnscopedDataToPlot(root: JSONObject, plotId: String) {
        val entries = root.optJSONArray("entries") ?: JSONArray()
        for (index in 0 until entries.length()) {
            entries.optJSONObject(index)?.let { entry ->
                if (entry.optString("plotId").isBlank()) entry.put("plotId", plotId)
            }
        }
        root.put("entries", entries)

        val alerts = root.optJSONArray("alerts") ?: JSONArray()
        for (index in 0 until alerts.length()) {
            alerts.optJSONObject(index)?.let { alert ->
                if (alert.optString("plotId").isBlank() && alert.optString("source") == "manual") {
                    alert.put("plotId", plotId)
                }
            }
        }
        root.put("alerts", alerts)

        val advice = root.optJSONObject("cropAdvice") ?: JSONObject()
        advice.keys().asSequence().toList().forEach { cropId ->
            if (!cropId.contains("|")) {
                val value = advice.opt(cropId)
                advice.put("$plotId|$cropId", value)
                advice.remove(cropId)
            }
        }
        root.put("cropAdvice", advice)

        val forecast = root.optJSONObject("marketForecast") ?: JSONObject()
        if (forecast.has("text")) root.put("marketForecast", JSONObject().put(plotId, forecast))
    }

    internal fun scopeAlertForPlot(alert: OutbreakAlert, plotId: String): OutbreakAlert {
        require(plotId.isNotBlank()) { "An alert must belong to an existing farm plot." }
        return when (alert.source) {
            "manual" -> {
                require(alert.plotId.isBlank() || alert.plotId == plotId) {
                    "A manual report cannot be moved between farm plots."
                }
                alert.copy(plotId = plotId)
            }
            "official" -> {
                require(alert.plotId == plotId && alert.sources.isNotEmpty() &&
                    alert.sources.all(::isTrustedOfficialReport)
                ) { "An official alert requires verified source reports for the active plot." }
                alert
            }
            else -> throw IllegalArgumentException("Unverified AI output cannot be saved as an alert.")
        }
    }

    private fun isTrustedOfficialReport(report: OfficialSourceReport): Boolean {
        val source = OfficialSourceRegistry.sourcesForFeed(report.sourceId, report.sourceName) ?: return false
        return report.status == KnowledgeVerification.OFFICIAL_VERIFIED &&
            report.verifiedAt > 0L &&
            OfficialSourceRegistry.isAllowedHttpsUrl(report.url, source.allowedHost)
    }

    internal fun importedAlertForReview(alert: OutbreakAlert): OutbreakAlert =
        if (alert.source == "official") alert.copy(
            source = "manual",
            sources = alert.sources.map {
                it.copy(verifiedAt = 0L, status = KnowledgeVerification.PENDING_REVIEW)
            }
        ) else alert

    fun deleteAlert(ctx: Context, id: String) {
        updateRoot(ctx) { root ->
            val arr = root.optJSONArray("alerts") ?: return@updateRoot
            val out = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") != id) out.put(o)
            }
            root.put("alerts", out)
        }
    }

    fun alertsForCrop(ctx: Context, cropId: String, cropAr: String, cropEn: String): List<OutbreakAlert> {
        val targets = listOf(normalizeAr(cropId), normalizeAr(cropAr), normalizeAr(cropEn))
            .filter { it.isNotBlank() }
        return getAlerts(ctx).filter { a ->
            if (a.plotId != PlotStore.activePlotId(ctx)) return@filter false
            val ac = normalizeAr(a.crop)
            ac.isBlank() || ac == "عام" || ac == "الكل" || ac == "all" ||
                targets.any { t -> ac.contains(t) || t.contains(ac) }
        }
    }

    fun saveCropAdvice(ctx: Context, cropId: String, text: String) {
        val plotId = PlotStore.activePlotId(ctx)
        val scopedCropId = if (plotId == null || plotId == "legacy_farm") cropId else "$plotId|$cropId"
        updateRoot(ctx) { root ->
            val map = root.optJSONObject("cropAdvice") ?: JSONObject()
            map.put(scopedCropId, JSONObject().put("text", text.trim()).put("ts", System.currentTimeMillis()))
            root.put("cropAdvice", map)
        }
    }

    fun getCropAdvice(ctx: Context, cropId: String): Pair<String, Long>? {
        val plotId = PlotStore.activePlotId(ctx)
        val scopedCropId = if (plotId == null || plotId == "legacy_farm") cropId else "$plotId|$cropId"
        val obj = loadRoot(ctx).optJSONObject("cropAdvice")?.optJSONObject(scopedCropId) ?: return null
        val t = obj.optString("text", "")
        return if (t.isBlank()) null else t to obj.optLong("ts", 0L)
    }

    fun saveMarketForecast(ctx: Context, targetMonth: Int, text: String) {
        val plotId = PlotStore.activePlotId(ctx) ?: return
        updateRoot(ctx) { root ->
            val oldForecasts = root.optJSONObject("marketForecast") ?: JSONObject()
            val forecasts = if (oldForecasts.has("text")) {
                JSONObject().put("legacy_farm", JSONObject(oldForecasts.toString()))
            } else JSONObject(oldForecasts.toString())
            forecasts.put(
                plotId,
                JSONObject().put("targetMonth", targetMonth).put("text", text.trim())
                    .put("ts", System.currentTimeMillis())
            )
            root.put("marketForecast", forecasts)
        }
    }

    fun getMarketForecast(ctx: Context): Triple<Int, String, Long>? {
        val plotId = PlotStore.activePlotId(ctx) ?: return null
        val forecasts = loadRoot(ctx).optJSONObject("marketForecast") ?: return null
        val obj = forecasts.optJSONObject(plotId)
            ?: if (plotId == "legacy_farm" && forecasts.has("text")) forecasts else return null
        val t = obj.optString("text", "")
        return if (t.isBlank()) null else Triple(obj.optInt("targetMonth", 0), t, obj.optLong("ts", 0L))
    }

    @Suppress("UNUSED_PARAMETER")
    fun recordAiDiagnosis(
        ctx: Context,
        modeLabel: String,
        userNote: String,
        aiRawText: String,
        provider: String,
        visualSymptoms: String = ""
    ): String {
        return aiRawText.lines()
            .filterNot { line ->
                listOf("CROP:", "DISEASE:", "TREATMENT:", "ACTIVE:")
                    .any { line.trim().startsWith(it, ignoreCase = true) }
            }
            .joinToString("\n")
            .trim()
            .ifBlank { aiRawText.trim() }
    }

    fun recordAiConsultation(ctx: Context, crop: String, description: String, aiText: String, provider: String) {
        val fields = aiText.lines().mapNotNull { line ->
            val separator = line.indexOf(':')
            if (separator <= 0) null
            else line.substring(0, separator).trim().uppercase(Locale.ENGLISH) to line.substring(separator + 1).trim()
        }.toMap()
        addEntry(
            ctx,
            BrainEntry(
                id = UUID.randomUUID().toString(),
                crop = crop.trim().ifBlank { fields["CROP"].orEmpty() }.ifBlank { "محصول غير محدد" },
                disease = fields["DISEASE"].orEmpty().ifBlank { "استشارة زراعية" },
                symptoms = description.trim().ifBlank { fields["SYMPTOMS"].orEmpty() },
                treatment = fields["TREATMENT"].orEmpty().ifBlank { aiText.trim() },
                activeIngredient = "",
                source = "ai",
                provider = provider,
                ts = System.currentTimeMillis(),
                visualSymptoms = fields["VISUAL_SYMPTOMS"].orEmpty(),
                plotId = PlotStore.activePlotId(ctx).orEmpty()
            )
        )
    }

    fun findOfflineAdvice(ctx: Context, crop: String, query: String, ar: Boolean): String? {
        findLearnedMatch(ctx, crop, query)?.let { entry ->
            val title = if (ar) "أقرب خبرة محفوظة" else "Closest learned case"
            return buildString {
                append("$title (${formatTime(entry.ts)}): ${entry.crop} — ${entry.disease}")
                if (entry.symptoms.isNotBlank()) append("\n${if (ar) "الأعراض" else "Symptoms"}: ${entry.symptoms}")
                if (entry.visualSymptoms.isNotBlank()) append("\n${if (ar) "الأعراض المرئية" else "Visible symptoms"}: ${entry.visualSymptoms}")
                append(if (ar) "\nالحالة السابقة للمقارنة فقط؛ لا تستخدم علاجاً منها." else "\nFor comparison only; do not reuse its treatment.")
            }
        }
        return findDiseaseMatch(ctx, crop, query, ar)
    }

    fun findOfflineCameraAdvice(ctx: Context, crop: String, query: String, ar: Boolean): String? {
        findLearnedMatch(ctx, crop, query)?.let { entry ->
            return buildString {
                append(if (ar) "أقرب حالة محفوظة (للمقارنة فقط)" else "Closest learned case (comparison only)")
                append(": ${entry.crop} — ${entry.disease}")
                if (entry.symptoms.isNotBlank()) append("\n${if (ar) "الأعراض المسجلة" else "Recorded symptoms"}: ${entry.symptoms}")
                if (entry.visualSymptoms.isNotBlank()) append("\n${if (ar) "الأعراض المرئية" else "Visible symptoms"}: ${entry.visualSymptoms}")
                append(
                    if (ar) "\nلا تستخدم علاج الحالة المحفوظة؛ أكّد التشخيص ميدانياً."
                    else "\nDo not reuse the saved case's treatment; confirm the diagnosis locally."
                )
            }
        }
        return findDiseaseMatch(ctx, crop, query, ar)
    }

    private fun findLearnedMatch(ctx: Context, crop: String, query: String): BrainEntry? {
        val cropNames = cropNames(crop)
        val queryTokens = normalizeAr(query).split(" ").filter { it.length >= 2 }.toSet()
        return getEntries(ctx).filter { it.source == "manual" || it.source == "official" }.mapNotNull { entry ->
            val entryCrop = normalizeAr(entry.crop)
            val cropScore = cropNames.count { name ->
                val normalized = normalizeAr(name)
                normalized.isNotBlank() &&
                    (entryCrop == normalized || entryCrop.contains(normalized) || normalized.contains(entryCrop))
            }
            if (cropNames.isNotEmpty() && cropScore == 0) return@mapNotNull null

            val searchable = normalizeAr(
                "${entry.crop} ${entry.disease} ${entry.symptoms} ${entry.visualSymptoms} ${entry.treatment} ${entry.activeIngredient}"
            )
            val symptomScore = queryTokens.count { searchable.contains(it) }
            (cropScore * 8 + symptomScore * 3).takeIf { it > 0 }?.let { it to entry }
        }.maxWithOrNull(
            compareBy<Pair<Int, BrainEntry>> { it.first }.thenBy { it.second.ts }
        )?.second
    }

    private fun findDiseaseMatch(ctx: Context, crop: String, query: String, ar: Boolean): String? {
        val records = ctx.assets.open("diseases_db.json").bufferedReader().use { JSONArray(it.readText()) }
        val cropNames = cropNames(crop)
        val queryTokens = normalizeAr(query).split(" ").filter { it.length >= 2 }.toSet()
        val best = (0 until records.length()).mapNotNull { index ->
            val record = records.optJSONObject(index) ?: return@mapNotNull null
            val aliases = mutableListOf(record.optString("crop"), record.optString("cropEn"))
            record.optJSONArray("aliases")?.let { values ->
                for (i in 0 until values.length()) aliases.add(values.optString(i))
            }
            val normalizedAliases = aliases.map(::normalizeAr).filter { it.isNotBlank() }
            val cropScore = cropNames.count { target ->
                val normalized = normalizeAr(target)
                normalized.isNotBlank() && normalizedAliases.any { alias ->
                    alias == normalized || alias.contains(normalized) || normalized.contains(alias)
                }
            }
            if (cropNames.isNotEmpty() && cropScore == 0) return@mapNotNull null

            val keywords = record.optJSONArray("keywords").toTextList().joinToString(" ")
            val symptoms = "${record.optString("symptoms")} ${record.optString("symptomsEn")}"
            val disease = "${record.optString("disease")} ${record.optString("diseaseEn")}"
            val corpus = normalizeAr("${aliases.joinToString(" ")} $keywords $symptoms $disease")
            val symptomScore = queryTokens.count { corpus.contains(it) }
            val score = cropScore * 8 + symptomScore * 3
            if (score == 0) null else score to record
        }.maxByOrNull { it.first }?.second ?: return null

        val cropLabel = best.optString(if (ar) "crop" else "cropEn")
        val disease = best.optString(if (ar) "disease" else "diseaseEn")
        val symptoms = best.optString(if (ar) "symptoms" else "symptomsEn")
        val treatment = best.optString(if (ar) "treatment" else "treatmentEn")
        val notes = best.optString(if (ar) "sprayingNotes" else "sprayingNotesEn")
        return buildString {
            append("${if (ar) "أقرب نتيجة من المكتبة الأوفلاين" else "Closest offline library match"}: $cropLabel — $disease")
            if (symptoms.isNotBlank()) append("\n${if (ar) "الأعراض" else "Symptoms"}: $symptoms")
            if (treatment.isNotBlank()) append("\n${if (ar) "التعامل المقترح" else "Suggested management"}: $treatment")
            if (notes.isNotBlank()) append("\n${if (ar) "ملاحظات الرش" else "Spraying notes"}: $notes")
            append("\n${if (ar) "معلومة استرشادية؛ أكّد التشخيص واتبع ملصق المنتج مع مهندس زراعي." else "Starter guidance only; confirm diagnosis and product labels with a local agronomist."}")
        }
    }

    private fun JSONArray?.toTextList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }
    }

    private fun cropNames(raw: String): List<String> {
        val normalized = normalizeAr(raw)
        if (normalized.isBlank()) return emptyList()
        val aliases = mapOf(
            "orange" to listOf("برتقال", "موالح", "citrus"),
            "mandarin" to listOf("يوسفي", "موالح", "citrus"),
            "mango" to listOf("مانجو"),
            "banana" to listOf("موز"),
            "tomato" to listOf("طماطم", "بندورة"),
            "potato" to listOf("بطاطس"),
            "cucumber" to listOf("خيار"),
            "wheat" to listOf("قمح"),
            "grape" to listOf("عنب"),
            "date palm" to listOf("نخيل", "بلح"),
            "olive" to listOf("زيتون"),
            "guava" to listOf("جوافة"),
            "pomegranate" to listOf("رمان"),
            "onion" to listOf("بصل"),
            "cotton" to listOf("قطن"),
            "rice" to listOf("ارز")
        )
        val matching = aliases.entries.firstOrNull { (key, values) ->
            normalized == normalizeAr(key) || values.any { normalized == normalizeAr(it) }
        }?.value.orEmpty()
        return (listOf(raw) + matching).distinct()
    }

    fun parseAndSaveOutbreaksFromAi(ctx: Context, aiText: String, month: Int): Int {
        return 0
    }

    fun searchLocal(ctx: Context, query: String, limit: Int = 5): List<BrainEntry> {
        val entries = getEntries(ctx).filter { it.source == "manual" || it.source == "official" }
        val normQ = normalizeAr(query)
        if (normQ.isBlank()) return entries.take(limit)
        val tokens = normQ.split(" ").filter { it.length >= 2 }
        if (tokens.isEmpty()) return entries.take(limit)

        return entries.mapNotNull { e ->
            val cropN = normalizeAr(e.crop)
            val disN = normalizeAr(e.disease)
            val symN = normalizeAr(e.symptoms)
            val visualN = normalizeAr(e.visualSymptoms)
            val trtN = normalizeAr(e.treatment)
            val actN = normalizeAr(e.activeIngredient)

            var score = 0
            if (cropN.contains(normQ) || disN.contains(normQ)) score += 10
            tokens.forEach { tok ->
                if (cropN.contains(tok)) score += 4
                if (disN.contains(tok)) score += 4
                if (symN.contains(tok)) score += 2
                if (visualN.contains(tok)) score += 2
                if (trtN.contains(tok)) score += 1
                if (actN.contains(tok)) score += 2
            }
            if (score > 0) score to e else null
        }.sortedWith(
            compareByDescending<Pair<Int, BrainEntry>> { it.first }
                .thenByDescending { it.second.ts }
        ).take(limit).map { it.second }
    }

    private fun mergeEntryLists(existing: List<BrainEntry>, incoming: List<BrainEntry>): List<BrainEntry> {
        val map = LinkedHashMap<String, BrainEntry>()
        (existing + incoming).forEach { e ->
            val key = "${e.plotId}|${normalizeAr(e.crop)}|${normalizeAr(e.disease)}|${normalizeAr(e.treatment).take(40)}"
                .ifBlank { e.id }
            val prev = map[key]
            if (prev == null || e.ts >= prev.ts) map[key] = e
        }
        return map.values.sortedByDescending { it.ts }.take(MAX_ENTRIES)
    }

    private fun mergeAlertLists(existing: List<OutbreakAlert>, incoming: List<OutbreakAlert>): List<OutbreakAlert> {
        val map = LinkedHashMap<String, OutbreakAlert>()
        (existing + incoming).forEach { a ->
            val key = "${a.plotId}|${normalizeAr(a.crop)}|${normalizeAr(a.title)}|${a.month}"
            val prev = map[key]
            if (prev == null || a.ts >= prev.ts) map[key] = a
        }
        return map.values.sortedByDescending { it.ts }.take(MAX_ALERTS)
    }

    fun mergeFromJson(ctx: Context, rawJson: String): Result<Pair<Int, Int>> {
        return try {
            val inc = JSONObject(rawJson)
            var entryCount = 0
            var alertCount = 0
            updateRoot(ctx) { root ->
                val oldEntries = (0 until (root.optJSONArray("entries")?.length() ?: 0))
                    .mapNotNull { root.optJSONArray("entries")?.optJSONObject(it)?.let(::entryFromJson) }
                val newEntries = (0 until (inc.optJSONArray("entries")?.length() ?: 0))
                    .mapNotNull { inc.optJSONArray("entries")?.optJSONObject(it)?.let(::entryFromJson) }
                val mergedEntries = mergeEntryLists(oldEntries, newEntries)
                root.put("entries", JSONArray().apply { mergedEntries.forEach { put(entryToJson(it)) } })
                entryCount = mergedEntries.size

                val oldAlerts = (0 until (root.optJSONArray("alerts")?.length() ?: 0))
                    .mapNotNull { root.optJSONArray("alerts")?.optJSONObject(it)?.let(::alertFromJson) }
                val newAlerts = (0 until (inc.optJSONArray("alerts")?.length() ?: 0))
                    .mapNotNull { inc.optJSONArray("alerts")?.optJSONObject(it)?.let(::alertFromJson) }
                    .map(::importedAlertForReview)
                val mergedAlerts = mergeAlertLists(oldAlerts, newAlerts)
                root.put("alerts", JSONArray().apply { mergedAlerts.forEach { put(alertToJson(it)) } })
                alertCount = mergedAlerts.size

                val oldAdv = root.optJSONObject("cropAdvice") ?: JSONObject()
                val incAdv = inc.optJSONObject("cropAdvice")
                if (incAdv != null) {
                    val keys = incAdv.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val incItem = incAdv.optJSONObject(k) ?: continue
                        val oldItem = oldAdv.optJSONObject(k)
                        if (oldItem == null || incItem.optLong("ts", 0L) > oldItem.optLong("ts", 0L)) {
                            oldAdv.put(k, incItem)
                        }
                    }
                }
                root.put("cropAdvice", oldAdv)

                val oldMkt = root.optJSONObject("marketForecast") ?: JSONObject()
                val incMkt = inc.optJSONObject("marketForecast")
                if (incMkt != null && incMkt.optLong("ts", 0L) > oldMkt.optLong("ts", 0L)) {
                    root.put("marketForecast", incMkt)
                }
            }
            Result.success(entryCount to alertCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun writeToUri(ctx: Context, uri: Uri): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val content = exportJson(ctx).toByteArray(Charsets.UTF_8)
            val stream = ctx.contentResolver.openOutputStream(uri, "wt")
                ?: ctx.contentResolver.openOutputStream(uri, "w")
                ?: return@withContext false to "تعذّر فتح ملف Drive للكتابة"
            stream.use { it.write(content) }
            ctx.prefs().edit().putLong(PREF_LAST_DRIVE_SYNC, System.currentTimeMillis()).apply()
            true to "تم حفظ العقل على Drive بنجاح"
        } catch (e: SecurityException) {
            false to "انتهت صلاحية الوصول للملف، اختاره تاني من Drive"
        } catch (e: Exception) {
            false to (e.message ?: "خطأ في الحفظ على Drive")
        }
    }

    suspend fun readAndMergeFromUri(ctx: Context, uri: Uri): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@withContext false to "تعذّر قراءة الملف"
            val res = mergeFromJson(ctx, raw)
            res.fold(
                onSuccess = { (eCount, aCount) ->
                    ctx.prefs().edit().putLong(PREF_LAST_DRIVE_SYNC, System.currentTimeMillis()).apply()
                    true to "تم الدمج: $eCount خبرة و $aCount تنبيه"
                },
                onFailure = { err -> false to "ملف غير صالح: ${err.message}" }
            )
        } catch (e: Exception) {
            false to (e.message ?: "خطأ في قراءة الملف")
        }
    }

    suspend fun tryAutoSyncDrive(ctx: Context) {
        scheduleDirectDriveSync(ctx)
        val uriStr = getDriveUri(ctx)
        if (uriStr.isBlank()) return
        val (ok, message) = writeToUri(ctx, Uri.parse(uriStr))
        val editor = ctx.prefs().edit()
        if (ok) editor.remove("brain_drive_last_error")
        else editor.putString("brain_drive_last_error", message)
        editor.apply()
    }

    suspend fun persistDrivePermission(ctx: Context, uri: Uri): Pair<Boolean, String> = withContext(Dispatchers.Main) {
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) {
            val message = if (ctx.lang() == "ar") {
                "تعذر حفظ إذن Drive للفتح التلقائي: ${e.localizedMessage ?: e.javaClass.simpleName}"
            } else {
                "Could not persist Drive access: ${e.localizedMessage ?: e.javaClass.simpleName}"
            }
            return@withContext false to message
        }
        saveDriveUri(ctx, uri.toString())
        true to if (ctx.lang() == "ar") "تم حفظ إذن الوصول لملف Drive." else "Drive file access was saved."
    }

    suspend fun syncWithServer(ctx: Context): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val urlStr = getSyncUrl(ctx)
        if (urlStr.isBlank() || !urlStr.startsWith("https://")) {
            return@withContext false to "أضف رابط سيرفر آمن يبدأ بـ https://"
        }
        val token = getSyncToken(ctx)
        val headers = mutableMapOf("Accept" to "application/json")
        if (token.isNotBlank()) headers["Authorization"] = "Bearer $token"

        var pulled = false
        try {
            val getConn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = getConn.responseCode
                if (code in 200..299) {
                    val body = getConn.inputStream?.bufferedReader()?.use { it.readText() } ?: ""
                    if (body.trim().startsWith("{")) {
                        mergeFromJson(ctx, body)
                        pulled = true
                    }
                }
            } finally {
                getConn.disconnect()
            }
        } catch (_: Exception) { }

        val payload = exportJson(ctx).toByteArray(Charsets.UTF_8)
        val postConn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return@withContext try {
            postConn.outputStream.use { it.write(payload) }
            val code = postConn.responseCode
            if (code in 200..299) {
                ctx.prefs().edit().putLong(PREF_LAST_SERVER_SYNC, System.currentTimeMillis()).apply()
                val st = getStats(ctx)
                true to "تمت المزامنة (${if (pulled) "سحب + دمج + رفع" else "رفع"}): ${st.entriesCount} خبرة • ${st.alertsCount} تنبيه"
            } else {
                false to "السيرفر رد بكود HTTP $code"
            }
        } catch (e: Exception) {
            false to (e.message ?: "تعذّر الاتصال بالسيرفر")
        } finally {
            postConn.disconnect()
        }
    }
}
