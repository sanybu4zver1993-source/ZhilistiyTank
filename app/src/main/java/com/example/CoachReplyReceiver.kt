package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import java.util.concurrent.Executors

class CoachReplyReceiver : BroadcastReceiver() {
    companion object {
        private val replyExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CoachScheduler.ACTION_INLINE_REPLY) return
        val remoteResults = RemoteInput.getResultsFromIntent(intent) ?: return
        val replyText = remoteResults.getCharSequence(CoachScheduler.KEY_TEXT_REPLY)?.toString()?.trim().orEmpty()
        if (replyText.isEmpty()) return

        val appCtx = context.applicationContext
        val notifId = intent.getIntExtra(CoachScheduler.EXTRA_NOTIF_ID, CoachScheduler.BASE_ALARM_ID)
        val origTitle = intent.getStringExtra(CoachScheduler.EXTRA_ORIG_TITLE).orEmpty()
        val origBody = intent.getStringExtra(CoachScheduler.EXTRA_ORIG_BODY).orEmpty()
        val origSender = intent.getStringExtra(CoachScheduler.EXTRA_ORIG_SENDER).orEmpty()
            .ifBlank { "Вика · Тренер" }
        val openRewardId = intent.getStringExtra(CoachScheduler.EXTRA_ORIG_REWARD_ID).orEmpty()
        val isVideo = intent.getBooleanExtra(CoachScheduler.EXTRA_ORIG_IS_VIDEO, false)
        val lockscreenVisible = intent.getBooleanExtra(CoachScheduler.EXTRA_LOCKSCREEN_VISIBLE, false)

        val pending = goAsync()
        replyExecutor.execute {
            try {
                CoachScheduler.handleUserQuickReply(
                    ctx = appCtx,
                    notifId = notifId,
                    userReplyRaw = replyText,
                    origTitle = origTitle,
                    origBody = origBody,
                    origSender = origSender,
                    openRewardId = openRewardId,
                    isVideo = isVideo,
                    lockscreenVisible = lockscreenVisible
                )
            } catch (t: Throwable) {
                TankCrashLogger.recordNonFatal(appCtx, "CoachReplyReceiver.onReceive", t)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
