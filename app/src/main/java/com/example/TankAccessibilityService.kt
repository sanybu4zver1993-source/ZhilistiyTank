package com.example

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Lightweight, zero-inspection AccessibilityService for Veiny Tank:
 * - android:canRetrieveWindowContent="false" and eventTypes = 0 (never reads screen text, inputs, or packages)
 * - Dual live StateFlow tracking:
 *   1) isConnectedFlow: real onServiceConnected / onUnbind / onDestroy lifecycle state
 *   2) isListedInSettingsFlow: Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES (detects HyperOS "Crashed services" / Restricted Settings kills)
 * - Keeps background audio capture & call reminders unblocked on Android 15 / HyperOS 2.0
 */
class TankAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        runCatching {
            serviceInfo = serviceInfo?.apply {
                eventTypes = 0
                packageNames = null
            }
        }
        liveInstanceRef.set(this)
        connectedAtMs.set(System.currentTimeMillis())
        _isConnectedFlow.value = true
        _isListedInSettingsFlow.value = isListedInSystemSettings(applicationContext)
        runCatching { CoachScheduler.rescheduleOnBootIfEnabled(applicationContext) }
        runCatching { VikaCallManager.rescheduleOnBoot(applicationContext) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Complete no-op: zero UI inspection.
    }

    override fun onInterrupt() {
        // No-op: service holds no audio/focus locks.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        liveInstanceRef.compareAndSet(this, null)
        _isConnectedFlow.value = false
        runCatching { _isListedInSettingsFlow.value = isListedInSystemSettings(applicationContext) }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        liveInstanceRef.compareAndSet(this, null)
        _isConnectedFlow.value = false
        runCatching { _isListedInSettingsFlow.value = isListedInSystemSettings(applicationContext) }
        super.onDestroy()
    }

    companion object {
        private val liveInstanceRef = AtomicReference<TankAccessibilityService?>(null)
        private val connectedAtMs = AtomicLong(0L)

        private val _isConnectedFlow = MutableStateFlow(false)
        val isConnectedFlow: StateFlow<Boolean> = _isConnectedFlow.asStateFlow()

        private val _isListedInSettingsFlow = MutableStateFlow(false)
        val isListedInSettingsFlow: StateFlow<Boolean> = _isListedInSettingsFlow.asStateFlow()

        fun isConnected(): Boolean = liveInstanceRef.get() != null || _isConnectedFlow.value

        fun getConnectedAtMs(): Long = connectedAtMs.get()

        fun isListedInSystemSettings(ctx: Context): Boolean {
            val flat = runCatching {
                Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            }.getOrNull() ?: return false
            val fullName = "${ctx.packageName}/${TankAccessibilityService::class.java.name}"
            val shortName = "${ctx.packageName}/.TankAccessibilityService"
            return flat.split(':').any { entry ->
                val clean = entry.trim()
                clean.equals(fullName, ignoreCase = true) || clean.equals(shortName, ignoreCase = true)
            }
        }

        fun refreshStatus(ctx: Context): Pair<Boolean, Boolean> {
            val live = liveInstanceRef.get() != null
            if (_isConnectedFlow.value != live) {
                _isConnectedFlow.value = live
            }
            val listed = isListedInSystemSettings(ctx)
            if (_isListedInSettingsFlow.value != listed) {
                _isListedInSettingsFlow.value = listed
            }
            return live to listed
        }

        fun getCompactStatusHint(ctx: Context): String {
            val (live, listed) = refreshStatus(ctx)
            return when {
                live -> "✅ Спец. сервис активен (live)"
                listed -> "⚠️ Сервис включён, но заглушен HyperOS — перезапусти и сними ⋮ ограничения"
                else -> "⚪ Спец. сервис выключен — включи в Скачанных сервисах"
            }
        }

        fun openAccessibilitySettingsWithGuidance(ctx: Context) {
            runCatching {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(intent)
                Toast.makeText(
                    ctx,
                    "Открой: Скачанные сервисы → Дневник: Фоновый сервис",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure {
                openRestrictedSettingsAppInfoWithGuidance(ctx)
            }
        }

        fun openRestrictedSettingsAppInfoWithGuidance(ctx: Context) {
            runCatching {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", ctx.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(intent)
                val msg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    "Нажми ⋮ в углу → «Разрешить настройки с ограничениями»"
                } else {
                    "Проверь разрешения приложения в настройках"
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            }
        }

        internal fun setStateForTest(connected: Boolean, listedInSettings: Boolean) {
            _isConnectedFlow.value = connected
            _isListedInSettingsFlow.value = listedInSettings
        }
    }
}
