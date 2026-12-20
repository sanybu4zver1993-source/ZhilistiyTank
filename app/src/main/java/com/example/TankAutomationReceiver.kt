package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Authenticated local BroadcastReceiver for MacroDroid and Termux (`am broadcast`) automations.
 * Requires the per-device local token from BlackoutManager so untrusted apps cannot inject data.
 */
class TankAutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || intent.action != BlackoutManager.ACTION_INGEST_EVENT) return
        val appCtx = context.applicationContext
        val token = intent.getStringExtra("token")
        if (!BlackoutManager.verifyAutomationToken(appCtx, token)) {
            Log.w("SystemBridgeReceiver", "Rejected automation broadcast: invalid token")
            return
        }

        val type = (intent.getStringExtra("type") ?: "auto").trim().lowercase()
        val rawText = (intent.getStringExtra("text") ?: intent.getStringExtra("raw") ?: "").trim()
        val source = (intent.getStringExtra("source") ?: "macro_termux").trim().take(32)

        when (type) {
            "water" -> {
                val ml = intent.getIntExtra("ml", 250).coerceIn(50, 2000)
                WaterSyncBus.enqueueFromTile(appCtx, ml)
                BlackoutManager.recordMacroTrigger(appCtx, "💧 +${ml}мл ($source)")
            }
            "blackout" -> {
                if (rawText.isNotBlank()) {
                    BlackoutManager.ingestRawText(appCtx, rawText, source)
                    BlackoutManager.recordMacroTrigger(appCtx, "⚡ График света ($source)")
                }
            }
            else -> {
                if (rawText.contains("Початок", ignoreCase = true) ||
                    rawText.contains("Закінчення", ignoreCase = true) ||
                    rawText.contains("ГПВ", ignoreCase = true) ||
                    rawText.contains("відключ", ignoreCase = true) ||
                    rawText.contains("обмеж", ignoreCase = true)
                ) {
                    BlackoutManager.ingestRawText(appCtx, rawText, source)
                    BlackoutManager.recordMacroTrigger(appCtx, "⚡ График ($source)")
                } else if (rawText.isNotBlank()) {
                    BlackoutManager.recordMacroTrigger(appCtx, rawText.take(100))
                }
            }
        }

        appCtx.sendBroadcast(
            Intent(BlackoutManager.ACTION_BLACKOUT_UPDATED).setPackage(appCtx.packageName)
        )
    }
}
