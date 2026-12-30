package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

data class WorkoutTimerSnapshot(
    val active: Boolean = false,
    val sessionId: String = "",
    val dayKey: String = "",
    val dayTitle: String = "",
    val startedAtMs: Long = 0L,
    val segmentStartMs: Long = 0L,
    val pausedElapsedMs: Long = 0L,
    val isPaused: Boolean = false,
    val currentExId: String = "",
    val currentExName: String = "",
    val currentSet: Int = 0,
    val currentRep: Int = 0,
    val exRunning: Boolean = false,
    val exStartedAtMs: Long = 0L,
    val exElapsedSec: Int = 0,
    val exTargetSec: Int = 0,
    val exercisesJson: String = "[]",
    val updatedAtMs: Long = 0L,
    val stopRequested: Boolean = false,
    val segmentStartElapsedMs: Long = 0L,
    val exStartedElapsedMs: Long = 0L
)

/**
 * Foreground service keeping an active workout timer alive across backgrounding,
 * screen-off, and HyperOS memory pressure. All elapsed/remaining math strictly uses
 * epoch timestamps persisted in SharedPreferences (never accumulated handler ticks).
 */
class WorkoutTimerService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val action = intent?.action ?: ACTION_START_OR_UPDATE
        when (action) {
            ACTION_STOP -> {
                val snap = loadSnapshot(this)
                if (snap != null && snap.active) {
                    val now = System.currentTimeMillis()
                    val frozenElapsed = computeElapsedMs(snap, now)
                    val frozenExSec = computeExElapsedSec(snap, now)
                    val frozen = JSONObject(loadStateJson(this).ifBlank { "{}" }).apply {
                        put("active", true)
                        put("isPaused", true)
                        put("pausedElapsedMs", frozenElapsed)
                        put("segmentStartMs", 0L)
                        put("segmentStartElapsedMs", 0L)
                        put("exRunning", false)
                        put("exStartedAtMs", 0L)
                        put("exStartedElapsedMs", 0L)
                        put("exElapsedSec", frozenExSec)
                        put("stopRequested", true)
                        put("updatedAtMs", now)
                    }
                    saveState(this, frozen.toString(), commit = true)
                }
                releaseWakeLock()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PAUSE -> {
                val snap = loadSnapshot(this)
                if (snap != null && snap.active) {
                    val now = System.currentTimeMillis()
                    val frozenElapsed = computeElapsedMs(snap, now)
                    val frozenExSec = computeExElapsedSec(snap, now)
                    val pausedObj = JSONObject(loadStateJson(this).ifBlank { "{}" }).apply {
                        put("active", true)
                        put("isPaused", true)
                        put("pausedElapsedMs", frozenElapsed)
                        put("segmentStartMs", 0L)
                        put("segmentStartElapsedMs", 0L)
                        put("exRunning", false)
                        put("exStartedAtMs", 0L)
                        put("exStartedElapsedMs", 0L)
                        put("exElapsedSec", frozenExSec)
                        put("updatedAtMs", now)
                    }
                    saveState(this, pausedObj.toString(), commit = true)
                    val updated = parseSnapshot(pausedObj.toString())
                    releaseWakeLock()
                    if (updated != null) {
                        promoteForeground(updated)
                    }
                } else {
                    releaseWakeLock()
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                val snap = loadSnapshot(this)
                if (snap != null && snap.active) {
                    val now = System.currentTimeMillis()
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val resumedObj = JSONObject(loadStateJson(this).ifBlank { "{}" }).apply {
                        put("active", true)
                        put("isPaused", false)
                        put("segmentStartMs", now)
                        put("segmentStartElapsedMs", nowElapsed)
                        put("stopRequested", false)
                        put("updatedAtMs", now)
                    }
                    saveState(this, resumedObj.toString(), commit = true)
                    val updated = parseSnapshot(resumedObj.toString())
                    if (updated != null) {
                        acquireWakeLock()
                        promoteForeground(updated)
                        return START_STICKY
                    }
                }
                releaseWakeLock()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                val extraJson = intent?.getStringExtra(EXTRA_STATE_JSON)
                if (!extraJson.isNullOrBlank()) {
                    saveState(this, extraJson, commit = true)
                }
                val snap = loadSnapshot(this)
                if (snap == null || !snap.active) {
                    releaseWakeLock()
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (snap.isPaused) {
                    releaseWakeLock()
                } else {
                    acquireWakeLock()
                }
                promoteForeground(snap)
                return if (snap.isPaused) START_NOT_STICKY else START_STICKY
            }
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            val existing = wakeLock
            if (existing != null && existing.isHeld) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
            }
            wl.acquire(MAX_WAKE_LOCK_MS)
            wakeLock = wl
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        }
        wakeLock = null
    }

    private fun promoteForeground(snap: WorkoutTimerSnapshot) {
        val notif = buildNotification(this, snap)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        const val PREFS_NAME = "workout_timer_state"
        const val KEY_STATE_JSON = "active_session_json"
        const val CHANNEL_ID = "workout_timer_channel"
        const val NOTIFICATION_ID = 42071
        const val WAKE_LOCK_TAG = "VeinyTank:WorkoutTimerWakeLock"
        const val MAX_WAKE_LOCK_MS = 3L * 60L * 60L * 1000L // 3h safety cap

        const val ACTION_START_OR_UPDATE = "com.veinytank.app.action.WORKOUT_TIMER_START_OR_UPDATE"
        const val ACTION_PAUSE = "com.veinytank.app.action.WORKOUT_TIMER_PAUSE"
        const val ACTION_RESUME = "com.veinytank.app.action.WORKOUT_TIMER_RESUME"
        const val ACTION_STOP = "com.veinytank.app.action.WORKOUT_TIMER_STOP"
        const val EXTRA_STATE_JSON = "state_json"

        fun parseSnapshot(jsonStr: String?): WorkoutTimerSnapshot? {
            if (jsonStr.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(jsonStr)
                val exArr = o.optJSONArray("exercises")?.toString() ?: o.optString("exercisesJson", "[]")
                WorkoutTimerSnapshot(
                    active = o.optBoolean("active", false),
                    sessionId = o.optString("sessionId", "").take(64),
                    dayKey = o.optString("dayKey", "").take(48),
                    dayTitle = o.optString("dayTitle", "").take(120),
                    startedAtMs = o.optLong("startedAtMs", 0L).coerceAtLeast(0L),
                    segmentStartMs = o.optLong("segmentStartMs", 0L).coerceAtLeast(0L),
                    pausedElapsedMs = o.optLong("pausedElapsedMs", 0L).coerceAtLeast(0L),
                    isPaused = o.optBoolean("isPaused", false),
                    currentExId = o.optString("currentExId", "").take(80),
                    currentExName = o.optString("currentExName", "").take(120),
                    currentSet = o.optInt("currentSet", 0).coerceAtLeast(0),
                    currentRep = o.optInt("currentRep", 0).coerceAtLeast(0),
                    exRunning = o.optBoolean("exRunning", false),
                    exStartedAtMs = o.optLong("exStartedAtMs", 0L).coerceAtLeast(0L),
                    exElapsedSec = o.optInt("exElapsedSec", 0).coerceAtLeast(0),
                    exTargetSec = o.optInt("exTargetSec", 0).coerceAtLeast(0),
                    exercisesJson = exArr,
                    updatedAtMs = o.optLong("updatedAtMs", 0L).coerceAtLeast(0L),
                    stopRequested = o.optBoolean("stopRequested", false),
                    segmentStartElapsedMs = o.optLong("segmentStartElapsedMs", 0L).coerceAtLeast(0L),
                    exStartedElapsedMs = o.optLong("exStartedElapsedMs", 0L).coerceAtLeast(0L)
                )
            }.getOrNull()
        }

        fun computeElapsedMs(
            snap: WorkoutTimerSnapshot,
            nowMs: Long = System.currentTimeMillis(),
            nowElapsedMs: Long = SystemClock.elapsedRealtime()
        ): Long {
            val base = snap.pausedElapsedMs.coerceAtLeast(0L)
            if (snap.isPaused || !snap.active) return base
            // Prefer monotonic elapsedRealtime when valid (survives NTP/TZ clock jumps in background)
            if (snap.segmentStartElapsedMs > 0L && nowElapsedMs >= snap.segmentStartElapsedMs) {
                return base + (nowElapsedMs - snap.segmentStartElapsedMs).coerceAtLeast(0L)
            }
            val segStart = if (snap.segmentStartMs > 0L) snap.segmentStartMs else snap.startedAtMs
            if (segStart <= 0L) return base
            return base + (nowMs - segStart).coerceAtLeast(0L)
        }

        fun computeExElapsedSec(
            snap: WorkoutTimerSnapshot,
            nowMs: Long = System.currentTimeMillis(),
            nowElapsedMs: Long = SystemClock.elapsedRealtime()
        ): Int {
            val base = snap.exElapsedSec.coerceAtLeast(0)
            if (!snap.exRunning) return base
            if (snap.exStartedElapsedMs > 0L && nowElapsedMs >= snap.exStartedElapsedMs) {
                val deltaSec = ((nowElapsedMs - snap.exStartedElapsedMs).coerceAtLeast(0L) / 1000L).toInt()
                return base + deltaSec
            }
            if (snap.exStartedAtMs <= 0L) return base
            val deltaSec = ((nowMs - snap.exStartedAtMs).coerceAtLeast(0L) / 1000L).toInt()
            return base + deltaSec
        }

        fun computeExRemainingSec(snap: WorkoutTimerSnapshot, nowMs: Long = System.currentTimeMillis()): Int {
            if (snap.exTargetSec <= 0) return 0
            return (snap.exTargetSec - computeExElapsedSec(snap, nowMs)).coerceAtLeast(0)
        }

        fun formatClock(totalSec: Int): String {
            val s = totalSec.coerceAtLeast(0)
            val h = s / 3600
            val m = (s % 3600) / 60
            val rem = s % 60
            return if (h > 0) {
                "%d:%02d:%02d".format(h, m, rem)
            } else {
                "%02d:%02d".format(m, rem)
            }
        }

        fun saveState(ctx: Context, json: String, commit: Boolean = false) {
            val safe = if (json.length > 64_000) json.take(64_000) else json
            val ed = ctx.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STATE_JSON, safe)
            if (commit) ed.commit() else ed.apply()
        }

        fun loadStateJson(ctx: Context): String {
            return ctx.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_STATE_JSON, "") ?: ""
        }

        fun loadSnapshot(ctx: Context): WorkoutTimerSnapshot? =
            parseSnapshot(loadStateJson(ctx))

        fun clearState(ctx: Context, commit: Boolean = false) {
            val ed = ctx.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_STATE_JSON)
            if (commit) ed.commit() else ed.apply()
        }

        fun startOrUpdate(ctx: Context, json: String) {
            val appCtx = ctx.applicationContext
            // Stamp monotonic elapsedRealtime anchors so wall-clock jumps never break background timers
            val enrichedJson = runCatching {
                val o = JSONObject(json)
                val nowElapsed = SystemClock.elapsedRealtime()
                if (o.optBoolean("active", false) && !o.optBoolean("isPaused", false)) {
                    if (o.optLong("segmentStartElapsedMs", 0L) <= 0L || o.optLong("segmentStartElapsedMs", 0L) > nowElapsed) {
                        val wallDelta = (System.currentTimeMillis() - o.optLong("segmentStartMs", System.currentTimeMillis())).coerceAtLeast(0L)
                        o.put("segmentStartElapsedMs", (nowElapsed - wallDelta).coerceAtLeast(1L))
                    }
                } else {
                    o.put("segmentStartElapsedMs", 0L)
                }
                if (o.optBoolean("exRunning", false)) {
                    if (o.optLong("exStartedElapsedMs", 0L) <= 0L || o.optLong("exStartedElapsedMs", 0L) > nowElapsed) {
                        val exWallDelta = (System.currentTimeMillis() - o.optLong("exStartedAtMs", System.currentTimeMillis())).coerceAtLeast(0L)
                        o.put("exStartedElapsedMs", (nowElapsed - exWallDelta).coerceAtLeast(1L))
                    }
                } else {
                    o.put("exStartedElapsedMs", 0L)
                }
                o.toString()
            }.getOrDefault(json)
            saveState(appCtx, enrichedJson, commit = true)
            val snap = parseSnapshot(enrichedJson)
            if (snap == null || !snap.active) {
                stopServiceOnly(appCtx)
                return
            }
            val intent = Intent(appCtx, WorkoutTimerService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_STATE_JSON, enrichedJson)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure {
                // Keep state persisted even if background FGS launch is throttled
                saveState(appCtx, json, commit = true)
            }
        }

        fun stopServiceAndClear(ctx: Context) {
            val appCtx = ctx.applicationContext
            clearState(appCtx, commit = true)
            stopServiceOnly(appCtx)
        }

        private fun stopServiceOnly(appCtx: Context) {
            runCatching {
                appCtx.stopService(Intent(appCtx, WorkoutTimerService::class.java))
            }
        }

        private fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Таймер тренировки",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Показывает активную тренировку и защищает таймер от выгрузки системой"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }

        internal fun buildNotification(ctx: Context, snap: WorkoutTimerSnapshot): Notification {
            val now = System.currentTimeMillis()
            val elapsedMs = computeElapsedMs(snap, now)
            val openIntent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPending = PendingIntent.getActivity(
                ctx,
                42072,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val toggleAction = if (snap.isPaused) ACTION_RESUME else ACTION_PAUSE
            val toggleLabel = if (snap.isPaused) "Продолжить" else "Пауза"
            val togglePending = PendingIntent.getService(
                ctx,
                42073,
                Intent(ctx, WorkoutTimerService::class.java).apply { action = toggleAction },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val stopPending = PendingIntent.getService(
                ctx,
                42074,
                Intent(ctx, WorkoutTimerService::class.java).apply { action = ACTION_STOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = if (snap.isPaused) {
                "⏸ Тренировка на паузе · ${formatClock((elapsedMs / 1000L).toInt())}"
            } else {
                "⏱ Идёт тренировка"
            }
            val exLine = snap.currentExName.ifBlank { snap.dayTitle.ifBlank { "Активная сессия" } }
            val setSuffix = if (snap.currentSet > 0) " · подх. ${snap.currentSet}" else ""
            val body = "$exLine$setSuffix"

            val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(body)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(contentPending)
                .addAction(0, toggleLabel, togglePending)
                .addAction(0, "Стоп", stopPending)

            if (!snap.isPaused) {
                builder
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setWhen((now - elapsedMs).coerceAtLeast(0L))
            } else {
                builder.setShowWhen(false).setUsesChronometer(false)
            }
            return builder.build()
        }
    }
}
