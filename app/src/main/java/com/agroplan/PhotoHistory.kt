package com.agroplan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class PhotoCleanupResult(val expiredPhotos: Int, val failures: Int)
data class PhotoHistoryClearResult(val entriesCleared: Int, val failures: Int)

object PhotoHistory {
    private const val PREF_KEY = "scan_logs_v1"
    private val retentionMs = TimeUnit.DAYS.toMillis(7)

    fun load(context: Context): JSONArray =
        JSONArray(context.prefs().getString(PREF_KEY, "[]") ?: "[]")

    fun save(context: Context, logs: JSONArray) {
        context.prefs().edit().putString(PREF_KEY, logs.toString()).apply()
    }

    fun expireOldPhotos(context: Context): PhotoCleanupResult {
        val now = System.currentTimeMillis()
        val original = load(context)
        val updated = JSONArray()
        var expired = 0
        var failures = 0
        for (index in 0 until original.length()) {
            val entry = original.optJSONObject(index) ?: continue
            val timestamp = entry.optLong("ts", 0L)
            val path = entry.optString("photoPath")
            if (timestamp <= 0L || now - timestamp < retentionMs || path.isBlank()) {
                updated.put(entry)
                continue
            }
            val file = safePhotoFile(context, path)
            if (file == null || (file.exists() && !file.delete())) {
                updated.put(entry)
                failures++
            } else {
                updated.put(JSONObject(entry.toString()).put("photoPath", "").put("photoExpired", true))
                expired++
            }
        }
        if (updated.toString() != original.toString()) save(context, updated)
        return PhotoCleanupResult(expired, failures)
    }

    fun clear(context: Context): PhotoHistoryClearResult {
        val original = load(context)
        val directory = File(context.filesDir, "ai_scan_logs")
        val failedPaths = mutableSetOf<String>()
        var failures = 0
        if (directory.exists()) {
            val files = directory.listFiles()
            if (files == null) {
                return PhotoHistoryClearResult(0, 1)
            } else {
                files.filter { it.isFile && it.name.startsWith("scan_") && it.extension == "jpg" }
                    .forEach { file ->
                        if (!file.delete()) {
                            failures++
                            failedPaths.add(file.canonicalPath)
                        }
                    }
            }
        }
        val remaining = JSONArray()
        var entriesCleared = 0
        for (index in 0 until original.length()) {
            val entry = original.optJSONObject(index) ?: continue
            val path = entry.optString("photoPath")
            val file = if (path.isBlank()) null else safePhotoFile(context, path)
            if (file != null && file.exists() && file.canonicalPath in failedPaths) {
                remaining.put(entry)
            } else {
                entriesCleared++
            }
        }
        if (failures == 0) {
            save(context, JSONArray())
        } else {
            save(context, remaining)
        }
        return PhotoHistoryClearResult(entriesCleared, failures)
    }

    private fun safePhotoFile(context: Context, path: String): File? {
        val directory = File(context.filesDir, "ai_scan_logs").canonicalFile
        val file = File(path).canonicalFile
        return file.takeIf { it.parentFile == directory && it.name.startsWith("scan_") && it.extension == "jpg" }
    }
}
