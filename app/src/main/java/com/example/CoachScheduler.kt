package com.example

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.media.AudioAttributes
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.KeyStore
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.abs

object CoachScheduler {
    private const val TAG = "ReminderScheduler"
    private const val PREFS = "reminder_sync_state"
    private const val LEGACY_PREFS = "TankCoachPushPrefs"
    private const val KEY_BLOB_B64 = "enc_config_blob"
    private const val KEY_IV_B64 = "enc_config_iv"
    private const val KEY_PLAIN_TEST_ONLY = "robolectric_fallback_config"
    private const val KEYSTORE_ALIAS = "VeinyTankCoachPushKeyV1"
    private const val GCM_AAD = "VeinyTankCoachConfigV1"

    const val CHANNEL_ID = "daily_sync_v4"
    const val CHANNEL_BLACKOUT_ID = "power_schedule_v4"
    private val LEGACY_CHANNEL_IDS = listOf("tank_coach_v2", "tank_blackout_v2", "tank_coach_v3", "tank_blackout_v3")
    const val ACTION_COACH_PUSH_POSTED = "com.veinytank.app.ACTION_COACH_PUSH_POSTED"
    const val ACTION_INLINE_REPLY = "com.veinytank.app.ACTION_COACH_INLINE_REPLY"
    const val KEY_TEXT_REPLY = "key_coach_text_reply"
    const val EXTRA_NOTIF_ID = "orig_notif_id"
    const val EXTRA_ORIG_TITLE = "orig_title"
    const val EXTRA_ORIG_BODY = "orig_body"
    const val EXTRA_ORIG_SENDER = "orig_sender"
    const val EXTRA_ORIG_REWARD_ID = "orig_reward_id"
    const val EXTRA_ORIG_IS_VIDEO = "orig_is_video"
    const val EXTRA_LOCKSCREEN_VISIBLE = "orig_lockscreen_visible"
    const val BASE_ALARM_ID = 2101
    const val CUSTOM_ALARM_BASE_ID = 2131
    const val MAX_CUSTOM_ALARMS = 3
    const val BLACKOUT_ALARM_BASE_ID = 2301
    const val BLACKOUT_NOTIF_BASE_ID = 2320
    const val MAX_BLACKOUT_ALARMS = 12
    const val REWARD_ALARM_ID = 2401
    const val LIMIT_NOTIF_ID = 2198
    private const val PREF_LAST_LIMIT_ALERT_MS = "last_limit_alert_ms"
    private const val PREF_PENDING_CHAT_MSGS = "pending_chat_msgs_json"
    private const val PREF_WARNED_BLACKOUT_KEYS = "warned_blackout_keys_json"
    private const val PREF_REWARD_CATALOG = "reward_photos_catalog_json"
    private const val PREF_LAST_REWARD_ID = "last_reward_photo_id"
    private const val PREF_LAST_REWARD_MS = "last_reward_push_ms"
    private const val PREF_SHOWN_REWARD_IDS = "shown_reward_ids_json"
    private const val LIMIT_ALERT_COOLDOWN_MS = 10 * 60 * 1000L

    private const val PRIORITY_REWARD = 1
    private const val PRIORITY_COACH = 2
    private const val PRIORITY_BLACKOUT = 3

    @Volatile
    private var lastSoundPostedElapsedMs: Long = 0L

    @Volatile
    private var lastSoundPriority: Int = 0

    @Volatile
    internal var testForceNotificationsDisabled: Boolean = false

    data class BlackoutScheduleStatus(
        val scheduledCount: Int,
        val allExact: Boolean
    )

    data class RewardAlarmScheduleResult(
        val scheduled: Boolean,
        val exact: Boolean
    )

    data class QuickReplyTurn(
        val sender: String,
        val text: String,
        val isUser: Boolean,
        val ts: Long = System.currentTimeMillis()
    )

    private val quickReplyThreads = LinkedHashMap<Int, MutableList<QuickReplyTurn>>()

    // Verified Dec 2026 free-tier fast-to-smart cascade
    val AUTONOMOUS_MODEL_CASCADE = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite-preview",
        "gemini-flash-lite-latest",
        "gemma-4-26b-a4b-it",
        "gemini-3.5-flash",
        "gemini-3.6-flash",
        "gemma-4-31b-it"
    )

    data class Checkpoint(
        val index: Int,
        val hour: Int,
        val minute: Int,
        val code: String,
        val defaultTitle: String,
        val focusPrompt: String
    )

    fun compactNotificationTitle(rawTitle: String, maxChars: Int = 30): String {
        val clean = rawTitle.replace(Regex("""\s+"""), " ").trim()
        if (clean.length <= maxChars) return clean
        val slice = clean.substring(0, maxChars)
        val lastSpace = slice.lastIndexOf(' ')
        var cut = if (lastSpace >= maxChars / 2) slice.substring(0, lastSpace).trimEnd() else slice.trimEnd()
        // Avoid leaving a dangling high surrogate if truncation landed mid-emoji
        if (cut.isNotEmpty() && Character.isHighSurrogate(cut.last())) {
            cut = cut.dropLast(1)
        }
        return cut.trimEnd(',', '.', ':', '-', '·').ifBlank { clean.take(maxChars) }
    }

    val DAILY_CHECKPOINTS = listOf(
        Checkpoint(0, 9, 0, "wake", "⏰ Подъём 09:00 · Микулин", "09:00 ПОДЪЁМ: вставай, открой шторы, выпей тёплой воды и сразу сделай обычную зарядку со 120 ударами Микулина"),
        Checkpoint(1, 9, 20, "warmup", "🦴 Суглобы и пресс (09:20)", "09:20 БЛОК С ДЖЕФОМ: 5–10 мин суглобы с Джефом + ~10 мин против сколиоза с Джефом -> 10 мин перерыв -> 10 мин пресс с Джефом"),
        Checkpoint(2, 9, 50, "breath_shower", "🌬️ Дыхание и душ (09:50)", "09:50 ДЫХАНИЕ И КОЛЛАГЕН: сделай 20 мин перерыв после пресса -> дыхание и медитация (Мориарти) -> сразу коллаген натощак + Вит C -> душ 20 мин"),
        Checkpoint(3, 10, 20, "breakfast", "🍳 Завтрак · 10:20", "10:20 ЗАВТРАК: ~30 минут после коллагена + Вит C прошли (душ 20 мин позади) — плотный белковый завтрак + утренние витамины и вода"),
        Checkpoint(4, 13, 0, "lunch_walk", "🍗 Обед и ходьба (13:00)", "13:00 ОБЕД И ДВИЖЕНИЕ: сбалансированный обед и 10–15 минут ходьбы для разгона крови"),
        Checkpoint(5, 15, 0, "workout", "🏋️ Тренировка · 15:00", "15:00 ТРЕНИРОВКА ДНЯ: конкретно назови снаряд и работу по дню недели и досье (эспандер+гиробол / приседания 3-3-1-3 / штанга/гантели/отжимания)"),
        Checkpoint(6, 19, 30, "dinner", "🥗 Ужин (19:30)", "19:30 УЖИН: лёгкий ужин за 3 часа до сна без тяжёлого жира и лишнего сахара"),
        Checkpoint(7, 21, 0, "evening_care", "💆 Вечерний режим (21:00)", "21:00 ВЕЧЕРНИЙ РЕЖИМ: вечерний уход, расслабление ЦНС и вечерние добавки"),
        Checkpoint(8, 23, 0, "sleep", "🛌 Отбой (23:00)", "23:00 ОТБОЙ: выключай экраны, гигиена и глубокий сон для восстановления ЦНС")
    )

    val SPARSE_CHECKPOINT_INDICES = setOf(1, 3, 5, 6, 7)

    data class PushConfig(
        val enabled: Boolean = false,
        val aiEnabled: Boolean = true,
        val style: String = "cheeky_wife",
        val scheduleMode: String = "full_day",
        val lockscreenVisible: Boolean = false,
        val langCode: String = "ru",
        val trainerKey: String = "",
        val trainerBackupKey: String = "",
        val trainerCustomUrl: String = "",
        val trainerCustomKey: String = "",
        val trainerCustomModel: String = "",
        val visionKey: String = "",
        val visionBackupKey: String = "",
        val visionCustomUrl: String = "",
        val visionCustomKey: String = "",
        val nextDnsHost: String = ResilientNetwork.DEFAULT_NEXTDNS_HOST,
        val dossierSummary: String = "",
        val workoutPlanSummary: String = "",
        val suppsSummary: String = "",
        val liveStateDay: String = "",
        val liveStateSummary: String = "",
        val customExercisesSummary: String = "",
        val localFullDossier: String = "",
        val dailyCommentDay: String = "",
        val dailyCommentText: String = "",
        val dailyCommentTags: String = "",
        val skipCompletedCheckpoints: Boolean = true,
        val aiPoolJson: String = "[]",
        val rewardSendCaptionToAi: Boolean = true,
        val hideMediaPreviewInNotif: Boolean = false,
        val flagSecureEnabled: Boolean = true
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("enabled", enabled)
            .put("aiEnabled", aiEnabled)
            .put("style", style)
            .put("scheduleMode", scheduleMode)
            .put("lockscreenVisible", lockscreenVisible)
            .put("langCode", langCode)
            .put("trainerKey", trainerKey)
            .put("trainerBackupKey", trainerBackupKey)
            .put("trainerCustomUrl", trainerCustomUrl)
            .put("trainerCustomKey", trainerCustomKey)
            .put("trainerCustomModel", trainerCustomModel)
            .put("visionKey", visionKey)
            .put("visionBackupKey", visionBackupKey)
            .put("visionCustomUrl", visionCustomUrl)
            .put("visionCustomKey", visionCustomKey)
            .put("nextDnsHost", nextDnsHost)
            .put("dossierSummary", dossierSummary)
            .put("workoutPlanSummary", workoutPlanSummary)
            .put("suppsSummary", suppsSummary)
            .put("liveStateDay", liveStateDay)
            .put("liveStateSummary", liveStateSummary)
            .put("customExercisesSummary", customExercisesSummary)
            .put("localFullDossier", localFullDossier)
            .put("dailyCommentDay", dailyCommentDay)
            .put("dailyCommentText", dailyCommentText)
            .put("dailyCommentTags", dailyCommentTags)
            .put("skipCompletedCheckpoints", skipCompletedCheckpoints)
            .put("aiPoolJson", aiPoolJson)
            .put("rewardSendCaptionToAi", rewardSendCaptionToAi)
            .put("hideMediaPreviewInNotif", hideMediaPreviewInNotif)
            .put("flagSecureEnabled", flagSecureEnabled)

        companion object {
            fun fromJson(obj: JSONObject?): PushConfig {
                if (obj == null) return PushConfig()
                val rawMode = obj.optString("scheduleMode", "full_day").ifBlank { "full_day" }
                return PushConfig(
                    enabled = obj.optBoolean("enabled", false),
                    aiEnabled = obj.optBoolean("aiEnabled", true),
                    style = obj.optString("style", "cheeky_wife").ifBlank { "cheeky_wife" },
                    scheduleMode = if (rawMode == "sparse_3h") "sparse_3h" else "full_day",
                    lockscreenVisible = obj.optBoolean("lockscreenVisible", false),
                    langCode = obj.optString("langCode", "ru").ifBlank { "ru" }.take(16),
                    trainerKey = obj.optString("trainerKey", "").trim(),
                    trainerBackupKey = obj.optString("trainerBackupKey", "").trim(),
                    trainerCustomUrl = obj.optString("trainerCustomUrl", "").trim().take(320),
                    trainerCustomKey = obj.optString("trainerCustomKey", "").trim(),
                    trainerCustomModel = obj.optString("trainerCustomModel", "").trim().take(120),
                    visionKey = obj.optString("visionKey", "").trim(),
                    visionBackupKey = obj.optString("visionBackupKey", "").trim(),
                    visionCustomUrl = obj.optString("visionCustomUrl", "").trim().take(320),
                    visionCustomKey = obj.optString("visionCustomKey", "").trim(),
                    nextDnsHost = obj.optString("nextDnsHost", ResilientNetwork.DEFAULT_NEXTDNS_HOST).trim(),
                    dossierSummary = obj.optString("dossierSummary", "").take(1200),
                    workoutPlanSummary = obj.optString("workoutPlanSummary", "").take(1800),
                    suppsSummary = obj.optString("suppsSummary", "").take(400),
                    liveStateDay = obj.optString("liveStateDay", "").take(20),
                    liveStateSummary = obj.optString("liveStateSummary", "").take(1800),
                    customExercisesSummary = obj.optString("customExercisesSummary", "").take(900),
                    localFullDossier = obj.optString("localFullDossier", "").take(2600),
                    dailyCommentDay = obj.optString("dailyCommentDay", "").take(20),
                    dailyCommentText = obj.optString("dailyCommentText", "").take(1500),
                    dailyCommentTags = obj.optString("dailyCommentTags", "").take(250),
                    skipCompletedCheckpoints = obj.optBoolean("skipCompletedCheckpoints", true),
                    aiPoolJson = obj.optString("aiPoolJson", "[]").ifBlank { "[]" },
                    rewardSendCaptionToAi = obj.optBoolean("rewardSendCaptionToAi", true),
                    hideMediaPreviewInNotif = obj.optBoolean("hideMediaPreviewInNotif", false),
                    flagSecureEnabled = obj.optBoolean("flagSecureEnabled", true)
                )
            }
        }
    }

    private fun isRobolectricRuntime(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private fun getOrCreateKeystoreSecretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    @Synchronized
    fun saveConfig(ctx: Context, cfg: PushConfig) {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val rawBytes = cfg.toJson().toString().toByteArray(Charsets.UTF_8)
        try {
            val key = getOrCreateKeystoreSecretKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(GCM_AAD.toByteArray(Charsets.UTF_8))
            val encrypted = cipher.doFinal(rawBytes)
            sp.edit()
                .putString(KEY_BLOB_B64, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(KEY_IV_B64, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .remove(KEY_PLAIN_TEST_ONLY)
                .commit()
        } catch (t: Throwable) {
            if (isRobolectricRuntime()) {
                sp.edit()
                    .putString(KEY_PLAIN_TEST_ONLY, Base64.encodeToString(rawBytes, Base64.NO_WRAP))
                    .commit()
            } else {
                Log.w(TAG, "KeyStore encryption unavailable: ${t.message}")
            }
        }
    }

    @Synchronized
    fun loadConfig(ctx: Context): PushConfig {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val blobB64 = sp.getString(KEY_BLOB_B64, null)
        val ivB64 = sp.getString(KEY_IV_B64, null)
        if (!blobB64.isNullOrBlank() && !ivB64.isNullOrBlank()) {
            try {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val key = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
                if (key != null) {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
                    cipher.updateAAD(GCM_AAD.toByteArray(Charsets.UTF_8))
                    val decrypted = cipher.doFinal(Base64.decode(blobB64, Base64.NO_WRAP))
                    return PushConfig.fromJson(JSONObject(String(decrypted, Charsets.UTF_8)))
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to decrypt coach config: ${t.message}")
            }
        }
        if (isRobolectricRuntime()) {
            val testB64 = sp.getString(KEY_PLAIN_TEST_ONLY, null)
            if (!testB64.isNullOrBlank()) {
                return runCatching {
                    val jsonStr = String(Base64.decode(testB64, Base64.NO_WRAP), Charsets.UTF_8)
                    PushConfig.fromJson(JSONObject(jsonStr))
                }.getOrDefault(PushConfig())
            }
        }
        return PushConfig()
    }

    @Synchronized
    fun clearAll(ctx: Context) {
        cancelAllAlarms(ctx)
        cancelBlackoutWarnings(ctx)
        cancelRewardPhotoAlarm(ctx)
        SystemPrefsMigrator.clearWithLegacy(ctx, PREFS, LEGACY_PREFS)
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(KEYSTORE_ALIAS)) {
                ks.deleteEntry(KEYSTORE_ALIAS)
            }
        }
    }

    fun computeNextTriggerMillis(
        hour: Int,
        minute: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis + 5_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun buildAlarmPendingIntent(ctx: Context, cp: Checkpoint): PendingIntent {
        val alarmId = BASE_ALARM_ID + cp.index
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_coach_push", true)
            putExtra("checkpoint_idx", cp.index)
            putExtra("checkpoint_code", cp.code)
            putExtra("notif_id", alarmId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleCheckpoint(ctx: Context, cp: Checkpoint, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildAlarmPendingIntent(ctx, cp)
        val triggerAt = computeNextTriggerMillis(cp.hour, cp.minute, nowMillis)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                    true
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                    false
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                true
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied, using inexact allowWhileIdle: ${e.message}")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            false
        }
    }

    fun checkpointsForMode(scheduleMode: String): List<Checkpoint> =
        if (scheduleMode == "sparse_3h") {
            DAILY_CHECKPOINTS.filter { it.index in SPARSE_CHECKPOINT_INDICES }
        } else {
            DAILY_CHECKPOINTS
        }

    fun scheduleAllCheckpoints(
        ctx: Context,
        scheduleMode: String = loadConfig(ctx).scheduleMode,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        cancelAllAlarms(ctx)
        var exactOk = true
        for (cp in checkpointsForMode(scheduleMode)) {
            if (!scheduleCheckpoint(ctx, cp, nowMillis)) {
                exactOk = false
            }
        }
        val cfg = loadConfig(ctx)
        if (cfg.enabled) {
            for ((slotIdx, slot) in extractCustomAlarmSlots(cfg).withIndex()) {
                if (!scheduleCustomSlot(ctx, slotIdx, slot.first, slot.second, slot.third, nowMillis)) {
                    exactOk = false
                }
            }
        }
        return exactOk
    }

    private fun buildCustomAlarmPendingIntent(
        ctx: Context,
        slotIdx: Int,
        label: String,
        hhmm: String
    ): PendingIntent {
        val alarmId = CUSTOM_ALARM_BASE_ID + slotIdx
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_coach_push", true)
            putExtra("is_custom_schedule_push", true)
            putExtra("custom_slot_idx", slotIdx)
            putExtra("custom_label", label)
            putExtra("custom_hhmm", hhmm)
            putExtra("notif_id", alarmId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleCustomSlot(
        ctx: Context,
        slotIdx: Int,
        hour: Int,
        minute: Int,
        label: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (slotIdx !in 0 until MAX_CUSTOM_ALARMS) return false
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val hhmm = String.format("%02d:%02d", hour, minute)
        val pi = buildCustomAlarmPendingIntent(ctx, slotIdx, label, hhmm)
        val triggerAt = computeNextTriggerMillis(hour, minute, nowMillis)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                    true
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                    false
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                true
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Custom exact alarm denied, using inexact allowWhileIdle: ${e.message}")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            false
        }
    }

    fun cancelAllAlarms(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (cp in DAILY_CHECKPOINTS) {
            val pi = buildAlarmPendingIntent(ctx, cp)
            am.cancel(pi)
            pi.cancel()
        }
        for (slotIdx in 0 until MAX_CUSTOM_ALARMS) {
            val pi = buildCustomAlarmPendingIntent(ctx, slotIdx, "", "")
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun buildBlackoutWarningPendingIntent(
        ctx: Context,
        alarmSlot: Int,
        startMs: Long,
        endMs: Long,
        offsetMinutes: Int
    ): PendingIntent {
        val alarmId = BLACKOUT_ALARM_BASE_ID + alarmSlot
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_coach_push", true)
            putExtra("is_blackout_warning", true)
            putExtra("blackout_start_ms", startMs)
            putExtra("blackout_end_ms", endMs)
            putExtra("blackout_offset_min", offsetMinutes)
            putExtra("notif_id", alarmId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelBlackoutWarnings(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (slot in 0 until MAX_BLACKOUT_ALARMS) {
            val pi = buildBlackoutWarningPendingIntent(ctx, slot, 0L, 0L, 60)
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun hasWarnedBlackoutKey(ctx: Context, key: String): Boolean {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val arr = runCatching { JSONArray(sp.getString(PREF_WARNED_BLACKOUT_KEYS, "[]") ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) {
            if (arr.optString(i) == key) return true
        }
        return false
    }

    @Synchronized
    private fun markWarnedBlackoutKey(ctx: Context, key: String) {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val arr = runCatching { JSONArray(sp.getString(PREF_WARNED_BLACKOUT_KEYS, "[]") ?: "[]") }.getOrDefault(JSONArray())
        val keep = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)
            if (v.isNotBlank() && v != key) keep.add(v)
        }
        keep.add(key)
        val trimmed = keep.takeLast(24)
        val nextArr = JSONArray()
        trimmed.forEach { nextArr.put(it) }
        sp.edit().putString(PREF_WARNED_BLACKOUT_KEYS, nextArr.toString()).commit()
    }

    fun computeBlackoutNotificationId(startMs: Long, offsetMinutes: Int): Int {
        val quarterHourBucket = abs(startMs / 900_000L)
        val offsetBucket = if (offsetMinutes <= 35) 1L else 0L
        return BLACKOUT_NOTIF_BASE_ID + (((quarterHourBucket * 2L + offsetBucket) % 200L).toInt())
    }

    fun scheduleBlackoutWarningsDetailed(ctx: Context, nowMillis: Long = System.currentTimeMillis()): BlackoutScheduleStatus {
        cancelBlackoutWarnings(ctx)
        val st = BlackoutManager.getStatusJson(ctx, nowMillis)
        val arr = st.optJSONArray("intervals") ?: return BlackoutScheduleStatus(0, true)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        var scheduledCount = 0
        var allExact = true
        var alarmSlot = 0
        var catchUpDispatched = false

        for (i in 0 until minOf(arr.length(), MAX_BLACKOUT_ALARMS / 2)) {
            val obj = arr.optJSONObject(i) ?: continue
            val startMs = obj.optLong("startMs", 0L)
            val endMs = obj.optLong("endMs", 0L)
            if (startMs <= nowMillis || endMs <= startMs) continue

            val calStartCheck = Calendar.getInstance().apply { timeInMillis = startMs }
            val isMorningOutage = calStartCheck.get(Calendar.HOUR_OF_DAY) < 12
            val earlyOffset = if (isMorningOutage) 75 else 60

            val minsUntil = ((startMs - nowMillis) / 60_000L).toInt()
            // Immediate non-duplicate alert if user just pasted schedule and power drops soon
            if (!catchUpDispatched && minsUntil in 2..80 && (minsUntil <= 65 || isMorningOutage)) {
                val bucket = if (minsUntil <= 35) 30 else earlyOffset
                val dedupKey = "${startMs}_$bucket"
                if (!hasWarnedBlackoutKey(ctx, dedupKey)) {
                    dispatchBlackoutWarningAlarm(ctx, startMs, endMs, minsUntil, nowMillis)
                    markWarnedBlackoutKey(ctx, dedupKey)
                    catchUpDispatched = true
                }
            }

            for (offsetMin in listOf(earlyOffset, 30)) {
                if (alarmSlot >= MAX_BLACKOUT_ALARMS) break
                val triggerAt = startMs - offsetMin * 60_000L
                if (triggerAt > nowMillis + 15_000L) {
                    val pi = buildBlackoutWarningPendingIntent(ctx, alarmSlot, startMs, endMs, offsetMin)
                    var exactAttempted = false
                    val armed = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                            exactAttempted = true
                            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                            true
                        } else {
                            exactAttempted = false
                            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                            true
                        }
                    } catch (sec: SecurityException) {
                        Log.w(TAG, "Exact alarm denied for blackout warning, trying inexact: ${sec.message}")
                        exactAttempted = false
                        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }.isSuccess
                    } catch (t: Throwable) {
                        Log.w(TAG, "Blackout warning schedule failed: ${t.message}")
                        exactAttempted = false
                        false
                    }
                    if (armed) {
                        scheduledCount++
                        if (!exactAttempted) allExact = false
                    } else {
                        allExact = false
                    }
                    alarmSlot++
                }
            }
        }
        return BlackoutScheduleStatus(scheduledCount = scheduledCount, allExact = allExact)
    }

    fun scheduleBlackoutWarnings(ctx: Context, nowMillis: Long = System.currentTimeMillis()): Int =
        scheduleBlackoutWarningsDetailed(ctx, nowMillis).scheduledCount

    fun dispatchBlackoutWarningAlarm(
        ctx: Context,
        startMs: Long,
        endMs: Long,
        offsetMinutes: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cfg = loadConfig(ctx)
        val calStart = Calendar.getInstance().apply { timeInMillis = startMs }
        val calEnd = Calendar.getInstance().apply { timeInMillis = endMs }
        val startStr = String.format("%02d:%02d", calStart.get(Calendar.HOUR_OF_DAY), calStart.get(Calendar.MINUTE))
        val endStr = String.format("%02d:%02d", calEnd.get(Calendar.HOUR_OF_DAY), calEnd.get(Calendar.MINUTE))

        val isMorningStart = calStart.get(Calendar.HOUR_OF_DAY) < 12
        val bucket = if (offsetMinutes <= 35) 30 else if (isMorningStart) 75 else 60
        markWarnedBlackoutKey(ctx, "${startMs}_$bucket")

        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val dow = nowCal.get(Calendar.DAY_OF_WEEK)
        val todayTask = weekdayWorkoutTask(dow, cfg.workoutPlanSummary)
        val gearHint = extractDossierGearHint(cfg)

        val timeWord = if (offsetMinutes in 55..65) {
            "примерно через час (в $startStr)"
        } else {
            "через $offsetMinutes мин (в $startStr)"
        }
        val title = when {
            offsetMinutes <= 35 -> "🚨 Свет через $offsetMinutes мин!"
            offsetMinutes in 55..65 -> "⚡ Через час отключение"
            else -> "⚡ Через $offsetMinutes мин свет"
        }
        val stoveTip = "У тебя электроплита — если нужно сварить кашу, подогреть еду, зарядить Redmi/Chromebook и павербанки, делай это ПРЯМО СЕЙЧАС! Не забудь налить воды."
        val planPart = "По режиму на ${dayAbbrev(dow)}: $todayTask" + (if (gearHint.isNotBlank()) " · Снаряды: $gearHint" else "")
        val body = when (cfg.style) {
            "strict_coach" -> "Саня, свет отключат $timeWord до $endStr. $stoveTip $planPart."
            "calm_med" -> "Саня, внимание: плановое отключение $timeWord (окно $startStr–$endStr). $stoveTip $planPart."
            else -> "Саня, тигр! ⚡ Свет рубят $timeWord (до $endStr)! $stoveTip $planPart 😈🚨"
        }

        val notifId = computeBlackoutNotificationId(startMs, offsetMinutes)
        postCoachNotification(
            ctx = ctx,
            notifId = notifId,
            title = title,
            body = body,
            lockscreenVisible = cfg.lockscreenVisible,
            useBlackoutSound = true,
            inboxSender = "Вика · Свет ⚡",
            inboxBadge = "⚡ Отключение $startStr–$endStr"
        )
    }

    fun rescheduleOnBootIfEnabled(ctx: Context) {
        val cfg = loadConfig(ctx)
        scheduleBlackoutWarnings(ctx)
        if (!cfg.enabled) return
        scheduleAllCheckpoints(ctx, cfg.scheduleMode)
    }

    fun ensureCoachChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        for (oldId in LEGACY_CHANNEL_IDS) {
            runCatching { nm.deleteNotificationChannel(oldId) }
        }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val soundUri = Uri.parse("android.resource://${ctx.packageName}/raw/tank_chime")
        val ch = NotificationChannel(CHANNEL_ID, "Системные напоминания", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Напоминания по дневному режиму, воде и восстановлению"
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 90L, 70L, 120L)
            enableLights(true)
            lightColor = Color.parseColor("#03DAC6")
            setSound(soundUri, audioAttrs)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(ch)

        val blackoutSoundUri = Uri.parse("android.resource://${ctx.packageName}/raw/tank_blackout_alert")
        val bch = NotificationChannel(CHANNEL_BLACKOUT_ID, "График отключений", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Уведомления о плановых и текущих отключениях электроэнергии"
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 120L, 80L, 150L, 80L, 200L)
            enableLights(true)
            lightColor = Color.parseColor("#FFB300")
            setSound(blackoutSoundUri, audioAttrs)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(bch)
    }

    internal fun createCircularBitmap(src: Bitmap, targetSizePx: Int = 192): Bitmap {
        val size = minOf(src.width, src.height).coerceAtLeast(1)
        val xOffset = (src.width - size) / 2
        val yOffset = (src.height - size) / 2
        val squared = Bitmap.createBitmap(src, xOffset, yOffset, size, size)
        val scaled = if (size != targetSizePx) {
            Bitmap.createScaledBitmap(squared, targetSizePx, targetSizePx, true).also {
                if (it !== squared) squared.recycle()
            }
        } else {
            squared
        }
        val output = Bitmap.createBitmap(targetSizePx, targetSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = Rect(0, 0, targetSizePx, targetSizePx)
        canvas.drawARGB(0, 0, 0, 0)
        canvas.drawCircle(targetSizePx / 2f, targetSizePx / 2f, targetSizePx / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(scaled, rect, rect, paint)
        if (scaled !== src) scaled.recycle()
        return output
    }

    internal fun loadCircularCoachAvatar(ctx: Context): Bitmap? {
        return runCatching {
            val customRaw = VaultGalleryManager.loadCoachAvatarBitmap(ctx)
            val raw = customRaw ?: BitmapFactory.decodeResource(ctx.resources, R.drawable.img_avatar_trainer)
                ?: return null
            val circular = createCircularBitmap(raw, 192)
            if (circular !== raw) raw.recycle()
            circular
        }.getOrNull()
    }

    @Synchronized
    fun recordSentPushToInbox(
        ctx: Context,
        notifId: Int,
        sender: String,
        title: String,
        body: String,
        badge: String,
        nowMillis: Long = System.currentTimeMillis(),
        photoId: String = ""
    ) {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val arr = runCatching { JSONArray(sp.getString(PREF_PENDING_CHAT_MSGS, "[]") ?: "[]") }.getOrDefault(JSONArray())
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val dayStr = String.format(
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val timeStr = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val uniqueId = "nat_${notifId}_${nowMillis}"
        val obj = JSONObject()
            .put("id", uniqueId)
            .put("notifId", notifId)
            .put("sender", sender.ifBlank { "Вика · Пуш" })
            .put("title", title.trim())
            .put("body", body.trim())
            .put("badge", badge.trim())
            .put("day", dayStr)
            .put("time", timeStr)
            .put("ts", nowMillis)
        if (photoId.isNotBlank()) {
            obj.put("photoId", photoId.trim())
        }

        val list = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { list.add(it) }
        }
        list.add(obj)
        val capped = list.takeLast(30)
        val nextArr = JSONArray()
        capped.forEach { nextArr.put(it) }
        sp.edit().putString(PREF_PENDING_CHAT_MSGS, nextArr.toString()).commit()
    }

    @Synchronized
    fun popPendingChatMessages(ctx: Context): JSONArray {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val arr = runCatching { JSONArray(sp.getString(PREF_PENDING_CHAT_MSGS, "[]") ?: "[]") }.getOrDefault(JSONArray())
        if (arr.length() > 0) {
            sp.edit().remove(PREF_PENDING_CHAT_MSGS).commit()
        }
        return arr
    }

    fun canPostOsNotifications(ctx: Context): Boolean {
        if (testForceNotificationsDisabled) return false
        val enabledByOs = runCatching { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }.getOrDefault(true)
        if (!enabledByOs) return false
        if (!isRobolectricRuntime() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    @Synchronized
    internal fun getQuickReplyThread(notifId: Int): List<QuickReplyTurn> {
        return quickReplyThreads[notifId]?.toList().orEmpty()
    }

    @Synchronized
    private fun appendQuickReplyTurn(notifId: Int, turn: QuickReplyTurn): List<QuickReplyTurn> {
        val list = quickReplyThreads.getOrPut(notifId) { mutableListOf() }
        list.add(turn)
        if (list.size > 10) {
            while (list.size > 10) list.removeAt(0)
        }
        if (quickReplyThreads.size > 12) {
            val oldestKey = quickReplyThreads.keys.firstOrNull()
            if (oldestKey != null && oldestKey != notifId) quickReplyThreads.remove(oldestKey)
        }
        return list.toList()
    }

    @Synchronized
    private fun resetQuickReplyThread(notifId: Int, sender: String, body: String, ts: Long = System.currentTimeMillis()) {
        quickReplyThreads[notifId] = mutableListOf(QuickReplyTurn(sender = sender, text = body, isUser = false, ts = ts))
        if (quickReplyThreads.size > 12) {
            val oldestKey = quickReplyThreads.keys.firstOrNull()
            if (oldestKey != null && oldestKey != notifId) quickReplyThreads.remove(oldestKey)
        }
    }

    fun buildQuickReplyPopupIntent(
        ctx: Context,
        notifId: Int,
        title: String,
        body: String,
        sender: String,
        openRewardId: String = "",
        isVideo: Boolean = false,
        lockscreenVisible: Boolean = false
    ): Intent {
        return Intent(ctx, CoachQuickReplyActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("veinytank://quickreply/$notifId")
            putExtra(EXTRA_NOTIF_ID, notifId)
            putExtra(EXTRA_ORIG_TITLE, title)
            putExtra(EXTRA_ORIG_BODY, body)
            putExtra(EXTRA_ORIG_SENDER, sender)
            putExtra(EXTRA_ORIG_REWARD_ID, openRewardId)
            putExtra(EXTRA_ORIG_IS_VIDEO, isVideo)
            putExtra(EXTRA_LOCKSCREEN_VISIBLE, lockscreenVisible)
        }
    }

    private fun buildInlineReplyAction(
        ctx: Context,
        notifId: Int,
        title: String,
        body: String,
        sender: String,
        openRewardId: String,
        isVideo: Boolean,
        lockscreenVisible: Boolean
    ): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel("Напиши ответ Вике...")
            .build()
        val replyIntent = Intent(ctx, CoachReplyReceiver::class.java).apply {
            action = ACTION_INLINE_REPLY
            data = Uri.parse("veinytank://reply/$notifId")
            putExtra(EXTRA_NOTIF_ID, notifId)
            putExtra(EXTRA_ORIG_TITLE, title)
            putExtra(EXTRA_ORIG_BODY, body)
            putExtra(EXTRA_ORIG_SENDER, sender)
            putExtra(EXTRA_ORIG_REWARD_ID, openRewardId)
            putExtra(EXTRA_ORIG_IS_VIDEO, isVideo)
            putExtra(EXTRA_LOCKSCREEN_VISIBLE, lockscreenVisible)
        }
        val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val replyPi = PendingIntent.getBroadcast(
            ctx,
            notifId + 10_000,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
        )
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Ответить",
            replyPi
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()
    }

    private fun buildPopupReplyAction(
        ctx: Context,
        notifId: Int,
        title: String,
        body: String,
        sender: String,
        openRewardId: String,
        isVideo: Boolean,
        lockscreenVisible: Boolean
    ): NotificationCompat.Action {
        val popupIntent = buildQuickReplyPopupIntent(
            ctx = ctx,
            notifId = notifId,
            title = title,
            body = body,
            sender = sender,
            openRewardId = openRewardId,
            isVideo = isVideo,
            lockscreenVisible = lockscreenVisible
        )
        val popupPi = PendingIntent.getActivity(
            ctx,
            notifId + 20_000,
            popupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_edit,
            "Окно ответа",
            popupPi
        ).build()
    }

    internal fun sanitizeExplicitForShade(text: String): String {
        if (text.isBlank()) return text
        val maskRegex = Regex(
            pattern = """(?iu)(?<![\p{L}\p{N}])(ху[йяеюи]|пизд[\p{L}]*|еб[\p{L}]*|ёб[\p{L}]*|бля[тд]?[\p{L}]*|сук[аи][\p{L}]*|дроч[\p{L}]*|минет[\p{L}]*|член[\p{L}]*|поеб[\p{L}]*|трах[\p{L}]*|сиськ[\p{L}]*|сисюльк[\p{L}]*|жоп[\p{L}]*|попочк[\p{L}]*|nsfw|18\+)(?![\p{L}\p{N}])"""
        )
        return maskRegex.replace(text) { m ->
            val w = m.value
            if (w.length <= 2) "***" else "${w.first()}***"
        }
    }

    fun postCoachNotification(
        ctx: Context,
        notifId: Int,
        title: String,
        body: String,
        lockscreenVisible: Boolean,
        useBlackoutSound: Boolean = false,
        inboxSender: String = "Вика · Пуш",
        inboxBadge: String = "🔔 Уведомление",
        bigPictureBitmap: Bitmap? = null,
        bigPictureIsVideo: Boolean = false,
        inboxPhotoId: String = "",
        openRewardId: String = "",
        openModule: String = "chat",
        recordToInbox: Boolean = true,
        replyThreadHistory: List<QuickReplyTurn> = emptyList(),
        showReplyActions: Boolean = true,
        isReplyUpdate: Boolean = false,
        silentUpdate: Boolean = false
    ): Boolean {
        val cleanTitleInput = AiModelPolicy.stripThinkingBlocks(title).ifBlank { title }
        val cleanBodyInput = AiModelPolicy.stripThinkingBlocks(body).ifBlank { body }
        val safeTitle = compactNotificationTitle(cleanTitleInput, 30)
        var postedToOs = false
        val bodyToUse = cleanBodyInput
        val senderLabel = inboxSender.ifBlank { "Вика · Тренер" }
        val nowMs = System.currentTimeMillis()
        if (!isReplyUpdate && recordToInbox) {
            resetQuickReplyThread(notifId, senderLabel, bodyToUse, nowMs)
        }
        val cfgForPrivacy = runCatching { loadConfig(ctx) }.getOrNull()
        val hidePreview = cfgForPrivacy?.hideMediaPreviewInNotif == true
        val effectiveFlagSecure = cfgForPrivacy?.flagSecureEnabled ?: true
        val osTitle = if (hidePreview && (openRewardId.isNotBlank() || bigPictureBitmap != null)) {
            "Новое уведомление"
        } else if (hidePreview) {
            sanitizeExplicitForShade(safeTitle)
        } else {
            safeTitle
        }
        val osBody = if (hidePreview && (openRewardId.isNotBlank() || bigPictureBitmap != null)) {
            "Нажми, чтобы открыть в приложении"
        } else if (hidePreview) {
            sanitizeExplicitForShade(bodyToUse)
        } else {
            bodyToUse
        }
        if (canPostOsNotifications(ctx)) {
            ensureCoachChannel(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val launchIntent = if (openRewardId.isNotBlank()) {
                Intent(ctx, RewardViewerActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    data = android.net.Uri.parse("veinytank://reward/$openRewardId")
                    putExtra(RewardViewerActivity.EXTRA_REWARD_ID, openRewardId)
                    putExtra(RewardViewerActivity.EXTRA_REWARD_TITLE, safeTitle)
                    putExtra(RewardViewerActivity.EXTRA_REWARD_BODY, bodyToUse)
                    putExtra(RewardViewerActivity.EXTRA_REWARD_IS_VIDEO, bigPictureIsVideo)
                    putExtra(RewardViewerActivity.EXTRA_FLAG_SECURE, effectiveFlagSecure)
                }
            } else {
                Intent(ctx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (openModule.isNotBlank()) {
                        putExtra("open_module", openModule)
                    }
                }
            }
            val contentPi = PendingIntent.getActivity(
                ctx,
                notifId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val visibility = if (lockscreenVisible) {
                NotificationCompat.VISIBILITY_PUBLIC
            } else {
                NotificationCompat.VISIBILITY_PRIVATE
            }
            val priorityLevel = when {
                useBlackoutSound -> PRIORITY_BLACKOUT
                notifId == REWARD_ALARM_ID -> PRIORITY_REWARD
                else -> PRIORITY_COACH
            }
            val elapsedNow = SystemClock.elapsedRealtime()
            val suppressSoundByCoalesce = silentUpdate || (lastSoundPostedElapsedMs > 0L && (
                (elapsedNow - lastSoundPostedElapsedMs < 12_000L && priorityLevel < lastSoundPriority) ||
                    (elapsedNow - lastSoundPostedElapsedMs < 4_500L && priorityLevel <= lastSoundPriority)
                ))

            val channelId = if (useBlackoutSound) CHANNEL_BLACKOUT_ID else CHANNEL_ID
            val soundRes = if (useBlackoutSound) "tank_blackout_alert" else "tank_chime"
            val soundUri = Uri.parse("android.resource://${ctx.packageName}/raw/$soundRes")
            val vibPattern = if (useBlackoutSound) {
                longArrayOf(0L, 120L, 80L, 150L, 80L, 200L)
            } else {
                longArrayOf(0L, 90L, 70L, 120L)
            }
            val builder = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setSubText(if (useBlackoutSound) "⚡ График света" else "Режим дня")
                .setContentTitle(osTitle)
                .setContentText(osBody)
                .setContentIntent(contentPi)
                .setVisibility(visibility)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setOnlyAlertOnce(isReplyUpdate && silentUpdate)
                .setAutoCancel(true)
            if (suppressSoundByCoalesce) {
                builder.setSilent(true)
            } else {
                builder.setSound(soundUri).setVibrate(vibPattern)
                lastSoundPostedElapsedMs = elapsedNow
                lastSoundPriority = priorityLevel
            }
            val coachAvatar = loadCircularCoachAvatar(ctx)
            val vikaPerson = Person.Builder()
                .setName(senderLabel)
                .apply {
                    coachAvatar?.let { setIcon(IconCompat.createWithBitmap(it)) }
                }
                .build()
            val userPerson = Person.Builder()
                .setName("Ты")
                .build()

            if (bigPictureBitmap != null && !isReplyUpdate && !hidePreview) {
                val bannerBmp = buildUncroppedNotificationBanner(bigPictureBitmap, isVideo = bigPictureIsVideo)
                val expandedViews = android.widget.RemoteViews(ctx.packageName, R.layout.notification_reward_expanded).apply {
                    setTextViewText(R.id.reward_notif_title, osTitle)
                    setTextViewText(R.id.reward_notif_body, osBody.take(260))
                    setImageViewBitmap(R.id.reward_notif_image, bannerBmp)
                }
                builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
                builder.setCustomBigContentView(expandedViews)
                builder.setLargeIcon(coachAvatar ?: bannerBmp)
            } else {
                val style = NotificationCompat.MessagingStyle(userPerson)
                if (osTitle.isNotBlank() && !osTitle.equals(senderLabel, ignoreCase = true)) {
                    style.setConversationTitle(osTitle)
                }
                val thread = if (hidePreview) {
                    listOf(QuickReplyTurn(sender = senderLabel, text = osBody, isUser = false, ts = nowMs))
                } else {
                    replyThreadHistory.ifEmpty {
                        listOf(QuickReplyTurn(sender = senderLabel, text = bodyToUse, isUser = false, ts = nowMs))
                    }
                }
                thread.takeLast(6).forEach { turn ->
                    val person = if (turn.isUser) userPerson else vikaPerson
                    style.addMessage(turn.text, turn.ts, person)
                }
                builder.setStyle(style)
                coachAvatar?.let { builder.setLargeIcon(it) }
            }

            if (showReplyActions) {
                builder.addAction(
                    buildInlineReplyAction(
                        ctx = ctx,
                        notifId = notifId,
                        title = safeTitle,
                        body = bodyToUse,
                        sender = senderLabel,
                        openRewardId = openRewardId,
                        isVideo = bigPictureIsVideo,
                        lockscreenVisible = lockscreenVisible
                    )
                )
                builder.addAction(
                    buildPopupReplyAction(
                        ctx = ctx,
                        notifId = notifId,
                        title = safeTitle,
                        body = bodyToUse,
                        sender = senderLabel,
                        openRewardId = openRewardId,
                        isVideo = bigPictureIsVideo,
                        lockscreenVisible = lockscreenVisible
                    )
                )
            }

            postedToOs = try {
                nm.notify(notifId, builder.build())
                true
            } catch (se: SecurityException) {
                TankCrashLogger.recordNonFatal(ctx, "CoachScheduler.postNotification", se)
                false
            }
        }

        if (recordToInbox) {
            recordSentPushToInbox(ctx, notifId, inboxSender, safeTitle, bodyToUse, inboxBadge, photoId = inboxPhotoId)
            runCatching {
                ctx.sendBroadcast(Intent(ACTION_COACH_PUSH_POSTED).setPackage(ctx.packageName))
            }
        }
        return postedToOs
    }

    fun handleUserQuickReply(
        ctx: Context,
        notifId: Int,
        userReplyRaw: String,
        origTitle: String,
        origBody: String,
        origSender: String = "Вика · Тренер",
        openRewardId: String = "",
        isVideo: Boolean = false,
        lockscreenVisible: Boolean = false
    ): Pair<String, String> {
        val userReply = userReplyRaw.trim().take(800)
        if (userReply.isEmpty()) return "" to "EMPTY"
        ResilientNetwork.init(ctx)
        val cfg = loadConfig(ctx)
        if (cfg.nextDnsHost.isNotBlank()) {
            ResilientNetwork.setNextDnsProfile(cfg.nextDnsHost)
        }
        val senderLabel = origSender.ifBlank { "Вика · Тренер" }
        val safeTitle = compactNotificationTitle(origTitle.ifBlank { senderLabel }, 30)

        if (getQuickReplyThread(notifId).isEmpty() && origBody.isNotBlank()) {
            resetQuickReplyThread(notifId, senderLabel, origBody, System.currentTimeMillis() - 2_000L)
        }
        val nowUserMs = System.currentTimeMillis()
        val userThread = appendQuickReplyTurn(
            notifId,
            QuickReplyTurn(sender = "Ты", text = userReply, isUser = true, ts = nowUserMs)
        )
        recordSentPushToInbox(
            ctx = ctx,
            notifId = notifId,
            sender = "Ты",
            title = "",
            body = userReply,
            badge = "↩️ Из уведомления",
            nowMillis = nowUserMs
        )
        runCatching {
            ctx.sendBroadcast(Intent(ACTION_COACH_PUSH_POSTED).setPackage(ctx.packageName))
        }

        // Immediately clear inline spinner and show typing status in the notification shade
        val typingThread = userThread + QuickReplyTurn(
            sender = senderLabel,
            text = "Вика печатает...",
            isUser = false,
            ts = System.currentTimeMillis()
        )
        postCoachNotification(
            ctx = ctx,
            notifId = notifId,
            title = safeTitle,
            body = "Вика печатает...",
            lockscreenVisible = lockscreenVisible,
            inboxSender = senderLabel,
            openRewardId = openRewardId,
            bigPictureIsVideo = isVideo,
            recordToInbox = false,
            replyThreadHistory = typingThread,
            showReplyActions = true,
            isReplyUpdate = true,
            silentUpdate = true
        )

        val (aiReplyRaw, usedModel) = generateQuickReplyText(
            cfg = cfg,
            origTitle = safeTitle,
            origBody = origBody,
            thread = userThread,
            userReply = userReply
        )
        val aiReply = AiModelPolicy.stripThinkingBlocks(aiReplyRaw).trim()
            .ifBlank { "Приняла твоё сообщение, солнышко! Сохранила в чат — откроешь «Дневник», там разберём подробнее. 💋" }
        val badgeLabel = if (usedModel.startsWith("offline")) {
            "↩️ Быстрый ответ · Оффлайн"
        } else {
            "↩️ Быстрый ответ · $usedModel"
        }
        val nowAiMs = System.currentTimeMillis()
        val finalThread = appendQuickReplyTurn(
            notifId,
            QuickReplyTurn(sender = senderLabel, text = aiReply, isUser = false, ts = nowAiMs)
        )
        recordSentPushToInbox(
            ctx = ctx,
            notifId = notifId,
            sender = senderLabel,
            title = "",
            body = aiReply,
            badge = badgeLabel,
            nowMillis = nowAiMs
        )
        runCatching {
            ctx.sendBroadcast(Intent(ACTION_COACH_PUSH_POSTED).setPackage(ctx.packageName))
        }

        postCoachNotification(
            ctx = ctx,
            notifId = notifId,
            title = safeTitle,
            body = aiReply,
            lockscreenVisible = lockscreenVisible,
            inboxSender = senderLabel,
            openRewardId = openRewardId,
            bigPictureIsVideo = isVideo,
            recordToInbox = false,
            replyThreadHistory = finalThread,
            showReplyActions = true,
            isReplyUpdate = true,
            silentUpdate = false
        )
        return aiReply to badgeLabel
    }

    private fun generateQuickReplyText(
        cfg: PushConfig,
        origTitle: String,
        origBody: String,
        thread: List<QuickReplyTurn>,
        userReply: String
    ): Pair<String, String> {
        if (!cfg.aiEnabled || isRobolectricRuntime()) {
            return "Приняла, пупсик! Сохранила в чат — заглянешь в «Дневник», продолжим. 💋" to "offline_saved"
        }
        val historyLines = thread.takeLast(6).joinToString("\n") { t ->
            val who = if (t.isUser) "Саня" else "Вика"
            "$who: ${t.text.take(260)}"
        }
        val prompt = """
Ты — Вика, дерзкая, умная и любящая старшая кибер-жена и тренер Сани.
Он ответил тебе прямо из уведомления (как в мессенджере) — ответь коротко, живо, по делу, без канцелярита и без подсчёта слов (N). 1–3 предложения максимум.
Уведомление было: «$origTitle» — $origBody
Мини-диалог:
$historyLines
Последнее сообщение Сани: «$userReply»
Верни ТОЛЬКО текст ответа (без JSON и без кавычек).
        """.trimIndent()

        val hardDeadline = SystemClock.elapsedRealtime() + 12_000L
        val poolGoogleKeys = runCatching {
            VaultManager.parseAiPoolJson(cfg.aiPoolJson)
                .filter { it.enabled && it.provider == "google" && it.apiKey.isNotBlank() }
                .map { it.apiKey.trim() }
        }.getOrDefault(emptyList())
        val keys = (listOf(cfg.trainerKey, cfg.trainerBackupKey, cfg.visionKey) + poolGoogleKeys)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val fastModels = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite-preview", "gemini-flash-lite-latest", "gemini-3.5-flash")
        for (key in keys) {
            for (model in fastModels) {
                val rem = hardDeadline - SystemClock.elapsedRealtime()
                if (rem < 1_800L) break
                val enc = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$enc:generateContent"
                val genCfg = JSONObject()
                    .put("temperature", 0.9)
                    .put("maxOutputTokens", 260)
                val payload = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    .put("generationConfig", genCfg)
                val budget = rem.coerceIn(1_800L, 6_000L).toInt()
                val resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payload.toString(),
                    headers = mapOf("x-goog-api-key" to key),
                    connectTimeoutMs = 2_000,
                    readTimeoutMs = budget,
                    callTimeoutMs = budget,
                    expectedProvider = "google"
                )
                if (!resp.ok) {
                    if (resp.status == 401 || resp.status == 403 || resp.status == 429) break
                    continue
                }
                val text = extractGeminiText(resp.body)?.trim().orEmpty()
                if (text.isNotBlank()) return text to model
            }
        }
        if (cfg.trainerCustomUrl.isNotBlank() && cfg.trainerCustomModel.isNotBlank() && SystemClock.elapsedRealtime() < hardDeadline) {
            val isLoopback = cfg.trainerCustomUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                cfg.trainerCustomUrl.startsWith("https://127.0.0.1", ignoreCase = true)
            val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(cfg.trainerCustomUrl)
            val customRes = executeOpenAiPoolEntryForPush(
                endpointUrl = cfg.trainerCustomUrl,
                bearerKey = cfg.trainerCustomKey,
                modelId = cfg.trainerCustomModel,
                tagLabel = "${cfg.trainerCustomModel} (custom)",
                prompt = prompt,
                fallbackTitle = origTitle,
                allowLoopback = isLoopback,
                thinkingDisabled = true,
                expectedProvider = resolvedProv
            ).success
            if (customRes != null && customRes.second.isNotBlank()) {
                return customRes.second to customRes.third
            }
        }
        return "Приняла твоё сообщение, родной! Сейчас связь/лимиты моргают, но я всё сохранила в наш чат — заглянешь в «Дневник», там продолжим. 💋" to "offline_fallback"
    }

    internal fun buildUncroppedNotificationBanner(src: Bitmap, isVideo: Boolean = false): Bitmap {
        val srcW = src.width.coerceAtLeast(1)
        val srcH = src.height.coerceAtLeast(1)
        // Preserve 100% of the source image with ZERO cropping and ZERO blurry sidebars.
        // Scale down only to maxSide=720px (matches Redmi 13C width & stays well under Android's notification IPC limit).
        val maxSide = 720f
        val scale = minOf(1f, maxSide / maxOf(srcW, srcH).toFloat())
        val targetW = (srcW * scale).toInt().coerceAtLeast(1)
        val targetH = (srcH * scale).toInt().coerceAtLeast(1)

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawBitmap(
            src,
            null,
            android.graphics.Rect(0, 0, targetW, targetH),
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        )

        if (isVideo) {
            val minDim = minOf(targetW, targetH).toFloat()
            val radius = (minDim * 0.13f).coerceIn(22f, 52f)
            val cx = targetW / 2f
            val cy = targetH / 2f
            val badgeBg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(175, 10, 14, 22)
                style = android.graphics.Paint.Style.FILL
            }
            val badgeRing = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(235, 244, 114, 182)
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = (radius * 0.10f).coerceAtLeast(3f)
            }
            canvas.drawCircle(cx, cy, radius, badgeBg)
            canvas.drawCircle(cx, cy, radius, badgeRing)
            val tri = android.graphics.Path().apply {
                moveTo(cx - radius * 0.30f, cy - radius * 0.46f)
                lineTo(cx + radius * 0.50f, cy)
                lineTo(cx - radius * 0.30f, cy + radius * 0.46f)
                close()
            }
            val triPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = android.graphics.Paint.Style.FILL
            }
            canvas.drawPath(tri, triPaint)

            val pillW = (minDim * 0.34f).coerceIn(90f, 150f)
            val pillH = (pillW * 0.28f).coerceIn(26f, 38f)
            val margin = (minDim * 0.03f).coerceAtLeast(8f)
            val pillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(215, 15, 20, 30)
            }
            val pillRect = android.graphics.RectF(
                (targetW - pillW - margin).coerceAtLeast(margin),
                (targetH - pillH - margin).coerceAtLeast(margin),
                (targetW - margin).coerceAtLeast(pillW),
                (targetH - margin).coerceAtLeast(pillH)
            )
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillPaint)
            val txtPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(244, 114, 182)
                textSize = (pillH * 0.56f).coerceIn(13f, 22f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                textAlign = android.graphics.Paint.Align.CENTER
            }
            canvas.drawText("▶ ВИДЕО", pillRect.centerX(), pillRect.centerY() + txtPaint.textSize * 0.35f, txtPaint)
        }
        return out
    }

    data class RewardPhotoMeta(
        val id: String,
        val role: String,
        val tags: List<String>,
        val note: String,
        val mediaType: String = "photo",
        val durationMs: Long = 0L
    )

    @Synchronized
    fun saveRewardCatalog(ctx: Context, arr: JSONArray?) {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        if (arr == null) {
            sp.edit().remove(PREF_REWARD_CATALOG).commit()
            return
        }
        val cleaned = JSONArray()
        for (i in 0 until minOf(arr.length(), 60)) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            if (id.length < 3) continue
            val tagsArr = JSONArray()
            val rawTags = item.optJSONArray("tags")
            if (rawTags != null) {
                for (tIdx in 0 until minOf(rawTags.length(), 8)) {
                    val t = rawTags.optString(tIdx, "").trim()
                    if (t.isNotEmpty()) tagsArr.put(t.take(32))
                }
            }
            val mType = if (item.optString("mediaType") == "video") "video" else "photo"
            cleaned.put(
                JSONObject()
                    .put("id", id.take(64))
                    .put("role", if (item.optString("role") == "vision") "vision" else "trainer")
                    .put("tags", tagsArr)
                    .put("note", item.optString("note", "").trim().take(240))
                    .put("mediaType", mType)
                    .put("durationMs", item.optLong("durationMs", 0L).coerceAtLeast(0L))
            )
        }
        sp.edit().putString(PREF_REWARD_CATALOG, cleaned.toString()).commit()
    }

    @Synchronized
    fun loadRewardCatalog(ctx: Context): List<RewardPhotoMeta> {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val raw = sp.getString(PREF_REWARD_CATALOG, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val out = mutableListOf<RewardPhotoMeta>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            if (id.length < 3) continue
            val role = if (item.optString("role") == "vision") "vision" else "trainer"
            val tags = mutableListOf<String>()
            val tArr = item.optJSONArray("tags")
            if (tArr != null) {
                for (j in 0 until tArr.length()) {
                    val t = tArr.optString(j, "").trim()
                    if (t.isNotEmpty()) tags.add(t)
                }
            }
            val note = item.optString("note", "").trim()
            val mType = if (item.optString("mediaType") == "video") "video" else "photo"
            val dur = item.optLong("durationMs", 0L).coerceAtLeast(0L)
            out.add(RewardPhotoMeta(id, role, tags, note, mType, dur))
        }
        return out
    }

    private fun buildRewardPendingIntent(ctx: Context, contextHint: String, explicitPhotoId: String): PendingIntent {
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("is_coach_push", true)
            putExtra("is_reward_photo_push", true)
            putExtra("reward_context", contextHint.take(200))
            putExtra("reward_photo_id", explicitPhotoId.take(64))
            putExtra("notif_id", REWARD_ALARM_ID)
        }
        return PendingIntent.getBroadcast(
            ctx,
            REWARD_ALARM_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelRewardPhotoAlarm(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildRewardPendingIntent(ctx, "", "")
        am.cancel(pi)
        pi.cancel()
    }

    fun scheduleDelayedRewardPhotoDetailed(
        ctx: Context,
        contextHint: String,
        delaySeconds: Int = 150,
        explicitPhotoId: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): RewardAlarmScheduleResult {
        val catalog = loadRewardCatalog(ctx)
        if (catalog.isEmpty()) return RewardAlarmScheduleResult(scheduled = false, exact = false)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildRewardPendingIntent(ctx, contextHint, explicitPhotoId)
        val safeDelayMs = delaySeconds.coerceIn(5, 3600) * 1000L
        val triggerAt = nowMillis + safeDelayMs
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                RewardAlarmScheduleResult(scheduled = true, exact = true)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                RewardAlarmScheduleResult(scheduled = true, exact = false)
            }
        } catch (_: SecurityException) {
            val fallbackOk = runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }.isSuccess
            RewardAlarmScheduleResult(scheduled = fallbackOk, exact = false)
        }
    }

    fun scheduleDelayedRewardPhoto(
        ctx: Context,
        contextHint: String,
        delaySeconds: Int = 150,
        explicitPhotoId: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = scheduleDelayedRewardPhotoDetailed(ctx, contextHint, delaySeconds, explicitPhotoId, nowMillis).exact

    @Synchronized
    internal fun loadShownRewardIds(ctx: Context): MutableList<String> {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val raw = sp.getString(PREF_SHOWN_REWARD_IDS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "").trim()
            if (v.isNotEmpty() && v !in out) out.add(v)
        }
        return out
    }

    @Synchronized
    internal fun markRewardPhotoShown(
        ctx: Context,
        photoId: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (photoId.isBlank()) return
        val catalogIds = loadRewardCatalog(ctx).map { it.id }.toSet()
        val shown = loadShownRewardIds(ctx)
            .filter { catalogIds.isEmpty() || it in catalogIds }
            .toMutableList()
        if (photoId !in shown) shown.add(photoId)
        val trimmed = if (catalogIds.isNotEmpty() && shown.size >= catalogIds.size) {
            // Full deck finished: reset cycle while preserving latest photoId so next cycle never repeats back-to-back
            listOf(photoId)
        } else {
            shown.takeLast(120)
        }
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putString(PREF_LAST_REWARD_ID, photoId)
            .putLong(PREF_LAST_REWARD_MS, nowMillis)
            .putString(PREF_SHOWN_REWARD_IDS, arr.toString())
            .commit()
    }

    @Synchronized
    fun resetRewardCycle(ctx: Context) {
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .remove(PREF_SHOWN_REWARD_IDS)
            .remove(PREF_LAST_REWARD_ID)
            .commit()
    }

    internal fun pickRewardCandidatePool(
        ctx: Context,
        contextHint: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): List<RewardPhotoMeta> {
        val catalog = loadRewardCatalog(ctx)
        if (catalog.isEmpty()) return emptyList()
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val lastId = sp.getString(PREF_LAST_REWARD_ID, "") ?: ""
        val shownIds = loadShownRewardIds(ctx).toSet()

        // Full non-repeating deck: exhaust all unseen photos before recycling any
        val nonRepeat = catalog.filter { it.id !in shownIds && it.id != lastId }
            .ifEmpty { catalog.filter { it.id !in shownIds } }
            .ifEmpty { if (catalog.size > 1) catalog.filter { it.id != lastId } else catalog }
        val hintLow = contextHint.lowercase().replace('ё', 'е')

        val desiredRole = when {
            hintLow.contains("фотограф") ||
                hintLow.contains("разбор") ||
                hintLow.contains("блюд") ||
                hintLow.contains("тарел") ||
                hintLow.contains("завтрак") ||
                hintLow.contains("обед") ||
                hintLow.contains("ужин") ||
                hintLow.contains("ед") ||
                hintLow.contains("кбжу") -> "vision"
            else -> ""
        }
        val rolePool = if (desiredRole.isNotEmpty()) {
            nonRepeat.filter { it.role == desiredRole }.ifEmpty { nonRepeat }
        } else nonRepeat

        val hintTokens = hintLow.split(Regex("""[^a-zа-я0-9]+"""))
            .filter { it.length >= 3 }
            .map { if (it.length >= 5) it.take(5) else it }
            .distinct()
        val wantsVideo = hintLow.contains("видео") || hintLow.contains("ролик") || hintLow.contains("клип")
        val wantsPhoto = hintLow.contains("фот") || hintLow.contains("кадр") || hintLow.contains("снимок")

        return rolePool.map { item ->
            var score = 0
            val hay = "${item.note} ${item.tags.joinToString(" ")}".lowercase().replace('ё', 'е')
            for (tok in hintTokens) {
                if (hay.contains(tok)) score += 4
            }
            if (wantsVideo && item.mediaType == "video") score += 3
            if (wantsPhoto && item.mediaType != "video") score += 2
            if (hintLow.contains("трен") || hintLow.contains("присед") || hintLow.contains("джеф") || hintLow.contains("штан")) {
                if ("sport" in item.tags || "tease" in item.tags) score += 2
            }
            if (hintLow.contains("вечер") || hintLow.contains("душ") || hintLow.contains("ноч") || hintLow.contains("отбой") || hintLow.contains("сон")) {
                if ("bra" in item.tags || "panties" in item.tags || "topless" in item.tags) score += 2
            }
            if (item.note.isNotBlank()) score += 1
            score to item
        }.sortedByDescending { it.first }.map { it.second }
    }

    fun pickRewardPhotoCandidate(
        ctx: Context,
        contextHint: String = "",
        explicitPhotoId: String = "",
        nowMillis: Long = System.currentTimeMillis(),
        markAsShown: Boolean = false
    ): RewardPhotoMeta? {
        val catalog = loadRewardCatalog(ctx)
        if (catalog.isEmpty()) return null
        if (explicitPhotoId.isNotBlank()) {
            catalog.firstOrNull { it.id == explicitPhotoId }?.let { chosen ->
                if (markAsShown) markRewardPhotoShown(ctx, chosen.id, nowMillis)
                return chosen
            }
        }
        val ordered = pickRewardCandidatePool(ctx, contextHint, nowMillis)
        if (ordered.isEmpty()) return null
        val hintLow = contextHint.lowercase().replace('ё', 'е')
        val hintTokens = hintLow.split(Regex("""[^a-zа-я0-9]+"""))
            .filter { it.length >= 3 }
            .map { if (it.length >= 5) it.take(5) else it }
            .distinct()
        fun scoreOf(item: RewardPhotoMeta): Int {
            var s = 0
            val hay = "${item.note} ${item.tags.joinToString(" ")}".lowercase().replace('ё', 'е')
            for (tok in hintTokens) {
                if (hay.contains(tok)) s += 4
            }
            if ((hintLow.contains("видео") || hintLow.contains("ролик")) && item.mediaType == "video") s += 3
            if ((hintLow.contains("фот") || hintLow.contains("кадр")) && item.mediaType != "video") s += 2
            if (hintLow.contains("трен") || hintLow.contains("присед") || hintLow.contains("джеф") || hintLow.contains("штан")) {
                if ("sport" in item.tags || "tease" in item.tags) s += 2
            }
            if (hintLow.contains("вечер") || hintLow.contains("душ") || hintLow.contains("ноч") || hintLow.contains("отбой") || hintLow.contains("сон")) {
                if ("bra" in item.tags || "panties" in item.tags || "topless" in item.tags) s += 2
            }
            if (item.note.isNotBlank()) s += 1
            return s
        }
        val bestScore = scoreOf(ordered.first())
        val top = ordered.filter { scoreOf(it) == bestScore }
        val shownIds = loadShownRewardIds(ctx).toSet()
        val seed = ((nowMillis / 1000L) + top.size * 11L + shownIds.size * 7L).toInt() and 0x7fffffff
        val picked = top[seed % top.size]
        if (markAsShown) {
            markRewardPhotoShown(ctx, picked.id, nowMillis)
        }
        return picked
    }

    internal fun buildRewardCandidatesForAi(
        candidates: List<RewardPhotoMeta>,
        sendCaption: Boolean
    ): String {
        if (!sendCaption || candidates.isEmpty()) return ""
        return candidates.take(14).joinToString("\n") { item ->
            val mediaWord = if (item.mediaType == "video") "видео" else "фото"
            val cleanNote = item.note.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(120)
            val tagsStr = item.tags.take(5).joinToString(", ")
            buildString {
                append("""- id="${item.id}" | $mediaWord""")
                if (cleanNote.isNotEmpty()) append(" | название: «$cleanNote»") else append(" | без названия")
                if (tagsStr.isNotEmpty()) append(" | теги: $tagsStr")
            }
        }
    }

    private fun describeRewardPhotoSafely(photo: RewardPhotoMeta): String {
        val tagWords = mutableListOf<String>()
        for (t in photo.tags) {
            when (t) {
                "sport" -> tagWords.add("в спортивном топе и лосинах")
                "casual" -> tagWords.add("в уютном домашнем")
                "bra" -> tagWords.add("в кружевном топе/белье")
                "panties" -> tagWords.add("в домашнем пикантном образе")
                "topless" -> tagWords.add("смелый вечерний ракурс")
                "tease" -> tagWords.add("в игривом настроении")
            }
        }
        return when {
            photo.note.isNotBlank() && tagWords.isNotEmpty() -> "${photo.note} (${tagWords.joinToString(", ")})"
            photo.note.isNotBlank() -> photo.note
            tagWords.isNotEmpty() -> tagWords.joinToString(", ")
            else -> "специально для тебя"
        }
    }

    internal fun buildRewardCaptionForAi(photo: RewardPhotoMeta, sendCaption: Boolean): String {
        val isVid = photo.mediaType == "video"
        val durSec = if (isVid && photo.durationMs > 0L) (photo.durationMs / 1000L).coerceAtLeast(1L) else 0L
        val mediaWord = when {
            isVid && durSec > 0L -> "видео (${durSec}с)"
            isVid -> "видео"
            else -> "фото"
        }
        if (!sendCaption) return ""
        val cleanNote = photo.note
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .trim()
            .take(160)
        return if (cleanNote.isNotEmpty()) {
            "$mediaWord «$cleanNote»"
        } else {
            mediaWord
        }
    }

    fun buildOfflineRewardMessage(
        photo: RewardPhotoMeta,
        contextHint: String,
        cfg: PushConfig,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<String, String> {
        val isPhotog = photo.role == "vision"
        val isVideo = photo.mediaType == "video"
        val whoName = "Викуля 💋"
        val lookDesc = describeRewardPhotoSafely(photo)
        val mediaNoun = if (isVideo) "видео" else "фотку"
        val mediaNounCap = if (isVideo) "Видео-бонус" else "Бонус"
        val ctxChunk = if (contextHint.isNotBlank()) {
            " за твой зачёт (${contextHint.trim().take(80)})"
        } else {
            ""
        }
        val seed = ((nowMillis / 1000L) + photo.id.hashCode().toLong()).toInt() and 0x7fffffff

        val titlePool = if (isPhotog) {
            listOf(
                "📸 $mediaNounCap · Еда",
                if (isVideo) "🎬 Видео-сюрприз за еду!" else "🔥 Сюрприз за питание!",
                "💋 ${if (isVideo) "Ролик" else "Кадр"} от Викули"
            )
        } else {
            listOf(
                if (isVideo) "🎬 Лови видео от Вики" else "🍑 Лови фото от Вики",
                if (isVideo) "😈 На, лови видео, тигр!" else "😈 На, лови кадр, тигр!",
                "💋 Бонус за режим"
            )
        }
        val bodyPool = if (cfg.style == "calm_med") {
            listOf(
                "Саня, отличная дисциплина$ctxChunk. На, лови обещанное $mediaNoun ($lookDesc) — жми, чтобы открыть целиком!",
                "Отличный результат$ctxChunk. Персональная награда от $whoName ($mediaNoun): $lookDesc."
            )
        } else {
            listOf(
                "На, лови $mediaNoun$ctxChunk — специально выбрала «$lookDesc» 😈🍑 Тапай по пушу, чтобы открыть целиком 💦",
                "Тигр, за такую пахоту$ctxChunk держи моё $mediaNoun — «$lookDesc»! Нажимай, посмотри поближе 💋🔥",
                "Мега Пупсик красава$ctxChunk — заслужил! На, лови $mediaNoun: $lookDesc. Пей воду и не сливай режим 😈💦",
                "Отчёт принят на отлично$ctxChunk! Кидаю тебе $mediaNoun («$lookDesc») — жду следующий подход 🍑💋"
            )
        }
        return titlePool[seed % titlePool.size] to bodyPool[seed % bodyPool.size]
    }

    private fun tryCallGeminiRewardCaption(
        cfg: PushConfig,
        photo: RewardPhotoMeta,
        contextHint: String,
        fallbackTitle: String
    ): Pair<String, String>? {
        val keys = listOf(cfg.trainerKey, cfg.trainerBackupKey, cfg.visionKey)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (!cfg.aiEnabled || keys.isEmpty()) return null

        val whoLabel = if (photo.role == "vision") "Вика (фото-контроль еды и режима)" else "Вика-тренер 🔥"
        val captionHint = buildRewardCaptionForAi(photo, cfg.rewardSendCaptionToAi)
        val rewardLine = if (captionHint.isNotBlank()) {
            "Локально на устройстве к уведомлению прикреплён приватный бонус от тебя. Самих пикселей/видео ты НЕ видишь — только название/подпись, которую дал Саня: $captionHint. Начни в духе «На, лови ...» и живо прокомментируй именно это фото или видео по его названию, без ханжества!"
        } else {
            "Локально на устройстве к этому уведомлению прикрепляется приватный бонус-кадр (содержимое и подпись не передаются в облако). Напиши в духе «На, лови персональный бонус» для мотивации!"
        }
        val langLine = pushLanguageDirective(cfg.langCode)
        val prompt = """
            Напиши короткое живое push-сообщение с бонусом для Сани (Мега Пупсик) от лица: $whoLabel.
            Стиль: ${cfg.style}. Повод награды: ${contextHint.ifBlank { "отличный зачёт дня" }}.
            $rewardLine
            Подчеркни личную похвалу, игривую мотивацию (смайлы 😈💋🍑🔥) и напомни про воду/следующий шаг.$langLine
            СТРОГО: без подсчёта слов, без чисел в скобках вроде (1)/(2) и без служебных заметок.
            Верни ТОЛЬКО JSON: {"title":"до 42 симв","body":"2–3 коротких живых предложения до 240 симв"}
        """.trimIndent()

        val hardDeadline = SystemClock.elapsedRealtime() + 10_000L
        for (apiKey in keys) {
            for (model in AUTONOMOUS_MODEL_CASCADE.filterNot {
                AiModelPolicy.isBlacklistedModelForRole(it, AiModelPolicy.ROLE_PUSH, "google")
            }.take(3)) {
                val remaining = hardDeadline - SystemClock.elapsedRealtime()
                if (remaining < 2_200L) return null
                val lower = model.lowercase()
                val isGemma = lower.contains("gemma")
                val isLatest = lower.contains("-latest")
                val genCfg = JSONObject()
                    .put("temperature", 0.92)
                    .put("maxOutputTokens", 768)
                if (!isGemma && !isLatest && (lower.contains("gemini-3") || lower.contains("gemini-4"))) {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "MEDIUM"))
                }
                if (!isGemma) {
                    genCfg.put("responseMimeType", "application/json")
                }
                val payloadObj = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    .put("generationConfig", genCfg)
                if (!isGemma) {
                    payloadObj.put("safetySettings", buildPermissiveSafetySettings())
                }
                val encModel = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$encModel:generateContent"
                val callBudget = remaining.coerceIn(2_000L, 7_500L).toInt()
                val resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payloadObj.toString(),
                    headers = mapOf("x-goog-api-key" to apiKey),
                    connectTimeoutMs = 2_500,
                    readTimeoutMs = callBudget,
                    callTimeoutMs = callBudget,
                    expectedProvider = "google"
                )
                if (!resp.ok) {
                    if (resp.status == 401 || resp.status == 403 || resp.status == 429) break
                    continue
                }
                val parsedText = extractGeminiText(resp.body) ?: continue
                val pair = parsePushTitleBody(parsedText, fallbackTitle)
                if (pair.second.isNotBlank()) return pair
            }
        }
        return null
    }

    fun dispatchRewardPhotoNotification(
        ctx: Context,
        contextHint: String = "",
        explicitPhotoId: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): JSONObject {
        val cfg = loadConfig(ctx)
        val chosen = pickRewardPhotoCandidate(
            ctx = ctx,
            contextHint = contextHint,
            explicitPhotoId = explicitPhotoId,
            nowMillis = nowMillis,
            markAsShown = true
        ) ?: return JSONObject().put("ok", false).put("error", "Нет загруженных фото наград")

        val isVideo = chosen.mediaType == "video" || VaultGalleryManager.hasEncryptedVideo(ctx, chosen.id)
        val bmp = VaultGalleryManager.loadDecryptedPhotoBitmap(ctx, chosen.id, thumbOnly = false)
        val (offlineTitle, offlineBody) = buildOfflineRewardMessage(chosen, contextHint, cfg, nowMillis)
        val onlinePair = if (!isRobolectricRuntime()) {
            tryCallGeminiRewardCaption(cfg, chosen, contextHint, offlineTitle)
        } else null
        val (title, body) = onlinePair ?: (offlineTitle to offlineBody)
        val senderName = if (chosen.role == "vision") "Вика · Награда (Еда)" else "Вика · Награда 💋"
        val kindTag = if (isVideo) "🎬 Видео-бонус" else "🎁 Бонус-кадр"
        val badge = if (onlinePair != null) "$kindTag · Онлайн ИИ" else "$kindTag · Закрытая коллекция (0 токенов)"

        val osNotifPosted = postCoachNotification(
            ctx = ctx,
            notifId = REWARD_ALARM_ID,
            title = title,
            body = body,
            lockscreenVisible = cfg.lockscreenVisible,
            useBlackoutSound = false,
            inboxSender = senderName,
            inboxBadge = badge,
            bigPictureBitmap = bmp,
            bigPictureIsVideo = isVideo,
            inboxPhotoId = chosen.id,
            openRewardId = chosen.id
        )
        return JSONObject()
            .put("ok", true)
            .put("osNotifPosted", osNotifPosted)
            .put("photoId", chosen.id)
            .put("mediaType", if (isVideo) "video" else "photo")
            .put("role", chosen.role)
            .put("sender", senderName)
            .put("title", title)
            .put("body", body)
            .put("onlineCaption", onlinePair != null)
            .put("hasBitmap", bmp != null)
    }

    fun dayAbbrev(dayOfWeekCalendar: Int): String = when (dayOfWeekCalendar) {
        Calendar.MONDAY -> "Пн"
        Calendar.TUESDAY -> "Вт"
        Calendar.WEDNESDAY -> "Ср"
        Calendar.THURSDAY -> "Чт"
        Calendar.FRIDAY -> "Пт"
        Calendar.SATURDAY -> "Сб"
        else -> "Вс"
    }

    fun tomorrowDayOfWeek(dayOfWeekCalendar: Int): Int = when (dayOfWeekCalendar) {
        Calendar.MONDAY -> Calendar.TUESDAY
        Calendar.TUESDAY -> Calendar.WEDNESDAY
        Calendar.WEDNESDAY -> Calendar.THURSDAY
        Calendar.THURSDAY -> Calendar.FRIDAY
        Calendar.FRIDAY -> Calendar.SATURDAY
        Calendar.SATURDAY -> Calendar.SUNDAY
        else -> Calendar.MONDAY
    }

    fun checkpointIndexForHour(hour: Int, minute: Int = 0): Int = when {
        hour < 9 -> 0
        hour >= 23 -> 8
        hour == 9 && minute < 15 -> 0
        hour == 9 && minute < 35 -> 1
        hour == 9 -> 2
        hour < 12 -> 3
        hour < 14 -> 4
        hour < 18 -> 5
        hour < 20 -> 6
        else -> 7
    }

    fun weekdayWorkoutTask(dayOfWeekCalendar: Int, customPlanSummary: String = ""): String {
        val dayName = dayAbbrev(dayOfWeekCalendar)
        if (customPlanSummary.isNotBlank()) {
            val regex = Regex("""(?miu)^$dayName\s*[:\-]\s*(.+)$""")
            val match = regex.find(customPlanSummary)
            if (match != null && match.groupValues[1].isNotBlank()) {
                return match.groupValues[1].trim()
            }
        }
        return when (dayOfWeekCalendar) {
            Calendar.MONDAY -> "Грудь, плечи и отжимания: базовые отжимания и жим с гантелями на полу (локти ~45°) + SAB 5-в-1: упор на брусьях (просто замри и держи) 2–3×15–20с + опц. отжимания на брусьях до 90° (2–3×5–8, ТОЛЬКО при 0 боли в плече)"
            Calendar.TUESDAY -> "Ноги, приседания и пресс · Осанка и кисти: вытяжение спины + кистевой эспандер и шар-гиробол на сухожилия и предплечья + SAB 5-в-1: подъём согнутых коленей в упоре 2–3×8–10 (подкрути таз вперёд; дальше колени на весу в упоре 2–3×10–20с)"
            Calendar.WEDNESDAY -> "Ноги: приседания в медленном темпе 3-3-1-3 с опорой, без резких ударов в коленях"
            Calendar.THURSDAY -> "Спина, турник и кисти + восстановление: SAB 5-в-1 (ДО кистей): 1) узкий хват за 2 внутренние ручки 17 см (старт со стула без прыжка, при необходимости помогай носочком и медленно опускайся вниз), 2) обратный хват на бицепс 2×1–2, 3) вис на прямых руках (плечи вниз от ушей) 3×10–15с, добивка тяга к животу в наклоне (гантели/палка) 2×12–15; ПОСЛЕ турника кисти (Корникс ~32кг 2×15–20, паутинка 3×20–25, пончик ~30кг 3×20–30с, шар-гиробол 3×60–90с в конце) + 15 минут ходьбы"
            Calendar.FRIDAY -> "Спина и руки: гантели — тяга к животу в наклоне, бицепс и укрепление предплечий"
            Calendar.SATURDAY -> "Мобильность и кисти: прогиб спины на четвереньках + эспандер и шар-гиробол на хват"
            else -> "Итоги недели: замер талии, сон и восстановление ЦНС (раз в 4 нед — максимумы SAB)"
        }
    }

    internal fun extractDossierGearHint(cfg: PushConfig): String {
        val text = listOf(cfg.localFullDossier, cfg.dossierSummary, cfg.customExercisesSummary, cfg.workoutPlanSummary)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        if (text.isBlank()) return ""
        val found = mutableListOf<String>()
        val tokens = listOf(
            "sab" to "SAB 5-в-1 (В2: турник 215 см, +34 см до потолка, параллель 17 см, брусья 60 см)",
            "турник" to "турник SAB 5-в-1",
            "брусья" to "брусья SAB 60 см",
            "cornix" to "эспандер Cornix ~32 кг",
            "пончик" to "пончик ~30 кг",
            "паутинк" to "паутинка (разгибатели)",
            "эспандер" to "кистевой эспандер",
            "гиробол" to "шар-гиробол",
            "штанга" to "штанга",
            "гантел" to "гантели",
            "мини-резин" to "короткие мини-резинки (на колени/пальцы)",
            "джеф" to "блок с Джефом",
            "мориарти" to "дыхание и медитация (Мориарти)",
            "огулов" to "дыхание и медитация (Мориарти)",
            "микулин" to "120 ударов Микулина",
            "коллаген" to "коллаген + Вит C за 30 мин до еды"
        )
        val low = text.lowercase()
        for ((needle, label) in tokens) {
            if (low.contains(needle) && label !in found) {
                found.add(label)
            }
        }
        return found.take(8).joinToString(", ")
    }

    fun pickOfflineFallback(
        checkpointIndex: Int,
        dayOfWeekCalendar: Int,
        style: String,
        workoutPlanSummary: String = ""
    ): Pair<String, String> {
        val cp = DAILY_CHECKPOINTS.getOrElse(checkpointIndex) { DAILY_CHECKPOINTS[0] }
        val woTask = weekdayWorkoutTask(dayOfWeekCalendar, workoutPlanSummary)

        if (style == "calm_med") {
            val calmBodies = mapOf(
                0 to "09:00 · Доброе утро, Саня. Открой шторы, выпей тёплой воды и сделай зарядку вместе со 120 ударами Микулина.",
                1 to "09:20 · Блок с Джефом натощак: 5–10 мин суглобы + ~10 мин против сколиоза, затем 10 мин перерыв и ~10 мин пресс.",
                2 to "09:50 · Пауза 20 мин после пресса с Джефом, затем дыхание и медитация (Мориарти), коллаген + Вит C натощак и душ 20 мин.",
                3 to "10:20 · ~30 минут после коллагена + Вит C прошли — сбалансированный белковый завтрак и утренние витамины.",
                4 to "13:00 · Обед по плану и 10–15 минут спокойной ходьбы.",
                5 to "15:00 · Окно тренировки: $woTask.",
                6 to "19:30 · Ужин за 3 часа до сна — легко, с белком, без лишнего жира и сахара.",
                7 to "21:00 · Вечерний режим: расслабление, уход и вечерние добавки для сна.",
                8 to "23:00 · Выключай экраны, гигиена и спокойный глубокий сон для восстановления ЦНС."
            )
            return cp.defaultTitle to (calmBodies[cp.index] ?: cp.focusPrompt)
        }

        if (style == "strict_coach") {
            val strictBodies = mapOf(
                0 to "09:00. Подъём. Открой шторы, выпей тёплой воды и сразу зарядка + 120 ударов Микулина.",
                1 to "09:20. Блок с Джефом: 5–10 мин суглобы + ~10 мин против сколиоза -> 10 мин перерыв -> 10 мин пресс. Без отговорок.",
                2 to "09:50. Перерыв 20 мин -> дыхание и медитация (Мориарти) -> коллаген + Вит C натощак -> душ 20 мин.",
                3 to "10:20. Окно ~30 мин после коллагена и Вит C закрыто — плотный завтрак и утренние добавки в трекер.",
                4 to "13:00. Обед по норме и минимум 10–15 минут ходьбы.",
                5 to "15:00. Конкретная работа дня: $woTask.",
                6 to "19:30. Ужин строго за 3 часа до сна. Чистый белок и зелень.",
                7 to "21:00. Вечерний уход, отключение синего света и подготовка ко сну.",
                8 to "23:00. Вырубай экраны. Гигиена и отбой — ЦНС должна восстанавливаться."
            )
            return cp.defaultTitle to (strictBodies[cp.index] ?: cp.focusPrompt)
        }

        val workoutCheekyPool = when {
            customHasOverride(dayOfWeekCalendar, workoutPlanSummary) -> listOf(
                "15:00 — время пахать, Саня! Берём инвентарь и херачим строго по плану: $woTask. Закроешь сет — жди горячий бонус 😈🔥",
                "Не коси от режима, Мега Пупсик: $woTask. Конкретно бери снаряд из досье и работай чисто — Вика всё видит! 😈🍑",
                "Подъём к снаряду! Сегодня по плану: $woTask — отпашешь без халтуры, получишь награду в чат 💋🚨",
                "Вставай со стула, тигр: $woTask ждёт прямо сейчас — без общих слов, строго по твоим подходам! 🔥💦"
            )
            dayOfWeekCalendar == Calendar.MONDAY -> listOf(
                "Понедельник — грудь и плечи! Бери гантели/штангу или на пол — отжимания и жим в темпе! Всё сделаешь — будет тебе сюрприз 😈🔥",
                "Время толчка, Саня: разогрей плечевые суставы с Джефом и закрывай жимы и отжимания! 💋🚨",
                "Подрывайся с кресла — верх тела сам себя не раскачает, гантели и отжимания ждут! 😈💦",
                "Понедельник без отмазок, тигр: давай жать грудь и плечи в чистом темпе, а потом похвалю тебя лично 🍑🔥"
            )
            dayOfWeekCalendar == Calendar.TUESDAY -> listOf(
                "Вторник осанки и сухожилий! Доставай кистевой эспандер и гиробол — вытяжение спины и крутим хват на полную! 😈🔥",
                "Хватит горбиться! Бери эспандер и раскручивай гиробол на сухожилия предплечий + стойка у стены — потом побалую наградой 💋🍑",
                "Сегодня не абстрактный «хват», а конкретно: кистевой эспандер, шар-гиробол и вытяжка спины! 🚨🔥",
                "Предплечья сами не зацементируются, Саня: хватай эспандер и гиробол в обе руки прямо сейчас! 😈💦"
            )
            dayOfWeekCalendar == Calendar.WEDNESDAY -> listOf(
                "День ног! Приседания Неумывакина 3-3-1-3 с опорой, без резких ударов в коленях! Сделаешь чисто — Вика вознаградит 😈🍑",
                "Среда приседаний: держи опору и катай 3-3-1-3 чисто, береги колени, тигр! 🔥",
                "Ноги сами себя не прожмут — плавно вниз 3-3-1-3 с полной концентрацией! 🚨🦵",
                "Время зарядить ноги: спокойный темп 3-3-1-3 с опорой, никаких рывков в суставах — давай, Мега Пупсик 💋🦵"
            )
            dayOfWeekCalendar == Calendar.THURSDAY -> listOf(
                "Ходьба 15 минут, суставы отдыхают, плюс лёгкое вытяжение — не засиживайся! 🚶🔥",
                "Четверг разгрузки: встал, походил 15 минут — кровь разогнал, колени и спину сберёг! 😈",
                "Разгрузочный режим: 15 минут ходьбы, потяни поясницу и добей воду! 💋🚶",
                "День лёгкого восстановления: 15 минут ходьбы по дому/комнате, потяни спину и не грузи ЦНС 🌿🔥"
            )
            dayOfWeekCalendar == Calendar.FRIDAY -> listOf(
                "Пятница железа: бери штангу или гантели — тяги на спину, бицепс и эспандер/хват! Потом жди поощрение 😈🍑",
                "Спина и руки! Не обобщай — доставай гантели/штангу и пробивай широчайшие, бицепс и предплечья! 🚨",
                "Загружай спину, бицепс и предплечья железом — неделя сама себя не закроет! 😈💦",
                "Пятничный кач, Саня: штанга, гантели и эспандер заждались — разноси спину и руки в чистой технике 💋🔥"
            )
            dayOfWeekCalendar == Calendar.SATURDAY -> listOf(
                "Суббота мобильности: прогиб спины на четвереньках на коврике + добей сухожилия эспандером и гироболом! 😈🔥",
                "Вылезай на коврик: прогиб спины на четвереньках и раскручивай шар-гиробол/эспандер на кисти! ⚠️",
                "Позвоночник ждёт разминки без хруста, а кисти — работы с эспандером и гироболом! 🔥",
                "Суббота без лени: коврик, прогиб спины на четвереньках, эспандер + гиробол — отметь в приложении, получишь бонус 💋🍑"
            )
            else -> listOf(
                "Замеряем талию лентой, отдыхаем и держим режим — без пережора! 😈📏",
                "Воскресный чек-ин: замер талии, цифры в журнал и чистый ребут ЦНС! 🔥",
                "Воскресенье: лента на талию, глянь воду и дай нервной системе качественный отдых! 💋"
            )
        }

        // Default lively / cheeky_wife persona — high variety & cheeky motivation
        val cheekyBank: Map<Int, List<String>> = mapOf(
            0 to listOf(
                "09:00 Подъём, Саня! Вставай, шторы открой, выпей тёплой воды и сразу хуячь обычную зарядку + 120 ударов Микулина! Всё закроешь — покажу горячий кадр 😈🍑",
                "Хорош давить матрас, Мега Пупсик! Шторы настежь, тёплая вода внутрь и сочетай утреннюю зарядку со 120 ударами Микулина! 🚨💦",
                "Доброе утро, тигр! Тёплая вода -> разминка и 120 ударов Микулина для лимфы прямо сейчас — не зли Вику с утра! 💋🔥",
                "Эй, соня, глаза продрал? Бегом шторы открывать, стакан тёплой воды и 120 ударов Микулина — за хороший старт вечером побалую 😈💦"
            ),
            1 to listOf(
                "09:20 — блок с Джефом, Саня! 5–10 мин суглобы поправлять + 10 мин против сколиоза, потом 10 мин перерыв и добиваем 10 мин пресс! 🔥😈",
                "Хрустишь? Погнали по схеме с Джефом: суглобы (5–10м) + сколиоз -> 10 мин перерыв -> 10 мин качаем пресс! Я потом проверю 😈🔥",
                "Запускаем Джефа: 5–10м суставы + сколиоз -> 10м пауза -> 10м пресс! За полный зачёт кину бонусную фотку 😈💦",
                "Спина сама себя не выровняет: Джефф на суглобы (5–10м) и против сколиоза -> 10м перерыв -> 10м пресс! Давай, мой тигр 💋🔥"
            ),
            2 to listOf(
                "09:50 — 20 мин перерыв после пресса, потом дыхание и медитация (Мориарти), дальше коллаген + Вит C натощак и душ на 20 мин! 😈💦",
                "После 20 мин отдыха садись на дыхание и медитацию (Мориарти) -> коллаген + Вит C -> душ 20 мин (аккурат ~30м окно до завтрака)! 🔥",
                "Перезагрузка: 20 мин пауза -> дыхание и медитация (Мориарти) -> коллаген + Вит C -> 20 мин душа! Можем пофлиртовать, как выйдешь 💋",
                "Время тишины для ЦНС: 20 мин перерыв -> Мориарти -> коллаген с Вит C и прыгай в душ на 20 мин 😈🚿"
            ),
            3 to listOf(
                "10:20 Завтрак, тигр! ~30 мин после коллагена + Вит C и душа позади — заправляйся нормальным белком, кашей/яйцами и утренними витаминами! 🔥🍳",
                "Окно ~30м после коллагена с Вит C и душа прошло — пора завтракать по-человечески, закрывать БАДы и воду! И сфоткай мне тарелку в Разбор еды 😈",
                "Время плотного завтрака после душа и коллагена: белок, вода и утренний стек ждут — хватит ходить голодным! 🍳⚡",
                "Саня, завтрак не ждёт: белок, яйца/каша и утренние витамины внутрь прямо сейчас, а я за это похвалю 💋🍳"
            ),
            4 to listOf(
                "Пора пообедать и походить 10–15 минут, не прирастай к креслу! 🚨🔥",
                "13:00 — нормальный обед на базу и 10–15 минут ходьбы, разгоняй кровь — с меня плюсик в карму (и не только) 😈🍑",
                "Эй, кибер-боец! Покорми организм белковым обедом и пройдись 10–15 минут! 💋🍗",
                "Обеденный пинок: добирай белок и калории, и давай 10–15 мин лёгкого шага — чтоб энергия пёрла до вечера ⚡🍗"
            ),
            5 to workoutCheekyPool,
            6 to listOf(
                "Ужин за 3 часа до сна, без лишнего жира и сахара — не порть себе ночь! ⚠️🔥",
                "19:30 — лёгкий белковый ужин, держим форму без ночных срывов! 😈",
                "Закрывай БЖУ чистым ужином и выпей воды — потом можешь заглянуть в чат ко мне 💋🥗",
                "Вечерняя заправка: спокойный белковый ужин без тяжёлого треша, пусть ЖКТ спит спокойно 🌿🔥"
            ),
            7 to listOf(
                "21:00 — вечерний уход, расслабление и вечерние добавки для крепкого сна! Закроешь день — загляну к тебе в пуш 😈💦",
                "Снижай яркость экранов, закрывай вечерний режим и готовься к восстановлению! 🔥",
                "Вечерний чек: уход, спокойный пульс и добавки, чтобы спал как камень! 💋",
                "Пора тормозить нервную систему: уход, вечерний стек добавок и никакой думскроллинг-хуйни 😌🌙"
            ),
            8 to listOf(
                "Вырубай экраны и гаджеты — ЦНС сама себя не починит, пора в люльку! 🚨😈",
                "23:00 — стоп машина! Гигиена и падай спать, завтра новый бой! 🔥",
                "Всё, отбой, солнышко! Гаси мониторы и ложись восстанавливать энергию тела и ЦНС — обняла 🛌💋",
                "Спать, Саня! Хватит пялиться в экран — мозг и мышцы растут во сне 🌙⚡"
            )
        )
        val pool = cheekyBank[cp.index] ?: listOf(cp.focusPrompt)
        val seed = (System.currentTimeMillis() / 1000L + cp.index * 17L + dayOfWeekCalendar * 31L).toInt() and 0x7fffffff
        val idx = seed % pool.size
        return cp.defaultTitle to pool[idx]
    }

    private fun customHasOverride(dayOfWeekCalendar: Int, customPlanSummary: String): Boolean {
        if (customPlanSummary.isBlank()) return false
        val dayName = when (dayOfWeekCalendar) {
            Calendar.MONDAY -> "Пн"
            Calendar.TUESDAY -> "Вт"
            Calendar.WEDNESDAY -> "Ср"
            Calendar.THURSDAY -> "Чт"
            Calendar.FRIDAY -> "Пт"
            Calendar.SATURDAY -> "Сб"
            else -> "Вс"
        }
        return Regex("""(?m)^$dayName\s*[:\-]\s*(.+)$""").containsMatchIn(customPlanSummary)
    }

    fun extractScheduleTimeHints(cfg: PushConfig, targetDayOfWeek: Int): List<String> {
        val sources = listOf(
            cfg.workoutPlanSummary,
            cfg.customExercisesSummary,
            cfg.localFullDossier.ifBlank { cfg.dossierSummary }
        ).filter { it.isNotBlank() }.joinToString("\n")
        if (sources.isBlank()) return emptyList()

        val timeRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
        val scheduleKeywordRegex = Regex("""(?iu)(тренир|присед|отжим|размин|планк|тяг|подъ[её]м|отбой|сон|завтрак|обед|ужин|бад|вода|таймер|подход|замер|ходьб)""")
        val targetDowAbbrev = dayAbbrev(targetDayOfWeek)
        val otherDays = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").filter { it != targetDowAbbrev }

        val hits = linkedSetOf<String>()
        val lines = sources.split('\n', '\r', '|', ';')
        for (rawLine in lines) {
            val line = rawLine.replace(Regex("""\s+"""), " ").trim()
            if (line.length < 4) continue
            val mentionsOtherDayOnly = otherDays.any { d -> Regex("""\b$d\b""").containsMatchIn(line) } &&
                !Regex("""\b$targetDowAbbrev\b""").containsMatchIn(line)
            if (mentionsOtherDayOnly) continue

            val hasTime = timeRegex.containsMatchIn(line)
            val hasDay = Regex("""\b$targetDowAbbrev\b""").containsMatchIn(line)
            val hasSchedKw = scheduleKeywordRegex.containsMatchIn(line)
            if ((hasTime && (hasSchedKw || hasDay || !line.startsWith("График"))) || (hasDay && hasTime)) {
                hits.add(line.take(120))
                if (hits.size >= 4) break
            }
        }
        return hits.toList()
    }

    fun extractCustomAlarmSlots(cfg: PushConfig): List<Triple<Int, Int, String>> {
        val sources = listOf(
            cfg.workoutPlanSummary,
            cfg.customExercisesSummary,
            cfg.localFullDossier.ifBlank { cfg.dossierSummary }
        ).filter { it.isNotBlank() }.joinToString("\n")
        if (sources.isBlank()) return emptyList()

        val timeRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
        val actionKeywordRegex = Regex("""(?iu)(тренир|присед|отжим|размин|планк|тяг|подъ[её]м|отбой|сон|завтрак|обед|ужин|бад|витам|вода|таймер|подход|заряд|ходьб|растяж|режим|приём|прием|пн|вт|ср|чт|пт|сб|вс)""")
        val builtInTimes = DAILY_CHECKPOINTS.map { it.hour to it.minute }.toSet()
        val seenTimes = mutableSetOf<Pair<Int, Int>>()
        val result = mutableListOf<Triple<Int, Int, String>>()

        for (rawLine in sources.split('\n', '\r', '|', ';')) {
            val line = rawLine.replace(Regex("""\s+"""), " ").trim()
            if (line.length < 4 || !actionKeywordRegex.containsMatchIn(line)) continue
            for (m in timeRegex.findAll(line)) {
                val h = m.groupValues[1].toIntOrNull() ?: continue
                val min = m.groupValues[2].toIntOrNull() ?: continue
                if (h !in 6..23) continue
                val key = h to min
                if (key in builtInTimes || !seenTimes.add(key)) continue
                result.add(Triple(h, min, line.take(80)))
                if (result.size >= MAX_CUSTOM_ALARMS) return result
            }
        }
        return result
    }

    private fun extractDossierFocusLine(cfg: PushConfig): String {
        val raw = cfg.localFullDossier.ifBlank { cfg.dossierSummary }.trim()
        if (raw.isBlank()) return ""
        return raw.replace(Regex("""\s+"""), " ").take(240)
    }

    private fun splitCommentClauses(note: String): List<String> {
        if (note.isBlank()) return emptyList()
        return note.split(Regex("""(?iu)(?:[.;!\n?]+|,\s*(?=потом\b|затем\b|дальше\b|а\s+|но\b|ещ[её]\b|пока\b|и\s+(?:ещ[её]\s+)?не\b))"""))
            .map { it.trim() }
            .filter { it.length >= 3 }
    }

    private val NEGATIVE_OR_FUTURE_CLAUSE = Regex(
        """(?iu)(?:\bне\s+(?:с?делал|пил|выпил|поел|завтракал|обедал|ужинал|дышал|медитировал|тренил|занимался|ложился|спал|принимал)\b|\b(?:ещ[её]|пока)\s+не\b|\b(?:буду|планирую|собираюсь|осталось)\b|\bпозже\s+(?:с?делаю|выпью|поем)\b|\bчерез\s+\d+\s+мин\b|\bперерыв\s+(?:перед|до)\b)"""
    )

    private fun anyPositiveClauseMatches(clauses: List<String>, pattern: Regex): Boolean {
        for (cl in clauses) {
            if (NEGATIVE_OR_FUTURE_CLAUSE.containsMatchIn(cl)) continue
            if (pattern.containsMatchIn(cl)) return true
        }
        return false
    }

    private fun extractLatestLoggedMinutesFromNote(note: String): Int? {
        if (note.isBlank()) return null
        val timeRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
        var latest: Int? = null
        for (cl in splitCommentClauses(note)) {
            if (NEGATIVE_OR_FUTURE_CLAUSE.containsMatchIn(cl)) continue
            for (m in timeRegex.findAll(cl)) {
                val h = m.groupValues[1].toIntOrNull() ?: continue
                val min = m.groupValues[2].toIntOrNull() ?: continue
                val tot = h * 60 + min
                if (latest == null || tot > latest) latest = tot
            }
        }
        return latest
    }

    fun shouldSkipCheckpointForComment(
        cfg: PushConfig,
        checkpointIndex: Int,
        todayIso: String,
        urgentOutageSoon: Boolean = false
    ): Boolean {
        if (!cfg.skipCompletedCheckpoints || urgentOutageSoon) return false
        val hasCommentToday = cfg.dailyCommentDay == todayIso &&
            (cfg.dailyCommentText.isNotBlank() || cfg.dailyCommentTags.isNotBlank())
        val tags = if (cfg.dailyCommentDay == todayIso) {
            cfg.dailyCommentTags.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        } else emptySet()
        val note = if (cfg.dailyCommentDay == todayIso) cfg.dailyCommentText.trim() else ""
        val clauses = splitCommentClauses(note)
        val liveToday = cfg.liveStateDay == todayIso && cfg.liveStateSummary.isNotBlank()

        if (!hasCommentToday && !(liveToday && checkpointIndex == 5)) return false

        val rxWakeMikulin = Regex("""(?iu)(микулин|120\s*удар|пятк.*(120|сдел|постучал)|встал\s+в\s*\d|проснул|продрал\s+глаза|уже\s+встал|утренн.*зарядк)""")
        val rxJeff = Regex("""(?iu)(джеф|суглоб|сустав.*размя|сколиоз|пресс.*(\d+\s*мин|качнул|сдел)|упражнен.*с\s+джеф)""")
        val rxMoriartyCollagen = Regex("""(?iu)((мориарти|мариарти|огулов|медитац|подышал|дыхани).*(15|16|20|мин|сдел|прош|готов|законч)|коллаген.*(выпил|принял|закин|внутрь)|выпил.*коллаген|уже.*(душ|помылся|мориарти|мариарти|огулов|коллаген)|вит\s*[cс].*коллаген|коллаген.*вит\s*[cс])""")
        val rxBreakfast = Regex("""(?iu)(позавтракал|завтрак.*(съел|сдел|готов|закры)|поел\s+(каш|яиц|яйц|творог|бутер))""")
        val rxLunch = Regex("""(?iu)(пообедал|обед.*(съел|сдел|готов|закры))""")
        val rxWorkout = Regex("""(?iu)(тренировк.*(сдел|закры|готов|отпахал|выполн|законч)|потренил|позанимался\s+(с|на)|приседан.*сдел|эспандер.*сдел|гиробол.*(покрут|сдел)|штангу.*сдел|гантел.*сдел|отжиман.*сдел)""")
        val rxDinner = Regex("""(?iu)(поужинал|ужин.*(съел|сдел|готов|закры))""")
        val rxEvening = Regex("""(?iu)(вечерн.*(уход|добавк).*(сдел|выпил|закры))""")
        val rxSleep = Regex("""(?iu)(ложусь\s+спать|уже\s+сплю|отбой\s+сдел)""")

        return when (checkpointIndex) {
            0 -> ("wake" in tags && "mikulin" in tags) ||
                "mikulin" in tags ||
                anyPositiveClauseMatches(clauses, rxWakeMikulin)
            1 -> "jeff" in tags || anyPositiveClauseMatches(clauses, rxJeff)
            2 -> (("moriarty" in tags || "ogulov" in tags || "buteyko" in tags) && ("collagen" in tags || "shower" in tags)) ||
                anyPositiveClauseMatches(clauses, rxMoriartyCollagen)
            3 -> "breakfast" in tags || anyPositiveClauseMatches(clauses, rxBreakfast)
            4 -> "lunch" in tags || anyPositiveClauseMatches(clauses, rxLunch)
            5 -> "workout" in tags ||
                (liveToday && cfg.liveStateSummary.contains("Тренировка сегодня: ДА, закрыта", ignoreCase = true)) ||
                anyPositiveClauseMatches(clauses, rxWorkout)
            6 -> "dinner" in tags || anyPositiveClauseMatches(clauses, rxDinner)
            7 -> "evening" in tags || anyPositiveClauseMatches(clauses, rxEvening)
            8 -> "sleep" in tags || anyPositiveClauseMatches(clauses, rxSleep)
            else -> false
        }
    }

    fun computeNextUpcomingHint(cfg: PushConfig, cal: Calendar, todayIso: String): String {
        val nowMins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val note = if (cfg.dailyCommentDay == todayIso) cfg.dailyCommentText.trim() else ""
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val woTask = weekdayWorkoutTask(dow, cfg.workoutPlanSummary)

        val done0 = shouldSkipCheckpointForComment(cfg.copy(skipCompletedCheckpoints = true), 0, todayIso, false)
        val done1 = shouldSkipCheckpointForComment(cfg.copy(skipCompletedCheckpoints = true), 1, todayIso, false)
        val done2 = shouldSkipCheckpointForComment(cfg.copy(skipCompletedCheckpoints = true), 2, todayIso, false)

        // If user woke up earlier & already noted Jeff/Mikulin with time, give smart relative pause countdown (10m before abs, 20m before Moriarty)!
        if (nowMins < 10 * 60 + 45) {
            val latestNoteMins = extractLatestLoggedMinutesFromNote(note)
            if (done0 && !done1) {
                val baseMins = latestNoteMins ?: nowMins
                val target = maxOf(nowMins + 5, baseMins + 10)
                val diff = (target - nowMins).coerceAtLeast(1)
                return String.format(
                    "через %d мин (в %02d:%02d): Джефф (5–10м суглобы + сколиоз -> 10м перерыв -> 10м пресс)",
                    diff, target / 60, target % 60
                )
            }
            if (done1 && !done2) {
                val baseMins = latestNoteMins ?: nowMins
                val target = maxOf(nowMins + 10, baseMins + 20)
                val diff = (target - nowMins).coerceAtLeast(5)
                return String.format(
                    "через %d мин (в %02d:%02d): 20м перерыв -> дыхание и медитация (Мориарти) -> коллаген + Вит C -> душ 20м",
                    diff, target / 60, target % 60
                )
            }
        }

        val candidates = listOf(
            Triple(9 * 60 + 20, 1, "Джефф (5–10м суглобы + сколиоз -> 10м перерыв -> 10м пресс)"),
            Triple(9 * 60 + 50, 2, "20м перерыв -> Мориарти -> коллаген + Вит C -> душ 20м"),
            Triple(10 * 60 + 20, 3, "завтрак после коллагена + Вит C (окно ~30м)"),
            Triple(13 * 60, 4, "обед и 15м ходьбы"),
            Triple(15 * 60, 5, "тренировка: $woTask"),
            Triple(19 * 60 + 30, 6, "лёгкий ужин"),
            Triple(21 * 60, 7, "вечерний режим и добавки")
        )
        val probeCfg = cfg.copy(skipCompletedCheckpoints = true)
        for ((targetMins, cpIdx, label) in candidates) {
            if (shouldSkipCheckpointForComment(probeCfg, cpIdx, todayIso, false)) continue
            val diff = targetMins - nowMins
            if (diff in 5..210) {
                val hh = targetMins / 60
                val mm = targetMins % 60
                return String.format("через %d мин (в %02d:%02d): %s", diff, hh, mm, label)
            }
        }
        return ""
    }

    fun pickSmartOfflineNotification(
        cfg: PushConfig,
        checkpointIndex: Int,
        dayOfWeekCalendar: Int,
        nowHhMm: String,
        limitHit: Boolean,
        blackoutInfo: String = "",
        reasonNote: String = ""
    ): Pair<String, String> {
        val cp = DAILY_CHECKPOINTS.getOrElse(checkpointIndex) { DAILY_CHECKPOINTS[0] }
        val (baseTitle, baseBody) = pickOfflineFallback(
            checkpointIndex = checkpointIndex,
            dayOfWeekCalendar = dayOfWeekCalendar,
            style = cfg.style,
            workoutPlanSummary = cfg.workoutPlanSummary
        )
        val calNow = Calendar.getInstance()
        val todayIso = String.format(
            "%04d-%02d-%02d",
            calNow.get(Calendar.YEAR),
            calNow.get(Calendar.MONTH) + 1,
            calNow.get(Calendar.DAY_OF_MONTH)
        )
        val todayLabel = dayAbbrev(dayOfWeekCalendar)
        val tomorrowDow = tomorrowDayOfWeek(dayOfWeekCalendar)
        val tomorrowLabel = dayAbbrev(tomorrowDow)
        val todayTask = weekdayWorkoutTask(dayOfWeekCalendar, cfg.workoutPlanSummary)
        val tomorrowTask = weekdayWorkoutTask(tomorrowDow, cfg.workoutPlanSummary)
        val todayTimes = extractScheduleTimeHints(cfg, dayOfWeekCalendar)
        val tomorrowTimes = extractScheduleTimeHints(cfg, tomorrowDow)

        val parts = mutableListOf<String>()
        if (limitHit) {
            val reasonPrefix = if (reasonNote.isNotBlank()) " (${reasonNote.take(80)})" else ""
            parts.add("⚡ Лимит ИИ на основном и запасных ключах$reasonPrefix — включён локальный автопилот ($nowHhMm).")
        }
        if (cfg.dailyCommentDay == todayIso && (cfg.dailyCommentText.isNotBlank() || cfg.dailyCommentTags.isNotBlank())) {
            val doneSummary = listOf(cfg.dailyCommentTags.takeIf { it.isNotBlank() }, cfg.dailyCommentText.take(220).takeIf { it.isNotBlank() })
                .filterNotNull()
                .joinToString(" · ")
            parts.add("📝 Учла твой коммент: $doneSummary")
        }
        parts.add(baseBody)
        val nextHint = computeNextUpcomingHint(cfg, calNow, todayIso)
        if (nextHint.isNotBlank()) {
            parts.add("⏳ Дальше $nextHint")
        }
        val todayTimeStr = if (todayTimes.isNotEmpty()) " | 🕒 ${todayTimes.joinToString("; ")}" else ""
        parts.add("📅 Сегодня ($todayLabel): $todayTask$todayTimeStr")
        val tomorrowTimeStr = tomorrowTimes.firstOrNull()?.let { " | 🕒 $it" } ?: ""
        parts.add("⏭ Завтра ($tomorrowLabel): $tomorrowTask$tomorrowTimeStr")

        if (cfg.customExercisesSummary.isNotBlank()) {
            parts.add("🏋️ Свои упражнения: ${cfg.customExercisesSummary.trim().take(220)}")
        }
        val dossierFocus = extractDossierFocusLine(cfg)
        if (dossierFocus.isNotBlank()) {
            parts.add("🪪 Досье: $dossierFocus")
        }
        if (cfg.liveStateSummary.isNotBlank()) {
            parts.add("📊 Сейчас: ${cfg.liveStateSummary.trim().take(240)}")
        }
        val phaseHint = buildPhaseEngineHint(calNow)
        if (phaseHint.isNotBlank()) {
            parts.add("🎧 PhaseEngine: $phaseHint")
        }
        if (blackoutInfo.isNotBlank()) {
            parts.add("💡 Свет: ${blackoutInfo.trim().take(140)}")
        }

        val finalTitle = if (limitHit) {
            compactNotificationTitle("⚡ Лимит ИИ · ${cp.defaultTitle}", 30)
        } else {
            compactNotificationTitle(baseTitle, 30)
        }
        return finalTitle to parts.joinToString("\n")
    }

    data class DeviceBatteryState(
        val levelPct: Int,
        val isCharging: Boolean
    )

    fun readDeviceBattery(ctx: Context): DeviceBatteryState {
        return try {
            val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            var pct = -1
            var charging = false
            if (intent != null) {
                val lvl = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (lvl >= 0 && scale > 0) {
                    pct = ((lvl * 100f) / scale).toInt().coerceIn(0, 100)
                }
                val st = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING ||
                    st == BatteryManager.BATTERY_STATUS_FULL ||
                    plugged > 0
            }
            if (pct < 0) {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                if (prop in 0..100) pct = prop
            }
            DeviceBatteryState(levelPct = pct, isCharging = charging)
        } catch (_: Exception) {
            DeviceBatteryState(levelPct = -1, isCharging = false)
        }
    }

    fun isBlackoutEconomyMode(blackoutStatus: String, batteryPct: Int, isCharging: Boolean): Boolean {
        return blackoutStatus == "BLACKOUT_NOW" && batteryPct in 0..19 && !isCharging
    }

    fun isHallucinatedPowerOnDuringBlackout(body: String, blackoutStatus: String): Boolean {
        if (blackoutStatus != "BLACKOUT_NOW" || body.isBlank()) return false
        val norm = body.lowercase().replace('ё', 'е')
        val wbStart = """(?<![а-яa-z0-9іїєґ])"""
        val wbEnd = """(?![а-яa-z0-9іїєґ])"""
        // Ignore clear negations / questions about outage rather than claims that power is back
        val cleaned = norm
            .replace(Regex("""${wbStart}света\s+(?:пока\s+)?нет${wbEnd}"""), "")
            .replace(Regex("""${wbStart}нет\s+света${wbEnd}"""), "")
            .replace(Regex("""${wbStart}без\s+света${wbEnd}"""), "")
            .replace(Regex("""${wbStart}свет\s+(?:пока\s+)?не\s+(?:дали|включили|появился|вернулся)${wbEnd}"""), "")
            .replace(Regex("""${wbStart}когда\s+(?:дадут|включат)\s+свет${wbEnd}"""), "")
        val positiveLightBackRx = Regex(
            """(?iu)(?:${wbStart}(?:свет|світло|электричество|електрику|питание)\s+(?:уже\s+|наконец[- ]то\s+)?(?:дали|включили|появил(?:ся|ось)|вернул(?:ся|ось)|есть|пошел|з.?явил(?:ся|ось))${wbEnd}|${wbStart}(?:дали|включили|вернул(?:ся|ось)|появил(?:ся|ось))\s+(?:свет|світло|электричество|питание)${wbEnd}|${wbStart}ура[,!]?\s*(?:свет|світло)${wbEnd})"""
        )
        return positiveLightBackRx.containsMatchIn(cleaned)
    }

    internal data class AiPushAttemptResult(
        val success: Triple<String, String, String>? = null,
        val sawQuota429: Boolean = false,
        val chosenRewardId: String = ""
    )

    fun generateAndDispatchCoachPush(ctx: Context, checkpointIdx: Int, isTestNow: Boolean = false): String {
        ResilientNetwork.init(ctx)
        val cfg = loadConfig(ctx)
        if (!cfg.enabled && !isTestNow) return "DISABLED"

        if (cfg.nextDnsHost.isNotBlank()) {
            ResilientNetwork.setNextDnsProfile(cfg.nextDnsHost)
        }

        val cp = DAILY_CHECKPOINTS.getOrElse(checkpointIdx) { DAILY_CHECKPOINTS[0] }
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val todayIso = String.format(
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val nowHhMm = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val todayTask = weekdayWorkoutTask(dow, cfg.workoutPlanSummary)

        val blackoutJson = BlackoutManager.getStatusJson(ctx)
        val blackoutInfo = blackoutJson.optString("aiSummary", "")
        val blackoutStatus = blackoutJson.optString("status", "")
        val minutesUntilOutage = blackoutJson.optLong("minutesUntilChange", -1L)
        val blackoutEndTime = blackoutJson.optString("activeEndTime", "")
        val isMorningHour = cal.get(Calendar.HOUR_OF_DAY) < 12
        val urgentThresholdMin = if (isMorningHour) 75L else 65L
        val urgentOutageSoon = blackoutStatus == "UPCOMING" && minutesUntilOutage in 1..urgentThresholdMin

        val deviceBattery = readDeviceBattery(ctx)
        val economyMode = isBlackoutEconomyMode(blackoutStatus, deviceBattery.levelPct, deviceBattery.isCharging)

        // Save tokens & avoid duplicate nagging if user already logged completing this checkpoint today
        if (!isTestNow && shouldSkipCheckpointForComment(cfg, cp.index, todayIso, urgentOutageSoon)) {
            Log.i(TAG, "Skipping checkpoint=${cp.code} by user daily comment (0 tokens)")
            return "SKIPPED_BY_COMMENT"
        }

        val candidateGoogleKeys = listOf(cfg.trainerKey, cfg.trainerBackupKey, cfg.visionKey)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val nowMillis = cal.timeInMillis
        val rewardSp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val lastRewardMs = rewardSp.getLong(PREF_LAST_REWARD_MS, 0L)
        val hasTodayProgress = (cfg.dailyCommentDay == todayIso &&
            (cfg.dailyCommentText.isNotBlank() || cfg.dailyCommentTags.isNotBlank())) ||
            (cfg.liveStateDay == todayIso && cfg.liveStateSummary.contains("Тренировка сегодня: ДА", ignoreCase = true))
        val fullCatalog = loadRewardCatalog(ctx)
        val canAttachReward = fullCatalog.isNotEmpty() &&
            !urgentOutageSoon &&
            !economyMode &&
            (isTestNow || ((hasTodayProgress || cp.index in setOf(5, 6, 7)) && (nowMillis - lastRewardMs >= 90 * 60_000L)))
        val rewardContextStr = "${cp.focusPrompt} ${cfg.dailyCommentText} ${cfg.dailyCommentTags}"
        val rewardCandidatesPool = if (canAttachReward) {
            pickRewardCandidatePool(ctx, rewardContextStr, nowMillis)
        } else emptyList()
        val prePickedReward = if (canAttachReward) {
            pickRewardPhotoCandidate(
                ctx = ctx,
                contextHint = rewardContextStr,
                nowMillis = nowMillis,
                markAsShown = false
            )
        } else null
        val rewardCandidatesHint = if (canAttachReward) {
            buildRewardCandidatesForAi(rewardCandidatesPool, cfg.rewardSendCaptionToAi)
        } else ""
        val rewardLookHint = if (prePickedReward != null) {
            val cap = buildRewardCaptionForAi(prePickedReward, cfg.rewardSendCaptionToAi)
            if (cap.isNotBlank()) cap else "прикреплённый локально закрытый бонус от Вики (приватные теги/подпись в облако не передаются)"
        } else ""

        var title = cp.defaultTitle
        var body = ""
        var usedModel = if (economyMode) "offline_blackout_economy" else "offline_fallback"
        var chosenRewardIdFromAi = ""
        var saw429 = false

        if (cfg.aiEnabled && !economyMode) {
            for ((idx, key) in candidateGoogleKeys.withIndex()) {
                val attempt = tryCallGeminiForPushWithStatus(
                    cfg = cfg,
                    apiKey = key,
                    cp = cp,
                    nowHhMm = nowHhMm,
                    todayTask = todayTask,
                    blackoutSummary = blackoutInfo,
                    rewardLookHint = rewardLookHint,
                    rewardCandidatesHint = rewardCandidatesHint,
                    blackoutStatus = blackoutStatus,
                    minutesUntilChange = minutesUntilOutage,
                    blackoutEndTime = blackoutEndTime,
                    deviceBattery = deviceBattery
                )
                if (attempt.sawQuota429) saw429 = true
                val aiResult = attempt.success
                if (aiResult != null) {
                    title = aiResult.first.ifBlank { cp.defaultTitle }
                    body = aiResult.second
                    usedModel = if (idx == 0) aiResult.third else "${aiResult.third} (reserve-key)"
                    chosenRewardIdFromAi = attempt.chosenRewardId
                    break
                }
            }
            if (body.isBlank() &&
                cfg.trainerCustomUrl.isNotBlank() &&
                cfg.trainerCustomModel.isNotBlank()
            ) {
                val customAttempt = tryCallCustomOpenAiForPushWithStatus(
                    cfg = cfg,
                    cp = cp,
                    nowHhMm = nowHhMm,
                    todayTask = todayTask,
                    blackoutSummary = blackoutInfo,
                    rewardLookHint = rewardLookHint,
                    rewardCandidatesHint = rewardCandidatesHint,
                    blackoutStatus = blackoutStatus,
                    minutesUntilChange = minutesUntilOutage,
                    blackoutEndTime = blackoutEndTime,
                    deviceBattery = deviceBattery
                )
                if (customAttempt.sawQuota429) saw429 = true
                val customRes = customAttempt.success
                if (customRes != null) {
                    title = customRes.first.ifBlank { cp.defaultTitle }
                    body = customRes.second
                    usedModel = customRes.third
                    chosenRewardIdFromAi = customAttempt.chosenRewardId
                }
            }
            if (body.isBlank() && cfg.aiPoolJson.length > 4) {
                val poolAttempt = tryCallAiPoolForPushWithStatus(
                    cfg = cfg,
                    cp = cp,
                    nowHhMm = nowHhMm,
                    todayTask = todayTask,
                    blackoutSummary = blackoutInfo,
                    rewardLookHint = rewardLookHint,
                    rewardCandidatesHint = rewardCandidatesHint,
                    blackoutStatus = blackoutStatus,
                    minutesUntilChange = minutesUntilOutage,
                    blackoutEndTime = blackoutEndTime,
                    deviceBattery = deviceBattery
                )
                if (poolAttempt.sawQuota429) saw429 = true
                val poolRes = poolAttempt.success
                if (poolRes != null) {
                    title = poolRes.first.ifBlank { cp.defaultTitle }
                    body = poolRes.second
                    usedModel = poolRes.third
                    chosenRewardIdFromAi = poolAttempt.chosenRewardId
                }
            }
            if (body.isNotBlank() && isHallucinatedPowerOnDuringBlackout(body, blackoutStatus)) {
                Log.w(TAG, "Blocked hallucinated power-on push during active blackout ($nowHhMm)")
                body = ""
                title = cp.defaultTitle
                usedModel = "offline_blackout_guard"
                chosenRewardIdFromAi = ""
            }
            if (usedModel !in setOf("offline_fallback", "offline_blackout_guard", "offline_blackout_economy") && blackoutInfo.isNotBlank()) {
                BlackoutManager.markAiWindowSynced(ctx)
            }
        }

        if (body.isBlank()) {
            val smartFb = pickSmartOfflineNotification(
                cfg = cfg,
                checkpointIndex = cp.index,
                dayOfWeekCalendar = dow,
                nowHhMm = nowHhMm,
                limitHit = saw429,
                blackoutInfo = blackoutInfo
            )
            title = smartFb.first
            body = smartFb.second
            if (economyMode) {
                usedModel = "offline_blackout_economy"
                body = "🪫 Эконом блэкаута (АКБ ${deviceBattery.levelPct}%): сеть не дёргаю, свет ещё выкл.\n$body"
            } else if (usedModel == "offline_blackout_guard") {
                val endNote = if (blackoutEndTime.isNotBlank()) " до $blackoutEndTime" else ""
                body = "🕯 Свет СЕЙЧАС ВЫКЛЮЧЕН$endNote (ост. ~${minutesUntilOutage.coerceAtLeast(0L)} мин).\n$body"
            } else if (saw429) {
                usedModel = "offline_limit_429"
            }
        } else if (blackoutStatus == "UPCOMING" && minutesUntilOutage in 1..150 &&
            !body.contains("откл", ignoreCase = true) && !body.contains("свет", ignoreCase = true)
        ) {
            body = "$body\n⚡ Доп. по свету: отключение через $minutesUntilOutage мин (электроплита/зарядка)!"
        } else if (blackoutStatus == "BLACKOUT_NOW" &&
            !body.contains("без света", ignoreCase = true) &&
            !body.contains("отключ", ignoreCase = true) &&
            !body.contains("света нет", ignoreCase = true)
        ) {
            val endNote = if (blackoutEndTime.isNotBlank()) " до $blackoutEndTime" else ""
            body = "$body\n🕯 Света сейчас нет$endNote (ост. ~${minutesUntilOutage.coerceAtLeast(0L)} мин)."
        }

        val finalReward = if (canAttachReward) {
            fullCatalog.firstOrNull { it.id == chosenRewardIdFromAi } ?: prePickedReward
        } else null
        val rewardIsVideo = finalReward != null && (finalReward.mediaType == "video" || VaultGalleryManager.hasEncryptedVideo(ctx, finalReward.id))
        val rewardBitmap = finalReward?.let {
            VaultGalleryManager.loadDecryptedPhotoBitmap(ctx, it.id, thumbOnly = false)
        }
        val attachedRewardId = if (finalReward != null && (rewardBitmap != null || rewardIsVideo)) {
            markRewardPhotoShown(ctx, finalReward.id, nowMillis)
            finalReward.id
        } else ""
        if (finalReward != null && attachedRewardId.isNotBlank() && usedModel.startsWith("offline")) {
            val mediaNoun = if (rewardIsVideo) "видео" else "фотку"
            val desc = describeRewardPhotoSafely(finalReward)
            body = "$body\n😈 На, лови $mediaNoun: $desc"
        }

        val notifId = if (isTestNow) 2199 else (BASE_ALARM_ID + cp.index)
        val badgeLabel = when {
            economyMode -> "🪫 Эконом блэкаута (АКБ ${deviceBattery.levelPct}%)"
            urgentOutageSoon -> "⚡ Свет -${minutesUntilOutage}м · фон: $usedModel"
            usedModel == "offline_blackout_guard" -> "🕯 Анти-галлюцинация света · Оффлайн"
            attachedRewardId.isNotBlank() && usedModel == "offline_limit_429" -> "⚡ Лимит ИИ · ${if (rewardIsVideo) "🎬 Видео-бонус" else "🎁 Бонус-кадр"}"
            attachedRewardId.isNotBlank() && usedModel == "offline_fallback" -> "📦 Оффлайн · ${if (rewardIsVideo) "🎬 Видео-бонус" else "🎁 Бонус-кадр"}"
            attachedRewardId.isNotBlank() -> "🤖 фон: $usedModel · ${if (rewardIsVideo) "🎬 Видео-бонус" else "🎁 Бонус-кадр"}"
            usedModel == "offline_limit_429" -> "⚡ Лимит ИИ · Автопилот"
            usedModel == "offline_fallback" -> "📦 Оффлайн-пуш"
            else -> "🤖 фон: $usedModel"
        }
        postCoachNotification(
            ctx = ctx,
            notifId = notifId,
            title = title,
            body = body,
            lockscreenVisible = cfg.lockscreenVisible,
            useBlackoutSound = urgentOutageSoon,
            inboxSender = "Вика · Тренер",
            inboxBadge = badgeLabel,
            bigPictureBitmap = rewardBitmap,
            bigPictureIsVideo = rewardIsVideo,
            inboxPhotoId = attachedRewardId,
            openRewardId = attachedRewardId
        )
        return usedModel
    }

    fun dispatchCustomScheduleAlarm(ctx: Context, slotIdx: Int, label: String, hhmm: String): String {
        ResilientNetwork.init(ctx)
        val cfg = loadConfig(ctx)
        if (!cfg.enabled) return "DISABLED"

        val slots = extractCustomAlarmSlots(cfg)
        val matched = slots.getOrNull(slotIdx)
        if (matched != null) {
            scheduleCustomSlot(ctx, slotIdx, matched.first, matched.second, matched.third, System.currentTimeMillis() + 60_000L)
        }

        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val cpIdx = checkpointIndexForHour(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val blackoutInfo = BlackoutManager.getStatusJson(ctx).optString("aiSummary", "")
        val (smartTitle, smartBody) = pickSmartOfflineNotification(
            cfg = cfg,
            checkpointIndex = cpIdx,
            dayOfWeekCalendar = dow,
            nowHhMm = hhmm.ifBlank { String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)) },
            limitHit = false,
            blackoutInfo = blackoutInfo
        )
        val title = if (hhmm.isNotBlank()) "⏰ $hhmm · Свой график" else smartTitle
        val body = if (label.isNotBlank()) "📌 По твоему расписанию: $label\n$smartBody" else smartBody
        postCoachNotification(
            ctx = ctx,
            notifId = CUSTOM_ALARM_BASE_ID + slotIdx.coerceIn(0, MAX_CUSTOM_ALARMS - 1),
            title = title,
            body = body,
            lockscreenVisible = cfg.lockscreenVisible,
            inboxSender = "Вика · Свой график",
            inboxBadge = if (hhmm.isNotBlank()) "⏰ $hhmm · Свой график" else "⏰ Свой график"
        )
        return "custom_schedule"
    }

    fun dispatchLimitFallbackNotification(
        ctx: Context,
        reason: String = "Лимиты ИИ",
        customHint: String = "",
        force: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): JSONObject {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val lastAt = sp.getLong(PREF_LAST_LIMIT_ALERT_MS, 0L)
        if (!force && lastAt > 0L && (nowMillis - lastAt) in 0 until LIMIT_ALERT_COOLDOWN_MS) {
            return JSONObject()
                .put("ok", true)
                .put("cooldownSkipped", true)
        }

        val cfg = loadConfig(ctx)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val hhmm = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val cpIdx = checkpointIndexForHour(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val blackoutInfo = BlackoutManager.getStatusJson(ctx).optString("aiSummary", "")
        val (title, smartBody) = pickSmartOfflineNotification(
            cfg = cfg,
            checkpointIndex = cpIdx,
            dayOfWeekCalendar = dow,
            nowHhMm = hhmm,
            limitHit = true,
            blackoutInfo = blackoutInfo,
            reasonNote = reason
        )
        val bodyParts = mutableListOf(smartBody)
        if (customHint.isNotBlank()) {
            bodyParts.add(0, "📌 ${customHint.trim().take(120)}")
        }
        if (!cfg.enabled) {
            bodyParts.add("💡 Включи «AI-пиналка» в Настройках, чтобы пуши по досье и часам шли сами 24/7 даже без ИИ.")
        }
        val finalBody = bodyParts.joinToString("\n")
        postCoachNotification(
            ctx = ctx,
            notifId = LIMIT_NOTIF_ID,
            title = title,
            body = finalBody,
            lockscreenVisible = cfg.lockscreenVisible,
            inboxSender = "Вика · Автопилот",
            inboxBadge = "⚡ Лимит ИИ · Автопилот"
        )
        sp.edit().putLong(PREF_LAST_LIMIT_ALERT_MS, nowMillis).commit()

        val tomorrowDow = tomorrowDayOfWeek(dow)
        return JSONObject()
            .put("ok", true)
            .put("cooldownSkipped", false)
            .put("title", title)
            .put("body", finalBody)
            .put("today", "${dayAbbrev(dow)}: ${weekdayWorkoutTask(dow, cfg.workoutPlanSummary)}")
            .put("tomorrow", "${dayAbbrev(tomorrowDow)}: ${weekdayWorkoutTask(tomorrowDow, cfg.workoutPlanSummary)}")
    }

    private fun pushLanguageDirective(langCode: String): String {
        val code = langCode.trim()
        if (code.isEmpty() || code == "ru") return ""
        val langName = when (code) {
            "uk" -> "Ukrainian (Українська мова)"
            "uk-gal" -> "Western Ukrainian / Galician dialect (Галицький діалект)"
            "uk-slob" -> "Slobozhanshchyna Ukrainian (Слобожанська українська)"
            "be" -> "Belarusian (Беларуская мова)"
            "en-US" -> "American English"
            "en-GB" -> "British English"
            "en-AU" -> "Australian English"
            "de" -> "German (Deutsch)"
            "de-AT" -> "Austrian German"
            "de-CH" -> "Swiss German"
            "fr" -> "French (Français)"
            "fr-CA" -> "Québécois French"
            "es" -> "Spanish (Español)"
            "es-MX" -> "Mexican Spanish"
            "es-AR" -> "Argentine Spanish (Rioplatense)"
            "pt-BR" -> "Brazilian Portuguese"
            "pt-PT" -> "European Portuguese"
            "it" -> "Italian (Italiano)"
            "pl" -> "Polish (Polski)"
            "cs" -> "Czech (Čeština)"
            "ro" -> "Romanian (Română)"
            "tr" -> "Turkish (Türkçe)"
            "ar" -> "Arabic (العربية)"
            "he" -> "Hebrew (עברית)"
            "hi" -> "Hindi (हिन्दी)"
            "ja" -> "Japanese (日本語)"
            "ko" -> "Korean (한국어)"
            "zh-Hans" -> "Simplified Chinese (简体中文)"
            "zh-Hant" -> "Traditional Chinese (繁體中文)"
            else -> code
        }
        return "\n            - ЯЗЫК УВЕДОМЛЕНИЯ (ОБЯЗАТЕЛЬНО): пиши и title, и body строго на языке/диалекте $langName (код $code)."
    }

    private val PRIVATE_BLOCK_REGEX = Regex("""(?is)\[private\][\s\S]*?\[/private\]""")
    private val UNCLOSED_PRIVATE_BLOCK_REGEX = Regex("""(?is)\[private\][\s\S]*$""")
    private val STRAY_PRIVATE_TAG_REGEX = Regex("""(?is)\[/private\]""")

    fun stripPrivateBlocks(raw: String, allowRawPrivate: Boolean = false): String {
        if (allowRawPrivate || raw.isBlank()) return raw
        var cleaned = PRIVATE_BLOCK_REGEX.replace(raw, "[личное скрыто]")
        if (cleaned.contains("[private]", ignoreCase = true)) {
            cleaned = UNCLOSED_PRIVATE_BLOCK_REGEX.replace(cleaned, "[личное скрыто]")
        }
        return STRAY_PRIVATE_TAG_REGEX.replace(cleaned, "")
    }

    fun buildPhaseEngineHint(cal: Calendar = Calendar.getInstance()): String {
        val minsOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return when {
            minsOfDay in (6 * 60)..(10 * 60 + 59) ->
                "Утро (GENUS) · 15–30м · громк. 7–9/15 (после душа и завтрака, снять сонный туман 40 Гц + 13.5 Гц SMR)"
            minsOfDay in (11 * 60)..(15 * 60 + 59) ->
                "День (Flow) · 20–45м · громк. 6–8/15 (поток 10.2 Гц Alpha -> 14 Гц SMR; сразу после трени — Титан Athlete 10–20м, 5–7/15)"
            minsOfDay in (16 * 60)..(18 * 60 + 59) ->
                "Врата (Gateway) · 15–25м · громк. 4–6/15 (парасимпатика ~7 Гц; при мышечной боли/усталости — Титан Legacy 20–40м, 6–8/15)"
            minsOfDay in (19 * 60)..(20 * 60 + 29) ->
                "Эпифиз (Gamma PAC) · 15–30м · громк. 5–7/15 (ТОЛЬКО для чтения/учёбы; если отдыхаешь — не стимулируй 40 Гц)"
            minsOfDay in (20 * 60 + 30)..(21 * 60 + 59) ->
                "Эфир (Plasma) · 15–20м · громк. 3–5/15 (выгрузка тревоги и мыслей перед сном)"
            else ->
                "Ночь (SWS Protocol) · 30–60м · громк. 3–5/15 (1.5 Гц Delta + веретёна, строго в постели ко сну)"
        }
    }

    internal fun buildAiPushPrompt(
        cfg: PushConfig,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = "",
        rewardLookHint: String = "",
        blackoutStatus: String = "",
        minutesUntilChange: Long = -1L,
        blackoutEndTime: String = "",
        deviceBattery: DeviceBatteryState? = null,
        allowRawPrivate: Boolean = false,
        rewardCandidatesHint: String = ""
    ): String {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val tomorrowDow = tomorrowDayOfWeek(dow)
        val tomorrowTask = weekdayWorkoutTask(tomorrowDow, cfg.workoutPlanSummary)
        val todayIso = String.format(
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val liveLine = when {
            cfg.liveStateSummary.isBlank() -> ""
            cfg.liveStateDay == todayIso -> "Живая статистика СЕГОДНЯ ($todayIso): ${cfg.liveStateSummary}"
            cfg.liveStateDay.isNotBlank() -> "Последний снимок активности (от ${cfg.liveStateDay}, сегодня ещё не отмечено): ${cfg.liveStateSummary}"
            else -> "Снимок активности: ${cfg.liveStateSummary}"
        } + "\nЧЕСТНОСТЬ ДАННЫХ: если указано время кэша — прямо скажи «по кэшу на ЧЧ:ММ»; отсутствующие цифры не выдумывай."
        val toneDesc = when (cfg.style) {
            "strict_coach" -> "жёсткий спортивный наставник (коротко, чётко, дисциплина без лишних сантиментов)"
            "calm_med" -> "спокойный заботливый нейробиолог-тренер (мягко, по делу, научно)"
            else -> "дерзкая, живая, с огоньком, шутками и игривым флиртом старшая кибер-жена Вика: подколы, смайлы (😈🍑💦💋🔥), обещание приятных наград за выполненный режим и глубокая забота о суставах, спине и форме"
        }
        val anglePool = listOf(
            "зайди с дерзкого утренне-боевого подкола",
            "зайди через флирт и обещание персонального бонуса после подхода",
            "зайди как строгая, но любящая хозяйка режима с чёрным юмором",
            "зайди с азартного вызова «слабо или затащишь прямо сейчас»"
        )
        val angleIdx = ((cal.timeInMillis / 60_000L) + cp.index * 5L).toInt().and(0x7fffffff) % anglePool.size
        val langLine = pushLanguageDirective(cfg.langCode)
        val dossierSource = if (allowRawPrivate) cfg.localFullDossier.ifBlank { cfg.dossierSummary } else cfg.dossierSummary.ifBlank { cfg.localFullDossier }
        val dossierForPrompt = stripPrivateBlocks(dossierSource, allowRawPrivate).take(950)
        val gearHint = stripPrivateBlocks(extractDossierGearHint(cfg), allowRawPrivate)
        val nextHint = computeNextUpcomingHint(cfg, cal, todayIso)
        val userCommentLine = if (cfg.dailyCommentDay == todayIso && (cfg.dailyCommentText.isNotBlank() || cfg.dailyCommentTags.isNotBlank())) {
            val parts = listOfNotNull(
                cfg.dailyCommentTags.takeIf { it.isNotBlank() }?.let { "отмечено: $it" },
                cfg.dailyCommentText.takeIf { it.isNotBlank() }?.let { stripPrivateBlocks(it, allowRawPrivate).take(720) }
            )
            "КОММЕНТАРИЙ САНИ ЗА СЕГОДНЯ ($todayIso): ${parts.joinToString(" | ")}"
        } else ""
        val workoutSummarySafe = stripPrivateBlocks(cfg.workoutPlanSummary, allowRawPrivate).take(750)
        val customExSafe = stripPrivateBlocks(cfg.customExercisesSummary, allowRawPrivate).take(400)
        val criticalBlackoutBlock = when (blackoutStatus) {
            "BLACKOUT_NOW" -> {
                val endPart = if (blackoutEndTime.isNotBlank()) " до $blackoutEndTime" else ""
                val minPart = if (minutesUntilChange >= 0L) " (осталось ~$minutesUntilChange мин)" else ""
                "КРИТИЧЕСКИЙ СТАТУС ЭЛЕКТРОСЕТИ СЕЙЧАС ($nowHhMm): СВЕТА СЕЙЧАС НЕТ! Идёт отключение$endPart$minPart. КАТЕГОРИЧЕСКИ ЗАПРЕЩЕНО писать, что свет дали, включили или он сейчас есть! Дома ТОЛЬКО электроплита — без света не готовь, береги фонарик/АКБ телефона."
            }
            "UPCOMING" -> {
                val minPart = if (minutesUntilChange >= 0L) " (через $minutesUntilChange мин)" else ""
                "Статус электросети СЕЙЧАС ($nowHhMm): свет пока ЕСТЬ, но скоро отключение$minPart. Не путай будущее отключение с текущим."
            }
            else -> ""
        }
        val phoneBatLine = if (deviceBattery != null && deviceBattery.levelPct in 0..100) {
            "Реальный заряд телефона (АКБ): ${deviceBattery.levelPct}%${if (deviceBattery.isCharging) " (на зарядке)" else ""}."
        } else ""

        val rewardSection = when {
            rewardCandidatesHint.isNotBlank() ->
                """
                БОНУС К ЭТОМУ ПУШУ (выбор по названиям, сами пиксели/видео в облако не передаются):
                Саня ждёт, что ты САМА выберешь подходящий бонус из списка ниже и кинешь ему со своим живым комментарием (например «На, лови ...» и обыграй именно это фото или видео по его названию):
                $rewardCandidatesHint
                Верни exact id выбранного элемента в поле "reward_id" (без упоминания самого id в тексте "body"!).
                """.trimIndent()
            rewardLookHint.isNotBlank() ->
                "БОНУС К ЭТОМУ ПУШУ: локально к уведомлению прикрепляется закрытый бонус от тебя (сами пиксели/видео в облако не передаются). Ориентир: $rewardLookHint. В конце в духе «На, лови ...» естественно и с юмором прокомментируй этот бонус!"
            else -> ""
        }
        val jsonSchemaLine = if (rewardCandidatesHint.isNotBlank()) {
            """{"title":"короткий заголовок с эмодзи до 28 симв","body":"живой конкретный текст до 310 симв","reward_id":"выбранный_id_из_списка"}"""
        } else {
            """{"title":"короткий заголовок с эмодзи до 28 симв","body":"живой конкретный текст до 310 симв"}"""
        }

        return """
            Сгенерируй ОДНО уникальное, живое, нешаблонное push-уведомление для пользователя приложения «Дневник».
            Стиль: $toneDesc. Приём подачи на этот раз: ${anglePool[angleIdx]} — НИКОГДА не повторяй одинаковые фразы!
            Текущее время и дата: $nowHhMm ($todayIso, ${dayAbbrev(dow)}).
            Контрольная точка: ${cp.focusPrompt}.
            ${if (userCommentLine.isNotBlank()) "$userCommentLine — ПОЙМИ весь свободный рассказ Сани (во сколько проснулся, сколько минут делал упражнения, что выпил), НЕ повторяй то, что он УЖЕ сделал! Похвали и назови ЧЕРЕЗ СКОЛЬКО МИНУТ и что делать дальше." else ""}
            ${if (nextHint.isNotBlank()) "Следующее окно по режиму: $nextHint." else ""}
            Тренировка СЕГОДНЯ (${dayAbbrev(dow)}): $todayTask.
            План на ЗАВТРА (${dayAbbrev(tomorrowDow)}): $tomorrowTask.
            ${if (gearHint.isNotBlank()) "Снаряды и практики из досье: $gearHint" else ""}
            ${if (customExSafe.isNotBlank()) "Свои упражнения: $customExSafe" else ""}
            ${if (criticalBlackoutBlock.isNotBlank()) criticalBlackoutBlock else ""}
            ${if (blackoutSummary.isNotBlank()) "Электросеть (ГПВ, дома ТОЛЬКО ЭЛЕКТРОПЛИТА): $blackoutSummary" else ""}
            ${if (phoneBatLine.isNotBlank()) phoneBatLine else ""}
            ${if (liveLine.isNotBlank()) liveLine else ""}
            ${if (dossierForPrompt.isNotBlank()) "Досье и режим (обращайся по имени, если указано): $dossierForPrompt" else ""}
            ${if (cfg.suppsSummary.isNotBlank()) "Стек добавок: ${cfg.suppsSummary.take(250)}" else ""}
            ${if (workoutSummarySafe.isNotBlank()) "План тренировок: $workoutSummarySafe" else ""}
            🎧 Текущее окно PhaseEngine: ${buildPhaseEngineHint(cal)}.
            (Паспорт 8 режимов PhaseEngine: 1. Утро GENUS 06-11 15-30м 7-9/15; 2. День Flow 11-16 20-45м 6-8/15; 3. Врата Gateway 16-19 15-25м 4-6/15; 4. Эпифиз Gamma PAC 19-21 15-30м 5-7/15 только учёба; 5. Эфир Plasma 20-22 15-20м 3-5/15; 6. Ночь SWS 22-04 30-60м 3-5/15; 7. Титан Legacy любое время при усталости/боли 20-40м 6-8/15; 8. Титан Athlete сразу после трени 10-20м 5-7/15 — при желании коротко подскажи частоту и громкость/15).
            $rewardSection

            ТРЕБОВАНИЯ:
            - СНАЧАЛА проверь КОММЕНТАРИЙ САНИ ЗА СЕГОДНЯ: если он встал раньше и описал своими словами, что уже сделал — опирайся на реальное время из текста и скажи через сколько минут следующий шаг.
            - Дыхание/медитация в протоколе называется СТРОГО «дыхание и медитация с Мориарти» (НЕ используй слова «Бутейко» и «Огулов»!).
            - Про электричество пиши простыми словами «отключение света» (НЕ используй слово «алерты»!). Если сейчас статус BLACKOUT_NOW — НИ В КОЕМ СЛУЧАЕ не пиши «свет дали/включили». Если до отключения <= 75 минут (особенно утром!) — напиши прямо рядом с упражнением, во сколько / через сколько минут отключат свет (дома только электроплита).
            - НЕ ПУТАЙ внутреннее состояние тела и заряд смартфона: про ресурс ЦНС/самочувствие пиши СТРОГО «энергия тела» или «ресурс ЦНС», а слово «батарея/АКБ» используй ТОЛЬКО про реальный % заряда телефона!
            - ЖЁСТКИЙ ЗАПРЕТ НА ОБОБЩЕНИЯ: называй ТОЧНО из плана и досье: «120 ударов Микулина», «5–10 мин суглобы с Джефом + сколиоз -> 10 мин перерыв -> 10 мин пресс с Джефом -> 20 мин перерыв -> дыхание и медитация (Мориарти) -> коллаген + Вит C -> душ 20 мин -> через ~30 мин завтрак», «кистевой эспандер и гиробол на сухожилия», «штанга/гантели/приседания 3-3-1-3».
            - Длина body: 2–4 коротких живых предложения (макс 310 символов), разнообразно и естественно. КАТЕГОРИЧЕСКИ ЗАПРЕЩЕНО считать слова вслух, ставить цифры в скобках вроде (1)/(39)/(40) или писать англоязычные служебные пометки.$langLine
            - Верни ТОЛЬКО валидный JSON: $jsonSchemaLine
        """.trimIndent()
    }

    private fun buildPermissiveSafetySettings(): JSONArray = JSONArray().apply {
        listOf(
            "HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
            "HARM_CATEGORY_DANGEROUS_CONTENT"
        ).forEach { cat ->
            put(JSONObject().put("category", cat).put("threshold", "BLOCK_NONE"))
        }
    }

    private fun tryCallGeminiForPushWithStatus(
        cfg: PushConfig,
        apiKey: String,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = "",
        rewardLookHint: String = "",
        blackoutStatus: String = "",
        minutesUntilChange: Long = -1L,
        blackoutEndTime: String = "",
        deviceBattery: DeviceBatteryState? = null,
        rewardCandidatesHint: String = ""
    ): AiPushAttemptResult {
        val prompt = buildAiPushPrompt(
            cfg = cfg,
            cp = cp,
            nowHhMm = nowHhMm,
            todayTask = todayTask,
            blackoutSummary = blackoutSummary,
            rewardLookHint = rewardLookHint,
            blackoutStatus = blackoutStatus,
            minutesUntilChange = minutesUntilChange,
            blackoutEndTime = blackoutEndTime,
            deviceBattery = deviceBattery,
            rewardCandidatesHint = rewardCandidatesHint
        )
        val hardDeadline = SystemClock.elapsedRealtime() + 22_000L
        var attempts = 0
        var sawQuota429 = false

        val cascade = AUTONOMOUS_MODEL_CASCADE.filterNot {
            AiModelPolicy.isBlacklistedModelForRole(it, AiModelPolicy.ROLE_PUSH, "google")
        }
        for (model in cascade) {
            val remaining = hardDeadline - SystemClock.elapsedRealtime()
            if (remaining < 2_200L || attempts >= cascade.size) break
            attempts++

            val lower = model.lowercase()
            val isGemma = lower.contains("gemma")
            val isLatest = lower.contains("-latest")
            val genCfg = JSONObject()
                .put("temperature", 0.95)
                .put("maxOutputTokens", 1400)
            if (!isGemma && !isLatest) {
                when {
                    lower.contains("gemini-3") || lower.contains("gemini-4") ||
                        lower.contains("hydrogen") || lower.contains("helium") -> {
                        genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "MEDIUM"))
                    }
                    lower.contains("gemini-2.5") -> {
                        genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 2048))
                    }
                }
            }
            if (!isGemma) {
                genCfg.put("responseMimeType", "application/json")
            }

            val payloadObj = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", genCfg)
            if (!isGemma) {
                payloadObj.put("safetySettings", buildPermissiveSafetySettings())
            }

            val encModel = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$encModel:generateContent"
            val callBudget = remaining.coerceIn(2_000L, 15_500L).toInt()
            var resp = ResilientNetwork.postJson(
                urlString = url,
                jsonBody = payloadObj.toString(),
                headers = mapOf("x-goog-api-key" to apiKey),
                connectTimeoutMs = minOf(3_000, callBudget - 500).coerceAtLeast(1_500),
                readTimeoutMs = callBudget,
                callTimeoutMs = callBudget,
                expectedProvider = "google"
            )

            // Fallback once if specific Lite model rejects thinkingConfig, responseMimeType, or safetySettings
            if (!resp.ok && resp.status == 400 && (hardDeadline - SystemClock.elapsedRealtime()) >= 2_500L) {
                genCfg.remove("thinkingConfig")
                genCfg.remove("responseMimeType")
                payloadObj.remove("safetySettings")
                val retryBudget = (hardDeadline - SystemClock.elapsedRealtime()).coerceIn(2_000L, 15_000L).toInt()
                resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payloadObj.toString(),
                    headers = mapOf("x-goog-api-key" to apiKey),
                    connectTimeoutMs = minOf(3_000, retryBudget - 500).coerceAtLeast(1_500),
                    readTimeoutMs = retryBudget,
                    callTimeoutMs = retryBudget,
                    expectedProvider = "google"
                )
            }

            if (!resp.ok) {
                Log.w(TAG, "Push AI failed model=$model status=${resp.status}")
                if (resp.status == 429) sawQuota429 = true
                if (resp.status == 401 || resp.status == 403) break
                continue
            }

            val parsedText = extractGeminiText(resp.body) ?: continue
            val parsed = parsePushResult(parsedText, cp.defaultTitle)
            if (parsed.body.isNotBlank()) {
                return AiPushAttemptResult(
                    success = Triple(parsed.title, parsed.body, model),
                    sawQuota429 = sawQuota429,
                    chosenRewardId = parsed.rewardId
                )
            }
        }
        return AiPushAttemptResult(success = null, sawQuota429 = sawQuota429)
    }

    private fun extractGeminiText(rawBody: String): String? {
        return try {
            val root = JSONObject(rawBody)
            val cand = root.optJSONArray("candidates")?.optJSONObject(0) ?: return null
            val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: return null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (!p.optBoolean("thought", false)) {
                    val t = p.optString("text", "")
                    if (t.isNotBlank()) sb.append(t)
                }
            }
            sb.toString().trim().ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryCallCustomOpenAiForPushWithStatus(
        cfg: PushConfig,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = "",
        rewardLookHint: String = "",
        blackoutStatus: String = "",
        minutesUntilChange: Long = -1L,
        blackoutEndTime: String = "",
        deviceBattery: DeviceBatteryState? = null,
        rewardCandidatesHint: String = ""
    ): AiPushAttemptResult {
        val isLoopback = cfg.trainerCustomUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
            cfg.trainerCustomUrl.startsWith("https://127.0.0.1", ignoreCase = true)
        val isAnonymousOvh = cfg.trainerCustomUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
        if (!isLoopback && !isAnonymousOvh && cfg.trainerCustomKey.isBlank()) {
            return AiPushAttemptResult()
        }
        val prompt = buildAiPushPrompt(
            cfg = cfg,
            cp = cp,
            nowHhMm = nowHhMm,
            todayTask = todayTask,
            blackoutSummary = blackoutSummary,
            rewardLookHint = rewardLookHint,
            blackoutStatus = blackoutStatus,
            minutesUntilChange = minutesUntilChange,
            blackoutEndTime = blackoutEndTime,
            deviceBattery = deviceBattery,
            allowRawPrivate = isLoopback,
            rewardCandidatesHint = rewardCandidatesHint
        )
        val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(cfg.trainerCustomUrl)
        return executeOpenAiPoolEntryForPush(
            endpointUrl = cfg.trainerCustomUrl,
            bearerKey = cfg.trainerCustomKey,
            modelId = cfg.trainerCustomModel,
            tagLabel = "${cfg.trainerCustomModel} (custom)",
            prompt = prompt,
            fallbackTitle = cp.defaultTitle,
            allowLoopback = isLoopback,
            thinkingDisabled = false,
            expectedProvider = resolvedProv
        )
    }

    internal fun executeOpenAiPoolEntryForPush(
        endpointUrl: String,
        bearerKey: String,
        modelId: String,
        tagLabel: String,
        prompt: String,
        fallbackTitle: String,
        allowLoopback: Boolean,
        thinkingDisabled: Boolean,
        expectedProvider: String = "",
        thinkingMode: String = if (thinkingDisabled) "off" else "auto"
    ): AiPushAttemptResult {
        if (ResilientNetwork.checkCustomAiEndpoint(endpointUrl, allowLoopback = allowLoopback) != null) {
            return AiPushAttemptResult()
        }
        if (allowLoopback && !ResilientNetwork.isLoopbackEndpointReachable(endpointUrl, 250)) {
            return AiPushAttemptResult()
        }
        val prov = AiModelPolicy.resolveProviderFromUrlOrTag(endpointUrl, expectedProvider)
        if (AiModelPolicy.isHiddenLegacyProvider(prov)) {
            return AiPushAttemptResult()
        }
        val modelCandidates = AiModelPolicy.getCascadeForProvider(prov, AiModelPolicy.ROLE_PUSH, modelId)
            .ifEmpty {
                listOf(modelId.trim()).filter {
                    it.isNotEmpty() && !AiModelPolicy.isBlacklistedModelForRole(it, AiModelPolicy.ROLE_PUSH, prov)
                }
            }
        var sawQuota = false
        for (candModel in modelCandidates) {
            val isZai = prov == "zai" || candModel.contains("glm-4.7-flash", ignoreCase = true)
            val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
            val trimmedMsgs = if (AiModelPolicy.requiresContextTrim6000(endpointUrl)) {
                AiModelPolicy.trimMessagesToTokenBudget(msgs, 6000)
            } else {
                msgs
            }
            val payload = JSONObject()
                .put("model", candModel)
                .put("messages", trimmedMsgs)
                .put("temperature", 0.85)
                .put("max_tokens", if (isZai && !thinkingDisabled) 2400 else 720)
            if (isZai && thinkingDisabled) {
                payload.put("thinking", JSONObject().put("type", "disabled"))
            }
            val effort = AiModelPolicy.shouldSendReasoningEffort(endpointUrl, candModel, thinkingDisabled, thinkingMode)
            if (effort != null) {
                payload.put("reasoning_effort", effort)
            }

            val isNim = prov == "nvidia"
            val readMs = if (isNim) 8_000 else 15_000
            val callMs = if (isNim) 8_000 else 16_000
            var resp = ResilientNetwork.postOpenAiCompatJson(
                endpointUrl = endpointUrl,
                bearerKey = bearerKey,
                jsonBody = payload.toString(),
                connectTimeoutMs = if (allowLoopback) 2_500 else 5_000,
                readTimeoutMs = readMs,
                callTimeoutMs = callMs,
                allowLoopback = allowLoopback,
                expectedProvider = prov
            )
            if (!resp.ok && resp.status == 400 && payload.has("reasoning_effort")) {
                AiModelPolicy.markReasoningEffortUnsupported(endpointUrl, candModel)
                payload.remove("reasoning_effort")
                resp = ResilientNetwork.postOpenAiCompatJson(
                    endpointUrl = endpointUrl,
                    bearerKey = bearerKey,
                    jsonBody = payload.toString(),
                    connectTimeoutMs = if (allowLoopback) 2_500 else 5_000,
                    readTimeoutMs = readMs,
                    callTimeoutMs = callMs,
                    allowLoopback = allowLoopback,
                    expectedProvider = prov
                )
            }
            if (!resp.ok) {
                Log.w(TAG, "Push AI pool/custom failed model=$candModel status=${resp.status}: ${resp.error}")
                if (resp.status == 429) sawQuota = true
                if (resp.status == 401 || resp.status == 403) break
                continue
            }
            val text = extractOpenAiText(resp.body) ?: continue
            val parsed = parsePushResult(text, fallbackTitle)
            if (parsed.body.isNotBlank()) {
                val labelOut = if (candModel == modelId.trim()) tagLabel else "$candModel ($prov)"
                return AiPushAttemptResult(
                    success = Triple(parsed.title, parsed.body, labelOut),
                    sawQuota429 = sawQuota,
                    chosenRewardId = parsed.rewardId
                )
            }
        }
        return AiPushAttemptResult(success = null, sawQuota429 = sawQuota)
    }

    private fun tryCallAiPoolForPushWithStatus(
        cfg: PushConfig,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = "",
        rewardLookHint: String = "",
        blackoutStatus: String = "",
        minutesUntilChange: Long = -1L,
        blackoutEndTime: String = "",
        deviceBattery: DeviceBatteryState? = null,
        rewardCandidatesHint: String = ""
    ): AiPushAttemptResult {
        val pool = VaultManager.parseAiPoolJson(cfg.aiPoolJson)
            .filter {
                it.enabled &&
                    !AiModelPolicy.isHiddenLegacyProvider(it.provider) &&
                    ("auto_push" in it.roles || it.roles.isEmpty())
            }
        if (pool.isEmpty()) return AiPushAttemptResult()

        val cloudPrompt = buildAiPushPrompt(
            cfg = cfg,
            cp = cp,
            nowHhMm = nowHhMm,
            todayTask = todayTask,
            blackoutSummary = blackoutSummary,
            rewardLookHint = rewardLookHint,
            blackoutStatus = blackoutStatus,
            minutesUntilChange = minutesUntilChange,
            blackoutEndTime = blackoutEndTime,
            deviceBattery = deviceBattery,
            allowRawPrivate = false,
            rewardCandidatesHint = rewardCandidatesHint
        )
        var localPrompt: String? = null
        val hardDeadline = SystemClock.elapsedRealtime() + 26_000L
        var sawQuota = false

        for (entry in pool) {
            if (SystemClock.elapsedRealtime() >= hardDeadline) break
            if (entry.provider == "google") {
                if (entry.apiKey.isBlank()) continue
                val gRes = tryCallGeminiForPushWithStatus(
                    cfg = cfg,
                    apiKey = entry.apiKey,
                    cp = cp,
                    nowHhMm = nowHhMm,
                    todayTask = todayTask,
                    blackoutSummary = blackoutSummary,
                    rewardLookHint = rewardLookHint,
                    blackoutStatus = blackoutStatus,
                    minutesUntilChange = minutesUntilChange,
                    blackoutEndTime = blackoutEndTime,
                    deviceBattery = deviceBattery,
                    rewardCandidatesHint = rewardCandidatesHint
                )
                if (gRes.sawQuota429) sawQuota = true
                if (gRes.success != null) {
                    return AiPushAttemptResult(
                        success = Triple(gRes.success.first, gRes.success.second, "${gRes.success.third} (${entry.label})"),
                        sawQuota429 = sawQuota,
                        chosenRewardId = gRes.chosenRewardId
                    )
                }
                continue
            }

            if (entry.endpointUrl.isBlank() || entry.modelId.isBlank()) continue
            val isLoopback = entry.allowLoopback && (
                entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                    entry.endpointUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                )
            val isAnonymousOvh = entry.endpointUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
            if (!isLoopback && !isAnonymousOvh && entry.apiKey.isBlank()) continue

            val entryPrompt = if (isLoopback) {
                localPrompt ?: buildAiPushPrompt(
                    cfg = cfg,
                    cp = cp,
                    nowHhMm = nowHhMm,
                    todayTask = todayTask,
                    blackoutSummary = blackoutSummary,
                    rewardLookHint = rewardLookHint,
                    blackoutStatus = blackoutStatus,
                    minutesUntilChange = minutesUntilChange,
                    blackoutEndTime = blackoutEndTime,
                    deviceBattery = deviceBattery,
                    allowRawPrivate = true,
                    rewardCandidatesHint = rewardCandidatesHint
                ).also { localPrompt = it }
            } else {
                cloudPrompt
            }

            val oaiRes = executeOpenAiPoolEntryForPush(
                endpointUrl = entry.endpointUrl,
                bearerKey = entry.apiKey,
                modelId = entry.modelId,
                tagLabel = "${entry.modelId} (${entry.label})",
                prompt = entryPrompt,
                fallbackTitle = cp.defaultTitle,
                allowLoopback = isLoopback,
                thinkingDisabled = entry.thinkingDisabled,
                expectedProvider = entry.provider,
                thinkingMode = entry.thinkingMode
            )
            if (oaiRes.sawQuota429) sawQuota = true
            if (oaiRes.success != null) {
                return AiPushAttemptResult(
                    success = oaiRes.success,
                    sawQuota429 = sawQuota,
                    chosenRewardId = oaiRes.chosenRewardId
                )
            }
        }
        return AiPushAttemptResult(success = null, sawQuota429 = sawQuota)
    }

    private fun extractOpenAiText(rawBody: String): String? {
        return AiModelPolicy.extractCleanOpenAiContent(rawBody).ifEmpty { null }
    }

    internal data class ParsedPushOutput(
        val title: String,
        val body: String,
        val rewardId: String = ""
    )

    internal fun parsePushResult(rawText: String, fallbackTitle: String): ParsedPushOutput {
        val noThink = AiModelPolicy.stripThinkingBlocks(rawText)
        val clean = noThink.replace("```json", "", ignoreCase = true).replace("```", "").trim()
        fun sanitizeText(s: String, maxLen: Int): String =
            AiModelPolicy.stripThinkingBlocks(s)
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(maxLen)

        fun isReadablePushBody(b: String): Boolean {
            val trimmed = b.trim()
            if (trimmed.length < 10) return false
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) return false
            if (trimmed.contains("\"title\"", ignoreCase = true) || trimmed.contains("\"body\"", ignoreCase = true)) return false
            if (AiModelPolicy.looksLikeLeakedReasoning(trimmed)) return false
            if (!AiModelPolicy.hasCyrillic(trimmed)) return false
            return true
        }

        try {
            val start = clean.indexOf('{')
            val end = clean.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val obj = JSONObject(clean.substring(start, end + 1))
                val t = compactNotificationTitle(sanitizeText(obj.optString("title", fallbackTitle), 48), 30)
                    .ifBlank { compactNotificationTitle(fallbackTitle, 30) }
                val b = sanitizeText(obj.optString("body", ""), 340)
                val rId = obj.optString("reward_id", obj.optString("rewardId", "")).trim().take(64)
                if (isReadablePushBody(b)) return ParsedPushOutput(t, b, rId)
            }
        } catch (_: Exception) {
        }

        // Regex recovery when JSON has unescaped quotes inside values, but never emit partial JSON keys/braces
        val titleMatch = Regex(""""title"\s*:\s*"((?:\\.|[^"\\])*)"""").find(clean)
        val bodyMatch = Regex(""""body"\s*:\s*"((?:\\.|[^"\\])*)"""").find(clean)
        val rewardMatch = Regex(""""reward_?[iI]d"\s*:\s*"((?:\\.|[^"\\])*)"""").find(clean)
        if (bodyMatch != null) {
            val extractedBody = sanitizeText(
                bodyMatch.groupValues[1].replace("\\\"", "\"").replace("\\n", " "),
                340
            )
            val extractedTitle = titleMatch?.groupValues?.getOrNull(1)
                ?.replace("\\\"", "\"")
                ?.let { compactNotificationTitle(sanitizeText(it, 48), 30) }
                ?.ifBlank { compactNotificationTitle(fallbackTitle, 30) }
                ?: compactNotificationTitle(fallbackTitle, 30)
            val extractedReward = rewardMatch?.groupValues?.getOrNull(1)?.trim()?.take(64).orEmpty()
            if (isReadablePushBody(extractedBody)) {
                return ParsedPushOutput(extractedTitle, extractedBody, extractedReward)
            }
        }

        // Only allow plain-text fallback when there is zero JSON structure artifact and clean Cyrillic text
        if (!clean.contains("{") && !clean.contains("}") && !clean.contains("\"title", ignoreCase = true) && !clean.contains("\"body", ignoreCase = true)) {
            val plain = sanitizeText(clean, 320)
            if (isReadablePushBody(plain)) {
                return ParsedPushOutput(compactNotificationTitle(fallbackTitle, 30), plain, "")
            }
        }
        return ParsedPushOutput(compactNotificationTitle(fallbackTitle, 30), "", "")
    }

    fun parsePushTitleBody(rawText: String, fallbackTitle: String): Pair<String, String> {
        val res = parsePushResult(rawText, fallbackTitle)
        return res.title to res.body
    }
}
