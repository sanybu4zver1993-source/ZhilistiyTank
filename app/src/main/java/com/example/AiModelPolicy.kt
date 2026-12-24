package com.example

import org.json.JSONArray
import org.json.JSONObject

/**
 * Unified AI Model Policy (Dec 2026 audit):
 * - Censor / moderator / utility / audio / image blacklist
 * - Per-provider role cascades ("Лесенка Дураков")
 * - Key-to-Host Pinning validation
 * - Groq & GitHub Models <= 6000-token context trimmer
 * - Requesty zero-price model filter
 * - <think>...</think> & reasoning cleanup + HTTP 400 reasoning_effort cache
 */
object AiModelPolicy {

    const val ROLE_CHAT = "trainer_chat"
    const val ROLE_PUSH = "auto_push"
    const val ROLE_CALL = "voice_call"
    const val ROLE_VISION = "vision"
    const val ROLE_TTS = "tts"
    const val ROLE_STT = "stt"

    private val BLOCKED_SUBSTRINGS = listOf(
        "guard",
        "safeguard",
        "safety",
        "shield",
        "moder",
        "lyria",
        "robotics",
        "nano-banana",
        "antigravity",
        "deep-research",
        "embedding",
        "imagen",
        "veo",
        "aqa",
        "native-audio",
        "computer-use",
        "orpheus",
        "clef",
        "clairic",
        "translate",
        "-image",
        "rerank"
    )

    private val CLOUDFLARE_DEPRECATED_OR_PAID = setOf(
        "@cf/meta/llama-3.1-8b-instruct",
        "@cf/meta/llama-3.1-8b-instruct-fast",
        "@cf/deepseek-ai/deepseek-v4.1-flash-1017",
        "@cf/zai-org/glm-5.3",
        "@cf/thinkingmachines/inkling-2-small",
        "@cf/swiss-ai/apertus-v1.5-8b",
        "@cf/cloudflare/clef",
        "@cf/cloudflare/clairic",
        "@cf/meta/llama-guard-3-8b"
    )

    private val PROVIDER_ALLOWED_HOSTS: Map<String, Set<String>> = mapOf(
        "google" to setOf("generativelanguage.googleapis.com", "aiplatform.googleapis.com"),
        "groq" to setOf("api.groq.com"),
        "openrouter" to setOf("openrouter.ai"),
        "zai" to setOf("api.z.ai", "open.bigmodel.cn"),
        "nvidia" to setOf("integrate.api.nvidia.com"),
        "cloudflare" to setOf("api.cloudflare.com"),
        "mistral" to setOf("api.mistral.ai"),
        "github" to setOf("models.github.ai"),
        "requesty" to setOf("router.requesty.ai"),
        "cohere" to setOf("api.cohere.ai", "api.cohere.com"),
        "kilo" to setOf("api.kilo.ai"),
        "ovhcloud" to setOf("oai.endpoints.kepler.ai.cloud.ovh.net"),
        "grok" to setOf("api.x.ai")
    )

    private val unsupportedReasoningEffortPairs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun isHiddenLegacyProvider(provider: String?): Boolean {
        val p = provider?.trim()?.lowercase().orEmpty()
        return p == "cerebras" || p == "sambanova"
    }

    fun resolveProviderFromUrlOrTag(endpointUrl: String?, providerTag: String? = null): String {
        val tag = providerTag?.trim()?.lowercase().orEmpty()
        if (tag.isNotEmpty() && tag != "openai_compat" && tag != "custom") return tag
        val ep = endpointUrl?.trim()?.lowercase().orEmpty()
        return when {
            ep.contains("api.groq.com") -> "groq"
            ep.contains("openrouter.ai") -> "openrouter"
            ep.contains("api.z.ai") || ep.contains("open.bigmodel.cn") -> "zai"
            ep.contains("integrate.api.nvidia.com") -> "nvidia"
            ep.contains("api.cloudflare.com") -> "cloudflare"
            ep.contains("api.mistral.ai") -> "mistral"
            ep.contains("models.github.ai") -> "github"
            ep.contains("router.requesty.ai") -> "requesty"
            ep.contains("api.cohere.ai") || ep.contains("api.cohere.com") -> "cohere"
            ep.contains("api.kilo.ai") -> "kilo"
            ep.contains("kepler.ai.cloud.ovh.net") -> "ovhcloud"
            ep.contains("generativelanguage.googleapis.com") || ep.contains("aiplatform.googleapis.com") -> "google"
            ep.contains("127.0.0.1") -> "termux_local"
            else -> tag.ifEmpty { "openai_compat" }
        }
    }

    fun isBlacklistedModelForRole(modelId: String?, role: String = ROLE_CHAT, providerOrUrl: String = ""): Boolean {
        val raw = modelId?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty()) return true
        val normRole = role.trim().lowercase()

        // Dedicated TTS/STT strict isolation
        val isTtsModel = raw.endsWith("-tts") || raw.contains("-tts-") || raw.contains("flash-tts") || raw.contains("orpheus")
        val isSttModel = raw.contains("transcribe") || raw.contains("whisper")
        if (normRole == ROLE_TTS) {
            return !isTtsModel
        }
        if (normRole == ROLE_STT) {
            return !isSttModel
        }
        if (isTtsModel || isSttModel) {
            return true
        }

        if (raw == "gemini-2.5-pro" || BLOCKED_SUBSTRINGS.any { raw.contains(it) }) {
            return true
        }

        val prov = resolveProviderFromUrlOrTag(providerOrUrl, providerOrUrl)
        if (prov == "cloudflare" && (raw in CLOUDFLARE_DEPRECATED_OR_PAID || raw.contains("phonellm") || raw.contains("daily-phone"))) {
            return true
        }
        // Direct Z.AI allows only verified free Flash/Vision models (never paid glm-5.x or bare glm-4.7)
        if (prov == "zai") {
            val zaiFreeAllowed = setOf("glm-4.7-flash", "glm-4.5-flash", "glm-4.6v-flash")
            if (raw !in zaiFreeAllowed) return true
        }

        if (normRole == ROLE_VISION) {
            // Groq is strictly excluded from Vision
            if (prov == "groq") return true
            if (prov == "zai" && raw != "glm-4.6v-flash") return true
            if (prov == "nvidia") {
                val allowedNimVision = setOf(
                    "stepfun-ai/step-5-preview",
                    "nvidia/nemotron-3.5-super-vl-120b-a12b",
                    "z-ai/glm-5.3-flash",
                    "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
                )
                if (raw !in allowedNimVision) return true
            }
            if (prov == "cloudflare" && !raw.contains("vision") && !raw.contains("gemma-4")) {
                return true
            }
            if (prov == "cohere" && !raw.contains("vision")) {
                return true
            }
        }
        return false
    }

    fun getCascadeForProvider(providerOrUrl: String, role: String = ROLE_CHAT, primaryModel: String = ""): List<String> {
        val prov = resolveProviderFromUrlOrTag(providerOrUrl, providerOrUrl)
        val normRole = role.trim().lowercase()
        val list = when (prov) {
            "google" -> when (normRole) {
                ROLE_TTS -> listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts")
                ROLE_STT -> listOf("gemini-3.5-transcribe", "gemini-transcribe-1")
                ROLE_CALL -> listOf(
                    "gemini-3.5-flash",
                    "gemini-3-flash-preview",
                    "gemini-3.5-flash-lite"
                )
                ROLE_PUSH -> listOf(
                    "gemini-3.5-flash",
                    "gemini-3.5-flash-lite",
                    "gemini-3.1-flash-lite-preview",
                    "gemini-flash-lite-latest",
                    "gemma-4-26b-a4b-it",
                    "gemini-3.6-flash"
                )
                else -> listOf(
                    "gemini-4-hydrogen",
                    "gemini-3.8-flash",
                    "gemini-3.7-flash",
                    "gemini-3.6-flash",
                    "gemini-3.5-flash",
                    "gemini-3-flash-preview",
                    "gemma-4-31b-it",
                    "gemma-4-26b-a4b-it",
                    "gemini-3.1-flash-lite-preview",
                    "gemini-3.5-flash-lite",
                    "gemini-flash-lite-latest"
                )
            }
            "nvidia" -> when (normRole) {
                ROLE_CALL -> listOf(
                    "nvidia/nemotron-3.5-lightning-30b-a3b",
                    "nvidia/nemotron-3.5-bolt-e4b"
                )
                ROLE_PUSH -> listOf(
                    "nvidia/nemotron-3.5-lightning-30b-a3b",
                    "nvidia/nemotron-3.5-bolt-e4b",
                    "minimaxai/minimax-m3.1-flash"
                )
                ROLE_VISION -> listOf(
                    "stepfun-ai/step-5-preview",
                    "nvidia/nemotron-3.5-super-vl-120b-a12b",
                    "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
                )
                else -> listOf(
                    "nvidia/nemotron-3-ultra-550b-a55b",
                    "stepfun-ai/step-5-preview",
                    "minimaxai/minimax-m3.1-flash",
                    "mistralai/mistral-large-4-1t-a52b",
                    "moonshotai/kimi-k3.1-pro",
                    "nvidia/nemotron-3.5-lightning-30b-a3b",
                    "nvidia/nemotron-3.5-bolt-e4b"
                )
            }
            "cloudflare" -> when (normRole) {
                ROLE_CALL -> listOf(
                    "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
                    "@cf/openai/gpt-oss-20b"
                )
                ROLE_PUSH -> listOf(
                    "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
                    "@cf/openai/gpt-oss-20b",
                    "@cf/google/gemma-4-26b-a4b-it",
                    "@cf/zai-org/glm-4.7-flash"
                )
                ROLE_VISION -> listOf(
                    "@cf/meta/llama-3.2-11b-vision-instruct",
                    "@cf/google/gemma-4-26b-a4b-it"
                )
                else -> listOf(
                    "@cf/openai/gpt-oss-120b",
                    "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
                    "@cf/qwen/qwen3.8-27b",
                    "@cf/mistralai/mistral-small-3.1-24b-instruct",
                    "@cf/google/gemma-4-26b-a4b-it",
                    "@cf/zai-org/glm-4.7-flash",
                    "@cf/qwen/qwen2.5-coder-32b-instruct",
                    "@cf/openai/gpt-oss-20b"
                )
            }
            "zai" -> when (normRole) {
                ROLE_VISION -> listOf("glm-4.6v-flash")
                ROLE_CALL -> listOf("glm-4.7-flash", "glm-4.5-flash")
                else -> listOf("glm-4.7-flash", "glm-4.5-flash")
            }
            "openrouter" -> when (normRole) {
                ROLE_VISION -> listOf(
                    "nvidia/nemotron-3.5-super-vl:free",
                    "google/gemma-4-31b-it:free",
                    "google/gemma-4-26b-a4b-it:free",
                    "meta/muse-ember-1.1:free",
                    "openrouter/free"
                )
                ROLE_PUSH -> listOf(
                    "deepseek/deepseek-v4-flash",
                    "nvidia/nemotron-3.5-lightning:free",
                    "meta/muse-ember-1.1:free",
                    "google/gemma-4-26b-a4b-it:free",
                    "openrouter/free"
                )
                ROLE_CALL -> listOf(
                    "nvidia/nemotron-3.5-lightning:free",
                    "meta/muse-ember-1.1:free",
                    "google/gemma-4-26b-a4b-it:free",
                    "openrouter/free"
                )
                else -> listOf(
                    "deepseek/deepseek-v4-flash",
                    "nvidia/nemotron-3-ultra-550b-a55b:free",
                    "nvidia/nemotron-3.5-super-vl:free",
                    "nvidia/nemotron-3.5-lightning:free",
                    "google/gemma-4-31b-it:free",
                    "google/gemma-4-26b-a4b-it:free",
                    "meta/muse-ember-1.1:free",
                    "recursive/flint-v1.1:free",
                    "openrouter/free"
                )
            }
            "groq" -> when (normRole) {
                ROLE_STT -> listOf("whisper-large-v3-turbo", "whisper-large-v3")
                ROLE_VISION -> emptyList()
                ROLE_CALL -> listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b")
                ROLE_PUSH -> listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b", "openai/gpt-oss-120b")
                else -> listOf("qwen/qwen3.8-27b", "openai/gpt-oss-120b", "openai/gpt-oss-20b")
            }
            "mistral" -> when (normRole) {
                ROLE_VISION -> listOf("pixtral-large-latest")
                ROLE_CALL -> listOf("mistral-small-latest")
                ROLE_PUSH -> listOf("mistral-small-latest", "mistral-large-latest")
                else -> listOf("mistral-large-latest", "mistral-small-latest")
            }
            "github" -> when (normRole) {
                ROLE_VISION -> listOf("openai/gpt-4o", "openai/gpt-4.1")
                ROLE_CALL, ROLE_PUSH -> listOf("openai/gpt-4o-mini", "openai/gpt-4o")
                else -> listOf("openai/gpt-4.1", "openai/gpt-4o", "meta/llama-3.3-70b-instruct")
            }
            "requesty" -> when (normRole) {
                ROLE_VISION -> listOf("google/gemma-4-31b-it", "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning")
                ROLE_CALL, ROLE_PUSH -> listOf("nvidia/nemotron-3.5-lightning-30b-a3b", "google/gemma-4-31b-it")
                else -> listOf(
                    "nvidia/nemotron-3-ultra-550b-a55b",
                    "nvidia/nemotron-3.5-lightning-30b-a3b",
                    "google/gemma-4-31b-it",
                    "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
                )
            }
            "cohere" -> when (normRole) {
                ROLE_VISION -> listOf("command-a-vision-07-2025", "c4ai-aya-vision-32b")
                ROLE_CALL, ROLE_PUSH -> listOf("command-r7b-12-2024", "command-a-03-2025")
                else -> listOf(
                    "command-a-plus-05-2026",
                    "command-a-03-2025",
                    "command-a-reasoning-08-2025",
                    "command-r-plus-08-2024",
                    "command-r-08-2024",
                    "command-r7b-12-2024"
                )
            }
            "ovhcloud" -> when (normRole) {
                ROLE_VISION -> emptyList()
                else -> listOf("Mistral-Small-3.1-24B-Instruct-2503")
            }
            else -> emptyList()
        }

        val cleanPrimary = primaryModel.trim()
        val combined = LinkedHashSet<String>()
        if (cleanPrimary.isNotEmpty() && !isBlacklistedModelForRole(cleanPrimary, normRole, prov)) {
            combined.add(cleanPrimary)
        }
        for (m in list) {
            if (!isBlacklistedModelForRole(m, normRole, prov)) {
                combined.add(m)
            }
        }
        return combined.toList()
    }

    /**
     * Filters Requesty catalog JSON to strictly zero-price chat/vision models
     * (input_price == 0 && output_price == 0), while stripping blacklisted censor/audio IDs.
     */
    fun filterRequestyZeroPriceModels(catalogJson: String, role: String = ROLE_CHAT): List<String> {
        val data = runCatching {
            val trimmed = catalogJson.trim()
            if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONObject(trimmed).optJSONArray("data") ?: JSONArray()
        }.getOrNull() ?: return emptyList()

        val out = mutableListOf<String>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            if (id.isEmpty() || isBlacklistedModelForRole(id, role, "requesty")) continue

            val pricing = item.optJSONObject("pricing")
            val inPrice = when {
                item.has("input_price") -> item.optDouble("input_price", Double.NaN)
                pricing != null && pricing.has("prompt") -> pricing.optString("prompt", "NaN").toDoubleOrNull() ?: pricing.optDouble("prompt", Double.NaN)
                pricing != null && pricing.has("input_price") -> pricing.optDouble("input_price", Double.NaN)
                else -> Double.NaN
            }
            val outPrice = when {
                item.has("output_price") -> item.optDouble("output_price", Double.NaN)
                pricing != null && pricing.has("completion") -> pricing.optString("completion", "NaN").toDoubleOrNull() ?: pricing.optDouble("completion", Double.NaN)
                pricing != null && pricing.has("output_price") -> pricing.optDouble("output_price", Double.NaN)
                else -> Double.NaN
            }
            if (!inPrice.isNaN() && !outPrice.isNaN() && inPrice == 0.0 && outPrice == 0.0) {
                out.add(id)
            }
        }
        return out
    }

    /**
     * Key-to-Host Pinning: ensures an API key for one provider cannot leave to another host.
     * Returns null if permitted, or an error string describing the mismatch.
     */
    fun validateKeyHostPinning(host: String, apiKey: String, expectedProvider: String = ""): String? {
        val cleanHost = host.trim().lowercase().trimEnd('.')
        val cleanKey = apiKey.trim()
        val expProv = expectedProvider.trim().lowercase()

        fun hostMatches(allowed: Set<String>): Boolean =
            allowed.any { a -> cleanHost == a || cleanHost.endsWith(".$a") }

        if (expProv.isNotEmpty()) {
            val allowedForProv = PROVIDER_ALLOWED_HOSTS[expProv]
            if (allowedForProv != null && !hostMatches(allowedForProv)) {
                return "Key-to-Host Pinning: профиль '$expProv' заблокирован для постороннего домена $cleanHost"
            }
        }

        if (cleanKey.isEmpty()) return null

        return when {
            cleanKey.startsWith("gsk_") && !hostMatches(setOf("api.groq.com")) ->
                "Key-to-Host Pinning: ключ Groq (gsk_*) разрешён только для api.groq.com"
            cleanKey.startsWith("sk-or-") && !hostMatches(setOf("openrouter.ai")) ->
                "Key-to-Host Pinning: ключ OpenRouter (sk-or-*) разрешён только для openrouter.ai"
            cleanKey.startsWith("nvapi-") && !hostMatches(setOf("integrate.api.nvidia.com")) ->
                "Key-to-Host Pinning: ключ NVIDIA NIM (nvapi-*) разрешён только для integrate.api.nvidia.com"
            cleanKey.startsWith("cfut_") && !hostMatches(setOf("api.cloudflare.com")) ->
                "Key-to-Host Pinning: токен Cloudflare (cfut_*) разрешён только для api.cloudflare.com"
            (cleanKey.startsWith("AIza") || cleanKey.startsWith("AQ.")) &&
                !hostMatches(setOf("generativelanguage.googleapis.com", "aiplatform.googleapis.com")) ->
                "Key-to-Host Pinning: ключ Google (AIza/AQ.*) разрешён только для googleapis.com"
            (cleanKey.startsWith("github_pat_") || cleanKey.startsWith("ghp_") || cleanKey.startsWith("gho_")) &&
                !hostMatches(setOf("models.github.ai")) ->
                "Key-to-Host Pinning: токен GitHub PAT разрешён только для models.github.ai"
            else -> null
        }
    }

    fun requiresContextTrim6000(endpointUrl: String): Boolean {
        val low = endpointUrl.trim().lowercase()
        return low.contains("api.groq.com") || low.contains("models.github.ai")
    }

    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        // Cyrillic + JSON tokenizes roughly ~2.8-3.2 chars per token on GPT/Qwen BPE; conservative /3 + 8 overhead
        return (text.length + 2) / 3 + 8
    }

    /**
     * Trims OpenAI messages array in-place/copy so estimated input tokens <= maxTokens (default 6000 for Groq & GitHub Models).
     */
    fun trimMessagesToTokenBudget(messages: JSONArray, maxTokens: Int = 6000): JSONArray {
        fun totalTokens(arr: JSONArray): Int {
            var sum = 0
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                sum += estimateTokens(m.opt("content")?.toString().orEmpty()) + 6
            }
            return sum
        }
        val copy = JSONArray()
        for (i in 0 until messages.length()) {
            copy.put(messages.optJSONObject(i)?.let { JSONObject(it.toString()) } ?: continue)
        }
        if (totalTokens(copy) <= maxTokens) return copy

        // 1. Drop oldest non-system history turns (keeping first system + last user turn)
        val systemTurn = if (copy.length() > 0 && copy.optJSONObject(0)?.optString("role") == "system") copy.optJSONObject(0) else null
        val startIdx = if (systemTurn != null) 1 else 0
        val tail = mutableListOf<JSONObject>()
        for (i in startIdx until copy.length()) {
            copy.optJSONObject(i)?.let { tail.add(it) }
        }
        while (tail.size > 1) {
            val testArr = JSONArray().apply {
                if (systemTurn != null) put(systemTurn)
                tail.forEach { put(it) }
            }
            if (totalTokens(testArr) <= maxTokens) return testArr
            tail.removeAt(0)
        }

        // 2. If still over budget (e.g., long dossier/recall in system or user prompt), truncate text safely
        val result = JSONArray()
        if (systemTurn != null) result.put(systemTurn)
        tail.forEach { result.put(it) }
        val maxTotalChars = (maxTokens * 3 - 80).coerceAtLeast(1500)
        var currentChars = 0
        for (i in 0 until result.length()) {
            currentChars += result.optJSONObject(i)?.optString("content", "")?.length ?: 0
        }
        if (currentChars > maxTotalChars) {
            // Trim system first to preserve latest user utterance, cap user too if massive
            val userObj = if (tail.isNotEmpty()) result.optJSONObject(result.length() - 1) else null
            val userRaw = userObj?.optString("content", "").orEmpty()
            val userBudget = minOf(userRaw.length, maxTotalChars / 2)
            if (userObj != null && userRaw.length > userBudget) {
                userObj.put("content", userRaw.take(userBudget) + "\n...(обрезано под 6000 ток.)")
            }
            val sysBudget = (maxTotalChars - (userObj?.optString("content", "")?.length ?: 0) - 60).coerceAtLeast(600)
            if (systemTurn != null) {
                val sysRaw = systemTurn.optString("content", "")
                if (sysRaw.length > sysBudget) {
                    systemTurn.put("content", sysRaw.take(sysBudget) + "\n...(обрезано под 6000 ток.)")
                }
            }
        }
        return result
    }

    fun isReasoningEffortUnsupported(endpointUrl: String, modelId: String): Boolean {
        val key = "${endpointUrl.trim().lowercase()}|${modelId.trim().lowercase()}"
        return key in unsupportedReasoningEffortPairs
    }

    fun markReasoningEffortUnsupported(endpointUrl: String, modelId: String) {
        val key = "${endpointUrl.trim().lowercase()}|${modelId.trim().lowercase()}"
        unsupportedReasoningEffortPairs.add(key)
    }

    fun clearReasoningEffortUnsupportedCache() {
        unsupportedReasoningEffortPairs.clear()
    }

    fun shouldSendReasoningEffort(
        endpointUrl: String,
        modelId: String,
        thinkingDisabled: Boolean = false,
        thinkingMode: String = if (thinkingDisabled) "off" else "auto"
    ): String? {
        if (thinkingDisabled || thinkingMode.equals("off", ignoreCase = true)) return null
        val ep = endpointUrl.trim().lowercase()
        val m = modelId.trim().lowercase()
        if (ep.contains("api.z.ai") || ep.contains("open.bigmodel.cn") || ep.contains("127.0.0.1")) return null
        if (isReasoningEffortUnsupported(ep, m)) return null
        return when (thinkingMode.trim().lowercase()) {
            "minimal", "low", "fast" -> "minimal"
            else -> "medium"
        }
    }

    const val CLOUDFLARE_LEGACY_CALL_REPLACEMENT = "@cf/meta/llama-3.3-70b-instruct-fp8-fast"

    fun isLegacyPhoneLlmModel(modelId: String?): Boolean {
        val raw = modelId?.trim()?.lowercase().orEmpty()
        return raw.contains("phonellm") || raw.contains("daily-phone")
    }

    fun migrateLegacyModelId(provider: String?, modelId: String?): String {
        val clean = modelId?.trim().orEmpty()
        val prov = provider?.trim()?.lowercase().orEmpty()
        if ((prov == "cloudflare" || prov.isEmpty()) && isLegacyPhoneLlmModel(clean)) {
            return CLOUDFLARE_LEGACY_CALL_REPLACEMENT
        }
        return clean
    }

    fun isFastLowLatencyModel(modelId: String): Boolean {
        val m = modelId.trim().lowercase()
        return m.contains("lightning") || m.contains("bolt-e4b") || m.contains("granite-4.0-h-micro") ||
            m.contains("llama-3.2-3b") || m.contains("gpt-oss-20b") || m.contains("nano-omni") ||
            m.contains("gemma-3-12b") || m.contains("flash-lite")
    }

    fun isHeavyModelForVoiceCall(modelId: String): Boolean {
        val m = modelId.trim().lowercase()
        return m.contains("ultra-550b") || m.contains("550b") || m.contains("405b") ||
            m.contains("1t-a52b") || m.contains("mistral-large") || m.contains("reasoning") ||
            m.contains("kimi-k3") || m.contains("step-5-preview") || m.contains("super-vl-120b") ||
            m.contains("gpt-oss-120b")
    }

    private val THINK_BLOCK_REGEX = Regex("""(?is)<think>[\s\S]*?</think>""")
    private val UNCLOSED_THINK_REGEX = Regex("""(?is)<think>[\s\S]*$""")
    private val THOUGHT_BRACKET_REGEX = Regex("""(?is)\[THOUGHT\][\s\S]*?\[/THOUGHT\]""")
    // Matches inline word counters like "(36)", "мин(36)", "ЦНС.(40)" while ignoring "(21:00)"
    private val INLINE_WORD_NUM_REGEX = Regex("""(?<!\d)\((\d{1,3})\)(?![\d:])""")
    private val WORD_COUNT_TAIL_REGEX = Regex("""(?is)\s*(?:~>|->|=>|→)\s*\d{1,4}\s*w(?:o(?:r(?:ds?)?)?)?(?:\.{1,3}|…)?\b.*$""")
    private val WORD_COUNT_NOTE_REGEX = Regex("""(?i)\s*(?:\(\s*\d{1,4}\s*words?\s*\)|\[?\bword\s*count\s*[:=]\s*\d+\b\]?)""")
    private val LEAKED_PAREN_REASONING_REGEX = Regex(
        """(?i)\s*\((?:wait,?\s+keep|let'?s\s+(?:write|keep|make|rephrase|count|check|output|return)|note:\s*keep|remember\s+to\s+keep|keep\s+it\s+(?:clean|valid|short)\s+json)[^)]{0,220}\)"""
    )
    private val LEAKED_REASONING_LINE_REGEX = Regex(
        """(?im)^[ \t]*(?:wait,?\s+(?:keep|let'?s|i\s+should|we\s+should|need\s+to|no,)|let'?s\s+(?:write|make|rephrase|rewrite|keep|output|return|count|check)\b|write\s+a\s+simpler\s+(?:russian|text|response|push|message)\b|count\s+precisely\b|keep\s+it\s+(?:as\s+)?(?:a\s+)?clean\s+json\b|here(?:'s|\s+is)\s+(?:a|the)\s+(?:clean|valid|simpler)\s+json\b).*$"""
    )
    private val LEAKED_REASONING_TAIL_REGEX = Regex(
        """(?is)(?:\s*\((?:wait,|let'?s)\s+[^)]{0,200}\))?\s*(?:let'?s\s+write\s+a\s+simpler|write\s+a\s+simpler\s+russian\s+text|count\s+precisely\.?|keep\s+it\s+clean\s+json\s+string).*$"""
    )
    private val CYRILLIC_REGEX = Regex("""[А-Яа-яЁёІіЇїЄє]""")
    private val LEAKED_REASONING_DETECT_REGEX = Regex(
        """(?i)(?:\bwait,\s*keep\s+it\b|\blet'?s\s+write\s+a\s+simpler\b|\bwrite\s+a\s+simpler\s+russian\b|\bclean\s+json\s+string\b|\bcount\s+precisely\b|\boutput\s+only\s+valid\s+json\b|\bdouble-?check\s+the\s+(?:count|json|characters)\b|(?:~>|->|=>|→)\s*\d+\s*w(?:o(?:r(?:ds?)?)?)?\b|\(\d+\s*words?\)|\bword\s*count\s*[:=]\s*\d+)"""
    )

    private fun hasInlineWordCounting(text: String, allowPair: Boolean = false): Boolean {
        val nums = INLINE_WORD_NUM_REGEX.findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toList()
        if (nums.size < (if (allowPair) 2 else 3)) return false
        var consecutiveSteps = 0
        for (i in 1 until nums.size) {
            val diff = nums[i] - nums[i - 1]
            if (diff in 1..2) {
                consecutiveSteps++
                if (consecutiveSteps >= (if (allowPair) 1 else 2)) return true
            } else {
                consecutiveSteps = 0
            }
        }
        return false
    }

    /**
     * Strips `<think>...</think>`, `[THOUGHT]...[/THOUGHT]`, and leaked English meta-reasoning prose
     * (including inline word-counting markers like `мин(36) и(37) ЦНС.(40)` or `(39) ... (40) ~> 41 words`)
     * cleanly before UI display or parsing, while preserving timestamps like `(21:00)`.
     */
    fun stripThinkingBlocks(raw: String?): String {
        val input = raw?.trim().orEmpty()
        if (input.isEmpty()) return ""
        var cleaned = THINK_BLOCK_REGEX.replace(input, "").trim()
        cleaned = THOUGHT_BRACKET_REGEX.replace(cleaned, "").trim()
        if (cleaned.contains("<think>", ignoreCase = true)) {
            cleaned = UNCLOSED_THINK_REGEX.replace(cleaned, "").trim()
        }
        cleaned = cleaned.replace(Regex("""(?is)</?think>"""), "").trim()
        cleaned = LEAKED_PAREN_REASONING_REGEX.replace(cleaned, "").trim()
        cleaned = LEAKED_REASONING_LINE_REGEX.replace(cleaned, "").trim()
        val hasCyrillic = CYRILLIC_REGEX.containsMatchIn(cleaned)
        val looksLikeJson = cleaned.trimStart().startsWith("{") || cleaned.trimStart().startsWith("[") || cleaned.contains("```")
        if (!looksLikeJson) {
            val hadWordCountTail = WORD_COUNT_TAIL_REGEX.containsMatchIn(cleaned)
            val hadWordCountNote = WORD_COUNT_NOTE_REGEX.containsMatchIn(cleaned)
            cleaned = WORD_COUNT_TAIL_REGEX.replace(cleaned, "").trim()
            cleaned = WORD_COUNT_NOTE_REGEX.replace(cleaned, "").trim()
            if (hadWordCountTail || hadWordCountNote || hasInlineWordCounting(cleaned, allowPair = false)) {
                cleaned = INLINE_WORD_NUM_REGEX.replace(cleaned, " ")
                    .replace(Regex("""\s+([.,!?;:])"""), "$1")
                    .replace(Regex("""([А-Яа-яЁёІіЇїЄєA-Za-z0-9])\s+([.,!?;:])"""), "$1$2")
                    .trim()
            } else if (hasCyrillic && hasInlineWordCounting(cleaned, allowPair = true)) {
                // Only strip pairs if both markers are attached directly to words/punctuation or > 10 (avoiding normal "(1)...(2)")
                val attachedPair = Regex("""[А-Яа-яЁёІіЇїЄє.,!?]\(\d{2,3}\)""").containsMatchIn(cleaned)
                if (attachedPair) {
                    cleaned = INLINE_WORD_NUM_REGEX.replace(cleaned, " ")
                        .replace(Regex("""\s+([.,!?;:])"""), "$1")
                        .trim()
                }
            }
            // If a leaked English self-correction tail was appended to a Russian answer, drop the tail safely
            if (hasCyrillic) {
                cleaned = LEAKED_REASONING_TAIL_REGEX.replace(cleaned, "").trim()
            }
        }
        return cleaned.replace(Regex("""[ \t]{2,}"""), " ").replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    fun looksLikeLeakedReasoning(text: String?): Boolean {
        val s = text?.trim().orEmpty()
        if (s.isEmpty()) return false
        return LEAKED_REASONING_DETECT_REGEX.containsMatchIn(s) || hasInlineWordCounting(s)
    }

    fun hasCyrillic(text: String?): Boolean = CYRILLIC_REGEX.containsMatchIn(text.orEmpty())

    /**
     * Extracts assistant `content` from OpenAI-compat JSON while strictly ignoring `reasoning_content` / `reasoning`,
     * and strips any inline `<think>...</think>` tags.
     */
    fun extractCleanOpenAiContent(rawBody: String): String {
        return runCatching {
            val root = JSONObject(rawBody)
            val msg = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return ""
            val content = msg.opt("content")
            val rawText = when (content) {
                is String -> content
                is JSONArray -> buildString {
                    for (i in 0 until content.length()) {
                        val part = content.optJSONObject(i) ?: continue
                        val t = part.optString("text", "")
                        if (t.isNotBlank()) append(t)
                    }
                }
                else -> ""
            }
            stripThinkingBlocks(rawText)
        }.getOrDefault("")
    }

    data class DiscoveredModelInfo(
        val id: String,
        val displayName: String,
        val pricingTier: String,
        val pricingLabel: String,
        val supportsVision: Boolean,
        val contextLength: Int
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("displayName", displayName)
            .put("pricingTier", pricingTier)
            .put("pricingLabel", pricingLabel)
            .put("supportsVision", supportsVision)
            .put("contextLength", contextLength)
    }

    fun resolveModelsListUrl(providerTag: String?, endpointUrl: String?): String {
        val cleanUrl = endpointUrl?.trim().orEmpty()
        val prov = resolveProviderFromUrlOrTag(cleanUrl, providerTag)
        return when (prov) {
            "google" -> "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"
            "groq" -> "https://api.groq.com/openai/v1/models"
            "openrouter" -> "https://openrouter.ai/api/v1/models"
            "nvidia" -> "https://integrate.api.nvidia.com/v1/models"
            "mistral" -> "https://api.mistral.ai/v1/models"
            "github" -> "https://models.github.ai/catalog/models"
            "requesty" -> "https://router.requesty.ai/v1/models"
            "zai" -> "https://api.z.ai/api/paas/v4/models"
            "cohere" -> "https://api.cohere.ai/compatibility/v1/models"
            "ovhcloud" -> "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models"
            "grok" -> "https://api.x.ai/v1/models"
            "cloudflare" -> {
                val m = Regex("""/accounts/([a-zA-Z0-9_-]+)/ai/""").find(cleanUrl)
                val acct = m?.groupValues?.getOrNull(1).orEmpty()
                if (acct.isNotEmpty() && !acct.equals("ACCOUNT_ID", ignoreCase = true)) {
                    "https://api.cloudflare.com/client/v4/accounts/$acct/ai/models/search?per_page=100"
                } else {
                    ""
                }
            }
            "termux_local" -> {
                val base = cleanUrl.ifBlank { "http://127.0.0.1:11434/v1/chat/completions" }
                deriveOpenAiModelsUrl(base)
            }
            else -> if (cleanUrl.isNotEmpty()) deriveOpenAiModelsUrl(cleanUrl) else ""
        }
    }

    private fun deriveOpenAiModelsUrl(endpointUrl: String): String {
        val clean = endpointUrl.trim().substringBefore('?')
        if (clean.isEmpty()) return ""
        val suffixes = listOf(
            "/chat/completions",
            "/completions",
            "/responses",
            "/messages",
            "/api/chat",
            "/api/generate"
        )
        val trimmed = clean.trimEnd('/')
        for (suf in suffixes) {
            if (trimmed.endsWith(suf, ignoreCase = true)) {
                return trimmed.substring(0, trimmed.length - suf.length) + "/models"
            }
        }
        return if (trimmed.endsWith("/models", ignoreCase = true)) trimmed else "$trimmed/models"
    }

    private fun formatRateUsdPerMillion(perMillion: Double): String {
        if (perMillion <= 0.0) return "$0"
        return when {
            perMillion < 0.01 -> String.format(java.util.Locale.US, "$%.4f", perMillion)
            perMillion < 1.0 -> String.format(java.util.Locale.US, "$%.2f", perMillion)
            else -> String.format(java.util.Locale.US, "$%.2f", perMillion).removeSuffix(".00")
        }
    }

    fun inferModelPricing(
        provider: String,
        modelId: String,
        item: JSONObject? = null,
        endpointUrl: String = ""
    ): Pair<String, String> {
        val p = resolveProviderFromUrlOrTag(endpointUrl, provider)
        val idLow = modelId.trim().lowercase()

        if (p == "termux_local" || endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true)) {
            return "local" to "🏠 Локально (бесплатно)"
        }
        if (p == "ovhcloud") {
            return "free" to "🆓 Бесплатно (анонимно)"
        }
        if (idLow.endsWith(":free") || idLow == "openrouter/free") {
            return "free" to "🆓 Бесплатно ($0)"
        }

        if (item != null) {
            val pricing = item.optJSONObject("pricing")
            val hasPrompt = pricing != null && pricing.has("prompt")
            val hasComp = pricing != null && pricing.has("completion")
            val inRaw = when {
                item.has("input_price") -> item.optDouble("input_price", Double.NaN)
                pricing != null && pricing.has("input_price") -> pricing.optDouble("input_price", Double.NaN)
                hasPrompt -> pricing?.optString("prompt", "NaN")?.toDoubleOrNull()
                    ?: pricing?.optDouble("prompt", Double.NaN) ?: Double.NaN
                else -> Double.NaN
            }
            val outRaw = when {
                item.has("output_price") -> item.optDouble("output_price", Double.NaN)
                pricing != null && pricing.has("output_price") -> pricing.optDouble("output_price", Double.NaN)
                hasComp -> pricing?.optString("completion", "NaN")?.toDoubleOrNull()
                    ?: pricing?.optDouble("completion", Double.NaN) ?: Double.NaN
                else -> Double.NaN
            }
            if (!inRaw.isNaN() && !outRaw.isNaN()) {
                if (inRaw == 0.0 && outRaw == 0.0) {
                    return "free" to "🆓 Бесплатно ($0)"
                }
                if (inRaw > 0.0 || outRaw > 0.0) {
                    val isPerToken = hasPrompt || (inRaw in 0.0..0.02 && outRaw in 0.0..0.05)
                    val inPerM = if (isPerToken) inRaw * 1_000_000.0 else inRaw
                    val outPerM = if (isPerToken) outRaw * 1_000_000.0 else outRaw
                    return "paid" to "💳 Платно (${formatRateUsdPerMillion(inPerM)}/${formatRateUsdPerMillion(outPerM)} за 1M)"
                }
            }
            val rateTier = item.optString("rate_limit_tier", "").trim()
            if (rateTier.isNotEmpty()) {
                return if (rateTier.equals("custom", ignoreCase = true)) {
                    "paid" to "💳 Платный/расширенный тир ($rateTier)"
                } else {
                    "free_tier" to "🆓 Бесплатный тир ($rateTier)"
                }
            }
        }

        return when (p) {
            "zai" -> {
                if (idLow in setOf("glm-4.7-flash", "glm-4.5-flash", "glm-4.6v-flash")) {
                    "free_tier" to "🆓 Бесплатная flash-модель Z.AI"
                } else {
                    "paid" to "💳 Платная модель Z.AI (нужен баланс)"
                }
            }
            "groq" -> "free_tier" to "🆓 Бесплатный тир Groq (RPM/TPD лимит)"
            "nvidia" -> "free_tier" to "🆓 Бесплатный тир NIM (~40 RPM / кредиты)"
            "cloudflare" -> {
                if (idLow in CLOUDFLARE_DEPRECATED_OR_PAID) {
                    "paid" to "💳 Устар./платная Cloudflare"
                } else {
                    "free_tier" to "🆓 Бесплатный пул Workers AI (10k/день)"
                }
            }
            "mistral" -> "free_tier" to "🆓 Experiment-тир Mistral (с лимитами)"
            "github" -> "free_tier" to "🆓 Бесплатный тир GitHub Models"
            "cohere" -> "free_tier" to "🆓 Trial-тир Cohere (с лимитами)"
            "google" -> {
                if (idLow.contains("pro") && !idLow.contains("flash")) {
                    "paid" to "🆓/💳 Pro: строгий лимит или биллинг"
                } else {
                    "free_tier" to "🆓 Бесплатный тир AI Studio (RPM лимит)"
                }
            }
            "grok" -> "paid" to "💳 Платно (по кредитам xAI)"
            "openrouter" -> "paid" to "💳 Платно (если без :free)"
            "requesty" -> "paid" to "💳 По тарифу Requesty"
            else -> "unknown" to "❓ Тариф зависит от ключа"
        }
    }

    fun parseProviderModelsCatalog(
        providerTag: String,
        endpointUrl: String,
        role: String,
        rawJson: String
    ): List<DiscoveredModelInfo> {
        val prov = resolveProviderFromUrlOrTag(endpointUrl, providerTag)
        val normRole = role.trim().lowercase().ifEmpty { ROLE_CHAT }
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()

        val items = mutableListOf<JSONObject>()
        runCatching {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(it) }
            } else {
                val root = JSONObject(trimmed)
                val arr = root.optJSONArray("data")
                    ?: root.optJSONArray("models")
                    ?: root.optJSONArray("result")
                    ?: JSONArray()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(it) }
            }
        }

        val recommendedOrder = getCascadeForProvider(prov, normRole)
        val seen = HashSet<String>()
        val result = mutableListOf<DiscoveredModelInfo>()

        for (item in items) {
            val rawId = when {
                item.has("id") -> item.optString("id", "").trim()
                item.has("name") -> item.optString("name", "").trim().removePrefix("models/")
                else -> ""
            }
            if (rawId.isEmpty() || !seen.add(rawId)) continue

            // For Cloudflare search API, skip non-text tasks (e.g. TTS/embeddings/image-gen)
            val cfTask = item.optJSONObject("task")?.optString("name", "")?.lowercase().orEmpty()
            if (prov == "cloudflare" && cfTask.isNotEmpty() &&
                !cfTask.contains("text generation") && !cfTask.contains("image-to-text") && !cfTask.contains("chat")
            ) {
                continue
            }

            // Skip Google non-generateContent models
            if (prov == "google") {
                val methods = item.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                if (methods.isNotEmpty() && !methods.contains("generateContent")) continue
            }

            // Skip obvious non-chat noise (embeddings, whisper, tts, imagen, veo, guard, rerank)
            // Keep visible paid models (e.g. Z.AI non-flash or OpenRouter paid) so user sees why they're paid vs free!
            val lowId = rawId.lowercase()
            val isNonChatJunk = lowId.endsWith("-tts") || lowId.contains("-tts-") || lowId.contains("flash-tts") ||
                lowId.contains("orpheus") || lowId.contains("transcribe") || lowId.contains("whisper") ||
                BLOCKED_SUBSTRINGS.any { lowId.contains(it) } || lowId == "gemini-2.5-pro"
            if (isNonChatJunk) continue

            if (normRole == ROLE_VISION && prov == "groq") continue

            val (tier, priceLabel) = inferModelPricing(prov, rawId, item, endpointUrl)

            val modalities = (item.optJSONObject("architecture")?.optString("modality", "") +
                " " + (item.optJSONArray("supported_input_modalities")?.toString() ?: "") +
                " " + (item.optJSONObject("capabilities")?.toString() ?: "")).lowercase()
            val looksVision = modalities.contains("image") || modalities.contains("vision") ||
                Regex("""vision|-vl\b|vl-|pixtral|gemma-4|gemini-|gpt-4o|gpt-4\.1|step-5|glm-4\.6v|omni""").containsMatchIn(lowId)

            if (normRole == ROLE_VISION && !looksVision && prov !in setOf("google", "openrouter", "requesty", "custom", "openai_compat")) {
                if (prov == "nvidia" && isBlacklistedModelForRole(rawId, ROLE_VISION, prov)) continue
                if (prov == "cloudflare" && !lowId.contains("vision") && !lowId.contains("gemma-4")) continue
                if (prov == "cohere" && !lowId.contains("vision")) continue
            }

            val ctxLen = maxOf(
                item.optInt("context_length", 0),
                item.optInt("context_window", 0),
                item.optInt("inputTokenLimit", 0),
                item.optInt("max_input_tokens", 0)
            )
            val dispName = item.optString("displayName", "")
                .ifBlank { item.optString("name", "") }
                .removePrefix("models/")
                .ifBlank { rawId }

            result.add(
                DiscoveredModelInfo(
                    id = rawId,
                    displayName = dispName,
                    pricingTier = tier,
                    pricingLabel = priceLabel,
                    supportsVision = looksVision,
                    contextLength = ctxLen
                )
            )
        }

        val tierWeight = mapOf("local" to 0, "free" to 1, "free_tier" to 2, "unknown" to 3, "paid" to 4)
        return result.sortedWith(
            compareBy<DiscoveredModelInfo>(
                { info -> if (info.pricingTier == "paid") 1 else 0 },
                { info ->
                    val recIdx = recommendedOrder.indexOf(info.id)
                    if (recIdx >= 0) recIdx else 1000
                },
                { info -> tierWeight[info.pricingTier] ?: 5 },
                { info -> info.id.lowercase() }
            )
        )
    }

    fun classifyLatencyVerdict(ms: Long, ok: Boolean, status: Int): Pair<String, String> {
        if (ok) {
            return when {
                ms <= 450L -> "lightning" to "⚡ Отлично (молния)"
                ms <= 1200L -> "ok" to "✅ Нормально"
                ms <= 3000L -> "slow" to "🟡 Медленновато (терпимо)"
                else -> "lag" to "🐢 Долго (тормозит)"
            }
        }
        return when (status) {
            401, 403 -> "auth_error" to "🔑 Ключ не подходит / нет доступа"
            402 -> "paid_required" to "💳 Платная модель / нужен баланс"
            404 -> "not_found" to "🚫 Модель не найдена"
            429 -> "rate_limit" to "⏳ Лимит запросов (429)"
            0 -> "net_error" to "📡 Нет ответа / сеть"
            else -> "error" to "❌ Ошибка HTTP $status"
        }
    }
}
