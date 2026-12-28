package com.agroplan

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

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
    private const val PREF_SELECTED = "ai_selected" // "openrouter", "gemini", "github"
    private const val PREF_DAILY_LIMIT = "ai_daily_limit"
    private const val PREF_USAGE_DAY = "ai_usage_day"
    private const val PREF_USAGE_COUNT = "ai_usage_count"
    private const val PREF_WARNED_DAY = "ai_warned_day"

    private const val PREF_GEMINI_MODEL = "ai_gemini_model"
    private const val PREF_GITHUB_MODEL = "ai_github_model"
    private const val PREF_OR_VISION_MODEL = "ai_or_vision_model"
    private const val PREF_OR_TEXT_MODEL = "ai_or_text_model"
    private const val PREF_OR_CACHE_TEXT = "ai_or_models_text_cache"
    private const val PREF_OR_CACHE_VISION = "ai_or_models_vision_cache"
    private const val PREF_OR_CACHE_TEXT_TS = "ai_or_models_text_ts"
    private const val PREF_OR_CACHE_VISION_TS = "ai_or_models_vision_ts"

    enum class KeyState { OK, BUSY, EXPIRED, EMPTY }

    data class KeyHealth(
        val provider: String,
        val state: KeyState,
        val label: String,
        val detail: String
    )

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date())

    private fun hasInternet(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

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
        val ed = ctx.prefs().edit().putString(k, key.trim())
        when (provider) {
            "gemini" -> ed.remove(PREF_GEMINI_MODEL)
            "github" -> ed.remove(PREF_GITHUB_MODEL)
            "openrouter" -> {
                ed.remove(PREF_OR_VISION_MODEL)
                ed.remove(PREF_OR_TEXT_MODEL)
            }
        }
        ed.apply()
    }

    fun getMode(ctx: Context): String = ctx.prefs().getString(PREF_MODE, "auto") ?: "auto"
    fun setMode(ctx: Context, mode: String) = ctx.prefs().edit().putString(PREF_MODE, mode).apply()

    fun getSelected(ctx: Context): String = ctx.prefs().getString(PREF_SELECTED, "openrouter") ?: "openrouter"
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

    private fun bitmapToBase64(bitmap: Bitmap, multi: Boolean): String {
        val maxDim = if (multi) 768 else 1024
        val quality = if (multi) 70 else 78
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
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun providerOrder(ctx: Context): List<String> {
        return if (getMode(ctx) == "manual") {
            listOf(getSelected(ctx))
        } else {
            val all = listOf("openrouter", "gemini", "github")
            val first = getSelected(ctx)
            listOf(first) + all.filter { it != first }
        }
    }

    suspend fun askText(ctx: Context, prompt: String): AiResult =
        withContext(Dispatchers.IO) { execute(ctx, prompt, emptyList()) }

    suspend fun askVision(ctx: Context, prompt: String, bitmap: Bitmap): AiResult =
        askVisionMulti(ctx, prompt, listOf(bitmap))

    suspend fun askVisionMulti(ctx: Context, prompt: String, bitmaps: List<Bitmap>): AiResult =
        withContext(Dispatchers.IO) {
            val trimmed = bitmaps.take(8)
            val multi = trimmed.size > 1
            val encoded = trimmed.map { bitmapToBase64(it, multi) }
            execute(ctx, prompt, encoded)
        }

    private fun execute(ctx: Context, prompt: String, base64List: List<String>): AiResult {
        if (!hasInternet(ctx)) {
            return AiResult(false, "", "offline", "مفيش اتصال إنترنت حالياً — جرّب البحث الأوفلاين في عقل التطبيق")
        }

        val order = providerOrder(ctx)
        val errors = mutableListOf<String>()
        for (provider in order) {
            val key = getKey(ctx, provider)
            if (key.isBlank()) {
                errors.add("$provider: المفتاح غير موجود")
                continue
            }
            val res = try {
                when (provider) {
                    "gemini" -> callGemini(ctx, key, prompt, base64List)
                    "github" -> callGithub(ctx, key, prompt, base64List)
                    "openrouter" -> callOpenRouter(ctx, key, prompt, base64List)
                    else -> AiResult(false, "", provider, "Unknown provider")
                }
            } catch (_: UnknownHostException) {
                AiResult(false, "", provider, "تعذر الوصول للسيرفر (مشكلة DNS أو الشبكة) — جرّب بيانات الموبايل أو OpenRouter")
            } catch (_: SocketTimeoutException) {
                AiResult(false, "", provider, "انتهت مهلة الاتصال (النت بطيء أو السيرفر مضغوط)")
            } catch (e: Exception) {
                AiResult(false, "", provider, e.message ?: "Network error")
            }

            if (res.ok && res.text.isNotBlank()) {
                recordUsage(ctx)
                return res.copy(text = res.text.replace("**", "").trim())
            } else {
                errors.add("${res.providerUsed}: ${res.error}")
            }
        }
        return AiResult(
            false,
            "",
            "none",
            if (errors.isEmpty()) "أضف مفتاح API واحد على الأقل من إعدادات AI (الترس فوق)"
            else errors.joinToString("\n• ")
        )
    }

    private data class CallOutcome(val ok: Boolean, val text: String, val code: Int, val err: String)
    private data class HttpResp(
        val code: Int,
        val body: String,
        val contentType: String = "",
        val finalUrl: String = ""
    )

    private fun callGemini(
        ctx: Context,
        key: String,
        prompt: String,
        base64List: List<String>
    ): AiResult {
        val cached = ctx.prefs().getString(PREF_GEMINI_MODEL, "")?.takeIf { it.isNotBlank() }
        val defaults = listOf(
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash"
        )
        val initial = (listOfNotNull(cached) + defaults).distinct()
        val tried = mutableSetOf<String>()
        var lastErr = "HTTP 503"

        for (model in initial) {
            tried.add(model)
            val (ok, text, code, errMsg) = sendGeminiRequest(key, model, prompt, base64List)
            if (ok) {
                ctx.prefs().edit().putString(PREF_GEMINI_MODEL, model).apply()
                return AiResult(true, text, "gemini ($model)")
            }
            lastErr = "$model → $errMsg"
            if (code == 401 || code == 403 || code == -1 || code == -2) {
                return AiResult(false, "", "gemini", lastErr)
            }
            val lowerErr = errMsg.lowercase(Locale.ENGLISH)
            val shouldRetry = code == 404 || code == 429 || code in 500..504 ||
                lowerErr.contains("not found") ||
                lowerErr.contains("high demand") ||
                lowerErr.contains("overloaded")
            if (!shouldRetry) {
                return AiResult(false, "", "gemini", lastErr)
            }
        }

        val discovered = discoverGeminiModels(key).filter { it !in tried }.take(3)
        for (model in discovered) {
            val (ok, text, code, errMsg) = sendGeminiRequest(key, model, prompt, base64List)
            if (ok) {
                ctx.prefs().edit().putString(PREF_GEMINI_MODEL, model).apply()
                return AiResult(true, text, "gemini ($model)")
            }
            lastErr = "$model → $errMsg"
            if (code == 401 || code == 403 || code == -1 || code == -2) break
        }

        ctx.prefs().edit().remove(PREF_GEMINI_MODEL).apply()
        return AiResult(false, "", "gemini", lastErr)
    }

    private fun sendGeminiRequest(
        key: String,
        model: String,
        prompt: String,
        base64List: List<String>
    ): CallOutcome {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        base64List.forEach { b64 ->
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)
                )
            )
        }
        val body = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", parts))
        )
        val resp = try {
            postJson(
                endpoint,
                body.toString(),
                mapOf("x-goog-api-key" to key.trim()),
                connectTimeoutMs = 60000,
                readTimeoutMs = 60000
            )
        } catch (_: UnknownHostException) {
            return CallOutcome(false, "", -2, "مشكلة DNS: الشبكة لم تتعرف على سيرفر Gemini")
        } catch (_: SocketTimeoutException) {
            return CallOutcome(false, "", -1, "انتهت مهلة الاتصال (timeout)")
        }
        if (resp.code !in 200..299) {
            return CallOutcome(false, "", resp.code, extractErrorMessage(resp.body, resp.code))
        }
        val json = try {
            JSONObject(resp.body)
        } catch (_: Exception) {
            val preview = resp.body.trim().replace(Regex("\\s+"), " ").take(100)
            return CallOutcome(false, "", resp.code, "رد غير JSON (HTTP ${resp.code}): \"$preview\"")
        }
        val outParts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
        val sb = StringBuilder()
        if (outParts != null) {
            for (i in 0 until outParts.length()) {
                val p = outParts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                val t = p.optString("text", "")
                if (t.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(t)
                }
            }
        }
        val text = sb.toString().trim()
        return if (text.isNotBlank()) CallOutcome(true, text, resp.code, "")
        else CallOutcome(false, "", resp.code, "Empty response")
    }

    private fun discoverGeminiModels(key: String): List<String> {
        return try {
            val (code, raw) = getJson(
                "https://generativelanguage.googleapis.com/v1beta/models",
                mapOf("x-goog-api-key" to key)
            )
            if (code !in 200..299) return emptyList()
            val arr = JSONObject(raw).optJSONArray("models") ?: return emptyList()
            val names = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGen = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGen = true
                        break
                    }
                }
                if (!supportsGen) continue
                val id = m.optString("name", "").removePrefix("models/")
                val lower = id.lowercase(Locale.ENGLISH)
                if (id.isBlank() ||
                    lower.contains("embedding") ||
                    lower.contains("tts") ||
                    lower.contains("imagen") ||
                    lower.contains("veo") ||
                    lower.contains("audio") ||
                    lower.contains("live") ||
                    lower.contains("aqa")
                ) continue
                names.add(id)
            }
            names.sortedWith(
                compareByDescending<String> { it.contains("flash", ignoreCase = true) }
                    .thenByDescending { it }
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun callGithub(
        ctx: Context,
        key: String,
        prompt: String,
        base64List: List<String>
    ): AiResult {
        val cached = ctx.prefs().getString(PREF_GITHUB_MODEL, "")?.takeIf { it.isNotBlank() }
        val candidates = (listOfNotNull(cached) + listOf(
            "openai/gpt-4o-mini",
            "openai/gpt-4.1-mini",
            "openai/gpt-4o"
        )).distinct()
        val headers = mapOf(
            "Accept" to "application/json",
            "X-GitHub-Api-Version" to "2022-11-28"
        )
        var lastErr = "HTTP 404"
        for (model in candidates) {
            val (ok, text, code, errMsg) = sendOpenAiCompatible(
                url = "https://models.github.ai/inference/chat/completions",
                key = key,
                model = model,
                prompt = prompt,
                base64List = base64List,
                extraHeaders = headers,
                showRawErrors = true
            )
            if (ok) {
                ctx.prefs().edit().putString(PREF_GITHUB_MODEL, model).apply()
                return AiResult(true, text, "github ($model)")
            }
            lastErr = when {
                code == 401 || code == 403 -> "$model → $errMsg (تأكد إن التوكن فيه صلاحية Models: Read)"
                else -> "$model → $errMsg"
            }
            if (code == 401 || code == 403 || code == -1 || code == -2) break
            val shouldRetry = code == 404 || code == 429 || code in 500..504 ||
                errMsg.lowercase(Locale.ENGLISH).contains("unknown model")
            if (!shouldRetry) break
        }
        return AiResult(false, "", "github", lastErr)
    }

    private fun callOpenRouter(
        ctx: Context,
        key: String,
        prompt: String,
        base64List: List<String>
    ): AiResult {
        val needsVision = base64List.isNotEmpty()
        val cacheKey = if (needsVision) PREF_OR_VISION_MODEL else PREF_OR_TEXT_MODEL
        val cached = ctx.prefs().getString(cacheKey, "")
            ?.takeIf { it.isNotBlank() && it.endsWith(":free", ignoreCase = true) }
        val headers = mapOf("X-Title" to "AgroPlan")

        var lastErr = "لم يتم العثور على موديل مجاني متاح"
        if (cached != null) {
            val (ok, text, code, errMsg) = sendOpenAiCompatible(
                url = "https://openrouter.ai/api/v1/chat/completions",
                key = key,
                model = cached,
                prompt = prompt,
                base64List = base64List,
                extraHeaders = headers
            )
            if (ok) return AiResult(true, text, "openrouter ($cached)")
            lastErr = "$cached → $errMsg"
            if (code == 401 || code == 402 || code == 403 || code == -1 || code == -2) {
                return AiResult(false, "", "openrouter", lastErr)
            }
        }

        val discovered = discoverOpenRouterFreeModels(ctx, needsVision)
            .filter { it != cached }
            .take(4)
        val fallback = if (discovered.isNotEmpty()) discovered
        else emptyList()

        for (model in fallback) {
            val (ok, text, code, errMsg) = sendOpenAiCompatible(
                url = "https://openrouter.ai/api/v1/chat/completions",
                key = key,
                model = model,
                prompt = prompt,
                base64List = base64List,
                extraHeaders = headers
            )
            if (ok) {
                ctx.prefs().edit().putString(cacheKey, model).apply()
                return AiResult(true, text, "openrouter ($model)")
            }
            lastErr = "$model → $errMsg"
            if (code == 401 || code == 402 || code == 403 || code == -1 || code == -2) break
        }
        ctx.prefs().edit().remove(cacheKey).apply()
        return AiResult(false, "", "openrouter", lastErr)
    }

    private fun discoverOpenRouterFreeModels(ctx: Context, needsVision: Boolean): List<String> {
        val cacheKey = if (needsVision) PREF_OR_CACHE_VISION else PREF_OR_CACHE_TEXT
        val tsKey = if (needsVision) PREF_OR_CACHE_VISION_TS else PREF_OR_CACHE_TEXT_TS
        val p = ctx.prefs()
        val cachedTs = p.getLong(tsKey, 0L)
        val cachedStr = p.getString(cacheKey, "") ?: ""
        if (cachedStr.isNotBlank() && System.currentTimeMillis() - cachedTs < TimeUnit.HOURS.toMillis(24)) {
            val list = cachedStr.split("|").filter { it.endsWith(":free", ignoreCase = true) }
            if (list.isNotEmpty()) return list
        }

        return try {
            val (code, raw) = getJson("https://openrouter.ai/api/v1/models")
            if (code !in 200..299) return emptyList()
            val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until data.length()) {
                val m = data.optJSONObject(i) ?: continue
                val id = m.optString("id", "")
                val lower = id.lowercase(Locale.ENGLISH)
                if (id.isBlank() || lower.contains("embed") || lower.contains("audio")) continue

                val isFree = id.endsWith(":free", ignoreCase = true)
                if (!isFree) continue

                if (needsVision) {
                    val arch = m.optJSONObject("architecture")
                    val modalities = arch?.optJSONArray("input_modalities")
                    var hasImage = false
                    if (modalities != null) {
                        for (j in 0 until modalities.length()) {
                            if (modalities.optString(j).equals("image", ignoreCase = true)) {
                                hasImage = true
                                break
                            }
                        }
                    }
                    if (!hasImage) {
                        val modStr = arch?.optString("modality", "")?.lowercase(Locale.ENGLISH) ?: ""
                        hasImage = modStr.contains("image") && !modStr.startsWith("text->image")
                    }
                    if (!hasImage) continue
                }
                list.add(id)
            }
            val sorted = list.sortedBy { id ->
                val l = id.lowercase(Locale.ENGLISH)
                when {
                    l.contains("gemini") -> 0
                    l.contains("gemma") -> 1
                    l.contains("qwen") -> 2
                    l.contains("llama") -> 3
                    l.contains("mistral") -> 4
                    else -> 5
                }
            }.take(12)
            if (sorted.isNotEmpty()) {
                p.edit()
                    .putString(cacheKey, sorted.joinToString("|"))
                    .putLong(tsKey, System.currentTimeMillis())
                    .apply()
            }
            sorted
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun sendOpenAiCompatible(
        url: String,
        key: String,
        model: String,
        prompt: String,
        base64List: List<String>,
        extraHeaders: Map<String, String> = emptyMap(),
        showRawErrors: Boolean = false
    ): CallOutcome {
        val content: Any = if (base64List.isNotEmpty()) {
            val arr = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
            base64List.forEach { b64 ->
                arr.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            }
            arr
        } else {
            prompt
        }
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val headers = mutableMapOf("Authorization" to "Bearer ${key.trim()}")
        headers.putAll(extraHeaders)
        val resp = try {
            postJson(url, body.toString(), headers)
        } catch (_: UnknownHostException) {
            return CallOutcome(false, "", -2, "مشكلة DNS أو انقطاع شبكة")
        } catch (_: SocketTimeoutException) {
            return CallOutcome(false, "", -1, "انتهت مهلة الاتصال (timeout)")
        }
        if (resp.code !in 200..299) {
            if (showRawErrors) {
                val preview = resp.body.ifBlank { "(empty body)" }.take(150)
                return CallOutcome(false, "", resp.code, "HTTP ${resp.code}: $preview")
            }
            return CallOutcome(false, "", resp.code, extractErrorMessage(resp.body, resp.code))
        }
        val json = try {
            JSONObject(resp.body)
        } catch (_: Exception) {
            val preview = if (showRawErrors) resp.body.ifBlank { "(empty body)" }.take(150)
                else resp.body.trim().replace(Regex("\\s+"), " ").take(150)
            return CallOutcome(
                false,
                "",
                resp.code,
                if (showRawErrors) "HTTP ${resp.code}: $preview"
                else "رد غير JSON (HTTP ${resp.code} | ${resp.contentType}): \"$preview\""
            )
        }
        val text = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content", "")
            ?.trim() ?: ""
        return if (text.isNotBlank()) CallOutcome(true, text, resp.code, "")
        else if (showRawErrors) {
            val preview = resp.body.ifBlank { "(empty body)" }.take(150)
            CallOutcome(false, "", resp.code, "HTTP ${resp.code}: $preview")
        } else CallOutcome(false, "", resp.code, "Empty response")
    }

    private fun extractErrorMessage(raw: String, code: Int): String {
        val msg = try {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
                ?: raw
        } catch (_: Exception) {
            raw
        }.trim().replace(Regex("\\s+"), " ").take(160)
        return if (msg.isBlank()) "HTTP $code" else "HTTP $code: $msg"
    }

    private fun postJson(
        urlStr: String,
        body: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int = 10000,
        readTimeoutMs: Int = 20000
    ): HttpResp {
        val origHost = URL(urlStr).host
        var currentUrl = urlStr
        for (hop in 0..1) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setConnectTimeout(connectTimeoutMs)
                setReadTimeout(readTimeoutMs)
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val ct = conn.contentType ?: ""
                val loc = conn.getHeaderField("Location") ?: ""
                if (code in listOf(301, 302, 303, 307, 308) && loc.isNotBlank()) {
                    val nextUrl = URL(URL(currentUrl), loc)
                    if (hop == 0 && nextUrl.protocol.equals("https", ignoreCase = true) &&
                        nextUrl.host.equals(origHost, ignoreCase = true)
                    ) {
                        currentUrl = nextUrl.toString()
                        continue
                    }
                    return HttpResp(code, "Redirect to $loc", ct, currentUrl)
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                return HttpResp(code, text, ct, currentUrl)
            } finally {
                conn.disconnect()
            }
        }
        return HttpResp(500, "Too many redirects", "", currentUrl)
    }

    private fun getJson(urlStr: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 15000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            code to text
        } finally {
            conn.disconnect()
        }
    }

    // --- Key Health Checker (🟢 / 🟡 / 🔴 / ⚪) ---
    suspend fun checkAllKeys(ctx: Context): List<KeyHealth> = withContext(Dispatchers.IO) {
        listOf("openrouter", "gemini", "github").map { checkKeyHealth(ctx, it) }
    }

    suspend fun checkKeyHealth(ctx: Context, provider: String): KeyHealth = withContext(Dispatchers.IO) {
        val key = getKey(ctx, provider)
        if (key.isBlank()) {
            return@withContext KeyHealth(provider, KeyState.EMPTY, "⚪ غير مضاف", "أضف المفتاح الأول")
        }
        return@withContext try {
            when (provider) {
                "openrouter" -> {
                    val (code, body) = getJson(
                        "https://openrouter.ai/api/v1/auth/key",
                        mapOf("Authorization" to "Bearer ${key.trim()}")
                    )
                    classifyKeyCode(provider, code, body)
                }
                "gemini" -> {
                    val (code, body) = getJson(
                        "https://generativelanguage.googleapis.com/v1beta/models",
                        mapOf("x-goog-api-key" to key)
                    )
                    classifyKeyCode(provider, code, body)
                }
                "github" -> {
                    val outcome = sendOpenAiCompatible(
                        url = "https://models.github.ai/inference/chat/completions",
                        key = key,
                        model = "openai/gpt-4o-mini",
                        prompt = "hi",
                        base64List = emptyList(),
                        extraHeaders = mapOf(
                            "Accept" to "application/json",
                            "X-GitHub-Api-Version" to "2022-11-28"
                        ),
                        showRawErrors = true
                    )
                    if (outcome.ok) KeyHealth(provider, KeyState.OK, "🟢 شغال", "جاهز للاستخدام")
                    else {
                        val state = when {
                            outcome.code == 429 || outcome.code in 500..504 -> KeyState.BUSY
                            outcome.code == 401 || outcome.code == 402 || outcome.code == 403 -> KeyState.EXPIRED
                            else -> KeyState.BUSY
                        }
                        val label = when (state) {
                            KeyState.BUSY -> "🟡 رد غير متوقع"
                            KeyState.EXPIRED -> "🔴 منتهي/مرفوض"
                            else -> "⚪ غير معروف"
                        }
                        KeyHealth(provider, state, label, outcome.err)
                    }
                }
                else -> KeyHealth(provider, KeyState.EXPIRED, "🔴 خطأ", "مزود غير معروف")
            }
        } catch (_: UnknownHostException) {
            KeyHealth(provider, KeyState.BUSY, "🟡 مفيش نت", "تأكد من الاتصال")
        } catch (_: SocketTimeoutException) {
            KeyHealth(provider, KeyState.BUSY, "🟡 مشغول", "انتهت مهلة الاتصال")
        } catch (e: Exception) {
            KeyHealth(provider, KeyState.BUSY, "🟡 خطأ مؤقت", e.message?.take(60) ?: "تعذر الفحص")
        }
    }

    private fun classifyKeyCode(provider: String, code: Int, body: String): KeyHealth = when {
        code in 200..299 -> KeyHealth(provider, KeyState.OK, "🟢 شغال", "المفتاح سليم ومتصل")
        code == 429 || code in 500..504 -> KeyHealth(provider, KeyState.BUSY, "🟡 مشغول", "ضغط أو حد مؤقت ($code)")
        code == 401 || code == 402 || code == 403 -> KeyHealth(provider, KeyState.EXPIRED, "🔴 منتهي/مرفوض", "راجع المفتاح أو الصلاحية ($code)")
        else -> KeyHealth(provider, KeyState.BUSY, "🟡 رد غير متوقع", body.replace(Regex("\\s+"), " ").take(60))
    }
}
