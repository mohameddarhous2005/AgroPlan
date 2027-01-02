package com.agroplan

enum class AiProviderType(val id: String, val displayName: String) {
    GEMINI("gemini", "Gemini"),
    OPENROUTER("openrouter", "OpenRouter"),
    OPENAI("openai", "OpenAI"),
    ANTHROPIC("anthropic", "Anthropic / Claude"),
    GROQ("groq", "Groq"),
    HUGGING_FACE("huggingface", "Hugging Face"),
    CUSTOM("custom", "OpenAI-compatible")
}

object AiProviderDetection {
    fun detect(key: String, endpoint: String = ""): AiProviderType? {
        val value = key.trim()
        return when {
            value.startsWith("AIza", ignoreCase = true) -> AiProviderType.GEMINI
            value.startsWith("sk-or-", ignoreCase = true) -> AiProviderType.OPENROUTER
            value.startsWith("sk-ant-", ignoreCase = true) -> AiProviderType.ANTHROPIC
            value.startsWith("gsk_", ignoreCase = true) -> AiProviderType.GROQ
            value.startsWith("hf_", ignoreCase = true) -> AiProviderType.HUGGING_FACE
            value.startsWith("sk-proj-", ignoreCase = true) ||
                value.startsWith("sk-", ignoreCase = true) -> AiProviderType.OPENAI
            value.isNotBlank() && endpoint.isNotBlank() -> AiProviderType.CUSTOM
            else -> null
        }
    }
}

enum class ApiKeyStatus { WORKING, RENEWAL_REQUIRED, PROBLEM }

object ApiKeyStatusClassifier {
    fun fromHttpCode(code: Int): ApiKeyStatus = when (code) {
        in 200..299 -> ApiKeyStatus.WORKING
        402, 429 -> ApiKeyStatus.RENEWAL_REQUIRED
        else -> ApiKeyStatus.PROBLEM
    }

    fun fromNetworkFailure(): ApiKeyStatus = ApiKeyStatus.PROBLEM
}
