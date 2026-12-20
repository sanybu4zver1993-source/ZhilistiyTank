package com.example

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

object WaterSyncBus {
    private const val PREFS = "daily_counter_state"
    private const val LEGACY_PREFS = "TankWaterLedger"
    private const val KEY_QUEUE = "pending_events_json"
    private const val KEY_CACHE_DAY = "cache_day"
    private const val KEY_CACHE_ML = "cache_ml"
    private const val KEY_WATER_REMINDER_ENABLED = "water_reminder_enabled"
    private const val KEY_NEXT_WATER_ALARM_TS = "next_water_alarm_ts"
    private const val KEY_HYDRATION_GOAL = "water_hydration_goal"
    private const val KEY_BODY_WEIGHT_KG = "water_body_weight_kg"
    private const val KEY_NORM_ML = "water_norm_ml"
    private const val KEY_INTERVAL_MIN = "water_interval_min"
    private const val KEY_SIP_ML = "water_sip_ml"

    const val WATER_CHANNEL_ID = "daily_counter_alert"
    const val WATER_NOTIF_ID = 102
    const val ACTION_WATER_SIP_LOG = "com.example.action.WATER_SIP_LOG"
    const val ACTION_WATER_SNOOZE = "com.example.action.WATER_SNOOZE"
    const val EXTRA_SIP_DELTA_ML = "sip_delta_ml"
    const val EXTRA_IS_WATER_SIP_ALARM = "is_water_sip_alarm"
    const val DEFAULT_SIP_ML = 25

    fun sipWordRu(count: Int): String {
        val mod100 = kotlin.math.abs(count) % 100
        val mod10 = kotlin.math.abs(count) % 10
        return when {
            mod100 in 11..14 -> "глотков"
            mod10 == 1 -> "глоток"
            mod10 in 2..4 -> "глотка"
            else -> "глотков"
        }
    }

    private const val MAX_QUEUE_EVENTS = 100

    data class HydrationProfile(
        val weightKg: Double,
        val goal: String,
        val normMl: Int,
        val intervalMin: Int,
        val enabled: Boolean,
        val sipMl: Int
    )

    data class WaterSipPrompt(
        val title: String,
        val body: String,
        val recommendedSips: Int,
        val recommendedMl: Int,
        val nextDelaySec: Long
    )

    @Volatile
    var activeListener: (() -> Unit)? = null

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun calcScientificNormMl(weightKg: Double, goal: String, trainingDay: Boolean = false): Int {
        val cleanGoal = goal.lowercase(Locale.US).trim()
        val mlPerKg = when (cleanGoal) {
            "cut" -> if (trainingDay) 36.0 else 34.0
            "bulk" -> if (trainingDay) 34.0 else 32.0
            else -> if (trainingDay) 33.0 else 30.0
        }
        if (!weightKg.isFinite() || weightKg < 35.0 || weightKg > 250.0) {
            return if (cleanGoal == "cut") 3000 else 2700
        }
        val raw = weightKg * mlPerKg
        val rounded50 = ((raw / 50.0).roundToInt() * 50)
        return rounded50.coerceIn(1800, 4800)
    }

    fun mlToSips(ml: Int, sipMl: Int = DEFAULT_SIP_ML): Int {
        val unit = sipMl.coerceIn(15, 40)
        return max(1, ceil(ml.toDouble() / unit.toDouble()).toInt())
    }

    fun loadProfile(ctx: Context): HydrationProfile {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val goal = sp.getString(KEY_HYDRATION_GOAL, "cut") ?: "cut"
        val weightKg = sp.getFloat(KEY_BODY_WEIGHT_KG, 0f).toDouble()
        val savedNorm = sp.getInt(KEY_NORM_ML, 0)
        val normMl = if (savedNorm >= 1000) savedNorm else calcScientificNormMl(weightKg, goal)
        return HydrationProfile(
            weightKg = weightKg,
            goal = goal,
            normMl = normMl,
            intervalMin = sp.getInt(KEY_INTERVAL_MIN, 0).coerceIn(0, 240),
            enabled = sp.getBoolean(KEY_WATER_REMINDER_ENABLED, true),
            sipMl = sp.getInt(KEY_SIP_ML, DEFAULT_SIP_ML).coerceIn(15, 40)
        )
    }

    fun updateHydrationProfile(
        ctx: Context,
        weightKg: Double,
        goal: String,
        normMl: Int,
        intervalMin: Int,
        enabled: Boolean
    ): HydrationProfile {
        val cleanGoal = when (goal.lowercase(Locale.US).trim()) {
            "cut", "maintenance", "bulk" -> goal.lowercase(Locale.US).trim()
            else -> "cut"
        }
        val effectiveNorm = if (normMl >= 1000) normMl.coerceIn(1000, 6000) else calcScientificNormMl(weightKg, cleanGoal)
        val cleanInterval = intervalMin.coerceIn(0, 240)
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
            .putString(KEY_HYDRATION_GOAL, cleanGoal)
            .putFloat(KEY_BODY_WEIGHT_KG, if (weightKg.isFinite() && weightKg > 0) weightKg.toFloat() else 0f)
            .putInt(KEY_NORM_ML, effectiveNorm)
            .putInt(KEY_INTERVAL_MIN, cleanInterval)
            .putBoolean(KEY_WATER_REMINDER_ENABLED, enabled)
            .commit()

        if (enabled) {
            val todayMl = getDisplayTotalMl(ctx)
            val cal = Calendar.getInstance()
            val prompt = buildSipReminderCopy(
                todayMl = todayMl,
                normMl = effectiveNorm,
                goal = cleanGoal,
                hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                intervalOverrideMin = cleanInterval,
                sipMl = DEFAULT_SIP_ML,
                minuteOfDay = cal.get(Calendar.MINUTE)
            )
            scheduleWaterReminderWithQuietHours(ctx, prompt.nextDelaySec)
        } else {
            cancelWaterAlarm(ctx)
        }
        return loadProfile(ctx)
    }

    fun buildSipReminderCopy(
        todayMl: Int,
        normMl: Int,
        goal: String,
        hourOfDay: Int,
        intervalOverrideMin: Int = 0,
        sipMl: Int = DEFAULT_SIP_ML,
        minuteOfDay: Int = 0
    ): WaterSipPrompt {
        val safeNorm = normMl.coerceAtLeast(1500)
        val safeToday = todayMl.coerceAtLeast(0)
        val remaining = (safeNorm - safeToday).coerceAtLeast(0)
        val pct = ((safeToday * 100.0) / safeNorm).roundToInt().coerceIn(0, 999)
        val sipsLeft = if (remaining > 0) mlToSips(remaining, sipMl) else 0
        val isCut = goal == "cut"

        val baseDelaySec: Long = when {
            remaining == 0 -> 180L * 60L
            intervalOverrideMin > 0 -> intervalOverrideMin.toLong() * 60L
            hourOfDay >= 21 -> 90L * 60L
            isCut && pct < 55 && hourOfDay in 12..20 -> 50L * 60L
            isCut -> 60L * 60L
            else -> 75L * 60L
        }

        if (remaining == 0) {
            val recSips = 2
            val recMl = recSips * sipMl
            return WaterSipPrompt(
                title = "💧 Саня, 2 глотка по жажде",
                body = "Норма закрыта ($pct%)! Без перелива — просто $recSips ${sipWordRu(recSips)}, если сухо во рту.",
                recommendedSips = recSips,
                recommendedMl = recMl,
                nextDelaySec = baseDelaySec
            )
        }

        val intervalMin = (baseDelaySec / 60L).toInt().coerceAtLeast(30)
        // Evening fluid taper starts at 21:00; pace active hydration across remaining waking window until 21:30
        val taperEndMin = 21 * 60 + 30
        val nowMin = (hourOfDay.coerceIn(0, 23) * 60) + minuteOfDay.coerceIn(0, 59)
        val remainingWakingMin = (taperEndMin - nowMin).coerceAtLeast(intervalMin)
        val slotsLeft = (remainingWakingMin.toDouble() / intervalMin.toDouble()).coerceAtLeast(1.0)
        val neededMlPerSlot = (remaining.toDouble() / slotsLeft).roundToInt()

        val unitMl = sipMl.coerceIn(15, 40).toDouble()
        val pacedSips = (neededMlPerSlot.toDouble() / unitMl).roundToInt()

        return when {
            hourOfDay >= 21 -> {
                val recSips = 3
                val recMl = recSips * sipMl
                WaterSipPrompt(
                    title = "💧 Саня, выпей сейчас $recSips ${sipWordRu(recSips)}",
                    body = "Вечернее снижение — лишь $recSips ${sipWordRu(recSips)}, чтобы спать спокойно без ночных походов. Прогресс: $pct%.",
                    recommendedSips = recSips,
                    recommendedMl = recMl,
                    nextDelaySec = baseDelaySec
                )
            }
            hourOfDay in 6..10 && safeToday < 450 -> {
                val recSips = pacedSips.coerceIn(6, 9)
                val recMl = recSips * sipMl
                WaterSipPrompt(
                    title = "💧 Саня, выпей сейчас $recSips ${sipWordRu(recSips)}",
                    body = "Утренний запуск после сна — ровный темп до вечера без залпа. Прогресс: $pct%, осталось ~$sipsLeft ${sipWordRu(sipsLeft)}.",
                    recommendedSips = recSips,
                    recommendedMl = recMl,
                    nextDelaySec = baseDelaySec
                )
            }
            else -> {
                val recSips = if (remaining < 150) {
                    mlToSips(remaining, sipMl).coerceIn(2, 5)
                } else {
                    // Cap single resting bolus at ~250 ml (10 sips) to stay well within gastric emptying and avoid AVP-suppressed diuresis
                    pacedSips.coerceIn(4, 10)
                }
                val recMl = recSips * sipMl
                val reasonLine = when {
                    recSips >= 9 && neededMlPerSlot > 250 ->
                        "Держу потолок $recSips ${sipWordRu(recSips)} за раз — чтобы вода усвоилась, а не ушла транзитом."
                    recSips >= 8 ->
                        "Чуть отстаёшь от ровного темпа — подтянем спокойно без залпа."
                    recSips in 5..7 ->
                        if (isCut) "Ровный ритм сушки под остаток дня: без тяжести и отёка."
                        else "Ровный темп под остаток дня — легко усваивается."
                    else ->
                        "Идёшь отлично — держим мягкий темп до вечера."
                }
                WaterSipPrompt(
                    title = "💧 Саня, выпей сейчас $recSips ${sipWordRu(recSips)}",
                    body = "$reasonLine Прогресс: $pct%, осталось ~$sipsLeft ${sipWordRu(sipsLeft)}.",
                    recommendedSips = recSips,
                    recommendedMl = recMl,
                    nextDelaySec = baseDelaySec
                )
            }
        }
    }

    fun getHydrationStatusJson(ctx: Context): String {
        val prof = loadProfile(ctx)
        val todayMl = getDisplayTotalMl(ctx)
        val nextTs = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).getLong(KEY_NEXT_WATER_ALARM_TS, 0L)
        val cal = Calendar.getInstance()
        val prompt = buildSipReminderCopy(
            todayMl = todayMl,
            normMl = prof.normMl,
            goal = prof.goal,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            intervalOverrideMin = prof.intervalMin,
            sipMl = prof.sipMl,
            minuteOfDay = cal.get(Calendar.MINUTE)
        )
        return JSONObject()
            .put("enabled", prof.enabled)
            .put("goal", prof.goal)
            .put("weightKg", prof.weightKg)
            .put("normMl", prof.normMl)
            .put("intervalMin", prof.intervalMin)
            .put("sipMl", prof.sipMl)
            .put("todayMl", todayMl)
            .put("todaySips", if (todayMl > 0) mlToSips(todayMl, prof.sipMl) else 0)
            .put("remainingMl", (prof.normMl - todayMl).coerceAtLeast(0))
            .put("remainingSips", if (prof.normMl > todayMl) mlToSips(prof.normMl - todayMl, prof.sipMl) else 0)
            .put("recommendedSips", prompt.recommendedSips)
            .put("recommendedMl", prompt.recommendedMl)
            .put("nextAlarmTs", nextTs)
            .put("channelId", WATER_CHANNEL_ID)
            .toString()
    }

    @Synchronized
    fun clearAll(ctx: Context) {
        cancelWaterAlarm(ctx)
        SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit().clear().commit()
        try {
            TileService.requestListeningState(ctx, ComponentName(ctx, WaterTileService::class.java))
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun getDisplayTotalMl(ctx: Context): Int {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val today = todayKey()
        return if (sp.getString(KEY_CACHE_DAY, "") == today) {
            sp.getInt(KEY_CACHE_ML, 0)
        } else {
            sp.edit().putString(KEY_CACHE_DAY, today).putInt(KEY_CACHE_ML, 0).apply()
            0
        }
    }

    fun enqueueFromTile(ctx: Context, deltaMl: Int): Int = enqueueFromSource(ctx, deltaMl, "qs_tile")

    fun enqueueFromSource(ctx: Context, deltaMl: Int, source: String = "qs_tile", slot: Int = 0): Int {
        if (slot != 0) return 0
        val updatedTotal: Int
        val listenerSnapshot: (() -> Unit)?
        synchronized(this) {
            val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
            val today = todayKey()
            val base = getDisplayTotalMl(ctx)
            updatedTotal = (base + deltaMl).coerceAtLeast(0)

            val arr = try {
                JSONArray(sp.getString(KEY_QUEUE, "[]"))
            } catch (_: Exception) {
                JSONArray()
            }
            val evt = JSONObject().apply {
                put("id", UUID.randomUUID().toString())
                put("ts", System.currentTimeMillis())
                put("day", today)
                put("deltaMl", deltaMl)
                put("source", source)
                put("slot", slot)
            }
            arr.put(evt)

            val bounded = if (arr.length() > MAX_QUEUE_EVENTS) {
                JSONArray().apply {
                    for (i in (arr.length() - MAX_QUEUE_EVENTS) until arr.length()) {
                        put(arr.get(i))
                    }
                }
            } else {
                arr
            }

            sp.edit()
                .putString(KEY_QUEUE, bounded.toString())
                .putString(KEY_CACHE_DAY, today)
                .putInt(KEY_CACHE_ML, updatedTotal)
                .commit()

            listenerSnapshot = activeListener
        }

        val prof = loadProfile(ctx)
        if (prof.enabled) {
            val cal = Calendar.getInstance()
            val prompt = buildSipReminderCopy(
                todayMl = updatedTotal,
                normMl = prof.normMl,
                goal = prof.goal,
                hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                intervalOverrideMin = prof.intervalMin,
                sipMl = prof.sipMl,
                minuteOfDay = cal.get(Calendar.MINUTE)
            )
            scheduleWaterReminderWithQuietHours(ctx, prompt.nextDelaySec)
        }
        try {
            TileService.requestListeningState(ctx, ComponentName(ctx, WaterTileService::class.java))
        } catch (_: Exception) {
        }
        listenerSnapshot?.invoke()
        return updatedTotal
    }

    @Synchronized
    fun peekPendingJson(ctx: Context, slot: Int = 0): String {
        if (slot != 0) return "[]"
        val arr = try {
            JSONArray(SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).getString(KEY_QUEUE, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val filtered = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            if (item.optInt("slot", 0) == 0) {
                filtered.put(item)
            }
        }
        return filtered.toString()
    }

    @Synchronized
    fun ackEventsAndSyncDisplay(ctx: Context, ackIdsJson: String, authoritativeTodayMl: Int, slot: Int = 0) {
        if (slot != 0) return
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val ackSet = mutableSetOf<String>()
        val ackArr = try { JSONArray(ackIdsJson) } catch (_: Exception) { JSONArray() }
        for (i in 0 until ackArr.length()) {
            val id = ackArr.optString(i, "").trim()
            if (id.isNotEmpty()) ackSet.add(id)
        }

        val currentArr = try { JSONArray(sp.getString(KEY_QUEUE, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val remaining = JSONArray()
        for (i in 0 until currentArr.length()) {
            val item = currentArr.optJSONObject(i) ?: continue
            val itemSlot = item.optInt("slot", 0)
            val itemId = item.optString("id")
            if (itemSlot != 0 || itemId !in ackSet) remaining.put(item)
        }

        sp.edit()
            .putString(KEY_QUEUE, remaining.toString())
            .putString(KEY_CACHE_DAY, todayKey())
            .putInt(KEY_CACHE_ML, authoritativeTodayMl.coerceAtLeast(0))
            .commit()

        try {
            TileService.requestListeningState(ctx, ComponentName(ctx, WaterTileService::class.java))
        } catch (_: Exception) {
        }
    }

    fun getWaterDropSoundUri(ctx: Context): Uri {
        return Uri.parse("android.resource://${ctx.packageName}/${R.raw.tank_water_drop}")
    }

    fun ensureWaterChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.deleteNotificationChannel("tank_water_sip") }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val ch = NotificationChannel(
            WATER_CHANNEL_ID,
            "Счётчик воды",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Оффлайн-напоминания по счётчику воды"
            setSound(getWaterDropSoundUri(ctx), audioAttrs)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 45L, 70L, 45L)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(ch)
    }

    fun dispatchWaterSipNotification(ctx: Context, isTest: Boolean = false): Boolean {
        val prof = loadProfile(ctx)
        val todayMl = getDisplayTotalMl(ctx)
        val cal = Calendar.getInstance()
        val prompt = buildSipReminderCopy(
            todayMl = todayMl,
            normMl = prof.normMl,
            goal = prof.goal,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            intervalOverrideMin = prof.intervalMin,
            sipMl = prof.sipMl,
            minuteOfDay = cal.get(Calendar.MINUTE)
        )

        if (!isTest) {
            if (!prof.enabled) return false
            if (todayMl >= prof.normMl) {
                val tomorrowMorning = computeTomorrowMorningMillis()
                SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS).edit()
                    .putLong(KEY_NEXT_WATER_ALARM_TS, tomorrowMorning)
                    .apply()
                dispatchAlarmAt(ctx, WATER_NOTIF_ID, tomorrowMorning, prompt.title, prompt.body)
                return false
            }
            scheduleWaterReminderWithQuietHours(ctx, prompt.nextDelaySec)
        }

        if (!CoachScheduler.canPostOsNotifications(ctx)) return false

        ensureWaterChannel(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val launchIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_module", "water")
        }
        val contentPi = PendingIntent.getActivity(
            ctx,
            WATER_NOTIF_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val primaryPi = PendingIntent.getBroadcast(
            ctx,
            1021,
            Intent(ctx, TankAlarmReceiver::class.java).apply {
                action = ACTION_WATER_SIP_LOG
                putExtra(EXTRA_SIP_DELTA_ML, prompt.recommendedMl)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val useHalfSecondary = prompt.recommendedSips >= 6
        val halfSips = (prompt.recommendedSips / 2).coerceAtLeast(1)
        val halfMl = halfSips * prof.sipMl
        val secondaryLabel: String
        val secondaryPi: PendingIntent
        if (useHalfSecondary) {
            secondaryLabel = "💧 Половина ($halfSips ${sipWordRu(halfSips)})"
            secondaryPi = PendingIntent.getBroadcast(
                ctx,
                1022,
                Intent(ctx, TankAlarmReceiver::class.java).apply {
                    action = ACTION_WATER_SIP_LOG
                    putExtra(EXTRA_SIP_DELTA_ML, halfMl)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            secondaryLabel = "⏰ Позже (30 мин)"
            secondaryPi = PendingIntent.getBroadcast(
                ctx,
                1023,
                Intent(ctx, TankAlarmReceiver::class.java).apply {
                    action = ACTION_WATER_SNOOZE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val soundUri = getWaterDropSoundUri(ctx)
        val primaryLabel = "✅ Выпил ${prompt.recommendedSips} ${sipWordRu(prompt.recommendedSips)}"
        val notification = NotificationCompat.Builder(ctx, WATER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (isTest) "${prompt.title} (тест)" else prompt.title)
            .setContentText(prompt.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(prompt.body))
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 45L, 70L, 45L))
            .setContentIntent(contentPi)
            .addAction(0, primaryLabel, primaryPi)
            .addAction(0, secondaryLabel, secondaryPi)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        nm.notify(WATER_NOTIF_ID, notification)
        return true
    }

    private fun computeTomorrowMorningMillis(): Long {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, 8)
        cal.set(Calendar.MINUTE, 30)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun computeQuietHoursAwareTriggerMillis(delaySeconds: Long): Long {
        val target = System.currentTimeMillis() + (delaySeconds * 1000L)
        val cal = Calendar.getInstance().apply { timeInMillis = target }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)

        val isQuietNightLate = hour > 22 || (hour == 22 && minute >= 30)
        val isQuietMorningEarly = hour < 8 || (hour == 8 && minute < 30)

        if (isQuietNightLate) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, 8)
            cal.set(Calendar.MINUTE, 30)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        } else if (isQuietMorningEarly) {
            cal.set(Calendar.HOUR_OF_DAY, 8)
            cal.set(Calendar.MINUTE, 30)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun scheduleWaterReminderWithQuietHours(ctx: Context, delaySeconds: Long): Boolean {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val enabled = sp.getBoolean(KEY_WATER_REMINDER_ENABLED, true)
        val triggerAt = computeQuietHoursAwareTriggerMillis(delaySeconds)
        sp.edit()
            .putBoolean(KEY_WATER_REMINDER_ENABLED, enabled)
            .putLong(KEY_NEXT_WATER_ALARM_TS, triggerAt)
            .apply()
        if (!enabled) return false
        val prof = loadProfile(ctx)
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
        val prompt = buildSipReminderCopy(
            todayMl = getDisplayTotalMl(ctx),
            normMl = prof.normMl,
            goal = prof.goal,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            intervalOverrideMin = prof.intervalMin,
            sipMl = prof.sipMl,
            minuteOfDay = cal.get(Calendar.MINUTE)
        )
        return dispatchAlarmAt(ctx, WATER_NOTIF_ID, triggerAt, prompt.title, prompt.body)
    }

    fun cancelWaterAlarm(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
                putExtra("notif_id", WATER_NOTIF_ID)
                putExtra(EXTRA_IS_WATER_SIP_ALARM, true)
            }
            val pi = PendingIntent.getBroadcast(
                ctx,
                WATER_NOTIF_ID,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        } catch (_: Exception) {
        }
    }

    fun rescheduleOnBoot(ctx: Context) {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        if (!sp.getBoolean(KEY_WATER_REMINDER_ENABLED, true)) return
        val savedTs = sp.getLong(KEY_NEXT_WATER_ALARM_TS, 0L)
        val now = System.currentTimeMillis()
        val prof = loadProfile(ctx)
        val triggerAt = if (savedTs > now + 60_000L) {
            savedTs
        } else {
            val calNow = Calendar.getInstance()
            val prompt = buildSipReminderCopy(
                todayMl = getDisplayTotalMl(ctx),
                normMl = prof.normMl,
                goal = prof.goal,
                hourOfDay = calNow.get(Calendar.HOUR_OF_DAY),
                intervalOverrideMin = prof.intervalMin,
                sipMl = prof.sipMl,
                minuteOfDay = calNow.get(Calendar.MINUTE)
            )
            computeQuietHoursAwareTriggerMillis(prompt.nextDelaySec)
        }
        dispatchAlarmAt(ctx, WATER_NOTIF_ID, triggerAt, "💧 Саня, выпей сейчас 6 глотков", "Ровный ритм воды под остаток дня.")
    }

    fun dispatchAlarmAt(ctx: Context, alarmId: Int, triggerAt: Long, title: String, body: String): Boolean {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ctx, TankAlarmReceiver::class.java).apply {
            putExtra("notif_id", alarmId)
            putExtra(EXTRA_IS_WATER_SIP_ALARM, alarmId == WATER_NOTIF_ID)
            putExtra("title", title)
            putExtra("body", body)
        }
        val pi = PendingIntent.getBroadcast(
            ctx,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
    }
}
