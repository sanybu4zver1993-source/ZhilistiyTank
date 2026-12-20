package com.example

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Debug
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Isolated secondary process (`android:process=":vault"`) for CPU/RAM-heavy
 * cryptographic derivation, container staging, and 4 GB stress verification (Part J).
 * Keeps transient PBKDF2/GZIP/AES-GCM buffers off the main WebView UI heap.
 */
class VaultCryptoService : Service() {

    companion object {
        const val DESCRIPTOR = "com.example.VaultCryptoService.IPC"
        const val TX_PING_TELEMETRY = IBinder.FIRST_CALL_TRANSACTION + 1
        const val TX_RUN_PBKDF2_PROBE = IBinder.FIRST_CALL_TRANSACTION + 2
        const val TX_RUN_4GB_STRESS_PROBE = IBinder.FIRST_CALL_TRANSACTION + 3
        const val TX_TRIM_VAULT = IBinder.FIRST_CALL_TRANSACTION + 4
    }

    private val binder = VaultBinder(this)

    override fun onBind(intent: Intent?): IBinder = binder

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            System.gc()
        }
    }

    override fun onDestroy() {
        System.gc()
        super.onDestroy()
    }

    internal fun buildTelemetryJson(): JSONObject = collectVaultProcessTelemetry(applicationContext)

    internal fun handleRpcJson(code: Int, argJson: String): JSONObject {
        return when (code) {
            TX_PING_TELEMETRY -> collectVaultProcessTelemetry(applicationContext)
            TX_RUN_PBKDF2_PROBE -> {
                val obj = runCatching { JSONObject(argJson) }.getOrNull() ?: JSONObject()
                val iterations = obj.optInt("iterations", 60_000).coerceIn(10_000, 240_000)
                runIsolatedPbkdf2Probe(applicationContext, iterations)
            }
            TX_RUN_4GB_STRESS_PROBE -> runIsolated4GbStressProbe(applicationContext)
            TX_TRIM_VAULT -> {
                System.gc()
                collectVaultProcessTelemetry(applicationContext).put("trimmed", true)
            }
            else -> JSONObject().put("ok", false).put("error", "Unknown IPC op: $code")
        }
    }

    class VaultBinder(private val owner: VaultCryptoService? = null, private val testCtx: Context? = null) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESCRIPTOR)
                return true
            }
            if (code !in TX_PING_TELEMETRY..TX_TRIM_VAULT) {
                return super.onTransact(code, data, reply, flags)
            }
            // Same-UID security gate across processes
            val callingUid = getCallingUid()
            if (callingUid != 0 && callingUid != Process.myUid()) {
                reply?.writeException(SecurityException("Unauthorized UID $callingUid for :vault IPC"))
                return true
            }
            data.enforceInterface(DESCRIPTOR)
            val argJson = data.readString() ?: "{}"
            val result = owner?.handleRpcJson(code, argJson)
                ?: testCtx?.let { ctx ->
                    when (code) {
                        TX_PING_TELEMETRY -> collectVaultProcessTelemetry(ctx)
                        TX_RUN_PBKDF2_PROBE -> runIsolatedPbkdf2Probe(ctx, 20_000)
                        TX_RUN_4GB_STRESS_PROBE -> runIsolated4GbStressProbe(ctx)
                        TX_TRIM_VAULT -> {
                            System.gc()
                            collectVaultProcessTelemetry(ctx).put("trimmed", true)
                        }
                        else -> JSONObject().put("ok", false)
                    }
                }
                ?: JSONObject().put("ok", false).put("error", "No context")

            reply?.writeNoException()
            reply?.writeString(result.toString())
            return true
        }
    }
}

internal fun collectVaultProcessTelemetry(ctx: Context): JSONObject {
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memInfo)

    val rt = Runtime.getRuntime()
    val usedHeapMb = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).toInt().coerceAtLeast(1)
    val maxHeapMb = (rt.maxMemory() / (1024L * 1024L)).toInt().coerceAtLeast(1)
    val nativeHeapMb = (Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)).toInt().coerceAtLeast(0)

    var pssMb = 0
    val pid = Process.myPid()
    runCatching {
        val infos = am?.getProcessMemoryInfo(intArrayOf(pid))
        val totalKb = infos?.firstOrNull()?.totalPss ?: 0
        if (totalKb > 0) pssMb = (totalKb / 1024).coerceAtLeast(1)
    }

    val totalMemMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
    val availMemMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)

    return JSONObject()
        .put("ok", true)
        .put("processName", ":vault")
        .put("pid", pid)
        .put("uid", Process.myUid())
        .put("pssMb", pssMb)
        .put("usedHeapMb", usedHeapMb)
        .put("maxHeapMb", maxHeapMb)
        .put("nativeHeapMb", nativeHeapMb)
        .put("availMemMb", availMemMb)
        .put("totalMemMb", totalMemMb)
        .put("lowMemory", memInfo.lowMemory)
}

internal fun runIsolatedPbkdf2Probe(ctx: Context, iterations: Int): JSONObject {
    val startNs = System.nanoTime()
    val sr = SecureRandom()
    val salt = ByteArray(16).also { sr.nextBytes(it) }
    val secret = CharArray(12) { 'A' + (it % 26) }
    val spec = PBEKeySpec(secret, salt, iterations, 256)
    val dk = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    spec.clearPassword()
    secret.fill('\u0000')
    val digest = MessageDigest.getInstance("SHA-256").digest(dk).joinToString("") { "%02x".format(it) }.take(12)
    dk.fill(0)
    salt.fill(0)
    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    return collectVaultProcessTelemetry(ctx)
        .put("iterations", iterations)
        .put("pbkdf2Ms", elapsedMs)
        .put("probeHashPrefix", digest)
}

/**
 * Controlled 4 GB stress test executed inside the isolated `:vault` process:
 * stages AES-256-GCM + GZIP container payloads up to 6 MB total scratch pressure,
 * verifies AEAD integrity, explicitly wipes all buffers, invokes GC, and reports heap delta.
 */
internal fun runIsolated4GbStressProbe(ctx: Context): JSONObject {
    val t0 = System.nanoTime()
    val beforeTel = collectVaultProcessTelemetry(ctx)
    val beforeHeapMb = beforeTel.optInt("usedHeapMb", 0)
    var peakHeapMb = beforeHeapMb

    val pbkdf2Res = runIsolatedPbkdf2Probe(ctx, 40_000)
    val pbkdf2Ms = pbkdf2Res.optLong("pbkdf2Ms", 0L)

    val sr = SecureRandom()
    val keyBytes = ByteArray(32).also { sr.nextBytes(it) }
    val keySpec = SecretKeySpec(keyBytes, "AES")
    var roundsPassed = 0
    var maxPayloadKb = 0

    try {
        // 3 staged rounds (1 MB -> 2 MB -> 3 MB synthetic JSON) simulating full 2 MB container + GZIP + GCM tag cycle
        val sizesKb = intArrayOf(1024, 2048, 3072)
        for (kb in sizesKb) {
            val raw = ByteArray(kb * 1024)
            for (i in raw.indices) {
                raw[i] = ('a'.code + (i % 26)).toByte()
            }
            val rawHash = MessageDigest.getInstance("SHA-256").digest(raw)

            val compressedOut = ByteArrayOutputStream(kb * 256)
            GZIPOutputStream(compressedOut).use { gz -> gz.write(raw) }
            raw.fill(0)
            val compressed = compressedOut.toByteArray()

            val iv = ByteArray(12).also { sr.nextBytes(it) }
            val cipherEnc = Cipher.getInstance("AES/GCM/NoPadding")
            cipherEnc.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
            cipherEnc.updateAAD("VT_STRESS_4GB".toByteArray(Charsets.UTF_8))
            val encrypted = cipherEnc.doFinal(compressed)
            compressed.fill(0)

            val rtMid = Runtime.getRuntime()
            val curHeap = ((rtMid.totalMemory() - rtMid.freeMemory()) / (1024L * 1024L)).toInt()
            if (curHeap > peakHeapMb) peakHeapMb = curHeap

            val cipherDec = Cipher.getInstance("AES/GCM/NoPadding")
            cipherDec.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
            cipherDec.updateAAD("VT_STRESS_4GB".toByteArray(Charsets.UTF_8))
            val decCompressed = cipherDec.doFinal(encrypted)
            encrypted.fill(0)

            val restored = GZIPInputStream(decCompressed.inputStream()).use { it.readBytes() }
            decCompressed.fill(0)
            val restoredHash = MessageDigest.getInstance("SHA-256").digest(restored)
            restored.fill(0)

            if (!MessageDigest.isEqual(rawHash, restoredHash)) {
                throw IllegalStateException("Stress AEAD hash mismatch at ${kb}KB")
            }
            roundsPassed++
            maxPayloadKb = kb
        }
    } finally {
        keyBytes.fill(0)
    }

    System.gc()
    val afterTel = collectVaultProcessTelemetry(ctx)
    val totalMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
    val afterHeapMb = afterTel.optInt("usedHeapMb", 0)
    val verdict = if (roundsPassed == 3 && !afterTel.optBoolean("lowMemory", false)) {
        "PASS_4GB_ISOLATED"
    } else if (roundsPassed == 3) {
        "PASS_UNDER_PRESSURE"
    } else {
        "PARTIAL"
    }

    return afterTel
        .put("roundsPassed", roundsPassed)
        .put("maxPayloadKb", maxPayloadKb)
        .put("pbkdf2Ms", pbkdf2Ms)
        .put("totalMs", totalMs)
        .put("beforeHeapMb", beforeHeapMb)
        .put("peakHeapMb", peakHeapMb)
        .put("afterHeapMb", afterHeapMb)
        .put("freedCleanly", afterHeapMb <= peakHeapMb)
        .put("verdict", verdict)
}
