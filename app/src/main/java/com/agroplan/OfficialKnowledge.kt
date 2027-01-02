package com.agroplan

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

enum class KnowledgeVerification { PENDING_REVIEW, OFFICIAL_VERIFIED, REJECTED }

data class OfficialSource(
    val id: String,
    val name: String,
    val url: String,
    val allowedHost: String,
    val feedUrl: String = "",
    val enabled: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val lastCheckStatus: String = ""
)

data class OfficialSourceReport(
    val sourceId: String,
    val sourceName: String,
    val url: String,
    val publicationDate: String,
    val summary: String,
    val verifiedAt: Long,
    val status: KnowledgeVerification
)

data class FarmUpdate(
    val id: String,
    val plotId: String,
    val cropId: String,
    val cropName: String,
    val kind: String,
    val month: Int,
    val entryKey: String,
    val currentValue: String,
    val proposedValue: String,
    val reason: String,
    val sources: List<OfficialSourceReport>,
    val createdAt: Long,
    val status: String = "pending",
    val read: Boolean = false,
    val appliedPlan: String = ""
)

data class FarmLearningEvent(
    val id: String,
    val cropId: String,
    val topic: String,
    val outcome: String,
    val weather: String,
    val verifiedTreatment: String,
    val sourceStatus: KnowledgeVerification,
    val createdAt: Long
)

object OfficialSourceRegistry {
    private const val PREF_KEY = "official_source_registry_v1"

    private val defaults = listOf(
        OfficialSource("moa", "Egyptian Ministry of Agriculture", "https://moa.gov.eg/", "moa.gov.eg"),
        OfficialSource("arc", "Agricultural Research Center", "https://www.arc.sci.eg/", "arc.sci.eg"),
        OfficialSource("apc", "Agricultural Pesticides Committee", "https://www1.apc.gov.eg/en/", "apc.gov.eg"),
        OfficialSource("eppo", "EPPO Global Database", "https://gd.eppo.int/", "gd.eppo.int"),
        OfficialSource("fao", "Food and Agriculture Organization", "https://www.fao.org/", "fao.org")
    )

    fun sources(context: Context): List<OfficialSource> {
        val saved = context.prefs().getString(PREF_KEY, null) ?: return defaults
        val rows = try {
            JSONArray(saved)
        } catch (e: Exception) {
            throw IllegalStateException("Could not read the official source registry; stored data was left unchanged.", e)
        }
        val savedById = (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.let { it.optString("id") to it }
        }.toMap()
        return defaults.map { base ->
            val row = savedById[base.id] ?: return@map base
            base.copy(
                url = row.optString("url", base.url),
                feedUrl = row.optString("feedUrl", ""),
                enabled = row.optBoolean("enabled", false),
                lastCheckedAt = row.optLong("lastCheckedAt", 0L),
                lastCheckStatus = row.optString("lastCheckStatus", "")
            )
        }
    }

    fun isAllowedHttpsUrl(raw: String, allowedHost: String? = null): Boolean {
        val uri = try {
            URI(raw.trim())
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        if (uri.scheme?.equals("https", ignoreCase = true) != true ||
            uri.userInfo != null || uri.port !in listOf(-1, 443)
        ) return false
        val hosts = if (allowedHost == null) defaults.map { it.allowedHost } else listOf(allowedHost)
        return hosts.any { trusted ->
            host == trusted || host.endsWith(".$trusted")
        }
    }

    fun sourceForUrl(context: Context, raw: String): OfficialSource? =
        sources(context).firstOrNull { source ->
            isAllowedHttpsUrl(raw, source.allowedHost)
        }

    fun sourcesForFeed(sourceId: String, sourceName: String): OfficialSource? {
        val builtIn = defaults.firstOrNull { it.id == sourceId } ?: return null
        return builtIn.takeIf { it.name == sourceName }
    }

    fun setSource(context: Context, sourceId: String, url: String, feedUrl: String, enabled: Boolean) {
        val source = defaults.firstOrNull { it.id == sourceId }
            ?: throw IllegalArgumentException("Unknown official source.")
        require(isAllowedHttpsUrl(url, source.allowedHost)) { "Source URL must use HTTPS on its registered official host." }
        require(feedUrl.isBlank() || isAllowedHttpsUrl(feedUrl, source.allowedHost)) {
            "Feed URL must use HTTPS on the same registered official host."
        }
        val current = sources(context).associateBy { it.id }
        val changed = source.copy(
            url = url.trim(),
            feedUrl = feedUrl.trim(),
            enabled = enabled,
            lastCheckedAt = current[sourceId]?.lastCheckedAt ?: 0L,
            lastCheckStatus = current[sourceId]?.lastCheckStatus.orEmpty()
        )
        val array = JSONArray()
        defaults.forEach { item ->
            val value = if (item.id == sourceId) changed else current[item.id] ?: item
            array.put(sourceJson(value))
        }
        context.prefs().edit().putString(PREF_KEY, array.toString()).apply()
    }

    fun verifyReport(context: Context, sourceId: String, url: String, publicationDate: String, summary: String): OfficialSourceReport {
        val source = sources(context).firstOrNull { it.id == sourceId }
            ?: throw IllegalArgumentException("Unknown official source.")
        require(isAllowedHttpsUrl(url, source.allowedHost)) { "The source URL is not on the registered official HTTPS host." }
        require(publicationDate.isNotBlank() && summary.isNotBlank()) { "Publication date and source summary are required." }
        val verifiedAt = checkOfficialUrl(url, source.allowedHost)
        return OfficialSourceReport(
            sourceId = source.id,
            sourceName = source.name,
            url = url.trim(),
            publicationDate = publicationDate.trim(),
            summary = summary.trim().take(1200),
            verifiedAt = verifiedAt,
            status = KnowledgeVerification.OFFICIAL_VERIFIED
        )
    }

    fun checkOfficialUrl(raw: String, allowedHost: String): Long {
        require(isAllowedHttpsUrl(raw, allowedHost)) { "Untrusted source URL." }
        listOf("HEAD", "GET").forEach { method ->
            val connection = (URL(raw).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = false
            }
            try {
                val code = connection.responseCode
                val finalHost = connection.url.host
                if (code in 200..299 && isAllowedHttpsUrl("https://$finalHost/", allowedHost)) {
                    return System.currentTimeMillis()
                }
                if (code != HttpURLConnection.HTTP_BAD_METHOD && code != HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                    throw IllegalStateException("Official source could not be verified (HTTP $code).")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Official source does not support a verification request.")
    }

    fun saveCheck(context: Context, sourceId: String, status: String) {
        val source = sources(context).firstOrNull { it.id == sourceId } ?: return
        setSource(context, sourceId, source.url, source.feedUrl, source.enabled)
        val rows = JSONArray(context.prefs().getString(PREF_KEY, "[]") ?: "[]")
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (row.optString("id") == sourceId) {
                row.put("lastCheckedAt", System.currentTimeMillis())
                    .put("lastCheckStatus", status.take(240))
            }
        }
        context.prefs().edit().putString(PREF_KEY, rows.toString()).apply()
    }

    private fun sourceJson(source: OfficialSource): JSONObject = JSONObject()
        .put("id", source.id)
        .put("url", source.url)
        .put("feedUrl", source.feedUrl)
        .put("enabled", source.enabled)
        .put("lastCheckedAt", source.lastCheckedAt)
        .put("lastCheckStatus", source.lastCheckStatus)
}

object OfficialUpdateParser {
    fun decodeFeed(raw: String, plotId: String, activeCropIds: Set<String>, source: OfficialSource): List<FarmUpdate> {
        require(OfficialSourceRegistry.isAllowedHttpsUrl(source.feedUrl, source.allowedHost)) {
            "Feed URL is not on its registered official HTTPS host."
        }
        val root = JSONObject(raw)
        val rows = root.optJSONArray("updates") ?: JSONArray()
        val now = System.currentTimeMillis()
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val cropId = row.optString("cropId").trim()
            val kind = row.optString("kind").trim().lowercase()
            val refs = parseReports(row.optJSONArray("sources"))
            if (cropId !in activeCropIds ||
                kind !in setOf("treatment", "withdrawal", "outbreak", "guidance") ||
                refs.isEmpty()
            ) return@mapNotNull null
            val value = row.optString("proposedValue").trim()
            val entryKey = row.optString("entryKey").trim()
            if (kind in setOf("treatment", "withdrawal") && entryKey.isBlank()) return@mapNotNull null
            if (kind == "treatment" && value.isBlank()) return@mapNotNull null
            FarmUpdate(
                id = row.optString("id").ifBlank { UUID.randomUUID().toString() },
                plotId = plotId,
                cropId = cropId,
                cropName = row.optString("cropName").trim().take(80),
                kind = kind,
                month = row.optInt("month", 0).takeIf { it in 1..12 } ?: 0,
                entryKey = entryKey.take(120),
                currentValue = row.optString("currentValue").trim().take(300),
                proposedValue = value.take(300),
                reason = row.optString("reason").trim().take(500),
                sources = refs,
                createdAt = now
            )
        }
    }

    private fun parseReports(rows: JSONArray?): List<OfficialSourceReport> {
        if (rows == null) return emptyList()
        val output = mutableListOf<OfficialSourceReport>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val id = row.optString("sourceId")
            val name = row.optString("sourceName").trim()
            val url = row.optString("url").trim()
            val summary = row.optString("summary").trim()
            val publicationDate = row.optString("publicationDate").trim()
            val source = OfficialSourceRegistry.sourcesForFeed(id, name)
                ?: continue
            if (summary.isBlank() || publicationDate.isBlank() ||
                !OfficialSourceRegistry.isAllowedHttpsUrl(url, source.allowedHost)
            ) continue
            output += OfficialSourceReport(
                sourceId = source.id,
                sourceName = source.name,
                url = url,
                publicationDate = publicationDate,
                summary = summary.take(1200),
                verifiedAt = 0L,
                status = KnowledgeVerification.PENDING_REVIEW
            )
        }
        return output
    }
}

object FarmUpdateStore {
    private const val UPDATES_KEY = "official_updates_v1"
    private const val BACKUPS_KEY = "official_update_backups_v1"

    fun all(context: Context): List<FarmUpdate> = read(context)

    fun pendingForCrop(context: Context, cropId: String): List<FarmUpdate> =
        read(context).filter { it.cropId == cropId && it.status == "pending" }

    fun unreadCount(context: Context): Int = read(context).count { it.status == "pending" && !it.read }

    fun queue(context: Context, update: FarmUpdate): Boolean {
        val plotId = PlotStore.activePlotId(context)
            ?: throw IllegalStateException("An update must be tied to an existing farm plot.")
        require(update.plotId == plotId) { "Update belongs to another farm plot." }
        require(update.sources.isNotEmpty() && update.sources.all {
            it.status == KnowledgeVerification.OFFICIAL_VERIFIED &&
                it.verifiedAt > 0L &&
                OfficialSourceRegistry.sourceForUrl(context, it.url)?.id == it.sourceId
        }) { "An update requires a verified report from a registered official source." }
        val current = read(context).toMutableList()
        if (current.any { it.id == update.id }) return false
        write(context, current + update.copy(read = false, status = "pending"))
        return true
    }

    fun markRead(context: Context, updateId: String): Boolean = mutate(context, updateId) {
        it.copy(read = true)
    }

    fun decide(context: Context, updateId: String, status: String): Boolean {
        require(status in setOf("dismissed", "applied", "rolled_back"))
        return mutate(context, updateId) { it.copy(status = status, read = true) }
    }

    fun recordApplied(context: Context, updateId: String, previousPlan: JSONArray, appliedPlan: JSONArray): Boolean {
        val update = read(context).firstOrNull { it.id == updateId && it.status == "pending" } ?: return false
        require(update.sources.isNotEmpty() && update.sources.all { it.status == KnowledgeVerification.OFFICIAL_VERIFIED })
        val backups = JSONObject(context.prefs().getString(BACKUPS_KEY, "{}") ?: "{}")
        backups.put(
            updateId,
            JSONObject()
                .put("plotId", update.plotId)
                .put("cropId", update.cropId)
                .put("before", previousPlan.toString())
                .put("after", appliedPlan.toString())
                .put("createdAt", System.currentTimeMillis())
        )
        context.prefs().edit().putString(BACKUPS_KEY, backups.toString()).apply()
        return mutate(context, updateId) { it.copy(status = "applied", read = true, appliedPlan = appliedPlan.toString()) }
    }

    fun rollbackPlan(context: Context, updateId: String, currentPlan: JSONArray): JSONArray? {
        val update = read(context).firstOrNull { it.id == updateId && it.status == "applied" } ?: return null
        val backups = JSONObject(context.prefs().getString(BACKUPS_KEY, "{}") ?: "{}")
        val backup = backups.optJSONObject(updateId) ?: return null
        if (backup.optString("plotId") != update.plotId ||
            backup.optString("cropId") != update.cropId ||
            backup.optString("after") != currentPlan.toString()
        ) return null
        return JSONArray(backup.getString("before"))
    }

    fun fromFeed(context: Context, update: FarmUpdate): FarmUpdate? {
        val verifiedReports = update.sources.map { report ->
            OfficialSourceRegistry.verifyReport(
                context, report.sourceId, report.url, report.publicationDate, report.summary
            )
        }
        if (verifiedReports.isEmpty()) return null
        val verified = update.copy(sources = verifiedReports)
        return verified.takeIf {
            val added = queue(context, it)
            if (added) sendOfficialUpdateNotification(context, it)
            added
        }
    }

    private fun mutate(context: Context, id: String, transform: (FarmUpdate) -> FarmUpdate): Boolean {
        val updates = read(context)
        val index = updates.indexOfFirst { it.id == id }
        if (index < 0) return false
        val changed = updates.toMutableList()
        changed[index] = transform(changed[index])
        write(context, changed)
        return true
    }

    private fun read(context: Context): List<FarmUpdate> {
        val rows = JSONArray(context.prefs().getString(UPDATES_KEY, "[]") ?: "[]")
        return (0 until rows.length()).mapNotNull { index -> rows.optJSONObject(index)?.let(::updateFromJson) }
    }

    private fun write(context: Context, updates: List<FarmUpdate>) {
        val rows = JSONArray()
        updates.takeLast(300).forEach { rows.put(updateToJson(it)) }
        context.prefs().edit().putString(UPDATES_KEY, rows.toString()).apply()
    }

    private fun updateToJson(item: FarmUpdate): JSONObject = JSONObject()
        .put("id", item.id).put("plotId", item.plotId).put("cropId", item.cropId)
        .put("cropName", item.cropName).put("kind", item.kind).put("month", item.month)
        .put("entryKey", item.entryKey).put("currentValue", item.currentValue)
        .put("proposedValue", item.proposedValue).put("reason", item.reason)
        .put("sources", JSONArray().apply { item.sources.forEach { put(reportJson(it)) } })
        .put("createdAt", item.createdAt).put("status", item.status).put("read", item.read)
        .put("appliedPlan", item.appliedPlan)

    private fun updateFromJson(row: JSONObject): FarmUpdate = FarmUpdate(
        id = row.optString("id"), plotId = row.optString("plotId"), cropId = row.optString("cropId"),
        cropName = row.optString("cropName"), kind = row.optString("kind"),
        month = row.optInt("month"), entryKey = row.optString("entryKey"),
        currentValue = row.optString("currentValue"), proposedValue = row.optString("proposedValue"),
        reason = row.optString("reason"), sources = parseSourceReports(row.optJSONArray("sources")),
        createdAt = row.optLong("createdAt"), status = row.optString("status", "pending"),
        read = row.optBoolean("read"), appliedPlan = row.optString("appliedPlan")
    )

    private fun reportJson(report: OfficialSourceReport): JSONObject = JSONObject()
        .put("sourceId", report.sourceId).put("sourceName", report.sourceName).put("url", report.url)
        .put("publicationDate", report.publicationDate).put("summary", report.summary)
        .put("verifiedAt", report.verifiedAt).put("status", report.status.name)

    private fun parseSourceReports(rows: JSONArray?): List<OfficialSourceReport> {
        if (rows == null) return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.let { row ->
                OfficialSourceReport(
                    row.optString("sourceId"), row.optString("sourceName"), row.optString("url"),
                    row.optString("publicationDate"), row.optString("summary"), row.optLong("verifiedAt"),
                    runCatching { KnowledgeVerification.valueOf(row.optString("status")) }
                        .getOrDefault(KnowledgeVerification.PENDING_REVIEW)
                )
            }
        }
    }
}

object FarmLearningStore {
    private const val PREF_KEY = "farm_learning_v1"

    fun all(context: Context): List<FarmLearningEvent> {
        val rows = JSONArray(context.prefs().getString(PREF_KEY, "[]") ?: "[]")
        return (0 until rows.length()).mapNotNull { index -> rows.optJSONObject(index)?.let(::fromJson) }
    }

    fun record(
        context: Context,
        cropId: String,
        topic: String,
        outcome: String,
        weather: String = "",
        verifiedTreatment: String = "",
        sourceStatus: KnowledgeVerification = KnowledgeVerification.PENDING_REVIEW
    ) {
        require(cropId.isNotBlank() && topic.isNotBlank() && outcome.isNotBlank())
        val event = FarmLearningEvent(
            id = UUID.randomUUID().toString(),
            cropId = cropId.take(80),
            topic = topic.trim().take(240),
            outcome = outcome.trim().take(240),
            weather = weather.trim().take(160),
            verifiedTreatment = verifiedTreatment.takeIf { sourceStatus == KnowledgeVerification.OFFICIAL_VERIFIED }
                ?.trim()?.take(120).orEmpty(),
            sourceStatus = sourceStatus,
            createdAt = System.currentTimeMillis()
        )
        val items = all(context).takeLast(199) + event
        val rows = JSONArray()
        items.forEach { rows.put(toJson(it)) }
        context.prefs().edit().putString(PREF_KEY, rows.toString()).apply()
    }

    fun promptContext(context: Context, cropId: String, limit: Int = 3): String {
        val entries = all(context).asReversed().filter { it.cropId == cropId }.take(limit)
        if (entries.isEmpty()) return ""
        return entries.joinToString("؛ ") { item ->
            buildString {
                append("${item.topic}: ${item.outcome}")
                if (item.weather.isNotBlank()) append(" (الطقس: ${item.weather})")
                if (item.verifiedTreatment.isNotBlank()) append(" (معاملة موثقة: ${item.verifiedTreatment})")
            }
        }.take(700)
    }

    fun plotContext(context: Context, limit: Int = 4): String =
        all(context).asReversed().take(limit).joinToString("؛ ") { item ->
            "${item.cropId}: ${item.topic} — ${item.outcome}".take(160)
        }.take(700)

    fun clear(context: Context) {
        context.prefs().edit().remove(PREF_KEY).apply()
    }

    private fun toJson(item: FarmLearningEvent): JSONObject = JSONObject()
        .put("id", item.id).put("cropId", item.cropId).put("topic", item.topic)
        .put("outcome", item.outcome).put("weather", item.weather)
        .put("verifiedTreatment", item.verifiedTreatment)
        .put("sourceStatus", item.sourceStatus.name).put("createdAt", item.createdAt)

    private fun fromJson(row: JSONObject): FarmLearningEvent = FarmLearningEvent(
        id = row.optString("id"), cropId = row.optString("cropId"), topic = row.optString("topic"),
        outcome = row.optString("outcome"), weather = row.optString("weather"),
        verifiedTreatment = row.optString("verifiedTreatment"),
        sourceStatus = runCatching { KnowledgeVerification.valueOf(row.optString("sourceStatus")) }
            .getOrDefault(KnowledgeVerification.PENDING_REVIEW),
        createdAt = row.optLong("createdAt")
    )
}

data class OfficialRefreshResult(val updatesAdded: Int, val checkedSources: Int)

object OfficialUpdateFetcher {
    suspend fun refresh(context: Context): OfficialRefreshResult = withContext(Dispatchers.IO) {
        val plotId = PlotStore.activePlotId(context)
            ?: return@withContext OfficialRefreshResult(0, 0)
        val rows = JSONArray(context.prefs().getString("custom_crops_v1", "[]") ?: "[]")
        val activeCrops = (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optString("id") }
            .filter(String::isNotBlank).toSet()
        val sources = OfficialSourceRegistry.sources(context).filter { it.enabled && it.feedUrl.isNotBlank() }
        var added = 0
        sources.forEach { source ->
            try {
                require(OfficialSourceRegistry.isAllowedHttpsUrl(source.feedUrl, source.allowedHost)) {
                    "Configured feed URL is not on its registered official HTTPS host."
                }
                val connection = (URL(source.feedUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 10000
                    instanceFollowRedirects = false
                }
                val body = try {
                    if (connection.responseCode !in 200..299 ||
                        !OfficialSourceRegistry.isAllowedHttpsUrl("https://${connection.url.host}/", source.allowedHost)
                    ) throw IllegalStateException("Official feed request was rejected (HTTP ${connection.responseCode}).")
                    val bytes = connection.inputStream.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > 256 * 1024) {
                                throw IllegalStateException("Official feed exceeds the 256 KB limit.")
                            }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    if (bytes.size > 256 * 1024) throw IllegalStateException("Official feed exceeds the 256 KB limit.")
                    bytes.toString(Charsets.UTF_8)
                } finally {
                    connection.disconnect()
                }
                val candidates = OfficialUpdateParser.decodeFeed(body, plotId, activeCrops, source)
                candidates.forEach { candidate ->
                    if (FarmUpdateStore.fromFeed(context, candidate) != null) added++
                }
                OfficialSourceRegistry.saveCheck(context, source.id, "OK")
            } catch (e: Exception) {
                OfficialSourceRegistry.saveCheck(
                    context,
                    source.id,
                    e.localizedMessage ?: e.javaClass.simpleName
                )
                throw IllegalStateException("Could not refresh ${source.name}: ${e.localizedMessage ?: e.javaClass.simpleName}", e)
            }
        }
        OfficialRefreshResult(added, sources.size)
    }
}

data class PlantingWizardState(
    val step: Int = 0,
    val areaFeddan: Double? = null,
    val soilType: String = "",
    val drainage: String = "",
    val salinity: String = "",
    val salinityEc: String = "",
    val salinityTds: String = "",
    val salinityPh: String = "",
    val salinitySeverity: String = "unknown",
    val regionalEstimate: String = "not_requested",
    val salinityResponsibilityConfirmed: Boolean = false,
    val waterSource: String = "",
    val plantingDate: String = "",
    val plantingMonth: Int? = null,
    val varieties: List<String> = emptyList(),
    val varietyAreas: List<Double> = emptyList(),
    val customVarietyNotes: Map<String, String> = emptyMap(),
    val suitabilityOverrideConfirmed: Boolean = false,
    val progress: Set<Int> = emptySet()
)

object PlantingWizardLogic {
    const val STEP_COUNT = 7

    fun canAdvance(state: PlantingWizardState, cropId: String = ""): Boolean = when (state.step) {
        0 -> state.areaFeddan != null && state.areaFeddan > 0
        1 -> state.soilType.isNotBlank()
        2 -> state.drainage.isNotBlank()
        3 -> state.salinity.isNotBlank() &&
            (!PlantingGuidanceLogic.requiresLabTest(cropId) ||
                PlantingGuidanceLogic.hasLabResult(state) ||
                state.salinityResponsibilityConfirmed)
        4 -> state.waterSource.isNotBlank()
        5 -> state.plantingMonth?.let { it in 1..12 } == true && state.varieties.isNotEmpty() &&
            state.varietyAreas.size == state.varieties.size &&
            state.varietyAreas.all { it.isFinite() && it > 0.0 } &&
            state.areaFeddan != null &&
            kotlin.math.abs(state.varietyAreas.sum() - state.areaFeddan) <= 0.01
        6 -> PlantingGuidanceLogic.evaluate(cropId, state).status == SuitabilityStatus.SUITABLE ||
            state.suitabilityOverrideConfirmed
        else -> false
    }

    fun allocateArea(totalArea: Double, varietyCount: Int): List<Double> {
        require(totalArea.isFinite() && totalArea > 0)
        require(varietyCount in 1..20)
        val share = totalArea / varietyCount
        return List(varietyCount) { index ->
            if (index == varietyCount - 1) totalArea - share * index else share
        }
    }

    fun adjustAreaShare(totalArea: Double, currentAreas: List<Double>, index: Int, share: Float): List<Double> {
        require(totalArea.isFinite() && totalArea > 0)
        require(currentAreas.isNotEmpty() && index in currentAreas.indices)
        if (currentAreas.size == 1) return listOf(totalArea)
        val minimumShare = 0.01
        val maximumShare = 1.0 - minimumShare * (currentAreas.size - 1)
        val targetShare = share.toDouble().coerceIn(minimumShare, maximumShare)
        val remainder = (1.0 - targetShare).coerceAtLeast(0.0)
        val otherIndices = currentAreas.indices.filter { it != index }
        val oldOtherTotal = otherIndices.sumOf { currentAreas[it].coerceAtLeast(0.0) }
        val output = currentAreas.indices.map { item ->
            when {
                item == index -> totalArea * targetShare
                oldOtherTotal > 0.0 -> totalArea * remainder *
                    currentAreas[item].coerceAtLeast(0.0) / oldOtherTotal
                else -> totalArea * remainder / otherIndices.size
            }
        }.toMutableList()
        output[output.lastIndex] = totalArea - output.dropLast(1).sum()
        return output
    }

    fun addVariety(state: PlantingWizardState, name: String): PlantingWizardState {
        val cleanName = name.trim().take(80)
        if (cleanName.isBlank() || state.varieties.any { it.equals(cleanName, ignoreCase = true) } ||
            state.varieties.size >= 20
        ) return state
        val varieties = state.varieties + cleanName
        val areas = state.areaFeddan?.takeIf { it > 0.0 }
            ?.let { allocateArea(it, varieties.size) }.orEmpty()
        return state.copy(varieties = varieties, varietyAreas = areas)
    }

    fun save(context: Context, cropId: String, state: PlantingWizardState) {
        require(cropId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        val notes = JSONObject().apply {
            state.customVarietyNotes.forEach { (name, note) ->
                put(name.take(80), note.take(1200))
            }
        }
        context.prefs().edit().putString(
            "plant_wizard_$cropId",
            JSONObject()
                .put("step", state.step)
                .put("areaFeddan", state.areaFeddan ?: JSONObject.NULL)
                .put("soilType", state.soilType)
                .put("drainage", state.drainage)
                .put("salinity", state.salinity)
                .put("salinityEc", state.salinityEc)
                .put("salinityTds", state.salinityTds)
                .put("salinityPh", state.salinityPh)
                .put("salinitySeverity", state.salinitySeverity)
                .put("regionalEstimate", state.regionalEstimate)
                .put("salinityResponsibilityConfirmed", state.salinityResponsibilityConfirmed)
                .put("waterSource", state.waterSource)
                .put("plantingDate", state.plantingDate)
                .put("plantingMonth", state.plantingMonth ?: JSONObject.NULL)
                .put("varieties", JSONArray(state.varieties))
                .put("varietyAreas", JSONArray(state.varietyAreas))
                .put("customVarietyNotes", notes)
                .put("suitabilityOverrideConfirmed", state.suitabilityOverrideConfirmed)
                .put("progress", JSONArray(state.progress.sorted()))
                .toString()
        ).apply()
    }

    fun load(context: Context, cropId: String): PlantingWizardState {
        val raw = context.prefs().getString("plant_wizard_$cropId", null) ?: return PlantingWizardState()
        val row = JSONObject(raw)
        val legacyPlantingDate = row.optString("plantingDate")
        val area = row.optDouble("areaFeddan", Double.NaN).takeIf { it.isFinite() }
        val varieties = row.optJSONArray("varieties") ?: JSONArray()
        val areas = row.optJSONArray("varietyAreas") ?: JSONArray()
        val progress = row.optJSONArray("progress") ?: JSONArray()
        val notes = row.optJSONObject("customVarietyNotes") ?: JSONObject()
        val varietyNames = (0 until varieties.length())
            .mapNotNull { varieties.optString(it).takeIf(String::isNotBlank) }
        val savedAreas = (0 until areas.length()).mapNotNull { index ->
            areas.optDouble(index, Double.NaN).takeIf { it.isFinite() }
        }
        return PlantingWizardState(
            step = row.optInt("step").coerceIn(0, STEP_COUNT - 1),
            areaFeddan = area,
            soilType = row.optString("soilType"),
            drainage = row.optString("drainage"),
            salinity = row.optString("salinity"),
            salinityEc = row.optString("salinityEc"),
            salinityTds = row.optString("salinityTds"),
            salinityPh = row.optString("salinityPh"),
            salinitySeverity = row.optString("salinitySeverity", "unknown"),
            regionalEstimate = row.optString("regionalEstimate", "not_requested"),
            salinityResponsibilityConfirmed = row.optBoolean("salinityResponsibilityConfirmed", false),
            waterSource = row.optString("waterSource"),
            plantingDate = legacyPlantingDate,
            plantingMonth = row.optInt("plantingMonth", -1).takeIf { it in 1..12 }
                ?: PlantingMonthCatalog.parseLegacyMonth(legacyPlantingDate),
            varieties = varietyNames,
            varietyAreas = if (varietyNames.isEmpty()) emptyList()
            else if (savedAreas.size == varietyNames.size) savedAreas
            else area?.takeIf { it > 0 }?.let { allocateArea(it, varietyNames.size.coerceIn(1, 20)) }.orEmpty(),
            customVarietyNotes = notes.keys().asSequence().associateWith { notes.optString(it).take(1200) },
            suitabilityOverrideConfirmed = row.optBoolean("suitabilityOverrideConfirmed", false),
            progress = (0 until progress.length()).mapNotNull { progress.optInt(it, -1).takeIf { value -> value >= 0 } }.toSet()
        )
    }
}
