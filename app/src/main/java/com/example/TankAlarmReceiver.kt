package com.example

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class TankAlarmReceiver : BroadcastReceiver() {
    companion object {
        private const val PRIO_VIKA_CALL = 0
        private const val PRIO_BLACKOUT = 1
        private const val PRIO_BOOT = 2
        private const val PRIO_COACH = 3
        private const val PRIO_REWARD = 4

        private val taskSeq = AtomicLong(0L)

        private class PrioritizedTask(
            val priority: Int,
            val block: () -> Unit
        ) : Runnable, Comparable<PrioritizedTask> {
            private val seq = taskSeq.incrementAndGet()
            override fun run() = block()
            override fun compareTo(other: PrioritizedTask): Int {
                val p = priority.compareTo(other.priority)
                return if (p != 0) p else seq.compareTo(other.seq)
            }
        }

        private val sharedExecutor = ThreadPoolExecutor(
            1,
            2,
            30L,
            TimeUnit.SECONDS,
            PriorityBlockingQueue()
        ).apply { allowCoreThreadTimeOut(true) }

        internal fun runBroadcastTaskAsync(
            receiver: BroadcastReceiver,
            appCtx: Context,
            priority: Int,
            tag: String,
            wakeTimeoutMs: Long = 18_000L,
            work: () -> Unit
        ) {
            val pendingResult = runCatching { receiver.goAsync() }.getOrNull()
            sharedExecutor.execute(PrioritizedTask(priority) {
                var wl: PowerManager.WakeLock? = null
                try {
                    runCatching {
                        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                        wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SystemCleanup:$tag")?.apply {
                            setReferenceCounted(false)
                            acquire(wakeTimeoutMs)
                        }
                    }
                    work()
                } catch (t: Throwable) {
                    TankCrashLogger.recordNonFatal(appCtx, "TankAlarmReceiver.$tag", t)
                } finally {
                    runCatching {
                        if (wl?.isHeld == true) wl?.release()
                    }
                    runCatching { pendingResult?.finish() }
                }
            })
        }

        internal fun awaitAsyncTasksForTest(timeoutMs: Long = 3_000L): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (sharedExecutor.activeCount == 0 && sharedExecutor.queue.isEmpty()) {
                    return true
                }
                Thread.sleep(15L)
            }
            return sharedExecutor.activeCount == 0 && sharedExecutor.queue.isEmpty()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext ?: context
        TankCrashLogger.installGlobalHandler(appCtx)
        try {
            if (intent.action == WaterSyncBus.ACTION_WATER_SIP_LOG) {
                val deltaMl = intent.getIntExtra(WaterSyncBus.EXTRA_SIP_DELTA_ML, 75).coerceIn(15, 1000)
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(WaterSyncBus.WATER_NOTIF_ID)
                WaterSyncBus.enqueueFromSource(appCtx, deltaMl, "notif_sip")
                return
            }

            if (intent.action == WaterSyncBus.ACTION_WATER_SNOOZE) {
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(WaterSyncBus.WATER_NOTIF_ID)
                WaterSyncBus.scheduleWaterReminderWithQuietHours(appCtx, 30L * 60L)
                return
            }

            if (intent.action == VikaCallService.ACTION_BROADCAST_DECLINE) {
                val scenario = intent.getStringExtra(VikaCallService.EXTRA_SCENARIO) ?: "general"
                val phrase = intent.getStringExtra(VikaCallService.EXTRA_PHRASE) ?: ""
                val clipId = intent.getStringExtra(VikaCallService.EXTRA_CLIP_ID) ?: ""
                runBroadcastTaskAsync(this, appCtx, PRIO_VIKA_CALL, "vikaDecline") {
                    VikaCallManager.handleBroadcastDeclineFallback(appCtx, scenario, phrase, clipId)
                }
                return
            }

            val isVikaCall = intent.getBooleanExtra("is_vika_call", false)
            if (isVikaCall) {
                val isRedial = intent.getBooleanExtra("is_vika_redial", false)
                val scenario = intent.getStringExtra("call_scenario") ?: "general"
                val phrase = intent.getStringExtra("call_phrase") ?: ""
                val clipId = intent.getStringExtra("call_clip_id") ?: ""
                val slotMode = VikaCallManager.normalizeSlotMode(intent.getStringExtra("call_slot_mode"))
                runBroadcastTaskAsync(this, appCtx, PRIO_VIKA_CALL, "vikaCall") {
                    try {
                        val cfg = VikaCallManager.loadConfig(appCtx)
                        if (isRedial) {
                            VikaCallManager.cancelRedial(appCtx)
                            VikaCallManager.triggerIncomingCall(appCtx, scenario, phrase, clipId, isRedial = true, fromBackground = true, slotMode = slotMode)
                        } else if (cfg.enabled) {
                            VikaCallManager.scheduleAutoCallSlots(appCtx, System.currentTimeMillis() + 60_000L)
                            val normSc = VikaCallManager.normalizeScenario(scenario)
                            val skipRestWorkout = normSc == "workout" &&
                                cfg.everyOtherDayEnabled &&
                                !cfg.restDayCheckinEnabled &&
                                VikaCallManager.computeWorkoutCycleState(cfg).isRestDay
                            if (!skipRestWorkout) {
                                VikaCallManager.triggerIncomingCall(appCtx, scenario, phrase, clipId, isRedial = false, fromBackground = true, slotMode = slotMode)
                            }
                        }
                    } catch (t: Throwable) {
                        TankCrashLogger.recordCrash(appCtx, "TankAlarmReceiver.vikaCall", t)
                    }
                }
                return
            }

            val isCoachPush = intent.getBooleanExtra("is_coach_push", false)
            if (isCoachPush) {
                val isBlackoutWarning = intent.getBooleanExtra("is_blackout_warning", false)
                val isRewardPhotoPush = intent.getBooleanExtra("is_reward_photo_push", false)
                val isCustomSchedule = intent.getBooleanExtra("is_custom_schedule_push", false)
                val cpIdx = intent.getIntExtra("checkpoint_idx", 0)
                val customSlotIdx = intent.getIntExtra("custom_slot_idx", 0)
                val customLabel = intent.getStringExtra("custom_label") ?: ""
                val customHhMm = intent.getStringExtra("custom_hhmm") ?: ""
                val rewardContext = intent.getStringExtra("reward_context") ?: ""
                val rewardPhotoId = intent.getStringExtra("reward_photo_id") ?: ""
                val blackoutStartMs = intent.getLongExtra("blackout_start_ms", 0L)
                val blackoutEndMs = intent.getLongExtra("blackout_end_ms", 0L)
                val blackoutOffsetMin = intent.getIntExtra("blackout_offset_min", 60)

                val taskPrio = when {
                    isBlackoutWarning -> PRIO_BLACKOUT
                    isRewardPhotoPush -> PRIO_REWARD
                    else -> PRIO_COACH
                }
                runBroadcastTaskAsync(this, appCtx, taskPrio, "coachPush", wakeTimeoutMs = 30_000L) {
                    when {
                        isBlackoutWarning -> {
                            CoachScheduler.dispatchBlackoutWarningAlarm(appCtx, blackoutStartMs, blackoutEndMs, blackoutOffsetMin)
                        }
                        isRewardPhotoPush -> {
                            CoachScheduler.dispatchRewardPhotoNotification(appCtx, rewardContext, rewardPhotoId)
                        }
                        else -> {
                            val cfg = CoachScheduler.loadConfig(appCtx)
                            if (cfg.enabled) {
                                if (isCustomSchedule) {
                                    CoachScheduler.dispatchCustomScheduleAlarm(appCtx, customSlotIdx, customLabel, customHhMm)
                                } else {
                                    val cp = CoachScheduler.DAILY_CHECKPOINTS.getOrElse(cpIdx) { CoachScheduler.DAILY_CHECKPOINTS[0] }
                                    CoachScheduler.scheduleCheckpoint(appCtx, cp, System.currentTimeMillis() + 60_000L)
                                    CoachScheduler.generateAndDispatchCoachPush(appCtx, cpIdx, isTestNow = false)
                                }
                            }
                        }
                    }
                }
                return
            }

            val notifId = intent.getIntExtra("notif_id", 1001)
            val isWaterSipAlarm = intent.getBooleanExtra(WaterSyncBus.EXTRA_IS_WATER_SIP_ALARM, false) ||
                notifId == WaterSyncBus.WATER_NOTIF_ID
            if (isWaterSipAlarm) {
                runBroadcastTaskAsync(this, appCtx, PRIO_COACH, "waterSip") {
                    WaterSyncBus.dispatchWaterSipNotification(appCtx, isTest = false)
                }
                return
            }

            if (!CoachScheduler.canPostOsNotifications(appCtx)) return
            val title = intent.getStringExtra("title") ?: "Системное напоминание"
            val body = intent.getStringExtra("body") ?: "Проверка протокола"

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "system_alerts"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { nm.deleteNotificationChannel("tank_alerts") }
                val notifSound = runCatching {
                    android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                }.getOrNull()
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val ch = NotificationChannel(channelId, "Уведомления и таймеры", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Системные уведомления и таймеры"
                    if (notifSound != null) setSound(notifSound, attrs)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 90L, 70L, 120L)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                }
                nm.createNotificationChannel(ch)
            }
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPi = PendingIntent.getActivity(
                context,
                notifId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(contentPi)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(notifId, notification)
        } catch (t: Throwable) {
            TankCrashLogger.recordNonFatal(appCtx, "TankAlarmReceiver.onReceive", t)
        }
    }
}
