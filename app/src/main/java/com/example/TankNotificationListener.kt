package com.example

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Optional local-only NotificationListenerService.
 * Strictly disabled until the user grants Notification Access in Android Settings
 * and enables autoCatchBlackoutNotifs inside VeinyTank.
 * Reads ONLY power-outage schedule text matching ChOE-bot / Oblenergo markers; never logs or uploads notifications.
 */
class TankNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val ctx = applicationContext
        if (!BlackoutManager.isAutoNotifCatchEnabled(ctx)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val rawFull = "$title\n$text".trim()
        val full = BlackoutManager.sanitizeOutageRawText(rawFull)
        if (full.length < 15) return

        val looksLikeOutage = (
            full.contains("Початок", ignoreCase = true) &&
                full.contains("Закінчення", ignoreCase = true)
            ) || (
            (full.contains("ГПВ", ignoreCase = true) ||
                full.contains("відключен", ignoreCase = true) ||
                full.contains("Чернігівобленерго", ignoreCase = true) ||
                full.contains("ChOE-bot", ignoreCase = true)) &&
                Regex("""\d{1,2}:\d{2}""").containsMatchIn(full)
            )
        if (!looksLikeOutage) return

        val res = BlackoutManager.ingestRawText(ctx, full, "notif_auto", preserveExistingOnEmpty = true)
        if (!res.optBoolean("preservedExisting", false) &&
            !res.optBoolean("ignoredMenuStub", false) &&
            (res.optInt("parsedCount", 0) > 0 || res.optBoolean("noOutagesParsed", false))
        ) {
            ctx.sendBroadcast(
                Intent(BlackoutManager.ACTION_BLACKOUT_UPDATED).setPackage(ctx.packageName)
            )
        }
    }
}
