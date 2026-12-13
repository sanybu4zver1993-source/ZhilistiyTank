package com.example

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure deterministic Psychomotor Vigilance Test (PVT) math & trial state machine (Part J).
 * Designed for nanosecond-accurate VSYNC onset + hardware touch timing without WebView/DOM jitter.
 */
object NativePvtEngine {
    const val TOTAL_TRIALS = 5
    const val MIN_VALID_RT_MS = 100
    const val LAPSE_THRESHOLD_MS = 500
    const val MIN_WAIT_DELAY_MS = 1500L
    const val MAX_WAIT_DELAY_MS = 4800L

    enum class Phase {
        IDLE,
        WAITING,
        ARMED_VSYNC,
        READY,
        FALSE_START,
        COMPLETE
    }

    data class SeriesStats(
        val medianMs: Int,
        val madMs: Int,
        val meanMs: Int,
        val fastest10Ms: Int,
        val slowest10Ms: Int,
        val jitterMs: Int,
        val lapses: Int,
        val falseStarts: Int,
        val frameBudgetMs: Float,
        val hzEstimate: Int,
        val trials: List<Int>
    ) {
        fun toResultJson(source: String = "native_vsync"): JSONObject {
            val trialsArr = JSONArray()
            trials.forEach { trialsArr.put(it) }
            return JSONObject()
                .put("ok", true)
                .put("source", source)
                .put("medianMs", medianMs)
                .put("madMs", madMs)
                .put("meanMs", meanMs)
                .put("fastest10Ms", fastest10Ms)
                .put("slowest10Ms", slowest10Ms)
                .put("jitterMs", jitterMs)
                .put("lapses", lapses)
                .put("falseStarts", falseStarts)
                .put("frameBudgetMs", ((frameBudgetMs * 10f).roundToInt() / 10.0))
                .put("hzEstimate", hzEstimate)
                .put("trials", trialsArr)
        }
    }

    fun medianDouble(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    fun madDouble(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val med = medianDouble(values)
        return medianDouble(values.map { abs(it - med) })
    }

    fun computeReactionMs(onsetNanos: Long, touchNanos: Long): Int {
        if (onsetNanos <= 0L || touchNanos <= onsetNanos) return 1
        return ((touchNanos - onsetNanos) / 1_000_000.0).roundToInt().coerceAtLeast(1)
    }

    fun computeSeriesStats(
        trialsRaw: List<Int>,
        falseStartsCount: Int,
        frameBudgetMs: Float = 16.7f
    ): SeriesStats {
        val clean = trialsRaw.map { it.coerceAtLeast(1) }
        val sorted = clean.sorted()
        val asDoubles = clean.map { it.toDouble() }
        val medianMs = medianDouble(asDoubles).roundToInt()
        val madMs = madDouble(asDoubles).roundToInt()
        val meanMs = if (clean.isNotEmpty()) {
            (clean.sum().toDouble() / clean.size).roundToInt()
        } else {
            0
        }
        val fastest = sorted.firstOrNull() ?: 0
        val slowest = sorted.lastOrNull() ?: 0
        val jitter = (slowest - fastest).coerceAtLeast(0)
        val lapses = clean.count { it > LAPSE_THRESHOLD_MS }
        val safeBudget = frameBudgetMs.coerceIn(4.0f, 35.0f)
        val hzEstimate = (1000f / safeBudget).roundToInt().coerceIn(30, 240)
        return SeriesStats(
            medianMs = medianMs,
            madMs = madMs,
            meanMs = meanMs,
            fastest10Ms = fastest,
            slowest10Ms = slowest,
            jitterMs = jitter,
            lapses = lapses,
            falseStarts = falseStartsCount.coerceAtLeast(0),
            frameBudgetMs = safeBudget,
            hzEstimate = hzEstimate,
            trials = clean
        )
    }
}
