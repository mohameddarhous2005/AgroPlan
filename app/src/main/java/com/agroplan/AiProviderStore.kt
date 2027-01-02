package com.agroplan

import android.content.Context
import java.net.URI
import java.util.UUID

data class SavedAiProvider(
    val id: String,
    val type: AiProviderType,
    val label: String,
    val key: String,
    val endpoint: String = ""
)

object AiProviderStore {
    private const val IDS = "ai_provider_ids"
    private const val PROVIDER_PREFIX = "ai_provider_"
    private const val LEGACY_GEMINI = "legacy-gemini"
    private const val LEGACY_OPENROUTER = "legacy-openrouter"

    private fun secrets(context: Context) =
        context.getSharedPreferences("ai_secrets", Context.MODE_PRIVATE)

    fun list(context: Context): List<SavedAiProvider> {
        val preferences = secrets(context)
        val ids = preferences.getString(IDS, "").orEmpty().split('|').filter(String::isNotBlank)
        val saved = ids.mapNotNull { id ->
            val type = preferences.getString("${PROVIDER_PREFIX}${id}_type", null)
                ?.let { value -> AiProviderType.entries.firstOrNull { it.id == value } }
                ?: return@mapNotNull null
            val key = preferences.getString("${PROVIDER_PREFIX}${id}_key", "").orEmpty().trim()
            if (key.isBlank()) return@mapNotNull null
            SavedAiProvider(
                id = id,
                type = type,
                label = preferences.getString("${PROVIDER_PREFIX}${id}_label", type.displayName)
                    .orEmpty(),
                key = key,
                endpoint = preferences.getString("${PROVIDER_PREFIX}${id}_endpoint", "").orEmpty()
            )
        }
        return saved + listOfNotNull(
            legacyProvider(context, AiProviderType.GEMINI, LEGACY_GEMINI),
            legacyProvider(context, AiProviderType.OPENROUTER, LEGACY_OPENROUTER)
        ).filterNot { legacy -> saved.any { it.key == legacy.key } }
    }

    fun save(context: Context, key: String, endpoint: String = ""): SavedAiProvider {
        val trimmedKey = key.trim()
        val trimmedEndpoint = endpoint.trim()
        val type = AiProviderDetection.detect(trimmedKey, trimmedEndpoint)
            ?: throw IllegalArgumentException("Unrecognized API key; a custom endpoint is required.")
        val savedEndpoint = if (type == AiProviderType.CUSTOM) validateCustomEndpoint(trimmedEndpoint) else ""
        val preferences = secrets(context)
        val id = UUID.randomUUID().toString()
        val ordinal = list(context).count { it.type == type } + 1
        val label = "${type.displayName} $ordinal"
        val prefix = "$PROVIDER_PREFIX${id}_"
        val ids = preferences.getString(IDS, "").orEmpty().split('|').filter(String::isNotBlank)
        preferences.edit()
            .putString(IDS, (ids + id).joinToString("|"))
            .putString("${prefix}type", type.id)
            .putString("${prefix}label", label)
            .putString("${prefix}key", trimmedKey)
            .putString("${prefix}endpoint", savedEndpoint)
            .apply()
        return SavedAiProvider(id, type, label, trimmedKey, savedEndpoint)
    }

    fun delete(context: Context, id: String) {
        val preferences = secrets(context)
        if (id == LEGACY_GEMINI || id == LEGACY_OPENROUTER) {
            val providerId = id.removePrefix("legacy-")
            val prefix = "ai_labeled_key_${providerId}_"
            preferences.edit().also { editor ->
                preferences.all.keys.filter { it.startsWith(prefix) || it == "ai_key_$providerId" }
                    .forEach(editor::remove)
            }.apply()
            context.prefs().edit()
                .remove("ai_key_$providerId")
                .remove("ai_${providerId}_key_label")
                .apply()
            return
        }
        val ids = preferences.getString(IDS, "").orEmpty().split('|')
            .filter { it.isNotBlank() && it != id }
        val prefix = "$PROVIDER_PREFIX${id}_"
        preferences.edit().also { editor ->
            editor.putString(IDS, ids.joinToString("|"))
            preferences.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        }.apply()
    }

    private fun legacyProvider(
        context: Context,
        type: AiProviderType,
        id: String
    ): SavedAiProvider? {
        val providerId = type.id
        val preferences = secrets(context)
        val label = AiRouter.getKeyLabel(context, providerId)
        val labeledPrefix = "ai_labeled_key_${providerId}_"
        val labeledKey = preferences.all.entries
            .firstOrNull { it.key.startsWith(labeledPrefix) && (it.value as? String).isNullOrBlank().not() }
            ?.value as? String
        val legacyLabeledEntry = context.prefs().all.entries
            .firstOrNull { it.key.startsWith(labeledPrefix) && (it.value as? String).isNullOrBlank().not() }
        val legacyLabeledKey = legacyLabeledEntry?.value as? String
        val legacyPlainKey = context.prefs().getString("ai_key_$providerId", null)
        val key = labeledKey
            ?: legacyLabeledKey
            ?: preferences.getString("ai_key_$providerId", null)
            ?: legacyPlainKey
            ?: return null
        if (key.isBlank()) return null
        if (legacyLabeledKey != null || legacyPlainKey != null) {
            val editor = preferences.edit().putString("ai_key_$providerId", key.trim())
            if (legacyLabeledEntry != null) editor.putString(legacyLabeledEntry.key, key.trim())
            editor.apply()
            context.prefs().edit().also { legacyEditor ->
                legacyLabeledEntry?.let { legacyEditor.remove(it.key) }
                if (legacyPlainKey != null) legacyEditor.remove("ai_key_$providerId")
            }.apply()
        }
        return SavedAiProvider(id, type, label, key.trim())
    }

    private fun validateCustomEndpoint(endpoint: String): String {
        val uri = try {
            URI(endpoint)
        } catch (_: Exception) {
            throw IllegalArgumentException("رابط الخدمة غير صالح.")
        }
        val host = uri.host?.removeSurrounding("[", "]")?.lowercase().orEmpty()
        require(uri.userInfo == null && host.isNotBlank()) { "رابط الخدمة غير صالح." }
        val isLocalHost = host == "localhost" || host.endsWith(".local") || host == "::1" ||
            host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host)
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true) && isLocalHost) {
            "استخدم رابط HTTPS، أو HTTP لخادم محلي فقط."
        }
        return endpoint.trimEnd('/')
    }
}
