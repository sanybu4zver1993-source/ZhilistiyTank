package com.example

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Debug
import android.os.Process
import org.json.JSONObject
import java.io.File

/**
 * Memory pressure audit & cleanup helper tuned for 4 GB RAM devices (e.g. Redmi 13C).
 * Tracks JVM heap, native heap, process PSS, system available RAM, and transient media caches.
 */
object RamAuditManager {

    data class CleanupResult(
        val deletedFiles: Int,
        val freedBytes: Long
    )

    private const val STALE_MEDIA_AGE_MS = 120_000L

    fun classifyMemoryPressure(
        availMemMb: Long,
        totalMemMb: Long,
        thresholdMb: Long,
        lowMemory: Boolean,
        usedHeapPct: Int
    ): String {
        val criticalFloorMb = thresholdMb.coerceAtLeast(320L)
        if (lowMemory || availMemMb <= criticalFloorMb || usedHeapPct >= 88) {
            return "CRITICAL"
        }
        val availPct = if (totalMemMb > 0L) ((availMemMb * 100L) / totalMemMb).toInt() else 50
        if (availMemMb <= 650L || availPct <= 18 || usedHeapPct >= 72) {
            return "PRESSURE"
        }
        return "OK"
    }

    fun buildPressureHint(pressure: String, isLowRamTier: Boolean, tempMediaKb: Long): String {
        val base = when (pressure) {
            "CRITICAL" -> "Критически мало свободной ОЗУ — закрой фоновые приложения или нажми «Сбросить кэш»."
            "PRESSURE" -> "Повышенная нагрузка на память — при открытии тяжёлых фото кэш превью автоматически подожмётся."
            else -> if (isLowRamTier) {
                "Профиль ≤4 ГБ ОЗУ в норме: превью и временные файлы под контролем."
            } else {
                "Память в норме, запас ОЗУ достаточный."
            }
        }
        return if (tempMediaKb > 2048L) {
            "$base Накоплено ${tempMediaKb} КБ временных медиафайлов."
        } else {
            base
        }
    }

    fun collectAuditJson(ctx: Context, vaultTelemetry: JSONObject? = VaultProcessBridge.lastVaultTelemetry): JSONObject {
        val am = runCatching { ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }

        val availMemMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val totalMemMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
        val thresholdMb = (memInfo.threshold / (1024L * 1024L)).coerceAtLeast(0L)
        val availPct = if (totalMemMb > 0L) ((availMemMb * 100L) / totalMemMb).toInt().coerceIn(0, 100) else 0

        val rt = Runtime.getRuntime()
        val usedHeapBytes = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val maxHeapBytes = rt.maxMemory().coerceAtLeast(1L)
        val usedHeapMb = usedHeapBytes / (1024L * 1024L)
        val maxHeapMb = maxHeapBytes / (1024L * 1024L)
        val heapPct = ((usedHeapBytes * 100L) / maxHeapBytes).toInt().coerceIn(0, 100)

        val nativeHeapMb = (Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)).coerceAtLeast(0L)

        val mainPid = Process.myPid()
        var totalPssMb = (usedHeapMb + nativeHeapMb).toInt()
        runCatching {
            val procInfos = am?.getProcessMemoryInfo(intArrayOf(mainPid))
            val pssKb = procInfos?.firstOrNull()?.totalPss ?: 0
            if (pssKb > 0) totalPssMb = (pssKb / 1024).coerceAtLeast(1)
        }

        // Scan secondary :vault process if running under the same package
        val vaultProcessName = "${ctx.packageName}:vault"
        val liveVaultProc = runCatching {
            am?.runningAppProcesses?.firstOrNull { it.processName == vaultProcessName }
        }.getOrNull()
        var liveVaultPssMb = 0
        if (liveVaultProc != null && liveVaultProc.pid > 0) {
            runCatching {
                val vInfos = am?.getProcessMemoryInfo(intArrayOf(liveVaultProc.pid))
                val vKb = vInfos?.firstOrNull()?.totalPss ?: 0
                if (vKb > 0) liveVaultPssMb = (vKb / 1024).coerceAtLeast(1)
            }
        }
        val vaultPid = vaultTelemetry?.optInt("pid", 0)?.takeIf { it > 0 } ?: (liveVaultProc?.pid ?: 0)
        val vaultPssMb = when {
            liveVaultPssMb > 0 -> liveVaultPssMb
            vaultTelemetry != null && vaultTelemetry.optInt("pssMb", 0) > 0 -> vaultTelemetry.optInt("pssMb", 0)
            else -> 0
        }
        val vaultHeapMb = vaultTelemetry?.optInt("usedHeapMb", 0) ?: 0
        val vaultBound = (vaultTelemetry?.optBoolean("bound", false) == true) ||
            VaultProcessBridge.isBound() ||
            (liveVaultProc != null)
        val isolatedPid = (vaultPid > 0 && vaultPid != mainPid) ||
            (vaultTelemetry?.optBoolean("isolatedPid", false) == true)
        val combinedPssMb = totalPssMb + vaultPssMb

        val cacheDir = ctx.cacheDir
        val totalCacheBytes = computeDirectoryBytes(cacheDir)
        val tempStats = inspectTransientTempFiles(cacheDir)
        val tempMediaKb = (tempStats.second / 1024L).coerceAtLeast(0L)
        val cacheKb = (totalCacheBytes / 1024L).coerceAtLeast(0L)

        val isLowRamTier = (am?.isLowRamDevice == true) || (totalMemMb in 1L..4600L)
        val pressure = classifyMemoryPressure(
            availMemMb = availMemMb,
            totalMemMb = totalMemMb,
            thresholdMb = thresholdMb,
            lowMemory = memInfo.lowMemory,
            usedHeapPct = heapPct
        )
        val hint = buildPressureHint(pressure, isLowRamTier, tempMediaKb)

        return JSONObject()
            .put("ok", true)
            .put("pressure", pressure)
            .put("isLowRamTier", isLowRamTier)
            .put("lowMemory", memInfo.lowMemory)
            .put("availMemMb", availMemMb)
            .put("totalMemMb", totalMemMb)
            .put("thresholdMb", thresholdMb)
            .put("availPct", availPct)
            .put("usedHeapMb", usedHeapMb)
            .put("maxHeapMb", maxHeapMb)
            .put("heapPct", heapPct)
            .put("nativeHeapMb", nativeHeapMb)
            .put("totalPssMb", totalPssMb)
            .put("mainPid", mainPid)
            .put("vaultBound", vaultBound)
            .put("vaultPid", vaultPid)
            .put("vaultPssMb", vaultPssMb)
            .put("vaultHeapMb", vaultHeapMb)
            .put("combinedPssMb", combinedPssMb)
            .put("isolatedPid", isolatedPid)
            .put("cacheKb", cacheKb)
            .put("tempMediaKb", tempMediaKb)
            .put("tempFileCount", tempStats.first)
            .put("hint", hint)
    }

    fun purgeStaleTempFiles(ctx: Context, maxAgeMs: Long = STALE_MEDIA_AGE_MS, nowMs: Long = System.currentTimeMillis()): CleanupResult {
        val cacheDir = ctx.cacheDir ?: return CleanupResult(0, 0L)
        var deleted = 0
        var freed = 0L

        val camDir = File(cacheDir, "camera_temp")
        if (camDir.exists() && camDir.isDirectory) {
            camDir.listFiles()?.forEach { f ->
                if (f.isFile && (maxAgeMs <= 0L || (nowMs - f.lastModified()) >= maxAgeMs)) {
                    val len = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        deleted++
                        freed += len
                    }
                }
            }
        }

        cacheDir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val name = f.name
            val isTransientMedia = name.startsWith("vika_gemini_tts_") ||
                name.startsWith("vika_briefing_") ||
                name.startsWith("whisper_stt_") ||
                name.startsWith("vika_whisper_")
            if (isTransientMedia && (maxAgeMs <= 0L || (nowMs - f.lastModified()) >= maxAgeMs)) {
                val len = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    deleted++
                    freed += len
                }
            }
        }
        return CleanupResult(deleted, freed)
    }

    fun runCleanupNowJson(
        ctx: Context,
        vaultTelemetry: JSONObject? = VaultProcessBridge.lastVaultTelemetry,
        onWebViewCleanup: (() -> Unit)? = null
    ): JSONObject {
        val callInProgress = VikaCallService.uiState.value.phase != VikaCallService.CallPhase.IDLE
        val maxAge = if (callInProgress) STALE_MEDIA_AGE_MS else 0L
        val cleanup = purgeStaleTempFiles(ctx, maxAgeMs = maxAge)
        onWebViewCleanup?.invoke()
        val audit = collectAuditJson(ctx, vaultTelemetry)
        audit.put("deletedFiles", cleanup.deletedFiles)
        audit.put("freedKb", (cleanup.freedBytes / 1024L).coerceAtLeast(0L))
        return audit
    }

    @Suppress("DEPRECATION")
    fun handleSystemTrimLevel(
        ctx: Context,
        level: Int,
        onAggressiveTrim: (() -> Unit)? = null
    ): CleanupResult {
        val res = purgeStaleTempFiles(ctx, maxAgeMs = STALE_MEDIA_AGE_MS)
        val isSevere = level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        if (isSevere) {
            onAggressiveTrim?.invoke()
        }
        return res
    }

    private fun inspectTransientTempFiles(cacheDir: File?): Pair<Int, Long> {
        if (cacheDir == null || !cacheDir.exists()) return 0 to 0L
        var count = 0
        var bytes = 0L
        val camDir = File(cacheDir, "camera_temp")
        if (camDir.exists() && camDir.isDirectory) {
            camDir.listFiles()?.forEach { f ->
                if (f.isFile) {
                    count++
                    bytes += f.length()
                }
            }
        }
        cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.startsWith("vika_gemini_tts_") || f.name.startsWith("vika_briefing_") || f.name.startsWith("whisper_stt_") || f.name.startsWith("vika_whisper_"))) {
                count++
                bytes += f.length()
            }
        }
        return count to bytes
    }

    private fun computeDirectoryBytes(dir: File?, depth: Int = 0): Long {
        if (dir == null || !dir.exists() || depth > 4) return 0L
        if (dir.isFile) return dir.length()
        var sum = 0L
        dir.listFiles()?.forEach { child ->
            sum += if (child.isDirectory) computeDirectoryBytes(child, depth + 1) else child.length()
        }
        return sum
    }
}
