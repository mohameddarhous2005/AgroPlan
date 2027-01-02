package com.agroplan

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class PhotoDiaryEntry(
    val id: String,
    val plotId: String,
    val crop: String,
    val note: String,
    val photoPath: String,
    val createdAt: Long
)

object PhotoDiaryStore {
    private const val PREF_KEY = "field_photo_diary_v1"
    private const val DIRECTORY = "field_diary"

    fun entries(context: Context): List<PhotoDiaryEntry> {
        val activePlotId = PlotStore.activePlotId(context).orEmpty()
        val raw = context.prefs().getString(PREF_KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val plotId = row.optString("plotId", activePlotId).ifBlank { activePlotId }
            if (plotId != activePlotId) return@mapNotNull null
            PhotoDiaryEntry(
                id = row.optString("id"),
                plotId = plotId,
                crop = row.optString("crop"),
                note = row.optString("note"),
                photoPath = row.optString("photoPath"),
                createdAt = row.optLong("createdAt")
            )
        }.sortedByDescending { it.createdAt }
    }

    fun add(context: Context, crop: String, note: String, bitmap: Bitmap): PhotoDiaryEntry {
        require(crop.isNotBlank()) { "Crop or tree name is required" }
        val plotId = PlotStore.activePlotId(context) ?: "unassigned"
        val directory = File(context.filesDir, "$DIRECTORY/$plotId")
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create photo diary directory")
        val id = UUID.randomUUID().toString()
        val file = File(directory, "diary_$id.jpg")
        val scale = if (bitmap.width > 1024 || bitmap.height > 1024) {
            1024f / maxOf(bitmap.width, bitmap.height).toFloat()
        } else 1f
        val resized = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        try {
            FileOutputStream(file).use { output ->
                if (!resized.compress(Bitmap.CompressFormat.JPEG, 80, output)) {
                    throw IOException("Could not encode photo diary image")
                }
                output.flush()
            }
        } catch (e: Exception) {
            if (file.exists() && !file.delete()) e.addSuppressed(IOException("Could not remove incomplete diary image"))
            throw e
        }
        val entry = PhotoDiaryEntry(
            id = id,
            plotId = plotId,
            crop = crop.trim(),
            note = note.trim(),
            photoPath = file.absolutePath,
            createdAt = System.currentTimeMillis()
        )
        val updated = entries(context).toMutableList().apply { add(entry) }
        save(context, updated)
        return entry
    }

    fun delete(context: Context, id: String) {
        val current = entries(context)
        val entry = current.firstOrNull { it.id == id } ?: return
        val plotId = PlotStore.activePlotId(context)
        val directory = File(
            context.filesDir,
            if (plotId == "legacy_farm") DIRECTORY else "$DIRECTORY/${plotId ?: "unassigned"}"
        ).canonicalFile
        val file = File(entry.photoPath).canonicalFile
        if (file.parentFile != directory || !file.name.startsWith("diary_") || file.extension != "jpg") {
            throw IOException("Photo diary path failed the safety check")
        }
        if (file.exists() && !file.delete()) throw IOException("Could not delete photo diary image")
        save(context, current.filterNot { it.id == id })
    }

    private fun save(context: Context, entries: List<PhotoDiaryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("plotId", entry.plotId)
                    .put("crop", entry.crop)
                    .put("note", entry.note)
                    .put("photoPath", entry.photoPath)
                    .put("createdAt", entry.createdAt)
            )
        }
        context.prefs().edit().putString(PREF_KEY, array.toString()).apply()
    }
}
