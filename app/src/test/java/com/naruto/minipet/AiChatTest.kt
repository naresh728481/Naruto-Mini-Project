package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test

class AiChatTest {
    @Test
    fun providersExposeOfficialBaseUrlsAndGeminiEndpoints() {
        assertEquals("https://integrate.api.nvidia.com/v1", AiProvider.NVIDIA.defaultBaseUrl)
        assertEquals("https://api.groq.com/openai/v1", AiProvider.GROQ.defaultBaseUrl)
        assertEquals("https://api.openai.com/v1", AiProvider.OPENAI.defaultBaseUrl)
        assertEquals("https://generativelanguage.googleapis.com/v1beta", AiProvider.GEMINI.defaultBaseUrl)

        assertEquals(
            "https://api.groq.com/openai/v1/chat/completions",
            AiProtocol.chatEndpoint(AiProvider.GROQ, AiProvider.GROQ.defaultBaseUrl, "openai/gpt-oss-20b", false)
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            AiProtocol.chatEndpoint(AiProvider.GEMINI, AiProvider.GEMINI.defaultBaseUrl, "models/gemini-2.5-flash", false)
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            AiProtocol.chatEndpoint(AiProvider.GEMINI, AiProvider.GEMINI.defaultBaseUrl, "gemini-2.5-flash", true)
        )
    }

    @Test
    fun baseUrlNormalizationAndHttpsValidationWorkCleanly() {
        assertEquals("https://integrate.api.nvidia.com/v1", AiProtocol.normalizeBaseUrl("https://integrate.api.nvidia.com/v1/"))
        assertEquals("https://api.groq.com/openai/v1", AiProtocol.normalizeBaseUrl("https://api.groq.com/openai/v1/chat/completions"))
        assertEquals("https://api.custom.dev/v1", AiProtocol.normalizeBaseUrl("https://api.custom.dev/v1/models"))

        val (validUrl, validErr) = AiProtocol.resolveBaseUrl(AiProvider.CUSTOM, "https://openrouter.ai/api/v1/")
        assertEquals("https://openrouter.ai/api/v1", validUrl)
        assertNull(validErr)

        val (httpUrl, httpErr) = AiProtocol.resolveBaseUrl(AiProvider.CUSTOM, "http://example.com/v1")
        assertNull(httpUrl)
        assertNotNull(httpErr)

        val (emptyUrl, emptyErr) = AiProtocol.resolveBaseUrl(AiProvider.CUSTOM, "   ")
        assertNull(emptyUrl)
        assertNotNull(emptyErr)
    }

    @Test
    fun keyPrefixDetectionWarnsOnAllProviderMismatches() {
        assertEquals(AiProvider.NVIDIA, AiProtocol.detectKeyProvider("nvapi-test-123456"))
        assertEquals(AiProvider.GROQ, AiProtocol.detectKeyProvider("gsk_test_123456"))
        assertEquals(AiProvider.GROQ, AiProtocol.detectKeyProvider("gsk-test-123456"))
        assertEquals(AiProvider.GEMINI, AiProtocol.detectKeyProvider("AIzaSyTestKey12345678"))
        assertEquals(AiProvider.OPENAI, AiProtocol.detectKeyProvider("sk-proj-test12345678"))

        assertNull(AiProtocol.providerMismatchWarning(AiProvider.NVIDIA, "nvapi-abc"))
        assertNull(AiProtocol.providerMismatchWarning(AiProvider.GROQ, "gsk_abc"))
        assertNull(AiProtocol.providerMismatchWarning(AiProvider.GEMINI, "AIzaSyAbc123"))
        assertNull(AiProtocol.providerMismatchWarning(AiProvider.OPENAI, "sk-abc"))

        assertNotNull(AiProtocol.providerMismatchWarning(AiProvider.NVIDIA, "gsk_abc"))
        assertNotNull(AiProtocol.providerMismatchWarning(AiProvider.GROQ, "nvapi-abc"))
        assertNotNull(AiProtocol.providerMismatchWarning(AiProvider.GEMINI, "nvapi-abc"))
        assertNotNull(AiProtocol.providerMismatchWarning(AiProvider.CUSTOM, "gsk_abc"))
    }

    @Test
    fun modelOrderingFiltersNonChatAndPrioritizesGptOss20b() {
        val ordered = AiProtocol.orderModels(
            listOf(
                "nvidia/embed-qa-4",
                "nvidia/nvclip",
                "llama-3.3-70b-versatile",
                "openai/gpt-oss-20b",
                "whisper-large-v3",
                "llama-3.3-70b-versatile"
            )
        )
        assertEquals(listOf("openai/gpt-oss-20b", "llama-3.3-70b-versatile"), ordered)
        assertEquals("openai/gpt-oss-20b", AiProtocol.pickSuggestedModel(ordered))
    }

    @Test
    fun secretRedactionStripsEveryKnownKeyFormat() {
        val fakeKey = "nvapi-secret1234567890"
        val sanitized = AiProtocol.redactSecrets(
            "Err $fakeKey Bearer gsk_9876543210 x-goog-api-key: AIzaSy1234567890abc sk-1234567890abcdef",
            fakeKey
        )
        assertFalse(sanitized.contains("secret1234567890"))
        assertFalse(sanitized.contains("9876543210"))
        assertFalse(sanitized.contains("AIzaSy1234567890"))
        assertFalse(sanitized.contains("1234567890abcdef"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun languagePromptsAndHindiAutoDetectionWork() {
        val hiPrompt = AiProtocol.buildSystemPrompt("Naruto", "upbeat", AiLanguage.HINDI, compactBubble = false)
        assertTrue(hiPrompt.contains("Devanagari"))
        assertTrue(hiPrompt.contains("Naruto"))

        val autoDevanagari = AiProtocol.buildSystemPrompt("Naruto", "upbeat", AiLanguage.AUTO, question = "नमस्ते कैसे हो")
        assertTrue(autoDevanagari.contains("Hindi Devanagari"))

        val enPrompt = AiProtocol.buildSystemPrompt("Sasuke", null, AiLanguage.ENGLISH)
        assertTrue(enPrompt.contains("English"))
        assertFalse(enPrompt.contains("Personality:"))
    }

    @Test
    fun legacyMigrationAndProviderConfigHelpersWorkOnJvm() {
        val legacy = listOf(
            AiChatEntry(1L, 1700000000000L, "Edward Elric", "openai/gpt-oss-20b", "Hello?", "Fullmetal greeting!")
        )
        val convs = AiConversationStore.migrateLegacyEntries(legacy)
        assertEquals(1, convs.size)
        assertEquals("Edward Elric", convs[0].character)
        assertEquals(2, convs[0].messages.size)
        assertEquals("user", convs[0].messages[0].role)
        assertEquals("assistant", convs[0].messages[1].role)

        val title = AiConversationStore.buildTitleFromQuestion(
            "Explain relativity cleanly in simple words please right now",
            "Gojo"
        )
        assertTrue(title.endsWith("…"))
        assertTrue(title.length <= 42)
        assertTrue(AiChatHistory.decodeList("").isEmpty())
        assertTrue(AiChatHistory.formatTime(1700000000000L).isNotBlank())
    }
}
