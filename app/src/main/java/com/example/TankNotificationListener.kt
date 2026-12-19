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
    companion object {
        private val TRUSTED_PACKAGES = setOf(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.telegram.messenger.beta",
            "org.telegram.plus",
            "org.thunderdog.challegram",
            "tw.nekomimi.nekogram",
            "nekox.messenger",
            "xyz.nextalone.nagram",
            "nu.gpu.nagram",
            "com.xta.nagram",
            "com.radolyn.ayugram",
            "ua.itaysonlab.messenger",
            "org.forkclient.messenger",
            "org.aka.messenger",
            "ua.energy.dtek",
            "com.dtek.app",
            "ua.choe.app",
            "com.choe.app",
            "ua.oblenergo.chernihiv",
            "com.yasno.app",
            "ua.yasno.app"
        )

        private val TRUSTED_PACKAGE_PREFIXES = listOf(
            "org.telegram.",
            "xyz.nextalone.nagram",
            "nu.gpu.nagram",
            "tw.nekomimi.nekogram",
            "ua.energy.",
            "com.chernigivoblenergo.",
            "ua.oblenergo."
        )

        internal fun isTrustedSourcePackage(pkg: String?, ownPackage: String = ""): Boolean {
            val clean = pkg?.trim().orEmpty()
            if (clean.isEmpty()) return false
            if (ownPackage.isNotEmpty() && clean == ownPackage) return false
            if (clean in TRUSTED_PACKAGES) return true
            return TRUSTED_PACKAGE_PREFIXES.any { clean.startsWith(it) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val ctx = applicationContext ?: return
        if (!BlackoutManager.isAutoNotifCatchEnabled(ctx)) return
        if (!isTrustedSourcePackage(sbn.packageName, ctx.packageName)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val rawFull = "$title\n$text".trim()
        val full = BlackoutManager.sanitizeOutageRawText(rawFull)
        if (full.length < 15) return

        val hasTimeToken = Regex("""\d{1,2}[:.]\d{2}""").containsMatchIn(full)
        val hasExplicitBotPair = full.contains("Початок", ignoreCase = true) &&
            full.contains("Закінчення", ignoreCase = true)
        val looksLikeOutage = (hasExplicitBotPair && hasTimeToken) ||
            (BlackoutManager.hasOutageContext(full) && hasTimeToken)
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
