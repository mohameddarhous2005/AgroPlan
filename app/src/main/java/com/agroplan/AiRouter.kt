package com.agroplan

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AiResult(
    val ok: Boolean,
    val text: String,
    val providerUsed: String,
    val error: String = ""
)

object AiRouter {
    private const val CHANNEL_ID = "agro_ai_quota"
    private const val PREF_GEMINI = "ai_key_gemini"
    private const val PREF_GITHUB = "ai_key_github"
    private const val PREF_OPENROUTER = "ai_key_openrouter"
    private const val PREF_MODE = "ai_mode" // "auto" or "manual"
    private const val PREF_SELECTED = "ai_selected" // "gemini", "github", "openrouter"
    private const val PREF_DAILY_LIMIT = "ai_daily_limit"
    private const val PREF_USAGE_DAY = "ai_usage_day"
    private const val PREF_USAGE_COUNT = "ai_usage_count"
    private const val PREF_WARNED_DAY = "ai_warned_day"

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date())

    fun getKey(ctx: Context, provider: String): String = when (provider) {
        "gemini" -> ctx.prefs().getString(PREF_GEMINI, "") ?: ""
        "github" -> ctx.prefs().getString(PREF_GITHUB, "") ?: ""
        "openrouter" -> ctx.prefs().getString(PREF_OPENROUTER, "") ?: ""
        else -> ""
    }.trim()

    fun saveKey(ctx: Context, provider: String, key: String) {
        val k = when (provider) {
            "gemini" -> PREF_GEMINI
            "github" -> PREF_GITHUB
            "openrouter" -> PREF_OPENROUTER
            else -> return
        }
        ctx.prefs().edit().putString(k, key.trim()).apply()
    }

    fun getMode(ctx: Context): String = ctx.prefs().getString(PREF_MODE, "auto") ?: "auto"
    fun setMode(ctx: Context, mode: String) = ctx.prefs().edit().putString(PREF_MODE, mode).apply()

    fun getSelected(ctx: Context): String = ctx.prefs().getString(PREF_SELECTED, "gemini") ?: "gemini"
    fun setSelected(ctx: Context, provider: String) = ctx.prefs().edit().putString(PREF_SELECTED, provider).apply()

    fun getDailyLimit(ctx: Context): Int = ctx.prefs().getInt(PREF_DAILY_LIMIT, 40)
    fun setDailyLimit(ctx: Context, limit: Int) = ctx.prefs().edit().putInt(PREF_DAILY_LIMIT, limit.coerceAtLeast(5)).apply()

    fun getTodayUsage(ctx: Context): Int {
        val p = ctx.prefs()
        val savedDay = p.getString(PREF_USAGE_DAY, "") ?: ""
        val now = todayKey()
        if (savedDay != now) {
            p.edit().putString(PREF_USAGE_DAY, now).putInt(PREF_USAGE_COUNT, 0).apply()
            return 0
        }
        return p.getInt(PREF_USAGE_COUNT, 0)
    }

    private fun recordUsage(ctx: Context) {
        val p = ctx.prefs()
        val now = todayKey()
        val current = getTodayUsage(ctx) + 1
        p.edit().putString(PREF_USAGE_DAY, now).putInt(PREF_USAGE_COUNT, current).apply()

        val limit = getDailyLimit(ctx)
        val threshold = (limit * 0.8).toInt().coerceAtLeast(1)
        val alreadyWarned = p.getString(PREF_WARNED_DAY, "") == now
        if (current >= threshold && !alreadyWarned) {
            p.edit().putString(PREF_WARNED_DAY, now).apply()
            sendQuotaNotification(ctx, current, limit)
        }
    }

    private fun sendQuotaNotification(ctx: Context, used: Int, limit: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "تنبيهات رصيد AI", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val title = if (ctx.lang() == "ar") "⚠️ تنبيه: رصيد AI قرب يخلص" else "⚠️ AI quota running low"
        val body = if (ctx.lang() == "ar")
            "استخدمت $used من $limit طلب النهاردة. لو خلّص التطبيق هيبدّل تلقائياً للمزود البديل."
        else "Used $used of $limit requests today. Auto-fallback will switch if exhausted."

        val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        nm.notify(9081, notif)
    }

    private fun bitmapToBase64(bitmap: Bitmap): String {
        val maxDim = 960
        val scale = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
        } else 1f
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun providerOrder(ctx: Context): List<String> {
        return if (getMode(ctx) == "manual") {
            listOf(getSelected(ctx))
        } else {
            val all = listOf("gemini", "github", "openrouter")
            val first = getSelected(ctx)
            listOf(first) + all.filter { it != first }
        }
    }

    suspend fun askText(ctx: Context, prompt: String): AiResult =
        withContext(Dispatchers.IO) { execute(ctx, prompt, null) }

    suspend fun askVision(ctx: Context, prompt: String, bitmap: Bitmap): AiResult =
        withContext(Dispatchers.IO) { execute(ctx, prompt, bitmapToBase64(bitmap)) }

    private fun execute(ctx: Context, prompt: String, base64Jpeg: String?): AiResult {
        val order = providerOrder(ctx)
        var lastError = ""
        for (provider in order) {
            val key = getKey(ctx, provider)
            if (key.isBlank()) {
                lastError = "مفتاح $provider غير موجود"
                continue
            }
            val res = try {
                when (provider) {
                    "gemini" -> callGemini(key, prompt, base64Jpeg)
                    "github" -> callOpenAiCompatible(
                        url = "https://models.inference.ai.azure.com/chat/completions",
                        key = key,
                        model = "gpt-4o-mini",
                        prompt = prompt,
                        base64Jpeg = base64Jpeg,
                        providerName = "github"
                    )
                    "openrouter" -> callOpenAiCompatible(
                        url = "https://openrouter.ai/api/v1/chat/completions",
                        key = key,
                        model = "google/gemini-2.0-flash-exp:free",
                        prompt = prompt,
                        base64Jpeg = base64Jpeg,
                        providerName = "openrouter",
                        extraHeaders = mapOf("X-Title" to "AgroPlan")
                    )
                    else -> AiResult(false, "", provider, "Unknown provider")
                }
            } catch (e: Exception) {
                AiResult(false, "", provider, e.message ?: "Network error")
            }

            if (res.ok && res.text.isNotBlank()) {
                recordUsage(ctx)
                return res
            } else {
                lastError = "${res.providerUsed}: ${res.error}"
            }
        }
        return AiResult(false, "", "none", if (lastError.isBlank()) "أضف مفتاح API واحد على الأقل من إعدادات AI" else lastError)
    }

    private fun callGemini(key: String, prompt: String, base64Jpeg: String?): AiResult {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$key"
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (base64Jpeg != null) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64Jpeg)
                )
            )
        }
        val body = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", parts))
        )
        val (code, raw) = postJson(endpoint, body.toString(), emptyMap())
        if (code !in 200..299) {
            return AiResult(false, "", "gemini", "HTTP $code")
        }
        val json = JSONObject(raw)
        val text = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text", "")
            ?.trim() ?: ""
        return if (text.isNotBlank()) AiResult(true, text, "gemini")
        else AiResult(false, "", "gemini", "Empty response")
    }

    private fun callOpenAiCompatible(
        url: String,
        key: String,
        model: String,
        prompt: String,
        base64Jpeg: String?,
        providerName: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): AiResult {
        val content: Any = if (base64Jpeg != null) {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$base64Jpeg"))
                )
        } else {
            prompt
        }
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val headers = mutableMapOf("Authorization" to "Bearer $key")
        headers.putAll(extraHeaders)
        val (code, raw) = postJson(url, body.toString(), headers)
        if (code !in 200..299) {
            return AiResult(false, "", providerName, "HTTP $code")
        }
        val json = JSONObject(raw)
        val text = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content", "")
            ?.trim() ?: ""
        return if (text.isNotBlank()) AiResult(true, text, providerName)
        else AiResult(false, "", providerName, "Empty response")
    }

    private fun postJson(urlStr: String, body: String, headers: Map<String, String>): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to text
    }
}
