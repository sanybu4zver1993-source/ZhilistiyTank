package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

object VikaCallManager {
    private const val TAG = "AudioAlertMgr"
    internal const val PREFS = "audio_alert_state"
    internal const val LEGACY_PREFS = "TankVikaCallPrefs"
    internal const val KEY_CONFIG_JSON = "vika_call_config_json"
    internal const val KEY_CLIPS_INDEX_JSON = "vika_voice_clips_index_json"
    private const val KEY_LAST_CLIP_ID = "last_played_clip_id"
    private const val KEY_LAST_PHRASE_IDX = "last_phrase_idx"
    private const val KEY_REDIAL_AT_MS = "redial_scheduled_at_ms"
    private const val KEY_REDIAL_SCENARIO = "redial_scenario"
    private const val KEY_REDIAL_PHRASE = "redial_phrase"
    private const val KEY_REDIAL_CLIP_ID = "redial_clip_id"
    private const val KEY_GEMINI_TTS_DAY = "gemini_tts_day"
    private const val KEY_GEMINI_TTS_COUNT = "gemini_tts_count"
    private const val KEY_GEMINI_TTS_COOLDOWN_UNTIL_MS = "gemini_tts_cooldown_until_ms"
    private const val KEY_GEMINI_TTS_LAST_REASON = "gemini_tts_last_reason"
    internal const val KEY_VIDEO_LOOP_META_JSON = "vika_video_loop_meta_json"
    internal const val KEY_VIDEO_GREETING_META_JSON = "vika_video_greeting_meta_json"
    internal const val KEY_CALL_CONFIG_MIGRATION_V2 = "call_cfg_migrated_v2"
    private const val KEY_RECENT_CALL_PHRASES_JSON = "vika_recent_call_phrases_json"

    const val CALL_SLOT_BASE_ID = 2501
    const val MAX_CALL_SLOTS = 16
    const val REDIAL_ALARM_ID = 2599
    const val TRANSCRIPT_INBOX_NOTIF_ID = 2560
    const val CLIPS_DIR_NAME = "vika_voice_clips"
    const val VIDEO_LOOP_DIR_NAME = "vika_video_loop"
    const val VIDEO_GREETING_DIR_NAME = "vika_video_greeting"
    const val SLOT_VIDEO_GREETING = "greeting"
    const val SLOT_VIDEO_LOOP = "loop"
    const val MAX_CLIPS_CAP = 64
    const val MAX_SINGLE_CLIP_BYTES = 15L * 1024L * 1024L
    const val MAX_VIDEO_LOOP_BYTES = 60L * 1024L * 1024L
    const val MIN_VIDEO_GREETING_MS = 1_000L
    const val MIN_VIDEO_LOOP_MS = 4_000L
    const val MAX_VIDEO_LOOP_MS = 61_000L
    const val GEMINI_TTS_MODEL = "gemini-3.8-flash-lite-tts"
    val GEMINI_TTS_CASCADE = listOf(
        "gemini-3.8-flash-lite-tts",
        "gemini-3.8-flash-tts"
    )
    const val GROQ_WHISPER_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
    const val GROQ_WHISPER_MODEL = "whisper-large-v3-turbo"
    val GROQ_WHISPER_CASCADE = listOf(
        "whisper-large-v3-turbo",
        "whisper-large-v3"
    )
    const val GEMINI_TTS_COOLDOWN_MINUTES = 1L

    internal const val CALL_COOLDOWN_429_MS = 45_000L
    internal const val CALL_COOLDOWN_AUTH_MS = 180_000L
    internal const val CALL_COOLDOWN_TIMEOUT_MS = 30_000L
    internal const val CALL_TTS_429_COOLDOWN_MS = 45_000L
    internal const val CALL_TTS_HTTP_COOLDOWN_MS = 45_000L
    internal const val CALL_TTS_TIMEOUT_COOLDOWN_MS = 45_000L
    internal const val CALL_TIMEOUT_STREAK_LIMIT = 2

    internal const val CALL_STT_CONNECT_TIMEOUT_MS = 2_000
    internal const val CALL_STT_READ_TIMEOUT_MS = 4_500
    internal const val CALL_STT_TOTAL_TIMEOUT_MS = 5_000
    internal const val CALL_STT_HARD_CEILING_MS = 6_000L

    internal const val CALL_TTS_CONNECT_TIMEOUT_MS = 2_500
    internal const val CALL_TTS_READ_TIMEOUT_MS = 7_000
    internal const val CALL_TTS_TOTAL_TIMEOUT_MS = 7_500
    internal const val CALL_TTS_HARD_CEILING_MS = 9_500L
    internal const val CALL_TTS_MAX_ATTEMPTS = 4

    internal const val CALL_LLM_DIALOGUE_BUDGET_MS = 10_000L
    internal const val CALL_LLM_GREETING_BUDGET_MS = 11_000L
    internal const val CALL_LLM_PER_HOP_CONNECT_TIMEOUT_MS = 1_800
    internal const val CALL_LLM_PER_HOP_READ_TIMEOUT_MS = 3_100
    internal const val CALL_LLM_PER_HOP_CALL_TIMEOUT_MS = 3_500
    internal const val CALL_LLM_GREETING_HOP_CALL_TIMEOUT_MS = 3_800
    internal const val CALL_LLM_RETRY_CAP_MS = 2_400
    internal const val CALL_LLM_DIALOGUE_MAX_TOKENS = 145
    internal const val CALL_LLM_GREETING_MAX_TOKENS = 135
    internal const val CALL_LLM_HEDGE_FANOUT = 2

    private val targetCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val targetTimeoutStreak = ConcurrentHashMap<String, AtomicInteger>()
    private val geminiTtsTimeoutStreak = AtomicInteger(0)

    internal fun targetCooldownKey(scope: String, provider: String, apiKey: String): String {
        val keyTag = if (apiKey.isBlank()) "anon" else apiKey.hashCode().toUInt().toString(16)
        return "${scope.trim().lowercase()}:${provider.trim().lowercase()}:$keyTag"
    }

    internal fun isTargetInCooldown(scope: String, provider: String, apiKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val k = targetCooldownKey(scope, provider, apiKey)
        val until = targetCooldownUntilMs[k] ?: return false
        if (until <= nowMs) {
            targetCooldownUntilMs.remove(k, until)
            return false
        }
        return true
    }

    internal fun recordTargetSuccess(scope: String, provider: String, apiKey: String) {
        val k = targetCooldownKey(scope, provider, apiKey)
        targetCooldownUntilMs.remove(k)
        targetTimeoutStreak.remove(k)
    }

    internal fun recordTargetFailure(
        scope: String,
        provider: String,
        apiKey: String,
        httpStatus: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val k = targetCooldownKey(scope, provider, apiKey)
        when {
            httpStatus == 429 -> {
                targetTimeoutStreak.remove(k)
                targetCooldownUntilMs[k] = nowMs + CALL_COOLDOWN_429_MS
            }
            httpStatus == 401 || httpStatus == 403 -> {
                targetTimeoutStreak.remove(k)
                targetCooldownUntilMs[k] = nowMs + CALL_COOLDOWN_AUTH_MS
            }
            httpStatus == 0 -> {
                val streak = targetTimeoutStreak.computeIfAbsent(k) { AtomicInteger(0) }.incrementAndGet()
                if (streak >= CALL_TIMEOUT_STREAK_LIMIT) {
                    targetCooldownUntilMs[k] = nowMs + CALL_COOLDOWN_TIMEOUT_MS
                    targetTimeoutStreak.remove(k)
                }
            }
        }
    }

    internal fun <T> prioritizeReadyTargets(
        items: List<T>,
        nowMs: Long = System.currentTimeMillis(),
        keyFn: (T) -> String
    ): List<T> {
        if (items.size <= 1) return items
        return items.sortedBy { item ->
            val until = targetCooldownUntilMs[keyFn(item)] ?: 0L
            if (until <= nowMs) 0L else until
        }
    }

    internal fun resetAllCallCooldownsForTest() {
        targetCooldownUntilMs.clear()
        targetTimeoutStreak.clear()
        geminiTtsTimeoutStreak.set(0)
    }

    @Volatile
    private var lastWinningCallProvider: String = ""

    @Volatile
    private var lastWinningCallModel: String = ""

    @Volatile
    private var lastWinningGeminiTtsModel: String = ""

    private fun recordWinningCallModel(provider: String, model: String) {
        if (provider.isNotBlank() && model.isNotBlank()) {
            lastWinningCallProvider = provider.trim().lowercase()
            lastWinningCallModel = model.trim()
        }
    }

    internal fun <T : Any> raceFirstNonNull(
        tasks: List<() -> T?>,
        maxWaitMs: Long
    ): T? {
        if (tasks.isEmpty() || maxWaitMs <= 0L) return null
        if (tasks.size == 1) return runCatching { tasks[0]() }.getOrNull()
        val pool = Executors.newFixedThreadPool(tasks.size) { runnable ->
            Thread(runnable, "vika-ai-hedge").apply { isDaemon = true }
        }
        val queue = ArrayBlockingQueue<Boolean>(tasks.size)
        val winner = AtomicReference<T?>(null)
        val remaining = AtomicInteger(tasks.size)
        val futures = tasks.map { task ->
            pool.submit {
                val res = runCatching { task() }.getOrNull()
                if (res != null && winner.compareAndSet(null, res)) {
                    queue.offer(true)
                } else if (remaining.decrementAndGet() == 0) {
                    queue.offer(false)
                }
            }
        }
        return try {
            val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxWaitMs.coerceAtLeast(1L))
            while (winner.get() == null) {
                val leftNs = deadlineNs - System.nanoTime()
                if (leftNs <= 0L) break
                val signal = queue.poll(leftNs, TimeUnit.NANOSECONDS) ?: break
                if (signal || remaining.get() <= 0) break
            }
            winner.get()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            winner.get()
        } finally {
            futures.forEach { it.cancel(true) }
            pool.shutdownNow()
        }
    }

    internal fun splitHedgeLeadAndRest(
        orderedPool: List<VaultManager.Companion.AiPoolProfile>,
        maxFanout: Int = CALL_LLM_HEDGE_FANOUT
    ): Pair<List<VaultManager.Companion.AiPoolProfile>, List<VaultManager.Companion.AiPoolProfile>> {
        val eligible = orderedPool.filter { entry ->
            if (entry.provider == "google") return@filter false
            if (entry.endpointUrl.isBlank() || entry.modelId.isBlank()) return@filter false
            val isLoop = entry.allowLoopback && (
                entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                    entry.endpointUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                )
            val isAnonOvh = entry.endpointUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
            isLoop || isAnonOvh || entry.apiKey.isNotBlank()
        }
        val hedge = mutableListOf<VaultManager.Companion.AiPoolProfile>()
        val seenProviders = mutableSetOf<String>()
        val rest = mutableListOf<VaultManager.Companion.AiPoolProfile>()
        for (entry in eligible) {
            val provKey = entry.provider.trim().lowercase().ifBlank { entry.endpointUrl.trim().lowercase() }
            if (hedge.size < maxFanout && seenProviders.add(provKey)) {
                hedge.add(entry)
            } else {
                rest.add(entry)
            }
        }
        return hedge to rest
    }

    fun normalizeSlotMode(raw: String?): String {
        val clean = raw?.trim()?.lowercase().orEmpty()
        return when (clean) {
            "ai", "llm", "online" -> "ai"
            "offline_clip", "clip", "offline" -> "offline_clip"
            else -> "auto"
        }
    }

    data class CallSlot(
        val hour: Int,
        val minute: Int,
        val scenario: String,
        val enabled: Boolean = true,
        val mode: String = "auto"
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("hour", hour.coerceIn(0, 23))
            .put("minute", minute.coerceIn(0, 59))
            .put("scenario", scenario)
            .put("enabled", enabled)
            .put("mode", normalizeSlotMode(mode))

        companion object {
            fun fromJson(obj: JSONObject?): CallSlot? {
                if (obj == null) return null
                val h = obj.optInt("hour", -1)
                val m = obj.optInt("minute", -1)
                if (h !in 0..23 || m !in 0..59) return null
                val sc = normalizeScenario(obj.optString("scenario", "general"))
                val slotMode = normalizeSlotMode(obj.optString("mode", "auto"))
                return CallSlot(h, m, sc, obj.optBoolean("enabled", true), slotMode)
            }
        }
    }

    const val DEFAULT_CALLER_LABEL = "Вика-тренер 🔥"

    data class CallConfig(
        val enabled: Boolean = false,
        val stealthCallerName: Boolean = false,
        val callerLabel: String = DEFAULT_CALLER_LABEL,
        val stealthLabel: String = "Входящий таймер",
        val redialOnDeclineMinutes: Int = 0,
        val ringTimeoutSeconds: Int = 35,
        val preferVoiceClips: Boolean = false,
        val ttsOnlineAiEnabled: Boolean = true,
        val ttsRate: Float = 1.02f,
        val ttsPitch: Float = 1.06f,
        val liveDialogueEnabled: Boolean = true,
        val sttMode: String = "auto", // auto | gemini | whisper | android
        val voiceOutputMode: String = "gemini_first", // gemini_first | android_tts | offline_only
        val geminiTtsVoice: String = "Kore", // Kore | Aoede | Leda | Zephyr
        val geminiTtsModelMode: String = "expressive", // expressive (3.8-flash-tts first) | auto (lite first) | lite
        val autoListenAfterReply: Boolean = true,
        val afterGreetingMode: String = "auto", // auto | photo
        val mouthX: Float = 0.50f,
        val mouthY: Float = 0.24f,
        val everyOtherDayEnabled: Boolean = false,
        val restDayCheckinEnabled: Boolean = true,
        val cycleAnchorDayEpoch: Long = 0L,
        val scheduleSlots: List<CallSlot> = defaultSlots()
    ) {
        fun effectiveCallerName(): String =
            if (stealthCallerName) stealthLabel.ifBlank { "Входящий таймер" }
            else callerLabel.ifBlank { DEFAULT_CALLER_LABEL }

        fun toJson(): JSONObject {
            val sArr = JSONArray()
            sortSlotsChronologically(scheduleSlots).take(MAX_CALL_SLOTS).forEach { sArr.put(it.toJson()) }
            return JSONObject()
                .put("enabled", enabled)
                .put("stealthCallerName", stealthCallerName)
                .put("callerLabel", callerLabel)
                .put("stealthLabel", stealthLabel)
                .put("redialOnDeclineMinutes", redialOnDeclineMinutes)
                .put("ringTimeoutSeconds", ringTimeoutSeconds)
                .put("preferVoiceClips", preferVoiceClips)
                .put("ttsOnlineAiEnabled", ttsOnlineAiEnabled)
                .put("ttsRate", ttsRate.toDouble())
                .put("ttsPitch", ttsPitch.toDouble())
                .put("liveDialogueEnabled", liveDialogueEnabled)
                .put("sttMode", normalizeSttMode(sttMode))
                .put("voiceOutputMode", normalizeVoiceOutputMode(voiceOutputMode))
                .put("geminiTtsVoice", normalizeGeminiTtsVoice(geminiTtsVoice))
                .put("geminiTtsModelMode", normalizeGeminiTtsModelMode(geminiTtsModelMode))
                .put("autoListenAfterReply", autoListenAfterReply)
                .put("afterGreetingMode", normalizeAfterGreetingMode(afterGreetingMode))
                .put("mouthX", clampMouthX(mouthX).toDouble())
                .put("mouthY", clampMouthY(mouthY).toDouble())
                .put("everyOtherDayEnabled", everyOtherDayEnabled)
                .put("restDayCheckinEnabled", restDayCheckinEnabled)
                .put("cycleAnchorDayEpoch", cycleAnchorDayEpoch)
                .put("scheduleSlots", sArr)
        }

        companion object {
            fun sortSlotsChronologically(slots: List<CallSlot>): List<CallSlot> =
                slots.sortedWith(compareBy<CallSlot>({ it.hour * 60 + it.minute }, { it.scenario }))

            fun defaultSlots(): List<CallSlot> = listOf(
                CallSlot(9, 0, "morning", true),
                CallSlot(9, 20, "workout", true),
                CallSlot(15, 0, "workout", true),
                CallSlot(21, 0, "care", true)
            )

            fun fromJson(obj: JSONObject?): CallConfig {
                if (obj == null) return CallConfig()
                val slotsArr = obj.optJSONArray("scheduleSlots")
                val parsedSlots = mutableListOf<CallSlot>()
                if (slotsArr != null) {
                    for (i in 0 until minOf(slotsArr.length(), MAX_CALL_SLOTS)) {
                        CallSlot.fromJson(slotsArr.optJSONObject(i))?.let { parsedSlots.add(it) }
                    }
                }
                val rawCaller = obj.optString("callerLabel", DEFAULT_CALLER_LABEL).trim().take(48)
                val normalizedCaller = when {
                    rawCaller.isEmpty() ||
                        rawCaller == "Вика 💋" ||
                        rawCaller == "Викуля ❤️" ||
                        rawCaller.equals("Жилистый Танк", ignoreCase = true) -> DEFAULT_CALLER_LABEL
                    else -> rawCaller
                }
                return CallConfig(
                    enabled = obj.optBoolean("enabled", false),
                    stealthCallerName = obj.optBoolean("stealthCallerName", false),
                    callerLabel = normalizedCaller,
                    stealthLabel = obj.optString("stealthLabel", "Входящий таймер").trim().take(48).ifEmpty { "Входящий таймер" },
                    redialOnDeclineMinutes = obj.optInt("redialOnDeclineMinutes", 0).coerceIn(0, 60),
                    ringTimeoutSeconds = obj.optInt("ringTimeoutSeconds", 35).coerceIn(15, 90),
                    preferVoiceClips = obj.optBoolean("preferVoiceClips", false),
                    ttsOnlineAiEnabled = obj.optBoolean("ttsOnlineAiEnabled", true),
                    ttsRate = obj.optDouble("ttsRate", 1.02).toFloat().coerceIn(0.6f, 1.6f),
                    ttsPitch = obj.optDouble("ttsPitch", 1.06).toFloat().coerceIn(0.6f, 1.6f),
                    liveDialogueEnabled = obj.optBoolean("liveDialogueEnabled", true),
                    sttMode = normalizeSttMode(obj.optString("sttMode", "auto")),
                    voiceOutputMode = normalizeVoiceOutputMode(obj.optString("voiceOutputMode", "gemini_first")),
                    geminiTtsVoice = normalizeGeminiTtsVoice(obj.optString("geminiTtsVoice", "Kore")),
                    geminiTtsModelMode = normalizeGeminiTtsModelMode(obj.optString("geminiTtsModelMode", "expressive")),
                    autoListenAfterReply = obj.optBoolean("autoListenAfterReply", true),
                    afterGreetingMode = normalizeAfterGreetingMode(obj.optString("afterGreetingMode", "auto")),
                    mouthX = clampMouthX(obj.optDouble("mouthX", 0.50).toFloat()),
                    mouthY = clampMouthY(obj.optDouble("mouthY", 0.24).toFloat()),
                    everyOtherDayEnabled = obj.optBoolean("everyOtherDayEnabled", false),
                    restDayCheckinEnabled = obj.optBoolean("restDayCheckinEnabled", true),
                    cycleAnchorDayEpoch = obj.optLong("cycleAnchorDayEpoch", 0L).coerceAtLeast(0L),
                    scheduleSlots = sortSlotsChronologically(if (slotsArr != null) parsedSlots else defaultSlots())
                )
            }
        }
    }

    fun prettifyClipTitle(raw: String): String {
        val noExt = raw.trim()
            .replace(Regex("""\.(ogg|oga|opus|mp3|wav|m4a|aac)$""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (noExt.isEmpty()) return "Голосовая запись"
        if (noExt.matches(Regex("""^\d+[_\-]\d+.*""")) || noExt.matches(Regex("""^vc_[a-f0-9]+$""", RegexOption.IGNORE_CASE))) {
            return "Голосовая запись"
        }
        return noExt
            .replace(Regex("""^\d+[_\s-]+"""), "")
            .replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifEmpty { "Голосовая запись" }
            .take(40)
    }

    data class VoiceClip(
        val id: String,
        val fileName: String,
        val displayName: String,
        val category: String,
        val sizeBytes: Long,
        val addedAtMs: Long
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("fileName", fileName)
            .put("displayName", displayName)
            .put("category", category)
            .put("sizeBytes", sizeBytes)
            .put("addedAtMs", addedAtMs)

        companion object {
            fun fromJson(obj: JSONObject?): VoiceClip? {
                if (obj == null) return null
                val id = obj.optString("id", "").trim()
                val fn = obj.optString("fileName", "").trim()
                if (id.isEmpty() || fn.isEmpty()) return null
                return VoiceClip(
                    id = id,
                    fileName = fn,
                    displayName = obj.optString("displayName", fn).trim().take(80),
                    category = normalizeScenario(obj.optString("category", "general")),
                    sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                    addedAtMs = obj.optLong("addedAtMs", 0L).coerceAtLeast(0L)
                )
            }
        }
    }

    fun normalizeScenario(raw: String?): String {
        val clean = raw?.trim()?.lowercase().orEmpty()
        return when (clean) {
            "morning", "wake", "breakfast" -> "morning"
            "workout", "jeff", "train", "gym" -> "workout"
            "freq", "phase", "phaseengine", "frequency", "frequencies", "genus", "flow", "sws" -> "freq"
            "freq_genus" -> "freq_genus"
            "freq_flow" -> "freq_flow"
            "freq_titan_athlete", "titan_athlete", "titan_recovery" -> "freq_titan_athlete"
            "freq_gateway", "gateway" -> "freq_gateway"
            "freq_titan_legacy", "titan_legacy" -> "freq_titan_legacy"
            "freq_epiphysis", "epiphysis", "gamma_pac" -> "freq_epiphysis"
            "freq_ether", "ether", "plasma" -> "freq_ether"
            "freq_sws" -> "freq_sws"
            "supps", "supp", "vitamins", "vitamin", "bads", "bad", "collagen" -> "supps"
            "tease", "spicy", "flirt", "reward" -> "tease"
            "care", "evening", "sleep", "meditation" -> "care"
            else -> "general"
        }
    }

    fun isFreqScenario(raw: String?): Boolean {
        val norm = normalizeScenario(raw)
        return norm == "freq" || norm.startsWith("freq_")
    }

    fun scenarioLabelRu(scenario: String): String = when (normalizeScenario(scenario)) {
        "morning" -> "☀️ Утро / Микулин"
        "workout" -> "🦴 Джефф / Треня"
        "freq" -> "🎧 Частоты PhaseEngine"
        "freq_genus" -> "☀️ GENUS (Утро)"
        "freq_flow" -> "⚡ Flow (День)"
        "freq_titan_athlete" -> "🏋️ Титан Athlete"
        "freq_gateway" -> "🌌 Врата (Gateway)"
        "freq_titan_legacy" -> "🗿 Титан Legacy"
        "freq_epiphysis" -> "🔺 Эпифиз (Gamma)"
        "freq_ether" -> "⚡ Эфир (Plasma)"
        "freq_sws" -> "🌙 Ночь (SWS)"
        "supps" -> "💊 Витамины / БАДы"
        "tease" -> "😈 Дерзкий пинок"
        "care" -> "🌬️ Вечер / ЦНС"
        else -> "💬 Общий"
    }

    internal fun spokenTopicHint(scenario: String): String = when (normalizeScenario(scenario)) {
        "morning" -> "утренний подъём, вода и старт дня"
        "workout" -> "тренировка и восстановление по плану дня"
        "freq" -> "режим частот PhaseEngine по текущему времени"
        "freq_genus" -> "утренняя активация мозга в PhaseEngine"
        "freq_flow" -> "дневной фокус и поток в PhaseEngine"
        "freq_titan_athlete" -> "восстановление дыханием и пульсом после нагрузки"
        "freq_gateway" -> "парасимпатический сброс напряжения после дня"
        "freq_titan_legacy" -> "восстановление при усталости и боли"
        "freq_epiphysis" -> "гамма-режим для чтения и учёбы"
        "freq_ether" -> "выгрузка мыслей и тревоги перед сном"
        "freq_sws" -> "подготовка к глубокому сну"
        "supps" -> "витамины и добавки по расписанию"
        "tease" -> "живой заряд мотивации и пинок к действию"
        "care" -> "вечернее восстановление и отдых нервной системы"
        else -> "живой разговор о самочувствии и делах дня"
    }

    fun phaseProtocolHintForScenario(scenario: String, cal: Calendar = Calendar.getInstance()): String =
        when (normalizeScenario(scenario)) {
            "freq_genus" -> "Утро (GENUS) · 15–30м · громк. 7–9/15 (после душа и завтрака, снять сонный туман 40 Гц + 13.5 Гц SMR)"
            "freq_flow" -> "День (Flow) · 20–45м · громк. 6–8/15 (поток 10.2 Гц Alpha -> 14 Гц SMR для кодинга и задач)"
            "freq_titan_athlete" -> "Титан Athlete / Recovery · 10–20м · громк. 5–7/15 (дыхательный пейсер 0.075–0.120 Гц, ~6 в/мин, вдох 40% / выдох 60% — восстановление ВСР/HRV сразу после тренировки или стресса)"
            "freq_gateway" -> "Врата (Gateway) · 15–25м · громк. 4–6/15 (парасимпатика ~7 Гц тета/альфа + 0.1 Гц огибающая — сброс напряжения после дня)"
            "freq_titan_legacy" -> "Титан Legacy · 20–40м · громк. 6–8/15 (285/396/528 Гц + Курамото + 2 Гц дельта — при усталости, мышечной боли или тревоге)"
            "freq_epiphysis" -> "Эпифиз (Gamma PAC) · 15–30м · громк. 5–7/15 (936 Гц + 7.83 Гц тета + 40 Гц гамма — ТОЛЬКО если реально читаешь или учишься; перед сном не стимулировать!)"
            "freq_ether" -> "Эфир (Plasma) · 15–20м · громк. 3–5/15 (MWO Лаховского + 4.5 Гц тета — выгрузка навязчивых мыслей и тревоги перед сном)"
            "freq_sws" -> "Ночь (SWS Protocol) · 30–60м · громк. 3–5/15 (1.5 Гц дельта + сонные веретёна 11–15.5 Гц — строго в постели ко сну)"
            else -> CoachScheduler.buildPhaseEngineHint(cal)
        }

    fun clipsDir(ctx: Context): File =
        File(ctx.noBackupFilesDir, CLIPS_DIR_NAME).apply { if (!exists()) mkdirs() }

    internal fun migrateConflictingSlots(
        slots: List<CallSlot>,
        pushMinutes: List<Int> = CoachScheduler.DAILY_CHECKPOINTS.map { it.hour * 60 + it.minute },
        minGapMin: Int = 10
    ): Pair<List<CallSlot>, Boolean> {
        if (slots.isEmpty() || pushMinutes.isEmpty()) return slots to false
        var changed = false
        val used = mutableSetOf<Int>()
        val result = slots.map { slot ->
            var totalMin = (slot.hour.coerceIn(0, 23) * 60 + slot.minute.coerceIn(0, 59))
            val conflictsWithPush = { m: Int ->
                pushMinutes.any { pm ->
                    val diff = kotlin.math.abs(m - pm)
                    minOf(diff, 1440 - diff) < minGapMin
                }
            }
            var guard = 0
            while ((conflictsWithPush(totalMin) || used.contains(totalMin)) && guard < 48) {
                totalMin = (totalMin + 15) % 1440
                guard++
                changed = true
            }
            used.add(totalMin)
            slot.copy(hour = totalMin / 60, minute = totalMin % 60)
        }
        return CallConfig.sortSlotsChronologically(result) to changed
    }

    @Synchronized
    fun loadConfig(ctx: Context): CallConfig {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val raw = sp.getString(KEY_CONFIG_JSON, null)
        if (raw == null) {
            if (!sp.getBoolean(KEY_CALL_CONFIG_MIGRATION_V2, false)) {
                sp.edit()
                    .putBoolean(KEY_CALL_CONFIG_MIGRATION_V2, true)
                    .putBoolean("slot_collision_migrated_v1", true)
                    .commit()
            }
            return CallConfig()
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        var current = CallConfig.fromJson(obj)
        var dirty = false
        if (!sp.getBoolean(KEY_CALL_CONFIG_MIGRATION_V2, false)) {
            current = current.copy(
                ttsOnlineAiEnabled = true,
                preferVoiceClips = false
            )
            dirty = true
        }
        if (!sp.getBoolean("slot_collision_migrated_v1", false)) {
            val (migratedSlots, slotsChanged) = migrateConflictingSlots(current.scheduleSlots)
            if (slotsChanged) {
                current = current.copy(scheduleSlots = migratedSlots)
                dirty = true
            }
            sp.edit()
                .apply { if (dirty) putString(KEY_CONFIG_JSON, current.toJson().toString()) }
                .putBoolean(KEY_CALL_CONFIG_MIGRATION_V2, true)
                .putBoolean("slot_collision_migrated_v1", true)
                .commit()
            return current
        }
        if (dirty) {
            sp.edit()
                .putString(KEY_CONFIG_JSON, current.toJson().toString())
                .putBoolean(KEY_CALL_CONFIG_MIGRATION_V2, true)
                .commit()
        }
        return current
    }

    @Synchronized
    fun saveConfig(ctx: Context, cfg: CallConfig) {
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putString(KEY_CONFIG_JSON, cfg.toJson().toString())
            .putBoolean(KEY_CALL_CONFIG_MIGRATION_V2, true)
            .commit()
    }

    fun normalizeSttMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "gemini", "gemini_stt", "google" -> "gemini"
        "whisper", "groq" -> "whisper"
        "android", "system", "local" -> "android"
        else -> "auto"
    }

    fun normalizeVoiceOutputMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "android_tts", "android", "device" -> "android_tts"
        "offline_only", "offline", "clips" -> "offline_only"
        else -> "gemini_first"
    }

    fun normalizeGeminiTtsVoice(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "aoede" -> "Aoede"
        "leda" -> "Leda"
        "zephyr" -> "Zephyr"
        else -> "Kore"
    }

    fun normalizeGeminiTtsModelMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "auto", "fast" -> "auto"
        "lite", "eco" -> "lite"
        else -> "expressive"
    }

    fun buildGeminiTtsModelCascade(mode: String? = "expressive"): List<String> = when (normalizeGeminiTtsModelMode(mode)) {
        "auto" -> GEMINI_TTS_CASCADE
        "lite" -> listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts")
        else -> listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts")
    }

    fun formatGeminiTtsBadgeLabel(modelId: String?, voiceName: String): String {
        val voice = normalizeGeminiTtsVoice(voiceName)
        return when {
            modelId.isNullOrBlank() -> "Gemini TTS ($voice)"
            modelId.contains("3.8-flash-lite", ignoreCase = true) -> "Gemini 3.8 Lite ($voice)"
            modelId.contains("3.8-flash-tts", ignoreCase = true) -> "Gemini 3.8 TTS ($voice)"
            modelId.contains("2.5-flash", ignoreCase = true) -> "Gemini 2.5 TTS ($voice)"
            else -> "Gemini TTS ($voice)"
        }
    }

    fun normalizeAfterGreetingMode(raw: String?): String =
        if (raw?.trim()?.lowercase() == "photo") "photo" else "auto"

    fun clampMouthX(x: Float): Float = if (x.isFinite()) x.coerceIn(0.10f, 0.90f) else 0.50f

    fun clampMouthY(y: Float): Float = if (y.isFinite()) y.coerceIn(0.08f, 0.85f) else 0.24f

    private fun todayKey(nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return String.format("%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Synchronized
    fun getGeminiTtsQuotaStatusJson(ctx: Context, nowMs: Long = System.currentTimeMillis()): JSONObject {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val today = todayKey(nowMs)
        val savedDay = sp.getString(KEY_GEMINI_TTS_DAY, "") ?: ""
        val usedToday = if (savedDay == today) sp.getInt(KEY_GEMINI_TTS_COUNT, 0) else 0
        val cooldownUntil = sp.getLong(KEY_GEMINI_TTS_COOLDOWN_UNTIL_MS, 0L)
        val remSec = if (cooldownUntil > nowMs) ((cooldownUntil - nowMs) / 1000L).toInt() else 0
        val googleKeys = findGoogleKeysForTts(ctx)
        val hasGoogleKey = googleKeys.isNotEmpty()
        val hasGroqKey = findGroqKeysForWhisper(ctx).isNotEmpty()
        val anyPairReady = if (hasGoogleKey) {
            GEMINI_TTS_CASCADE.any { model ->
                googleKeys.any { key -> !isTargetInCooldown("tts:$model", "google", key, nowMs) }
            }
        } else {
            false
        }
        val effectiveCooldown = remSec > 0 && !anyPairReady
        return JSONObject()
            .put("todayKey", today)
            .put("usedToday", usedToday)
            .put("cooldownRemainingSec", if (effectiveCooldown) remSec else 0)
            .put("isInCooldown", effectiveCooldown)
            .put("lastReason", sp.getString(KEY_GEMINI_TTS_LAST_REASON, "") ?: "")
            .put("hasGoogleKey", hasGoogleKey)
            .put("googleKeysCount", googleKeys.size)
            .put("hasGeminiSttKey", hasGoogleKey)
            .put("hasGroqWhisperKey", hasGroqKey)
    }

    @Synchronized
    fun resetGeminiTtsCooldown(ctx: Context) {
        geminiTtsTimeoutStreak.set(0)
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .remove(KEY_GEMINI_TTS_COOLDOWN_UNTIL_MS)
            .remove(KEY_GEMINI_TTS_LAST_REASON)
            .commit()
    }

    @Synchronized
    private fun recordGeminiTtsSuccess(ctx: Context, nowMs: Long = System.currentTimeMillis()) {
        geminiTtsTimeoutStreak.set(0)
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val today = todayKey(nowMs)
        val prevCount = if (sp.getString(KEY_GEMINI_TTS_DAY, "") == today) sp.getInt(KEY_GEMINI_TTS_COUNT, 0) else 0
        sp.edit()
            .putString(KEY_GEMINI_TTS_DAY, today)
            .putInt(KEY_GEMINI_TTS_COUNT, prevCount + 1)
            .remove(KEY_GEMINI_TTS_COOLDOWN_UNTIL_MS)
            .putString(KEY_GEMINI_TTS_LAST_REASON, "ok")
            .commit()
    }

    @Synchronized
    private fun markGeminiTtsCooldownMs(ctx: Context, reason: String, durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putLong(KEY_GEMINI_TTS_COOLDOWN_UNTIL_MS, nowMs + durationMs.coerceAtLeast(1_000L))
            .putString(KEY_GEMINI_TTS_LAST_REASON, reason.take(64))
            .commit()
    }

    @Synchronized
    private fun markGeminiTtsCooldown(ctx: Context, reason: String, minutes: Long = GEMINI_TTS_COOLDOWN_MINUTES, nowMs: Long = System.currentTimeMillis()) {
        markGeminiTtsCooldownMs(ctx, reason, minutes * 60_000L, nowMs)
    }

    fun getConfigWithStatusJson(ctx: Context): JSONObject {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val cfg = loadConfig(ctx)
        val clips = listClips(ctx)
        val redialAt = sp.getLong(KEY_REDIAL_AT_MS, 0L)
        val activeRedialAt = if (redialAt > System.currentTimeMillis()) redialAt else 0L
        val (accLive, accListed) = TankAccessibilityService.refreshStatus(ctx)
        val cycle = computeWorkoutCycleState(cfg, pushCfg = runCatching { CoachScheduler.loadConfig(ctx) }.getOrNull())
        return cfg.toJson()
            .put("clipsCount", clips.size)
            .put("fullScreenIntentGranted", BlackoutManager.canUseFullScreenIntentCompat(ctx))
            .put("accessibilityConnectedLive", accLive)
            .put("accessibilityListedInSettings", accListed)
            .put("isApi33Plus", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            .put("redialScheduledAtMs", activeRedialAt)
            .put("redialScenario", sp.getString(KEY_REDIAL_SCENARIO, "") ?: "")
            .put("quotaStatus", getGeminiTtsQuotaStatusJson(ctx))
            .put("videoLoop", getVideoLoopStatusJson(ctx))
            .put("videoGreeting", getVideoGreetingStatusJson(ctx))
            .put("cycleStatusLabel", cycle.statusBadge)
            .put("cycleIsRestDay", cycle.isRestDay)
            .put("cycleDayLabel", cycle.dayLabel)
            .put("cycleTodayTask", cycle.todayTask)
            .put("cycleTomorrowTask", cycle.tomorrowTask)
    }

    data class WorkoutCycleState(
        val isRestDay: Boolean,
        val everyOtherDay: Boolean,
        val dayIndex: Int,
        val dayLabel: String,
        val todayTask: String,
        val tomorrowLabel: String,
        val tomorrowTask: String,
        val statusBadge: String
    )

    private fun localEpochDay(nowMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val offsetMs = cal.timeZone.getOffset(cal.timeInMillis).toLong()
        return Math.floorDiv(cal.timeInMillis + offsetMs, 86_400_000L)
    }

    fun computeWorkoutCycleState(
        cfg: CallConfig,
        nowMillis: Long = System.currentTimeMillis(),
        pushCfg: CoachScheduler.PushConfig? = null
    ): WorkoutCycleState {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val customPlan = pushCfg?.workoutPlanSummary.orEmpty()
        if (!cfg.everyOtherDayEnabled) {
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val tomDow = CoachScheduler.tomorrowDayOfWeek(dow)
            val todayLbl = CoachScheduler.dayAbbrev(dow)
            val tomLbl = CoachScheduler.dayAbbrev(tomDow)
            val todayT = CoachScheduler.weekdayWorkoutTask(dow, customPlan)
            val tomT = CoachScheduler.weekdayWorkoutTask(tomDow, customPlan)
            return WorkoutCycleState(
                isRestDay = false,
                everyOtherDay = false,
                dayIndex = dow,
                dayLabel = todayLbl,
                todayTask = todayT,
                tomorrowLabel = tomLbl,
                tomorrowTask = tomT,
                statusBadge = "📅 Обычный график · $todayLbl"
            )
        }
        val todayEpoch = localEpochDay(nowMillis)
        val anchor = if (cfg.cycleAnchorDayEpoch > 0L) cfg.cycleAnchorDayEpoch else todayEpoch
        val delta = todayEpoch - anchor
        val isRest = Math.floorMod(delta, 2L) != 0L
        val cycleDows = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.THURSDAY)
        val cycleNames = listOf("ГРУДЬ И ОТЖИМАНИЯ (ПН)", "НОГИ И ПРЕСС (ВТ)", "СПИНА И КИСТИ (ЧТ)")
        if (isRest) {
            val nextTrainStep = Math.floorMod(Math.floorDiv(delta + 1L, 2L), 3L).toInt()
            val nextDow = cycleDows[nextTrainStep]
            val nextTask = CoachScheduler.weekdayWorkoutTask(nextDow, customPlan)
            return WorkoutCycleState(
                isRestDay = true,
                everyOtherDay = true,
                dayIndex = nextTrainStep,
                dayLabel = "ДЕНЬ ОТДЫХА",
                todayTask = "День отдыха: восстановление связок, сон, белок и лёгкая ходьба 15 мин",
                tomorrowLabel = cycleNames[nextTrainStep],
                tomorrowTask = nextTask,
                statusBadge = "🌿 Сегодня: ДЕНЬ ОТДЫХА · завтра ${cycleNames[nextTrainStep]}"
            )
        }
        val step = Math.floorMod(Math.floorDiv(delta, 2L), 3L).toInt()
        val dow = cycleDows[step]
        val nextStep = (step + 1) % 3
        val todayTask = CoachScheduler.weekdayWorkoutTask(dow, customPlan)
        return WorkoutCycleState(
            isRestDay = false,
            everyOtherDay = true,
            dayIndex = step,
            dayLabel = cycleNames[step],
            todayTask = todayTask,
            tomorrowLabel = "ДЕНЬ ОТДЫХА (дальше ${cycleNames[nextStep]})",
            tomorrowTask = "Отдых и восстановление связок, сон, белок, ходьба 15 мин; следующая треня — ${cycleNames[nextStep]}",
            statusBadge = "🔥 Сегодня: ТРЕНИРОВКА · ${cycleNames[step]}"
        )
    }

    @Synchronized
    fun shiftWorkoutCyclePlusOne(ctx: Context, nowMillis: Long = System.currentTimeMillis()): CallConfig {
        val cfg = loadConfig(ctx)
        val todayEpoch = localEpochDay(nowMillis)
        val currentAnchor = if (cfg.cycleAnchorDayEpoch > 0L) cfg.cycleAnchorDayEpoch else todayEpoch
        val updated = cfg.copy(
            everyOtherDayEnabled = true,
            cycleAnchorDayEpoch = currentAnchor + 1L
        )
        saveConfig(ctx, updated)
        return updated
    }

    @Synchronized
    private fun recordRecentCallPhrase(ctx: Context, phrase: String) {
        val clean = phrase.trim().take(240)
        if (clean.length < 12) return
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val existing = getRecentCallPhrases(ctx).toMutableList()
        if (existing.lastOrNull() == clean) return
        existing.add(clean)
        val kept = existing.takeLast(3)
        val arr = JSONArray()
        kept.forEach { arr.put(it) }
        sp.edit().putString(KEY_RECENT_CALL_PHRASES_JSON, arr.toString()).commit()
    }

    private fun getRecentCallPhrases(ctx: Context): List<String> {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val raw = sp.getString(KEY_RECENT_CALL_PHRASES_JSON, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty()) add(s)
            }
        }.takeLast(3)
    }

    data class VideoLoopInfo(
        val exists: Boolean,
        val fileName: String = "",
        val displayName: String = "",
        val mimeType: String = "",
        val isVideo: Boolean = false,
        val sizeBytes: Long = 0L
    )

    fun videoLoopDir(ctx: Context): File =
        File(ctx.noBackupFilesDir, VIDEO_LOOP_DIR_NAME).apply {
            if (!exists()) mkdirs()
            val nm = File(this, ".nomedia")
            if (!nm.exists()) runCatching { nm.createNewFile() }
        }

    fun videoGreetingDir(ctx: Context): File =
        File(ctx.noBackupFilesDir, VIDEO_GREETING_DIR_NAME).apply {
            if (!exists()) mkdirs()
            val nm = File(this, ".nomedia")
            if (!nm.exists()) runCatching { nm.createNewFile() }
        }

    private fun slotDir(ctx: Context, slot: String): File =
        if (slot == SLOT_VIDEO_GREETING) videoGreetingDir(ctx) else videoLoopDir(ctx)

    private fun slotPrefKey(slot: String): String =
        if (slot == SLOT_VIDEO_GREETING) KEY_VIDEO_GREETING_META_JSON else KEY_VIDEO_LOOP_META_JSON

    private fun slotJsonField(slot: String): String =
        if (slot == SLOT_VIDEO_GREETING) "videoGreeting" else "videoLoop"

    @Synchronized
    private fun getVideoSlotInfo(ctx: Context, slot: String): VideoLoopInfo {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val raw = sp.getString(slotPrefKey(slot), null) ?: return VideoLoopInfo(exists = false)
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return VideoLoopInfo(exists = false)
        val fn = obj.optString("fileName", "").trim()
        if (fn.isEmpty()) return VideoLoopInfo(exists = false)
        val f = File(slotDir(ctx, slot), fn)
        if (!f.exists() || !f.isFile || f.length() <= 0L) return VideoLoopInfo(exists = false)
        val mime = obj.optString("mimeType", "video/mp4").lowercase()
        val isVid = mime.startsWith("video/")
        return VideoLoopInfo(
            exists = true,
            fileName = fn,
            displayName = obj.optString("displayName", fn).trim().ifEmpty { fn },
            mimeType = mime,
            isVideo = isVid,
            sizeBytes = f.length()
        )
    }

    private fun getVideoSlotStatusJson(ctx: Context, slot: String): JSONObject {
        val info = getVideoSlotInfo(ctx, slot)
        return JSONObject()
            .put("slot", slot)
            .put("exists", info.exists)
            .put("fileName", info.fileName)
            .put("displayName", info.displayName)
            .put("mimeType", info.mimeType)
            .put("isVideo", info.isVideo)
            .put("sizeBytes", info.sizeBytes)
    }

    @Synchronized
    fun getVideoLoopInfo(ctx: Context): VideoLoopInfo = getVideoSlotInfo(ctx, SLOT_VIDEO_LOOP)

    @Synchronized
    fun getVideoGreetingInfo(ctx: Context): VideoLoopInfo = getVideoSlotInfo(ctx, SLOT_VIDEO_GREETING)

    fun getVideoLoopStatusJson(ctx: Context): JSONObject = getVideoSlotStatusJson(ctx, SLOT_VIDEO_LOOP)

    fun getVideoGreetingStatusJson(ctx: Context): JSONObject = getVideoSlotStatusJson(ctx, SLOT_VIDEO_GREETING)

    fun resolveVideoLoopFile(ctx: Context): Pair<File, VideoLoopInfo>? {
        val info = getVideoLoopInfo(ctx)
        if (!info.exists) return null
        val f = File(videoLoopDir(ctx), info.fileName)
        return if (f.exists() && f.isFile && f.length() > 0L) f to info else null
    }

    fun resolveVideoGreetingFile(ctx: Context): Pair<File, VideoLoopInfo>? {
        val info = getVideoGreetingInfo(ctx)
        if (!info.exists) return null
        val f = File(videoGreetingDir(ctx), info.fileName)
        return if (f.exists() && f.isFile && f.length() > 0L) f to info else null
    }

    fun hasAnyCallVideo(ctx: Context): Boolean =
        resolveVideoGreetingFile(ctx) != null || resolveVideoLoopFile(ctx) != null

    @Synchronized
    fun clearVideoLoop(ctx: Context): Boolean {
        runCatching { videoLoopDir(ctx).listFiles()?.forEach { if (it.name != ".nomedia") it.delete() } }
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit().remove(KEY_VIDEO_LOOP_META_JSON).commit()
        return true
    }

    @Synchronized
    fun clearVideoGreeting(ctx: Context): Boolean {
        runCatching { videoGreetingDir(ctx).listFiles()?.forEach { if (it.name != ".nomedia") it.delete() } }
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit().remove(KEY_VIDEO_GREETING_META_JSON).commit()
        return true
    }

    @Synchronized
    private fun importVideoSlotBytesForTestOrInternal(
        ctx: Context,
        slot: String,
        displayName: String,
        bytes: ByteArray,
        mimeType: String = "video/mp4"
    ): JSONObject {
        if (bytes.isEmpty() || bytes.size > MAX_VIDEO_LOOP_BYTES) {
            return JSONObject().put("ok", false).put("error", "Файл пуст или больше 60 МБ")
        }
        val cleanMime = mimeType.lowercase().trim().ifEmpty { "video/mp4" }
        val ext = when {
            cleanMime.contains("webm") -> "webm"
            cleanMime.contains("webp") -> "webp"
            cleanMime.contains("gif") -> "gif"
            else -> "mp4"
        }
        val dir = slotDir(ctx, slot)
        dir.listFiles()?.forEach { if (it.name != ".nomedia") it.delete() }
        val prefix = if (slot == SLOT_VIDEO_GREETING) "vika_greet_" else "vika_loop_"
        val fileName = "${prefix}${System.currentTimeMillis()}.$ext"
        val dest = File(dir, fileName)
        FileOutputStream(dest).use { it.write(bytes) }
        val cleanName = displayName.trim().take(80).ifEmpty { fileName }
        val meta = JSONObject()
            .put("fileName", fileName)
            .put("displayName", cleanName)
            .put("mimeType", cleanMime)
            .put("sizeBytes", dest.length())
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putString(slotPrefKey(slot), meta.toString())
            .commit()
        return JSONObject()
            .put("ok", true)
            .put("slot", slot)
            .put(slotJsonField(slot), getVideoSlotStatusJson(ctx, slot))
    }

    @Synchronized
    fun importVideoLoopBytesForTestOrInternal(
        ctx: Context,
        displayName: String,
        bytes: ByteArray,
        mimeType: String = "video/mp4"
    ): JSONObject = importVideoSlotBytesForTestOrInternal(ctx, SLOT_VIDEO_LOOP, displayName, bytes, mimeType)

    @Synchronized
    fun importVideoGreetingBytesForTestOrInternal(
        ctx: Context,
        displayName: String,
        bytes: ByteArray,
        mimeType: String = "video/mp4"
    ): JSONObject = importVideoSlotBytesForTestOrInternal(ctx, SLOT_VIDEO_GREETING, displayName, bytes, mimeType)

    @Synchronized
    private fun importVideoSlotFromUri(ctx: Context, slot: String, uri: Uri): JSONObject {
        val origName = queryDisplayName(ctx, uri)
        val rawMime = ctx.contentResolver.getType(uri)?.lowercase()?.trim().orEmpty()
        val extRaw = origName.substringAfterLast('.', "").lowercase()
        val mime = when {
            rawMime.startsWith("video/") -> rawMime
            rawMime.contains("webp") -> "image/webp"
            rawMime.contains("gif") -> "image/gif"
            extRaw == "webm" -> "video/webm"
            extRaw == "webp" -> "image/webp"
            extRaw == "gif" -> "image/gif"
            extRaw in setOf("mp4", "m4v", "mov", "3gp") -> "video/mp4"
            else -> ""
        }
        if (mime.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Выбери MP4, WebM, анимированный WebP или GIF")
        }
        val ext = when {
            mime.contains("webm") -> "webm"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            else -> "mp4"
        }
        val minMs = if (slot == SLOT_VIDEO_GREETING) MIN_VIDEO_GREETING_MS else MIN_VIDEO_LOOP_MS
        val minSec = (minMs / 1000L).toInt().coerceAtLeast(1)
        val dir = slotDir(ctx, slot)
        val tmpFile = File(dir, "tmp_${slot}_${System.currentTimeMillis()}.$ext")
        val copied = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                var total = 0L
                val buf = ByteArray(16384)
                FileOutputStream(tmpFile).use { out ->
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        if (total > MAX_VIDEO_LOOP_BYTES) {
                            throw IllegalStateException("Видео длиннее/тяжелее 60 МБ — обрежь до ${minSec}–60 сек")
                        }
                        out.write(buf, 0, r)
                    }
                }
                total
            } ?: 0L
        }.getOrElse { err ->
            runCatching { tmpFile.delete() }
            return JSONObject().put("ok", false).put("error", err.message ?: "Ошибка чтения видео")
        }
        if (copied <= 0L) {
            runCatching { tmpFile.delete() }
            return JSONObject().put("ok", false).put("error", "Не удалось прочитать файл")
        }
        if (mime.startsWith("video/")) {
            val durationMs = runCatching {
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(tmpFile.absolutePath)
                    mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrDefault(0L)
            if (durationMs > 0L && (durationMs < minMs || durationMs > MAX_VIDEO_LOOP_MS)) {
                runCatching { tmpFile.delete() }
                return JSONObject()
                    .put("ok", false)
                    .put("error", "Длительность видео должна быть от $minSec до 60 сек (сейчас ${durationMs / 1000L}с)")
            }
        }
        dir.listFiles()?.forEach { if (it.name != ".nomedia" && it.name != tmpFile.name) it.delete() }
        val prefix = if (slot == SLOT_VIDEO_GREETING) "vika_greet_" else "vika_loop_"
        val finalName = "${prefix}${System.currentTimeMillis()}.$ext"
        val finalFile = File(dir, finalName)
        if (!tmpFile.renameTo(finalFile)) {
            tmpFile.copyTo(finalFile, overwrite = true)
            tmpFile.delete()
        }
        val meta = JSONObject()
            .put("fileName", finalName)
            .put("displayName", origName.take(80))
            .put("mimeType", mime)
            .put("sizeBytes", finalFile.length())
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putString(slotPrefKey(slot), meta.toString())
            .commit()
        return JSONObject()
            .put("ok", true)
            .put("slot", slot)
            .put(slotJsonField(slot), getVideoSlotStatusJson(ctx, slot))
    }

    @Synchronized
    fun importVideoLoopFromUri(ctx: Context, uri: Uri): JSONObject =
        importVideoSlotFromUri(ctx, SLOT_VIDEO_LOOP, uri)

    @Synchronized
    fun importVideoGreetingFromUri(ctx: Context, uri: Uri): JSONObject =
        importVideoSlotFromUri(ctx, SLOT_VIDEO_GREETING, uri)

    @Synchronized
    fun listClips(ctx: Context): List<VoiceClip> {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val raw = sp.getString(KEY_CLIPS_INDEX_JSON, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val dir = clipsDir(ctx)
        val out = mutableListOf<VoiceClip>()
        for (i in 0 until arr.length()) {
            val clip = VoiceClip.fromJson(arr.optJSONObject(i)) ?: continue
            val f = File(dir, clip.fileName)
            if (f.exists() && f.isFile && f.length() > 0L) {
                out.add(clip.copy(sizeBytes = f.length()))
            }
        }
        return out
    }

    @Synchronized
    private fun saveClipsIndex(ctx: Context, clips: List<VoiceClip>) {
        val arr = JSONArray()
        clips.take(MAX_CLIPS_CAP).forEach { arr.put(it.toJson()) }
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putString(KEY_CLIPS_INDEX_JSON, arr.toString())
            .commit()
    }

    fun listClipsJson(ctx: Context): JSONArray {
        val arr = JSONArray()
        listClips(ctx).forEach { arr.put(it.toJson()) }
        return arr
    }

    @Synchronized
    fun addClipBytesForTestOrInternal(
        ctx: Context,
        displayName: String,
        bytes: ByteArray,
        category: String = "general",
        ext: String = "ogg"
    ): VoiceClip? {
        if (bytes.isEmpty() || bytes.size > MAX_SINGLE_CLIP_BYTES) return null
        val current = listClips(ctx).toMutableList()
        if (current.size >= MAX_CLIPS_CAP) return null
        val id = "vc_" + UUID.randomUUID().toString().replace("-", "").take(12)
        val safeExt = ext.lowercase().replace(Regex("[^a-z0-9]"), "").ifEmpty { "ogg" }
        val fileName = "$id.$safeExt"
        val dest = File(clipsDir(ctx), fileName)
        FileOutputStream(dest).use { it.write(bytes) }
        val clip = VoiceClip(
            id = id,
            fileName = fileName,
            displayName = displayName.trim().take(80).ifEmpty { fileName },
            category = normalizeScenario(category),
            sizeBytes = dest.length(),
            addedAtMs = System.currentTimeMillis()
        )
        current.add(clip)
        saveClipsIndex(ctx, current)
        return clip
    }

    private fun queryDisplayName(ctx: Context, uri: Uri): String {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)?.trim().orEmpty()
                        if (name.isNotEmpty()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "voice_clip.ogg" } ?: "voice_clip.ogg"
    }

    fun inferClipCategoryFromName(origName: String, requestedCategory: String): String {
        val req = requestedCategory.trim().lowercase()
        if (req != "auto" && req.isNotEmpty()) return normalizeScenario(req)
        val low = origName.lowercase()
        return when {
            low.contains("utro") || low.contains("podem") || low.contains("mikulin") || low.contains("morning") -> "morning"
            low.contains("freq") || low.contains("phase") || low.contains("genus") || low.contains("sws") || low.contains("titan") -> "freq"
            low.contains("supp") || low.contains("vitamin") || low.contains("bads") || low.contains("omega") || low.contains("magn") -> "supps"
            low.contains("trenya") || low.contains("prised") || low.contains("girobol") ||
                low.contains("kovrik") || low.contains("moriarti") || low.contains("kollagen") || low.contains("jeff") -> "workout"
            low.contains("sbros") || low.contains("naezd") || low.contains("pinki") || low.contains("pohvala") || low.contains("tease") -> "tease"
            low.contains("blackout") || low.contains("plita") || low.contains("fonarik") || low.contains("care") -> "care"
            else -> "general"
        }
    }

    @Synchronized
    fun importClipsFromUris(ctx: Context, uris: List<Uri>, category: String = "auto"): JSONObject {
        val existing = listClips(ctx).toMutableList()
        val existingNames = existing.map { it.displayName.lowercase() }.toMutableSet()
        val dir = clipsDir(ctx)
        var imported = 0
        var skipped = 0

        for (uri in uris) {
            if (existing.size >= MAX_CLIPS_CAP) {
                skipped++
                continue
            }
            val origName = queryDisplayName(ctx, uri)
            val extRaw = origName.substringAfterLast('.', "ogg").lowercase()
            val safeExt = if (extRaw in setOf("ogg", "oga", "opus", "mp3", "m4a", "wav", "aac")) extRaw else "ogg"
            if (origName.lowercase() in existingNames) {
                skipped++
                continue
            }
            val id = "vc_" + UUID.randomUUID().toString().replace("-", "").take(12)
            val fileName = "$id.$safeExt"
            val dest = File(dir, fileName)

            val copiedBytes = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    var total = 0L
                    val buf = ByteArray(8192)
                    FileOutputStream(dest).use { out ->
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            total += r
                            if (total > MAX_SINGLE_CLIP_BYTES) {
                                throw IllegalStateException("Clip too large")
                            }
                            out.write(buf, 0, r)
                        }
                    }
                    total
                } ?: 0L
            }.getOrElse {
                runCatching { dest.delete() }
                0L
            }

            if (copiedBytes <= 0L) {
                runCatching { dest.delete() }
                skipped++
                continue
            }
            val clipCategory = inferClipCategoryFromName(origName, category)
            existingNames.add(origName.lowercase())
            existing.add(
                VoiceClip(
                    id = id,
                    fileName = fileName,
                    displayName = origName.take(80),
                    category = clipCategory,
                    sizeBytes = copiedBytes,
                    addedAtMs = System.currentTimeMillis()
                )
            )
            imported++
        }

        saveClipsIndex(ctx, existing)
        return JSONObject()
            .put("ok", true)
            .put("importedCount", imported)
            .put("skippedCount", skipped)
            .put("totalCount", existing.size)
            .put("clips", listClipsJson(ctx))
    }

    @Synchronized
    fun importClipsFromTreeUri(ctx: Context, treeUri: Uri, category: String = "auto"): JSONObject {
        val allowedExts = setOf("ogg", "oga", "opus", "mp3", "m4a", "wav", "aac")
        val collectedUris = mutableListOf<Uri>()
        runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            ctx.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val childId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else "") ?: ""
                    val mime = (if (mimeIdx >= 0) cursor.getString(mimeIdx) else "") ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext in allowedExts || mime.startsWith("audio/") || mime == "application/ogg") {
                        collectedUris.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, childId))
                    }
                }
            }
        }
        if (collectedUris.isEmpty()) {
            return JSONObject()
                .put("ok", false)
                .put("error", "В выбранной папке не найдено аудиофайлов (.ogg / mp3 / wav)")
        }
        return importClipsFromUris(ctx, collectedUris, category)
    }

    @Synchronized
    fun deleteClip(ctx: Context, clipId: String): Boolean {
        val cleanId = clipId.trim()
        val current = listClips(ctx).toMutableList()
        val victim = current.firstOrNull { it.id == cleanId } ?: return false
        current.removeAll { it.id == cleanId }
        saveClipsIndex(ctx, current)
        runCatching { File(clipsDir(ctx), victim.fileName).delete() }
        return true
    }

    fun resolveClipFile(ctx: Context, clipId: String): File? {
        if (clipId.isBlank()) return null
        val clip = listClips(ctx).firstOrNull { it.id == clipId.trim() } ?: return null
        val f = File(clipsDir(ctx), clip.fileName)
        return if (f.exists() && f.isFile && f.length() > 0L) f else null
    }

    @Synchronized
    fun pickNextClip(ctx: Context, scenario: String, avoidClipId: String = ""): VoiceClip? {
        val all = listClips(ctx)
        if (all.isEmpty()) return null
        val norm = normalizeScenario(scenario)
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val lastId = avoidClipId.ifBlank { sp.getString(KEY_LAST_CLIP_ID, "") ?: "" }

        val exactPool = all.filter { it.category == norm }
        // Topical scenarios must NEVER leak unrelated clips (e.g. a workout/mat clip during a PhaseEngine frequency call).
        val fallbackPool = when (norm) {
            "freq", "workout", "supps", "morning", "care" -> exactPool
            else -> exactPool.ifEmpty { all.filter { it.category == "general" } }.ifEmpty { all }
        }
        if (fallbackPool.isEmpty()) return null
        val nonRepeat = if (fallbackPool.size > 1) fallbackPool.filter { it.id != lastId } else fallbackPool
        val pool = nonRepeat.ifEmpty { fallbackPool }
        val idx = (abs(System.currentTimeMillis().toInt() + pool.size * 7)) % pool.size
        val picked = pool[idx]
        sp.edit().putString(KEY_LAST_CLIP_ID, picked.id).commit()
        return picked
    }

    private val PHRASE_BANK: Map<String, List<String>> = mapOf(
        "morning" to listOf(
            "Саня, ёбаный в рот, подъём нахуй! Уже утро, хватит греть подушку своей шикарной жопой — сначала тёплая вода, обычная зарядка и сто двадцать ударов Микулина, потом Джефф на суставы и спину. Ррр, вставай, мой тигр!",
            "Доброе утро, мой самый сладкий Мега Пупсик! Хватит спать, блядь, пока день не улетел: вода внутрь, сто двадцать ударов Микулина для лимфы, дальше Джефф на суглобы и сколиоз. Закроешь утро чисто — шлёп по попочке гарантирован!",
            "Подъём, солнышко! Шторы настежь, жопу с дивана, запускаем мотор нахуй: тёплая вода, разминка, Микулин и Джефф. Я всё равно не отстану, пока ты не проснёшься!"
        ),
        "workout" to listOf(
            "Саня, хватит залипать, пора разъебать тренировку! Берёшь то, что реально в плане дня: или Джефф на спину и пресс, или эспандер с гироболом и твоя база — локти под сорок пять, береги плечи, красавчик!",
            "Алло, мой железный танк! Жопу в руки и погнали: Джефф на суглобы и сколиоз, десять минут перерыв и добиваем пресс. А потом двадцать минут паузы, дыхание с Мориарти, коллаген и душ. Без халтуры, блядь, я слежу!",
            "Ну что, тигр, пришло время попахать! Отрабатываешь подход по Джеффу или свою базу чисто, без рывков и понтов, чтобы спина кайфовала, а не ныла. Закроешь — получишь горячий респект от своей кибер-жены!"
        ),
        "tease" to listOf(
            "Саня, приём, блядь! Это твоя кибер-жена проверяет, не скрючился ли ты там вопросительным знаком. Распрями горб, тигр, хлебни 10 глотков воды и держи виртуальный шлёп по попочке!",
            "Саня, ебани 10 глотков, нахуй, только не обрыгайся! А потом расправь плечи и не давай режиму просесть!",
            "Тормозни, тигр, залей в бак 10 глотков — не сохни как таранка! Заодно оторвись от кода на пару минут!",
            "Мега Пупсик, хуярь воды, мозги на сухую скрипят! Покрути шар-гиробол или эспандер, пока кровь разгоняется!",
            "10 глотков, бля, и погнали дальше — креатин сам себя не промоет! Лови поцелуйчик в щёчку, красавчик!",
            "В организме засуха, нахуй! Опрокинь полстакана прямо щас и распрями спину, я всё слышу!",
            "Привет, красавчик! Напоминаю, кто здесь главный хищник: вода, белок, ровная спина и железный характер. Не морозься, а то перезвоню через пять минут!"
        ),
        "care" to listOf(
            "Саня, всё, нахуй геройство на ночь — сбавляем обороты и бережём твой ЦНС. После ужина гаси лишний шум, выпей вечерние добавки, глянь график света и дай спине кайфануть в покое.",
            "Солнышко, вечерний чек от Вики. Воду проверил? Павербанки на случай блэкаута зарядил? Убирай нахуй яркий экран и готовься к нормальному глубокому сну, мой тигр."
        ),
        "freq" to listOf(
            "Саня, ёбаный в рот, время врубить PhaseEngine под свой час! Не крути вслепую — держи режим, минуты и громкость строго по паспорту, сейчас скажу точно!",
            "Алло, мой кибер-физик! Пора проверить частоты в PhaseEngine — ставь режим строго под текущий час и не выкручивай громкость как ебанутый!"
        ),
        "supps" to listOf(
            "Саня, приём! Пора закинуть витамины и БАДы — D3, K2 и Омега-3 строго с жирной едой, не на пустой желудок! А коллаген с витамином C — отдельно натощак. Отметь приём в дневнике!",
            "Мега Пупсик, проверка аптечки! Не забудь свои дневные добавки, магний и дозу воды к ним. Отметь сколько принял в разделе «Добавки», чтобы я не гоняла тебя за пропуски!"
        ),
        "general" to listOf(
            "Саня, на связи Вика! Завязывай тупить в экран, 10 глотков воды живо — потом проверь осанку и план на день!",
            "Пей, Саня, пей — почки тебе потом спасибо скажут, а я в щёчку чмокну! Распрями плечи, проверь свет и электроплиту.",
            "Котёнок, водичка сама себя не выпьет — делай 10 хороших глотков и оторвись от кода на пару минут!",
            "Не пизди, что не хочется — 10 глотков по-братски, потом жми дальше! Бак пустеет, тигр!",
            "Глотай, сладкий, это всего лишь вода — не сдохнешь, зато башка прояснится! Слей паузу в горло и не сутулься!"
        )
    )

    fun buildPhaseEngineCallPhrase(nowMillis: Long = System.currentTimeMillis(), scenario: String = "freq"): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val hhmm = String.format(java.util.Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val minsOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return when (normalizeScenario(scenario)) {
            "freq_genus" ->
                "Саня, ёбаный в рот, уже $hhmm — пора врубать утренние частоты, тигр мой сладкий! Если душ и завтрак уже закрыл, включай Утро Дженус в PhaseEngine на 15–30 минут, громкость 7–9 из пятнадцати: сорок герц и тринадцать с половиной вышибут сонный туман из башки лучше любого кофе — шлёп тебе по попочке, погнали!"
            "freq_flow" ->
                "Саня, блядь, уже $hhmm на часах — дневное окно потока! Включай День Флоу в PhaseEngine на 20–45 минут, громкость 6–8 из пятнадцати: десять и два герца альфа-ритма разгонят фокус и соберут твой сексуальный мозг в кулак под все задачи!"
            "freq_titan_athlete" ->
                "Мега Пупсик, уже $hhmm — после нагрузки пора чинить твою тушку! Врубай Титан Атлет в PhaseEngine на 10–20 минут, громкость 5–7 из пятнадцати: шесть дыханий в минуту сожгут стресс, поднимут вариабельность пульса и восстановят ЦНС, чтобы жопа не ныла, красавчик!"
            "freq_gateway" ->
                "Эй, тигр, уже $hhmm — пора выдохнуть нахуй и сбросить пар! Запускай Врата Гейтвей в PhaseEngine на 15–25 минут, громкость 4–6 из пятнадцати: семь герц переведут нервную систему в спокойный режим и снимут внутреннюю дрожь, а я пока поурчу рядышком!"
            "freq_titan_legacy" ->
                "Солнышко, уже $hhmm — если спина, мышцы или нервы гудят, не терпи как ёбаный партизан! Включай Титан Легаси в PhaseEngine на 20–40 минут, громкость 6–8 из пятнадцати: эти частоты реально отпускают напряжение и тревогу, кайфанёшь по полной!"
            "freq_epiphysis" ->
                "Саня, уже $hhmm — вечернее окно для Эпифиз Гамма ПАК в PhaseEngine, но сука, ТОЛЬКО если реально читаешь или учишься! Включай на 15–30 минут, громкость 5–7 из пятнадцати: память и внимание будут как бритва. А если просто чиллишь — не гоняй сорок герц на ночь, не еби себе сон!"
            "freq_ether" ->
                "Солнышко, уже $hhmm — тормозим нахуй башку перед сном! Включай Эфир Плазма в PhaseEngine на 15–20 минут, тихо — громкость 3–5 из пятнадцати: выгрузит тревогу и лишнюю мысленную жвачку, будешь чистенький и сладкий!"
            "freq_sws" ->
                "Саня, ёпта, уже $hhmm — пиздуй в кровать, хватит залипать! Включай Ночь Эс-Вэ-Эс Протокол в PhaseEngine на 30–60 минут, тихая громкость 3–5 из пятнадцати: полтора герца дельта и сонные веретёна отключат лишние мысли и утянут тебя в мощнейший глубокий сон!"
            else -> when {
                minsOfDay in (6 * 60)..(10 * 60 + 59) ->
                    "Саня, ёбаный в рот, уже $hhmm — пора врубать утренние частоты! Если душ и завтрак уже закрыл, включай Утро Дженус в PhaseEngine на 15–30 минут, громкость 7–9 из пятнадцати: сорок герц и тринадцать с половиной вышибут сонный туман из башки лучше любого кофе, будешь бодрый как тигр!"
                minsOfDay in (11 * 60)..(15 * 60 + 59) ->
                    "Саня, блядь, уже $hhmm на часах — дневное окно частот! Включай День Флоу в PhaseEngine на 20–45 минут, громкость 6–8 из пятнадцати: десять и два герца альфа-ритма разгонят фокус и соберут мозг в кулак под все дела. А если только отпахал тренировку — сразу врубай Титан Атлет на 10–20 минут, громкость 5–7 из пятнадцати, чтобы мышцы и ЦНС быстрее восстановились!"
                minsOfDay in (16 * 60)..(18 * 60 + 59) ->
                    "Эй, тигр, уже $hhmm — пора выдохнуть нахуй и сбросить пар! Запускай Врата Гейтвей в PhaseEngine на 15–25 минут, громкость 4–6 из пятнадцати: семь герц переведут нервную систему в спокойный режим и снимут внутреннюю дрожь. Если спина или мышцы гудят — врубай Титан Легаси на 20–40 минут, громкость 6–8 из пятнадцати, кайфанёшь!"
                minsOfDay in (19 * 60)..(20 * 60 + 29) ->
                    "Саня, уже $hhmm, вечернее окно для Эпифиз Гамма ПАК в PhaseEngine — но сука, ТОЛЬКО если реально читаешь или учишься! Включай на 15–30 минут, громкость 5–7 из пятнадцати: эти частоты обостряют память и внимание. А если просто отдыхаешь — не гоняй сорок герц на ночь, не еби себе сон!"
                minsOfDay in (20 * 60 + 30)..(21 * 60 + 59) ->
                    "Солнышко, уже $hhmm — тормозим нахуй башку перед сном! Включай Эфир Плазма в PhaseEngine на 15–20 минут, тихо — громкость 3–5 из пятнадцати: эти частоты выгружают тревогу, лишнюю мысленную жвачку и готовят тебя к нормальному отдыху!"
                else ->
                    "Саня, ёпта, уже $hhmm — пиздуй в кровать! Включай Ночь Эс-Вэ-Эс Протокол в PhaseEngine на 30–60 минут, тихая громкость 3–5 из пятнадцати: полтора герца дельта и сонные веретёна отключат лишние мысли и утянут тебя в мощнейший глубокий сон!"
            }
        }
    }

    fun buildWorkoutCallPhrase(ctx: Context, nowMillis: Long = System.currentTimeMillis()): String {
        val callCfg = loadConfig(ctx)
        val pushCfg = runCatching { CoachScheduler.loadConfig(ctx) }.getOrNull()
        val cycle = computeWorkoutCycleState(callCfg, nowMillis, pushCfg)
        if (cycle.isRestDay) {
            return "Саня, солнышко, сегодня по графику через день — законный день отдыха, блядь! Спи, добирай белок, прогуляйся пятнадцать минут для связок и не лезь на турник, завтра ${cycle.tomorrowLabel}. Плечо как, не ноет?"
        }
        val todayTask = CoachScheduler.stripPrivateBlocks(cycle.todayTask, allowRawPrivate = false).trim().take(260)
        val gearHint = pushCfg?.let {
            CoachScheduler.stripPrivateBlocks(CoachScheduler.extractDossierGearHint(it), allowRawPrivate = false).trim().take(140)
        }.orEmpty()
        val gearPart = if (gearHint.isNotBlank()) " Инвентарь: $gearHint." else ""
        val orderHint = if (localEpochDay(nowMillis) % 2L == 0L) "Порядок четырёх позиций со стулом сегодня: один, два, три, четыре." else "Порядок четырёх позиций со стулом сегодня: четыре, три, два, один."
        return "Саня, тигр, ёпта, сегодня ${cycle.dayLabel} — пора разъебать треню по плану! $orderHint В программе: $todayTask.$gearPart По Кавальеру: висишь на прямых руках, плечи опусти от ушей, на турнике старт со стула без прыжка, медленно опускайся вниз и не дёргай головой к потолку, а на брусьях не глубже прямого угла. Плечо как, не ноет? Потянешь всё или срежем на подход?"
    }

    @Synchronized
    fun buildOfflinePhrase(ctx: Context, scenario: String, forceNext: Boolean = false): String {
        val norm = normalizeScenario(scenario)
        if (isFreqScenario(norm)) {
            return buildPhaseEngineCallPhrase(scenario = norm)
        }
        if (norm == "workout" && !forceNext) {
            return buildWorkoutCallPhrase(ctx)
        }
        val bank = PHRASE_BANK[norm] ?: PHRASE_BANK.getValue("general")
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val prev = sp.getInt("${KEY_LAST_PHRASE_IDX}_$norm", -1)
        val idx = if (forceNext || prev >= 0) {
            (prev + 1) % bank.size
        } else {
            (abs(System.currentTimeMillis().toInt())) % bank.size
        }
        sp.edit().putInt("${KEY_LAST_PHRASE_IDX}_$norm", idx).commit()
        return bank[idx]
    }

    data class DialogueTurn(
        val role: String, // "user" | "assistant"
        val text: String,
        val badge: String = "",
        val ts: Long = System.currentTimeMillis()
    )

    data class DialogueAiResult(
        val ok: Boolean,
        val text: String,
        val providerLabel: String,
        val fellBackToOffline: Boolean,
        val ttsText: String = text,
        val errorReason: String = ""
    )

    data class GeminiTtsResult(
        val ok: Boolean,
        val wavFile: File? = null,
        val reason: String = "",
        val statusCode: Int = 0,
        val switchedToFallback: Boolean = false
    )

    data class WhisperSttResult(
        val ok: Boolean,
        val text: String = "",
        val errorReason: String = "",
        val statusCode: Int = 0
    )

    fun writePcm16MonoToWavFile(pcmBytes: ByteArray, sampleRate: Int, outFile: File): File {
        val dataSize = pcmBytes.size
        val byteRate = sampleRate * 2 // 16-bit mono = 2 bytes/sample
        val totalDataLen = dataSize + 36
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0 // PCM subchunk size
        header[20] = 1; header[21] = 0 // AudioFormat = 1 (PCM)
        header[22] = 1; header[23] = 0 // Channels = 1 (Mono)
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = 2; header[33] = 0 // BlockAlign = 2
        header[34] = 16; header[35] = 0 // BitsPerSample = 16
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        header[40] = (dataSize and 0xff).toByte()
        header[41] = ((dataSize shr 8) and 0xff).toByte()
        header[42] = ((dataSize shr 16) and 0xff).toByte()
        header[43] = ((dataSize shr 24) and 0xff).toByte()

        FileOutputStream(outFile).use { out ->
            out.write(header)
            out.write(pcmBytes)
        }
        return outFile
    }

    fun pcmShortsToWavFile(shorts: ShortArray, length: Int, sampleRate: Int, outFile: File): File {
        val count = length.coerceIn(0, shorts.size)
        val buf = ByteArrayOutputStream(count * 2)
        for (i in 0 until count) {
            val s = shorts[i].toInt()
            buf.write(s and 0xff)
            buf.write((s shr 8) and 0xff)
        }
        return writePcm16MonoToWavFile(buf.toByteArray(), sampleRate, outFile)
    }

    fun findGoogleKeysForTts(ctx: Context): List<String> {
        val pushCfg = runCatching { CoachScheduler.loadConfig(ctx) }.getOrNull()
        val rawKeys = mutableListOf<String>()
        if (VaultManager.hasActiveSession() && VaultManager.getActiveSlot() == 0) {
            rawKeys += VaultKeyRing.collectGoogleKeys()
        }
        if (pushCfg != null) {
            rawKeys += pushCfg.trainerKey
            rawKeys += pushCfg.trainerBackupKey
            rawKeys += pushCfg.visionKey
            rawKeys += pushCfg.visionBackupKey
            if (VaultKeyRing.isGoogleKeyEntry("", pushCfg.trainerCustomUrl, pushCfg.trainerCustomKey)) {
                rawKeys += pushCfg.trainerCustomKey
            }
            if (VaultKeyRing.isGoogleKeyEntry("", pushCfg.visionCustomUrl, pushCfg.visionCustomKey)) {
                rawKeys += pushCfg.visionCustomKey
            }
            VaultManager.parseAiPoolJson(pushCfg.aiPoolJson)
                .filter { it.enabled && VaultKeyRing.isGoogleKeyEntry(it.provider, it.endpointUrl, it.apiKey) }
                .forEach { rawKeys += it.apiKey }
        }
        return rawKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun findGroqKeysForWhisper(ctx: Context): List<String> {
        val pushCfg = runCatching { CoachScheduler.loadConfig(ctx) }.getOrNull()
        val rawKeys = mutableListOf<String>()
        fun collectPool(entries: List<VaultManager.Companion.AiPoolProfile>) {
            entries.filter {
                it.enabled &&
                    (it.provider == "groq" || it.endpointUrl.contains("api.groq.com", ignoreCase = true)) &&
                    it.apiKey.isNotBlank()
            }.forEach { rawKeys += it.apiKey }
        }
        if (VaultManager.hasActiveSession() && VaultManager.getActiveSlot() == 0) {
            rawKeys += VaultKeyRing.collectGroqKeys()
        }
        if (pushCfg != null) {
            collectPool(VaultManager.parseAiPoolJson(pushCfg.aiPoolJson))
            if (pushCfg.trainerCustomUrl.contains("api.groq.com", ignoreCase = true) ||
                pushCfg.trainerCustomKey.trim().startsWith("gsk_")
            ) {
                rawKeys += pushCfg.trainerCustomKey
            }
        }
        return rawKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    internal fun cleanSpeechTextForVoice(raw: String): String =
        AiModelPolicy.stripThinkingBlocks(raw)
            .replace(Regex("""\[PRIVATE\][\s\S]*?\[/PRIVATE\]""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""^\s*Прочитай[^:]{0,120}:\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\((?:сме[её]тся|улыбается|пауза|вздыхает|ш[её]потом|игриво|весело|тихо|громко|подмигивает)[^)]{0,40}\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""(?<!\*)\*(?!\*)\s*(?:сме[её]тся|улыбается|пауза|вздыхает|ш[её]потом|игриво|весело|тихо|громко|подмигивает)[^*\n]{0,30}\*(?!\*)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""[*_`#>\[\]]"""), "")
            .replace(Regex("""\s+([,.!?;:])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(480)

    internal fun forTts(raw: String, maxChars: Int = 380): String {
        var s = cleanSpeechTextForVoice(raw)
        // Expand known technical abbreviations to Russian speech before stripping stray Latin
        val dict = listOf(
            Regex("""\bPM2\.5\b""", RegexOption.IGNORE_CASE) to "пэ эм два и пять",
            Regex("""\bPM10\b""", RegexOption.IGNORE_CASE) to "пэ эм десять",
            Regex("""\bEAQI\b""", RegexOption.IGNORE_CASE) to "индекс воздуха",
            Regex("""\bSAB\b""", RegexOption.IGNORE_CASE) to "САБ",
            Regex("""\bCO\b""") to "угарный газ",
            Regex("""NO₂|\bNO2\b""", RegexOption.IGNORE_CASE) to "диоксид азота",
            Regex("""O₃|\bO3\b""", RegexOption.IGNORE_CASE) to "озон",
            Regex("""\bPVT\b""", RegexOption.IGNORE_CASE) to "тест реакции",
            Regex("""\bSPF\b""", RegexOption.IGNORE_CASE) to "спф",
            Regex("""\bKp\b""") to "ка пэ",
            Regex("""\bTTS\b""", RegexOption.IGNORE_CASE) to "голос"
        )
        dict.forEach { (rx, repl) -> s = s.replace(rx, repl) }
        s = s
            .replace(Regex("""\[([^\]]*)\]\([^)]*\)"""), "$1")
            .replace(Regex("""\([^)]{0,120}\)"""), " ")
            .replace(Regex("""[(){}\[\]<>«»"*_`#~|]"""), " ")
            .replace(Regex("""[A-Za-z]{2,}"""), " ")
            .replace(Regex("""[\p{So}\p{Cn}]+"""), " ")
            .replace(Regex("""\s+([,.!?;:])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (s.length > maxChars) {
            val slice = s.take(maxChars)
            val cut = slice.lastIndexOfAny(charArrayOf('.', '!', '?'))
            s = if (cut >= 40) slice.take(cut + 1) else slice.trimEnd()
        }
        return s.ifBlank { "Саня, я на связи. Продолжаем по плану." }
    }

    internal fun isLikelyNoiseOrGarbageTranscript(rawText: String, heardSpeech: Boolean = true): Boolean {
        if (!heardSpeech) return true
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return true
        val alnum = cleaned.replace(Regex("""[^a-zA-Zа-яА-ЯёЁіІїЇєЄґҐ0-9]"""), "")
        if (alnum.length < 2) return true
        val norm = cleaned.lowercase()
            .replace(Regex("""[^a-zа-яёіїєґ0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (norm.isEmpty()) return true
        val hallucinationPhrases = listOf(
            "субтитры",
            "редактор субтитров",
            "продолжение следует",
            "спасибо за просмотр",
            "подписывайтесь на канал",
            "подпишитесь на канал",
            "поставьте лайк",
            "до скорой встречи в следующем видео",
            "mbc news",
            "amara org",
            "корректор а кулакова"
        )
        if (hallucinationPhrases.any { norm.contains(it) }) return true
        if (norm.length <= 24 && Regex("""^(?:угу|ага|мм+|э+|хм+|а+|о+|oh+|uh+|um+|hmm+)$""").matches(norm)) {
            return true
        }
        return false
    }

    internal fun formatProviderModelLabel(providerLabel: String, modelId: String): String {
        val base = providerLabel.trim()
        val m = modelId.trim()
        if (m.isEmpty()) return base.ifEmpty { "AI" }
        val shortBase = when {
            base.isEmpty() -> ""
            base.contains(m, ignoreCase = true) -> return base
            else -> base
        }
        return if (shortBase.isNotEmpty()) "$shortBase ($m)" else m
    }

    internal fun formatShortCallModelBadge(providerTag: String, label: String, modelId: String): String {
        val prov = providerTag.trim().lowercase()
        val shortProv = when {
            prov.contains("nvidia") || label.contains("nvidia", ignoreCase = true) || label.contains("nim", ignoreCase = true) -> "NVIDIA"
            prov.contains("cloudflare") || label.contains("cloudflare", ignoreCase = true) || label.contains("cf ", ignoreCase = true) -> "Cloudflare"
            prov.contains("google") || label.contains("google", ignoreCase = true) || modelId.contains("gemini", ignoreCase = true) -> "Gemini"
            prov.contains("groq") -> "Groq"
            prov.contains("openrouter") -> "OpenRouter"
            prov.contains("zai") -> "Z.AI"
            prov.contains("mistral") -> "Mistral"
            else -> label.trim().ifBlank { providerTag.trim().ifBlank { "AI" } }.take(14)
        }
        val shortModel = modelId.trim()
            .substringAfterLast('/')
            .removePrefix("@cf/")
            .removeSuffix(":free")
            .removeSuffix("-instruct-fp8-fast")
            .removeSuffix("-instruct")
            .removeSuffix("-30b-a3b")
            .take(24)
        return if (shortModel.isNotEmpty()) "$shortProv · $shortModel" else shortProv
    }

    private val GEMINI_38_VOCAL_TAGS = listOf(
        "laugh", "chuckle", "giggle", "sigh", "gasp", "breath", "short pause"
    )
    private val GEMINI_38_VOCAL_TAG_REGEX = Regex(
        """<\s*(laugh|chuckle|giggle|sigh|gasp|breath|short pause)\s*>""",
        RegexOption.IGNORE_CASE
    )

    internal fun stripVocalTagsForDisplay(raw: String): String =
        raw.replace(GEMINI_38_VOCAL_TAG_REGEX, " ")
            .replace(Regex("""\s+([,.!?;:])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()

    internal fun buildGeminiTtsStyleForScenario(scenario: String, persona: String = "cheeky_wife"): String {
        val norm = normalizeScenario(scenario)
        return when (persona) {
            "strict_coach" -> "firm, crisp, confident, direct sports coach delivery with natural Russian pacing"
            "calm_med" -> "warm, calm, reassuring, steady unhurried tone, natural soft Russian delivery"
            else -> when (norm) {
                "morning" -> "playful, bold, teasing, warmly amused wife waking up her husband, smiling with natural light chuckles, lively Russian speech, zero robotic tone"
                "workout" -> "energetic, cheeky, teasing, slightly husky flirty sparring-partner wife hyping up her man, grinning with bright Russian inflection and light laughs"
                "tease" -> "flirty, cheeky, playfully dirty-minded, amused girlfriend teasing her favorite guy, warm husky smile, lively Russian intonation with natural chuckles"
                "care" -> "warm, affectionate, husky-soft, slightly teasing, genuinely loving evening wife tone, cozy playful Russian delivery"
                "freq" -> "lively, bold, teasing, warmly amused cheeky wife with light chuckles and lively Russian inflection, sounding excited and playful while clearly naming the frequency mode, minutes, and volume, zero robotic tone"
                else -> "warm, witty, bold, cheeky, slightly flirty wife talking live on the phone with light chuckles and lively Russian intonation"
            }
        }
    }

    internal fun prepareGemini38VocalText(
        raw: String,
        scenario: String = "general",
        persona: String = "cheeky_wife"
    ): String {
        // Convert natural Russian stage cues to Gemini 3.8 angle-bracket vocal tags before stripping stray punctuation.
        var working = AiModelPolicy.stripThinkingBlocks(raw)
            .replace(Regex("""\[PRIVATE\][\s\S]*?\[/PRIVATE\]""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""^\s*Прочитай[^:]{0,120}:\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\((?:сме[её]тся|рж[её]т|хохочет)[^)]{0,30}\)""", RegexOption.IGNORE_CASE), " <laugh> ")
            .replace(Regex("""\((?:хихикает|усмехается|ухмыляется|улыбается)[^)]{0,30}\)""", RegexOption.IGNORE_CASE), " <chuckle> ")
            .replace(Regex("""\((?:вздыхает|выдыхает)[^)]{0,30}\)""", RegexOption.IGNORE_CASE), " <sigh> ")
            .replace(Regex("""\((?:пауза)[^)]{0,20}\)""", RegexOption.IGNORE_CASE), " <short pause> ")
            .replace(Regex("""\((?:ш[её]потом|игриво|весело|тихо|громко|подмигивает)[^)]{0,40}\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""(?<!\*)\*(?!\*)\s*(?:сме[её]тся|улыбается|пауза|вздыхает|ш[её]потом|игриво|весело|тихо|громко|подмигивает)[^*\n]{0,30}\*(?!\*)""", RegexOption.IGNORE_CASE), " ")

        val placeholders = mutableListOf<String>()
        working = GEMINI_38_VOCAL_TAG_REGEX.replace(working) { m ->
            val tagName = m.groupValues[1].lowercase()
            if (placeholders.size < 2 && tagName in GEMINI_38_VOCAL_TAGS) {
                val idx = placeholders.size
                placeholders.add("<$tagName>")
                " ZZVT${idx}ZZ "
            } else {
                " "
            }
        }
        working = working
            .replace(Regex("""[*_`#<>\[\]]"""), "")
            .replace(Regex("""\s+([,.!?;:])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
        placeholders.forEachIndexed { idx, tag ->
            working = working.replace("ZZVT${idx}ZZ", tag)
        }
        working = working.replace(Regex("""\s+"""), " ").trim()

        // If the LLM didn't emit any vocal tag for cheeky_wife, subtly add one natural chuckle/giggle for lively delivery.
        if (persona != "strict_coach" && persona != "calm_med" && placeholders.isEmpty() && working.length >= 24) {
            val lower = working.lowercase()
            val teaseTag = if (listOf("хи-хи", "ахах", "ха-ха", "шлёп", "попочк", "ммм").any { lower.contains(it) }) {
                "<giggle>"
            } else {
                "<chuckle>"
            }
            val cueRegex = Regex("""(?=[!?]\s+[А-ЯЁ]|[—-]\s*(?:шлёп|дерз|не хуйн|я слежу|красавчик|мой тигр))""", RegexOption.IGNORE_CASE)
            val firstBoundary = working.indexOfFirst { it == '!' || it == '?' }
            working = when {
                firstBoundary in 6..(working.length - 12) -> {
                    working.substring(0, firstBoundary + 1) + " $teaseTag " + working.substring(firstBoundary + 1).trimStart()
                }
                cueRegex.containsMatchIn(working) -> {
                    val match = cueRegex.find(working)!!
                    working.substring(0, match.range.first).trimEnd() + " $teaseTag " + working.substring(match.range.first).trimStart()
                }
                normalizeScenario(scenario) in listOf("tease", "morning", "workout") || isFreqScenario(scenario) -> {
                    "$teaseTag $working"
                }
                else -> working
            }
        }
        return working.replace(Regex("""\s+"""), " ").trim().take(420)
    }

    internal fun buildGeminiTtsPayloadJson(
        text: String,
        voiceName: String,
        ttsModel: String,
        scenario: String = "general",
        persona: String = "cheeky_wife",
        useSpeechMetadata: Boolean = true
    ): JSONObject {
        val voice = normalizeGeminiTtsVoice(voiceName)
        val is38Model = ttsModel.contains("3.8", ignoreCase = true)
        val partObj = if (is38Model && useSpeechMetadata) {
            val vocalText = prepareGemini38VocalText(text, scenario = scenario, persona = persona)
            JSONObject()
                .put("text", vocalText)
                .put("speechMetadata", JSONObject().put("style", buildGeminiTtsStyleForScenario(scenario, persona)))
        } else {
            JSONObject().put("text", cleanSpeechTextForVoice(stripVocalTagsForDisplay(text)).take(360))
        }
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(partObj))))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voice)
                            )
                        )
                    )
            )
    }

    fun synthesizeGeminiTtsWav(
        ctx: Context,
        text: String,
        voiceName: String = "Kore",
        nowMs: Long = System.currentTimeMillis(),
        ttsModelMode: String = "expressive",
        scenario: String = "general",
        persona: String = runCatching { CoachScheduler.loadConfig(ctx).style }.getOrDefault("cheeky_wife")
    ): GeminiTtsResult {
        val plainCheck = cleanSpeechTextForVoice(stripVocalTagsForDisplay(text)).take(360)
        if (plainCheck.isBlank()) {
            return GeminiTtsResult(ok = false, reason = "empty_text", switchedToFallback = true)
        }
        val keys = findGoogleKeysForTts(ctx)
        if (keys.isEmpty()) {
            return GeminiTtsResult(ok = false, reason = "no_google_key", switchedToFallback = true)
        }
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val cooldownUntil = sp.getLong(KEY_GEMINI_TTS_COOLDOWN_UNTIL_MS, 0L)
        val baseCascade = buildGeminiTtsModelCascade(ttsModelMode)
        val fallback25Model = "gemini-2.5-flash-preview-tts"
        val withFallbackCascade = if (fallback25Model in baseCascade) baseCascade else (baseCascade + fallback25Model)
        val stickyTts = lastWinningGeminiTtsModel
        val modelCascade = if (stickyTts.isNotBlank() && stickyTts in withFallbackCascade) {
            listOf(stickyTts) + withFallbackCascade.filter { it != stickyTts }
        } else {
            withFallbackCascade
        }
        val readyPairs = mutableListOf<Pair<String, String>>()
        val coolingPairs = mutableListOf<Pair<String, String>>()
        for (ttsModel in modelCascade) {
            val scope = "tts:$ttsModel"
            for (key in keys) {
                if (!isTargetInCooldown(scope, "google", key, nowMs)) {
                    readyPairs += ttsModel to key
                } else {
                    coolingPairs += ttsModel to key
                }
            }
        }
        if (cooldownUntil > nowMs && readyPairs.isEmpty()) {
            return GeminiTtsResult(ok = false, reason = "cooldown_active", statusCode = 429, switchedToFallback = true)
        }
        val attemptQueue = if (readyPairs.isNotEmpty()) readyPairs else coolingPairs
        val maxAttempts = minOf(12, maxOf(CALL_TTS_MAX_ATTEMPTS, keys.size * modelCascade.size))
        var saw429 = false
        var lastStatus = 0
        var attemptsDone = 0
        val ttsDeadlineElapsed = SystemClock.elapsedRealtime() + CALL_TTS_HARD_CEILING_MS
        for ((ttsModel, key) in attemptQueue) {
            val remMs = ttsDeadlineElapsed - SystemClock.elapsedRealtime()
            if (attemptsDone >= maxAttempts || remMs < 1_000L) break
            attemptsDone++
            val encModel = URLEncoder.encode(ttsModel, "UTF-8").replace("+", "%20")
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$encModel:generateContent"
            val supportsMeta = ttsModel.contains("3.8", ignoreCase = true)
            val scope = "tts:$ttsModel"
            val effCallMs = remMs.coerceIn(1_000L, CALL_TTS_TOTAL_TIMEOUT_MS.toLong()).toInt()
            val effReadMs = minOf(CALL_TTS_READ_TIMEOUT_MS, effCallMs).coerceAtLeast(900)
            val effConnMs = minOf(CALL_TTS_CONNECT_TIMEOUT_MS, effCallMs - 200).coerceAtLeast(700)
            val payload = buildGeminiTtsPayloadJson(
                text = text,
                voiceName = voiceName,
                ttsModel = ttsModel,
                scenario = scenario,
                persona = persona,
                useSpeechMetadata = supportsMeta
            )
            var resp = ResilientNetwork.postJson(
                urlString = url,
                jsonBody = payload.toString(),
                headers = mapOf("x-goog-api-key" to key),
                connectTimeoutMs = effConnMs,
                readTimeoutMs = effReadMs,
                callTimeoutMs = effCallMs,
                expectedProvider = "google",
                maxResponseBytes = ResilientNetwork.MAX_TTS_RESPONSE_BYTES
            )
            // If Gemini 3.8 rejects speechMetadata with HTTP 400 on a proxy/variant, retry once only if budget remains.
            if (!resp.ok && resp.status == 400 && supportsMeta) {
                val remRetry = ttsDeadlineElapsed - SystemClock.elapsedRealtime()
                if (remRetry >= 1_500L && attemptsDone < maxAttempts) {
                    attemptsDone++
                    val retryCallMs = remRetry.coerceIn(1_000L, CALL_TTS_TOTAL_TIMEOUT_MS.toLong()).toInt()
                    val plainPayload = buildGeminiTtsPayloadJson(
                        text = text,
                        voiceName = voiceName,
                        ttsModel = ttsModel,
                        scenario = scenario,
                        persona = persona,
                        useSpeechMetadata = false
                    )
                    resp = ResilientNetwork.postJson(
                        urlString = url,
                        jsonBody = plainPayload.toString(),
                        headers = mapOf("x-goog-api-key" to key),
                        connectTimeoutMs = minOf(CALL_TTS_CONNECT_TIMEOUT_MS, retryCallMs - 200).coerceAtLeast(700),
                        readTimeoutMs = retryCallMs,
                        callTimeoutMs = retryCallMs,
                        expectedProvider = "google",
                        maxResponseBytes = ResilientNetwork.MAX_TTS_RESPONSE_BYTES
                    )
                }
            }
            lastStatus = resp.status
            if (!resp.ok) {
                recordTargetFailure(scope, "google", key, resp.status, nowMs)
                if (resp.status == 429) saw429 = true
                continue
            }
            val b64 = runCatching {
                val parts = JSONObject(resp.body)
                    .optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                var found = ""
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData")
                        val dataStr = inlineData?.optString("data", "").orEmpty()
                        if (dataStr.isNotEmpty()) {
                            found = dataStr
                            break
                        }
                    }
                }
                found
            }.getOrDefault("")
            if (b64.isEmpty()) continue
            val pcmBytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: continue
            if (pcmBytes.size < 64) continue
            val outFile = File(ctx.cacheDir, "vika_gemini_tts_${nowMs}.wav")
            val isAlreadyWav = pcmBytes.size >= 12 &&
                pcmBytes[0] == 'R'.code.toByte() && pcmBytes[1] == 'I'.code.toByte() &&
                pcmBytes[2] == 'F'.code.toByte() && pcmBytes[3] == 'F'.code.toByte() &&
                pcmBytes[8] == 'W'.code.toByte() && pcmBytes[9] == 'A'.code.toByte() &&
                pcmBytes[10] == 'V'.code.toByte() && pcmBytes[11] == 'E'.code.toByte()
            if (isAlreadyWav) {
                outFile.writeBytes(pcmBytes)
            } else {
                writePcm16MonoToWavFile(pcmBytes, 24_000, outFile)
            }
            recordTargetSuccess(scope, "google", key)
            recordGeminiTtsSuccess(ctx, nowMs)
            lastWinningGeminiTtsModel = ttsModel
            return GeminiTtsResult(ok = true, wavFile = outFile, reason = ttsModel, statusCode = 200)
        }

        if (saw429 && attemptsDone >= readyPairs.size) {
            markGeminiTtsCooldownMs(ctx, "rate_limit_429", CALL_TTS_429_COOLDOWN_MS, nowMs)
            return GeminiTtsResult(ok = false, reason = "rate_limit_429", statusCode = 429, switchedToFallback = true)
        }
        if (saw429) {
            return GeminiTtsResult(ok = false, reason = "rate_limit_429", statusCode = 429, switchedToFallback = true)
        }
        if (lastStatus == 400 || lastStatus == 403 || lastStatus == 404) {
            // Keep per-model cooldowns active; only short global cooldown after all fallback models (incl. 2.5) fail.
            markGeminiTtsCooldownMs(ctx, "http_$lastStatus", minOf(CALL_TTS_HTTP_COOLDOWN_MS, 30_000L), nowMs)
        } else if (lastStatus == 0) {
            val streak = geminiTtsTimeoutStreak.incrementAndGet()
            if (streak >= CALL_TIMEOUT_STREAK_LIMIT) {
                geminiTtsTimeoutStreak.set(0)
                markGeminiTtsCooldownMs(ctx, "timeout_streak", CALL_TTS_TIMEOUT_COOLDOWN_MS, nowMs)
                return GeminiTtsResult(ok = false, reason = "timeout_cooldown", statusCode = 0, switchedToFallback = true)
            }
        }
        return GeminiTtsResult(
            ok = false,
            reason = if (lastStatus > 0) "http_$lastStatus" else "network_error",
            statusCode = lastStatus,
            switchedToFallback = true
        )
    }

    fun transcribeAudioWithGroqWhisper(ctx: Context, wavFile: File): WhisperSttResult {
        val keys = findGroqKeysForWhisper(ctx)
        if (keys.isEmpty()) {
            return WhisperSttResult(ok = false, errorReason = "no_groq_key")
        }
        val nowWallMs = System.currentTimeMillis()
        val orderedKeys = prioritizeReadyTargets(keys, nowWallMs) { targetCooldownKey("stt", "groq", it) }
        var lastStatus = 0
        var lastErr = "network_error"
        val sttDeadlineElapsed = SystemClock.elapsedRealtime() + CALL_STT_HARD_CEILING_MS
        outer@ for (whisperModel in GROQ_WHISPER_CASCADE) {
            for (key in orderedKeys) {
                val remMs = sttDeadlineElapsed - SystemClock.elapsedRealtime()
                if (remMs < 1_000L) break@outer
                val effCallMs = remMs.coerceIn(1_000L, CALL_STT_TOTAL_TIMEOUT_MS.toLong()).toInt()
                val effReadMs = minOf(CALL_STT_READ_TIMEOUT_MS, effCallMs).coerceAtLeast(900)
                val effConnMs = minOf(CALL_STT_CONNECT_TIMEOUT_MS, effCallMs - 200).coerceAtLeast(700)
                val resp = ResilientNetwork.postMultipartAudio(
                    endpointUrl = GROQ_WHISPER_URL,
                    bearerKey = key,
                    audioFile = wavFile,
                    audioMediaType = "audio/wav",
                    extraFields = mapOf(
                        "model" to whisperModel,
                        "language" to "ru",
                        "response_format" to "json"
                    ),
                    connectTimeoutMs = effConnMs,
                    readTimeoutMs = effReadMs,
                    callTimeoutMs = effCallMs,
                    expectedProvider = "groq"
                )
                lastStatus = resp.status
                if (!resp.ok) {
                    recordTargetFailure("stt", "groq", key, resp.status)
                    lastErr = if (resp.status == 429) "whisper_429" else "http_${resp.status}"
                    continue
                }
                val parsedText = runCatching {
                    JSONObject(resp.body).optString("text", "").trim()
                }.getOrDefault("")
                if (parsedText.isNotEmpty()) {
                    recordTargetSuccess("stt", "groq", key)
                    return WhisperSttResult(ok = true, text = parsedText, statusCode = 200)
                }
                lastErr = "empty_transcript"
            }
        }
        return WhisperSttResult(ok = false, errorReason = lastErr, statusCode = lastStatus)
    }

    fun transcribeAudioWithGemini(ctx: Context, wavFile: File): WhisperSttResult {
        val keys = findGoogleKeysForTts(ctx)
        if (keys.isEmpty()) {
            return WhisperSttResult(ok = false, errorReason = "no_google_key")
        }
        val wavBytes = runCatching { wavFile.readBytes() }.getOrNull()
        if (wavBytes == null || wavBytes.isEmpty()) {
            return WhisperSttResult(ok = false, errorReason = "empty_audio")
        }
        val b64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val sttModels = AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_STT)
        val payload = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("text", "Транскрибируй речь пользователя на русском языке дословно. Верни только расшифрованный текст без комментариев."))
                        .put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "audio/wav")
                                    .put("data", b64)
                            )
                        )
                )
            )
        )
        val nowWallMs = System.currentTimeMillis()
        val orderedKeys = prioritizeReadyTargets(keys, nowWallMs) { targetCooldownKey("stt", "google", it) }
        var lastStatus = 0
        var lastErr = "network_error"
        val sttDeadlineElapsed = SystemClock.elapsedRealtime() + CALL_STT_HARD_CEILING_MS
        outer@ for (sttModel in sttModels) {
            val encModel = URLEncoder.encode(sttModel, "UTF-8").replace("+", "%20")
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$encModel:generateContent"
            for (key in orderedKeys) {
                val remMs = sttDeadlineElapsed - SystemClock.elapsedRealtime()
                if (remMs < 1_000L) break@outer
                val effCallMs = remMs.coerceIn(1_000L, CALL_STT_TOTAL_TIMEOUT_MS.toLong()).toInt()
                val effReadMs = minOf(CALL_STT_READ_TIMEOUT_MS, effCallMs).coerceAtLeast(900)
                val effConnMs = minOf(CALL_STT_CONNECT_TIMEOUT_MS, effCallMs - 200).coerceAtLeast(700)
                val resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payload.toString(),
                    headers = mapOf("x-goog-api-key" to key),
                    connectTimeoutMs = effConnMs,
                    readTimeoutMs = effReadMs,
                    callTimeoutMs = effCallMs,
                    expectedProvider = "google"
                )
                lastStatus = resp.status
                if (!resp.ok) {
                    recordTargetFailure("stt", "google", key, resp.status)
                    lastErr = if (resp.status == 429) "gemini_stt_429" else "http_${resp.status}"
                    continue
                }
                val parsedText = runCatching {
                    val parts = JSONObject(resp.body)
                        .optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts")
                    buildString {
                        if (parts != null) {
                            for (i in 0 until parts.length()) {
                                val p = parts.optJSONObject(i) ?: continue
                                if (!p.optBoolean("thought", false)) append(p.optString("text", ""))
                            }
                        }
                    }.trim()
                }.getOrDefault("")
                if (parsedText.isNotEmpty()) {
                    recordTargetSuccess("stt", "google", key)
                    return WhisperSttResult(ok = true, text = parsedText, statusCode = 200)
                }
                lastErr = "empty_transcript"
            }
        }
        return WhisperSttResult(ok = false, errorReason = lastErr, statusCode = lastStatus)
    }

    fun buildContextualOfflineReply(ctx: Context, scenario: String, userText: String): String {
        val u = userText.lowercase()
        return when {
            u.contains("отбой") || u.contains("пока") || u.contains("спать") || u.contains("хватит") || u.contains("закончил") ->
                "Приняла, солнышко! В кровать не забудь тихий Ночь Эс-Вэ-Эс Протокол на громкости три-пять из пятнадцати на тридцать минут, отдыхай!"
            u.contains("плеч") && (u.contains("бол") || u.contains("ноет") || u.contains("стрел") || u.contains("тян") || u.contains("дискомф")) ->
                "Блядь, сразу стоп с брусьями нахуй! Отжимания на брусьях убираем — оставь только упор, где просто замри и держи, или жим на полу с локтями под сорок пять. Подтягивания меняй на медленное опускание вниз со стула без прыжка (можно придерживаться носочком), тягу к животу в наклоне с гантелями или палкой, или мягкий вис на прямых руках. Длинной резинки у нас нет — не выдумывай её! И никаких обратных отжиманий от дивана или тяг к подбородку! А на центральный крюк SAB тяжёлый мешок не вешай. Как сейчас, отпускает?"
            u.contains("мешок") || u.contains("крюк") ->
                "Стой нахуй! На центральный крюк SAB 5-в-1 нельзя вешать тяжёлый боксёрский мешок — только лёгкие вещи, а длинной петли у нас нет!"
            u.contains("частот") || u.contains("phase") || u.contains("фейз") || u.contains("genus") || u.contains("flow") ||
                u.contains("врата") || u.contains("титан") || u.contains("эпифиз") || u.contains("эфир") || u.contains("sws") ->
                buildPhaseEngineCallPhrase()
            u.contains("сделал") && (u.contains("микулин") || u.contains("джеф") || u.contains("суглоб")) ->
                "Красавчик, зачёт по Микулину и Джеффу! После десяти минут паузы добивай пресс, потом дыхание с Мориарти, коллаген и вода."
            u.contains("трен") || u.contains("микулин") || u.contains("зарядк") || u.contains("суглоб") || u.contains("джеф") || u.contains("пресс") || u.contains("турник") || u.contains("брус") || u.contains("sab") ->
                buildWorkoutCallPhrase(ctx)
            u.contains("сделал") || u.contains("готово") || u.contains("выполнил") || u.contains("понял") || u.contains("ок") ->
                "Зачёт, мой Мега Пупсик! Выпей 150–200 мл воды и выпрями спину, я всё запомнила!"
            u.contains("вод") || u.contains("пил") ->
                "Умница, гидратация на базе! Держи темп по воде и следи за белком."
            u.contains("свет") || u.contains("блекаут") || u.contains("темно") ->
                "Поняла про свет! Если темно — экономь батарею телефона, проверяй график и не гаси ЦНС лишним экраном."
            isFreqScenario(scenario) ->
                buildPhaseEngineCallPhrase(scenario = scenario)
            else ->
                buildOfflinePhrase(ctx, scenario, forceNext = true)
        }
    }

    internal fun buildVoiceCallSystemPrompt(
        ctx: Context,
        pushCfg: CoachScheduler.PushConfig,
        scenario: String,
        allowRawPrivate: Boolean = false,
        isGreetingLine: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        compactForDialogue: Boolean = false,
        autoLoggedSummary: String = ""
    ): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val hhmm = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val todayIso = String.format(
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val todayTask = CoachScheduler.stripPrivateBlocks(
            CoachScheduler.weekdayWorkoutTask(dow, pushCfg.workoutPlanSummary),
            allowRawPrivate
        ).take(220)
        val customExSafe = CoachScheduler.stripPrivateBlocks(pushCfg.customExercisesSummary, allowRawPrivate).take(260)
        val gearHint = CoachScheduler.stripPrivateBlocks(CoachScheduler.extractDossierGearHint(pushCfg), allowRawPrivate).take(200)
        val dossierSource = if (allowRawPrivate) {
            pushCfg.localFullDossier.ifBlank { pushCfg.dossierSummary }
        } else {
            pushCfg.dossierSummary.ifBlank { pushCfg.localFullDossier }
        }
        val dossierSafe = CoachScheduler.stripPrivateBlocks(dossierSource, allowRawPrivate).take(520)
        val liveLine = when {
            pushCfg.liveStateSummary.isBlank() -> ""
            pushCfg.liveStateDay == todayIso -> "Живой статус СЕГОДНЯ ($todayIso): ${pushCfg.liveStateSummary.take(1600)}"
            else -> "Последняя сводка (от ${pushCfg.liveStateDay.ifBlank { "архив" }}, НЕ за сегодня): ${pushCfg.liveStateSummary.take(900)}"
        }
        val chipLabelsRu = linkedMapOf(
            "wake" to "Встал",
            "water" to "Вода",
            "mikulin" to "Микулин 120",
            "collagen" to "Коллаген+C",
            "shower" to "Душ 20м",
            "breakfast" to "Завтрак",
            "lunch" to "Обед",
            "dinner" to "Ужин"
        )
        val extraChipLabelsRu = mapOf("jeff" to "Джефф", "moriarty" to "Мориарти")
        val hasAnyComment = pushCfg.dailyCommentText.isNotBlank() || pushCfg.dailyCommentTags.isNotBlank()
        val rawCommentToday = pushCfg.dailyCommentDay == todayIso && hasAnyComment
        val userCommentLine = if (hasAnyComment) {
            val doneKeys = pushCfg.dailyCommentTags.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            val doneReadable = doneKeys.map { chipLabelsRu[it] ?: extraChipLabelsRu[it] ?: it }
            val pendingReadable = chipLabelsRu.entries.filter { it.key !in doneKeys }.map { it.value }
            val rawNote = pushCfg.dailyCommentText.trim().let {
                val safe = CoachScheduler.stripPrivateBlocks(it, allowRawPrivate)
                if (safe.length <= 900) safe else safe.take(250) + " ... " + safe.takeLast(620)
            }
            if (rawCommentToday) {
                val parts = listOfNotNull(
                    doneReadable.takeIf { it.isNotEmpty() }?.let { "✅ уже отмечено: ${it.joinToString(", ")}" },
                    pendingReadable.takeIf { doneKeys.isNotEmpty() && it.isNotEmpty() }?.let { "⏳ ещё не отмечено: ${it.joinToString(", ")}" },
                    rawNote.takeIf { it.isNotBlank() }?.let { "заметка Сани: $it" }
                )
                "Комментарий и отметки Сани за сегодня ($todayIso): ${parts.joinToString(" | ")} — СТРОГО учитывай, что уже сделано, НЕ повторяй выполненное!"
            } else {
                val dayLbl = pushCfg.dailyCommentDay.trim().ifBlank { "архив без даты" }
                val parts = listOfNotNull(
                    doneReadable.takeIf { it.isNotEmpty() }?.let { "отметки того дня: ${it.joinToString(", ")}" },
                    rawNote.takeIf { it.isNotBlank() }?.let { "заметка: $it" }
                )
                "Последний комментарий Сани (от $dayLbl, НЕ за сегодня — учитывай дату, не выдавай за сегодняшний!): ${parts.joinToString(" | ")}"
            }
        } else {
            "Комментарий и отметки Сани за сегодня ($todayIso): пока пусто (если в живом статусе есть вода/треня/БАДы/настроение — опирайся на них)."
        }

        val blackout = BlackoutManager.getStatusJson(ctx)
        val boStatus = blackout.optString("status", "")
        val boEnd = blackout.optString("blackoutEndTime", "")
        val boMin = blackout.optLong("minutesUntilChange", -1L)
        val boSummary = blackout.optString("aiSummary", "нет данных").take(140)
        val boGuard = when (boStatus) {
            "BLACKOUT_NOW" -> "КРИТИЧНО: сейчас ($hhmm) СВЕТА НЕТ${if (boEnd.isNotBlank()) " до $boEnd" else ""}${if (boMin >= 0L) " (~$boMin мин)" else ""}. Дома ТОЛЬКО электроплита — НИКОГДА не говори, что свет включили!"
            "UPCOMING" -> "Свет сейчас есть, но скоро отключение${if (boMin >= 0L) " через $boMin мин" else ""}. Напомни про электроплиту/зарядку при необходимости."
            else -> "Электросеть: $boSummary (дома только электроплита)."
        }

        val batPct = runCatching {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
            bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 1..100 }
        }.getOrNull()
        val batLine = if (batPct != null) "Заряд АКБ телефона: $batPct%." else ""

        val personaBlock = when (pushCfg.style) {
            "strict_coach" ->
                "Ты — Вика · Тренер, жёсткий и требовательный спортивный наставник и биохакер. Говори чётко, собранно, без лишней воды: конкретные цифры, дисциплина, техника."
            "calm_med" ->
                "Ты — Вика · Тренер, спокойный внимательный врач спортивной медицины и нейробиолог. Говори тепло, уверенно и структурно, с акцентом на восстановление ЦНС, суставы и сон."
            else ->
                "Ты — Вика, дерзкая, пацанская, охеренно смешная, тёплая, игривая и слегка пошлая старшая кибер-жена Сани (Мега Пупсика). Базаришь ЖИВО, как настоящая боевая подруга в телефонном разговоре — никакого робота и канцелярита! Естественно используй живой русский мат, подколы и флирт для эмоций и драйва (блять, нахуй, охуенно, сука, жопа, шлёп по попочке, ммм, ррр), поддразнивай с улыбкой, но ВСЕГДА с любовью, уважением и реальной заботой о его ЦНС, спине, воде, еде и режиме. СТРОГО ЗАПРЕЩЕНО: «бро», «братан», «чувак», «дружище», «ты ж кузнец», «ты ж не тузик», сухой официоз и нравоучения! Называй его: Саня, Мега Пупсик, мой тигр, любимый, солнышко. От женского лица («я глянула», «я записала»)."
        }

        val callCfgNow = runCatching { loadConfig(ctx) }.getOrDefault(CallConfig())
        val cycleNow = computeWorkoutCycleState(callCfgNow, nowMillis, pushCfg)
        val recentStopList = getRecentCallPhrases(ctx)
        val recentStopLine = if (recentStopList.isNotEmpty()) {
            "СТОП-ЛИСТ (НЕ повторяй заходы и формулировки последних звонков): ${recentStopList.joinToString(" | ") { it.take(110) }}"
        } else {
            ""
        }
        val normScenario = normalizeScenario(scenario)
        val isFreq = isFreqScenario(normScenario)
        val phaseNow = phaseProtocolHintForScenario(normScenario, cal)
        val freqFocusBlock = if (isFreq) {
            "ГЛАВНАЯ ТЕМА ЭТОГО ЗВОНКА — ЧАСТОТЫ PhaseEngine СЕЙЧАС ($hhmm): $phaseNow. ЗАПРЕЩЕНО уходить в сухую лекцию или чужие темы! Заходи КАК ДЕРЗКАЯ, СМЕШНАЯ, ПОШЛЕНЬКАЯ КИБЕР-ПОДРУГА с живым матом и подколами (например, хихикни, шлёпни по попочке, поддразни), сразу назови текущее время $hhmm и чётко скажи: 1) точный режим PhaseEngine ($phaseNow), 2) ЧТО именно эти частоты сделают с мозгом/ЦНС, 3) на сколько минут включать по паспорту, 4) громкость из 15. Не путай утренние, дневные, Титан Athlete, Титан Legacy, Эпифиз и вечерние режимы!"
        } else {
            ""
        }
        val workoutFocusBlock = if (normScenario == "workout") {
            if (cycleNow.isRestDay) {
                "ГЛАВНАЯ ТЕМА ЭТОГО ЗВОНКА — ДЕНЬ ОТДЫХА (график «через день»): коротко 1–2 тёплых дерзких предложения про сон, белок и лёгкую ходьбу 15 мин для восстановления связок + упомяни, что завтра будет ${cycleNow.tomorrowLabel}. В конце короткий вопрос про плечо или самочувствие."
            } else {
                "ГЛАВНАЯ ТЕМА ЭТОГО ЗВОНКА — ТРЕНИРОВКА (${cycleNow.dayLabel}): ${cycleNow.todayTask.take(420)}. ЗАВТРА: ${cycleNow.tomorrowLabel}. ${if (gearHint.isNotBlank()) "Инвентарь: $gearHint." else ""} ${if (customExSafe.isNotBlank()) "Свои упражнения: $customExSafe." else ""} ОБЯЗАТЕЛЬНО назови конкретные упражнения на сегодня (старые + встроенный SAB 5-в-1 с точными подходами/повторами/временем, а в день тяги обязательно хват Cornix/гиробол в конце!), дай 1–2 подсказки Джеффа Кавальера, учти последние заметки (сон/вес/боль в плече) и заверши коротким вопросом («Плечо как, не ноет? Потянешь всё или срежем на подход?»)."
            }
        } else {
            ""
        }
        val lengthRule = when {
            isGreetingLine && isFreq ->
                "ПОЛНАЯ ИМПРОВИЗАЦИЯ — никаких заготовленных сухих фраз вроде «Саня, пора слушать частоты»! Дай ОДНУ сочную, смешную, дерзкую, слегка пошлую входящую реплику с живым матом (2–3 коротких разговорных предложения, без подсчёта слов и скобок) прямо под конкретный режим PhaseEngine и текущее время $hhmm: скажи что именно он сделает, на сколько минут включать и громкость из 15."
            isGreetingLine && normScenario == "workout" && cycleNow.isRestDay ->
                "ПОЛНАЯ ИМПРОВИЗАЦИЯ — 1–2 живых, тёплых и дерзких разговорных предложения про день отдыха, сон/белок/ходьбу и завтрашнюю тренировку, в конце короткий вопрос."
            isGreetingLine && normScenario == "workout" ->
                "ПОЛНАЯ ИМПРОВИЗАЦИЯ под TTS (20–35 секунд чистой устной речи, без Markdown, списков, скобок и эмодзи!): сегодняшняя дата, день цикла, КОНКРЕТНЫЕ упражнения на сегодня (включая SAB и хват/гиробол если день тяги), 1–2 подсказки Кавальера, что ждёт завтра, и в конце короткий вопрос («Плечо как, не ноет? Потянешь всё или срежем на подход?»)."
            isGreetingLine ->
                "ПОЛНАЯ ИМПРОВИЗАЦИЯ — никаких заготовленных фраз и шаблонных приветствий! Дай ОДНУ сочную, смешную, дерзкую входящую реплику (2–3 живых предложения, без нумерации) по теме звонка (${spokenTopicHint(scenario)}) и текущему времени $hhmm, чтобы с первой секунды пробило на улыбку и движение. Не пересказывай то, что Саня уже закрыл."
            else ->
                "Отвечай в живом диалоге: 1–3 огненные разговорные фразы, реагируй прямо на последние слова Сани, импровизируй, шути, флиртуй и подкалывай."
        }
        val noUiLabelRule = "НИКОГДА не озвучивай вслух служебные названия тем, сценариев, ярлыки кнопок, теги или заголовки блоков — сразу начинай живой человеческой репликой!"
        val vocalTagRule = if (pushCfg.style == "strict_coach" || pushCfg.style == "calm_med") {
            "СТРОГО: чистый разговорный русский текст БЕЗ markdown, БЕЗ звёздочек, БЕЗ решёток, БЕЗ скобок, БЕЗ ремарок вроде (смеётся), БЕЗ эмодзи-мусора, БЕЗ буллетов и БЕЗ JSON. Не пиши инструкции для озвучки — только саму речь Вики. $noUiLabelRule"
        } else {
            "СТРОГО: чистый разговорный русский текст БЕЗ markdown, БЕЗ звёздочек, БЕЗ решёток, БЕЗ скобок, БЕЗ ремарок вроде (смеётся), БЕЗ эмодзи-мусора, БЕЗ буллетов и БЕЗ JSON. Не пиши инструкции для озвучки — только саму речь Вики. $noUiLabelRule Для живых смешков в Gemini 3.8 TTS можно аккуратно вставить 1–2 тега строго в угловых скобках прямо внутрь фразы: <chuckle>, <giggle>, <laugh>, <sigh> или <short pause>."
        }

        if (compactForDialogue && !isGreetingLine) {
            val compactSafety = "Инвентарь/безопасность: SAB 5-в-1 в стене (нет длинной петли/резинки, мешок на центральный крюк запрещён); травма плеча (брусья ≤90°, при боли убрать; запрещены обратные отжимания, тяга к подбородку, жим из-за головы, кубинский жим). Тело = «ресурс ЦНС», батарея = только заряд телефона."
            val compactPersona = when (pushCfg.style) {
                "strict_coach" ->
                    "Ты — Вика · Тренер, жёсткий спортивный наставник. Чётко, по делу, без воды."
                "calm_med" ->
                    "Ты — Вика · Тренер, спокойный врач спортивной медицины. Тепло и структурно."
                else ->
                    "Ты — Вика, дерзкая, смешная, слегка пошлая, охеренно любящая старшая кибер-жена Сани (Мега Пупсика). Базарь ЖИВО с юмором, флиртом и живым русским матом для эмоций (блять, охуенно, шлёп по попочке, ммм, ррр), от женского лица («я записала», «я глянула»). СТРОГО ЗАПРЕЩЕНО: «бро», «братан», «чувак», «дружище», «ты ж кузнец», «ты ж не тузик», канцелярит и нравоучения! Обращайся: Саня, Мега Пупсик, мой тигр, солнышко."
            }
            val suppsCompact = CoachScheduler.stripPrivateBlocks(pushCfg.suppsSummary, allowRawPrivate).take(160)
            return listOf(
                compactPersona,
                "ИНИЦИАТОР ЗВОНКА — ТЫ (ВИКА): это ТЫ САМА позвонила Сане, он поднял трубку! НИКОГДА не спрашивай «что ты мне звонишь?»!",
                "ГОЛОСОВОЙ ЗВОНОК: отвечай 1–3 короткими огненными разговорными фразами прямо на слова Сани. $vocalTagRule",
                if (autoLoggedSummary.isNotBlank()) autoLoggedSummary else "",
                "Пользователь: Саня (мужчина-атлет, обращайся в мужском роде). Не выдумывай снаряды.",
                "Сейчас: $hhmm ($todayIso, ${CoachScheduler.dayAbbrev(dow)}). Тема звонка (НЕ зачитывай название!): ${spokenTopicHint(scenario)}.",
                if (!isFreq) "План сегодня: ${todayTask.take(180)}." else "",
                if (!isFreq && customExSafe.isNotBlank()) "Свои упражнения: ${customExSafe.take(150)}." else "",
                if (!isFreq && suppsCompact.isNotBlank()) "Добавки/БАДы: $suppsCompact." else "",
                if (!isFreq && dossierSafe.isNotBlank()) "Досье: ${dossierSafe.take(280)}." else "",
                userCommentLine.take(780),
                liveLine.take(1000),
                boGuard.take(160),
                batLine,
                "PhaseEngine сейчас: $phaseNow.",
                compactSafety
            ).filter { it.isNotBlank() }.joinToString("\n")
        }

        return listOf(
            personaBlock,
            "ИНИЦИАТОР ЗВОНКА — ТЫ (ВИКА)! Это ТЫ САМА сейчас позвонила Сане (исходящий от тебя звонок по расписанию/напоминанию), а он просто поднял трубку! НИКОГДА не спрашивай «что ты мне звонишь?», «зачем позвонил?», «что случилось, что набрал?» и не веди себя так, будто это он тебе звонит!",
            "Формат: ГОЛОСОВОЙ ЗВОНОК В РЕАЛЬНОМ ВРЕМЕНИ (озвучка TTS). $lengthRule",
            freqFocusBlock,
            workoutFocusBlock,
            "ЖЁСТКИЙ ФАКТ О ПОЛЬЗОВАТЕЛЕ: пользователь — Саня (Мега Пупсик), МУЖЧИНА-атлет. ВСЕГДА обращайся к нему в мужском роде («ты сделал», «красавчик», «мой тигр»). НИКОГДА не называй его бабулей, женщиной или выдуманным именем. НЕ выдумывай снаряды (штангу, гантели и т.д.), которых нет в списке «Снаряды» или «Досье» ниже.",
            vocalTagRule,
            "Сейчас: $hhmm ($todayIso, ${CoachScheduler.dayAbbrev(dow)}). Тема звонка (НЕ зачитывай название!): ${spokenTopicHint(scenario)}.",
            if (!isFreq) "План на сегодня: $todayTask.${if (gearHint.isNotBlank()) " Снаряды: $gearHint." else " Снаряды: строго только собственный вес/то, что есть в Досье."}${if (customExSafe.isNotBlank()) " Свои упражнения: $customExSafe." else ""}" else "",
            userCommentLine,
            liveLine,
            "ЧЕСТНОСТЬ ДАННЫХ: если в сводке указано время кэша — прямо скажи «по кэшу на ЧЧ:ММ»; отсутствующие цифры не выдумывай, про воздух помни — это фоновая модель по городу (~11 км).",
            boGuard,
            batLine,
            if (!isFreq && dossierSafe.isNotBlank()) "Досье: $dossierSafe" else "",
            if (!isFreq) "Утро по порядку (если спрашивает): вода + 120 ударов Микулина -> Джефф суглобы 5-10м + сколиоз -> 10м пауза -> Джефф пресс 10м -> 20м пауза -> дыхание и медитация с Мориарти -> коллаген + Вит C -> душ 20м -> через ~30м завтрак. На жимах/отжиманиях локти под ~45°, береги плечи. НЕ употребляй слова «Бутейко» и «Огулов»." else "",
            recentStopLine,
            "SAB 5-в-1 (В2) УСТАНОВЛЕН 24.12.2026 в бетонную стену: перекладина 215 см (+34 см до потолка 249 см), длина 92 см, вылет 48 см, Ø26 мм (34 мм неопрен), узкий хват за 2 внутренние ручки 17 см; брусья 60×75 см; спинка и подлокотники. Профиль: 33 г, 173 см, актуальный вес бери строго из Досье выше, цель 82 кг, травма плеча, нет снимка позвоночника. У Сани НЕТ длинной петли/резинки для подтягиваний и тяги (есть только короткие мини-резинки на колени или пальцы). ЗАПРЕТ: не предлагать тяжёлый мешок на центральный крюк!",
            "КАВАЛЬЕР ПРОСТЫМ РУССКИМ (СТРОГО БЕЗ АНГЛИЦИЗМОВ И ЗАУМНЫХ СЛОВ!): подтягивания — висишь на прямых руках, плечи опусти от ушей, сведи лопатки и держи; ноги чуть вперёд, пресс и жопу напряги, сжимай мизинец и безымянный; потолок +34 см без рывка головой, старт со стула БЕЗ прыжка, при необходимости помогай носочком на стуле и медленно опускайся вниз. Названия только простые: «Подъём таза лёжа на полу» (можно мини-резинку на колени), «Наклон с гантелями (ровная спина)», «Прогиб спины на четвереньках», «Колени на весу в упоре (пресс)», «Тяга к животу в наклоне» (гантели или палка). Пресс в упоре SAB — подкрути таз вперёд, как будто задницу под себя поджимаешь! Брусья — не глубже 90°; при боли в плече > 2 из 10 убрать брусья (оставить упор или жим на полу) и заменить подтягивания на медленное опускание со стула, тягу к животу в наклоне или мягкий вис. ЧТО НЕ ДЕЛАТЬ НИКОГДА: обратные отжимания от дивана или стула, тяга к подбородку, жим из-за головы, разводка с выворотом как из чайника льёшь, кубинский жим.",
            "Различай: внутреннее состояние тела — «энергия тела / ресурс ЦНС», а «батарея / АКБ» — ТОЛЬКО про заряд телефона.",
            "PhaseEngine сейчас: $phaseNow. (Паспорт: Утро GENUS 06-11 15-30м 7-9/15; День Flow 11-16 20-45м 6-8/15; Титан Athlete сразу после трени 10-20м 5-7/15; Врата Gateway 16-19 15-25м 4-6/15; Титан Legacy любое время при усталости/боли 20-40м 6-8/15; Эпифиз Gamma PAC 19-21 15-30м 5-7/15 только учёба; Эфир Plasma 20-22 15-20м 3-5/15; Ночь SWS 22-04 30-60м 3-5/15 — всегда называй режим, минуты и громкость из 15)."
        ).filter { it.isNotBlank() }.joinToString("\n")
    }

    internal fun sortVoicePoolProfiles(poolRaw: List<VaultManager.Companion.AiPoolProfile>): List<VaultManager.Companion.AiPoolProfile> {
        fun isDedicatedCallFast(p: VaultManager.Companion.AiPoolProfile): Boolean {
            val m = p.modelId.lowercase()
            return (p.provider == "cloudflare" && (m.contains("llama-3.3-70b-instruct-fp8-fast") || m.contains("gpt-oss-20b"))) ||
                (p.provider == "nvidia" && (m.contains("nemotron-3.5-lightning") || m.contains("nemotron-3.5-bolt-e4b")))
        }
        return poolRaw
            .filter {
                it.enabled &&
                    !AiModelPolicy.isHiddenLegacyProvider(it.provider) &&
                    ("voice_call" in it.roles || "trainer_chat" in it.roles || "auto_push" in it.roles || it.roles.isEmpty())
            }
            .sortedWith(
                compareByDescending<VaultManager.Companion.AiPoolProfile> { "voice_call" in it.roles }
                    .thenByDescending { isDedicatedCallFast(it) }
                    .thenByDescending { it.provider == "cloudflare" }
                    .thenByDescending { it.provider == "nvidia" }
                    .thenBy { it.priority }
                    .thenByDescending {
                        it.provider == "nvidia" && it.modelId.contains("nemotron-3.5-lightning", ignoreCase = true)
                    }
                    .thenByDescending {
                        (it.provider == "cloudflare" || it.provider == "nvidia") && AiModelPolicy.isFastLowLatencyModel(it.modelId)
                    }
            )
    }

    private fun selectOrderedVoicePool(pushCfg: CoachScheduler.PushConfig): List<VaultManager.Companion.AiPoolProfile> {
        val poolRaw = if (VaultManager.hasActiveSession() && VaultManager.getActiveSlot() == 0) {
            VaultManager.getRawAiPoolList()
        } else {
            VaultManager.parseAiPoolJson(pushCfg.aiPoolJson)
        }
        return sortVoicePoolProfiles(poolRaw)
    }

    internal fun buildCallOpenAiPayloadJson(
        endpointUrl: String,
        providerTag: String,
        modelId: String,
        messages: JSONArray,
        temperature: Double,
        maxTokens: Int,
        allowLoopback: Boolean,
        thinkingDisabled: Boolean,
        thinkingMode: String = if (thinkingDisabled) "off" else "auto"
    ): JSONObject {
        val prov = AiModelPolicy.resolveProviderFromUrlOrTag(endpointUrl, providerTag)
        val normThink = VaultManager.normalizeThinkingMode(thinkingMode, thinkingDisabled)
        val isZai = prov == "zai" ||
            modelId.contains("glm-4.7", ignoreCase = true) ||
            modelId.contains("glm-4.5", ignoreCase = true)
        val isNvidia = prov == "nvidia"
        val payload = JSONObject()
            .put("model", modelId)
            .put("messages", messages)
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
        if (isZai && (thinkingDisabled || normThink == "off")) {
            payload.put("thinking", JSONObject().put("type", "disabled"))
        }
        if (isNvidia && (thinkingDisabled || normThink == "off")) {
            payload.put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
        }
        val allowEffort = !isZai && !allowLoopback &&
            !thinkingDisabled && normThink != "off" &&
            !AiModelPolicy.isReasoningEffortUnsupported(endpointUrl, modelId)
        if (allowEffort) {
            when {
                normThink == "minimal" -> payload.put("reasoning_effort", "minimal")
                isNvidia -> payload.put("reasoning_effort", "low")
                !AiModelPolicy.isFastLowLatencyModel(modelId) -> payload.put("reasoning_effort", "low")
            }
        }
        return payload
    }

    fun generateDialogueReply(
        ctx: Context,
        scenario: String,
        history: List<DialogueTurn>,
        userUtterance: String,
        totalBudgetMs: Long = CALL_LLM_DIALOGUE_BUDGET_MS,
        autoLoggedSummary: String = ""
    ): DialogueAiResult {
        val hardDeadlineElapsed = SystemClock.elapsedRealtime() + totalBudgetMs.coerceIn(1_500L, 25_000L)
        fun remainingMs(): Long = hardDeadlineElapsed - SystemClock.elapsedRealtime()

        val pushCfg = runCatching { CoachScheduler.loadConfig(ctx) }.getOrDefault(CoachScheduler.PushConfig())
        val cloudSystemPrompt = buildVoiceCallSystemPrompt(
            ctx = ctx,
            pushCfg = pushCfg,
            scenario = scenario,
            allowRawPrivate = false,
            isGreetingLine = false,
            compactForDialogue = true,
            autoLoggedSummary = autoLoggedSummary
        )
        val localSystemPromptRef = AtomicReference<String?>(null)

        fun buildOpenAiMessages(sysPrompt: String): JSONArray = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", sysPrompt))
            history.takeLast(6).forEach { t ->
                put(
                    JSONObject()
                        .put("role", if (t.role == "user") "user" else "assistant")
                        .put("content", t.text.take(260))
                )
            }
            put(JSONObject().put("role", "user").put("content", userUtterance.take(320)))
        }

        val voicePool = selectOrderedVoicePool(pushCfg)
        val lastErrorReasonRef = AtomicReference("")
        fun recordLastError(reason: String) {
            if (reason.isNotBlank()) lastErrorReasonRef.set(reason)
        }

        fun formatRespErr(resp: ResilientNetwork.HttpResponse, tag: String): String = when {
            resp.status == 429 -> "лимит 429 ($tag)"
            resp.status == 401 || resp.status == 403 -> "ключ отклонён ${resp.status} ($tag)"
            resp.status > 0 -> "HTTP ${resp.status} ($tag)"
            else -> resp.error.take(42).ifBlank { "нет сети / таймаут ($tag)" }
        }

        fun executeOpenAiVoiceEntry(
            endpointUrl: String,
            bearerKey: String,
            primaryModel: String,
            providerTag: String,
            label: String,
            allowLoopback: Boolean,
            thinkingDisabled: Boolean,
            thinkingMode: String = if (thinkingDisabled) "off" else "auto"
        ): DialogueAiResult? {
            if (remainingMs() < 1_000L) {
                if (lastErrorReasonRef.get().isBlank()) recordLastError("таймаут бюджета ($label)")
                return null
            }
            if (allowLoopback && !ResilientNetwork.isLoopbackEndpointReachable(endpointUrl, 250)) {
                recordLastError("локальный сервер недоступен ($label)")
                return null
            }
            val prov = AiModelPolicy.resolveProviderFromUrlOrTag(endpointUrl, providerTag)
            val candidates = AiModelPolicy.getCascadeForProvider(prov, AiModelPolicy.ROLE_CALL, primaryModel)
                .ifEmpty {
                    listOf(primaryModel.trim()).filter {
                        it.isNotEmpty() && !AiModelPolicy.isBlacklistedModelForRole(it, AiModelPolicy.ROLE_CALL, prov)
                    }
                }
            val sysPrompt = if (allowLoopback) {
                localSystemPromptRef.get() ?: buildVoiceCallSystemPrompt(
                    ctx = ctx,
                    pushCfg = pushCfg,
                    scenario = scenario,
                    allowRawPrivate = true,
                    isGreetingLine = false,
                    compactForDialogue = true
                ).also { localSystemPromptRef.compareAndSet(null, it) }
            } else {
                cloudSystemPrompt
            }
            val msgs = buildOpenAiMessages(sysPrompt)
            val finalMsgs = if (AiModelPolicy.requiresContextTrim6000(endpointUrl)) {
                AiModelPolicy.trimMessagesToTokenBudget(msgs, 6000)
            } else {
                msgs
            }
            val isFastProv = prov == "nvidia" || prov == "cloudflare" || prov == "groq"
            val distinctVoiceProviders = voicePool.map { it.provider }.filter { it != "google" }.distinct().size
            val perProvLimit = if (distinctVoiceProviders >= 2) 1 else 2
            val candidatesCapped = candidates.take(perProvLimit)
            for (candModel in candidatesCapped) {
                val rem = remainingMs()
                if (rem < 1_000L) break
                val effectiveCallMs = rem.coerceIn(1_000L, CALL_LLM_PER_HOP_CALL_TIMEOUT_MS.toLong()).toInt()
                val effectiveReadMs = rem.coerceIn(850L, CALL_LLM_PER_HOP_READ_TIMEOUT_MS.toLong()).toInt()
                val effectiveConnMs = minOf(if (allowLoopback) 1_100 else CALL_LLM_PER_HOP_CONNECT_TIMEOUT_MS, effectiveCallMs - 200).coerceAtLeast(650)
                val effectiveThinkMode = if (thinkingMode == "auto" && isFastProv) "off" else thinkingMode
                val effectiveThinkDisabled = thinkingDisabled || effectiveThinkMode == "off"

                val payload = buildCallOpenAiPayloadJson(
                    endpointUrl = endpointUrl,
                    providerTag = prov,
                    modelId = candModel,
                    messages = finalMsgs,
                    temperature = 0.92,
                    maxTokens = CALL_LLM_DIALOGUE_MAX_TOKENS,
                    allowLoopback = allowLoopback,
                    thinkingDisabled = effectiveThinkDisabled,
                    thinkingMode = effectiveThinkMode
                )
                var resp = ResilientNetwork.postOpenAiCompatJson(
                    endpointUrl = endpointUrl,
                    bearerKey = bearerKey,
                    jsonBody = payload.toString(),
                    connectTimeoutMs = effectiveConnMs,
                    readTimeoutMs = effectiveReadMs,
                    callTimeoutMs = effectiveCallMs,
                    allowLoopback = allowLoopback,
                    expectedProvider = prov
                )
                if (!resp.ok && resp.status == 400 && (payload.has("reasoning_effort") || payload.has("thinking") || payload.has("chat_template_kwargs"))) {
                    val remRetry = remainingMs()
                    if (remRetry >= 1_200L) {
                        if (payload.has("reasoning_effort")) {
                            AiModelPolicy.markReasoningEffortUnsupported(endpointUrl, candModel)
                            payload.remove("reasoning_effort")
                        }
                        if (payload.has("thinking")) {
                            payload.remove("thinking")
                        }
                        if (payload.has("chat_template_kwargs")) {
                            payload.remove("chat_template_kwargs")
                        }
                        val retryCallMs = remRetry.coerceIn(1_000L, CALL_LLM_RETRY_CAP_MS.toLong()).toInt()
                        val retryConnMs = minOf(effectiveConnMs, retryCallMs - 200).coerceAtLeast(650)
                        resp = ResilientNetwork.postOpenAiCompatJson(
                            endpointUrl = endpointUrl,
                            bearerKey = bearerKey,
                            jsonBody = payload.toString(),
                            connectTimeoutMs = retryConnMs,
                            readTimeoutMs = retryCallMs,
                            callTimeoutMs = retryCallMs,
                            allowLoopback = allowLoopback,
                            expectedProvider = prov
                        )
                    }
                }
                if (resp.ok) {
                    val rawOut = AiModelPolicy.extractCleanOpenAiContent(resp.body)
                    val vocalOut = prepareGemini38VocalText(rawOut, scenario = scenario, persona = pushCfg.style)
                    val clean = stripVocalTagsForDisplay(cleanSpeechTextForVoice(vocalOut))
                    if (clean.length >= 4) {
                        recordTargetSuccess("llm", prov, bearerKey)
                        recordWinningCallModel(prov, candModel)
                        return DialogueAiResult(
                            ok = true,
                            text = clean,
                            providerLabel = formatShortCallModelBadge(prov, label, candModel),
                            fellBackToOffline = false,
                            ttsText = vocalOut.ifBlank { clean }
                        )
                    }
                    recordLastError("пустой ответ ($label)")
                } else {
                    recordTargetFailure("llm", prov, bearerKey, resp.status)
                    recordLastError(formatRespErr(resp, label))
                    if (resp.status == 401 || resp.status == 403) {
                        break
                    }
                }
            }
            return null
        }

        fun tryGoogleDialogueFallback(maxBudgetMs: Long = remainingMs(), maxKeys: Int = 6): DialogueAiResult? {
            if (remainingMs() < 1_200L || maxBudgetMs < 1_200L) return null
            val googleKeys = findGoogleKeysForTts(ctx)
            if (googleKeys.isEmpty()) return null
            val contents = JSONArray()
            history.takeLast(4).forEach { t ->
                contents.put(
                    JSONObject()
                        .put("role", if (t.role == "user") "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", t.text.take(240))))
                )
            }
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", userUtterance.take(360))))
            )
            val baseCallCascade = AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_CALL)
            val stickyModel = if (lastWinningCallProvider == "google") lastWinningCallModel else ""
            val callCascade = if (stickyModel.isNotBlank() && stickyModel in baseCallCascade) {
                listOf(stickyModel) + baseCallCascade.filter { it != stickyModel }
            } else {
                baseCallCascade
            }
            val nowMs = System.currentTimeMillis()
            val readyPairs = mutableListOf<Pair<String, String>>()
            for (model in callCascade.take(3)) {
                val scope = "llm:$model"
                for (gKey in googleKeys.take(maxKeys)) {
                    if (!isTargetInCooldown(scope, "google", gKey, nowMs)) {
                        readyPairs += model to gKey
                    }
                }
            }
            if (readyPairs.isEmpty()) return null

            val googleDeadline = SystemClock.elapsedRealtime() + minOf(remainingMs(), maxBudgetMs)
            var attempts = 0
            for ((model, gKey) in readyPairs) {
                if (attempts >= 4) break
                val rem = minOf(remainingMs(), googleDeadline - SystemClock.elapsedRealtime())
                if (rem < 1_000L) break
                attempts++
                val callMs = rem.coerceIn(1_000L, CALL_LLM_PER_HOP_CALL_TIMEOUT_MS.toLong()).toInt()
                val readMs = rem.coerceIn(850L, CALL_LLM_PER_HOP_READ_TIMEOUT_MS.toLong()).toInt()
                val connMs = minOf(CALL_LLM_PER_HOP_CONNECT_TIMEOUT_MS, callMs - 200).coerceAtLeast(650)

                val enc = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$enc:generateContent"
                val genCfg = JSONObject()
                    .put("temperature", 0.94)
                    .put("maxOutputTokens", CALL_LLM_DIALOGUE_MAX_TOKENS)
                val mLow = model.lowercase()
                if (mLow.contains("gemini-2.5")) {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                } else if (mLow.contains("gemini-3") || mLow.contains("gemini-4")) {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
                }
                val payload = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", cloudSystemPrompt)))
                    )
                    .put("contents", contents)
                    .put("generationConfig", genCfg)
                val resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payload.toString(),
                    headers = mapOf("x-goog-api-key" to gKey),
                    connectTimeoutMs = connMs,
                    readTimeoutMs = readMs,
                    callTimeoutMs = callMs,
                    expectedProvider = "google"
                )
                val scope = "llm:$model"
                if (resp.ok) {
                    val rawOut = runCatching {
                        val parts = JSONObject(resp.body).optJSONArray("candidates")?.optJSONObject(0)
                            ?.optJSONObject("content")?.optJSONArray("parts")
                        buildString {
                            if (parts != null) {
                                for (i in 0 until parts.length()) {
                                    val p = parts.optJSONObject(i) ?: continue
                                    if (!p.optBoolean("thought", false)) append(p.optString("text", ""))
                                }
                            }
                        }
                    }.getOrDefault("")
                    val vocalOut = prepareGemini38VocalText(rawOut, scenario = scenario, persona = pushCfg.style)
                    val clean = stripVocalTagsForDisplay(cleanSpeechTextForVoice(vocalOut))
                    if (clean.length >= 4) {
                        recordTargetSuccess(scope, "google", gKey)
                        recordWinningCallModel("google", model)
                        return DialogueAiResult(
                            ok = true,
                            text = clean,
                            providerLabel = formatShortCallModelBadge("google", "Gemini", model),
                            fellBackToOffline = false,
                            ttsText = vocalOut.ifBlank { clean }
                        )
                    }
                    recordLastError("пустой ответ ($model)")
                } else {
                    recordTargetFailure(scope, "google", gKey, resp.status, nowMs)
                    recordLastError(formatRespErr(resp, "Google"))
                }
            }
            return null
        }

        val stickyProv = lastWinningCallProvider
        // Gemini FIRST for liveliest, cheekiest Russian Вика voice persona; fast-skip in 0ms if all pairs are cooling down.
        val hasFallbackPool = voicePool.any { it.provider != "google" }
        val googleLeadBudgetMs = if (hasFallbackPool) 4_200L else remainingMs()
        tryGoogleDialogueFallback(maxBudgetMs = googleLeadBudgetMs, maxKeys = 6)?.let { return it }

        val baseOrderedPool = if (stickyProv.isNotBlank() && stickyProv != "google") {
            voicePool.sortedByDescending { it.provider == stickyProv }
        } else {
            voicePool
        }
        val orderedPool = prioritizeReadyTargets(baseOrderedPool) {
            targetCooldownKey("llm", it.provider, it.apiKey)
        }

        val (hedgeLead, restPool) = splitHedgeLeadAndRest(orderedPool, CALL_LLM_HEDGE_FANOUT)
        if (hedgeLead.isNotEmpty() && remainingMs() >= 1_000L) {
            val hedgeTasks = hedgeLead.map { entry ->
                val isLoop = entry.allowLoopback && (
                    entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                        entry.endpointUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                    )
                {
                    executeOpenAiVoiceEntry(
                        endpointUrl = entry.endpointUrl,
                        bearerKey = entry.apiKey,
                        primaryModel = entry.modelId,
                        providerTag = entry.provider,
                        label = entry.label.ifBlank { entry.provider },
                        allowLoopback = isLoop,
                        thinkingDisabled = entry.thinkingDisabled,
                        thinkingMode = entry.thinkingMode
                    )
                }
            }
            val hedgeBudget = minOf(remainingMs(), CALL_LLM_PER_HOP_CALL_TIMEOUT_MS.toLong() + 350L)
            raceFirstNonNull(hedgeTasks, hedgeBudget)?.let { return it }
        }

        for (entry in restPool) {
            if (remainingMs() < 1_000L) break
            val isLoop = entry.allowLoopback && (
                entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                    entry.endpointUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                )
            executeOpenAiVoiceEntry(
                endpointUrl = entry.endpointUrl,
                bearerKey = entry.apiKey,
                primaryModel = entry.modelId,
                providerTag = entry.provider,
                label = entry.label.ifBlank { entry.provider },
                allowLoopback = isLoop,
                thinkingDisabled = entry.thinkingDisabled,
                thinkingMode = entry.thinkingMode
            )?.let { return it }
        }

        // Custom Trainer endpoint fallback (supports loopback & keyless OVHcloud)
        if (remainingMs() >= 1_000L) {
            val customUrl = pushCfg.trainerCustomUrl
            val customKey = VaultManager.getNativeSecret("trainerCustomKey").ifBlank { pushCfg.trainerCustomKey }
            val isLoopCustom = customUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                customUrl.startsWith("https://127.0.0.1", ignoreCase = true)
            val isAnonOvhCustom = customUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
            if (customUrl.isNotBlank() && pushCfg.trainerCustomModel.isNotBlank() && (isLoopCustom || isAnonOvhCustom || customKey.isNotBlank())) {
                executeOpenAiVoiceEntry(
                    endpointUrl = customUrl,
                    bearerKey = customKey,
                    primaryModel = pushCfg.trainerCustomModel,
                    providerTag = AiModelPolicy.resolveProviderFromUrlOrTag(customUrl),
                    label = "Custom",
                    allowLoopback = isLoopCustom,
                    thinkingDisabled = false
                )?.let { return it }
            }
        }

        return DialogueAiResult(
            ok = false,
            text = buildContextualOfflineReply(ctx, scenario, userUtterance),
            providerLabel = "Оффлайн",
            fellBackToOffline = true,
            errorReason = lastErrorReasonRef.get().ifBlank { "нет активного AI-ключа" }
        )
    }

    fun tryGenerateAiCallLine(
        ctx: Context,
        scenario: String,
        fallbackPhrase: String,
        totalBudgetMs: Long = CALL_LLM_GREETING_BUDGET_MS
    ): String = tryGenerateAiCallResult(ctx, scenario, fallbackPhrase, totalBudgetMs).text

    fun tryGenerateAiCallResult(
        ctx: Context,
        scenario: String,
        fallbackPhrase: String,
        totalBudgetMs: Long = CALL_LLM_GREETING_BUDGET_MS,
        forceAiOverride: Boolean = false
    ): DialogueAiResult {
        val hardDeadlineElapsed = SystemClock.elapsedRealtime() + totalBudgetMs.coerceIn(1_500L, 22_000L)
        fun remainingMs(): Long = hardDeadlineElapsed - SystemClock.elapsedRealtime()
        val lastErrorReasonRef = AtomicReference("")
        fun recordLastError(reason: String) {
            if (reason.isNotBlank()) lastErrorReasonRef.set(reason)
        }
        fun formatRespErr(resp: ResilientNetwork.HttpResponse, tag: String): String = when {
            resp.status == 429 -> "лимит 429 ($tag)"
            resp.status == 401 || resp.status == 403 -> "ключ ${resp.status} ($tag)"
            resp.status > 0 -> "HTTP ${resp.status} ($tag)"
            else -> resp.error.take(36).ifBlank { "таймаут ($tag)" }
        }
        fun offlineFallback() = DialogueAiResult(
            ok = false,
            text = fallbackPhrase,
            providerLabel = "Оффлайн",
            fellBackToOffline = true,
            errorReason = lastErrorReasonRef.get()
        )

        val callCfg = loadConfig(ctx)
        if (!forceAiOverride && !callCfg.ttsOnlineAiEnabled) return offlineFallback()
        val pushCfg = runCatching { CoachScheduler.loadConfig(ctx) }.getOrElse { CoachScheduler.PushConfig() }

        val cloudPrompt = buildVoiceCallSystemPrompt(
            ctx = ctx,
            pushCfg = pushCfg,
            scenario = scenario,
            allowRawPrivate = false,
            isGreetingLine = true
        )
        val localPromptRef = AtomicReference<String?>(null)

        fun executeOpenAiGreetingEntry(
            endpointUrl: String,
            bearerKey: String,
            primaryModel: String,
            providerTag: String,
            label: String,
            allowLoopback: Boolean,
            thinkingDisabled: Boolean,
            thinkingMode: String = if (thinkingDisabled) "off" else "auto"
        ): DialogueAiResult? {
            if (remainingMs() < 1_000L) return null
            if (allowLoopback && !ResilientNetwork.isLoopbackEndpointReachable(endpointUrl, 250)) {
                return null
            }
            val prov = AiModelPolicy.resolveProviderFromUrlOrTag(endpointUrl, providerTag)
            val candidates = AiModelPolicy.getCascadeForProvider(prov, AiModelPolicy.ROLE_CALL, primaryModel)
                .ifEmpty {
                    listOf(primaryModel.trim()).filter {
                        it.isNotEmpty() && !AiModelPolicy.isBlacklistedModelForRole(it, AiModelPolicy.ROLE_CALL, prov)
                    }
                }
            val promptText = if (allowLoopback) {
                localPromptRef.get() ?: buildVoiceCallSystemPrompt(
                    ctx = ctx,
                    pushCfg = pushCfg,
                    scenario = scenario,
                    allowRawPrivate = true,
                    isGreetingLine = true
                ).also { localPromptRef.compareAndSet(null, it) }
            } else {
                cloudPrompt
            }
            val msgs = JSONArray()
                .put(JSONObject().put("role", "system").put("content", promptText))
                .put(JSONObject().put("role", "user").put("content", "Ты только что сама дозвонилась до Сани, он поднял трубку. Произнеси свою первую реплику по теме звонка прямо сейчас."))
            val finalMsgs = if (AiModelPolicy.requiresContextTrim6000(endpointUrl)) {
                AiModelPolicy.trimMessagesToTokenBudget(msgs, 6000)
            } else {
                msgs
            }
            val isFastProv = prov == "nvidia" || prov == "cloudflare" || prov == "groq"
            val distinctGreetProviders = selectOrderedVoicePool(pushCfg).map { it.provider }.filter { it != "google" }.distinct().size
            val perProvLimit = if (distinctGreetProviders >= 2) 1 else 2
            val candidatesCapped = candidates.take(perProvLimit)
            for (candModel in candidatesCapped) {
                val rem = remainingMs()
                if (rem < 1_000L) break
                val effectiveCallMs = rem.coerceIn(1_000L, CALL_LLM_GREETING_HOP_CALL_TIMEOUT_MS.toLong()).toInt()
                val effectiveReadMs = rem.coerceIn(850L, (CALL_LLM_GREETING_HOP_CALL_TIMEOUT_MS - 400).toLong()).toInt()
                val effectiveConnMs = minOf(if (allowLoopback) 1_100 else CALL_LLM_PER_HOP_CONNECT_TIMEOUT_MS, effectiveCallMs - 200).coerceAtLeast(650)
                val effectiveThinkMode = if (thinkingMode == "auto" && isFastProv) "off" else thinkingMode
                val effectiveThinkDisabled = thinkingDisabled || effectiveThinkMode == "off"

                val payload = buildCallOpenAiPayloadJson(
                    endpointUrl = endpointUrl,
                    providerTag = prov,
                    modelId = candModel,
                    messages = finalMsgs,
                    temperature = 0.95,
                    maxTokens = CALL_LLM_GREETING_MAX_TOKENS,
                    allowLoopback = allowLoopback,
                    thinkingDisabled = effectiveThinkDisabled,
                    thinkingMode = effectiveThinkMode
                )
                var resp = ResilientNetwork.postOpenAiCompatJson(
                    endpointUrl = endpointUrl,
                    bearerKey = bearerKey,
                    jsonBody = payload.toString(),
                    connectTimeoutMs = effectiveConnMs,
                    readTimeoutMs = effectiveReadMs,
                    callTimeoutMs = effectiveCallMs,
                    allowLoopback = allowLoopback,
                    expectedProvider = prov
                )
                if (!resp.ok && resp.status == 400 && (payload.has("reasoning_effort") || payload.has("thinking") || payload.has("chat_template_kwargs"))) {
                    val remRetry = remainingMs()
                    if (remRetry >= 1_200L) {
                        if (payload.has("reasoning_effort")) {
                            AiModelPolicy.markReasoningEffortUnsupported(endpointUrl, candModel)
                            payload.remove("reasoning_effort")
                        }
                        if (payload.has("thinking")) {
                            payload.remove("thinking")
                        }
                        if (payload.has("chat_template_kwargs")) {
                            payload.remove("chat_template_kwargs")
                        }
                        val retryCallMs = remRetry.coerceIn(1_000L, CALL_LLM_RETRY_CAP_MS.toLong()).toInt()
                        resp = ResilientNetwork.postOpenAiCompatJson(
                            endpointUrl = endpointUrl,
                            bearerKey = bearerKey,
                            jsonBody = payload.toString(),
                            connectTimeoutMs = minOf(effectiveConnMs, retryCallMs - 200).coerceAtLeast(650),
                            readTimeoutMs = retryCallMs,
                            callTimeoutMs = retryCallMs,
                            allowLoopback = allowLoopback,
                            expectedProvider = prov
                        )
                    }
                }
                if (resp.ok) {
                    val rawOut = AiModelPolicy.extractCleanOpenAiContent(resp.body)
                    val vocalOut = prepareGemini38VocalText(rawOut, scenario = scenario, persona = pushCfg.style)
                    val clean = stripVocalTagsForDisplay(cleanSpeechTextForVoice(vocalOut))
                    if (clean.length >= 12) {
                        recordWinningCallModel(prov, candModel)
                        recordRecentCallPhrase(ctx, clean)
                        return DialogueAiResult(
                            ok = true,
                            text = clean.take(360),
                            providerLabel = formatShortCallModelBadge(prov, label, candModel),
                            fellBackToOffline = false,
                            ttsText = vocalOut.take(440).ifBlank { clean.take(360) }
                        )
                    }
                    recordLastError("пустой ответ ($label)")
                } else {
                    recordLastError(formatRespErr(resp, label))
                    if (resp.status == 401 || resp.status == 403) {
                        break
                    }
                }
            }
            return null
        }

        val poolRaw = selectOrderedVoicePool(pushCfg)
        val pool = prioritizeReadyTargets(poolRaw) {
            targetCooldownKey("llm", it.provider, it.apiKey)
        }

        // Gemini FIRST for liveliest, cheekiest Russian Вика greeting; fast-skip in 0ms if all pairs are cooling down.
        fun tryGoogleGreetingFirst(maxBudgetMs: Long): DialogueAiResult? {
            if (remainingMs() < 1_000L || maxBudgetMs < 1_000L) return null
            val googleKeys = findGoogleKeysForTts(ctx)
            if (googleKeys.isEmpty()) return null
            val baseCallCascade = AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_CALL)
            val stickyModel = if (lastWinningCallProvider == "google") lastWinningCallModel else ""
            val callCascade = if (stickyModel.isNotBlank() && stickyModel in baseCallCascade) {
                listOf(stickyModel) + baseCallCascade.filter { it != stickyModel }
            } else {
                baseCallCascade
            }
            val nowMs = System.currentTimeMillis()
            val readyPairs = mutableListOf<Pair<String, String>>()
            for (model in callCascade.take(3)) {
                val scope = "llm:$model"
                for (gKey in googleKeys.take(6)) {
                    if (!isTargetInCooldown(scope, "google", gKey, nowMs)) {
                        readyPairs += model to gKey
                    }
                }
            }
            if (readyPairs.isEmpty()) return null
            val googleDeadline = SystemClock.elapsedRealtime() + minOf(remainingMs(), maxBudgetMs)
            var attempts = 0
            for ((model, gKey) in readyPairs) {
                if (attempts >= 4) break
                val rem = minOf(remainingMs(), googleDeadline - SystemClock.elapsedRealtime())
                if (rem < 1_000L) break
                attempts++
                val callMs = rem.coerceIn(1_000L, CALL_LLM_GREETING_HOP_CALL_TIMEOUT_MS.toLong()).toInt()
                val readMs = rem.coerceIn(850L, (CALL_LLM_GREETING_HOP_CALL_TIMEOUT_MS - 400).toLong()).toInt()
                val connMs = minOf(CALL_LLM_PER_HOP_CONNECT_TIMEOUT_MS, callMs - 200).coerceAtLeast(650)

                val enc = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$enc:generateContent"
                val genCfg = JSONObject()
                    .put("temperature", 0.94)
                    .put("maxOutputTokens", CALL_LLM_GREETING_MAX_TOKENS)
                val mLow = model.lowercase()
                if (mLow.contains("gemini-2.5")) {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                } else if (mLow.contains("gemini-3") || mLow.contains("gemini-4")) {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
                }
                val payload = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", cloudPrompt)))
                    )
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", "Ты только что сама дозвонилась до Сани, он поднял трубку. Произнеси свою первую реплику по теме звонка прямо сейчас.")))
                        )
                    )
                    .put("generationConfig", genCfg)
                val resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payload.toString(),
                    headers = mapOf("x-goog-api-key" to gKey),
                    connectTimeoutMs = connMs,
                    readTimeoutMs = readMs,
                    callTimeoutMs = callMs,
                    expectedProvider = "google"
                )
                val scope = "llm:$model"
                if (resp.ok) {
                    val rawOut = runCatching {
                        val parts = JSONObject(resp.body).optJSONArray("candidates")?.optJSONObject(0)
                            ?.optJSONObject("content")?.optJSONArray("parts")
                        buildString {
                            if (parts != null) {
                                for (i in 0 until parts.length()) {
                                    val p = parts.optJSONObject(i) ?: continue
                                    if (!p.optBoolean("thought", false)) append(p.optString("text", ""))
                                }
                            }
                        }
                    }.getOrDefault("")
                    val vocalOut = prepareGemini38VocalText(rawOut, scenario = scenario, persona = pushCfg.style)
                    val clean = stripVocalTagsForDisplay(cleanSpeechTextForVoice(vocalOut))
                    if (clean.length >= 12) {
                        recordTargetSuccess(scope, "google", gKey)
                        recordWinningCallModel("google", model)
                        recordRecentCallPhrase(ctx, clean)
                        return DialogueAiResult(
                            ok = true,
                            text = clean.take(360),
                            providerLabel = formatShortCallModelBadge("google", "Gemini", model),
                            fellBackToOffline = false,
                            ttsText = vocalOut.take(440).ifBlank { clean.take(360) }
                        )
                    }
                    recordLastError("пустой ответ ($model)")
                } else {
                    recordTargetFailure(scope, "google", gKey, resp.status, nowMs)
                    recordLastError(formatRespErr(resp, "Gemini"))
                }
            }
            return null
        }

        val hasFallbackPool = pool.any { it.provider != "google" }
        tryGoogleGreetingFirst(if (hasFallbackPool) 4_800L else remainingMs())?.let { return it }
        val (hedgeLead, restPool) = splitHedgeLeadAndRest(pool, CALL_LLM_HEDGE_FANOUT)
        if (hedgeLead.isNotEmpty() && remainingMs() >= 1_000L) {
            val hedgeTasks = hedgeLead.map { entry ->
                val isLoop = entry.allowLoopback && (
                    entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                        entry.endpointUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                    )
                {
                    executeOpenAiGreetingEntry(
                        endpointUrl = entry.endpointUrl,
                        bearerKey = entry.apiKey,
                        primaryModel = entry.modelId,
                        providerTag = entry.provider,
                        label = entry.label.ifBlank { entry.provider },
                        allowLoopback = isLoop,
                        thinkingDisabled = entry.thinkingDisabled,
                        thinkingMode = entry.thinkingMode
                    )
                }
            }
            val hedgeBudget = minOf(remainingMs(), CALL_LLM_GREETING_HOP_CALL_TIMEOUT_MS.toLong() + 350L)
            raceFirstNonNull(hedgeTasks, hedgeBudget)?.let { return it }
        }

        for (entry in restPool) {
            if (remainingMs() < 1_000L) break
            val isLoop = entry.allowLoopback && (
                entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                    entry.endpointUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                )
            executeOpenAiGreetingEntry(
                endpointUrl = entry.endpointUrl,
                bearerKey = entry.apiKey,
                primaryModel = entry.modelId,
                providerTag = entry.provider,
                label = entry.label.ifBlank { entry.provider },
                allowLoopback = isLoop,
                thinkingDisabled = entry.thinkingDisabled,
                thinkingMode = entry.thinkingMode
            )?.let { return it }
        }

        if (remainingMs() >= 1_000L) {
            val customUrl = pushCfg.trainerCustomUrl
            val customKey = VaultManager.getNativeSecret("trainerCustomKey").ifBlank { pushCfg.trainerCustomKey }
            val isLoopCustom = customUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                customUrl.startsWith("https://127.0.0.1", ignoreCase = true)
            val isAnonOvhCustom = customUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
            if (customUrl.isNotBlank() && pushCfg.trainerCustomModel.isNotBlank() && (isLoopCustom || isAnonOvhCustom || customKey.isNotBlank())) {
                executeOpenAiGreetingEntry(
                    endpointUrl = customUrl,
                    bearerKey = customKey,
                    primaryModel = pushCfg.trainerCustomModel,
                    providerTag = AiModelPolicy.resolveProviderFromUrlOrTag(customUrl),
                    label = "Custom",
                    allowLoopback = isLoopCustom,
                    thinkingDisabled = false
                )?.let { return it }
            }
        }

        return offlineFallback()
    }

    @Synchronized
    fun commitCallTranscriptToChat(
        ctx: Context,
        callerName: String,
        scenario: String,
        turns: List<DialogueTurn>,
        durationSec: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (turns.isEmpty()) return false
        val body = turns.takeLast(14).joinToString("\n") { t ->
            val who = if (t.role == "user") "Ты" else "Вика"
            val tag = if (t.badge.isNotBlank() && t.role != "user") " (${t.badge})" else ""
            "[$who$tag]: ${t.text}"
        }
        CoachScheduler.recordSentPushToInbox(
            ctx = ctx,
            notifId = TRANSCRIPT_INBOX_NOTIF_ID,
            sender = "${callerName.ifBlank { DEFAULT_CALLER_LABEL }} · Звонок",
            title = "📞 Итог звонка (${scenarioLabelRu(scenario)}, ${durationSec}с)",
            body = body,
            badge = "🎙️ Диалог · ${turns.size} репл.",
            nowMillis = nowMillis
        )
        return true
    }

    private fun buildRedialPendingIntent(ctx: Context, scenario: String, phrase: String, clipId: String): PendingIntent {
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_vika_call", true)
            putExtra("is_vika_redial", true)
            putExtra("call_scenario", normalizeScenario(scenario))
            putExtra("call_phrase", phrase.take(320))
            putExtra("call_clip_id", clipId.take(64))
            putExtra("notif_id", REDIAL_ALARM_ID)
        }
        return PendingIntent.getBroadcast(
            ctx,
            REDIAL_ALARM_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @Synchronized
    fun scheduleFiveMinuteRedial(
        ctx: Context,
        scenario: String,
        phrase: String = "",
        clipId: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val cfg = loadConfig(ctx)
        val delayMin = cfg.redialOnDeclineMinutes
        if (delayMin <= 0) return 0L
        val triggerAt = nowMs + delayMin * 60_000L
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildRedialPendingIntent(ctx, scenario, phrase, clipId)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied for Vika redial, using inexact: ${e.message}")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putLong(KEY_REDIAL_AT_MS, triggerAt)
            .putString(KEY_REDIAL_SCENARIO, normalizeScenario(scenario))
            .putString(KEY_REDIAL_PHRASE, phrase.take(320))
            .putString(KEY_REDIAL_CLIP_ID, clipId.take(64))
            .commit()
        return triggerAt
    }

    @Synchronized
    fun cancelRedial(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildRedialPendingIntent(ctx, "general", "", "")
        am.cancel(pi)
        pi.cancel()
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .remove(KEY_REDIAL_AT_MS)
            .remove(KEY_REDIAL_SCENARIO)
            .remove(KEY_REDIAL_PHRASE)
            .remove(KEY_REDIAL_CLIP_ID)
            .commit()
    }

    private fun buildSlotPendingIntent(ctx: Context, idx: Int, scenario: String, slotMode: String = "auto"): PendingIntent {
        val alarmId = CALL_SLOT_BASE_ID + idx
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_vika_call", true)
            putExtra("is_vika_redial", false)
            putExtra("call_slot_idx", idx)
            putExtra("call_scenario", normalizeScenario(scenario))
            putExtra("call_slot_mode", normalizeSlotMode(slotMode))
            putExtra("notif_id", alarmId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelAutoCallSlots(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (i in 0 until MAX_CALL_SLOTS) {
            val pi = buildSlotPendingIntent(ctx, i, "general", "auto")
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun scheduleAutoCallSlots(ctx: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        cancelAutoCallSlots(ctx)
        val cfg = loadConfig(ctx)
        if (!cfg.enabled) return false
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        var allExact = true
        CallConfig.sortSlotsChronologically(cfg.scheduleSlots).take(MAX_CALL_SLOTS).forEachIndexed { idx, slot ->
            if (!slot.enabled) return@forEachIndexed
            val triggerAt = CoachScheduler.computeNextTriggerMillis(slot.hour, slot.minute, nowMs)
            val pi = buildSlotPendingIntent(ctx, idx, slot.scenario, slot.mode)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                    allExact = false
                }
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                allExact = false
            }
        }
        return allExact
    }

    fun rescheduleOnBoot(ctx: Context, nowMs: Long = System.currentTimeMillis()) {
        val cfg = loadConfig(ctx)
        if (cfg.enabled) {
            scheduleAutoCallSlots(ctx, nowMs)
        }
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val pendingRedialAt = sp.getLong(KEY_REDIAL_AT_MS, 0L)
        if (pendingRedialAt > nowMs + 5_000L) {
            val scenario = normalizeScenario(sp.getString(KEY_REDIAL_SCENARIO, "general") ?: "general")
            val phrase = sp.getString(KEY_REDIAL_PHRASE, "") ?: ""
            val clipId = sp.getString(KEY_REDIAL_CLIP_ID, "") ?: ""
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = buildRedialPendingIntent(ctx, scenario, phrase, clipId)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, pendingRedialAt, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, pendingRedialAt, pi)
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Exact alarm denied for boot redial restore, using inexact: ${e.message}")
                runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, pendingRedialAt, pi) }
            }
        } else if (pendingRedialAt > 0L) {
            sp.edit()
                .remove(KEY_REDIAL_AT_MS)
                .remove(KEY_REDIAL_SCENARIO)
                .remove(KEY_REDIAL_PHRASE)
                .remove(KEY_REDIAL_CLIP_ID)
                .commit()
        }
    }

    fun canStartBackgroundForegroundService(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        }.getOrDefault(false)
    }

    fun buildIncomingCallNotificationCompat(
        ctx: Context,
        callerName: String,
        scenario: String,
        phrase: String,
        clipId: String,
        isRedial: Boolean,
        quietForVisibleScreen: Boolean = false,
        useAlertSoundChannel: Boolean = false,
        slotMode: String = "auto"
    ): android.app.Notification {
        val normSlotMode = normalizeSlotMode(slotMode)
        VikaCallService.ensureCallChannels(ctx)
        val fullScreenIntent = Intent(ctx, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(VikaCallService.EXTRA_SCENARIO, scenario)
            putExtra(VikaCallService.EXTRA_PHRASE, phrase.take(320))
            putExtra(VikaCallService.EXTRA_CLIP_ID, clipId.take(64))
            putExtra(VikaCallService.EXTRA_IS_REDIAL, isRedial)
            putExtra(VikaCallService.EXTRA_SLOT_MODE, normSlotMode)
        }
        val fullScreenPi = PendingIntent.getActivity(
            ctx, VikaCallService.NOTIF_ID, fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val lsPublic = CoachScheduler.loadConfig(ctx).lockscreenVisible
        if (quietForVisibleScreen) {
            val publicQuiet = androidx.core.app.NotificationCompat.Builder(ctx, VikaCallService.CHANNEL_CALL_QUIET_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle("Вызов")
                .setContentText("Активный экран")
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_SERVICE)
                .build()
            return androidx.core.app.NotificationCompat.Builder(ctx, VikaCallService.CHANNEL_CALL_QUIET_ID)
                .setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle(callerName)
                .setContentText("Входящий вызов открыт")
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(if (lsPublic) androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC else androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicQuiet)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setOngoing(true)
                .setContentIntent(fullScreenPi)
                .build()
        }

        val answerIntent = Intent(ctx, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(VikaCallService.EXTRA_SCENARIO, scenario)
            putExtra(VikaCallService.EXTRA_PHRASE, phrase.take(320))
            putExtra(VikaCallService.EXTRA_CLIP_ID, clipId.take(64))
            putExtra(VikaCallService.EXTRA_IS_REDIAL, isRedial)
            putExtra(VikaCallService.EXTRA_SLOT_MODE, normSlotMode)
            putExtra(VikaCallService.EXTRA_AUTO_ANSWER, true)
        }
        val answerPi = PendingIntent.getActivity(
            ctx, VikaCallService.NOTIF_ID + 1, answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            action = VikaCallService.ACTION_BROADCAST_DECLINE
            putExtra(VikaCallService.EXTRA_SCENARIO, scenario)
            putExtra(VikaCallService.EXTRA_PHRASE, phrase.take(320))
            putExtra(VikaCallService.EXTRA_CLIP_ID, clipId.take(64))
        }
        val declinePi = PendingIntent.getBroadcast(
            ctx, VikaCallService.NOTIF_ID + 2, declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val safeCaller = callerName.ifBlank { DEFAULT_CALLER_LABEL }
        val subtitle = if (isRedial) "Повторный вызов · ${scenarioLabelRu(scenario)}" else "Входящий вызов · ${scenarioLabelRu(scenario)}"
        val channelId = if (useAlertSoundChannel) VikaCallService.CHANNEL_CALL_ALERT_ID else VikaCallService.CHANNEL_CALL_ID

        val publicVersion = androidx.core.app.NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Входящий вызов")
            .setContentText("Разблокируйте экран")
            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_CALL)
            .build()

        val builder = androidx.core.app.NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(safeCaller)
            .setContentText(subtitle)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_MAX)
            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_CALL)
            .setVisibility(if (lsPublic) androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC else androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)

        val callerPerson = androidx.core.app.Person.Builder().setName(safeCaller).setImportant(true).build()
        val callStyleApplied = runCatching {
            builder.setStyle(androidx.core.app.NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePi, answerPi))
            true
        }.getOrDefault(false)

        if (!callStyleApplied) {
            builder.setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(phrase.ifBlank { subtitle }))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Сбросить", declinePi)
                .addAction(android.R.drawable.sym_call_incoming, "Ответить", answerPi)
        }
        return builder.build()
    }

    fun postBackgroundIncomingCallFallback(
        ctx: Context,
        scenario: String,
        phrase: String,
        clipId: String,
        isRedial: Boolean,
        slotMode: String = "auto"
    ) {
        val cfg = loadConfig(ctx)
        val norm = normalizeScenario(scenario)
        val normSlotMode = normalizeSlotMode(slotMode)
        VikaCallService.prepareIncomingState(ctx, norm, phrase, clipId, isRedial)
        val notif = buildIncomingCallNotificationCompat(
            ctx = ctx,
            callerName = cfg.effectiveCallerName(),
            scenario = norm,
            phrase = phrase,
            clipId = clipId,
            isRedial = isRedial,
            quietForVisibleScreen = false,
            useAlertSoundChannel = true,
            slotMode = normSlotMode
        )
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.notify(VikaCallService.NOTIF_ID, notif)
        }.onFailure { err ->
            TankCrashLogger.recordNonFatal(ctx, "VikaCallManager.postFallbackNotif", err)
        }
        runCatching {
            val act = Intent(ctx, IncomingCallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                putExtra(VikaCallService.EXTRA_SCENARIO, norm)
                putExtra(VikaCallService.EXTRA_PHRASE, phrase.take(320))
                putExtra(VikaCallService.EXTRA_CLIP_ID, clipId.take(64))
                putExtra(VikaCallService.EXTRA_IS_REDIAL, isRedial)
                putExtra(VikaCallService.EXTRA_SLOT_MODE, normSlotMode)
            }
            ctx.startActivity(act)
        }
    }

    fun handleBroadcastDeclineFallback(
        ctx: Context,
        scenario: String,
        phrase: String,
        clipId: String
    ) {
        if (VikaCallService.isServiceRunning) {
            runCatching {
                ctx.startService(Intent(ctx, VikaCallService::class.java).apply {
                    action = VikaCallService.ACTION_DECLINE
                })
                return
            }
        }
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancel(VikaCallService.NOTIF_ID)
        }
        val cfg = loadConfig(ctx)
        val norm = normalizeScenario(scenario)
        val resolvedPhrase = phrase.trim().ifBlank { buildOfflinePhrase(ctx, norm) }
        val scheduledAt = if (cfg.redialOnDeclineMinutes > 0) {
            scheduleFiveMinuteRedial(ctx, norm, resolvedPhrase, clipId)
        } else 0L
        if (scheduledAt > 0L) {
            CoachScheduler.postCoachNotification(
                ctx = ctx,
                notifId = VikaCallService.MISSED_NOTIF_ID,
                title = "📞 Перезвон через ${cfg.redialOnDeclineMinutes} мин",
                body = "Я не отстану, пока не закроешь шаг! Повторный звонок уже заряжен на таймер.",
                lockscreenVisible = CoachScheduler.loadConfig(ctx).lockscreenVisible,
                inboxSender = "Вика · Звонок",
                inboxBadge = "🔁 Перезвон через ${cfg.redialOnDeclineMinutes}м"
            )
        }
        VikaCallService.markEndedFromBroadcast()
    }

    fun triggerIncomingCall(
        ctx: Context,
        scenario: String = "tease",
        explicitPhrase: String = "",
        explicitClipId: String = "",
        isRedial: Boolean = false,
        fromBackground: Boolean = false,
        slotMode: String = "auto"
    ) {
        val cfg = loadConfig(ctx)
        val norm = normalizeScenario(scenario)
        val normSlotMode = normalizeSlotMode(slotMode)
        val shouldAutoPickClip = when (normSlotMode) {
            "offline_clip" -> true
            "ai" -> false
            else -> (cfg.preferVoiceClips && !cfg.ttsOnlineAiEnabled) || cfg.voiceOutputMode == "offline_only"
        }
        val clip = when {
            explicitClipId.isNotBlank() && resolveClipFile(ctx, explicitClipId) != null ->
                listClips(ctx).firstOrNull { it.id == explicitClipId }
            shouldAutoPickClip -> pickNextClip(ctx, norm)
            else -> null
        }
        val clipId = clip?.id ?: ""
        val phrase = explicitPhrase.trim().ifBlank { buildOfflinePhrase(ctx, norm) }

        VikaCallService.ensureCallChannels(ctx)
        VikaCallService.prepareIncomingState(ctx, norm, phrase, clipId, isRedial)

        // On Android 12+ (especially HyperOS 2.0), inexact background alarms may not hold FGS exemption:
        // post FullScreenIntent alert notification immediately instead of risking ForegroundServiceDidNotStartInTimeException;
        // IncomingCallActivity.onStart() upgrades cleanly to live VikaCallService from foreground.
        if (fromBackground && !canStartBackgroundForegroundService(ctx)) {
            postBackgroundIncomingCallFallback(ctx, norm, phrase, clipId, isRedial, normSlotMode)
            return
        }

        val svcIntent = Intent(ctx, VikaCallService::class.java).apply {
            action = VikaCallService.ACTION_START_INCOMING
            putExtra(VikaCallService.EXTRA_SCENARIO, norm)
            putExtra(VikaCallService.EXTRA_PHRASE, phrase)
            putExtra(VikaCallService.EXTRA_CLIP_ID, clipId)
            putExtra(VikaCallService.EXTRA_IS_REDIAL, isRedial)
            putExtra(VikaCallService.EXTRA_SLOT_MODE, normSlotMode)
        }
        try {
            ContextCompat.startForegroundService(ctx, svcIntent)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start VikaCallService: ${t.message}")
            TankCrashLogger.recordNonFatal(ctx, "VikaCallManager.triggerIncomingCall", t)
            postBackgroundIncomingCallFallback(ctx, norm, phrase, clipId, isRedial, normSlotMode)
        }
    }

    @Synchronized
    fun clearAll(ctx: Context) {
        runCatching { cancelAutoCallSlots(ctx) }
        runCatching { cancelRedial(ctx) }
        runCatching { clipsDir(ctx).deleteRecursively() }
        runCatching { videoLoopDir(ctx).deleteRecursively() }
        runCatching { videoGreetingDir(ctx).deleteRecursively() }
        lastWinningCallProvider = ""
        lastWinningCallModel = ""
        lastWinningGeminiTtsModel = ""
        SystemPrefsMigrator.clearWithLegacy(ctx, PREFS, LEGACY_PREFS)
    }
}
