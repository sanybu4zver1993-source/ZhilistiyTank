package com.example

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.concurrent.Executors

class TankAlarmReceiver : BroadcastReceiver() {
    companion object {
        private val pushExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext ?: context
        TankCrashLogger.installGlobalHandler(appCtx)
        try {
            if (intent.action == VikaCallService.ACTION_BROADCAST_DECLINE) {
                val scenario = intent.getStringExtra(VikaCallService.EXTRA_SCENARIO) ?: "general"
                val phrase = intent.getStringExtra(VikaCallService.EXTRA_PHRASE) ?: ""
                val clipId = intent.getStringExtra(VikaCallService.EXTRA_CLIP_ID) ?: ""
                VikaCallManager.handleBroadcastDeclineFallback(appCtx, scenario, phrase, clipId)
                return
            }

            val isVikaCall = intent.getBooleanExtra("is_vika_call", false)
            if (isVikaCall) {
                try {
                    val isRedial = intent.getBooleanExtra("is_vika_redial", false)
                    val scenario = intent.getStringExtra("call_scenario") ?: "general"
                    val phrase = intent.getStringExtra("call_phrase") ?: ""
                    val clipId = intent.getStringExtra("call_clip_id") ?: ""
                    val cfg = VikaCallManager.loadConfig(appCtx)
                    if (isRedial) {
                        VikaCallManager.cancelRedial(appCtx)
                        VikaCallManager.triggerIncomingCall(appCtx, scenario, phrase, clipId, isRedial = true, fromBackground = true)
                    } else if (cfg.enabled) {
                        VikaCallManager.scheduleAutoCallSlots(appCtx, System.currentTimeMillis() + 60_000L)
                        VikaCallManager.triggerIncomingCall(appCtx, scenario, phrase, clipId, isRedial = false, fromBackground = true)
                    }
                } catch (t: Throwable) {
                    TankCrashLogger.recordCrash(appCtx, "TankAlarmReceiver.vikaCall", t)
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
                val pendingResult = goAsync()
                pushExecutor.execute {
                    try {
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
                    } catch (t: Throwable) {
                        TankCrashLogger.recordNonFatal(appCtx, "TankAlarmReceiver.coachPush", t)
                    } finally {
                        pendingResult.finish()
                    }
                }
                return
            }

            val title = intent.getStringExtra("title") ?: "Системное напоминание"
            val body = intent.getStringExtra("body") ?: "Проверка протокола"
            val notifId = intent.getIntExtra("notif_id", 1001)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "tank_alerts"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(channelId, "Протоколы и ЦНС", NotificationManager.IMPORTANCE_HIGH)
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
