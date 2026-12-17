package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TankBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            val appCtx = context.applicationContext ?: context
            TankAlarmReceiver.runBroadcastTaskAsync(this, appCtx, 2, "bootReschedule", wakeTimeoutMs = 15_000L) {
                WaterSyncBus.rescheduleOnBoot(appCtx)
                CoachScheduler.rescheduleOnBootIfEnabled(appCtx)
                VikaCallManager.rescheduleOnBoot(appCtx)
            }
        }
    }
}
