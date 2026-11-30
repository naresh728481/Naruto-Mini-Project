package com.naruto.minipet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLException

internal enum class AiProvider(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val keyHint: String,
    val supportsNativeGemini: Boolean = false
) {
    NVIDIA(
        id = "nvidia",
        displayName = "NVIDIA NIM",
        defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
        keyHint = "nvapi-..."
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        keyHint = "gsk_... or gsk-..."
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        keyHint = "sk-..."
    ),
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        keyHint = "AIza...",
        supportsNativeGemini = true
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom (OpenAI-compatible)",
        defaultBaseUrl = "",
        keyHint = "API key"
    );

    companion object {
        fun from(raw: String?): AiProvider {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) ||
                    it.name.equals(cleaned, ignoreCase = true) ||
                    it.displayName.equals(cleaned, ignoreCase = true)
            } ?: NVIDIA
        }
    }
}

internal enum class AiLanguage(val id: String, val label: String, val shortLabel: String) {
    AUTO("auto", "Auto-match", "Auto"),
    ENGLISH("en", "English", "EN"),
    HINDI("hi", "हिन्दी (Hindi)", "HI");

    companion object {
        fun from(raw: String?): AiLanguage =
            entries.firstOrNull {
                it.id.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true) ||
                    it.label.equals(raw?.trim(), ignoreCase = true)
            } ?: AUTO
    }
}

internal data class AiProviderConfig(
    val id: String,
    val name: String,
    val provider: AiProvider,
    val baseUrl: String,
    val defaultModel: String = "",
    val cachedModels: List<String> = emptyList()
)

internal class AiCancelToken {
    private val cancelled = AtomicBoolean(false)
    private val activeConn = AtomicReference<HttpURLConnection?>(null)

    val isCancelled: Boolean get() = cancelled.get()

    fun attach(conn: HttpURLConnection) {
        if (cancelled.get()) {
            runCatching { conn.disconnect() }
        } else {
            activeConn.set(conn)
        }
    }

    fun clear() {
        activeConn.set(null)
    }

    fun cancel() {
        cancelled.set(true)
        runCatching { activeConn.getAndSet(null)?.disconnect() }
    }
}

internal data class AiReply(
    val ok: Boolean,
    val text: String,
    val modelUsed: String = "",
    val providerName: String = "",
    val cancelled: Boolean = false
)

internal data class AiModelsResult(
    val ok: Boolean,
    val models: List<String>,
    val message: String,
    val suggestedModel: String? = null
)

internal data class AiChatEntry(
    val id: Long,
    val timestamp: Long,
    val character: String,
    val model: String,
    val question: String,
    val answer: String
)

internal data class AiChatMessage(
    val id: Long,
    val role: String, // "user" or "assistant"
    val text: String,
    val timestamp: Long,
    val character: String = "",
    val model: String = "",
    val isError: Boolean = false
)

internal data class AiConversation(
    val id: String,
    val title: String,
    val character: String,
    val updatedAt: Long,
    val messages: List<AiChatMessage>
)

/**
 * Pure protocol, multi-adapter JSON/SSE formatting, URL validation, model discovery,
 * language instructions, and API key prefix helpers (fully JVM-testable).
 */
internal object AiProtocol {
    const val SUGGESTED_MODEL = "openai/gpt-oss-20b"

    fun normalizeBaseUrl(raw: String): String {
        var url = raw.trim().trimEnd('/')
        for (suffix in listOf("/chat/completions", "/models", ":generateContent", ":streamGenerateContent")) {
            if (url.endsWith(suffix, ignoreCase = true)) {
                url = url.dropLast(suffix.length).trimEnd('/')
            }
        }
        return url
    }

    fun resolveBaseUrl(provider: AiProvider, customUrl: String?): Pair<String?, String?> {
        val raw = when {
            !customUrl.isNullOrBlank() -> customUrl
            provider.defaultBaseUrl.isNotEmpty() -> provider.defaultBaseUrl
            else -> ""
        }
        val normalized = normalizeBaseUrl(raw)
        if (normalized.isEmpty()) {
            return null to "Enter a Base URL starting with https:// for ${provider.displayName}."
        }
        if (normalized.startsWith("http://", ignoreCase = true)) {
            return null to "Base URL must use https:// (cleartext http:// is disabled for security)."
        }
        if (!normalized.startsWith("https://", ignoreCase = true)) {
            return null to "Base URL must start with https:// (for example https://api.openai.com/v1)."
        }
        val hostPart = normalized.substringAfter("://").substringBefore('/')
        if (hostPart.isBlank() || hostPart.contains(' ')) {
            return null to "Base URL host looks invalid. Check the URL in AI Providers."
        }
        return normalized to null
    }

    fun modelsEndpoint(provider: AiProvider, baseUrl: String): String {
        val base = normalizeBaseUrl(baseUrl)
        return "$base/models"
    }

    fun chatEndpoint(provider: AiProvider, baseUrl: String, model: String, streaming: Boolean): String {
        val base = normalizeBaseUrl(baseUrl)
        return if (provider.supportsNativeGemini) {
            val cleanModel = model.trim().removePrefix("models/")
            if (streaming) "$base/models/$cleanModel:streamGenerateContent?alt=sse"
            else "$base/models/$cleanModel:generateContent"
        } else {
            "$base/chat/completions"
        }
    }

    /** Detects provider strictly from well-known API key prefixes without ever logging secrets. */
    fun detectKeyProvider(rawKey: String?): AiProvider? {
        val key = rawKey?.trim().orEmpty()
        return when {
            key.startsWith("nvapi-") -> AiProvider.NVIDIA
            key.startsWith("gsk-") || key.startsWith("gsk_") -> AiProvider.GROQ
            key.startsWith("AIza") -> AiProvider.GEMINI
            key.startsWith("sk-") -> AiProvider.OPENAI
            else -> null
        }
    }

    fun providerMismatchWarning(selected: AiProvider, rawKey: String?): String? {
        val detected = detectKeyProvider(rawKey) ?: return null
        return when {
            selected == detected -> null
            selected == AiProvider.CUSTOM ->
                "This key uses ${detected.displayName}'s prefix. Make sure your Custom base URL matches ${detected.displayName}, or choose ${detected.displayName}."
            selected == AiProvider.OPENAI && detected == AiProvider.NVIDIA ->
                "API key starts with nvapi- (NVIDIA NIM), while provider is set to OpenAI."
            selected == AiProvider.OPENAI && detected == AiProvider.GROQ ->
                "API key starts with a Groq prefix (gsk), while provider is set to OpenAI."
            detected == AiProvider.OPENAI ->
                "API key starts with sk- (OpenAI-style key), while provider is set to ${selected.displayName}."
            else ->
                "API key prefix belongs to ${detected.displayName}, while provider is set to ${selected.displayName}."
        }
    }

    fun isNonChatModel(modelId: String): Boolean {
        val lower = modelId.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return true
        return listOf(
            "embed", "nvclip", "clip", "rerank", "whisper", "tts",
            "guard", "content-safety", "shield", "translate", "ocr", "imagen", "veo", "aqa"
        ).any { it in lower }
    }

    fun isDeprecatedModelId(modelId: String): Boolean {
        val cleaned = modelId.trim()
        return cleaned.isEmpty() ||
            cleaned == "meta/llama-3.1-8b-instruct" ||
            cleaned == "nvidia/llama-3.1-nemotron-70b-instruct" ||
            cleaned == "mistralai/mistral-7b-instruct-v0.3"
    }

    fun orderModels(ids: Iterable<String>): List<String> {
        val distinct = ids.map { it.trim().removePrefix("models/") }.filter { it.isNotEmpty() }.distinct()
        if (distinct.isEmpty()) return emptyList()
        val chatOnly = distinct.filterNot(::isNonChatModel)
        val pool = if (chatOnly.isNotEmpty()) chatOnly else distinct
        val suggested = pool.firstOrNull { it.equals(SUGGESTED_MODEL, ignoreCase = true) }
        val rest = pool.filterNot { it.equals(SUGGESTED_MODEL, ignoreCase = true) }.sorted()
        return if (suggested != null) listOf(suggested) + rest else rest
    }

    fun pickSuggestedModel(models: List<String>): String? {
        if (models.isEmpty()) return null
        models.firstOrNull { it.equals(SUGGESTED_MODEL, ignoreCase = true) }?.let { return it }
        models.firstOrNull { it.contains("gemini-2.5-flash", ignoreCase = true) }?.let { return it }
        models.firstOrNull { it.contains("gpt-4o-mini", ignoreCase = true) }?.let { return it }
        return models.firstOrNull { !isNonChatModel(it) } ?: models.first()
    }

    fun parseModelsJson(provider: AiProvider, rawJson: String): List<String> {
        val root = JSONObject(rawJson)
        val err = root.optJSONObject("error")
        if (err != null && !err.isNull("message")) {
            throw IllegalStateException(err.optString("message", "Provider returned an error."))
        }
        if (provider.supportsNativeGemini) {
            val models = root.optJSONArray("models")
                ?: throw IllegalStateException("Gemini /models response missing `models` array.")
            val ids = mutableListOf<String>()
            for (i in 0 until models.length()) {
                val item = models.optJSONObject(i) ?: continue
                val methods = item.optJSONArray("supportedGenerationMethods")
                if (methods != null) {
                    val supportsGen = (0 until methods.length()).any {
                        methods.optString(it) == "generateContent"
                    }
                    if (!supportsGen) continue
                }
                val name = item.optString("name", "").trim().removePrefix("models/")
                if (name.isNotEmpty()) ids += name
            }
            return orderModels(ids)
        }
        val array = root.optJSONArray("data") ?: root.optJSONArray("models")
            ?: throw IllegalStateException("Response did not include a models list (`data`).")
        val ids = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.has("active") && !item.optBoolean("active", true)) continue
            val id = if (item.isNull("id")) "" else item.optString("id", "").trim()
            if (id.isNotEmpty()) ids += id
        }
        return orderModels(ids)
    }

    fun languageInstruction(language: AiLanguage, question: String = ""): String = when (language) {
        AiLanguage.HINDI ->
            "Always reply in natural Hindi (Devanagari script) while staying completely in character."
        AiLanguage.ENGLISH ->
            "Always reply in clear natural English while staying completely in character."
        AiLanguage.AUTO -> {
            val hasDevanagari = question.any { it in '\u0900'..'\u097F' }
            if (hasDevanagari) {
                "Reply in the exact same language and script as the user's message (Hindi Devanagari) while staying in character."
            } else {
                "Automatically match the user's language (English, Hindi, or Hinglish) naturally while staying in character."
            }
        }
    }

    fun buildSystemPrompt(
        characterName: String,
        characterPersona: String?,
        language: AiLanguage = AiLanguage.AUTO,
        compactBubble: Boolean = true,
        question: String = ""
    ): String {
        val personaClause = if (!characterPersona.isNullOrBlank()) {
            "You are $characterName, an anime mini pet companion. Personality: $characterPersona. "
        } else {
            "You are $characterName, a helpful anime mini pet companion. "
        }
        val lengthClause = if (compactBubble) {
            "Reply in plain text only (no markdown tables) in 1 to 3 concise sentences so it fits a small floating bubble. "
        } else {
            "Give helpful, clear, engaging answers tailored to the conversation. Keep tone natural and concise unless the user asks for detail. "
        }
        return personaClause + lengthClause + languageInstruction(language, question)
    }

    fun buildOpenAiRequestJson(
        model: String,
        characterName: String,
        characterPersona: String?,
        history: List<AiChatMessage>,
        question: String,
        language: AiLanguage = AiLanguage.AUTO,
        compactBubble: Boolean = true,
        stream: Boolean = false
    ): String {
        val resolvedModel = model.trim()
        require(resolvedModel.isNotEmpty()) { "Select or refresh an AI model before sending." }
        val messages = JSONArray()
        messages.put(
            JSONObject()
                .put("role", "system")
                .put("content", buildSystemPrompt(characterName, characterPersona, language, compactBubble, question))
        )
        history.filter { !it.isError && it.text.isNotBlank() }.takeLast(12).forEach { msg ->
            val role = if (msg.role == "assistant") "assistant" else "user"
            messages.put(JSONObject().put("role", role).put("content", msg.text))
        }
        if (history.lastOrNull()?.role != "user" || history.lastOrNull()?.text?.trim() != question.trim()) {
            messages.put(JSONObject().put("role", "user").put("content", question.trim()))
        }
        return JSONObject()
            .put("model", resolvedModel)
            .put("messages", messages)
            .put("temperature", 0.65)
            .put("max_tokens", if (compactBubble) 512 else 1400)
            .put("stream", stream)
            .toString()
    }

    fun buildGeminiRequestJson(
        characterName: String,
        characterPersona: String?,
        history: List<AiChatMessage>,
        question: String,
        language: AiLanguage = AiLanguage.AUTO,
        compactBubble: Boolean = true
    ): String {
        val sys = JSONObject().put(
            "parts",
            JSONArray().put(
                JSONObject().put(
                    "text",
                    buildSystemPrompt(characterName, characterPersona, language, compactBubble, question)
                )
            )
        )
        val contents = JSONArray()
        history.filter { !it.isError && it.text.isNotBlank() }.takeLast(12).forEach { msg ->
            val role = if (msg.role == "assistant") "model" else "user"
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            )
        }
        if (history.lastOrNull()?.role != "user" || history.lastOrNull()?.text?.trim() != question.trim()) {
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", question.trim())))
            )
        }
        val genCfg = JSONObject()
            .put("temperature", 0.65)
            .put("maxOutputTokens", if (compactBubble) 512 else 1400)
        return JSONObject()
            .put("systemInstruction", sys)
            .put("contents", contents)
            .put("generationConfig", genCfg)
            .toString()
    }

    fun stripThinkTags(text: String): String {
        var cleaned = text.replace(Regex("(?is)<think>.*?</think>"), "")
        val openIdx = cleaned.indexOf("<think>", ignoreCase = true)
        if (openIdx >= 0) cleaned = cleaned.substring(0, openIdx)
        return cleaned
    }

    fun parseOpenAiReplyJson(rawJson: String, providerName: String = "AI provider"): String {
        val root = JSONObject(rawJson)
        val error = root.optJSONObject("error")
        if (error != null) {
            val msg = if (error.isNull("message")) "$providerName error" else error.optString("message", "$providerName error")
            throw IllegalStateException(msg)
        }
        val choices = root.optJSONArray("choices") ?: error("No choices returned by $providerName.")
        require(choices.length() > 0) { "Empty response from $providerName." }
        val message = choices.getJSONObject(0).optJSONObject("message")
            ?: error("Missing message in $providerName response.")
        val rawContent = if (message.isNull("content")) "" else message.optString("content", "")
        val stripped = stripThinkTags(rawContent).trim()
        require(stripped.isNotEmpty()) {
            "Empty reply text returned by $providerName (check that the selected model supports text chat)."
        }
        return stripped
    }

    fun parseGeminiReplyJson(rawJson: String): String {
        val root = JSONObject(rawJson)
        val error = root.optJSONObject("error")
        if (error != null) {
            throw IllegalStateException(error.optString("message", "Google Gemini error"))
        }
        val candidates = root.optJSONArray("candidates") ?: error("No candidates returned by Google Gemini.")
        require(candidates.length() > 0) { "Empty response from Google Gemini." }
        val content = candidates.getJSONObject(0).optJSONObject("content")
            ?: error("Missing content in Google Gemini response.")
        val parts = content.optJSONArray("parts") ?: error("Missing reply parts from Google Gemini.")
        val text = buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (!part.optBoolean("thought", false) && !part.isNull("text")) {
                    append(part.optString("text", ""))
                }
            }
        }.trim()
        require(text.isNotEmpty()) { "Empty reply text returned by Google Gemini." }
        return text
    }

    fun extractSseDelta(provider: AiProvider, dataJson: String): String? {
        if (dataJson.isBlank() || dataJson == "[DONE]") return null
        val root = JSONObject(dataJson)
        val err = root.optJSONObject("error")
        if (err != null && !err.isNull("message")) {
            throw IllegalStateException(err.optString("message", "${provider.displayName} streaming error"))
        }
        if (provider.supportsNativeGemini) {
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return null
            return buildString {
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (!p.optBoolean("thought", false) && !p.isNull("text")) {
                        append(p.optString("text", ""))
                    }
                }
            }.takeIf { it.isNotEmpty() }
        }
        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val choice = choices.getJSONObject(0)
        val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return null
        return if (delta.isNull("content")) null else delta.optString("content", "")
    }

    fun parseErrorMessage(body: String): String? = runCatching {
        val root = JSONObject(body)
        val errObj = root.optJSONObject("error")
        when {
            errObj != null && !errObj.isNull("message") -> errObj.optString("message").trim().takeIf { it.isNotEmpty() }
            !root.isNull("detail") -> root.optString("detail").trim().takeIf { it.isNotEmpty() }
            !root.isNull("message") -> root.optString("message").trim().takeIf { it.isNotEmpty() }
            else -> null
        }
    }.getOrNull()

    fun formatHttpError(
        code: Int,
        body: String,
        provider: AiProvider,
        mismatchWarning: String?
    ): String {
        val serverMsg = redactSecrets(parseErrorMessage(body).orEmpty(), null)
        return when (code) {
            401, 403 -> {
                val base = "Authentication failed for ${provider.displayName} (HTTP $code)."
                when {
                    mismatchWarning != null -> "$base $mismatchWarning"
                    serverMsg.isNotEmpty() -> "$base $serverMsg"
                    else -> "$base Verify your API key."
                }
            }
            404 -> {
                val detail = if (serverMsg.isNotEmpty()) " ($serverMsg)" else ""
                "Model or endpoint not found on ${provider.displayName} (HTTP 404)$detail. Refresh models or check Base URL."
            }
            429 -> "Rate limit reached on ${provider.displayName} (HTTP 429). Wait a moment and try again."
            else -> if (serverMsg.isNotEmpty()) {
                "${provider.displayName} returned HTTP $code: $serverMsg"
            } else {
                "${provider.displayName} returned HTTP $code."
            }
        }
    }

    fun redactSecrets(text: String, rawKey: String?): String {
        var sanitized = text
        val key = rawKey?.trim().orEmpty()
        if (key.length >= 6) {
            sanitized = sanitized.replace(key, "[REDACTED]")
        }
        sanitized = sanitized.replace(Regex("Bearer\\s+[A-Za-z0-9._-]+"), "Bearer [REDACTED]")
        sanitized = sanitized.replace(Regex("x-goog-api-key[:=]\\s*\\S+"), "x-goog-api-key=[REDACTED]")
        sanitized = sanitized.replace(Regex("nvapi-[A-Za-z0-9_-]{6,}"), "nvapi-[REDACTED]")
        sanitized = sanitized.replace(Regex("gsk[_-][A-Za-z0-9_-]{6,}"), "gsk-[REDACTED]")
        sanitized = sanitized.replace(Regex("AIza[A-Za-z0-9_-]{8,}"), "AIza[REDACTED]")
        sanitized = sanitized.replace(Regex("sk-[A-Za-z0-9_-]{12,}"), "sk-[REDACTED]")
        return sanitized
    }
}

/**
 * Encrypted Android Keystore storage supporting both per-provider keys (`cfg_<id>`)
 * and seamless fallback/migration from the legacy primary key slot. Never logged or exported.
 */
internal object AiCredentialStore {
    private const val PREFS = "naruto_pet_secrets"
    private const val KEY_ALIAS = "naruto_pet_nvidia_key_v1"
    private const val FIELD_CIPHER = "nvidia_api_key_enc"
    private const val FIELD_IV = "nvidia_api_key_iv"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun cipherField(configId: String?) = if (configId.isNullOrBlank()) FIELD_CIPHER else "ai_key_enc_$configId"
    private fun ivField(configId: String?) = if (configId.isNullOrBlank()) FIELD_IV else "ai_key_iv_$configId"

    fun hasKey(c: Context, configId: String? = null): Boolean = !loadKey(c, configId).isNullOrBlank()

    fun saveKey(c: Context, rawKey: String, configId: String? = null) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            clearKey(c, configId)
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val ct = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
        val editor = prefs(c).edit()
            .putString(ivField(configId), Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(cipherField(configId), Base64.encodeToString(ct, Base64.NO_WRAP))
        if (configId.isNullOrBlank()) {
            editor.putString(FIELD_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putString(FIELD_CIPHER, Base64.encodeToString(ct, Base64.NO_WRAP))
        }
        editor.apply()
    }

    fun loadKey(c: Context, configId: String? = null): String? {
        val sp = prefs(c)
        decryptField(sp.getString(ivField(configId), null), sp.getString(cipherField(configId), null))?.let { return it }
        if (!configId.isNullOrBlank()) {
            val active = AiProviderStore.getById(c, configId)
            if (active == null || configId == AiProviderStore.LEGACY_DEFAULT_ID) {
                return decryptField(sp.getString(FIELD_IV, null), sp.getString(FIELD_CIPHER, null))
            }
        } else {
            // Also check active provider config if legacy field isn't set
            val activeId = AiProviderStore.activeConfig(c).id
            decryptField(sp.getString(ivField(activeId), null), sp.getString(cipherField(activeId), null))?.let { return it }
            return decryptField(sp.getString(FIELD_IV, null), sp.getString(FIELD_CIPHER, null))
        }
        return null
    }

    fun clearKey(c: Context, configId: String? = null) {
        prefs(c).edit()
            .remove(ivField(configId))
            .remove(cipherField(configId))
            .apply()
    }

    private fun decryptField(ivB64: String?, ctB64: String?): String? {
        if (ivB64.isNullOrEmpty() || ctB64.isNullOrEmpty()) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
            String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun maskRaw(key: String?): String {
        val cleaned = key?.trim().orEmpty()
        if (cleaned.isEmpty()) return "Not configured"
        if (cleaned.length <= 8) return "Configured (••••)"
        return "${cleaned.take(6)}••••${cleaned.takeLast(4)}"
    }

    fun maskedPreview(c: Context, configId: String? = null): String = maskRaw(loadKey(c, configId))

    fun maskedKey(c: Context): String = maskedPreview(c)

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}

/** Local multi-provider configuration store (metadata only; credentials remain in AiCredentialStore). */
internal object AiProviderStore {
    const val LEGACY_DEFAULT_ID = "default_provider"
    private const val FILE_NAME = "ai_providers.json"

    private fun file(c: Context) = File(c.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    fun listConfigs(c: Context): List<AiProviderConfig> {
        val target = file(c)
        if (target.isFile) {
            val parsed = runCatching {
                decodeState(AtomicFile(target).openRead().bufferedReader().use { it.readText() }).second
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        val cfg = PetConfig(c)
        val provider = AiProvider.from(cfg.str("aiProvider", AiProvider.NVIDIA.id))
        val base = if (provider == AiProvider.CUSTOM) cfg.str("aiCustomBaseUrl", "") else provider.defaultBaseUrl
        val model = AiClient.legacyActiveModel(cfg, provider)
        val cached = AiClient.legacyCachedModels(cfg, provider)
        val initial = AiProviderConfig(
            id = LEGACY_DEFAULT_ID,
            name = provider.displayName,
            provider = provider,
            baseUrl = base,
            defaultModel = model,
            cachedModels = cached
        )
        saveState(c, initial.id, listOf(initial))
        // Copy legacy key under configId if present so future edits stay isolated.
        val legacyKey = runCatching {
            val sp = c.applicationContext.getSharedPreferences("naruto_pet_secrets", Context.MODE_PRIVATE)
            val iv = sp.getString("nvidia_api_key_iv", null)
            val ct = sp.getString("nvidia_api_key_enc", null)
            if (!iv.isNullOrEmpty() && !ct.isNullOrEmpty()) AiCredentialStore.loadKey(c, LEGACY_DEFAULT_ID) else null
        }.getOrNull()
        if (!legacyKey.isNullOrBlank()) {
            AiCredentialStore.saveKey(c, legacyKey, LEGACY_DEFAULT_ID)
        }
        return listOf(initial)
    }

    @Synchronized
    fun getById(c: Context, id: String): AiProviderConfig? {
        val target = file(c)
        if (!target.isFile) return null
        return runCatching {
            decodeState(AtomicFile(target).openRead().bufferedReader().use { it.readText() }).second.firstOrNull { it.id == id }
        }.getOrNull()
    }

    @Synchronized
    fun activeId(c: Context): String {
        val target = file(c)
        if (target.isFile) {
            val active = runCatching {
                decodeState(AtomicFile(target).openRead().bufferedReader().use { it.readText() }).first
            }.getOrNull()
            val list = listConfigs(c)
            if (!active.isNullOrBlank() && list.any { it.id == active }) return active
            return list.first().id
        }
        return listConfigs(c).first().id
    }

    @Synchronized
    fun activeConfig(c: Context): AiProviderConfig {
        val list = listConfigs(c)
        val id = activeId(c)
        return list.firstOrNull { it.id == id } ?: list.first()
    }

    @Synchronized
    fun setActive(c: Context, configId: String) {
        val list = listConfigs(c)
        if (list.any { it.id == configId }) {
            saveState(c, configId, list)
            syncSummaryToPetConfig(c, list.first { it.id == configId })
        }
    }

    @Synchronized
    fun upsert(c: Context, config: AiProviderConfig, newRawKey: String? = null, makeActive: Boolean = false): AiProviderConfig {
        val list = listConfigs(c).toMutableList()
        val id = config.id.ifBlank { UUID.randomUUID().toString() }
        val normalized = config.copy(
            id = id,
            name = config.name.trim().ifEmpty { config.provider.displayName },
            baseUrl = AiProtocol.normalizeBaseUrl(config.baseUrl.ifBlank { config.provider.defaultBaseUrl }),
            defaultModel = config.defaultModel.trim(),
            cachedModels = AiProtocol.orderModels(config.cachedModels)
        )
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) list[idx] = normalized else list.add(normalized)
        if (newRawKey != null) {
            AiCredentialStore.saveKey(c, newRawKey, id)
        }
        val active = if (makeActive) id else activeId(c).let { cur -> if (list.any { it.id == cur }) cur else id }
        saveState(c, active, list)
        if (active == id) syncSummaryToPetConfig(c, normalized)
        return normalized
    }

    @Synchronized
    fun remove(c: Context, configId: String): Boolean {
        val list = listConfigs(c).toMutableList()
        if (list.size <= 1) return false
        val removed = list.removeAll { it.id == configId }
        if (!removed) return false
        AiCredentialStore.clearKey(c, configId)
        val nextActive = activeId(c).let { cur -> if (list.any { it.id == cur }) cur else list.first().id }
        saveState(c, nextActive, list)
        syncSummaryToPetConfig(c, list.first { it.id == nextActive })
        return true
    }

    private fun syncSummaryToPetConfig(c: Context, config: AiProviderConfig) {
        val cfg = PetConfig(c)
        cfg.data.put("aiProvider", config.provider.id)
        if (config.provider == AiProvider.CUSTOM) cfg.data.put("aiCustomBaseUrl", config.baseUrl)
        if (config.defaultModel.isNotEmpty()) cfg.data.put("aiModel", config.defaultModel)
        cfg.save(false)
    }

    private fun saveState(c: Context, activeId: String, items: List<AiProviderConfig>) {
        val atomic = AtomicFile(file(c))
        val out = atomic.startWrite()
        try {
            out.write(encodeState(activeId, items).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    internal fun encodeState(activeId: String, items: List<AiProviderConfig>): String {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("provider", p.provider.id)
                    .put("baseUrl", p.baseUrl)
                    .put("defaultModel", p.defaultModel)
                    .put("cachedModels", JSONArray(p.cachedModels))
            )
        }
        return JSONObject()
            .put("activeId", activeId)
            .put("providers", arr)
            .toString()
    }

    internal fun decodeState(raw: String): Pair<String, List<AiProviderConfig>> {
        if (raw.isBlank()) return "" to emptyList()
        val root = JSONObject(raw)
        val activeId = root.optString("activeId", "")
        val arr = root.optJSONArray("providers") ?: JSONArray()
        val list = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val p = AiProvider.from(o.optString("provider"))
                val mArr = o.optJSONArray("cachedModels") ?: JSONArray()
                val cached = (0 until mArr.length()).mapNotNull { mArr.optString(it).takeIf { s -> s.isNotBlank() } }
                add(
                    AiProviderConfig(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name", p.displayName),
                        provider = p,
                        baseUrl = o.optString("baseUrl", p.defaultBaseUrl),
                        defaultModel = o.optString("defaultModel", ""),
                        cachedModels = AiProtocol.orderModels(cached)
                    )
                )
            }
        }
        return activeId to list
    }
}

/** Multi-conversation persistent chat store with automatic migration from legacy flat history. */
internal object AiConversationStore {
    private const val FILE_NAME = "ai_conversations.json"
    private const val LEGACY_FILE = "ai_chat_history.json"
    private const val MAX_CONVERSATIONS = 80
    private const val MAX_MESSAGES_PER_CHAT = 150

    private fun file(c: Context) = File(c.applicationContext.filesDir, FILE_NAME)
    private fun legacyFile(c: Context) = File(c.applicationContext.filesDir, LEGACY_FILE)

    @Synchronized
    fun list(c: Context): List<AiConversation> {
        val target = file(c)
        if (target.isFile) {
            val decoded = runCatching {
                decodeList(AtomicFile(target).openRead().bufferedReader().use { it.readText() })
            }.getOrNull()
            if (decoded != null) return decoded.sortedByDescending { it.updatedAt }
        }
        // Migrate existing legacy Q&A history seamlessly so no user chats are lost.
        val legacy = AiChatHistory.list(c)
        if (legacy.isNotEmpty()) {
            val migrated = migrateLegacyEntries(legacy)
            saveAll(c, migrated)
            return migrated.sortedByDescending { it.updatedAt }
        }
        return emptyList()
    }

    @Synchronized
    fun search(c: Context, query: String): List<AiConversation> {
        val q = query.trim().lowercase(Locale.getDefault())
        val all = list(c)
        if (q.isEmpty()) return all
        return all.filter { conv ->
            conv.title.lowercase(Locale.getDefault()).contains(q) ||
                conv.character.lowercase(Locale.getDefault()).contains(q) ||
                conv.messages.any { it.text.lowercase(Locale.getDefault()).contains(q) }
        }
    }

    @Synchronized
    fun get(c: Context, id: String): AiConversation? = list(c).firstOrNull { it.id == id }

    @Synchronized
    fun create(c: Context, character: CharacterStyle, title: String = "New Chat"): AiConversation {
        val list = list(c).toMutableList()
        val now = System.currentTimeMillis()
        val conv = AiConversation(
            id = UUID.randomUUID().toString(),
            title = title,
            character = character.label,
            updatedAt = now,
            messages = emptyList()
        )
        list.add(0, conv)
        saveAll(c, list.take(MAX_CONVERSATIONS))
        return conv
    }

    @Synchronized
    fun upsert(c: Context, conversation: AiConversation): AiConversation {
        val list = list(c).toMutableList()
        val trimmedMsgs = conversation.messages.takeLast(MAX_MESSAGES_PER_CHAT)
        val updated = conversation.copy(messages = trimmedMsgs)
        list.removeAll { it.id == updated.id }
        list.add(0, updated)
        saveAll(c, list.sortedByDescending { it.updatedAt }.take(MAX_CONVERSATIONS))
        return updated
    }

    @Synchronized
    fun rename(c: Context, id: String, newTitle: String): Boolean {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return false
        val list = list(c).toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return false
        list[idx] = list[idx].copy(title = cleaned.take(80))
        saveAll(c, list)
        return true
    }

    @Synchronized
    fun delete(c: Context, id: String): Boolean {
        val list = list(c).toMutableList()
        val removed = list.removeAll { it.id == id }
        if (removed) saveAll(c, list)
        return removed
    }

    @Synchronized
    fun clearAll(c: Context) {
        file(c).delete()
        legacyFile(c).delete()
    }

    @Synchronized
    fun appendFloatingTurn(c: Context, character: CharacterStyle, model: String, question: String, answer: String) {
        val now = System.currentTimeMillis()
        val list = list(c).toMutableList()
        val floatingId = "floating_${character.name.lowercase(Locale.US)}"
        val existing = list.firstOrNull { it.id == floatingId }
        val userMsg = AiChatMessage(now, "user", question, now, character.label)
        val botMsg = AiChatMessage(now + 1, "assistant", answer, now + 1, character.label, model)
        val next = if (existing != null) {
            existing.copy(
                updatedAt = now + 1,
                messages = (existing.messages + userMsg + botMsg).takeLast(MAX_MESSAGES_PER_CHAT)
            )
        } else {
            AiConversation(
                id = floatingId,
                title = "${character.label} · Floating Chat",
                character = character.label,
                updatedAt = now + 1,
                messages = listOf(userMsg, botMsg)
            )
        }
        list.removeAll { it.id == floatingId }
        list.add(0, next)
        saveAll(c, list.sortedByDescending { it.updatedAt }.take(MAX_CONVERSATIONS))
    }

    internal fun migrateLegacyEntries(entries: List<AiChatEntry>): List<AiConversation> {
        return entries.groupBy { it.character.ifBlank { "Naruto" } }.map { (charName, turns) ->
            val msgs = turns.sortedBy { it.timestamp }.flatMapIndexed { idx, e ->
                val baseId = e.timestamp.coerceAtLeast(idx.toLong() * 10L)
                listOf(
                    AiChatMessage(baseId, "user", e.question, e.timestamp, charName),
                    AiChatMessage(baseId + 1, "assistant", e.answer, e.timestamp + 1, charName, e.model)
                )
            }
            val latest = turns.maxOfOrNull { it.timestamp } ?: System.currentTimeMillis()
            val firstTitle = turns.firstOrNull()?.question?.trim()?.take(38)?.ifEmpty { "$charName Chat" } ?: "$charName Chat"
            AiConversation(
                id = "legacy_${charName.lowercase(Locale.US).replace(" ", "_")}",
                title = firstTitle,
                character = charName,
                updatedAt = latest,
                messages = msgs
            )
        }.sortedByDescending { it.updatedAt }
    }

    internal fun buildTitleFromQuestion(question: String, fallbackChar: String): String {
        val cleaned = question.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return "$fallbackChar Chat"
        return if (cleaned.length <= 42) cleaned else cleaned.take(39).trimEnd() + "…"
    }

    private fun saveAll(c: Context, items: List<AiConversation>) {
        val atomic = AtomicFile(file(c))
        val out = atomic.startWrite()
        try {
            out.write(encodeList(items).toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    internal fun encodeList(items: List<AiConversation>): String {
        val arr = JSONArray()
        items.forEach { conv ->
            val msgs = JSONArray()
            conv.messages.forEach { m ->
                msgs.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("role", m.role)
                        .put("text", m.text)
                        .put("timestamp", m.timestamp)
                        .put("character", m.character)
                        .put("model", m.model)
                        .put("isError", m.isError)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", conv.id)
                    .put("title", conv.title)
                    .put("character", conv.character)
                    .put("updatedAt", conv.updatedAt)
                    .put("messages", msgs)
            )
        }
        return arr.toString()
    }

    internal fun decodeList(raw: String): List<AiConversation> {
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val msgsArr = o.optJSONArray("messages") ?: JSONArray()
                val msgs = buildList(msgsArr.length()) {
                    for (j in 0 until msgsArr.length()) {
                        val m = msgsArr.optJSONObject(j) ?: continue
                        add(
                            AiChatMessage(
                                id = m.optLong("id", j.toLong()),
                                role = m.optString("role", "user"),
                                text = m.optString("text", ""),
                                timestamp = m.optLong("timestamp", 0L),
                                character = m.optString("character", ""),
                                model = m.optString("model", ""),
                                isError = m.optBoolean("isError", false)
                            )
                        )
                    }
                }
                add(
                    AiConversation(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "Chat"),
                        character = o.optString("character", "Naruto"),
                        updatedAt = o.optLong("updatedAt", 0L),
                        messages = msgs
                    )
                )
            }
        }
    }
}

/** Legacy flat history reader preserved strictly for non-destructive migration & history counts. */
internal object AiChatHistory {
    private const val FILE_NAME = "ai_chat_history.json"
    private fun file(c: Context) = File(c.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    fun list(c: Context): List<AiChatEntry> {
        val target = file(c)
        if (!target.isFile) return emptyList()
        return runCatching {
            decodeList(AtomicFile(target).openRead().bufferedReader().use { it.readText() })
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear(c: Context) {
        AiConversationStore.clearAll(c)
    }

    internal fun decodeList(raw: String): List<AiChatEntry> {
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ts = if (o.has("timestamp")) o.optLong("timestamp", 0L) else o.optLong("timestampMs", 0L)
                add(
                    AiChatEntry(
                        id = o.optLong("id", i.toLong()),
                        timestamp = ts,
                        character = o.optString("character", "Naruto"),
                        model = o.optString("model", AiProtocol.SUGGESTED_MODEL),
                        question = o.optString("question", ""),
                        answer = o.optString("answer", "")
                    )
                )
            }
        }
    }

    fun formatTime(ms: Long): String =
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(ms))
}

/** Provider-aware HTTPS client with native Gemini & OpenAI-compatible adapters + streaming + cancellation. */
internal object AiClient {
    fun selectedLanguage(cfg: PetConfig): AiLanguage =
        AiLanguage.from(cfg.str("aiLanguage", AiLanguage.AUTO.id))

    internal fun legacyCachedModels(cfg: PetConfig, provider: AiProvider): List<String> {
        val arr = cfg.data.optJSONArray("aiModelsCache_${provider.id}") ?: return emptyList()
        return AiProtocol.orderModels(
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { id -> id.isNotEmpty() } }
        )
    }

    internal fun legacyActiveModel(cfg: PetConfig, provider: AiProvider): String {
        val perProvider = cfg.str("aiModel_${provider.id}", "").trim()
        if (perProvider.isNotEmpty() && !AiProtocol.isNonChatModel(perProvider)) return perProvider
        val legacy = cfg.str("aiModel", cfg.str("nvidiaModel", "")).trim()
        if (legacy.isNotEmpty() && !AiProtocol.isDeprecatedModelId(legacy) && !AiProtocol.isNonChatModel(legacy)) return legacy
        return AiProtocol.pickSuggestedModel(legacyCachedModels(cfg, provider)) ?: ""
    }

    fun fetchModels(
        c: Context,
        configOverride: AiProviderConfig? = null,
        rawKeyOverride: String? = null
    ): AiModelsResult {
        val config = configOverride ?: AiProviderStore.activeConfig(c)
        val key = rawKeyOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: AiCredentialStore.loadKey(c, config.id)
            ?: return AiModelsResult(false, emptyList(), "Add an API key for ${config.name} first.")

        val mismatch = AiProtocol.providerMismatchWarning(config.provider, key)
        if (mismatch != null && config.provider != AiProvider.CUSTOM) {
            return AiModelsResult(false, emptyList(), mismatch)
        }
        val (baseUrl, urlErr) = AiProtocol.resolveBaseUrl(config.provider, config.baseUrl)
        if (baseUrl == null) {
            return AiModelsResult(false, emptyList(), urlErr ?: "Invalid Base URL.")
        }

        val endpoint = AiProtocol.modelsEndpoint(config.provider, baseUrl)
        return runCatching {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                doInput = true
                if (config.provider.supportsNativeGemini) {
                    setRequestProperty("x-goog-api-key", key)
                } else {
                    setRequestProperty("Authorization", "Bearer $key")
                }
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    return AiModelsResult(false, emptyList(), AiProtocol.formatHttpError(code, body, config.provider, mismatch))
                }
                val models = AiProtocol.parseModelsJson(config.provider, body)
                if (models.isEmpty()) {
                    return AiModelsResult(false, emptyList(), "${config.provider.displayName} returned 0 chat-capable models.")
                }
                val suggested = AiProtocol.pickSuggestedModel(models)
                val nextDefault = if (config.defaultModel.isEmpty() || config.defaultModel !in models || AiProtocol.isNonChatModel(config.defaultModel)) {
                    suggested ?: models.first()
                } else {
                    config.defaultModel
                }
                if (configOverride == null || AiProviderStore.getById(c, config.id) != null) {
                    AiProviderStore.upsert(
                        c,
                        config.copy(cachedModels = models, defaultModel = nextDefault)
                    )
                }
                val suffix = if (nextDefault.equals(AiProtocol.SUGGESTED_MODEL, ignoreCase = true)) {
                    " Suggested model ${AiProtocol.SUGGESTED_MODEL} ready."
                } else ""
                AiModelsResult(true, models, "Loaded ${models.size} models from ${config.provider.displayName}.$suffix", nextDefault)
            } finally {
                conn.disconnect()
            }
        }.getOrElse { e ->
            AiModelsResult(false, emptyList(), describeNetworkFailure(config.provider, e, key))
        }
    }

    fun askChat(
        c: Context,
        character: CharacterStyle,
        question: String,
        history: List<AiChatMessage> = emptyList(),
        configOverride: AiProviderConfig? = null,
        modelOverride: String? = null,
        languageOverride: AiLanguage? = null,
        compactBubble: Boolean = true,
        cancelToken: AiCancelToken? = null,
        onStreamText: ((String) -> Unit)? = null
    ): AiReply {
        val cfg = PetConfig(c)
        val config = configOverride ?: AiProviderStore.activeConfig(c)
        val key = AiCredentialStore.loadKey(c, config.id)
            ?: return AiReply(false, "Add an API key in Home -> AI Chat -> AI Providers first.", providerName = config.name)
        val mismatch = AiProtocol.providerMismatchWarning(config.provider, key)
        if (mismatch != null && config.provider != AiProvider.CUSTOM) {
            return AiReply(false, mismatch, providerName = config.name)
        }
        val cleaned = question.trim()
        if (cleaned.isEmpty()) return AiReply(false, "Enter a message first.", providerName = config.name)

        val (baseUrl, urlErr) = AiProtocol.resolveBaseUrl(config.provider, config.baseUrl)
        if (baseUrl == null) {
            return AiReply(false, urlErr ?: "Configure a valid Base URL first.", providerName = config.name)
        }

        var model = (modelOverride ?: config.defaultModel).trim()
        if (model.isEmpty() || AiProtocol.isDeprecatedModelId(model)) {
            model = AiProtocol.pickSuggestedModel(config.cachedModels).orEmpty()
        }
        if (model.isEmpty()) {
            val discovered = fetchModels(c, config, key)
            if (!discovered.ok) {
                return AiReply(false, "No model selected and Refresh Models failed: ${discovered.message}", providerName = config.name)
            }
            model = (discovered.suggestedModel ?: discovered.models.firstOrNull().orEmpty()).trim()
        }
        if (model.isEmpty()) {
            return AiReply(false, "Select or refresh an AI model in AI Providers.", providerName = config.name)
        }

        if (cancelToken?.isCancelled == true) {
            return AiReply(false, "Request cancelled.", model, config.name, cancelled = true)
        }

        val persona = if (cfg.on("aiPersonality", true)) character.persona else null
        val language = languageOverride ?: selectedLanguage(cfg)
        val wantStream = onStreamText != null
        val payload = if (config.provider.supportsNativeGemini) {
            AiProtocol.buildGeminiRequestJson(
                characterName = character.label,
                characterPersona = persona,
                history = history,
                question = cleaned,
                language = language,
                compactBubble = compactBubble
            )
        } else {
            AiProtocol.buildOpenAiRequestJson(
                model = model,
                characterName = character.label,
                characterPersona = persona,
                history = history,
                question = cleaned,
                language = language,
                compactBubble = compactBubble,
                stream = wantStream
            )
        }

        val endpoint = AiProtocol.chatEndpoint(config.provider, baseUrl, model, wantStream)
        return runCatching {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 45_000
                doInput = true
                doOutput = true
                if (config.provider.supportsNativeGemini) {
                    setRequestProperty("x-goog-api-key", key)
                } else {
                    setRequestProperty("Authorization", "Bearer $key")
                }
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", if (wantStream) "text/event-stream, application/json" else "application/json")
            }
            cancelToken?.attach(conn)
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    return AiReply(
                        false,
                        AiProtocol.formatHttpError(code, errBody, config.provider, mismatch),
                        model,
                        config.name
                    )
                }

                val ctype = conn.contentType.orEmpty().lowercase(Locale.US)
                val finalReply = if (wantStream && "text/event-stream" in ctype) {
                    readSseStream(conn, config.provider, cancelToken, onStreamText!!)
                } else {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val parsed = if (config.provider.supportsNativeGemini) {
                        AiProtocol.parseGeminiReplyJson(body)
                    } else {
                        AiProtocol.parseOpenAiReplyJson(body, config.provider.displayName)
                    }
                    onStreamText?.invoke(parsed)
                    parsed
                }

                if (cancelToken?.isCancelled == true) {
                    return AiReply(false, "Request cancelled.", model, config.name, cancelled = true)
                }
                AiReply(true, finalReply, model, config.name)
            } finally {
                cancelToken?.clear()
                conn.disconnect()
            }
        }.getOrElse { e ->
            if (cancelToken?.isCancelled == true) {
                AiReply(false, "Request cancelled.", model, config.name, cancelled = true)
            } else {
                AiReply(false, describeNetworkFailure(config.provider, e, key), model, config.name)
            }
        }
    }

    private fun readSseStream(
        conn: HttpURLConnection,
        provider: AiProvider,
        cancelToken: AiCancelToken?,
        onStreamText: (String) -> Unit
    ): String {
        val rawAccumulated = StringBuilder()
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            var line: String?
            var lastPushAt = 0L
            while (reader.readLine().also { line = it } != null) {
                if (cancelToken?.isCancelled == true) break
                val trimmed = line!!.trim()
                if (!trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val delta = AiProtocol.extractSseDelta(provider, data) ?: continue
                rawAccumulated.append(delta)
                val visible = AiProtocol.stripThinkTags(rawAccumulated.toString()).trimStart()
                val now = System.currentTimeMillis()
                if (visible.isNotEmpty() && now - lastPushAt >= 55L) {
                    lastPushAt = now
                    onStreamText(visible)
                }
            }
        }
        val finalClean = AiProtocol.stripThinkTags(rawAccumulated.toString()).trim()
        require(finalClean.isNotEmpty()) {
            "Empty reply returned by ${provider.displayName} stream."
        }
        onStreamText(finalClean)
        return finalClean
    }

    /** Convenience wrapper for floating overlay quick asks; records turn cleanly in AiConversationStore. */
    fun ask(
        c: Context,
        character: CharacterStyle,
        question: String,
        modelOverride: String? = null,
        saveHistory: Boolean = true,
        cancelToken: AiCancelToken? = null
    ): AiReply {
        val existingFloat = AiConversationStore.get(c, "floating_${character.name.lowercase(Locale.US)}")?.messages.orEmpty()
        val res = askChat(
            c = c,
            character = character,
            question = question,
            history = existingFloat.takeLast(6),
            modelOverride = modelOverride,
            compactBubble = true,
            cancelToken = cancelToken
        )
        if (res.ok && saveHistory) {
            AiConversationStore.appendFloatingTurn(c, character, res.modelUsed, question.trim(), res.text)
        }
        return res
    }

    private fun describeNetworkFailure(provider: AiProvider, e: Throwable, key: String?): String {
        val rawMsg = AiProtocol.redactSecrets(e.message.orEmpty(), key)
        return when (e) {
            is UnknownHostException -> "Could not resolve ${provider.displayName} host. Check internet connection or Base URL."
            is SocketTimeoutException -> "Connection to ${provider.displayName} timed out. Check network and retry."
            is SSLException -> "Secure TLS connection to ${provider.displayName} failed${if (rawMsg.isNotEmpty()) ": $rawMsg" else "."}"
            is IOException -> "Network error talking to ${provider.displayName}${if (rawMsg.isNotEmpty()) ": $rawMsg" else "."}"
            else -> rawMsg.ifBlank { "Could not reach ${provider.displayName}." }
        }
    }
}
