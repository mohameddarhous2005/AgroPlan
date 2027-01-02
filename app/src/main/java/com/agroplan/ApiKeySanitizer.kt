package com.agroplan

object ApiKeySanitizer {
    fun isSecretPreferenceKey(key: String): Boolean {
        val normalized = key.lowercase().filter(Char::isLetterOrDigit)
        return normalized.startsWith("ailabeledkey") ||
            normalized.startsWith("aikey") ||
            normalized.contains("apikey") ||
            normalized.contains("geminikey") ||
            normalized.contains("openrouterkey") ||
            normalized.startsWith("aiprovider") && normalized.endsWith("key") ||
            normalized.contains("huggingfacekey") ||
            normalized.contains("anthropickey") ||
            normalized.contains("groqkey")
    }

    fun redact(value: String, secrets: Collection<String>): String {
        var clean = value
        secrets.filter(String::isNotBlank).distinct().sortedByDescending { it.length }
            .forEach { secret -> clean = clean.replace(secret, "[REDACTED]") }
        return clean.replace(
            Regex(
                "(?i)AIza[0-9A-Za-z_-]{20,}|" +
                    "sk-or-(?:v1-)?[0-9A-Za-z_-]{20,}|" +
                    "sk-(?:ant-[0-9A-Za-z_-]{16,}|proj-[0-9A-Za-z_-]{16,}|[0-9A-Za-z_-]{24,})|" +
                    "gsk_[0-9A-Za-z_-]{20,}|hf_[0-9A-Za-z_-]{20,}"
            ),
            "[REDACTED]"
        )
    }
}
