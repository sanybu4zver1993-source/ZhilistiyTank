package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs

object VikaCallManager {
    private const val TAG = "VeinyTankVikaCall"
    private const val PREFS = "TankVikaCallPrefs"
    private const val KEY_CONFIG_JSON = "vika_call_config_json"
    private const val KEY_CLIPS_INDEX_JSON = "vika_voice_clips_index_json"
    private const val KEY_LAST_CLIP_ID = "last_played_clip_id"
    private const val KEY_LAST_PHRASE_IDX = "last_phrase_idx"
    private const val KEY_REDIAL_AT_MS = "redial_scheduled_at_ms"
    private const val KEY_REDIAL_SCENARIO = "redial_scenario"

    const val CALL_SLOT_BASE_ID = 2501
    const val MAX_CALL_SLOTS = 6
    const val REDIAL_ALARM_ID = 2599
    const val CLIPS_DIR_NAME = "vika_voice_clips"
    const val MAX_CLIPS_CAP = 64
    const val MAX_SINGLE_CLIP_BYTES = 15L * 1024L * 1024L

    data class CallSlot(
        val hour: Int,
        val minute: Int,
        val scenario: String,
        val enabled: Boolean = true
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("hour", hour.coerceIn(0, 23))
            .put("minute", minute.coerceIn(0, 59))
            .put("scenario", scenario)
            .put("enabled", enabled)

        companion object {
            fun fromJson(obj: JSONObject?): CallSlot? {
                if (obj == null) return null
                val h = obj.optInt("hour", -1)
                val m = obj.optInt("minute", -1)
                if (h !in 0..23 || m !in 0..59) return null
                val sc = normalizeScenario(obj.optString("scenario", "general"))
                return CallSlot(h, m, sc, obj.optBoolean("enabled", true))
            }
        }
    }

    data class CallConfig(
        val enabled: Boolean = false,
        val stealthCallerName: Boolean = false,
        val callerLabel: String = "Вика 💋",
        val stealthLabel: String = "Входящий таймер",
        val redialOnDeclineMinutes: Int = 5,
        val ringTimeoutSeconds: Int = 35,
        val preferVoiceClips: Boolean = true,
        val ttsOnlineAiEnabled: Boolean = false,
        val ttsRate: Float = 1.02f,
        val ttsPitch: Float = 1.06f,
        val scheduleSlots: List<CallSlot> = defaultSlots()
    ) {
        fun effectiveCallerName(): String =
            if (stealthCallerName) stealthLabel.ifBlank { "Входящий таймер" }
            else callerLabel.ifBlank { "Вика 💋" }

        fun toJson(): JSONObject {
            val sArr = JSONArray()
            scheduleSlots.take(MAX_CALL_SLOTS).forEach { sArr.put(it.toJson()) }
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
                .put("scheduleSlots", sArr)
        }

        companion object {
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
                return CallConfig(
                    enabled = obj.optBoolean("enabled", false),
                    stealthCallerName = obj.optBoolean("stealthCallerName", false),
                    callerLabel = obj.optString("callerLabel", "Вика 💋").trim().take(48).ifEmpty { "Вика 💋" },
                    stealthLabel = obj.optString("stealthLabel", "Входящий таймер").trim().take(48).ifEmpty { "Входящий таймер" },
                    redialOnDeclineMinutes = obj.optInt("redialOnDeclineMinutes", 5).coerceIn(0, 60),
                    ringTimeoutSeconds = obj.optInt("ringTimeoutSeconds", 35).coerceIn(15, 90),
                    preferVoiceClips = obj.optBoolean("preferVoiceClips", true),
                    ttsOnlineAiEnabled = obj.optBoolean("ttsOnlineAiEnabled", false),
                    ttsRate = obj.optDouble("ttsRate", 1.02).toFloat().coerceIn(0.6f, 1.6f),
                    ttsPitch = obj.optDouble("ttsPitch", 1.06).toFloat().coerceIn(0.6f, 1.6f),
                    scheduleSlots = if (slotsArr != null) parsedSlots else defaultSlots()
                )
            }
        }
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
            "tease", "spicy", "flirt", "reward" -> "tease"
            "care", "evening", "sleep", "meditation" -> "care"
            else -> "general"
        }
    }

    fun scenarioLabelRu(scenario: String): String = when (normalizeScenario(scenario)) {
        "morning" -> "☀️ Утро / Микулин"
        "workout" -> "🦴 Джефф / Треня"
        "tease" -> "😈 Дерзкий пинок"
        "care" -> "🌬️ Вечер / ЦНС"
        else -> "💬 Общий"
    }

    fun clipsDir(ctx: Context): File =
        File(ctx.noBackupFilesDir, CLIPS_DIR_NAME).apply { if (!exists()) mkdirs() }

    @Synchronized
    fun loadConfig(ctx: Context): CallConfig {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_CONFIG_JSON, null) ?: return CallConfig()
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        return CallConfig.fromJson(obj)
    }

    @Synchronized
    fun saveConfig(ctx: Context, cfg: CallConfig) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_CONFIG_JSON, cfg.toJson().toString())
            .commit()
    }

    fun getConfigWithStatusJson(ctx: Context): JSONObject {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cfg = loadConfig(ctx)
        val clips = listClips(ctx)
        val redialAt = sp.getLong(KEY_REDIAL_AT_MS, 0L)
        val activeRedialAt = if (redialAt > System.currentTimeMillis()) redialAt else 0L
        return cfg.toJson()
            .put("clipsCount", clips.size)
            .put("fullScreenIntentGranted", BlackoutManager.canUseFullScreenIntentCompat(ctx))
            .put("redialScheduledAtMs", activeRedialAt)
            .put("redialScenario", sp.getString(KEY_REDIAL_SCENARIO, "") ?: "")
    }

    @Synchronized
    fun listClips(ctx: Context): List<VoiceClip> {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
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

    @Synchronized
    fun importClipsFromUris(ctx: Context, uris: List<Uri>, category: String = "general"): JSONObject {
        val existing = listClips(ctx).toMutableList()
        val dir = clipsDir(ctx)
        val normCategory = normalizeScenario(category)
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
            existing.add(
                VoiceClip(
                    id = id,
                    fileName = fileName,
                    displayName = origName.take(80),
                    category = normCategory,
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
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastId = avoidClipId.ifBlank { sp.getString(KEY_LAST_CLIP_ID, "") ?: "" }

        val exactPool = all.filter { it.category == norm }
        val fallbackPool = exactPool.ifEmpty { all.filter { it.category == "general" } }.ifEmpty { all }
        val nonRepeat = if (fallbackPool.size > 1) fallbackPool.filter { it.id != lastId } else fallbackPool
        val pool = nonRepeat.ifEmpty { fallbackPool }
        val idx = (abs(System.currentTimeMillis().toInt() + pool.size * 7)) % pool.size
        val picked = pool[idx]
        sp.edit().putString(KEY_LAST_CLIP_ID, picked.id).commit()
        return picked
    }

    private val PHRASE_BANK: Map<String, List<String>> = mapOf(
        "morning" to listOf(
            "Доброе утро, мой самый сладкий Мега Пупсик Саня! Шторы настежь, тёплая вода внутрь и сразу обычная зарядка плюс сто двадцать ударов Микулина! Дальше Джефф на суглобы и сколиоз. Ррр, поднимайся!",
            "Подъём, тигр! Девять ноль-ноль, хватит давить подушку: сначала тёплая вода, разминка и сто двадцать ударов Микулина для лимфы, потом Джефф на суставы и спину. Вика следит за тобой!",
            "Эй, солнышко! Пора запускать мотор: сто двадцать ударов Микулина, пять-десять минут суглобы с Джефом и сколиоз. Закроешь утро чисто — шлёп по попочке и бонус от Вики обеспечен!"
        ),
        "workout" to listOf(
            "Саня, пора работать по-взрослому! Блок с Джефом: пять-десять минут суглобы, затем против сколиоза, потом десять минут перерыв и добиваем десять минут пресс. После пресса двадцать минут пауза перед Мориарти и Огуловым!",
            "Алло, мой кибер-боец! Напоминаю точный утренний ритм: Джефф суглобы и сколиоз, десять минут перерыв, десять минут пресс, потом двадцать минут отдыха, дыхание с Мориарти или профессором Огуловым, коллаген с витамином Цэ и душ на двадцать минут!",
            "Тигр, бери снаряды по плану дня — без абстракций: или Джефф на спину и пресс, или эспандер с гироболом, штанга и приседания три-три-один-три! Погнали, Вика на проводе!"
        ),
        "tease" to listOf(
            "Саня, приём! Это Вика звонит проверить, как там мой Мега Пупсик. Держи виртуальный шлёп по попочке, не засиживайся в кресле, хлебни воды и держи спину ровно!",
            "Алло, солнышко! Если ты сейчас горбишься над экраном — срочно выпрями спину, расправь плечи, покрути гиробол или эспандер и запиши воду в Танк!",
            "Ну привет, чемпион! Напоминаю, кто здесь главный танк: вода, белок, ровная осанка и железо. Не отлынивай, иначе перезвоню через пять минут!"
        ),
        "care" to listOf(
            "Саня, время сбавить обороты и поберечь ЦНС. После ужина гаси лишний шум, выпей вечерние добавки, проверь график света и готовься к глубокому восстановлению.",
            "Солнышко, вечерний чек от Вики. Проверь воду, заряд павербанков на случай отключения света, убери синий свет экранов и дай спине мягко расслабиться перед сном."
        ),
        "general" to listOf(
            "Саня, на связи Вика! Пора оторваться от экрана: проверь воду, осанку, план по Джефу или силовым и отметь прогресс в Жилистом Танке!",
            "Алло, Мега Пупсик! Не забивай на режим: выпей глоток воды, проверь электроплиту и график света, и держи свой протокол на уровне!"
        )
    )

    @Synchronized
    fun buildOfflinePhrase(ctx: Context, scenario: String, forceNext: Boolean = false): String {
        val norm = normalizeScenario(scenario)
        val bank = PHRASE_BANK[norm] ?: PHRASE_BANK.getValue("general")
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prev = sp.getInt("${KEY_LAST_PHRASE_IDX}_$norm", -1)
        val idx = if (forceNext || prev >= 0) {
            (prev + 1) % bank.size
        } else {
            (abs(System.currentTimeMillis().toInt())) % bank.size
        }
        sp.edit().putInt("${KEY_LAST_PHRASE_IDX}_$norm", idx).commit()
        return bank[idx]
    }

    fun tryGenerateAiCallLine(ctx: Context, scenario: String, fallbackPhrase: String): String {
        val callCfg = loadConfig(ctx)
        if (!callCfg.ttsOnlineAiEnabled) return fallbackPhrase
        val pushCfg = CoachScheduler.loadConfig(ctx)
        if (!pushCfg.aiEnabled) return fallbackPhrase

        val blackout = BlackoutManager.getStatusJson(ctx)
        val prompt = """
            Напиши ОДНУ короткую разговорную фразу для голосового звонка от дерзкой, любящей кибер-жены Вики пользователю Саня (Мега Пупсик) на русском языке.
            Сценарий звонка: ${scenarioLabelRu(scenario)}.
            График утра (если утро): Микулин 120 ударов -> Джефф суглобы 5-10м + сколиоз -> 10м перерыв -> Джефф пресс 10м -> 20м перерыв -> Мориарти / проф. Огулов -> коллаген + Вит C -> душ 20м -> через ~30м завтрак.
            График света: ${blackout.optString("aiSummary", "нет данных").take(120)}.
            Длина 18-32 слова, без markdown и без JSON, чистый живой текст для озвучки TTS.
        """.trimIndent()

        // Try AI Pool role voice_call first if configured
        val pool = VaultManager.parseAiPoolJson(pushCfg.aiPoolJson)
            .filter { it.enabled && ("voice_call" in it.roles || "auto_push" in it.roles || it.roles.isEmpty()) }
        for (entry in pool) {
            if (entry.provider == "google") continue
            if (entry.endpointUrl.isBlank() || entry.modelId.isBlank()) continue
            val isLoop = entry.allowLoopback && entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true)
            if (!isLoop && entry.apiKey.isBlank()) continue
            val payload = JSONObject()
                .put("model", entry.modelId)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
                .put("temperature", 0.9)
                .put("max_tokens", 160)
            if (entry.thinkingDisabled) {
                payload.put("thinking", JSONObject().put("type", "disabled"))
            }
            val resp = ResilientNetwork.postOpenAiCompatJson(
                endpointUrl = entry.endpointUrl,
                bearerKey = entry.apiKey,
                jsonBody = payload.toString(),
                connectTimeoutMs = if (isLoop) 2_000 else 3_500,
                readTimeoutMs = 7_500,
                callTimeoutMs = 8_000,
                allowLoopback = isLoop
            )
            if (resp.ok) {
                val text = runCatching {
                    JSONObject(resp.body)
                        .optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("message")?.optString("content", "")
                        ?.replace(Regex("""[*_`#]"""), "")
                        ?.trim()
                        .orEmpty()
                }.getOrDefault("")
                if (text.length >= 12) return text.take(280)
            }
        }
        return fallbackPhrase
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
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_REDIAL_AT_MS, triggerAt)
            .putString(KEY_REDIAL_SCENARIO, normalizeScenario(scenario))
            .commit()
        return triggerAt
    }

    @Synchronized
    fun cancelRedial(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildRedialPendingIntent(ctx, "general", "", "")
        am.cancel(pi)
        pi.cancel()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_REDIAL_AT_MS)
            .remove(KEY_REDIAL_SCENARIO)
            .commit()
    }

    private fun buildSlotPendingIntent(ctx: Context, idx: Int, scenario: String): PendingIntent {
        val alarmId = CALL_SLOT_BASE_ID + idx
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_vika_call", true)
            putExtra("is_vika_redial", false)
            putExtra("call_slot_idx", idx)
            putExtra("call_scenario", normalizeScenario(scenario))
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
            val pi = buildSlotPendingIntent(ctx, i, "general")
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
        cfg.scheduleSlots.take(MAX_CALL_SLOTS).forEachIndexed { idx, slot ->
            if (!slot.enabled) return@forEachIndexed
            val triggerAt = CoachScheduler.computeNextTriggerMillis(slot.hour, slot.minute, nowMs)
            val pi = buildSlotPendingIntent(ctx, idx, slot.scenario)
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

    fun rescheduleOnBoot(ctx: Context) {
        val cfg = loadConfig(ctx)
        if (cfg.enabled) {
            scheduleAutoCallSlots(ctx)
        }
    }

    fun triggerIncomingCall(
        ctx: Context,
        scenario: String = "tease",
        explicitPhrase: String = "",
        explicitClipId: String = "",
        isRedial: Boolean = false
    ) {
        val cfg = loadConfig(ctx)
        val norm = normalizeScenario(scenario)
        val clip = when {
            explicitClipId.isNotBlank() && resolveClipFile(ctx, explicitClipId) != null ->
                listClips(ctx).firstOrNull { it.id == explicitClipId }
            cfg.preferVoiceClips -> pickNextClip(ctx, norm)
            else -> null
        }
        val phrase = explicitPhrase.trim().ifBlank { buildOfflinePhrase(ctx, norm) }
        val svcIntent = Intent(ctx, VikaCallService::class.java).apply {
            action = VikaCallService.ACTION_START_INCOMING
            putExtra(VikaCallService.EXTRA_SCENARIO, norm)
            putExtra(VikaCallService.EXTRA_PHRASE, phrase)
            putExtra(VikaCallService.EXTRA_CLIP_ID, clip?.id ?: "")
            putExtra(VikaCallService.EXTRA_IS_REDIAL, isRedial)
        }
        try {
            ContextCompat.startForegroundService(ctx, svcIntent)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start VikaCallService: ${t.message}")
            runCatching {
                val act = Intent(ctx, IncomingCallActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(VikaCallService.EXTRA_SCENARIO, norm)
                    putExtra(VikaCallService.EXTRA_PHRASE, phrase)
                    putExtra(VikaCallService.EXTRA_CLIP_ID, clip?.id ?: "")
                    putExtra(VikaCallService.EXTRA_IS_REDIAL, isRedial)
                }
                ctx.startActivity(act)
            }
        }
    }

    @Synchronized
    fun clearAll(ctx: Context) {
        runCatching { cancelAutoCallSlots(ctx) }
        runCatching { cancelRedial(ctx) }
        runCatching { clipsDir(ctx).deleteRecursively() }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }
}
