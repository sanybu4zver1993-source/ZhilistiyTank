package com.example

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.KeyStore
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CoachScheduler {
    private const val TAG = "VeinyTankCoachPush"
    private const val PREFS = "TankCoachPushPrefs"
    private const val KEY_BLOB_B64 = "enc_config_blob"
    private const val KEY_IV_B64 = "enc_config_iv"
    private const val KEY_PLAIN_TEST_ONLY = "robolectric_fallback_config"
    private const val KEYSTORE_ALIAS = "VeinyTankCoachPushKeyV1"
    private const val GCM_AAD = "VeinyTankCoachConfigV1"

    const val CHANNEL_ID = "tank_coach_v2"
    const val BASE_ALARM_ID = 2101

    // Verified free-tier fast cascade (heavy/slow Hydrogen excluded to avoid 429 & timeouts)
    val AUTONOMOUS_MODEL_CASCADE = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-flash-lite-latest",
        "gemma-4-26b-a4b-it"
    )

    data class Checkpoint(
        val index: Int,
        val hour: Int,
        val minute: Int,
        val code: String,
        val defaultTitle: String,
        val focusPrompt: String
    )

    val DAILY_CHECKPOINTS = listOf(
        Checkpoint(0, 9, 0, "wake", "⏰ Подъём (09:00)", "09:00 ПОДЪЁМ: вставай, открывай шторы, выпей стакан тёплой воды"),
        Checkpoint(1, 9, 20, "warmup", "🦴 Разминка и вода (09:20)", "09:20 РАЗМИНКА: вода натощак + суставная гимнастика и активация кора"),
        Checkpoint(2, 9, 50, "breath_shower", "🚿 Дыхание и душ (09:50)", "09:50 ДЫХАНИЕ И ДУШ: на коврик — дыхательная перезагрузка, потом контрастный душ"),
        Checkpoint(3, 10, 20, "breakfast", "🍳 Завтрак и добавки (10:20)", "10:20 ЗАВТРАК: плотный белковый завтрак + утренние витамины и вода"),
        Checkpoint(4, 13, 0, "lunch_walk", "🍗 Обед и разминка (13:00)", "13:00 ОБЕД И ДВИЖЕНИЕ: сбалансированный обед и 10 минут ходьбы для разгона крови"),
        Checkpoint(5, 15, 0, "workout", "🏋️ Тренировка дня (15:00)", "15:00 ТРЕНИРОВКА ДНЯ: строго по текущему дню недели из сплита и досье"),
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
        val lockscreenVisible: Boolean = true,
        val langCode: String = "ru",
        val trainerKey: String = "",
        val trainerBackupKey: String = "",
        val trainerCustomUrl: String = "",
        val trainerCustomKey: String = "",
        val trainerCustomModel: String = "",
        val visionKey: String = "",
        val nextDnsHost: String = ResilientNetwork.DEFAULT_NEXTDNS_HOST,
        val dossierSummary: String = "",
        val workoutPlanSummary: String = "",
        val suppsSummary: String = "",
        val liveStateDay: String = "",
        val liveStateSummary: String = ""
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
            .put("nextDnsHost", nextDnsHost)
            .put("dossierSummary", dossierSummary)
            .put("workoutPlanSummary", workoutPlanSummary)
            .put("suppsSummary", suppsSummary)
            .put("liveStateDay", liveStateDay)
            .put("liveStateSummary", liveStateSummary)

        companion object {
            fun fromJson(obj: JSONObject?): PushConfig {
                if (obj == null) return PushConfig()
                val rawMode = obj.optString("scheduleMode", "full_day").ifBlank { "full_day" }
                return PushConfig(
                    enabled = obj.optBoolean("enabled", false),
                    aiEnabled = obj.optBoolean("aiEnabled", true),
                    style = obj.optString("style", "cheeky_wife").ifBlank { "cheeky_wife" },
                    scheduleMode = if (rawMode == "sparse_3h") "sparse_3h" else "full_day",
                    lockscreenVisible = obj.optBoolean("lockscreenVisible", true),
                    langCode = obj.optString("langCode", "ru").ifBlank { "ru" }.take(16),
                    trainerKey = obj.optString("trainerKey", "").trim(),
                    trainerBackupKey = obj.optString("trainerBackupKey", "").trim(),
                    trainerCustomUrl = obj.optString("trainerCustomUrl", "").trim().take(320),
                    trainerCustomKey = obj.optString("trainerCustomKey", "").trim(),
                    trainerCustomModel = obj.optString("trainerCustomModel", "").trim().take(120),
                    visionKey = obj.optString("visionKey", "").trim(),
                    nextDnsHost = obj.optString("nextDnsHost", ResilientNetwork.DEFAULT_NEXTDNS_HOST).trim(),
                    dossierSummary = obj.optString("dossierSummary", "").take(1200),
                    workoutPlanSummary = obj.optString("workoutPlanSummary", "").take(800),
                    suppsSummary = obj.optString("suppsSummary", "").take(400),
                    liveStateDay = obj.optString("liveStateDay", "").take(20),
                    liveStateSummary = obj.optString("liveStateSummary", "").take(900)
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
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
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
        return exactOk
    }

    fun cancelAllAlarms(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (cp in DAILY_CHECKPOINTS) {
            val pi = buildAlarmPendingIntent(ctx, cp)
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun rescheduleOnBootIfEnabled(ctx: Context) {
        val cfg = loadConfig(ctx)
        if (!cfg.enabled) return
        scheduleAllCheckpoints(ctx, cfg.scheduleMode)
    }

    fun ensureCoachChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val soundUri = Uri.parse("android.resource://${ctx.packageName}/raw/tank_chime")
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val ch = NotificationChannel(CHANNEL_ID, "Вика · Персональные пуши", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Голосовые/текстовые напоминания режима, приседаний и восстановления ЦНС"
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 120L, 80L, 180L)
                enableLights(true)
                lightColor = Color.parseColor("#03DAC6")
                setSound(soundUri, audioAttrs)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }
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

    fun postCoachNotification(
        ctx: Context,
        notifId: Int,
        title: String,
        body: String,
        lockscreenVisible: Boolean
    ) {
        ensureCoachChannel(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val launchIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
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
        val soundUri = Uri.parse("android.resource://${ctx.packageName}/raw/tank_chime")
        val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setSubText("Вика · Тренер")
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentPi)
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 120L, 80L, 180L))
            .setVisibility(visibility)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        loadCircularCoachAvatar(ctx)?.let { builder.setLargeIcon(it) }
        nm.notify(notifId, builder.build())
    }

    fun weekdayWorkoutTask(dayOfWeekCalendar: Int, customPlanSummary: String = ""): String {
        val dayName = when (dayOfWeekCalendar) {
            Calendar.MONDAY -> "Пн"
            Calendar.TUESDAY -> "Вт"
            Calendar.WEDNESDAY -> "Ср"
            Calendar.THURSDAY -> "Чт"
            Calendar.FRIDAY -> "Пт"
            Calendar.SATURDAY -> "Сб"
            else -> "Вс"
        }
        if (customPlanSummary.isNotBlank()) {
            val regex = Regex("""(?m)^$dayName\s*[:\-]\s*(.+)$""")
            val match = regex.find(customPlanSummary)
            if (match != null && match.groupValues[1].isNotBlank()) {
                return match.groupValues[1].trim()
            }
        }
        return when (dayOfWeekCalendar) {
            Calendar.MONDAY -> "Грудь и плечи: базовые отжимания и жим в подконтрольном темпе"
            Calendar.TUESDAY -> "Осанка и хват: вытяжение позвоночника, тяга и статика на кисти"
            Calendar.WEDNESDAY -> "Ноги: приседания 3-3-1-3 без резких ударов в коленях"
            Calendar.THURSDAY -> "Активное восстановление: 15 минут ходьбы и лёгкая растяжка"
            Calendar.FRIDAY -> "Спина и руки: тяги, бицепс и укрепление предплечий"
            Calendar.SATURDAY -> "Мобильность: разминка спины («кошка-собака») и хват"
            else -> "Итоги недели: замер талии, сон и восстановление ЦНС"
        }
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
                0 to "09:00 · Доброе утро. Открой шторы, выпей стакан тёплой воды и запусти день без суеты.",
                1 to "09:20 · Время суставной разминки натощак и мягкой активации кора.",
                2 to "09:50 · Пора на коврик: спокойное глубокое дыхание, затем тёплый душ для перезагрузки ЦНС.",
                3 to "10:20 · Завтрак: сбалансированный белок, сложные углеводы и утренние витамины.",
                4 to "13:00 · Обед по плану и 10 минут спокойной ходьбы.",
                5 to "15:00 · Окно тренировки: $woTask.",
                6 to "19:30 · Ужин за 3 часа до сна — легко, с белком, без лишнего жира и сахара.",
                7 to "21:00 · Вечерний режим: расслабление, уход и вечерние добавки для сна.",
                8 to "23:00 · Выключай экраны, гигиена и спокойный глубокий сон."
            )
            return cp.defaultTitle to (calmBodies[cp.index] ?: cp.focusPrompt)
        }

        if (style == "strict_coach") {
            val strictBodies = mapOf(
                0 to "09:00. Подъём. Открой шторы и выпей стакан воды без задержек.",
                1 to "09:20. Суставная разминка натощак и активация пресса. Без отговорок.",
                2 to "09:50. На коврик: дыхательный цикл и душ. Дисциплина ЦНС.",
                3 to "10:20. Завтрак и утренние добавки. Запиши КБЖУ в трекер.",
                4 to "13:00. Обед по норме и минимум 10 минут движения.",
                5 to "15:00. Работа дня: $woTask.",
                6 to "19:30. Ужин строго за 3 часа до сна. Чистый белок и зелень.",
                7 to "21:00. Вечерний уход, отключение синего света и подготовка ко сну.",
                8 to "23:00. Вырубай экраны. Гигиена и отбой — ЦНС должна восстанавливаться."
            )
            return cp.defaultTitle to (strictBodies[cp.index] ?: cp.focusPrompt)
        }

        val workoutCheekyPool = when {
            customHasOverride(dayOfWeekCalendar, workoutPlanSummary) -> listOf(
                "15:00 — время пахать, тигр! Сегодня: $woTask 🔥",
                "Не коси от режима: $woTask. Техника чистая, бережём суставы и спину! 😈🔥",
                "Подъём к снаряду! По плану дня: $woTask 🚨"
            )
            dayOfWeekCalendar == Calendar.MONDAY -> listOf(
                "Время толчка! Отжимания и работа на грудь и плечи — само собой не вырастет! 🔥😈",
                "Понедельник — день груди и плеч: разогревай суставы и закрывай подходы! 🚨🔥",
                "Подрывайся с кресла — силовой блок на верх тела уже ждёт! 😈💦"
            )
            dayOfWeekCalendar == Calendar.TUESDAY -> listOf(
                "День хвата и ровной осанки! Тяги, стенка и работа на кисти! ⚠️🔥",
                "Хватит горбиться у экрана — вытяни спину и нагрузи хват! 😈",
                "Вторник осанки и стального хвата: держим корпус ровно, не халтурь! 🚨🔥"
            )
            dayOfWeekCalendar == Calendar.WEDNESDAY -> listOf(
                "День ног! Подконтрольные приседания 3-3-1-3, без резких ударов в коленях! 🔥🦵",
                "Среда приседаний: держи опору и катай 3-3-1-3 чисто, береги колени, тигр! 😈",
                "Ноги сами себя не прожмут — плавно вниз 3-3-1-3 с полной концентрацией! 🚨🦵"
            )
            dayOfWeekCalendar == Calendar.THURSDAY -> listOf(
                "Ходьба 15 минут, суставы отдыхают, не ленись! 🚶🔥",
                "Четверг разгрузки: встал, походил 15 минут — кровь разогнал, колени сберёг! 😈",
                "Разгрузочный режим: пройдись 15 минут, разомни таз и добей воду! 💋🚶"
            )
            dayOfWeekCalendar == Calendar.FRIDAY -> listOf(
                "Спина и руки — тяги, бицепс и хват, забиваем верх тела! 🔥😈",
                "Пятница железа: чистая техника на спину и предплечья, тащи! 🚨",
                "Загружай спину и руки на полную — неделя сама себя не закроет! 😈💦"
            )
            dayOfWeekCalendar == Calendar.SATURDAY -> listOf(
                "Мобильность и хват: «кошка-собака» на коврике и работа на кисти! 😈🔥",
                "Субботняя мобильность: выгни спину, потяни суставы и включи предплечья! ⚠️",
                "Вылезай на коврик, позвоночник ждёт нормальной разминки без хруста! 🔥"
            )
            else -> listOf(
                "Замеряем талию, отдыхаем и держим режим — без пережора на радостях! 😈📏",
                "Воскресный чек-ин: лента на талию, цифры в Танк и чистый ребут ЦНС! 🔥",
                "Воскресенье: лента на талию, глянь воду и дай нервной системе качественный отдых! 💋"
            )
        }

        // Default lively / cheeky_wife persona
        val cheekyBank: Map<Int, List<String>> = mapOf(
            0 to listOf(
                "Хорош давить матрас! Вставай, шторы открывай и выпей воды! 😈🔥",
                "09:00 на часах — подрывайся с кровати, шторы настежь и стакан воды! 🚨💦",
                "Доброе утро, тигр! Воду в бак — пора включать режим! 💋🔥"
            ),
            1 to listOf(
                "09:20 — время суставной разминки натощак и пресса, не сачкуй! 🔥😈",
                "Хрустишь? Пора! Тёплая вода внутрь и аккуратная разминка для суставов! ⚠️🔥",
                "Запускаем суставы и кор с утра — 10 минут решают весь день! 😈💦"
            ),
            2 to listOf(
                "Пора на коврик — глубокое дыхание, потом бодрящий душ, хватит тупить! 😈💦",
                "09:50 — дыхательная перезагрузка ЦНС и тёплый душ смывать остатки сна! 🔥",
                "Перезагружай дыхание и ныряй в душ — нервная система скажет спасибо! 💋"
            ),
            3 to listOf(
                "Завтрак, тигр! Нормальный белок и утренние витамины — заправка ждёт! 🔥🍳",
                "10:20 — не жмоть белок и воду: закрываем завтрак и утренний стек! 😈",
                "Время топливного впрыска: плотный завтрак, вода и добавки — тащи ложку! 🍳⚡"
            ),
            4 to listOf(
                "Пора пообедать и походить 10 минут, не прирастай к стулу! 🚨🔥",
                "13:00 — нормальный обед на базу и 10 минут ходьбы, разгоняй кровь! 😈",
                "Эй, кибер-боец! Покорми организм обедом и пройдись 10 минут! 💋🍗"
            ),
            5 to workoutCheekyPool,
            6 to listOf(
                "Ужин за 3 часа до сна, без лишнего жира и сахара — не порть себе ночь! ⚠️🔥",
                "19:30 — лёгкий белковый ужин, держим форму без ночных срывов! 😈",
                "Закрывай БЖУ чистым ужином и выпей воды — без ночного дожора потом! 🥗🔥"
            ),
            7 to listOf(
                "21:00 — вечерний уход, расслабление и вечерние добавки для крепкого сна! 😈💦",
                "Снижай яркость экранов, закрывай вечерний режим и готовься к восстановлению! 🔥",
                "Вечерний чек: уход, спокойный пульс и добавки, чтобы спал как камень! 💋"
            ),
            8 to listOf(
                "Вырубай экраны и гаджеты — ЦНС сама себя не починит, пора в люльку! 🚨😈",
                "23:00 — стоп машина! Гигиена и падай спать, завтра новый бой! 🔥",
                "Всё, отбой! Гаси мониторы и ложись восстанавливать батарейку! 🛌💋"
            )
        )
        val pool = cheekyBank[cp.index] ?: listOf(cp.focusPrompt)
        val seed = (System.currentTimeMillis() / 1000L + cp.index * 7L + dayOfWeekCalendar * 13L).toInt() and 0x7fffffff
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
        val nowHhMm = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val todayTask = weekdayWorkoutTask(dow, cfg.workoutPlanSummary)

        val blackoutInfo = BlackoutManager.getStatusJson(ctx).optString("aiSummary", "")

        val candidateGoogleKeys = listOf(cfg.trainerKey, cfg.trainerBackupKey, cfg.visionKey)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        var title = cp.defaultTitle
        var body = ""
        var usedModel = "offline_fallback"

        if (cfg.aiEnabled) {
            for ((idx, key) in candidateGoogleKeys.withIndex()) {
                val aiResult = tryCallGeminiForPush(cfg, key, cp, nowHhMm, todayTask, blackoutInfo)
                if (aiResult != null) {
                    title = aiResult.first.ifBlank { cp.defaultTitle }
                    body = aiResult.second
                    usedModel = if (idx == 0) aiResult.third else "${aiResult.third} (reserve-key)"
                    break
                }
            }
            if (body.isBlank() &&
                cfg.trainerCustomUrl.isNotBlank() &&
                cfg.trainerCustomKey.isNotBlank() &&
                cfg.trainerCustomModel.isNotBlank()
            ) {
                val customRes = tryCallCustomOpenAiForPush(cfg, cp, nowHhMm, todayTask, blackoutInfo)
                if (customRes != null) {
                    title = customRes.first.ifBlank { cp.defaultTitle }
                    body = customRes.second
                    usedModel = customRes.third
                }
            }
            if (usedModel != "offline_fallback" && blackoutInfo.isNotBlank()) {
                BlackoutManager.markAiWindowSynced(ctx)
            }
        }

        if (body.isBlank()) {
            val fb = pickOfflineFallback(cp.index, dow, cfg.style, cfg.workoutPlanSummary)
            title = fb.first
            body = fb.second
        }

        val notifId = if (isTestNow) 2199 else (BASE_ALARM_ID + cp.index)
        postCoachNotification(ctx, notifId, title, body, cfg.lockscreenVisible)
        return usedModel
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

    internal fun buildAiPushPrompt(
        cfg: PushConfig,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = ""
    ): String {
        val cal = Calendar.getInstance()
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
        }
        val toneDesc = when (cfg.style) {
            "strict_coach" -> "жёсткий спортивный наставник (коротко, чётко, дисциплина без лишних сантиментов)"
            "calm_med" -> "спокойный заботливый нейробиолог-тренер (мягко, по делу, научно)"
            else -> "дерзкая, матершинная и любящая кибер-жена: с жёстким юмором, подколками и глубокой заботой о суставах, спине и форме, со смайлами (😈⚠️🚨💦🍑🔥)"
        }
        val langLine = pushLanguageDirective(cfg.langCode)
        return """
            Сгенерируй ОДНО короткое ударное push-уведомление для пользователя приложения «Жилистый Танк».
            Стиль: $toneDesc.
            Текущее время и дата: $nowHhMm ($todayIso).
            Контрольная точка: ${cp.focusPrompt}.
            Тренировка дня (строго по дню недели): $todayTask.
            ${if (blackoutSummary.isNotBlank()) "Электросеть (ГПВ): $blackoutSummary" else ""}
            ${if (liveLine.isNotBlank()) liveLine else ""}
            ${if (cfg.dossierSummary.isNotBlank()) "Досье и режим (обращайся по имени, если указано): ${cfg.dossierSummary.take(650)}" else ""}
            ${if (cfg.suppsSummary.isNotBlank()) "Стек добавок: ${cfg.suppsSummary.take(250)}" else ""}
            ${if (cfg.workoutPlanSummary.isNotBlank()) "План тренировок: ${cfg.workoutPlanSummary.take(450)}" else ""}

            ТРЕБОВАНИЯ:
            - Опирайся на дату, уличную погоду и домашнюю среду, атмосферное давление (норма 748–765 мм рт. ст.; <748 пониженное, >765 повышенное), бури NOAA, график света (если передан — предупреждай про окна без света!), и статус воды/задач за сегодня.
            - Строго ОДНО короткое ударное предложение в body (15–22 слова, макс 180 символов).$langLine
            - Верни ТОЛЬКО валидный JSON на одной-двух строках без markdown и без заглушек: {"title":"заголовок с эмодзи до 36 симв","body":"живое предложение до 180 симв"}
        """.trimIndent()
    }

    private fun tryCallGeminiForPush(
        cfg: PushConfig,
        apiKey: String,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = ""
    ): Triple<String, String, String>? {
        val prompt = buildAiPushPrompt(cfg, cp, nowHhMm, todayTask, blackoutSummary)
        val hardDeadline = SystemClock.elapsedRealtime() + 22_000L
        var attempts = 0

        for (model in AUTONOMOUS_MODEL_CASCADE) {
            val remaining = hardDeadline - SystemClock.elapsedRealtime()
            if (remaining < 2_200L || attempts >= AUTONOMOUS_MODEL_CASCADE.size) break
            attempts++

            val lower = model.lowercase()
            val isGemma = lower.contains("gemma")
            val isLatest = lower.contains("-latest")
            val genCfg = JSONObject()
                .put("temperature", 0.85)
                .put("maxOutputTokens", 1024)
            if (!isGemma && !isLatest) {
                when {
                    lower.contains("gemini-3") || lower.contains("gemini-4") || lower.contains("hydrogen") -> {
                        genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
                    }
                    lower.contains("gemini-2.5") -> {
                        genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
                }
            }
            if (!isGemma) {
                genCfg.put("responseMimeType", "application/json")
            }

            val payloadObj = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", genCfg)

            val encModel = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$encModel:generateContent"
            val callBudget = remaining.coerceIn(2_000L, 15_500L).toInt()
            var resp = ResilientNetwork.postJson(
                urlString = url,
                jsonBody = payloadObj.toString(),
                headers = mapOf("x-goog-api-key" to apiKey),
                connectTimeoutMs = minOf(3_000, callBudget - 500).coerceAtLeast(1_500),
                readTimeoutMs = callBudget,
                callTimeoutMs = callBudget
            )

            // Fallback once if specific Lite model rejects MINIMAL thinkingConfig or responseMimeType
            if (!resp.ok && resp.status == 400 && (hardDeadline - SystemClock.elapsedRealtime()) >= 2_500L) {
                genCfg.remove("thinkingConfig")
                genCfg.remove("responseMimeType")
                val retryBudget = (hardDeadline - SystemClock.elapsedRealtime()).coerceIn(2_000L, 15_000L).toInt()
                resp = ResilientNetwork.postJson(
                    urlString = url,
                    jsonBody = payloadObj.toString(),
                    headers = mapOf("x-goog-api-key" to apiKey),
                    connectTimeoutMs = minOf(3_000, retryBudget - 500).coerceAtLeast(1_500),
                    readTimeoutMs = retryBudget,
                    callTimeoutMs = retryBudget
                )
            }

            if (!resp.ok) {
                Log.w(TAG, "Push AI failed model=$model status=${resp.status}")
                if (resp.status == 401 || resp.status == 403) break
                continue
            }

            val parsedText = extractGeminiText(resp.body) ?: continue
            val pair = parsePushTitleBody(parsedText, cp.defaultTitle)
            if (pair.second.isNotBlank()) {
                return Triple(pair.first, pair.second, model)
            }
        }
        return null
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

    private fun tryCallCustomOpenAiForPush(
        cfg: PushConfig,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String,
        blackoutSummary: String = ""
    ): Triple<String, String, String>? {
        if (ResilientNetwork.checkCustomAiEndpoint(cfg.trainerCustomUrl) != null) return null
        val prompt = buildAiPushPrompt(cfg, cp, nowHhMm, todayTask, blackoutSummary)
        val payload = JSONObject()
            .put("model", cfg.trainerCustomModel)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", prompt)
                )
            )
            .put("temperature", 0.85)
            .put("max_tokens", 512)
        val resp = ResilientNetwork.postOpenAiCompatJson(
            endpointUrl = cfg.trainerCustomUrl,
            bearerKey = cfg.trainerCustomKey,
            jsonBody = payload.toString(),
            connectTimeoutMs = 5_000,
            readTimeoutMs = 15_000,
            callTimeoutMs = 16_000
        )
        if (!resp.ok) {
            Log.w(TAG, "Push AI custom failed status=${resp.status}: ${resp.error}")
            return null
        }
        val text = extractOpenAiText(resp.body) ?: return null
        val pair = parsePushTitleBody(text, cp.defaultTitle)
        return if (pair.second.isNotBlank()) {
            Triple(pair.first, pair.second, "${cfg.trainerCustomModel} (custom)")
        } else {
            null
        }
    }

    private fun extractOpenAiText(rawBody: String): String? {
        return try {
            val root = JSONObject(rawBody)
            val msg = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return null
            val content = msg.opt("content")
            when (content) {
                is String -> content.trim().ifEmpty { null }
                is JSONArray -> {
                    val sb = StringBuilder()
                    for (i in 0 until content.length()) {
                        val part = content.optJSONObject(i) ?: continue
                        val t = part.optString("text", "")
                        if (t.isNotBlank()) sb.append(t)
                    }
                    sb.toString().trim().ifEmpty { null }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parsePushTitleBody(rawText: String, fallbackTitle: String): Pair<String, String> {
        val clean = rawText.replace("```json", "", ignoreCase = true).replace("```", "").trim()
        fun sanitizeText(s: String, maxLen: Int): String =
            s.replace(Regex("""\s+"""), " ").trim().take(maxLen)

        fun isReadablePushBody(b: String): Boolean {
            val trimmed = b.trim()
            if (trimmed.length < 10) return false
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) return false
            if (trimmed.contains("\"title\"", ignoreCase = true) || trimmed.contains("\"body\"", ignoreCase = true)) return false
            return true
        }

        try {
            val start = clean.indexOf('{')
            val end = clean.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val obj = JSONObject(clean.substring(start, end + 1))
                val t = sanitizeText(obj.optString("title", fallbackTitle), 48).ifBlank { fallbackTitle }
                val b = sanitizeText(obj.optString("body", ""), 280)
                if (isReadablePushBody(b)) return t to b
            }
        } catch (_: Exception) {
        }

        // Regex recovery when JSON has unescaped quotes inside values, but never emit partial JSON keys/braces
        val titleMatch = Regex(""""title"\s*:\s*"((?:\\.|[^"\\])*)"""").find(clean)
        val bodyMatch = Regex(""""body"\s*:\s*"((?:\\.|[^"\\])*)"""").find(clean)
        if (bodyMatch != null) {
            val extractedBody = sanitizeText(
                bodyMatch.groupValues[1].replace("\\\"", "\"").replace("\\n", " "),
                280
            )
            val extractedTitle = titleMatch?.groupValues?.getOrNull(1)
                ?.replace("\\\"", "\"")
                ?.let { sanitizeText(it, 48) }
                ?.ifBlank { fallbackTitle }
                ?: fallbackTitle
            if (isReadablePushBody(extractedBody)) {
                return extractedTitle to extractedBody
            }
        }

        // Only allow plain-text fallback when there is zero JSON structure artifact
        if (!clean.contains("{") && !clean.contains("}") && !clean.contains("\"title", ignoreCase = true) && !clean.contains("\"body", ignoreCase = true)) {
            val plain = sanitizeText(clean, 260)
            if (isReadablePushBody(plain)) {
                return fallbackTitle to plain
            }
        }
        return fallbackTitle to ""
    }
}
