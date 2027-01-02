package com.agroplan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiKeySanitizerTest {
    @Test
    fun redactsGeminiAndOpenRouterKeysFromBackupJson() {
        val geminiKey = "AIza0123456789abcdefghij"
        val openRouterKey = "sk-or-v1-0123456789abcdefghijkl"
        val backup = """{"memo":"$geminiKey","provider":"$openRouterKey"}"""

        val sanitized = ApiKeySanitizer.redact(backup, listOf(geminiKey, openRouterKey))

        assertFalse(sanitized.contains(geminiKey))
        assertFalse(sanitized.contains(openRouterKey))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun redactsRecognizedProviderKeysEvenWhenNotListedInPreferences() {
        val backup = """{"gemini":"AIza0123456789abcdefghij","openrouter":"sk-or-v1-0123456789abcdefghijkl"}"""

        val sanitized = ApiKeySanitizer.redact(backup, emptyList())

        assertFalse(sanitized.contains("AIza"))
        assertFalse(sanitized.contains("sk-or-"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun recognizesApiKeyPreferenceNamesForExportFiltering() {
        assertTrue(ApiKeySanitizer.isSecretPreferenceKey("ai_key_gemini"))
        assertTrue(ApiKeySanitizer.isSecretPreferenceKey("ai_labeled_key_openrouter_work"))
        assertTrue(ApiKeySanitizer.isSecretPreferenceKey("ai_provider_123_key"))
        assertFalse(ApiKeySanitizer.isSecretPreferenceKey("ai_selected"))
    }

    @Test
    fun redactsOpenAiAnthropicGroqAndHuggingFaceKeys() {
        val keys = listOf(
            "sk-proj-0123456789abcdefghijklmnop",
            "sk-ant-api03-0123456789abcdefghijklmnop",
            "gsk_0123456789abcdefghijklmnop",
            "hf_0123456789abcdefghijklmnop"
        )

        val sanitized = ApiKeySanitizer.redact(keys.joinToString("|"), emptyList())

        keys.forEach { assertFalse(sanitized.contains(it)) }
        assertEquals(4, Regex("\\[REDACTED]").findAll(sanitized).count())
    }
}
