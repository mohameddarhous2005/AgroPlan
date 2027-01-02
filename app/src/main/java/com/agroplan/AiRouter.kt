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
    private const val PREF_OPENROUTER = "ai_key_openrouter"
    private const val PREF_SELECTED = "ai_selected" // "openrouter" or "gemini"
    private const val PREF_DAILY_LIMIT = "ai_daily_limit"
    private const val PREF_USAGE_DAY = "ai_usage_day"
    private const val PREF_USAGE_COUNT = "ai_usage_count"
    private const val PREF_WARNED_DAY = "ai_warned_day"

    private const val PREF_GEMINI_MODEL = "ai_gemini_model"
    private const val PREF_OR_VISION_MODEL = "ai_or_vision_model"
    private const val PREF_OR_TEXT_MODEL = "ai_or_text_model"
    private const val PREF_OR_CACHE_TEXT = "ai_or_models_text_cache"
    private const val PREF_OR_CACHE_VISION = "ai_or_models_vision_cache"
    private const val PREF_OR_CACHE_TEXT_TS = "ai_or_models_text_ts"
    private const val PREF_OR_CACHE_VISION_TS = "ai_or_models_vision_ts"
    private const val PREF_OR_CACHE_TEXT_KEY = "ai_or_models_text_key"
    private const val PREF_OR_CACHE_VISION_KEY = "ai_or_models_vision_key"
    private const val PREF_GEMINI_MODELS = "ai_gemini_models_cache"
    private const val PREF_GEMINI_MODELS_TS = "ai_gemini_models_ts"
    private const val PREF_GEMINI_MODELS_KEY = "ai_gemini_models_key"
    private const val PREF_GEMINI_LABEL = "ai_gemini_key_label"
    private const val PREF_OPENROUTER_LABEL = "ai_openrouter_key_label"
    private const val LABELED_KEY_PREFIX = "ai_labeled_key_"
    private const val MODEL_CACHE_TTL_MS = 60 * 60 * 1000L

    private val geminiFreeModelPreference = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite")
    private val openRouterLastResortModels = listOf(
        "meta-llama/llama-3.3-70b-instruct:free",
        "qwen/qwen3-4b:free"
    )

    enum class KeyState { OK, BUSY, EXPIRED, NETWORK, EMPTY }

    data class KeyHealth(
        val provider: String,
        val state: KeyState,
        val label: String,
        val detail: String,
        val keyId: String? = null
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

    fun detectProvider(key: String): String? = AiProviderDetection.detect(key)?.id

    private fun labelPreference(provider: String): String = when (provider) {
        "gemini" -> PREF_GEMINI_LABEL
        else -> PREF_OPENROUTER_LABEL
    }

    private fun secretPrefs(ctx: Context) =
        ctx.getSharedPreferences("ai_secrets", Context.MODE_PRIVATE)

    fun getKeyLabel(ctx: Context, provider: String): String =
        ctx.prefs().getString(labelPreference(provider), null)
            ?.takeIf(String::isNotBlank)
            ?: if (provider == "gemini") "Gemini" else "OpenRouter"

    private fun labeledKeyPreference(provider: String, label: String): String {
        val safeLabel = label.lowercase(Locale.ENGLISH)
            .replace(Regex("[^\\p{L}\\p{N}]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { provider }
        return "$LABELED_KEY_PREFIX${provider}_$safeLabel"
    }

    fun getKey(ctx: Context, provider: String): String {
        AiProviderStore.list(ctx)
            .firstOrNull { it.type.id == provider && !it.id.startsWith("legacy-") }
            ?.let { return it.key }
        val legacyKey = when (provider) {
            "gemini" -> PREF_GEMINI
            "openrouter" -> PREF_OPENROUTER
            else -> return ""
        }
        val name = labeledKeyPreference(provider, getKeyLabel(ctx, provider))
        val secure = secretPrefs(ctx)
        val named = secure.getString(name, null)
        if (named != null) return named.trim()

        val legacyPrefs = ctx.prefs()
        val migrated = legacyPrefs.getString(name, null)
            ?: legacyPrefs.getString(legacyKey, null)
        if (migrated != null) {
            secure.edit().putString(name, migrated).putString(legacyKey, migrated).apply()
            legacyPrefs.edit().remove(name).remove(legacyKey).apply()
            return migrated.trim()
        }
        return secure.getString(legacyKey, "").orEmpty().trim()
    }

    fun saveKey(ctx: Context, provider: String, key: String, label: String = provider) {
        val detectedProvider = detectProvider(key)
        val actualProvider = detectedProvider ?: provider
        val legacyKey = when (actualProvider) {
            "gemini" -> PREF_GEMINI
            "openrouter" -> PREF_OPENROUTER
            else -> return
        }
        val actualLabel = label.trim().ifBlank {
            if (actualProvider == "gemini") "Gemini" else "OpenRouter"
        }
        val prefs = ctx.prefs()
        val secure = secretPrefs(ctx)
        val editor = secure.edit()
        secure.all.keys
            .filter { it.startsWith("$LABELED_KEY_PREFIX${actualProvider}_") }
            .forEach { editor.remove(it) }
        val modelEditor = prefs.edit()
        prefs.all.keys
            .filter { it.startsWith("$LABELED_KEY_PREFIX${actualProvider}_") }
            .forEach { modelEditor.remove(it) }
        modelEditor
            .remove(legacyKey)
            .putString(labelPreference(actualProvider), actualLabel)
        editor
            .putString(legacyKey, key.trim())
            .putString(labeledKeyPreference(actualProvider, actualLabel), key.trim())
        when (actualProvider) {
            "gemini" -> {
                modelEditor.remove(PREF_GEMINI_MODEL)
                modelEditor.remove(PREF_GEMINI_MODELS)
                modelEditor.remove(PREF_GEMINI_MODELS_TS)
                modelEditor.remove(PREF_GEMINI_MODELS_KEY)
            }
            "openrouter" -> {
                modelEditor.remove(PREF_OR_VISION_MODEL)
                modelEditor.remove(PREF_OR_TEXT_MODEL)
                modelEditor.remove(PREF_OR_CACHE_TEXT)
                modelEditor.remove(PREF_OR_CACHE_VISION)
                modelEditor.remove(PREF_OR_CACHE_TEXT_TS)
                modelEditor.remove(PREF_OR_CACHE_VISION_TS)
                modelEditor.remove(PREF_OR_CACHE_TEXT_KEY)
                modelEditor.remove(PREF_OR_CACHE_VISION_KEY)
            }
        }
        editor.apply()
        modelEditor.apply()
    }

    fun isSecretPreferenceKey(key: String): Boolean {
        return ApiKeySanitizer.isSecretPreferenceKey(key)
    }

    fun sanitizeExportJson(ctx: Context, source: JSONObject): JSONObject {
        val copy = JSONObject(source.toString())
        val secrets = (ctx.prefs().all + secretPrefs(ctx).all)
            .filterKeys(::isSecretPreferenceKey)
            .values
            .mapNotNull { it as? String }
            .filter(String::isNotBlank)
            .distinct()
            .sortedByDescending { it.length }
        sanitizeJsonValue(copy, secrets)
        return copy
    }

    private fun sanitizeJsonValue(value: Any?, secrets: List<String>): Any? = when (value) {
        is JSONObject -> {
            val keys = value.keys().asSequence().toList()
            keys.forEach { key ->
                if (isSecretPreferenceKey(key)) {
                    value.remove(key)
                } else if (value.has(key)) {
                    value.put(key, sanitizeJsonValue(value.opt(key), secrets))
                }
            }
            value
        }
        is JSONArray -> {
            for (index in 0 until value.length()) {
                value.put(index, sanitizeJsonValue(value.opt(index), secrets))
            }
            value
        }
        is String -> {
            ApiKeySanitizer.redact(value, secrets)
        }
        else -> value
    }

    fun getSelected(ctx: Context): String =
        ctx.prefs().getString(PREF_SELECTED, "openrouter")
            ?.takeIf { value -> AiProviderType.entries.any { it.id == value } } ?: "openrouter"

    fun setSelected(ctx: Context, provider: String) {
        if (AiProviderType.entries.any { it.id == provider }) {
            ctx.prefs().edit().putString(PREF_SELECTED, provider).apply()
        }
    }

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
        if (!ctx.prefs().getBoolean("notifications_enabled", true)) return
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
        val maxDim = 1024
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
        if (!scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)) {
            throw IllegalStateException("تعذر ضغط الصورة بصيغة JPEG")
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun providerOrder(ctx: Context): List<SavedAiProvider> {
        val preferred = getSelected(ctx)
        return AiProviderStore.list(ctx).sortedBy { if (it.type.id == preferred) 0 else 1 }
    }

    suspend fun askText(ctx: Context, prompt: String): AiResult =
        withContext(Dispatchers.IO) { execute(ctx, prompt, emptyList()) }

    suspend fun askVision(ctx: Context, prompt: String, bitmap: Bitmap): AiResult =
        askVisionMulti(ctx, prompt, listOf(bitmap))

    suspend fun askVisionMulti(ctx: Context, prompt: String, bitmaps: List<Bitmap>): AiResult =
        withContext(Dispatchers.IO) {
            val trimmed = bitmaps.take(8)
            try {
                val encoded = trimmed.map { bitmapToBase64(it) }
                execute(ctx, prompt, encoded)
            } catch (e: Exception) {
                AiResult(false, "", "image", "تعذر تجهيز الصورة للتحليل: ${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }

    private fun execute(ctx: Context, prompt: String, base64List: List<String>): AiResult {
        if (!hasInternet(ctx)) {
            return AiResult(false, "", "offline", "مفيش اتصال إنترنت حالياً — جرّب البحث الأوفلاين في عقل التطبيق")
        }

        val order = providerOrder(ctx)
        val errors = mutableListOf<String>()
        for (provider in order) {
            val res = try {
                callProvider(ctx, provider, prompt, base64List)
            } catch (_: UnknownHostException) {
                AiResult(false, "", provider.type.id, "تعذر الوصول للسيرفر (مشكلة DNS أو الشبكة)")
            } catch (_: SocketTimeoutException) {
                AiResult(false, "", provider.type.id, "انتهت مهلة الاتصال")
            } catch (e: Exception) {
                AiResult(false, "", provider.type.id, e.message ?: "Network error")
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

    private fun callProvider(
        ctx: Context,
        provider: SavedAiProvider,
        prompt: String,
        base64List: List<String>
    ): AiResult = when (provider.type) {
        AiProviderType.GEMINI -> callGemini(ctx, provider.key, prompt, base64List)
        AiProviderType.OPENROUTER -> callOpenRouter(ctx, provider.key, prompt, base64List)
        AiProviderType.OPENAI -> callOpenAiCompatibleProvider(
            "https://api.openai.com/v1/chat/completions",
            provider.key,
            "gpt-4o-mini",
            prompt,
            base64List,
            provider.type.id
        )
        AiProviderType.ANTHROPIC -> callAnthropic(provider.key, prompt, base64List)
        AiProviderType.GROQ -> callOpenAiCompatibleProvider(
            "https://api.groq.com/openai/v1/chat/completions",
            provider.key,
            "meta-llama/llama-4-scout-17b-16e-instruct",
            prompt,
            base64List,
            provider.type.id
        )
        AiProviderType.HUGGING_FACE -> callOpenAiCompatibleProvider(
            "https://router.huggingface.co/v1/chat/completions",
            provider.key,
            "Qwen/Qwen2.5-VL-7B-Instruct",
            prompt,
            base64List,
            provider.type.id
        )
        AiProviderType.CUSTOM -> callOpenAiCompatibleProvider(
            customChatCompletionsUrl(provider.endpoint),
            provider.key,
            customModel(provider.endpoint),
            prompt,
            base64List,
            provider.type.id
        )
    }

    private fun callOpenAiCompatibleProvider(
        url: String,
        key: String,
        model: String,
        prompt: String,
        base64List: List<String>,
        provider: String
    ): AiResult {
        val (ok, text, code, error) = sendOpenAiCompatible(
            url = url,
            key = key,
            model = model,
            prompt = prompt,
            base64List = base64List
        )
        return if (ok) AiResult(true, text, provider) else AiResult(false, "", provider, "$code: $error")
    }

    private fun customChatCompletionsUrl(endpoint: String): String {
        val base = endpoint.trim().trimEnd('/')
        return when {
            base.endsWith("/chat/completions", ignoreCase = true) -> base
            base.endsWith("/v1", ignoreCase = true) -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
    }

    private fun customModel(endpoint: String): String = when {
        endpoint.contains("deepseek", ignoreCase = true) -> "deepseek-chat"
        endpoint.contains("mistral", ignoreCase = true) -> "mistral-small-latest"
        endpoint.contains("localhost", ignoreCase = true) ||
            endpoint.contains("127.0.0.1") -> "llama3.2-vision"
        else -> "gpt-4o-mini"
    }

    private fun callAnthropic(key: String, prompt: String, base64List: List<String>): AiResult {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        base64List.forEach { data ->
            content.put(
                JSONObject()
                    .put("type", "image")
                    .put(
                        "source",
                        JSONObject()
                            .put("type", "base64")
                            .put("media_type", "image/jpeg")
                            .put("data", data)
                    )
            )
        }
        val body = JSONObject()
            .put("model", "claude-3-5-haiku-latest")
            .put("max_tokens", 2048)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val response = postJson(
            "https://api.anthropic.com/v1/messages",
            body.toString(),
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")
        )
        if (response.code !in 200..299) {
            return AiResult(
                false,
                "",
                AiProviderType.ANTHROPIC.id,
                "${response.code}: ${extractErrorMessage(response.body, response.code)}"
            )
        }
        val items = JSONObject(response.body).optJSONArray("content") ?: JSONArray()
        val text = (0 until items.length())
            .mapNotNull { items.optJSONObject(it)?.takeIf { item -> item.optString("type") == "text" }?.optString("text") }
            .filter(String::isNotBlank)
            .joinToString("\n")
        return if (text.isBlank()) AiResult(false, "", AiProviderType.ANTHROPIC.id, "Empty response")
        else AiResult(true, text, AiProviderType.ANTHROPIC.id)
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
        val discovered = discoverGeminiFreeModels(ctx, key)
        val initial = (
            listOfNotNull(cached?.takeIf { it in geminiFreeModelPreference }) +
                discovered +
                geminiFreeModelPreference
            ).distinct()
        var lastErr = "HTTP 503"

        for (model in initial) {
            val (ok, text, code, errMsg) = sendGeminiRequest(key, model, prompt, base64List)
            if (ok) {
                ctx.prefs().edit().putString(PREF_GEMINI_MODEL, model).apply()
                return AiResult(true, text, "gemini ($model)")
            }
            lastErr = "$model → $errMsg"
            if (code == 401 || code == 403 || code == -1 || code == -2) {
                return AiResult(false, "", "gemini", lastErr)
            }
            val shouldRetry = code != 401 && code != 403 && code != -1 && code != -2
            if (!shouldRetry) {
                return AiResult(false, "", "gemini", lastErr)
            }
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
        val discovered = discoverOpenRouterFreeModels(ctx, needsVision, key)
        val fallback = (listOfNotNull(cached) + discovered + openRouterLastResortModels)
            .distinct()
            .filter { it != cached }
            .take(16)

        for (model in listOfNotNull(cached) + fallback) {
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
            if (code == 401 || code == 403 || code == -1 || code == -2) break
        }
        ctx.prefs().edit().remove(cacheKey).apply()
        return AiResult(false, "", "openrouter", lastErr)
    }

    private fun discoverGeminiFreeModels(
        ctx: Context,
        key: String,
        forceRefresh: Boolean = false
    ): List<String> {
        val prefs = ctx.prefs()
        val savedHash = prefs.getString(PREF_GEMINI_MODELS_KEY, "")
        val cachedAt = prefs.getLong(PREF_GEMINI_MODELS_TS, 0L)
        val cached = prefs.getString(PREF_GEMINI_MODELS, "").orEmpty()
        if (!forceRefresh && savedHash == key.hashCode().toString() && cached.isNotBlank() &&
            System.currentTimeMillis() - cachedAt < MODEL_CACHE_TTL_MS
        ) {
            return cached.split("|").filter(String::isNotBlank)
        }

        return try {
            val (code, raw) = getJson(
                "https://generativelanguage.googleapis.com/v1beta/models",
                mapOf("x-goog-api-key" to key)
            )
            if (code !in 200..299) return emptyList()
            val models = JSONObject(raw).optJSONArray("models") ?: return emptyList()
            val available = mutableSetOf<String>()
            for (index in 0 until models.length()) {
                val model = models.optJSONObject(index) ?: continue
                val name = model.optString("name").substringAfterLast('/')
                val methods = model.optJSONArray("supportedGenerationMethods") ?: continue
                if ((0 until methods.length()).any { methods.optString(it) == "generateContent" }) {
                    available.add(name)
                }
            }
            val freeModels = geminiFreeModelPreference.filter { it in available }
            prefs.edit()
                .putString(PREF_GEMINI_MODELS, freeModels.joinToString("|"))
                .putLong(PREF_GEMINI_MODELS_TS, System.currentTimeMillis())
                .putString(PREF_GEMINI_MODELS_KEY, key.hashCode().toString())
                .apply()
            freeModels
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun discoverOpenRouterFreeModels(
        ctx: Context,
        needsVision: Boolean,
        key: String,
        forceRefresh: Boolean = false
    ): List<String> {
        val cacheKey = if (needsVision) PREF_OR_CACHE_VISION else PREF_OR_CACHE_TEXT
        val tsKey = if (needsVision) PREF_OR_CACHE_VISION_TS else PREF_OR_CACHE_TEXT_TS
        val keyHashKey = if (needsVision) PREF_OR_CACHE_VISION_KEY else PREF_OR_CACHE_TEXT_KEY
        val p = ctx.prefs()
        val cachedTs = p.getLong(tsKey, 0L)
        val cachedStr = p.getString(cacheKey, "") ?: ""
        if (!forceRefresh && p.getString(keyHashKey, "") == key.hashCode().toString() &&
            cachedStr.isNotBlank() && System.currentTimeMillis() - cachedTs < MODEL_CACHE_TTL_MS
        ) {
            val list = cachedStr.split("|").filter { it.endsWith(":free", ignoreCase = true) }
            if (list.isNotEmpty()) return list
        }

        return try {
            val auth = mapOf("Authorization" to "Bearer ${key.trim()}")
            var (code, raw) = getJson("https://openrouter.ai/api/v1/models/user", auth)
            if (code == 404 || code == 405) {
                val response = getJson("https://openrouter.ai/api/v1/models", auth)
                code = response.first
                raw = response.second
            }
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
                    .putString(keyHashKey, key.hashCode().toString())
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
        connectTimeoutMs: Int = 60000,
        readTimeoutMs: Int = 60000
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
            connectTimeout = 60000
            readTimeout = 60000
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

    suspend fun checkAllKeys(ctx: Context): List<KeyHealth> = withContext(Dispatchers.IO) {
        AiProviderStore.list(ctx).map { checkProviderHealth(ctx, it) }
    }

    suspend fun checkKeyHealth(ctx: Context, provider: String): KeyHealth = withContext(Dispatchers.IO) {
        val config = AiProviderStore.list(ctx).firstOrNull { it.type.id == provider }
            ?: return@withContext KeyHealth(
                provider,
                KeyState.EMPTY,
                "غير مضاف",
                "أضف المفتاح الأول"
            )
        checkProviderHealth(ctx, config)
    }

    suspend fun checkSavedKeyHealth(ctx: Context, config: SavedAiProvider): KeyHealth =
        withContext(Dispatchers.IO) { checkProviderHealth(ctx, config) }

    private fun checkProviderHealth(ctx: Context, config: SavedAiProvider): KeyHealth {
        val provider = config.type.id
        if (config.key.isBlank()) {
            return KeyHealth(provider, KeyState.EMPTY, "غير مضاف", "أضف المفتاح الأول", config.id)
        }
        return try {
            val (code, body) = when (config.type) {
                AiProviderType.GEMINI -> getJson(
                    "https://generativelanguage.googleapis.com/v1beta/models",
                    mapOf("x-goog-api-key" to config.key)
                ).also { if (it.first in 200..299) discoverGeminiFreeModels(ctx, config.key, true) }
                AiProviderType.OPENROUTER -> getJson(
                    "https://openrouter.ai/api/v1/auth/key",
                    mapOf("Authorization" to "Bearer ${config.key}")
                ).also { if (it.first in 200..299) discoverOpenRouterFreeModels(ctx, false, config.key, true) }
                AiProviderType.OPENAI -> getJson(
                    "https://api.openai.com/v1/models",
                    mapOf("Authorization" to "Bearer ${config.key}")
                )
                AiProviderType.ANTHROPIC -> getJson(
                    "https://api.anthropic.com/v1/models",
                    mapOf("x-api-key" to config.key, "anthropic-version" to "2023-06-01")
                )
                AiProviderType.GROQ -> getJson(
                    "https://api.groq.com/openai/v1/models",
                    mapOf("Authorization" to "Bearer ${config.key}")
                )
                AiProviderType.HUGGING_FACE -> getJson(
                    "https://router.huggingface.co/v1/models",
                    mapOf("Authorization" to "Bearer ${config.key}")
                )
                AiProviderType.CUSTOM -> getJson(
                    customModelsUrl(config.endpoint),
                    mapOf("Authorization" to "Bearer ${config.key}")
                )
            }
            classifyKeyCode(provider, config.id, code, body)
        } catch (_: UnknownHostException) {
            KeyHealth(provider, KeyState.NETWORK, "مشكلة / غلط", "تعذر الاتصال بالشبكة أو بالخادم", config.id)
        } catch (_: SocketTimeoutException) {
            KeyHealth(provider, KeyState.NETWORK, "مشكلة / غلط", "انتهت مهلة الاتصال بالخادم", config.id)
        } catch (e: Exception) {
            KeyHealth(
                provider,
                KeyState.NETWORK,
                "مشكلة / غلط",
                "تعذر فحص المفتاح: ${e.localizedMessage ?: e.javaClass.simpleName}".take(160),
                config.id
            )
        }
    }

    private fun customModelsUrl(endpoint: String): String {
        val base = endpoint.trim().trimEnd('/')
        return when {
            base.endsWith("/models", ignoreCase = true) -> base
            base.endsWith("/v1", ignoreCase = true) -> "$base/models"
            base.endsWith("/chat/completions", ignoreCase = true) ->
                base.removeSuffix("/chat/completions") + "/models"
            else -> "$base/v1/models"
        }
    }

    private fun classifyKeyCode(provider: String, id: String, code: Int, body: String): KeyHealth = when {
        ApiKeyStatusClassifier.fromHttpCode(code) == ApiKeyStatus.WORKING ->
            KeyHealth(provider, KeyState.OK, "شغال", "المفتاح متصل وجاهز", id)
        ApiKeyStatusClassifier.fromHttpCode(code) == ApiKeyStatus.RENEWAL_REQUIRED ->
            KeyHealth(
                provider,
                KeyState.BUSY,
                "منتهي الصلاحية / خلص رصيده",
                "انتهى الرصيد أو حد الطلبات (HTTP $code) — جدّد المفتاح أو زوّد الرصيد.",
                id
            )
        code == 401 || code == 403 ->
            KeyHealth(provider, KeyState.EXPIRED, "مشكلة / غلط", "المفتاح غير صالح أو أُلغي (HTTP $code).", id)
        code in 500..599 ->
            KeyHealth(provider, KeyState.NETWORK, "مشكلة / غلط", "تعذر الاتصال بالمزود مؤقتاً (HTTP $code).", id)
        else -> KeyHealth(
            provider,
            KeyState.EXPIRED,
            "مشكلة / غلط",
            extractErrorMessage(body, code).take(160),
            id
        )
    }
}
