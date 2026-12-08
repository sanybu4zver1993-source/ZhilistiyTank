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
        val isCoachPush = intent.getBooleanExtra("is_coach_push", false)
        if (isCoachPush) {
            val isCustomSchedule = intent.getBooleanExtra("is_custom_schedule_push", false)
            val cpIdx = intent.getIntExtra("checkpoint_idx", 0)
            val customSlotIdx = intent.getIntExtra("custom_slot_idx", 0)
            val customLabel = intent.getStringExtra("custom_label") ?: ""
            val customHhMm = intent.getStringExtra("custom_hhmm") ?: ""
            val appCtx = context.applicationContext
            val pendingResult = goAsync()
            pushExecutor.execute {
                try {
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
                } catch (_: Throwable) {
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
    }
}
