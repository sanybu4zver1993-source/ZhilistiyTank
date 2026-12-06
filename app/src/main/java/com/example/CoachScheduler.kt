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
        Checkpoint(0, 9, 0, "wake", "⏰ Подъём (09:00)", "09:00 ПОДЪЁМ: вставай, открывай шторы, ставь греть коллаген"),
        Checkpoint(1, 9, 20, "collagen", "🦴 Коллаген и Кавальер (09:20)", "09:20 КОЛЛАГЕН: тёплый коллаген натощак + Кавальер на суставы и пресс"),
        Checkpoint(2, 9, 50, "breath_shower", "🚿 Дыхание и душ (09:50)", "09:50 ДЫХАНИЕ И ДУШ: на коврик — дыхание Мориарти, потом тёплый душ"),
        Checkpoint(3, 10, 20, "breakfast", "🍳 Завтрак + С + креатин (10:20)", "10:20 ЗАВТРАК: овсянка, яйца, витамин С и креатин"),
        Checkpoint(4, 13, 0, "lunch_walk", "🍗 Обед и ходьба (13:00)", "13:00 ОБЕД И ХОДЬБА: нормально пообедать и походить 10 минут по комнате"),
        Checkpoint(5, 15, 0, "workout", "🏋️ Тренировка дня (15:00)", "15:00 ТРЕНИРОВКА ДНЯ: строго по текущему дню недели из сплита и досье"),
        Checkpoint(6, 19, 30, "dinner", "🥗 Ужин (19:30)", "19:30 УЖИН: ужин за 3 часа до сна, без жирного и без сахара"),
        Checkpoint(7, 21, 0, "evening_mag", "💆 Уход + Магний (21:00)", "21:00 ВЕЧЕРНИЙ УХОД: массаж лица Dr. MadiMadi, сыворотки и магний глицинат"),
        Checkpoint(8, 23, 0, "sleep", "🛌 Отбой (23:00)", "23:00 ОТБОЙ: вырубай экраны и код, зубы с нитью и в люльку")
    )

    val SPARSE_CHECKPOINT_INDICES = setOf(1, 3, 5, 6, 7)

    data class PushConfig(
        val enabled: Boolean = false,
        val aiEnabled: Boolean = true,
        val style: String = "cheeky_wife",
        val scheduleMode: String = "full_day",
        val lockscreenVisible: Boolean = true,
        val trainerKey: String = "",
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
            .put("trainerKey", trainerKey)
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
                    trainerKey = obj.optString("trainerKey", "").trim(),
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
            val raw = BitmapFactory.decodeResource(ctx.resources, R.drawable.img_avatar_trainer) ?: return null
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
            Calendar.MONDAY -> "Грудь/Плечи: отжимания от подоконника и гантели 4 кг"
            Calendar.TUESDAY -> "Осанка / Хват: корникс, пончик и выравнивание сколиоза у стены"
            Calendar.WEDNESDAY -> "Ноги: приседания по Неумывакину у косяка 3-3-1-3 (без резких ударов в коленях)"
            Calendar.THURSDAY -> "Отдых: ходьба 15 минут, суставы отдыхают"
            Calendar.FRIDAY -> "Спина / Руки: тяга палки с баклагами, бицепс и фермерская прогулка"
            Calendar.SATURDAY -> "Мобильность / Хват: кошка-собака на полу и гиробол"
            else -> "Итоги: замер талии, отдых и режим"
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
                0 to "09:00 · Доброе утро. Открывай шторы, ставь греть коллаген и выпей стакан воды.",
                1 to "09:20 · Время тёплого коллагена натощак и разминки Кавальера на суставы и пресс.",
                2 to "09:50 · Пора на коврик: дыхание Мориарти, затем тёплый душ для мягкой перезагрузки ЦНС.",
                3 to "10:20 · Завтрак: овсянка, яйца, витамин C и креатин 5г.",
                4 to "13:00 · Обед по плану и 10 минут спокойной ходьбы по комнате.",
                5 to "15:00 · Окно тренировки: $woTask.",
                6 to "19:30 · Ужин за 3 часа до сна — легко, с белком, без жирного и без сахара.",
                7 to "21:00 · Вечерний уход: массаж лица Dr. MadiMadi, сыворотки и магний глицинат.",
                8 to "23:00 · Выключай экраны, нить для зубов и спокойный сон."
            )
            return cp.defaultTitle to (calmBodies[cp.index] ?: cp.focusPrompt)
        }

        if (style == "strict_coach") {
            val strictBodies = mapOf(
                0 to "09:00. Подъём. Открой шторы и ставь греть коллаген без задержек.",
                1 to "09:20. Тёплый коллаген натощак и Кавальер на суставы и пресс.",
                2 to "09:50. На коврик: дыхание Мориарти и тёплый душ. Дисциплина ЦНС.",
                3 to "10:20. Завтрак: овсянка, яйца, витамин C и креатин. Запиши КБЖУ.",
                4 to "13:00. Обед и минимум 10 минут ходьбы по комнате.",
                5 to "15:00. Работа дня: $woTask.",
                6 to "19:30. Ужин строго за 3 часа до сна. Никакого жира и сахара.",
                7 to "21:00. Массаж лица Dr. MadiMadi, сыворотки и магний глицинат.",
                8 to "23:00. Вырубай экраны и код. Зубы с нитью и отбой."
            )
            return cp.defaultTitle to (strictBodies[cp.index] ?: cp.focusPrompt)
        }

        val workoutCheekyPool = when {
            customHasOverride(dayOfWeekCalendar, workoutPlanSummary) -> listOf(
                "15:00 — время пахать, тигр! Сегодня: $woTask 🔥",
                "Не коси от режима: $woTask. Техника чистая, бережём суставы и спину! 😈🔥",
                "Подъём задницы к снаряду! По плану: $woTask 🚨"
            )
            dayOfWeekCalendar == Calendar.MONDAY -> listOf(
                "Время толчка! Отжимания от подоконника и гантели 4 кг, грудь сама не накачается! 🔥😈",
                "Понедельник — день груди и плеч: подоконник и гантели 4 кг ждут, погнали! 🚨🔥",
                "Саня, подрывайся с кресла — гантели 4 кг и подоконник уже соскучились по твоим подходам! 😈💦"
            )
            dayOfWeekCalendar == Calendar.TUESDAY -> listOf(
                "День хвата и осанки! Корникс, пончик и выравнивай сколиоз у стены! ⚠️🔥",
                "Хватит горбиться у экрана — корникс, пончик и стенка ждут твою спину! 😈",
                "Вторник ровной спины и стального хвата: тащи корникс и пончик, не халтурь! 🚨🔥"
            )
            dayOfWeekCalendar == Calendar.WEDNESDAY -> listOf(
                "День ног! Приседания по Неумывакину у косяка 3-3-1-3, без резких ударов в коленях! 🔥🦵",
                "Среда приседаний: берись за косяк и катай 3-3-1-3 чисто, береги колени, тигр! 😈",
                "Хватаемся за косяк и плавно вниз 3-3-1-3 — ноги сами себя не прожмут, Саня! 🚨🦵"
            )
            dayOfWeekCalendar == Calendar.THURSDAY -> listOf(
                "Ходьба 15 минут, суставы отдыхают, не ленись! 🚶🔥",
                "Четверг разгрузки: встал, походил 15 минут по комнате — кровь разогнал, колени сберёг! 😈",
                "Разгрузочный режим: пройдись 15 минут по хате, разомни таз и пей воду, солнышко! 💋🚶"
            )
            dayOfWeekCalendar == Calendar.FRIDAY -> listOf(
                "Тяга палки с баклагами, бицепс и фермерская прогулка — качаем спину и руки! 🔥😈",
                "Пятница железа из того, что есть: палка с баклагами, бицепс и хват, тащи! 🚨",
                "Загружай баклаги на палку, Саня — спина и предплечья сегодня горят по полной! 😈💦"
            )
            dayOfWeekCalendar == Calendar.SATURDAY -> listOf(
                "Кошка-собака на полу и гиробол, разминай кости, хватит хрустеть! 😈🔥",
                "Субботняя мобильность: выгни спину в кошке-собаке и раскрути гиробол! ⚠️",
                "Вылезай на коврик, позвоночник ждёт кошку-собаку и гиробол на полную кисть! 🔥"
            )
            else -> listOf(
                "Замеряем талию, отдыхаем и держим режим — без обжорства на радостях! 😈📏",
                "Воскресный чек-ин: лента на талию, цифры в Танк и чистый отдых ЦНС! 🔥",
                "Воскресенье: лента на талию, глянь воду и дай нервной системе кайфовый ребут! 💋"
            )
        }

        // Default lively / cheeky_wife persona
        val cheekyBank: Map<Int, List<String>> = mapOf(
            0 to listOf(
                "Саня, хорош давить матрас! Вставай, шторы открывай, ставь греть коллаген! 😈🔥",
                "09:00 на часах — подрывай задницу с кровати, шторы настежь и грей коллаген! 🚨💦",
                "Доброе утро, тигр! Стакан воды в бак и коллаген на плиту — не тупи в подушку! 💋🔥"
            ),
            1 to listOf(
                "Тёплый коллаген готов, пей натощак и врубай Кавальера на суставы и пресс! 🔥😈",
                "09:20 — залпом коллагенчик натощак и Кавальера на колени/пресс, не сачкуй! ⚠️🔥",
                "Хрустишь? Пора! Тёплый коллаген внутрь и аккуратный Кавальер для суставов! 😈💦"
            ),
            2 to listOf(
                "Пора на коврик — дыхание Мориарти, потом тёплый душ, хватит тупить! 😈💦",
                "09:50 — коврик, дыхание Мориарти для ЦНС и в тёплый душ смывать сон! 🔥",
                "Перезагружай дыхание по Мориарти и ныряй в тёплый душ — ЦНС скажет спасибо! 💋"
            ),
            3 to listOf(
                "Завтрак, тигр! Овсянка, яйца, витамин С и креатин — заправка ждёт! 🔥🍳",
                "10:20 — не жмоть белок: овсянка, яйца, витамин С и креатин в топку! 😈",
                "Время топливного впрыска: овсянка, яйца, креатин и витамины — тащи ложку! 🍳⚡"
            ),
            4 to listOf(
                "Пора пообедать и походить 10 минут по комнате, не прирастай жопой к стулу! 🚨🔥",
                "13:00 — нормальный обед на базу и 10 минут ходьбы, разгоняй кровь! 😈",
                "Эй, кибер-боец! Покорми Танк обедом и пройдись 10 минут, не сиди пнём! 💋🍗"
            ),
            5 to workoutCheekyPool,
            6 to listOf(
                "Ужин за 3 часа до сна, без жирного и без сахара — не порть себе ночь! ⚠️🔥",
                "19:30 — лёгкий белковый ужин без жира и сладкого, держим форму! 😈",
                "Закрывай БЖУ лёгким ужином и выпей воды — без ночного дожора потом! 🥗🔥"
            ),
            7 to listOf(
                "Массаж лица Dr. MadiMadi, сыворотки и магний глицинат — наводим красоту и покой! 😈💦",
                "21:00 — мажь сыворотки, делай массаж Dr. MadiMadi и закидывай магний! 🔥",
                "Вечерний СПА для танка: сыворотки на лицо, массаж и магний, чтобы спал как камень! 💋"
            ),
            8 to listOf(
                "Вырубай экраны и код, зубы с нитью и в люльку — ЦНС сама себя не починит! 🚨😈",
                "23:00 — стоп машина! Нить, зубы и падай спать, завтра новый бой! 🔥",
                "Всё, хацкер, отбой! Гаси мониторы, чисти зубы и ложись восстанавливать батарейку! 🛌💋"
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

        val apiKey = cfg.trainerKey.ifBlank { cfg.visionKey }.trim()
        var title = cp.defaultTitle
        var body = ""
        var usedModel = "offline_fallback"

        if (cfg.aiEnabled && apiKey.isNotEmpty()) {
            val aiResult = tryCallGeminiForPush(cfg, apiKey, cp, nowHhMm, todayTask)
            if (aiResult != null) {
                title = aiResult.first.ifBlank { cp.defaultTitle }
                body = aiResult.second
                usedModel = aiResult.third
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

    internal fun buildAiPushPrompt(
        cfg: PushConfig,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String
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
            else -> "дерзкая, матершинная и любящая кибер-жена Вика: с жёстким юмором, подколками и глубокой заботой о суставах, спине и форме Сани, со смайлами (😈⚠️🚨💦🍑🔥)"
        }
        return """
            Сгенерируй ОДНО короткое ударное push-уведомление для Сани в приложении «Жилистый Танк».
            Стиль: $toneDesc.
            Текущее время и дата: $nowHhMm ($todayIso).
            Контрольная точка: ${cp.focusPrompt}.
            Тренировка дня (строго по дню недели): $todayTask.
            ${if (liveLine.isNotBlank()) liveLine else ""}
            ${if (cfg.dossierSummary.isNotBlank()) "Досье и режим: ${cfg.dossierSummary.take(650)}" else ""}
            ${if (cfg.suppsSummary.isNotBlank()) "Стек БАДов: ${cfg.suppsSummary.take(250)}" else ""}
            ${if (cfg.workoutPlanSummary.isNotBlank()) "План тренировок/приседаний: ${cfg.workoutPlanSummary.take(450)}" else ""}

            ТРЕБОВАНИЯ:
            - Опирайся на дату, погоду, магнитные бури NOAA и выпитую воду / статус задач за сегодня (хвали, если уже сделано; пинай по-свойски, если ещё не сделано или ленится).
            - Строго ОДНО короткое ударное предложение в body (15–20 слов, макс 180 символов).
            - Верни ТОЛЬКО валидный JSON без markdown: {"title":"короткий заголовок с эмодзи до 36 симв","body":"одно ударное предложение до 180 симв"}
        """.trimIndent()
    }

    private fun tryCallGeminiForPush(
        cfg: PushConfig,
        apiKey: String,
        cp: Checkpoint,
        nowHhMm: String,
        todayTask: String
    ): Triple<String, String, String>? {
        val prompt = buildAiPushPrompt(cfg, cp, nowHhMm, todayTask)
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
                .put("temperature", 0.9)
                .put("maxOutputTokens", 220)
            if (!isGemma && !isLatest) {
                when {
                    lower.contains("gemini-3") || lower.contains("gemini-4") || lower.contains("hydrogen") -> {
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

            val encModel = URLEncoder.encode(model, "UTF-8").replace("+", "%20")
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$encModel:generateContent"
            val callBudget = remaining.coerceIn(2_000L, 16_000L).toInt()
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

    fun parsePushTitleBody(rawText: String, fallbackTitle: String): Pair<String, String> {
        val clean = rawText.replace("```json", "", ignoreCase = true).replace("```", "").trim()
        try {
            val start = clean.indexOf('{')
            val end = clean.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val obj = JSONObject(clean.substring(start, end + 1))
                val t = obj.optString("title", fallbackTitle).trim().take(48)
                val b = obj.optString("body", "").trim().take(280)
                if (b.isNotBlank()) return (t.ifBlank { fallbackTitle }) to b
            }
        } catch (_: Exception) {
        }
        return fallbackTitle to clean.take(260)
    }
}
