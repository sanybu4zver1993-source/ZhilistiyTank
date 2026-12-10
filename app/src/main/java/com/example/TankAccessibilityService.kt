package com.example

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Privacy-safe AccessibilityService for Veiny Tank:
 * - android:canRetrieveWindowContent="false" (never reads screen text, inputs, or passwords)
 * - Tracks last foreground trigger package for MacroDroid / Termux / Telegram / Tank automation awareness
 * - Improves background process resilience on HyperOS 2.0 / Android 15 (non-root)
 */
class TankAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnectedFlag.set(true)
        connectedAtMs.set(System.currentTimeMillis())
        runCatching { CoachScheduler.rescheduleOnBootIfEnabled(applicationContext) }
        runCatching { VikaCallManager.rescheduleOnBoot(applicationContext) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isNotEmpty()) {
            lastSeenPackage.set(pkg)
            lastEventAtMs.set(System.currentTimeMillis())
        }
    }

    override fun onInterrupt() {
        // No-op: service does not hold audio/focus locks.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isConnectedFlag.set(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isConnectedFlag.set(false)
        super.onDestroy()
    }

    companion object {
        private val isConnectedFlag = AtomicBoolean(false)
        private val connectedAtMs = AtomicLong(0L)
        private val lastEventAtMs = AtomicLong(0L)
        private val lastSeenPackage = AtomicReference("")

        fun isConnected(): Boolean = isConnectedFlag.get()
        fun getConnectedAtMs(): Long = connectedAtMs.get()
        fun getLastEventAtMs(): Long = lastEventAtMs.get()
        fun getLastSeenPackage(): String = lastSeenPackage.get()
    }
}
