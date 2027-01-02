package com.agroplan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class FarmNotificationItem(
    val id: String,
    val plotId: String,
    val cropId: String,
    val type: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val unread: Boolean,
    val updateId: String = ""
)

object FarmNotificationCenter {
    fun items(context: Context, plotId: String, plotName: String): List<FarmNotificationItem> {
        val scoped = PlotStore.inPlot(context, plotId) ?: return emptyList()
        val notices = mutableListOf<FarmNotificationItem>()
        FarmUpdateStore.all(scoped).forEach { update ->
            notices += FarmNotificationItem(
                id = update.id,
                plotId = update.plotId,
                cropId = update.cropId,
                type = update.kind,
                title = update.cropName.ifBlank { update.cropId },
                body = update.reason.ifBlank { update.proposedValue },
                createdAt = update.createdAt,
                unread = update.status == "pending" && !update.read,
                updateId = update.id
            )
        }
        val followups = JSONObject(scoped.prefs().getString("follow_meta_v1", "{}") ?: "{}")
        val keys = followups.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val item = followups.optJSONObject(id) ?: continue
            if (scoped.prefs().getString("follow_status_$id", "pending") != "pending") continue
            notices += FarmNotificationItem(
                id = id,
                plotId = plotId,
                cropId = item.optString("cropId"),
                type = "follow_up",
                title = item.optString("title").ifBlank { plotName },
                body = item.optString("body"),
                createdAt = item.optLong("createdAt"),
                unread = !item.optBoolean("read"),
                updateId = ""
            )
        }
        val weather = JSONArray(scoped.prefs().getString("weather_notices_v1", "[]") ?: "[]")
        for (index in 0 until weather.length()) {
            val item = weather.optJSONObject(index) ?: continue
            notices += FarmNotificationItem(
                id = item.optString("id"),
                plotId = plotId,
                cropId = "",
                type = "weather",
                title = item.optString("title"),
                body = item.optString("body"),
                createdAt = item.optLong("createdAt"),
                unread = !item.optBoolean("read"),
                updateId = ""
            )
        }
        return notices.sortedByDescending { it.createdAt }
    }

    fun unreadCount(context: Context, plotId: String, plotName: String): Int =
        items(context, plotId, plotName).count { it.unread }

    fun markRead(context: Context, item: FarmNotificationItem): Boolean {
        val scoped = PlotStore.inPlot(context, item.plotId) ?: return false
        if (item.updateId.isNotBlank()) return FarmUpdateStore.markRead(scoped, item.updateId)
        return when (item.type) {
            "follow_up" -> {
                val metadata = JSONObject(scoped.prefs().getString("follow_meta_v1", "{}") ?: "{}")
                val follow = metadata.optJSONObject(item.id) ?: return false
                follow.put("read", true)
                scoped.prefs().edit().putString("follow_meta_v1", metadata.toString()).apply()
                true
            }
            "weather" -> {
                val rows = JSONArray(scoped.prefs().getString("weather_notices_v1", "[]") ?: "[]")
                var found = false
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    if (row.optString("id") == item.id) {
                        row.put("read", true)
                        found = true
                    }
                }
                if (found) scoped.prefs().edit().putString("weather_notices_v1", rows.toString()).apply()
                found
            }
            else -> false
        }
    }
}
