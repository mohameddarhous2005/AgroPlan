package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiProvidersTest {
    @Test
    fun detectsSupportedKeyPrefixesWithoutAmbiguousOpenAiMatches() {
        assertEquals(AiProviderType.GEMINI, AiProviderDetection.detect("AIza-example"))
        assertEquals(AiProviderType.OPENROUTER, AiProviderDetection.detect("sk-or-v1-example"))
        assertEquals(AiProviderType.ANTHROPIC, AiProviderDetection.detect("sk-ant-api03-example"))
        assertEquals(AiProviderType.GROQ, AiProviderDetection.detect("gsk_example"))
        assertEquals(AiProviderType.HUGGING_FACE, AiProviderDetection.detect("hf_example"))
        assertEquals(AiProviderType.OPENAI, AiProviderDetection.detect("sk-proj-example"))
        assertEquals(AiProviderType.OPENAI, AiProviderDetection.detect("sk-generic-example"))
        assertEquals(AiProviderType.CUSTOM, AiProviderDetection.detect("custom-key", "https://api.example.com/v1"))
        assertNull(AiProviderDetection.detect("unknown-key"))
    }

    @Test
    fun classifiesQuotaAndInvalidCredentialsSeparately() {
        assertEquals(ApiKeyStatus.WORKING, ApiKeyStatusClassifier.fromHttpCode(200))
        assertEquals(ApiKeyStatus.RENEWAL_REQUIRED, ApiKeyStatusClassifier.fromHttpCode(402))
        assertEquals(ApiKeyStatus.RENEWAL_REQUIRED, ApiKeyStatusClassifier.fromHttpCode(429))
        assertEquals(ApiKeyStatus.PROBLEM, ApiKeyStatusClassifier.fromHttpCode(401))
        assertEquals(ApiKeyStatus.PROBLEM, ApiKeyStatusClassifier.fromHttpCode(403))
        assertEquals(ApiKeyStatus.PROBLEM, ApiKeyStatusClassifier.fromNetworkFailure())
    }
}
