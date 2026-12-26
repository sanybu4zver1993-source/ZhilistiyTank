package com.example

import org.json.JSONArray
import org.json.JSONObject

/**
 * Isolated RAM-only key ring for API secrets and dynamic AI Pool profiles.
 * Stores raw secret characters in mutable CharArrays and explicitly zeroes them
 * when replaced, locked, or wiped.
 */
object VaultKeyRing {

    val LEGACY_SLOT_FIELDS = listOf(
        "trainerKey",
        "trainerBackupKey",
        "trainerCustomKey",
        "visionKey",
        "visionBackupKey",
        "visionCustomKey",
        "alertsInUaToken"
    )

    private data class SlotStatusMeta(
        val field: String,
        val hasKeyField: String,
        val maskedField: String
    )

    private val SLOT_STATUS_META = listOf(
        SlotStatusMeta("trainerKey", "hasTrainerKey", "trainerKeyMasked"),
        SlotStatusMeta("trainerBackupKey", "hasTrainerBackupKey", "trainerBackupKeyMasked"),
        SlotStatusMeta("trainerCustomKey", "hasTrainerCustomKey", "trainerCustomKeyMasked"),
        SlotStatusMeta("visionKey", "hasVisionKey", "visionKeyMasked"),
        SlotStatusMeta("visionBackupKey", "hasVisionBackupKey", "visionBackupKeyMasked"),
        SlotStatusMeta("visionCustomKey", "hasVisionCustomKey", "visionCustomKeyMasked"),
        SlotStatusMeta("alertsInUaToken", "hasAlertsInUaToken", "alertsInUaTokenMasked")
    )

    private class RingPoolEntry(
        val id: String,
        val label: String,
        val provider: String,
        val endpointUrl: String,
        var apiKeyChars: CharArray,
        val modelId: String,
        val enabled: Boolean,
        val priority: Int,
        val roles: List<String>,
        val thinkingDisabled: Boolean,
        val allowLoopback: Boolean,
        val supportsVision: Boolean,
        val thinkingMode: String = if (thinkingDisabled) "off" else "auto"
    ) {
        fun zeroKey() {
            apiKeyChars.fill('\u0000')
            apiKeyChars = CharArray(0)
        }

        fun toProfile(): VaultManager.Companion.AiPoolProfile = VaultManager.Companion.AiPoolProfile(
            id = id,
            label = label,
            provider = provider,
            endpointUrl = endpointUrl,
            apiKey = String(apiKeyChars),
            modelId = modelId,
            enabled = enabled,
            priority = priority,
            roles = roles.toList(),
            thinkingDisabled = thinkingDisabled,
            allowLoopback = allowLoopback,
            supportsVision = supportsVision,
            thinkingMode = thinkingMode
        )
    }

    class RingSnapshot internal constructor(
        private val scalarCopy: Map<String, CharArray>,
        private val poolRawJsonChars: CharArray
    ) {
        @Volatile
        private var wiped: Boolean = false

        fun getScalar(field: String): String =
            if (wiped) "" else scalarCopy[field]?.let { String(it) } ?: ""

        fun getPoolJson(): String =
            if (wiped) "[]" else String(poolRawJsonChars)

        fun wipe() {
            wiped = true
            scalarCopy.values.forEach { it.fill('\u0000') }
            poolRawJsonChars.fill('\u0000')
        }
    }

    private val ringLock = Any()
    private val scalarSecrets = LinkedHashMap<String, CharArray>(8)
    private val poolEntries = mutableListOf<RingPoolEntry>()

    private fun wipeScalarMap(map: MutableMap<String, CharArray>) {
        map.values.forEach { it.fill('\u0000') }
        map.clear()
    }

    private fun wipePoolList(list: MutableList<RingPoolEntry>) {
        list.forEach { it.zeroKey() }
        list.clear()
    }

    private fun putScalarInternal(field: String, value: String) {
        val prev = scalarSecrets.remove(field)
        prev?.fill('\u0000')
        val clean = value.trim()
        if (clean.isNotEmpty()) {
            scalarSecrets[field] = clean.toCharArray()
        }
    }

    private fun getScalarInternal(field: String): String =
        scalarSecrets[field]?.let { String(it) } ?: ""

    private fun replacePoolInternal(profiles: List<VaultManager.Companion.AiPoolProfile>) {
        wipePoolList(poolEntries)
        profiles.forEach { p ->
            poolEntries.add(
                RingPoolEntry(
                    id = p.id,
                    label = p.label,
                    provider = p.provider,
                    endpointUrl = p.endpointUrl,
                    apiKeyChars = p.apiKey.toCharArray(),
                    modelId = p.modelId,
                    enabled = p.enabled,
                    priority = p.priority,
                    roles = p.roles.toList(),
                    thinkingDisabled = p.thinkingDisabled,
                    allowLoopback = p.allowLoopback,
                    supportsVision = p.supportsVision,
                    thinkingMode = p.thinkingMode
                )
            )
        }
    }

    fun clearAll() {
        synchronized(ringLock) {
            wipeScalarMap(scalarSecrets)
            wipePoolList(poolEntries)
        }
    }

    fun getSecret(field: String): String {
        if (field !in LEGACY_SLOT_FIELDS) return ""
        return synchronized(ringLock) { getScalarInternal(field) }
    }

    fun setSecret(field: String, value: String): Boolean {
        if (field !in LEGACY_SLOT_FIELDS) return false
        synchronized(ringLock) {
            putScalarInternal(field, value)
        }
        return true
    }

    fun resolveRoleAlias(keyOrRole: String): String {
        val trimmed = keyOrRole.trim()
        return synchronized(ringLock) {
            when (trimmed) {
                "__NATIVE_TRAINER__" -> getScalarInternal("trainerKey").ifEmpty { getScalarInternal("visionKey") }
                "__NATIVE_TRAINER_BACKUP__" -> getScalarInternal("trainerBackupKey")
                "__NATIVE_TRAINER_CUSTOM__" -> getScalarInternal("trainerCustomKey")
                "__NATIVE_VISION__" -> getScalarInternal("visionKey").ifEmpty { getScalarInternal("trainerKey") }
                "__NATIVE_VISION_BACKUP__" -> getScalarInternal("visionBackupKey")
                "__NATIVE_VISION_CUSTOM__" -> getScalarInternal("visionCustomKey")
                "__NATIVE_ALERTS_TOKEN__" -> getScalarInternal("alertsInUaToken")
                "__BACKUP_TRAINER__" -> {
                    val t = getScalarInternal("trainerKey")
                    val b = getScalarInternal("trainerBackupKey")
                    val v = getScalarInternal("visionKey")
                    when {
                        b.isNotEmpty() && b != t -> b
                        v.isNotEmpty() && v != t -> v
                        else -> ""
                    }
                }
                "__BACKUP_VISION__" -> {
                    val t = getScalarInternal("trainerKey")
                    val v = getScalarInternal("visionKey")
                    val b = getScalarInternal("visionBackupKey")
                    when {
                        b.isNotEmpty() && b != v -> b
                        t.isNotEmpty() && t != v -> t
                        else -> ""
                    }
                }
                else -> trimmed
            }
        }
    }

    fun isGoogleKeyEntry(provider: String, endpointUrl: String, apiKey: String): Boolean {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return false
        val prov = provider.trim().lowercase()
        val url = endpointUrl.trim().lowercase()
        return prov == "google" ||
            prov == "gemini" ||
            url.contains("generativelanguage.googleapis.com") ||
            cleanKey.startsWith("AIza")
    }

    fun collectGoogleKeys(): List<String> = synchronized(ringLock) {
        val keys = mutableListOf<String>()
        listOf("trainerKey", "trainerBackupKey", "visionKey", "visionBackupKey").forEach { f ->
            val v = getScalarInternal(f)
            if (v.isNotEmpty()) keys.add(v)
        }
        val tCustom = getScalarInternal("trainerCustomKey")
        if (tCustom.startsWith("AIza")) keys.add(tCustom)
        val vCustom = getScalarInternal("visionCustomKey")
        if (vCustom.startsWith("AIza")) keys.add(vCustom)
        poolEntries.forEach { entry ->
            if (!entry.enabled || entry.apiKeyChars.isEmpty()) return@forEach
            val keyStr = String(entry.apiKeyChars).trim()
            if (isGoogleKeyEntry(entry.provider, entry.endpointUrl, keyStr)) {
                keys.add(keyStr)
            }
        }
        keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun collectGroqKeys(): List<String> = synchronized(ringLock) {
        val keys = mutableListOf<String>()
        poolEntries.filter {
            it.enabled &&
                (it.provider == "groq" || it.endpointUrl.contains("api.groq.com", ignoreCase = true)) &&
                it.apiKeyChars.isNotEmpty()
        }.forEach { keys.add(String(it.apiKeyChars)) }
        val tk = getScalarInternal("trainerCustomKey")
        if (tk.startsWith("gsk_")) keys.add(tk)
        val vk = getScalarInternal("visionCustomKey")
        if (vk.startsWith("gsk_")) keys.add(vk)
        keys.distinct()
    }

    fun getRawPoolList(): List<VaultManager.Companion.AiPoolProfile> = synchronized(ringLock) {
        poolEntries.map { it.toProfile() }
    }

    fun getRawPoolJson(): String = synchronized(ringLock) {
        val arr = JSONArray()
        poolEntries.forEach { arr.put(it.toProfile().toRawJson()) }
        arr.toString()
    }

    fun getSanitizedPoolJson(): String = synchronized(ringLock) {
        val arr = JSONArray()
        poolEntries.forEach { arr.put(it.toProfile().toSanitizedJson()) }
        arr.toString()
    }

    fun getPoolProfileById(profileId: String): VaultManager.Companion.AiPoolProfile? = synchronized(ringLock) {
        val target = profileId.trim()
        poolEntries.firstOrNull { it.id == target }?.toProfile()
    }

    fun upsertPoolProfile(profileJson: String): Boolean = synchronized(ringLock) {
        val incoming = runCatching { JSONObject(profileJson) }.getOrNull() ?: return@synchronized false
        val current = poolEntries.map { it.toProfile() }.toMutableList()
        val id = incoming.optString("id", "").trim().take(64).ifEmpty {
            "pool_${System.currentTimeMillis()}_${current.size + 1}"
        }
        val existing = current.firstOrNull { it.id == id }
        val suppliedKey = incoming.optString("apiKey", "").trim().take(512)
        val preserveExistingKey = incoming.optBoolean("keepExistingKey", true)
        val finalKey = when {
            suppliedKey.isNotEmpty() -> suppliedKey
            preserveExistingKey && existing != null -> existing.apiKey
            else -> ""
        }
        val provider = incoming.optString("provider", existing?.provider ?: "custom").trim().lowercase().take(32).ifEmpty { "custom" }
        val endpoint = incoming.optString("endpointUrl", existing?.endpointUrl ?: "").trim().take(320)
        val model = incoming.optString("modelId", existing?.modelId ?: "").trim().take(160)
        val label = incoming.optString("label", existing?.label ?: "").trim().take(64).ifEmpty { "$provider · $model".take(64) }
        val enabled = if (incoming.has("enabled")) incoming.optBoolean("enabled", true) else (existing?.enabled ?: true)
        val priority = if (incoming.has("priority")) incoming.optInt("priority", 50).coerceIn(1, 999) else (existing?.priority ?: ((current.size + 1) * 10))
        val rolesList = mutableListOf<String>()
        val rArr = incoming.optJSONArray("roles")
        if (rArr != null) {
            for (i in 0 until minOf(rArr.length(), 8)) {
                val r = rArr.optString(i, "").trim()
                if (r.isNotEmpty() && r !in rolesList) rolesList.add(r)
            }
        } else if (existing != null) {
            rolesList.addAll(existing.roles)
        }
        if (rolesList.isEmpty()) rolesList.addAll(listOf("trainer_chat", "auto_push"))
        val isLoopbackHost = endpoint.startsWith("http://127.0.0.1", ignoreCase = true) ||
            endpoint.startsWith("https://127.0.0.1", ignoreCase = true)
        val rawThinkingDisabled = if (incoming.has("thinkingDisabled")) incoming.optBoolean("thinkingDisabled", false) else (existing?.thinkingDisabled ?: (provider == "zai"))
        val rawThinkingMode = if (incoming.has("thinkingMode")) incoming.optString("thinkingMode", "") else (existing?.thinkingMode ?: "")
        val thinkingMode = VaultManager.normalizeThinkingMode(rawThinkingMode, rawThinkingDisabled)
        val thinkingDisabled = rawThinkingDisabled || thinkingMode == "off"
        val allowLoopback = (if (incoming.has("allowLoopback")) incoming.optBoolean("allowLoopback", false) else (existing?.allowLoopback ?: (provider == "termux" || isLoopbackHost))) && (provider == "termux" || isLoopbackHost)
        val supportsVision = if (incoming.has("supportsVision")) incoming.optBoolean("supportsVision", false) else (existing?.supportsVision ?: false)

        val updated = VaultManager.Companion.AiPoolProfile(
            id = id,
            label = label,
            provider = provider,
            endpointUrl = endpoint,
            apiKey = finalKey,
            modelId = model,
            enabled = enabled,
            priority = priority,
            roles = rolesList,
            thinkingDisabled = thinkingDisabled,
            allowLoopback = allowLoopback,
            supportsVision = supportsVision,
            thinkingMode = thinkingMode
        )
        current.removeAll { it.id == id }
        if (current.size >= 24) return@synchronized false
        current.add(updated)
        val sorted = current.sortedWith(compareBy<VaultManager.Companion.AiPoolProfile> { it.priority }.thenBy { it.label })
        replacePoolInternal(sorted)
        true
    }

    fun deletePoolProfile(profileId: String): Boolean = synchronized(ringLock) {
        val targetId = profileId.trim()
        val idx = poolEntries.indexOfFirst { it.id == targetId }
        if (idx < 0) return@synchronized false
        val removed = poolEntries.removeAt(idx)
        removed.zeroKey()
        true
    }

    fun getStatusJson(): JSONObject = synchronized(ringLock) {
        val out = JSONObject()
        var scalarActive = 0
        SLOT_STATUS_META.forEach { meta ->
            val v = getScalarInternal(meta.field)
            if (v.isNotEmpty()) scalarActive++
            out.put(meta.hasKeyField, v.isNotEmpty())
            out.put(meta.maskedField, VaultManager.maskSecret(v))
        }
        val poolArr = JSONArray()
        var poolEnabledWithKey = 0
        poolEntries.forEach { entry ->
            val prof = entry.toProfile()
            if (prof.enabled && (prof.apiKey.isNotEmpty() || prof.allowLoopback)) {
                poolEnabledWithKey++
            }
            poolArr.put(prof.toSanitizedJson())
        }
        out.put("aiPoolCount", poolEntries.size)
        out.put("aiPool", poolArr)
        out.put(
            "keyRing",
            JSONObject()
                .put("storageEngine", "CharArray+Wipe")
                .put("scalarActiveCount", scalarActive)
                .put("poolTotalCount", poolEntries.size)
                .put("poolActiveCount", poolEnabledWithKey)
                .put("totalConfiguredCount", scalarActive + poolEnabledWithKey)
        )
        out
    }

    fun getSummaryJson(hasActiveSession: Boolean, activeSlot: Int, sessionGen: Long): JSONObject = synchronized(ringLock) {
        if (!hasActiveSession || activeSlot !in 0..1) {
            return@synchronized JSONObject()
                .put("unlocked", false)
                .put("scalarActiveCount", 0)
                .put("poolTotalCount", 0)
                .put("poolActiveCount", 0)
                .put("totalConfiguredCount", 0)
                .put("storageEngine", "CharArray+Wipe")
        }
        var scalarActive = 0
        LEGACY_SLOT_FIELDS.forEach { f ->
            if (scalarSecrets[f]?.isNotEmpty() == true) scalarActive++
        }
        val poolEnabled = poolEntries.count { it.enabled && (it.apiKeyChars.isNotEmpty() || it.allowLoopback) }
        JSONObject()
            .put("unlocked", true)
            .put("slot", activeSlot)
            .put("sessionGen", sessionGen)
            .put("scalarActiveCount", scalarActive)
            .put("poolTotalCount", poolEntries.size)
            .put("poolActiveCount", poolEnabled)
            .put("totalConfiguredCount", scalarActive + poolEnabled)
            .put("storageEngine", "CharArray+Wipe")
    }

    fun exportRawJson(): JSONObject = synchronized(ringLock) {
        val out = JSONObject()
        LEGACY_SLOT_FIELDS.forEach { f -> out.put(f, getScalarInternal(f)) }
        val poolArr = JSONArray()
        poolEntries.forEach { poolArr.put(it.toProfile().toRawJson()) }
        out.put("aiPool", poolArr)
        out
    }

    fun restoreFromJson(obj: JSONObject?) {
        if (obj == null) return
        synchronized(ringLock) {
            LEGACY_SLOT_FIELDS.forEach { f ->
                if (obj.has(f)) {
                    putScalarInternal(f, obj.optString(f, ""))
                }
            }
            if (obj.has("aiPool")) {
                val arr = obj.optJSONArray("aiPool")
                replacePoolInternal(VaultManager.parseAiPoolJson(arr?.toString() ?: "[]"))
            } else if (obj.has("aiPoolJson")) {
                replacePoolInternal(VaultManager.parseAiPoolJson(obj.optString("aiPoolJson", "[]")))
            }
        }
    }

    fun loadFromDecryptedSlotJsonAndSanitize(jsonStr: String): String {
        return try {
            val root = JSONObject(jsonStr)
            val apiKeys = root.optJSONObject("apiKeys")
            synchronized(ringLock) {
                wipeScalarMap(scalarSecrets)
                wipePoolList(poolEntries)
                if (apiKeys != null) {
                    SLOT_STATUS_META.forEach { meta ->
                        val valStr = apiKeys.optString(meta.field, "").trim()
                        if (valStr.isNotEmpty()) {
                            scalarSecrets[meta.field] = valStr.toCharArray()
                        }
                        apiKeys.put(meta.field, "")
                        apiKeys.put(meta.hasKeyField, valStr.isNotEmpty())
                        apiKeys.put(meta.maskedField, VaultManager.maskSecret(valStr))
                    }
                    val poolRawArr = apiKeys.optJSONArray("aiPool")
                    val poolList = VaultManager.parseAiPoolJson(poolRawArr?.toString() ?: "[]")
                    replacePoolInternal(poolList)
                    val sanitizedPoolArr = JSONArray()
                    poolList.forEach { sanitizedPoolArr.put(it.toSanitizedJson()) }
                    apiKeys.put("aiPool", sanitizedPoolArr)
                }
            }
            root.toString()
        } catch (_: Exception) {
            clearAll()
            jsonStr
        }
    }

    fun snapshotForStorage(): RingSnapshot = synchronized(ringLock) {
        val scalarMap = LinkedHashMap<String, CharArray>(scalarSecrets.size)
        scalarSecrets.forEach { (k, v) -> scalarMap[k] = v.copyOf() }
        val poolArr = JSONArray()
        poolEntries.forEach { poolArr.put(it.toProfile().toRawJson()) }
        RingSnapshot(scalarMap, poolArr.toString().toCharArray())
    }

    fun injectSnapshotForStorage(jsPayloadBytes: ByteArray, snapshot: RingSnapshot): ByteArray {
        return try {
            val root = JSONObject(String(jsPayloadBytes, Charsets.UTF_8))
            val apiKeys = root.optJSONObject("apiKeys") ?: JSONObject().also { root.put("apiKeys", it) }
            SLOT_STATUS_META.forEach { meta ->
                apiKeys.put(meta.field, snapshot.getScalar(meta.field))
                apiKeys.remove(meta.hasKeyField)
                apiKeys.remove(meta.maskedField)
            }
            val nativePool = VaultManager.parseAiPoolJson(snapshot.getPoolJson())
            val nativeArr = JSONArray()
            nativePool.forEach { nativeArr.put(it.toRawJson()) }
            apiKeys.put("aiPool", nativeArr)
            root.toString().toByteArray(Charsets.UTF_8)
        } catch (_: Exception) {
            jsPayloadBytes
        }
    }
}
