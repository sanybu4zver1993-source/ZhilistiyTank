package com.example

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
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
    private val vaultBakFile = File(context.noBackupFilesDir, "tank_state.bin.bak")
    private val vaultTempFile = File(context.noBackupFilesDir, "tank_state.bin.tmp")
    private val metaPrefs = SystemPrefsMigrator.prefs(context, "vault_meta_state", "TankVaultMeta")

    // Legacy v1 Keystore aliases (kept only for backward migration & full shred)
    private val legacyKeyAlias = "veiny_tank_hw_pepper_v1"
    private val legacyPanicAlias = "veiny_tank_panic_mac_v1"

    // V2 separated slot peppers + constant-time code tag + anti-bruteforce bucket HMAC
    private val pepperS0Alias = "veiny_tank_pepper_s0_v2"
    private val pepperS1Alias = "veiny_tank_pepper_s1_v2"
    private val codeTagAlias = "veiny_tank_code_tag_v2"
    private val bucketHmacAlias = "veiny_tank_bucket_hmac_v2"

    private val testKeyPrefsName = "TankVaultTestKeyPrefs"
    private val slotSize = 2 * 1024 * 1024 // 2 MB fixed encrypted slot (4 MB total container)
    private val headerSize = 16 + 12 // 16B salt + 12B IV
    private val gcmTagBytes = 16
    private val pbkdf2Iterations = 120_000
    private val maxDecompressedBytes = 16 * 1024 * 1024

    // Quiet token-bucket anti-bruteforce limits
    private val bucketCapacity = 30
    private val bucketRefillIntervalMs = 10_000L

    companion object {
        private val sessionLock = Any()
        private var activeSlot: Int = -1
        private var sessionKeyBytes: ByteArray? = null // Active DEK (or legacy v1 slot key)
        private var sessionSalt: ByteArray? = null
        private var sessionGeneration: Long = 0L

        private var sessionUsedBytes: Int = 0
        private var sessionCapacityBytes: Int = 0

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
            val supportsVision: Boolean = false,
            val thinkingMode: String = if (thinkingDisabled) "off" else "auto"
        ) {
            fun toRawJson(): JSONObject {
                val rArr = JSONArray()
                roles.forEach { rArr.put(it) }
                val normMode = normalizeThinkingMode(thinkingMode, thinkingDisabled)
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
                    .put("thinkingDisabled", thinkingDisabled || normMode == "off")
                    .put("thinkingMode", normMode)
                    .put("allowLoopback", allowLoopback)
                    .put("supportsVision", supportsVision)
            }

            fun toSanitizedJson(): JSONObject {
                val rArr = JSONArray()
                roles.forEach { rArr.put(it) }
                val normMode = normalizeThinkingMode(thinkingMode, thinkingDisabled)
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
                    .put("thinkingDisabled", thinkingDisabled || normMode == "off")
                    .put("thinkingMode", normMode)
                    .put("allowLoopback", allowLoopback)
                    .put("supportsVision", supportsVision)
            }
        }

        fun normalizeThinkingMode(raw: String?, thinkingDisabled: Boolean = false): String {
            if (thinkingDisabled) return "off"
            return when (raw?.trim()?.lowercase()) {
                "off", "disabled", "none" -> "off"
                "minimal", "low", "fast" -> "minimal"
                else -> "auto"
            }
        }

        @Volatile
        var webViewWipeHook: (() -> Unit)? = null

        @Volatile
        var panicStopActiveMediaHook: (() -> Unit)? = null

        internal fun countDistinctSuffixRoots(candidates: List<String>): Int {
            val norms = candidates
                .map { it.trim().removeSuffix("=") }
                .filter { it.length >= 4 }
                .distinct()
                .sortedByDescending { it.length }
            if (norms.isEmpty()) return 0
            val roots = mutableListOf<String>()
            for (s in norms) {
                if (roots.none { it.endsWith(s) }) {
                    roots.add(s)
                }
            }
            return roots.size
        }

        internal fun computeBruteForceCost(cleanCandidates: List<String>): Int {
            val distinctRoots = countDistinctSuffixRoots(cleanCandidates)
            return when {
                distinctRoots <= 0 -> 0
                distinctRoots <= 2 -> 1 // Genuine manual '=' ring-buffer + currentCalc stream costs exactly 1 attempt
                else -> distinctRoots
            }
        }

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
            VaultKeyRing.getSecret(field)
        }

        fun setNativeSecret(field: String, value: String): Boolean = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return false
            VaultKeyRing.setSecret(field, value)
        }

        fun resolveSecretRole(keyOrRole: String): String = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) {
                val t = keyOrRole.trim()
                return@synchronized if (t.startsWith("__") && t.endsWith("__")) "" else t
            }
            VaultKeyRing.resolveRoleAlias(keyOrRole)
        }

        fun getKeyRingSummaryJson(): JSONObject = synchronized(sessionLock) {
            val active = activeSlot in 0..1 && sessionKeyBytes != null
            VaultKeyRing.getSummaryJson(active, activeSlot, sessionGeneration)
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
                val rawModel = o.optString("modelId", "").trim().take(160)
                val wasLegacyPhoneLlm = provider == "cloudflare" && AiModelPolicy.isLegacyPhoneLlmModel(rawModel)
                val model = AiModelPolicy.migrateLegacyModelId(provider, rawModel)
                val rawLabel = o.optString("label", "").trim().take(64)
                val label = when {
                    wasLegacyPhoneLlm && (rawLabel.isEmpty() || rawLabel.contains("PhoneLLM", ignoreCase = true) || rawLabel.contains("daily-phone", ignoreCase = true)) ->
                        "CF Llama 3.3 70B"
                    rawLabel.isEmpty() -> "$provider ($model)".take(64)
                    else -> rawLabel
                }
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
                val parsedThinkingDisabled = o.optBoolean("thinkingDisabled", provider == "zai")
                val parsedThinkingMode = normalizeThinkingMode(o.optString("thinkingMode", ""), parsedThinkingDisabled)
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
                        thinkingDisabled = parsedThinkingDisabled || parsedThinkingMode == "off",
                        allowLoopback = o.optBoolean("allowLoopback", provider == "termux" || isLoopbackHost) && (provider == "termux" || isLoopbackHost),
                        supportsVision = o.optBoolean("supportsVision", false),
                        thinkingMode = parsedThinkingMode
                    )
                )
            }
            return out.sortedWith(compareBy<AiPoolProfile> { it.priority }.thenBy { it.label })
        }

        fun getRawAiPoolList(): List<AiPoolProfile> = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized emptyList()
            VaultKeyRing.getRawPoolList()
        }

        fun getRawAiPoolJson(): String = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized "[]"
            VaultKeyRing.getRawPoolJson()
        }

        fun getAiPoolSanitizedJson(): String = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized "[]"
            VaultKeyRing.getSanitizedPoolJson()
        }

        fun getAiPoolProfileById(profileId: String): AiPoolProfile? = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized null
            VaultKeyRing.getPoolProfileById(profileId)
        }

        fun upsertAiPoolProfile(profileJson: String): Boolean = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized false
            VaultKeyRing.upsertPoolProfile(profileJson)
        }

        fun deleteAiPoolProfile(profileId: String): Boolean = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized false
            VaultKeyRing.deletePoolProfile(profileId)
        }

        fun getSecretsStatusJson(): JSONObject = synchronized(sessionLock) {
            VaultKeyRing.getStatusJson()
        }

        fun exportNativeSecretsJson(): JSONObject = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null) return@synchronized JSONObject()
            VaultKeyRing.exportRawJson()
        }

        fun restoreNativeSecretsFromJson(obj: JSONObject?) = synchronized(sessionLock) {
            if (activeSlot !in 0..1 || sessionKeyBytes == null || obj == null) return@synchronized
            VaultKeyRing.restoreFromJson(obj)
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
                VaultKeyRing.clearAll()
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

    private fun isRobolectricRuntime(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun b64Encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun b64Decode(str: String?): ByteArray? {
        if (str.isNullOrBlank()) return null
        return runCatching { Base64.decode(str, Base64.NO_WRAP) }.getOrNull()
    }

    // =========================================================================
    // Keystore / Software Test Keys (NO biometric invalidation / NO userAuth)
    // =========================================================================

    private fun hasHmacKey(alias: String): Boolean {
        if (isRobolectricRuntime()) {
            val sp = context.getSharedPreferences(testKeyPrefsName, Context.MODE_PRIVATE)
            return !sp.getString(alias, null).isNullOrBlank()
        }
        return runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            ks.containsAlias(alias) && ks.getKey(alias, null) is SecretKey
        }.getOrDefault(false)
    }

    private fun getExistingHmacKey(alias: String): SecretKey? {
        if (isRobolectricRuntime()) {
            val sp = context.getSharedPreferences(testKeyPrefsName, Context.MODE_PRIVATE)
            val bytes = b64Decode(sp.getString(alias, null)) ?: return null
            return SecretKeySpec(bytes, "HmacSHA256")
        }
        return runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            ks.getKey(alias, null) as? SecretKey
        }.getOrNull()
    }

    private fun getOrCreateHmacKey(alias: String): SecretKey {
        getExistingHmacKey(alias)?.let { return it }
        if (isRobolectricRuntime()) {
            val sp = context.getSharedPreferences(testKeyPrefsName, Context.MODE_PRIVATE)
            val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            sp.edit().putString(alias, b64Encode(keyBytes)).commit()
            return SecretKeySpec(keyBytes, "HmacSHA256")
        }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        )
        return kg.generateKey()
    }

    private fun deleteHmacKey(alias: String) {
        if (isRobolectricRuntime()) {
            context.getSharedPreferences(testKeyPrefsName, Context.MODE_PRIVATE)
                .edit().remove(alias).commit()
            return
        }
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
        }
    }

    private fun hmacWithAlias(alias: String, data: ByteArray, createIfMissing: Boolean): ByteArray? {
        val key = if (createIfMissing) getOrCreateHmacKey(alias) else getExistingHmacKey(alias) ?: return null
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(data)
    }

    private fun recordPepperProbes(updateS0: Boolean, updateS1: Boolean) {
        val editor = metaPrefs.edit()
        if (updateS0) {
            val sig0 = hmacWithAlias(pepperS0Alias, "VTPING_v2_S0".toByteArray(Charsets.UTF_8), true)
            if (sig0 != null) editor.putString("pepper_s0_probe", toHex(sig0))
        }
        if (updateS1) {
            val sig1 = hmacWithAlias(pepperS1Alias, "VTPING_v2_S1".toByteArray(Charsets.UTF_8), true)
            if (sig1 != null) editor.putString("pepper_s1_probe", toHex(sig1))
        }
        editor.commit()
    }

    /**
     * Never silently overwrite lost Keystore pepper on top of an intact container.
     * Exposes recovery flag so UI guides the user to restore from .tank backup.
     */
    fun isKeystoreRecoveryNeeded(): Boolean {
        if (!metaPrefs.getBoolean("vault_ready", false) || !vaultFile.exists()) return false
        val isV2 = metaPrefs.contains("dek_wrap_s0") || metaPrefs.getBoolean("slot0_wiped", false)
        if (!isV2) {
            return !hasHmacKey(legacyKeyAlias)
        }
        val slot0Wiped = metaPrefs.getBoolean("slot0_wiped", false)
        if (!slot0Wiped) {
            val probe0 = metaPrefs.getString("pepper_s0_probe", null)
            val actual0 = hmacWithAlias(pepperS0Alias, "VTPING_v2_S0".toByteArray(Charsets.UTF_8), false)?.let { toHex(it) }
            if (probe0 == null || actual0 == null || !MessageDigest.isEqual(probe0.toByteArray(), actual0.toByteArray())) {
                return true
            }
        }
        val probe1 = metaPrefs.getString("pepper_s1_probe", null)
        if (probe1 != null) {
            val actual1 = hmacWithAlias(pepperS1Alias, "VTPING_v2_S1".toByteArray(Charsets.UTF_8), false)?.let { toHex(it) }
            if (actual1 == null || !MessageDigest.isEqual(probe1.toByteArray(), actual1.toByteArray())) {
                return true
            }
        }
        return false
    }

    // =========================================================================
    // Initialization & Pending Wipe Recovery
    // =========================================================================

    @Synchronized
    fun completePendingWipeIfAny(): Boolean {
        if (!metaPrefs.getBoolean("wipe_pending", false)) return false
        val decoyIdsJson = metaPrefs.getString("pending_decoy_ids", null)
        val hasSurvivingDecoy = metaPrefs.getBoolean("pending_keep_decoy", false) &&
            hasHmacKey(pepperS1Alias) &&
            metaPrefs.contains("dek_wrap_s1")

        if (hasSurvivingDecoy) {
            val decoyIds = mutableSetOf<String>()
            if (!decoyIdsJson.isNullOrBlank()) {
                val arr = runCatching { JSONArray(decoyIdsJson) }.getOrNull()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val id = arr.optString(i, "").trim()
                        if (id.isNotEmpty()) decoyIds.add(id)
                    }
                }
            }
            performSlot0PhysicalShred(decoyIds, keepDecoyContainer = true)
        } else {
            executeFullContainerShred()
        }
        return true
    }

    fun isInitialized(): Boolean {
        completePendingWipeIfAny()
        if (vaultTempFile.exists() && vaultFile.exists() && vaultFile.length() >= slotSize * 2L) {
            vaultTempFile.delete()
        }
        val hasPrimary = vaultFile.exists() && vaultFile.length() >= slotSize * 2L
        val hasBak = vaultBakFile.exists() && vaultBakFile.length() >= slotSize * 2L
        return (hasPrimary || hasBak) && metaPrefs.getBoolean("vault_ready", false)
    }

    // =========================================================================
    // DEK Wrapping & Unwrapping (Independent S0/S1 Peppers)
    // =========================================================================

    private fun pbkdf2(secret: String, salt: ByteArray, iterations: Int = pbkdf2Iterations): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()
        return raw
    }

    private fun deriveKekFromPepper(pin: String, wrapSalt: ByteArray, pepperAlias: String, createPepper: Boolean = false): ByteArray? {
        val pBytes = pbkdf2(pin, wrapSalt)
        return try {
            hmacWithAlias(pepperAlias, pBytes, createIfMissing = createPepper)
        } finally {
            pBytes.fill(0)
        }
    }

    private fun wrapDekWithPin(dekBytes: ByteArray, pin: String, slotIndex: Int, role: String, pepperAlias: String): String {
        val sr = SecureRandom()
        val wrapSalt = ByteArray(16).also { sr.nextBytes(it) }
        val wrapIv = ByteArray(12).also { sr.nextBytes(it) }
        val kek = deriveKekFromPepper(pin, wrapSalt, pepperAlias, createPepper = true)
            ?: throw IllegalStateException("Keystore pepper missing for $pepperAlias")
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, wrapIv))
            cipher.updateAAD("VTDEK_v2|slot|$slotIndex|$role".toByteArray(Charsets.UTF_8))
            val ct = cipher.doFinal(dekBytes)
            val blob = ByteArray(16 + 12 + ct.size)
            System.arraycopy(wrapSalt, 0, blob, 0, 16)
            System.arraycopy(wrapIv, 0, blob, 16, 12)
            System.arraycopy(ct, 0, blob, 28, ct.size)
            b64Encode(blob)
        } finally {
            kek.fill(0)
        }
    }

    private fun unwrapDekWithPin(wrappedB64: String?, pin: String, slotIndex: Int, role: String, pepperAlias: String): ByteArray? {
        val blob = b64Decode(wrappedB64) ?: return null
        if (blob.size < 16 + 12 + 32 + 16) return null
        val wrapSalt = blob.copyOfRange(0, 16)
        val wrapIv = blob.copyOfRange(16, 28)
        val ct = blob.copyOfRange(28, blob.size)
        val kek = deriveKekFromPepper(pin, wrapSalt, pepperAlias, createPepper = false) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, wrapIv))
            cipher.updateAAD("VTDEK_v2|slot|$slotIndex|$role".toByteArray(Charsets.UTF_8))
            cipher.doFinal(ct)
        } catch (_: Exception) {
            null
        } finally {
            kek.fill(0)
        }
    }

    private fun wrapWithRawKey(secretBytes: ByteArray, wrappingKeyBytes: ByteArray, aad: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrappingKeyBytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(secretBytes)
        val combined = ByteArray(12 + ct.size)
        System.arraycopy(iv, 0, combined, 0, 12)
        System.arraycopy(ct, 0, combined, 12, ct.size)
        return b64Encode(combined)
    }

    private fun unwrapWithRawKey(blobB64: String?, wrappingKeyBytes: ByteArray, aad: String): ByteArray? {
        val combined = b64Decode(blobB64) ?: return null
        if (combined.size < 12 + 16) return null
        val iv = combined.copyOfRange(0, 12)
        val ct = combined.copyOfRange(12, combined.size)
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(wrappingKeyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    // =========================================================================
    // 4-Code Constant-Time Tags & Salted Verifiers (Real / Decoy / Panic / SOS)
    // =========================================================================

    private fun random32Hex(): String {
        val b = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return toHex(b)
    }

    private fun computeCodeTagHex(role: String, code: String, createIfMissing: Boolean): String? {
        val input = "VTTAG_v2|$role|$code".toByteArray(Charsets.UTF_8)
        val sig = hmacWithAlias(codeTagAlias, input, createIfMissing = createIfMissing) ?: return null
        return toHex(sig)
    }

    private fun matchesTag(storedHex: String?, role: String, code: String): Boolean {
        if (storedHex.isNullOrBlank()) return false
        val expectedHex = computeCodeTagHex(role, code, createIfMissing = false) ?: return false
        return MessageDigest.isEqual(storedHex.toByteArray(Charsets.US_ASCII), expectedHex.toByteArray(Charsets.US_ASCII))
    }

    private fun createSaltedCodeVerifier(role: String, code: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val dk = pbkdf2("$role|$code", salt, 60_000)
        val sig = try {
            hmacWithAlias(codeTagAlias, dk, createIfMissing = true) ?: dk.copyOf()
        } finally {
            dk.fill(0)
        }
        val combined = ByteArray(16 + sig.size)
        System.arraycopy(salt, 0, combined, 0, 16)
        System.arraycopy(sig, 0, combined, 16, sig.size)
        return b64Encode(combined)
    }

    private fun verifySaltedCodeVerifier(storedB64: String?, role: String, code: String): Boolean {
        val combined = b64Decode(storedB64) ?: return false
        if (combined.size != 48) return false
        val salt = combined.copyOfRange(0, 16)
        val expectedSig = combined.copyOfRange(16, 48)
        val dk = pbkdf2("$role|$code", salt, 60_000)
        val actualSig = try {
            hmacWithAlias(codeTagAlias, dk, createIfMissing = false) ?: return false
        } finally {
            dk.fill(0)
        }
        return MessageDigest.isEqual(expectedSig, actualSig)
    }

    // =========================================================================
    // Quiet Token-Bucket Anti-Bruteforce (Cap 30, +1/10s, HMAC + BOOT_COUNT)
    // =========================================================================

    private fun getBootCount(): Int {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        }.getOrDefault(0)
    }

    private fun signBucketState(tokens: Int, lastElapsedMs: Long, bootCount: Int): String {
        val msg = "VTBKT|$tokens|$lastElapsedMs|$bootCount".toByteArray(Charsets.UTF_8)
        val sig = hmacWithAlias(bucketHmacAlias, msg, createIfMissing = true) ?: ByteArray(32)
        return toHex(sig)
    }

    private fun readBucketTokens(): Pair<Int, Long> {
        val nowElapsed = SystemClock.elapsedRealtime()
        val boot = getBootCount()
        val storedTokens = metaPrefs.getInt("bkt_tokens", -1)
        val storedElapsed = metaPrefs.getLong("bkt_elapsed", -1L)
        val storedBoot = metaPrefs.getInt("bkt_boot", -1)
        val storedSig = metaPrefs.getString("bkt_sig", null)

        if (storedTokens < 0 || storedElapsed < 0L || storedSig == null) {
            return bucketCapacity to nowElapsed
        }
        val expectedSig = signBucketState(storedTokens, storedElapsed, storedBoot)
        if (!MessageDigest.isEqual(storedSig.toByteArray(Charsets.US_ASCII), expectedSig.toByteArray(Charsets.US_ASCII))) {
            // Tamper suspected: conservatively clamp to 1 token
            return 1 to nowElapsed
        }
        val effectiveElapsed = if (storedBoot != boot || nowElapsed < storedElapsed) {
            // Device rebooted: replenish gracefully while honoring boot boundary
            storedTokens + 5
        } else {
            val refill = ((nowElapsed - storedElapsed) / bucketRefillIntervalMs).toInt().coerceAtLeast(0)
            storedTokens + refill
        }
        return effectiveElapsed.coerceIn(0, bucketCapacity) to nowElapsed
    }

    private fun writeBucketTokens(tokens: Int, nowElapsed: Long = SystemClock.elapsedRealtime()) {
        val clamped = tokens.coerceIn(0, bucketCapacity)
        val boot = getBootCount()
        val sig = signBucketState(clamped, nowElapsed, boot)
        metaPrefs.edit()
            .putInt("bkt_tokens", clamped)
            .putLong("bkt_elapsed", nowElapsed)
            .putInt("bkt_boot", boot)
            .putString("bkt_sig", sig)
            .commit()
    }

    private fun resetBucketTokens() {
        writeBucketTokens(bucketCapacity)
    }

    // =========================================================================
    // Slot Serialization & Atomic Container I/O (.tmp -> fsync -> verify -> .bak -> mv)
    // =========================================================================

    private fun slotAad(slotIndex: Int): ByteArray =
        "VeinyTankVault_v2_slot_$slotIndex".toByteArray(Charsets.UTF_8)

    private fun gzipCompress(raw: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream(maxOf(1024, raw.size / 3))
        GZIPOutputStream(baos).use { gz -> gz.write(raw) }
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

    private fun normalizeContainerMtimes() {
        val neutralTime = (System.currentTimeMillis() / 3_600_000L) * 3_600_000L
        runCatching {
            if (vaultFile.exists()) vaultFile.setLastModified(neutralTime)
            if (vaultBakFile.exists()) vaultBakFile.setLastModified(neutralTime)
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

        if (vaultTempFile.exists()) vaultTempFile.delete()
        val otherSlot = 1 - slotIndex
        val sourceForOtherSlot = when {
            vaultFile.exists() && vaultFile.length() == slotSize * 2L -> vaultFile
            vaultBakFile.exists() && vaultBakFile.length() == slotSize * 2L -> vaultBakFile
            else -> null
        }

        RandomAccessFile(vaultTempFile, "rw").use { tmpRaf ->
            tmpRaf.setLength(slotSize * 2L)
            val copyBuf = ByteArray(65536)
            val chunks = slotSize / copyBuf.size
            if (sourceForOtherSlot != null) {
                RandomAccessFile(sourceForOtherSlot, "r").use { srcRaf ->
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

        if (!verifyWrittenSlotIntegrity(vaultTempFile, slotIndex, keyBytes)) {
            vaultTempFile.delete()
            throw IllegalStateException("Temp vault verification failed")
        }

        // Preserve previous verified vaultFile as .bak before atomic swap
        if (vaultFile.exists() && vaultFile.length() == slotSize * 2L) {
            runCatching {
                vaultFile.copyTo(vaultBakFile, overwrite = true)
            }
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
        normalizeContainerMtimes()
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
            val max = plain.size - 4
            plain.fill(0)
            len in 0..max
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

    private fun readAndDecryptSlotWithKey(slotIndex: Int, keyBytes: ByteArray): DecryptedSlot? {
        val candidates = listOf(vaultFile, vaultBakFile)
        for (source in candidates) {
            if (!source.exists() || source.length() < slotSize * 2L) continue
            val salt = ByteArray(16)
            val iv = ByteArray(12)
            val ciphertext = ByteArray(slotSize - headerSize)
            val readOk = runCatching {
                RandomAccessFile(source, "r").use { raf ->
                    raf.seek((slotIndex * slotSize).toLong())
                    raf.readFully(salt)
                    raf.readFully(iv)
                    raf.readFully(ciphertext)
                }
                true
            }.getOrDefault(false)
            if (!readOk) continue

            val dec = runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                cipher.updateAAD(slotAad(slotIndex))
                val plain = cipher.doFinal(ciphertext)
                val actualLen = ByteBuffer.wrap(plain, 0, 4).int
                val capacity = plain.size - 4
                if (actualLen < 0 || actualLen > capacity) {
                    plain.fill(0)
                    return@runCatching null
                }
                val payloadBytes = plain.copyOfRange(4, 4 + actualLen)
                plain.fill(0)
                val rawJsonBytes = maybeGunzip(payloadBytes)
                payloadBytes.fill(0)
                val jsonStr = String(rawJsonBytes, Charsets.UTF_8)
                rawJsonBytes.fill(0)
                DecryptedSlot(salt, keyBytes.copyOf(), jsonStr, actualLen, capacity)
            }.getOrNull()

            if (dec != null) return dec
        }
        return null
    }

    // Legacy v1 unlock fallback (single hardware pepper)
    private fun readAndDecryptSlotLegacyV1(slotIndex: Int, pin: String): DecryptedSlot? {
        if (!hasHmacKey(legacyKeyAlias)) return null
        val source = when {
            vaultFile.exists() && vaultFile.length() >= slotSize * 2L -> vaultFile
            vaultBakFile.exists() && vaultBakFile.length() >= slotSize * 2L -> vaultBakFile
            else -> return null
        }
        val salt = ByteArray(16)
        val iv = ByteArray(12)
        val ciphertext = ByteArray(slotSize - headerSize)
        RandomAccessFile(source, "r").use { raf ->
            raf.seek((slotIndex * slotSize).toLong())
            raf.readFully(salt)
            raf.readFully(iv)
            raf.readFully(ciphertext)
        }
        val keyBytes = deriveKekFromPepper(pin, salt, legacyKeyAlias, createPepper = false) ?: return null
        return try {
            val plain = try {
                val cipherV2 = Cipher.getInstance("AES/GCM/NoPadding")
                cipherV2.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                cipherV2.updateAAD(slotAad(slotIndex))
                cipherV2.doFinal(ciphertext)
            } catch (_: AEADBadTagException) {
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

    private fun readAndDecryptSlotV2(slotIndex: Int, pin: String): DecryptedSlot? {
        val wrapKey = if (slotIndex == 0) "dek_wrap_s0" else "dek_wrap_s1"
        val pepperAlias = if (slotIndex == 0) pepperS0Alias else pepperS1Alias
        val dek = unwrapDekWithPin(metaPrefs.getString(wrapKey, null), pin, slotIndex, "slot$slotIndex", pepperAlias)
            ?: return null
        return try {
            val dec = readAndDecryptSlotWithKey(slotIndex, dek)
            if (dec == null) {
                dek.fill(0)
                null
            } else {
                dek.fill(0)
                dec
            }
        } catch (t: Throwable) {
            dek.fill(0)
            null
        }
    }

    private fun writeRandomDummySlot1() {
        val sr = SecureRandom()
        val dummySalt = ByteArray(16).also { sr.nextBytes(it) }
        val dummyDek = ByteArray(32).also { sr.nextBytes(it) }
        val dummyJson = "{\"dossier\":{\"goal\":\"maintenance\"},\"events\":[],\"water\":0}".toByteArray(Charsets.UTF_8)
        writeFullFixedSlot(1, dummySalt, dummyDek, dummyJson)
        dummyDek.fill(0)
    }

    private fun saveSlot0SecurityMeta(hasDecoy: Boolean, decoyLen: Int, hasPanic: Boolean, panicLen: Int, hasSos: Boolean, sosLen: Int) {
        val dek0 = synchronized(sessionLock) {
            if (activeSlot == 0) sessionKeyBytes?.copyOf() else null
        } ?: return
        try {
            val obj = JSONObject()
                .put("hasDecoy", hasDecoy)
                .put("decoyLen", decoyLen)
                .put("hasPanic", hasPanic)
                .put("panicLen", panicLen)
                .put("hasSos", hasSos)
                .put("sosLen", sosLen)
                .put("updatedAt", System.currentTimeMillis())
            val enc = wrapWithRawKey(obj.toString().toByteArray(Charsets.UTF_8), dek0, "VTMETA_s0_v2")
            metaPrefs.edit().putString("security_meta_s0", enc).commit()
        } finally {
            dek0.fill(0)
        }
    }

    fun getSecurityCodesStatusJson(): String {
        val currentSlot = synchronized(sessionLock) { activeSlot }
        val isRecoverNeeded = isKeystoreRecoveryNeeded()
        if (currentSlot != 0) {
            return JSONObject()
                .put("slot", currentSlot)
                .put("allowed", false)
                .put("keystoreRecoveryNeeded", isRecoverNeeded)
                .put("hasDecoy", false)
                .put("hasPanic", false)
                .put("hasSos", false)
                .toString()
        }
        val dek0 = synchronized(sessionLock) { sessionKeyBytes?.copyOf() }
        val metaObj = if (dek0 != null) {
            try {
                val raw = unwrapWithRawKey(metaPrefs.getString("security_meta_s0", null), dek0, "VTMETA_s0_v2")
                if (raw != null) JSONObject(String(raw, Charsets.UTF_8)) else null
            } catch (_: Exception) {
                null
            } finally {
                dek0.fill(0)
            }
        } else null

        val legacyPanic = !metaPrefs.getString("panic_mac", null).isNullOrBlank()
        return JSONObject()
            .put("slot", 0)
            .put("allowed", true)
            .put("keystoreRecoveryNeeded", isRecoverNeeded)
            .put("hasDecoy", metaObj?.optBoolean("hasDecoy", false) ?: false)
            .put("decoyLen", metaObj?.optInt("decoyLen", 0) ?: 0)
            .put("hasPanic", metaObj?.optBoolean("hasPanic", legacyPanic) ?: legacyPanic)
            .put("panicLen", metaObj?.optInt("panicLen", 0) ?: 0)
            .put("hasSos", metaObj?.optBoolean("hasSos", false) ?: false)
            .put("sosLen", metaObj?.optInt("sosLen", 0) ?: 0)
            .toString()
    }

    fun testSecurityCodeMatch(candidate: String): String {
        val currentSlot = synchronized(sessionLock) { activeSlot }
        if (currentSlot != 0) {
            return JSONObject().put("matched", false).put("role", "none").toString()
        }
        val clean = candidate.trim()
        if (clean.length !in 4..24) {
            return JSONObject().put("matched", false).put("role", "none").toString()
        }
        val role = when {
            matchesTag(metaPrefs.getString("tag_sos", null), "sos", clean) &&
                verifySaltedCodeVerifier(metaPrefs.getString("sos_verifier", null), "sos", clean) -> "sos"
            (matchesTag(metaPrefs.getString("tag_panic", null), "panic", clean) &&
                verifySaltedCodeVerifier(metaPrefs.getString("panic_verifier", null), "panic", clean)) ||
                isPanicPinLegacy(clean) -> "panic"
            matchesTag(metaPrefs.getString("tag_s0", null), "s0", clean) -> "real"
            matchesTag(metaPrefs.getString("tag_s1", null), "s1", clean) -> "decoy"
            else -> "none"
        }
        return JSONObject()
            .put("matched", role != "none")
            .put("role", role)
            .toString()
    }

    // =========================================================================
    // Setup & Code Configuration
    // =========================================================================

    @Synchronized
    fun setupVaultSinglePin(realPin: String, initialRealJson: String): Boolean {
        if (realPin.length !in 4..24) return false

        // Initialize separated hardware peppers + codeTag + bucket HMAC keys
        getOrCreateHmacKey(pepperS0Alias)
        getOrCreateHmacKey(pepperS1Alias)
        getOrCreateHmacKey(codeTagAlias)
        getOrCreateHmacKey(bucketHmacAlias)

        if (vaultFile.exists()) vaultFile.delete()
        if (vaultBakFile.exists()) vaultBakFile.delete()
        if (vaultTempFile.exists()) vaultTempFile.delete()

        val sr = SecureRandom()
        val realSalt = ByteArray(16).also { sr.nextBytes(it) }
        val dek0 = ByteArray(32).also { sr.nextBytes(it) }
        val (usedBytes, maxBytes) = writeFullFixedSlot(0, realSalt, dek0, initialRealJson.toByteArray(Charsets.UTF_8))
        writeRandomDummySlot1()

        val wrapS0 = wrapDekWithPin(dek0, realPin, 0, "slot0", pepperS0Alias)
        val tagS0 = computeCodeTagHex("s0", realPin, createIfMissing = true) ?: random32Hex()

        metaPrefs.edit()
            .putBoolean("vault_ready", true)
            .putBoolean("slot0_wiped", false)
            .putBoolean("wipe_pending", false)
            .putInt("failed_attempts", 0)
            .putLong("lockout_until_ms", 0L)
            .putString("dek_wrap_s0", wrapS0)
            .putString("dek_wrap_s1", random32Hex())
            .putString("dek_wrap_panic_s1", random32Hex())
            .remove("dek1_from_s0_enc")
            .putString("tag_s0", tagS0)
            .putString("tag_s1", random32Hex())
            .putString("tag_panic", random32Hex())
            .putString("tag_sos", random32Hex())
            .remove("panic_mac")
            .remove("panic_verifier")
            .remove("sos_verifier")
            .remove("pending_decoy_ids")
            .remove("pending_keep_decoy")
            .commit()

        recordPepperProbes(updateS0 = true, updateS1 = true)
        resetBucketTokens()

        synchronized(sessionLock) {
            sessionKeyBytes?.fill(0)
            sessionSalt?.fill(0)
            activeSlot = 0
            sessionKeyBytes = dek0
            sessionSalt = realSalt
            sessionUsedBytes = usedBytes
            sessionCapacityBytes = maxBytes
            VaultKeyRing.clearAll()
            VaultKeyRing.loadFromDecryptedSlotJsonAndSanitize(initialRealJson)
            sessionGeneration += 1L
        }
        saveSlot0SecurityMeta(hasDecoy = false, decoyLen = 0, hasPanic = false, panicLen = 0, hasSos = false, sosLen = 0)
        return true
    }

    private fun checkSuffixConflictWithCode(newRole: String, newCode: String, existingRole: String, existingTagPref: String): Boolean {
        val storedHex = metaPrefs.getString(existingTagPref, null) ?: return false
        for (start in 0..(newCode.length - 4)) {
            val sub = newCode.substring(start)
            if (matchesTag(storedHex, existingRole, sub)) return true
        }
        for (end in 4..newCode.length) {
            val pre = newCode.substring(0, end)
            if (matchesTag(storedHex, existingRole, pre)) return true
        }
        return false
    }

    private fun hasPairwiseOverlap(codes: List<Pair<String, String>>): Boolean {
        for (i in codes.indices) {
            for (j in (i + 1) until codes.size) {
                val a = codes[i].second
                val b = codes[j].second
                if (a == b || a.endsWith(b) || b.endsWith(a) || a.startsWith(b) || b.startsWith(a)) {
                    return true
                }
            }
        }
        return false
    }

    @Synchronized
    fun configureSecurityCodes(
        realPin: String,
        decoyPin: String,
        panicPin: String,
        sosPin: String,
        clearDecoy: Boolean = false,
        clearPanic: Boolean = false,
        clearSos: Boolean = false
    ): String {
        val res = JSONObject()
        val currentSlot = synchronized(sessionLock) { activeSlot }
        if (currentSlot != 0) {
            return res.put("ok", false).put("status", "DENIED").put("error", "Доступно только в основном режиме").toString()
        }
        if (realPin.length !in 4..24) {
            return res.put("ok", false).put("status", "WRONG_REAL_PIN").put("error", "Неверный текущий мастер-код").toString()
        }

        // Verify current master PIN via V2 unwrap or migrate V1 -> V2 on the fly
        var dek0 = unwrapDekWithPin(metaPrefs.getString("dek_wrap_s0", null), realPin, 0, "slot0", pepperS0Alias)
        var verifiedRealSlot: DecryptedSlot? = null
        if (dek0 != null) {
            verifiedRealSlot = readAndDecryptSlotWithKey(0, dek0)
        } else {
            val legacy = readAndDecryptSlotLegacyV1(0, realPin)
            if (legacy != null) {
                verifiedRealSlot = legacy
                dek0 = ByteArray(32).also { SecureRandom().nextBytes(it) }
                // Upgrade Slot 0 to V2 DEK_0 cleanly
                getOrCreateHmacKey(pepperS0Alias)
                getOrCreateHmacKey(pepperS1Alias)
                getOrCreateHmacKey(codeTagAlias)
                getOrCreateHmacKey(bucketHmacAlias)
                writeFullFixedSlot(0, legacy.salt, dek0, legacy.jsonStr.toByteArray(Charsets.UTF_8))
                val wrapS0 = wrapDekWithPin(dek0, realPin, 0, "slot0", pepperS0Alias)
                val tagS0 = computeCodeTagHex("s0", realPin, createIfMissing = true) ?: random32Hex()
                metaPrefs.edit()
                    .putString("dek_wrap_s0", wrapS0)
                    .putString("tag_s0", tagS0)
                    .commit()
                recordPepperProbes(updateS0 = true, updateS1 = true)
                synchronized(sessionLock) {
                    sessionKeyBytes?.fill(0)
                    sessionKeyBytes = dek0.copyOf()
                }
            }
        }
        if (verifiedRealSlot == null || dek0 == null) {
            dek0?.fill(0)
            return res.put("ok", false).put("status", "WRONG_REAL_PIN").put("error", "Неверный мастер-код").toString()
        }
        verifiedRealSlot.keyBytes.fill(0)

        try {
            if (decoyPin.isNotBlank() && decoyPin.length !in 4..24) {
                return res.put("ok", false).put("status", "INVALID_DECOY").put("error", "Длина Decoy PIN: от 4 до 24 символов").toString()
            }
            if (panicPin.isNotBlank() && panicPin.length !in 4..24) {
                return res.put("ok", false).put("status", "INVALID_PANIC").put("error", "Длина Panic Wipe PIN: от 4 до 24 символов").toString()
            }
            if (sosPin.isNotBlank() && sosPin.length !in 4..24) {
                return res.put("ok", false).put("status", "INVALID_SOS").put("error", "Длина SOS кода: от 4 до 24 символов").toString()
            }

            val supplied = mutableListOf<Pair<String, String>>()
            supplied.add("s0" to realPin)
            if (!clearDecoy && decoyPin.isNotBlank()) supplied.add("s1" to decoyPin)
            if (!clearPanic && panicPin.isNotBlank()) supplied.add("panic" to panicPin)
            if (!clearSos && sosPin.isNotBlank()) supplied.add("sos" to sosPin)

            if (hasPairwiseOverlap(supplied)) {
                return res.put("ok", false).put("status", "CODE_CONFLICT").put("error", "Коды не должны совпадать или пересекаться по суффиксу/префиксу").toString()
            }

            // Also check newly supplied codes against unchanged existing tags
            val checkExisting = listOf(
                Triple("s1", "tag_s1", clearDecoy || decoyPin.isNotBlank()),
                Triple("panic", "tag_panic", clearPanic || panicPin.isNotBlank()),
                Triple("sos", "tag_sos", clearSos || sosPin.isNotBlank())
            )
            for ((role, code) in supplied) {
                if (role == "s0") continue
                for ((exRole, exPref, replacedOrCleared) in checkExisting) {
                    if (!replacedOrCleared && checkSuffixConflictWithCode(role, code, exRole, exPref)) {
                        return res.put("ok", false).put("status", "CODE_CONFLICT").put("error", "Новый код пересекается с уже сохранённым секретным кодом").toString()
                    }
                }
            }

            val statusObj = JSONObject(getSecurityCodesStatusJson())
            var finalHasDecoy = statusObj.optBoolean("hasDecoy", false)
            var finalDecoyLen = statusObj.optInt("decoyLen", 0)
            var finalHasPanic = statusObj.optBoolean("hasPanic", false)
            var finalPanicLen = statusObj.optInt("panicLen", 0)
            var finalHasSos = statusObj.optBoolean("hasSos", false)
            var finalSosLen = statusObj.optInt("sosLen", 0)

            val sr = SecureRandom()
            val editor = metaPrefs.edit()
            var activeDek1: ByteArray? = null

            // Retrieve existing DEK_1 via DEK_0 backup if Decoy is preserved & Panic changes
            if (!clearDecoy && decoyPin.isBlank() && finalHasDecoy) {
                activeDek1 = unwrapWithRawKey(metaPrefs.getString("dek1_from_s0_enc", null), dek0, "VTS0TO1_v2")
            }

            // 1. Decoy Slot 1 handling
            if (clearDecoy) {
                activeDek1?.fill(0)
                activeDek1 = null
                writeRandomDummySlot1()
                editor.putString("dek_wrap_s1", random32Hex())
                editor.putString("dek_wrap_panic_s1", random32Hex())
                editor.putString("tag_s1", random32Hex())
                editor.remove("dek1_from_s0_enc")
                finalHasDecoy = false
                finalDecoyLen = 0
            } else if (decoyPin.isNotBlank()) {
                getOrCreateHmacKey(pepperS1Alias)
                val isNewDek1 = activeDek1 == null
                val targetDek1 = activeDek1 ?: ByteArray(32).also { sr.nextBytes(it) }
                val decoySalt = ByteArray(16).also { sr.nextBytes(it) }
                val existingDecoyJson = if (!isNewDek1) {
                    readAndDecryptSlotWithKey(1, targetDek1)?.jsonStr
                } else null
                val decoyPayloadJson = existingDecoyJson ?: DecoyAger.seedInitialDecoyState(context)
                writeFullFixedSlot(1, decoySalt, targetDek1, decoyPayloadJson.toByteArray(Charsets.UTF_8))

                editor.putString("dek_wrap_s1", wrapDekWithPin(targetDek1, decoyPin, 1, "slot1", pepperS1Alias))
                editor.putString("tag_s1", computeCodeTagHex("s1", decoyPin, createIfMissing = true) ?: random32Hex())
                editor.putString("dek1_from_s0_enc", wrapWithRawKey(targetDek1, dek0, "VTS0TO1_v2"))

                activeDek1 = targetDek1
                finalHasDecoy = true
                finalDecoyLen = decoyPin.length
            }

            // 2. Panic Wipe code handling (binds DEK_1 wrap if Decoy exists!)
            if (clearPanic) {
                editor.putString("tag_panic", random32Hex())
                editor.putString("dek_wrap_panic_s1", random32Hex())
                editor.remove("panic_verifier")
                editor.remove("panic_mac")
                finalHasPanic = false
                finalPanicLen = 0
            } else if (panicPin.isNotBlank()) {
                editor.putString("tag_panic", computeCodeTagHex("panic", panicPin, createIfMissing = true) ?: random32Hex())
                editor.putString("panic_verifier", createSaltedCodeVerifier("panic", panicPin))
                editor.remove("panic_mac")
                if (activeDek1 != null) {
                    editor.putString("dek_wrap_panic_s1", wrapDekWithPin(activeDek1, panicPin, 1, "panic_s1", pepperS1Alias))
                } else {
                    editor.putString("dek_wrap_panic_s1", random32Hex())
                }
                finalHasPanic = true
                finalPanicLen = panicPin.length
            }

            // 3. SOS code handling
            if (clearSos) {
                editor.putString("tag_sos", random32Hex())
                editor.remove("sos_verifier")
                finalHasSos = false
                finalSosLen = 0
            } else if (sosPin.isNotBlank()) {
                editor.putString("tag_sos", computeCodeTagHex("sos", sosPin, createIfMissing = true) ?: random32Hex())
                editor.putString("sos_verifier", createSaltedCodeVerifier("sos", sosPin))
                finalHasSos = true
                finalSosLen = sosPin.length
            }

            editor.commit()
            recordPepperProbes(updateS0 = true, updateS1 = true)
            activeDek1?.fill(0)
            saveSlot0SecurityMeta(finalHasDecoy, finalDecoyLen, finalHasPanic, finalPanicLen, finalHasSos, finalSosLen)

            return res
                .put("ok", true)
                .put("status", "OK")
                .put("hasDecoy", finalHasDecoy)
                .put("hasPanic", finalHasPanic)
                .put("hasSos", finalHasSos)
                .toString()
        } finally {
            dek0.fill(0)
        }
    }

    @Synchronized
    fun configureHiddenCodes(realPin: String, decoyPin: String, panicPin: String): String {
        val currentSlot = synchronized(sessionLock) { activeSlot }
        if (currentSlot != 0) return "DENIED"

        if (decoyPin.isNotBlank() && (decoyPin.length !in 4..24 || decoyPin == realPin)) {
            return "INVALID_DECOY"
        }
        if (panicPin.isNotBlank() && (panicPin.length !in 4..24 || panicPin == realPin || panicPin == decoyPin)) {
            return "INVALID_PANIC"
        }

        val jsonRes = JSONObject(
            configureSecurityCodes(
                realPin = realPin,
                decoyPin = decoyPin,
                panicPin = panicPin,
                sosPin = "",
                clearDecoy = decoyPin.isBlank(),
                clearPanic = panicPin.isBlank(),
                clearSos = false
            )
        )
        return jsonRes.optString("status", "ERROR")
    }

    // =========================================================================
    // Unlock & Candidate Rolling Buffer Verification
    // =========================================================================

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
        val clean = pin.trim()
        return unlockOrWipeCandidates(if (clean.isEmpty()) emptyList() else listOf(clean))
    }

    @Synchronized
    fun unlockOrWipeCandidates(candidates: List<String>): String {
        val out = JSONObject()
        if (!isInitialized()) {
            out.put("status", "UNINITIALIZED")
            return out.toString()
        }

        val cleanCandidates = candidates
            .map { it.trim() }
            .filter { it.length in 4..24 }
            .distinct()
            .take(32)

        if (cleanCandidates.isEmpty()) {
            // Short math (<4 chars) never burns anti-bruteforce bucket tokens
            return out.put("status", "DENIED").toString()
        }

        if (isKeystoreRecoveryNeeded()) {
            return out
                .put("status", "KEYSTORE_LOST")
                .put("keystoreRecoveryNeeded", true)
                .toString()
        }

        val candidateCost = computeBruteForceCost(cleanCandidates)
        val (tokensBefore, nowElapsed) = readBucketTokens()
        if (tokensBefore <= 0 || (candidateCost > 1 && tokensBefore < candidateCost)) {
            // Quiet token-bucket exhaustion: return plain DENIED without alarming banners or auto-wipe
            writeBucketTokens((tokensBefore - candidateCost).coerceAtLeast(0), nowElapsed)
            return out.put("status", "DENIED").toString()
        }
        writeBucketTokens((tokensBefore - candidateCost).coerceAtLeast(0), nowElapsed)

        val startedAtMs = SystemClock.elapsedRealtime()
        val isV2 = metaPrefs.contains("dek_wrap_s0") || metaPrefs.getBoolean("slot0_wiped", false)

        // 1. Constant-time tag filter in < 1ms BEFORE PBKDF2
        val sosTag = metaPrefs.getString("tag_sos", null)
        for (cand in cleanCandidates) {
            if (matchesTag(sosTag, "sos", cand) &&
                verifySaltedCodeVerifier(metaPrefs.getString("sos_verifier", null), "sos", cand)
            ) {
                resetBucketTokens()
                return out.put("status", "SOS").toString()
            }
        }

        val panicTag = metaPrefs.getString("tag_panic", null)
        for (cand in cleanCandidates) {
            val v2PanicMatch = matchesTag(panicTag, "panic", cand) &&
                verifySaltedCodeVerifier(metaPrefs.getString("panic_verifier", null), "panic", cand)
            if (v2PanicMatch || isPanicPinLegacy(cand)) {
                resetBucketTokens()
                val wipeResult = executeTwoPhasePanicWipe(if (v2PanicMatch) cand else null)
                padMinimumElapsed(startedAtMs)
                return wipeResult
            }
        }

        // 2. Match V2 Slot 0 or Slot 1 via constant-time tags -> full PBKDF2 + Keystore Pepper unwrap
        val slot0Wiped = metaPrefs.getBoolean("slot0_wiped", false)
        if (isV2) {
            val tagS0 = if (slot0Wiped) null else metaPrefs.getString("tag_s0", null)
            val tagS1 = metaPrefs.getString("tag_s1", null)

            for (cand in cleanCandidates) {
                if (!slot0Wiped && matchesTag(tagS0, "s0", cand)) {
                    val result = readAndDecryptSlotV2(0, cand)
                    if (result != null) {
                        return finishUnlockSession(0, result, out, startedAtMs)
                    }
                }
            }
            for (cand in cleanCandidates) {
                if (matchesTag(tagS1, "s1", cand)) {
                    val result = readAndDecryptSlotV2(1, cand)
                    if (result != null) {
                        val agedJson = DecoyAger.ageDecoySlotJson(result.jsonStr)
                        val finalSlot = if (agedJson != result.jsonStr) {
                            val (used, max) = writeFullFixedSlot(1, result.salt, result.keyBytes, agedJson.toByteArray(Charsets.UTF_8))
                            result.copy(jsonStr = agedJson, compressedBytes = used, maxBytes = max)
                        } else result
                        return finishUnlockSession(1, finalSlot, out, startedAtMs)
                    }
                }
            }
        } else {
            // Legacy v1 fallback
            for (cand in cleanCandidates) {
                for (slot in 0..1) {
                    val result = readAndDecryptSlotLegacyV1(slot, cand)
                    if (result != null) {
                        return finishUnlockSession(slot, result, out, startedAtMs)
                    }
                }
            }
        }

        padMinimumElapsed(startedAtMs)
        return out.put("status", "DENIED").toString()
    }

    private fun finishUnlockSession(
        slot: Int,
        result: DecryptedSlot,
        out: JSONObject,
        startedAtMs: Long
    ): String {
        resetBucketTokens()
        metaPrefs.edit()
            .putInt("failed_attempts", 0)
            .putLong("lockout_until_ms", 0L)
            .commit()

        val (newGen, sanitizedForJs) = synchronized(sessionLock) {
            sessionKeyBytes?.fill(0)
            sessionSalt?.fill(0)
            activeSlot = slot
            sessionKeyBytes = result.keyBytes
            sessionSalt = result.salt
            sessionUsedBytes = result.compressedBytes
            sessionCapacityBytes = result.maxBytes
            val sanitized = VaultKeyRing.loadFromDecryptedSlotJsonAndSanitize(result.jsonStr)
            sessionGeneration += 1L
            sessionGeneration to sanitized
        }
        padMinimumElapsed(startedAtMs)
        out.put("status", "OK")
        out.put("slot", slot)
        out.put("sessionGen", newGen)
        out.put("stateJson", sanitizedForJs)
        return out.toString()
    }

    // =========================================================================
    // Active Slot Save & PIN Change
    // =========================================================================

    @Synchronized
    fun saveActiveSlot(jsonPayload: ByteArray): JSONObject {
        val out = JSONObject()
        val snapshot = synchronized(sessionLock) {
            val k = sessionKeyBytes ?: return out.put("status", "LOCKED")
            val s = sessionSalt ?: return out.put("status", "LOCKED")
            if (activeSlot !in 0..1) return out.put("status", "LOCKED")
            Triple(activeSlot, k.copyOf(), s.copyOf()) to VaultKeyRing.snapshotForStorage()
        }
        val (slotTriple, ringSnapshot) = snapshot
        val (slot, keyCopy, saltCopy) = slotTriple
        var fullPayload: ByteArray? = null
        return try {
            fullPayload = VaultKeyRing.injectSnapshotForStorage(jsonPayload, ringSnapshot)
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
            fullPayload?.fill(0)
            ringSnapshot.wipe()
            keyCopy.fill(0)
            saltCopy.fill(0)
        }
    }

    /**
     * Reads the full decrypted JSON of active Slot 0 merged with the live in-memory VaultKeyRing
     * (all API keys, models, reasoning flags, dossier, logs, photo captions) for passphrase-encrypted
     * monolith backup export. Returns null when locked or outside Slot 0.
     */
    @Synchronized
    fun exportActiveSlotRawJsonWithKeyRing(): ByteArray? {
        val snapshot = synchronized(sessionLock) {
            val k = sessionKeyBytes ?: return null
            if (activeSlot != 0) return null
            k.copyOf() to VaultKeyRing.snapshotForStorage()
        }
        val (keyCopy, ringSnapshot) = snapshot
        return try {
            val decrypted = readAndDecryptSlotWithKey(0, keyCopy) ?: return null
            val rawBytes = decrypted.jsonStr.toByteArray(Charsets.UTF_8)
            try {
                VaultKeyRing.injectSnapshotForStorage(rawBytes, ringSnapshot)
            } finally {
                rawBytes.fill(0)
            }
        } catch (_: Exception) {
            null
        } finally {
            ringSnapshot.wipe()
            keyCopy.fill(0)
        }
    }

    /**
     * Atomically replaces active Slot 0 contents from a verified monolith backup JSON payload,
     * refreshes VaultKeyRing with all restored API keys, and returns sanitized JSON for WebView hydration.
     */
    @Synchronized
    fun importActiveSlotFromMonolith(rawJsonBytes: ByteArray): JSONObject {
        val out = JSONObject()
        val creds = synchronized(sessionLock) {
            val k = sessionKeyBytes ?: return out.put("ok", false).put("status", "LOCKED")
            val s = sessionSalt ?: return out.put("ok", false).put("status", "LOCKED")
            if (activeSlot != 0) return out.put("ok", false).put("status", "LOCKED")
            k.copyOf() to s.copyOf()
        }
        val (keyCopy, saltCopy) = creds
        return try {
            val rawStr = String(rawJsonBytes, Charsets.UTF_8)
            // Validate JSON structure before overwriting live slot
            JSONObject(rawStr)
            val (usedBytes, maxBytes) = writeFullFixedSlot(0, saltCopy, keyCopy, rawJsonBytes)
            val (newGen, sanitizedForJs) = synchronized(sessionLock) {
                sessionUsedBytes = usedBytes
                sessionCapacityBytes = maxBytes
                val sanitized = VaultKeyRing.loadFromDecryptedSlotJsonAndSanitize(rawStr)
                sessionGeneration += 1L
                sessionGeneration to sanitized
            }
            val usagePct = ((usedBytes * 100L) / maxOf(1, maxBytes)).toInt().coerceIn(0, 100)
            out.put("ok", true)
                .put("status", "OK")
                .put("sessionGen", newGen)
                .put("usedBytes", usedBytes)
                .put("capacityBytes", maxBytes)
                .put("usagePct", usagePct)
                .put("stateJson", sanitizedForJs)
        } catch (e: Exception) {
            out.put("ok", false)
                .put("status", "ERROR")
                .put("error", e.message ?: "Ошибка записи сейфа из монолит-бэкапа")
        } finally {
            keyCopy.fill(0)
            saltCopy.fill(0)
        }
    }

    @Synchronized
    fun changeCurrentSlotPin(oldPin: String, newPin: String): String {
        if (newPin.length !in 4..24) return "INVALID_NEW_PIN"
        val currentSlot = synchronized(sessionLock) { activeSlot }
        if (currentSlot !in 0..1) return "LOCKED"

        // Conflict check against other active roles
        val otherRoles = when (currentSlot) {
            0 -> listOf("s1" to "tag_s1", "panic" to "tag_panic", "sos" to "tag_sos")
            else -> listOf("s0" to "tag_s0", "panic" to "tag_panic", "sos" to "tag_sos")
        }
        for ((role, prefKey) in otherRoles) {
            if (checkSuffixConflictWithCode("s$currentSlot", newPin, role, prefKey)) {
                return "CODE_CONFLICT"
            }
        }

        val isV2 = metaPrefs.contains("dek_wrap_s0") || metaPrefs.getBoolean("slot0_wiped", false)
        if (isV2) {
            val wrapPref = if (currentSlot == 0) "dek_wrap_s0" else "dek_wrap_s1"
            val pepperAlias = if (currentSlot == 0) pepperS0Alias else pepperS1Alias
            val dek = unwrapDekWithPin(metaPrefs.getString(wrapPref, null), oldPin, currentSlot, "slot$currentSlot", pepperAlias)
                ?: return "WRONG_PIN"
            try {
                val decrypted = readAndDecryptSlotWithKey(currentSlot, dek) ?: return "WRONG_PIN"
                decrypted.keyBytes.fill(0)

                val newSalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val (usedBytes, maxBytes) = writeFullFixedSlot(currentSlot, newSalt, dek, decrypted.jsonStr.toByteArray(Charsets.UTF_8))

                val newWrap = wrapDekWithPin(dek, newPin, currentSlot, "slot$currentSlot", pepperAlias)
                val newTag = computeCodeTagHex("s$currentSlot", newPin, createIfMissing = true) ?: random32Hex()
                metaPrefs.edit()
                    .putString(wrapPref, newWrap)
                    .putString("tag_s$currentSlot", newTag)
                    .commit()

                synchronized(sessionLock) {
                    sessionKeyBytes?.fill(0)
                    sessionSalt?.fill(0)
                    activeSlot = currentSlot
                    sessionKeyBytes = dek.copyOf()
                    sessionSalt = newSalt
                    sessionUsedBytes = usedBytes
                    sessionCapacityBytes = maxBytes
                }
                return "OK"
            } finally {
                dek.fill(0)
            }
        }

        // Legacy V1 fallback
        val decrypted = readAndDecryptSlotLegacyV1(currentSlot, oldPin) ?: return "WRONG_PIN"
        decrypted.keyBytes.fill(0)
        val newSalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val newKey = deriveKekFromPepper(newPin, newSalt, legacyKeyAlias, createPepper = true) ?: return "ERROR"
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

    // =========================================================================
    // Two-Phase Panic Shredder -> Live Decoy Transition
    // =========================================================================

    private fun isPanicPinLegacy(pin: String): Boolean {
        val storedHex = metaPrefs.getString("panic_mac", null) ?: return false
        val digest = hmacWithAlias(legacyPanicAlias, pin.toByteArray(Charsets.UTF_8), createIfMissing = false)
            ?.let { toHex(it) } ?: return false
        return MessageDigest.isEqual(digest.toByteArray(), storedHex.toByteArray())
    }

    private fun performSlot0PhysicalShred(decoyIds: Set<String>, keepDecoyContainer: Boolean) {
        deleteHmacKey(pepperS0Alias)
        deleteHmacKey(legacyKeyAlias)
        deleteHmacKey(legacyPanicAlias)

        if (vaultTempFile.exists()) vaultTempFile.delete()
        if (vaultBakFile.exists()) {
            // Overwrite & delete .bak so old Slot 0 ciphertext cannot survive in backup
            runCatching {
                RandomAccessFile(vaultBakFile, "rw").use { raf ->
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
            }
            vaultBakFile.delete()
        }

        if (keepDecoyContainer && vaultFile.exists() && vaultFile.length() >= slotSize * 2L) {
            // Overwrite ONLY Slot 0 [0 until slotSize] with SecureRandom + fsync, keeping Slot 1 intact
            RandomAccessFile(vaultFile, "rw").use { raf ->
                val noise = ByteArray(65536)
                val sr = SecureRandom()
                val chunks = slotSize / noise.size
                raf.seek(0)
                repeat(chunks) {
                    sr.nextBytes(noise)
                    raf.write(noise)
                }
                raf.fd.sync()
            }
            normalizeContainerMtimes()
            VaultGalleryManager.wipeSlot0KeepingIds(context, decoyIds)

            metaPrefs.edit()
                .putBoolean("vault_ready", true)
                .putBoolean("slot0_wiped", true)
                .putBoolean("wipe_pending", false)
                .putInt("failed_attempts", 0)
                .putLong("lockout_until_ms", 0L)
                .putString("dek_wrap_s0", random32Hex())
                .putString("dek_wrap_panic_s1", random32Hex())
                .remove("dek1_from_s0_enc")
                .putString("tag_s0", random32Hex())
                .putString("tag_panic", random32Hex())
                .remove("panic_verifier")
                .remove("panic_mac")
                .remove("pepper_s0_probe")
                .remove("security_meta_s0")
                .remove("pending_decoy_ids")
                .remove("pending_keep_decoy")
                .commit()
        } else {
            executeFullContainerShred()
        }

        WaterSyncBus.clearAll(context)
        CoachScheduler.clearAll(context)
        VikaCallManager.clearAll(context)
        Handler(Looper.getMainLooper()).post {
            try {
                webViewWipeHook?.invoke()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies(null)
            } catch (_: Exception) {
            }
        }
    }

    private fun executeFullContainerShred() {
        deleteHmacKey(pepperS0Alias)
        deleteHmacKey(pepperS1Alias)
        deleteHmacKey(codeTagAlias)
        deleteHmacKey(bucketHmacAlias)
        deleteHmacKey(legacyKeyAlias)
        deleteHmacKey(legacyPanicAlias)

        listOf(vaultTempFile, vaultBakFile, vaultFile).forEach { file ->
            if (file.exists()) {
                runCatching {
                    RandomAccessFile(file, "rw").use { raf ->
                        val noise = ByteArray(65536)
                        val sr = SecureRandom()
                        val total = maxOf(slotSize * 2L, file.length())
                        val chunks = (total / noise.size).toInt().coerceAtLeast(1)
                        raf.seek(0)
                        repeat(chunks) {
                            sr.nextBytes(noise)
                            raf.write(noise)
                        }
                        raf.fd.sync()
                    }
                }
                file.delete()
            }
        }
        metaPrefs.edit().clear().commit()
        VaultGalleryManager.wipeAll(context)
    }

    private fun executeTwoPhasePanicWipe(panicPin: String?): String {
        clearSessionInRam()
        runCatching { panicStopActiveMediaHook?.invoke() }

        // Try unlocking surviving Decoy Slot 1 via panic wrap BEFORE erasing panic wrap metadata
        var dek1: ByteArray? = null
        var decryptedDecoy: DecryptedSlot? = null
        if (!panicPin.isNullOrBlank()) {
            dek1 = unwrapDekWithPin(metaPrefs.getString("dek_wrap_panic_s1", null), panicPin, 1, "panic_s1", pepperS1Alias)
            if (dek1 != null) {
                decryptedDecoy = readAndDecryptSlotWithKey(1, dek1)
            }
        }

        val decoyIds = if (decryptedDecoy != null) {
            DecoyAger.extractPhotoIdsFromDecoyJson(decryptedDecoy.jsonStr)
        } else {
            emptySet()
        }

        // Phase 1: Durable wipe marker + immediate cryptographic destruction of Slot 0 pepper
        val idsArr = JSONArray().apply { decoyIds.forEach { put(it) } }
        metaPrefs.edit()
            .putBoolean("wipe_pending", true)
            .putBoolean("pending_keep_decoy", decryptedDecoy != null)
            .putString("pending_decoy_ids", idsArr.toString())
            .commit()

        // Phase 2: Physical Slot 0 overwrite + selective gallery shred + transition to live Decoy (if present)
        performSlot0PhysicalShred(decoyIds, keepDecoyContainer = (decryptedDecoy != null))

        if (decryptedDecoy != null && dek1 != null) {
            val agedJson = DecoyAger.ageDecoySlotJson(decryptedDecoy.jsonStr)
            val finalSlot = if (agedJson != decryptedDecoy.jsonStr) {
                val (used, max) = writeFullFixedSlot(1, decryptedDecoy.salt, dek1, agedJson.toByteArray(Charsets.UTF_8))
                decryptedDecoy.copy(jsonStr = agedJson, compressedBytes = used, maxBytes = max)
            } else decryptedDecoy

            val (newGen, sanitizedForJs) = synchronized(sessionLock) {
                sessionKeyBytes?.fill(0)
                sessionSalt?.fill(0)
                activeSlot = 1
                sessionKeyBytes = finalSlot.keyBytes
                sessionSalt = finalSlot.salt
                sessionUsedBytes = finalSlot.compressedBytes
                sessionCapacityBytes = finalSlot.maxBytes
                val sanitized = VaultKeyRing.loadFromDecryptedSlotJsonAndSanitize(finalSlot.jsonStr)
                sessionGeneration += 1L
                sessionGeneration to sanitized
            }
            dek1.fill(0)
            return JSONObject()
                .put("status", "WIPED")
                .put("openedDecoy", true)
                .put("slot", 1)
                .put("sessionGen", newGen)
                .put("stateJson", sanitizedForJs)
                .toString()
        }

        dek1?.fill(0)
        return JSONObject()
            .put("status", "WIPED")
            .put("openedDecoy", false)
            .put("slot", -1)
            .put("sessionGen", getSessionGeneration())
            .put("stateJson", "{}")
            .toString()
    }

    @Synchronized
    fun executeCryptoShredding() {
        clearSessionInRam()
        runCatching { panicStopActiveMediaHook?.invoke() }
        performSlot0PhysicalShred(emptySet(), keepDecoyContainer = false)
    }
}
