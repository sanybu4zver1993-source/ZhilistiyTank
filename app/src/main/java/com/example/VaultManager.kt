package com.example

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.CookieManager
import android.webkit.WebStorage
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class VaultManager(private val context: Context) {
    private val vaultFile = File(context.noBackupFilesDir, "tank_state.bin")
    private val vaultTempFile = File(context.noBackupFilesDir, "tank_state.bin.tmp")
    private val metaPrefs = context.getSharedPreferences("TankVaultMeta", Context.MODE_PRIVATE)

    private val keyAlias = "veiny_tank_hw_pepper_v1"
    private val panicAlias = "veiny_tank_panic_mac_v1"
    private val slotSize = 2 * 1024 * 1024 // 2 MB fixed encrypted slot (4 MB total container)
    private val headerSize = 16 + 12 // 16B salt + 12B IV (no plaintext length metadata)
    private val gcmTagBytes = 16
    private val pbkdf2Iterations = 120_000
    private val maxDecompressedBytes = 16 * 1024 * 1024

    companion object {
        private val sessionLock = Any()
        private var activeSlot: Int = -1
        private var sessionKeyBytes: ByteArray? = null
        private var sessionSalt: ByteArray? = null
        private var sessionGeneration: Long = 0L

        // Active slot compressed usage metrics (slot-neutral, cleared on lock)
        private var sessionUsedBytes: Int = 0
        private var sessionCapacityBytes: Int = 0

        // Secrets kept strictly in native Kotlin RAM while Vault is unlocked
        private var secretTrainerKey: String = ""
        private var secretTrainerBackupKey: String = ""
        private var secretTrainerCustomKey: String = ""
        private var secretVisionKey: String = ""
        private var secretVisionBackupKey: String = ""
        private var secretVisionCustomKey: String = ""
        private var secretAlertsInUaToken: String = ""
        private var secretAiPoolJson: String = "[]"

        data class AiPoolProfile(
            val id: String,
            val label: String,
            val provider: String,
            val endpointUrl: String,
            val apiKey: String,
            val modelId: String,
            val enabled: Boolean = true,
            val priority: Int = 50,
            val roles: List<String> = listOf("trainer_chat", "auto_push", "vision"),
            val thinkingDisabled: Boolean = false,
            val allowLoopback: Boolean = false,
            val supportsVision: Boolean = false
        ) {
            fun toRawJson(): JSONObject {
                val rArr = JSONArray()
                roles.forEach { rArr.put(it) }
                return JSONObject()
                    .put("id", id)
                    .put("label", label)
                    .put("provider", provider)
                    .put("endpointUrl", endpointUrl)
                    .put("apiKey", apiKey)
                    .put("modelId", modelId)
                    .put("enabled", enabled)
                    .put("priority", priority)
                    .put("roles", rArr)
                    .put("thinkingDisabled", thinkingDisabled)
                    .put("allowLoopback", allowLoopback)
                    .put("supportsVision", supportsVision)
            }

            fun toSanitizedJson(): JSONObject {
                val rArr = JSONArray()
                roles.forEach { rArr.put(it) }
                return JSONObject()
                    .put("id", id)
                    .put("label", label)
                    .put("provider", provider)
                    .put("endpointUrl", endpointUrl)
                    .put("apiKey", "")
                    .put("hasKey", apiKey.isNotEmpty())
                    .put("apiKeyMasked", maskSecret(apiKey))
                    .put("modelId", modelId)
                    .put("enabled", enabled)
                    .put("priority", priority)
                    .put("roles", rArr)
                    .put("thinkingDisabled", thinkingDisabled)
                    .put("allowLoopback", allowLoopback)
                    .put("supportsVision", supportsVision)
            }
        }

        data class NativeSecretsBundle(
            val trainerKey: String = "",
            val trainerBackupKey: String = "",
            val trainerCustomKey: String = "",
            val visionKey: String = "",
            val visionBackupKey: String = "",
            val visionCustomKey: String = "",
            val alertsInUaToken: String = "",
            val aiPoolJson: String = "[]"
        )

        @Volatile
        var webViewWipeHook: (() -> Unit)? = null

        fun hasActiveSession(): Boolean = synchronized(sessionLock) {
            activeSlot in 0..1 && sessionKeyBytes != null && sessionSalt != null
        }

        fun getActiveSlot(): Int = synchronized(sessionLock) { activeSlot }

        fun getSessionGeneration(): Long = synchronized(sessionLock) { sessionGeneration }

        fun getVaultUsageJson(): JSONObject = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) {
                return@synchronized JSONObject().put("unlocked", false)
            }
            val cap = maxOf(1, sessionCapacityBytes)
            val pct = ((sessionUsedBytes * 100L) / cap).toInt().coerceIn(0, 100)
            JSONObject()
                .put("unlocked", true)
                .put("usedBytes", sessionUsedBytes)
                .put("capacityBytes", sessionCapacityBytes)
                .put("usagePct", pct)
        }

        fun maskSecret(raw: String): String {
            val s = raw.trim()
            if (s.isEmpty()) return ""
            if (s.length <= 8) return "••••" + s.takeLast(2)
            return s.take(4) + "••••" + s.takeLast(4)
        }

        fun getNativeSecret(field: String): String = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return ""
            when (field) {
                "trainerKey" -> secretTrainerKey
                "trainerBackupKey" -> secretTrainerBackupKey
                "trainerCustomKey" -> secretTrainerCustomKey
                "visionKey" -> secretVisionKey
                "visionBackupKey" -> secretVisionBackupKey
                "visionCustomKey" -> secretVisionCustomKey
                "alertsInUaToken" -> secretAlertsInUaToken
                else -> ""
            }
        }

        fun setNativeSecret(field: String, value: String): Boolean = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return false
            val clean = value.trim()
            when (field) {
                "trainerKey" -> secretTrainerKey = clean
                "trainerBackupKey" -> secretTrainerBackupKey = clean
                "trainerCustomKey" -> secretTrainerCustomKey = clean
                "visionKey" -> secretVisionKey = clean
                "visionBackupKey" -> secretVisionBackupKey = clean
                "visionCustomKey" -> secretVisionCustomKey = clean
                "alertsInUaToken" -> secretAlertsInUaToken = clean
                else -> return false
            }
            true
        }

        fun parseAiPoolJson(rawJson: String?): List<AiPoolProfile> {
            val arr = runCatching { JSONArray(rawJson?.ifBlank { "[]" } ?: "[]") }.getOrDefault(JSONArray())
            val out = mutableListOf<AiPoolProfile>()
            for (i in 0 until minOf(arr.length(), 24)) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim().take(64).ifEmpty { "pool_${i + 1}" }
                val provider = o.optString("provider", "custom").trim().lowercase().take(32).ifEmpty { "custom" }
                val endpoint = o.optString("endpointUrl", "").trim().take(320)
                val key = o.optString("apiKey", "").trim().take(512)
                val model = o.optString("modelId", "").trim().take(160)
                val label = o.optString("label", "").trim().take(64).ifEmpty { "$provider ($model)".take(64) }
                val enabled = o.optBoolean("enabled", true)
                val priority = o.optInt("priority", (i + 1) * 10).coerceIn(1, 999)
                val rolesList = mutableListOf<String>()
                val rArr = o.optJSONArray("roles")
                if (rArr != null) {
                    for (rIdx in 0 until minOf(rArr.length(), 8)) {
                        val r = rArr.optString(rIdx, "").trim()
                        if (r.isNotEmpty() && r !in rolesList) rolesList.add(r)
                    }
                }
                if (rolesList.isEmpty()) {
                    rolesList.addAll(listOf("trainer_chat", "auto_push"))
                }
                val isLoopbackHost = endpoint.startsWith("http://127.0.0.1", ignoreCase = true) ||
                    endpoint.startsWith("https://127.0.0.1", ignoreCase = true)
                out.add(
                    AiPoolProfile(
                        id = id,
                        label = label,
                        provider = provider,
                        endpointUrl = endpoint,
                        apiKey = key,
                        modelId = model,
                        enabled = enabled,
                        priority = priority,
                        roles = rolesList,
                        thinkingDisabled = o.optBoolean("thinkingDisabled", provider == "zai"),
                        allowLoopback = o.optBoolean("allowLoopback", provider == "termux" || isLoopbackHost) && (provider == "termux" || isLoopbackHost),
                        supportsVision = o.optBoolean("supportsVision", false)
                    )
                )
            }
            return out.sortedWith(compareBy<AiPoolProfile> { it.priority }.thenBy { it.label })
        }

        fun getRawAiPoolList(): List<AiPoolProfile> = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized emptyList()
            parseAiPoolJson(secretAiPoolJson)
        }

        fun getRawAiPoolJson(): String = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized "[]"
            val arr = JSONArray()
            parseAiPoolJson(secretAiPoolJson).forEach { arr.put(it.toRawJson()) }
            arr.toString()
        }

        fun getAiPoolSanitizedJson(): String = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized "[]"
            val arr = JSONArray()
            parseAiPoolJson(secretAiPoolJson).forEach { arr.put(it.toSanitizedJson()) }
            arr.toString()
        }

        fun getAiPoolProfileById(profileId: String): AiPoolProfile? = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized null
            parseAiPoolJson(secretAiPoolJson).firstOrNull { it.id == profileId.trim() }
        }

        fun upsertAiPoolProfile(profileJson: String): Boolean = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized false
            val incoming = runCatching { JSONObject(profileJson) }.getOrNull() ?: return@synchronized false
            val current = parseAiPoolJson(secretAiPoolJson).toMutableList()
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
            val thinkingDisabled = if (incoming.has("thinkingDisabled")) incoming.optBoolean("thinkingDisabled", false) else (existing?.thinkingDisabled ?: (provider == "zai"))
            val allowLoopback = (if (incoming.has("allowLoopback")) incoming.optBoolean("allowLoopback", false) else (existing?.allowLoopback ?: (provider == "termux" || isLoopbackHost))) && (provider == "termux" || isLoopbackHost)
            val supportsVision = if (incoming.has("supportsVision")) incoming.optBoolean("supportsVision", false) else (existing?.supportsVision ?: false)

            val updated = AiPoolProfile(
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
                supportsVision = supportsVision
            )
            current.removeAll { it.id == id }
            if (current.size >= 24) return@synchronized false
            current.add(updated)
            val nextArr = JSONArray()
            current.sortedWith(compareBy<AiPoolProfile> { it.priority }.thenBy { it.label }).forEach {
                nextArr.put(it.toRawJson())
            }
            secretAiPoolJson = nextArr.toString()
            true
        }

        fun deleteAiPoolProfile(profileId: String): Boolean = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized false
            val targetId = profileId.trim()
            val current = parseAiPoolJson(secretAiPoolJson).toMutableList()
            val removed = current.removeAll { it.id == targetId }
            if (!removed) return@synchronized false
            val nextArr = JSONArray()
            current.forEach { nextArr.put(it.toRawJson()) }
            secretAiPoolJson = nextArr.toString()
            true
        }

        fun getSecretsStatusJson(): JSONObject = synchronized(sessionLock) {
            val pool = parseAiPoolJson(secretAiPoolJson)
            val poolArr = JSONArray()
            pool.forEach { poolArr.put(it.toSanitizedJson()) }
            JSONObject()
                .put("hasTrainerKey", secretTrainerKey.isNotEmpty())
                .put("trainerKeyMasked", maskSecret(secretTrainerKey))
                .put("hasTrainerBackupKey", secretTrainerBackupKey.isNotEmpty())
                .put("trainerBackupKeyMasked", maskSecret(secretTrainerBackupKey))
                .put("hasTrainerCustomKey", secretTrainerCustomKey.isNotEmpty())
                .put("trainerCustomKeyMasked", maskSecret(secretTrainerCustomKey))
                .put("hasVisionKey", secretVisionKey.isNotEmpty())
                .put("visionKeyMasked", maskSecret(secretVisionKey))
                .put("hasVisionBackupKey", secretVisionBackupKey.isNotEmpty())
                .put("visionBackupKeyMasked", maskSecret(secretVisionBackupKey))
                .put("hasVisionCustomKey", secretVisionCustomKey.isNotEmpty())
                .put("visionCustomKeyMasked", maskSecret(secretVisionCustomKey))
                .put("hasAlertsInUaToken", secretAlertsInUaToken.isNotEmpty())
                .put("alertsInUaTokenMasked", maskSecret(secretAlertsInUaToken))
                .put("aiPoolCount", pool.size)
                .put("aiPool", poolArr)
        }

        fun exportNativeSecretsJson(): JSONObject = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized JSONObject()
            JSONObject()
                .put("trainerKey", secretTrainerKey)
                .put("trainerBackupKey", secretTrainerBackupKey)
                .put("trainerCustomKey", secretTrainerCustomKey)
                .put("visionKey", secretVisionKey)
                .put("visionBackupKey", secretVisionBackupKey)
                .put("visionCustomKey", secretVisionCustomKey)
                .put("alertsInUaToken", secretAlertsInUaToken)
                .put("aiPool", JSONArray(getRawAiPoolJson()))
        }

        fun restoreNativeSecretsFromJson(obj: JSONObject?) = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null || obj == null) return@synchronized
            if (obj.has("trainerKey")) secretTrainerKey = obj.optString("trainerKey", "").trim()
            if (obj.has("trainerBackupKey")) secretTrainerBackupKey = obj.optString("trainerBackupKey", "").trim()
            if (obj.has("trainerCustomKey")) secretTrainerCustomKey = obj.optString("trainerCustomKey", "").trim()
            if (obj.has("visionKey")) secretVisionKey = obj.optString("visionKey", "").trim()
            if (obj.has("visionBackupKey")) secretVisionBackupKey = obj.optString("visionBackupKey", "").trim()
            if (obj.has("visionCustomKey")) secretVisionCustomKey = obj.optString("visionCustomKey", "").trim()
            if (obj.has("alertsInUaToken")) secretAlertsInUaToken = obj.optString("alertsInUaToken", "").trim()
            if (obj.has("aiPool")) {
                val arr = obj.optJSONArray("aiPool")
                val normalized = JSONArray()
                parseAiPoolJson(arr?.toString() ?: "[]").forEach { normalized.put(it.toRawJson()) }
                secretAiPoolJson = normalized.toString()
            } else if (obj.has("aiPoolJson")) {
                val normalized = JSONArray()
                parseAiPoolJson(obj.optString("aiPoolJson", "[]")).forEach { normalized.put(it.toRawJson()) }
                secretAiPoolJson = normalized.toString()
            }
        }

        fun clearSessionInRam() {
            synchronized(sessionLock) {
                sessionKeyBytes?.fill(0)
                sessionKeyBytes = null
                sessionSalt?.fill(0)
                sessionSalt = null
                activeSlot = -1
                sessionUsedBytes = 0
                sessionCapacityBytes = 0
                secretTrainerKey = ""
                secretTrainerBackupKey = ""
                secretTrainerCustomKey = ""
                secretVisionKey = ""
                secretVisionBackupKey = ""
                secretVisionCustomKey = ""
                secretAlertsInUaToken = ""
                secretAiPoolJson = "[]"
                sessionGeneration += 1L
            }
        }

        internal fun setActiveSessionForUnitTest(slot: Int = 0) {
            synchronized(sessionLock) {
                activeSlot = slot
                sessionKeyBytes = ByteArray(32) { 0x11 }
                sessionSalt = ByteArray(16) { 0x22 }
                sessionGeneration += 1L
            }
        }
    }

    fun isInitialized(): Boolean {
        if (vaultTempFile.exists() && vaultFile.exists() && vaultFile.length() >= slotSize * 2L) {
            vaultTempFile.delete()
        }
        return vaultFile.exists() &&
            vaultFile.length() >= slotSize * 2L &&
            metaPrefs.getBoolean("vault_ready", false)
    }

    private fun slotAad(slotIndex: Int): ByteArray =
        "VeinyTankVault_v2_slot_$slotIndex".toByteArray(Charsets.UTF_8)

    private fun gzipCompress(raw: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream(maxOf(1024, raw.size / 3))
        GZIPOutputStream(baos).use { gz ->
            gz.write(raw)
        }
        return baos.toByteArray()
    }

    private fun maybeGunzip(data: ByteArray): ByteArray {
        if (data.size >= 2 && data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()) {
            val out = ByteArrayOutputStream(minOf(maxDecompressedBytes, maxOf(2048, data.size * 4)))
            GZIPInputStream(ByteArrayInputStream(data)).use { gz ->
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = gz.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxDecompressedBytes) {
                        throw IllegalStateException("Decompressed payload exceeds safety cap")
                    }
                    out.write(buf, 0, read)
                }
            }
            return out.toByteArray()
        }
        return data
    }

    private fun ensureHardwareKeys() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(keyAlias)) {
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
            kg.generateKey()
        }
        if (!ks.containsAlias(panicAlias)) {
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
            kg.init(
                KeyGenParameterSpec.Builder(panicAlias, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
            kg.generateKey()
        }
    }

    private fun ensureVaultContainer(target: File = vaultFile) {
        if (!target.exists() || target.length() != slotSize * 2L) {
            RandomAccessFile(target, "rw").use { raf ->
                raf.setLength(slotSize * 2L)
                val buf = ByteArray(65536)
                val sr = SecureRandom()
                val chunks = (slotSize * 2) / buf.size
                raf.seek(0)
                repeat(chunks) {
                    sr.nextBytes(buf)
                    raf.write(buf)
                }
                raf.fd.sync()
            }
        }
    }

    private fun deriveSlotKeyBytes(pin: String, salt: ByteArray): ByteArray {
        ensureHardwareKeys()
        val spec = PBEKeySpec(pin.toCharArray(), salt, pbkdf2Iterations, 256)
        val pbkdf2Bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()

        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val hwKey = ks.getKey(keyAlias, null) as SecretKey
        val mac = Mac.getInstance("HmacSHA256").apply { init(hwKey) }
        val finalKey = mac.doFinal(pbkdf2Bytes)
        pbkdf2Bytes.fill(0)
        return finalKey
    }

    private fun computePanicMac(pin: String): String {
        ensureHardwareKeys()
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val pKey = ks.getKey(panicAlias, null) as SecretKey
        val mac = Mac.getInstance("HmacSHA256").apply { init(pKey) }
        return mac.doFinal(pin.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * Writes compressed + AES-256-GCM (with AAD) slot payload into fixed 2MB slot.
     * Returns pair(compressedSizeBytes, plaintextCapacityBytes - 4).
     */
    private fun writeFullFixedSlot(slotIndex: Int, salt: ByteArray, keyBytes: ByteArray, rawJsonUtf8: ByteArray): Pair<Int, Int> {
        require(slotIndex in 0..1)
        require(salt.size == 16 && keyBytes.size == 32)

        val compressedPayload = gzipCompress(rawJsonUtf8)
        val plaintextCapacity = slotSize - headerSize - gcmTagBytes
        val maxPayload = plaintextCapacity - 4
        if (compressedPayload.size > maxPayload) {
            throw IllegalStateException("SLOT_OVERFLOW:${compressedPayload.size}:$maxPayload")
        }

        val sr = SecureRandom()
        val iv = ByteArray(12).also { sr.nextBytes(it) }
        val plainBuf = ByteArray(plaintextCapacity)
        ByteBuffer.wrap(plainBuf, 0, 4).putInt(compressedPayload.size)
        System.arraycopy(compressedPayload, 0, plainBuf, 4, compressedPayload.size)

        val keySpec = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
        cipher.updateAAD(slotAad(slotIndex))
        val ciphertext = cipher.doFinal(plainBuf)
        plainBuf.fill(0)

        // Atomic write via temp container + fsync + GCM verification + renameTo
        if (vaultTempFile.exists()) vaultTempFile.delete()
        val otherSlot = 1 - slotIndex
        RandomAccessFile(vaultTempFile, "rw").use { tmpRaf ->
            tmpRaf.setLength(slotSize * 2L)
            val copyBuf = ByteArray(65536)
            val chunks = slotSize / copyBuf.size
            if (vaultFile.exists() && vaultFile.length() == slotSize * 2L) {
                RandomAccessFile(vaultFile, "r").use { srcRaf ->
                    srcRaf.seek((otherSlot * slotSize).toLong())
                    tmpRaf.seek((otherSlot * slotSize).toLong())
                    repeat(chunks) {
                        srcRaf.readFully(copyBuf)
                        tmpRaf.write(copyBuf)
                    }
                }
            } else {
                tmpRaf.seek((otherSlot * slotSize).toLong())
                repeat(chunks) {
                    sr.nextBytes(copyBuf)
                    tmpRaf.write(copyBuf)
                }
            }

            tmpRaf.seek((slotIndex * slotSize).toLong())
            tmpRaf.write(salt)
            tmpRaf.write(iv)
            tmpRaf.write(ciphertext)
            tmpRaf.fd.sync()
        }

        // Verify temp file readability and GCM tag before replacing vaultFile
        if (!verifyWrittenSlotIntegrity(vaultTempFile, slotIndex, keyBytes)) {
            vaultTempFile.delete()
            throw IllegalStateException("Temp vault verification failed")
        }

        if (!vaultTempFile.renameTo(vaultFile)) {
            ensureVaultContainer(vaultFile)
            RandomAccessFile(vaultFile, "rw").use { raf ->
                raf.seek((slotIndex * slotSize).toLong())
                raf.write(salt)
                raf.write(iv)
                raf.write(ciphertext)
                raf.fd.sync()
            }
            vaultTempFile.delete()
        }
        return compressedPayload.size to maxPayload
    }

    private fun verifyWrittenSlotIntegrity(file: File, slotIndex: Int, keyBytes: ByteArray): Boolean {
        return try {
            if (!file.exists() || file.length() != slotSize * 2L) return false
            val salt = ByteArray(16)
            val iv = ByteArray(12)
            val ciphertext = ByteArray(slotSize - headerSize)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek((slotIndex * slotSize).toLong())
                raf.readFully(salt)
                raf.readFully(iv)
                raf.readFully(ciphertext)
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(slotAad(slotIndex))
            val plain = cipher.doFinal(ciphertext)
            val len = ByteBuffer.wrap(plain, 0, 4).int
            plain.fill(0)
            len in 0..(plain.size - 4)
        } catch (_: Exception) {
            false
        }
    }

    private data class DecryptedSlot(
        val salt: ByteArray,
        val keyBytes: ByteArray,
        val jsonStr: String,
        val compressedBytes: Int,
        val maxBytes: Int
    )

    private fun readAndDecryptSlot(slotIndex: Int, pin: String): DecryptedSlot? {
        if (!vaultFile.exists() || vaultFile.length() < slotSize * 2L) return null
        val salt = ByteArray(16)
        val iv = ByteArray(12)
        val ciphertext = ByteArray(slotSize - headerSize)

        RandomAccessFile(vaultFile, "r").use { raf ->
            raf.seek((slotIndex * slotSize).toLong())
            raf.readFully(salt)
            raf.readFully(iv)
            raf.readFully(ciphertext)
        }

        val keyBytes = deriveSlotKeyBytes(pin, salt)
        return try {
            val plain = try {
                val cipherV2 = Cipher.getInstance("AES/GCM/NoPadding")
                cipherV2.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                cipherV2.updateAAD(slotAad(slotIndex))
                cipherV2.doFinal(ciphertext)
            } catch (_: AEADBadTagException) {
                // Backward compatibility with v1 slots encrypted without AAD
                val cipherV1 = Cipher.getInstance("AES/GCM/NoPadding")
                cipherV1.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                cipherV1.doFinal(ciphertext)
            }

            val actualLen = ByteBuffer.wrap(plain, 0, 4).int
            val capacity = plain.size - 4
            if (actualLen < 0 || actualLen > capacity) {
                keyBytes.fill(0)
                plain.fill(0)
                return null
            }
            val payloadBytes = plain.copyOfRange(4, 4 + actualLen)
            plain.fill(0)
            val rawJsonBytes = maybeGunzip(payloadBytes)
            payloadBytes.fill(0)
            val jsonStr = String(rawJsonBytes, Charsets.UTF_8)
            rawJsonBytes.fill(0)
            DecryptedSlot(salt, keyBytes, jsonStr, actualLen, capacity)
        } catch (_: Exception) {
            keyBytes.fill(0)
            null
        }
    }

    /**
     * Extracts raw API secrets from decrypted slot JSON into Kotlin RAM and replaces them
     * with masked indicators before sending state JSON to the WebView.
     */
    private fun sanitizeStateForJsAndExtractSecrets(jsonStr: String): Pair<String, NativeSecretsBundle> {
        return try {
            val root = JSONObject(jsonStr)
            val apiKeys = root.optJSONObject("apiKeys")
            var bundle = NativeSecretsBundle()
            if (apiKeys != null) {
                val tKey = apiKeys.optString("trainerKey", "").trim()
                val tBk = apiKeys.optString("trainerBackupKey", "").trim()
                val tCust = apiKeys.optString("trainerCustomKey", "").trim()
                val vKey = apiKeys.optString("visionKey", "").trim()
                val vBk = apiKeys.optString("visionBackupKey", "").trim()
                val vCust = apiKeys.optString("visionCustomKey", "").trim()
                val aTok = apiKeys.optString("alertsInUaToken", "").trim()
                bundle = NativeSecretsBundle(tKey, tBk, tCust, vKey, vBk, vCust, aTok)

                apiKeys.put("trainerKey", "")
                apiKeys.put("trainerBackupKey", "")
                apiKeys.put("trainerCustomKey", "")
                apiKeys.put("visionKey", "")
                apiKeys.put("visionBackupKey", "")
                apiKeys.put("visionCustomKey", "")
                apiKeys.put("alertsInUaToken", "")

                apiKeys.put("hasTrainerKey", tKey.isNotEmpty())
                apiKeys.put("trainerKeyMasked", maskSecret(tKey))
                apiKeys.put("hasTrainerBackupKey", tBk.isNotEmpty())
                apiKeys.put("trainerBackupKeyMasked", maskSecret(tBk))
                apiKeys.put("hasTrainerCustomKey", tCust.isNotEmpty())
                apiKeys.put("trainerCustomKeyMasked", maskSecret(tCust))

                apiKeys.put("hasVisionKey", vKey.isNotEmpty())
                apiKeys.put("visionKeyMasked", maskSecret(vKey))
                apiKeys.put("hasVisionBackupKey", vBk.isNotEmpty())
                apiKeys.put("visionBackupKeyMasked", maskSecret(vBk))
                apiKeys.put("hasVisionCustomKey", vCust.isNotEmpty())
                apiKeys.put("visionCustomKeyMasked", maskSecret(vCust))

                apiKeys.put("hasAlertsInUaToken", aTok.isNotEmpty())
                apiKeys.put("alertsInUaTokenMasked", maskSecret(aTok))

                val poolRawArr = apiKeys.optJSONArray("aiPool")
                val poolList = parseAiPoolJson(poolRawArr?.toString() ?: "[]")
                val rawPoolNorm = JSONArray()
                val sanitizedPoolArr = JSONArray()
                poolList.forEach { prof ->
                    rawPoolNorm.put(prof.toRawJson())
                    sanitizedPoolArr.put(prof.toSanitizedJson())
                }
                apiKeys.put("aiPool", sanitizedPoolArr)
                bundle = bundle.copy(aiPoolJson = rawPoolNorm.toString())
            }
            root.toString() to bundle
        } catch (_: Exception) {
            jsonStr to NativeSecretsBundle()
        }
    }

    /**
     * Re-attaches native RAM secrets into the JS JSON payload right before compressing & encrypting to disk.
     */
    private fun injectNativeSecretsForStorage(
        jsPayloadBytes: ByteArray,
        secrets: NativeSecretsBundle
    ): ByteArray {
        return try {
            val root = JSONObject(String(jsPayloadBytes, Charsets.UTF_8))
            val apiKeys = root.optJSONObject("apiKeys") ?: JSONObject().also { root.put("apiKeys", it) }
            apiKeys.put("trainerKey", secrets.trainerKey)
            apiKeys.put("trainerBackupKey", secrets.trainerBackupKey)
            apiKeys.put("trainerCustomKey", secrets.trainerCustomKey)
            apiKeys.put("visionKey", secrets.visionKey)
            apiKeys.put("visionBackupKey", secrets.visionBackupKey)
            apiKeys.put("visionCustomKey", secrets.visionCustomKey)
            apiKeys.put("alertsInUaToken", secrets.alertsInUaToken)

            val nativePool = parseAiPoolJson(secrets.aiPoolJson)
            val nativeArr = JSONArray()
            nativePool.forEach { nativeArr.put(it.toRawJson()) }
            apiKeys.put("aiPool", nativeArr)

            listOf(
                "hasTrainerKey", "trainerKeyMasked",
                "hasTrainerBackupKey", "trainerBackupKeyMasked",
                "hasTrainerCustomKey", "trainerCustomKeyMasked",
                "hasVisionKey", "visionKeyMasked",
                "hasVisionBackupKey", "visionBackupKeyMasked",
                "hasVisionCustomKey", "visionCustomKeyMasked",
                "hasAlertsInUaToken", "alertsInUaTokenMasked"
            ).forEach { apiKeys.remove(it) }

            root.toString().toByteArray(Charsets.UTF_8)
        } catch (_: Exception) {
            jsPayloadBytes
        }
    }

    private fun writeRandomDummySlot1() {
        val sr = SecureRandom()
        val dummySalt = ByteArray(16).also { sr.nextBytes(it) }
        val dummyKey = ByteArray(32).also { sr.nextBytes(it) }
        val dummyJson = "{\"dossier\":{\"goal\":\"maintenance\"},\"events\":[],\"water\":0}".toByteArray(Charsets.UTF_8)
        writeFullFixedSlot(1, dummySalt, dummyKey, dummyJson)
        dummyKey.fill(0)
    }

    @Synchronized
    fun setupVaultSinglePin(realPin: String, initialRealJson: String): Boolean {
        if (realPin.length < 4) return false

        ensureHardwareKeys()
        if (vaultFile.exists()) vaultFile.delete()
        if (vaultTempFile.exists()) vaultTempFile.delete()

        val sr = SecureRandom()
        val realSalt = ByteArray(16).also { sr.nextBytes(it) }
        val realKey = deriveSlotKeyBytes(realPin, realSalt)
        val (usedBytes, maxBytes) = writeFullFixedSlot(0, realSalt, realKey, initialRealJson.toByteArray(Charsets.UTF_8))
        writeRandomDummySlot1()

        metaPrefs.edit()
            .putBoolean("vault_ready", true)
            .putInt("failed_attempts", 0)
            .putLong("lockout_until_ms", 0L)
            .remove("panic_mac")
            .commit()

        synchronized(sessionLock) {
            sessionKeyBytes?.fill(0)
            sessionSalt?.fill(0)
            activeSlot = 0
            sessionKeyBytes = realKey
            sessionSalt = realSalt
            sessionUsedBytes = usedBytes
            sessionCapacityBytes = maxBytes
            secretTrainerKey = ""
            secretTrainerBackupKey = ""
            secretTrainerCustomKey = ""
            secretVisionKey = ""
            secretVisionBackupKey = ""
            secretVisionCustomKey = ""
            secretAlertsInUaToken = ""
            secretAiPoolJson = "[]"
            sessionGeneration += 1L
        }
        return true
    }

    private fun padMinimumElapsed(startedAtMs: Long, minDurationMs: Long = 650L) {
        val elapsed = SystemClock.elapsedRealtime() - startedAtMs
        val rem = minDurationMs - elapsed
        if (rem > 0L) {
            try {
                Thread.sleep(rem)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    @Synchronized
    fun unlockOrWipe(pin: String): String {
        val out = JSONObject()
        if (!isInitialized()) {
            out.put("status", "UNINITIALIZED")
            return out.toString()
        }

        val now = System.currentTimeMillis()
        val lockoutUntil = metaPrefs.getLong("lockout_until_ms", 0L)
        if (now < lockoutUntil) {
            val waitSeconds = ((lockoutUntil - now + 999L) / 1000L).coerceAtLeast(1L)
            out.put("status", "THROTTLED")
            out.put("waitSeconds", waitSeconds)
            return out.toString()
        }

        val startedAtMs = SystemClock.elapsedRealtime()

        if (isPanicPin(pin)) {
            executeCryptoShredding()
            padMinimumElapsed(startedAtMs)
            out.put("status", "WIPED")
            out.put("slot", 1)
            out.put("sessionGen", getSessionGeneration())
            out.put("stateJson", "{}")
            return out.toString()
        }

        for (slot in 0..1) {
            val result = readAndDecryptSlot(slot, pin)
            if (result != null) {
                val (sanitizedForJs, secrets) = sanitizeStateForJsAndExtractSecrets(result.jsonStr)
                metaPrefs.edit()
                    .putInt("failed_attempts", 0)
                    .putLong("lockout_until_ms", 0L)
                    .commit()
                val newGen = synchronized(sessionLock) {
                    sessionKeyBytes?.fill(0)
                    sessionSalt?.fill(0)
                    activeSlot = slot
                    sessionKeyBytes = result.keyBytes
                    sessionSalt = result.salt
                    sessionUsedBytes = result.compressedBytes
                    sessionCapacityBytes = result.maxBytes
                    secretTrainerKey = secrets.trainerKey
                    secretTrainerBackupKey = secrets.trainerBackupKey
                    secretTrainerCustomKey = secrets.trainerCustomKey
                    secretVisionKey = secrets.visionKey
                    secretVisionBackupKey = secrets.visionBackupKey
                    secretVisionCustomKey = secrets.visionCustomKey
                    secretAlertsInUaToken = secrets.alertsInUaToken
                    secretAiPoolJson = secrets.aiPoolJson
                    sessionGeneration += 1L
                    sessionGeneration
                }
                padMinimumElapsed(startedAtMs)
                out.put("status", "OK")
                out.put("slot", slot)
                out.put("sessionGen", newGen)
                out.put("stateJson", sanitizedForJs)
                return out.toString()
            }
        }

        val fails = metaPrefs.getInt("failed_attempts", 0) + 1
        val cooldownSec = when {
            fails < 5 -> 0L
            fails == 5 -> 5L
            fails == 6 -> 15L
            fails == 7 -> 30L
            else -> 60L
        }
        metaPrefs.edit()
            .putInt("failed_attempts", fails)
            .putLong("lockout_until_ms", if (cooldownSec > 0) now + cooldownSec * 1000L else 0L)
            .commit()

        padMinimumElapsed(startedAtMs)
        out.put("status", "DENIED")
        if (cooldownSec > 0) out.put("waitSeconds", cooldownSec)
        return out.toString()
    }

    @Synchronized
    fun saveActiveSlot(jsonPayload: ByteArray): JSONObject {
        val out = JSONObject()
        val snapshot = synchronized(sessionLock) {
            val k = sessionKeyBytes ?: return out.put("status", "LOCKED")
            val s = sessionSalt ?: return out.put("status", "LOCKED")
            if (activeSlot !in 0..1) return out.put("status", "LOCKED")
            Triple(activeSlot, k.copyOf(), s.copyOf()) to NativeSecretsBundle(
                trainerKey = secretTrainerKey,
                trainerBackupKey = secretTrainerBackupKey,
                trainerCustomKey = secretTrainerCustomKey,
                visionKey = secretVisionKey,
                visionBackupKey = secretVisionBackupKey,
                visionCustomKey = secretVisionCustomKey,
                alertsInUaToken = secretAlertsInUaToken,
                aiPoolJson = secretAiPoolJson
            )
        }
        val (slotTriple, secretsBundle) = snapshot
        val (slot, keyCopy, saltCopy) = slotTriple
        return try {
            val fullPayload = injectNativeSecretsForStorage(
                jsonPayload,
                secretsBundle
            )
            val (usedBytes, maxBytes) = writeFullFixedSlot(slot, saltCopy, keyCopy, fullPayload)
            synchronized(sessionLock) {
                if (activeSlot == slot) {
                    sessionUsedBytes = usedBytes
                    sessionCapacityBytes = maxBytes
                }
            }
            val usagePct = ((usedBytes * 100L) / maxOf(1, maxBytes)).toInt().coerceIn(0, 100)
            out.put("status", "OK")
                .put("usedBytes", usedBytes)
                .put("capacityBytes", maxBytes)
                .put("usagePct", usagePct)
        } catch (e: IllegalStateException) {
            if (e.message?.startsWith("SLOT_OVERFLOW:") == true) {
                out.put("status", "OVERFLOW").put("error", e.message)
            } else {
                out.put("status", "ERROR").put("error", e.message ?: "Write error")
            }
        } catch (_: Exception) {
            out.put("status", "ERROR")
        } finally {
            keyCopy.fill(0)
            saltCopy.fill(0)
        }
    }

    @Synchronized
    fun changeCurrentSlotPin(oldPin: String, newPin: String): String {
        if (newPin.length < 4) return "INVALID_NEW_PIN"
        val currentSlot = synchronized(sessionLock) { activeSlot }
        if (currentSlot !in 0..1) return "LOCKED"

        val decrypted = readAndDecryptSlot(currentSlot, oldPin) ?: return "WRONG_PIN"
        decrypted.keyBytes.fill(0)

        val sr = SecureRandom()
        val newSalt = ByteArray(16).also { sr.nextBytes(it) }
        val newKey = deriveSlotKeyBytes(newPin, newSalt)
        val (usedBytes, maxBytes) = writeFullFixedSlot(currentSlot, newSalt, newKey, decrypted.jsonStr.toByteArray(Charsets.UTF_8))

        synchronized(sessionLock) {
            sessionKeyBytes?.fill(0)
            sessionSalt?.fill(0)
            activeSlot = currentSlot
            sessionKeyBytes = newKey
            sessionSalt = newSalt
            sessionUsedBytes = usedBytes
            sessionCapacityBytes = maxBytes
        }
        return "OK"
    }

    @Synchronized
    fun configureHiddenCodes(realPin: String, decoyPin: String, panicPin: String): String {
        val currentSlot = synchronized(sessionLock) { activeSlot }
        if (currentSlot != 0) return "DENIED"

        // Validate ALL inputs strictly BEFORE mutating Slot 1 or preferences
        if (decoyPin.isNotBlank() && (decoyPin.length < 4 || decoyPin == realPin)) {
            return "INVALID_DECOY"
        }
        if (panicPin.isNotBlank() && (panicPin.length < 4 || panicPin == realPin || panicPin == decoyPin)) {
            return "INVALID_PANIC"
        }

        val decrypted = readAndDecryptSlot(0, realPin) ?: return "WRONG_REAL_PIN"
        decrypted.keyBytes.fill(0)

        if (decoyPin.isNotBlank()) {
            val sr = SecureRandom()
            val decoySalt = ByteArray(16).also { sr.nextBytes(it) }
            val decoyKey = deriveSlotKeyBytes(decoyPin, decoySalt)
            val decoyJson = "{\"dossier\":{\"goal\":\"maintenance\",\"region\":\"\"},\"events\":[],\"water\":0,\"food\":{\"totalB\":0,\"totalF\":0,\"totalU\":0,\"totalKcal\":0},\"bodyBattery\":88}"
            writeFullFixedSlot(1, decoySalt, decoyKey, decoyJson.toByteArray(Charsets.UTF_8))
            decoyKey.fill(0)
        } else {
            writeRandomDummySlot1()
        }

        val editor = metaPrefs.edit()
        if (panicPin.isNotBlank()) {
            editor.putString("panic_mac", computePanicMac(panicPin))
        } else {
            editor.remove("panic_mac")
        }
        editor.commit()
        return "OK"
    }

    private fun isPanicPin(pin: String): Boolean {
        val storedHex = metaPrefs.getString("panic_mac", null) ?: return false
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val pKey = ks.getKey(panicAlias, null) as? SecretKey ?: return false
        val mac = Mac.getInstance("HmacSHA256").apply { init(pKey) }
        val digest = mac.doFinal(pin.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(digest.toByteArray(), storedHex.toByteArray())
    }

    @Synchronized
    fun executeCryptoShredding() {
        clearSessionInRam()
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(keyAlias)) ks.deleteEntry(keyAlias)
        if (ks.containsAlias(panicAlias)) ks.deleteEntry(panicAlias)
        ensureHardwareKeys()

        if (vaultTempFile.exists()) vaultTempFile.delete()
        if (vaultFile.exists()) {
            RandomAccessFile(vaultFile, "rw").use { raf ->
                val noise = ByteArray(65536)
                val sr = SecureRandom()
                val chunks = (slotSize * 2) / noise.size
                raf.seek(0)
                repeat(chunks) {
                    sr.nextBytes(noise)
                    raf.write(noise)
                }
                raf.fd.sync()
            }
            vaultFile.delete()
        }
        metaPrefs.edit().clear().commit()
        WaterSyncBus.clearAll(context)
        CoachScheduler.clearAll(context)
        VikaCallManager.clearAll(context)
        VaultGalleryManager.wipeAll(context)
        Handler(Looper.getMainLooper()).post {
            try {
                webViewWipeHook?.invoke()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies(null)
            } catch (_: Exception) {
            }
        }
    }
}
