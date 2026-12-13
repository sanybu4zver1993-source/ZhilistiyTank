package com.example

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Main UI Process -> Isolated `:vault` Process Binder Client (Part J).
 * Keeps connection asynchronous and safely falls back to in-process telemetry if binding is unavailable
 * (e.g., stripped test runners).
 */
object VaultProcessBridge {
    private const val TAG = "VeinyTankVaultIPC"

    @Volatile
    private var remoteBinder: IBinder? = null

    @Volatile
    private var bindingInFlight = false

    private var activeConnection: ServiceConnection? = null
    private val bindWaiters = mutableListOf<CountDownLatch>()
    private val lock = Any()

    @Volatile
    var lastVaultTelemetry: JSONObject? = null
        private set

    fun isBound(): Boolean = remoteBinder?.isBinderAlive == true

    fun ensureBoundAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        synchronized(lock) {
            if (remoteBinder?.isBinderAlive == true || bindingInFlight) return
            bindingInFlight = true
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    synchronized(lock) {
                        remoteBinder = service
                        bindingInFlight = false
                        bindWaiters.forEach { it.countDown() }
                        bindWaiters.clear()
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    synchronized(lock) {
                        remoteBinder = null
                        bindingInFlight = false
                    }
                }
            }
            activeConnection = conn
            val ok = runCatching {
                val intent = Intent(appCtx, VaultCryptoService::class.java)
                appCtx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!ok) {
                bindingInFlight = false
                activeConnection = null
                bindWaiters.forEach { it.countDown() }
                bindWaiters.clear()
            }
        }
    }

    private fun awaitBinder(ctx: Context, timeoutMs: Long): IBinder? {
        remoteBinder?.takeIf { it.isBinderAlive }?.let { return it }
        val latch = CountDownLatch(1)
        synchronized(lock) {
            remoteBinder?.takeIf { it.isBinderAlive }?.let { return it }
            bindWaiters.add(latch)
        }
        ensureBoundAsync(ctx)
        runCatching { latch.await(timeoutMs.coerceIn(100L, 4000L), TimeUnit.MILLISECONDS) }
        return remoteBinder?.takeIf { it.isBinderAlive }
    }

    fun invokeBinderTransact(binder: IBinder, opCode: Int, argJson: String = "{}"): JSONObject? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(VaultCryptoService.DESCRIPTOR)
            data.writeString(argJson)
            val transacted = binder.transact(opCode, data, reply, 0)
            if (!transacted) return null
            reply.readException()
            val raw = reply.readString() ?: return null
            JSONObject(raw)
        } catch (t: Throwable) {
            Log.w(TAG, ":vault Binder transact failed ($opCode): ${t.message}")
            null
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    fun pingTelemetryBlocking(ctx: Context, timeoutMs: Long = 1200L): JSONObject {
        val mainPid = Process.myPid()
        val binder = awaitBinder(ctx, timeoutMs)
        if (binder != null) {
            val res = invokeBinderTransact(binder, VaultCryptoService.TX_PING_TELEMETRY)
            if (res != null && res.optBoolean("ok", false)) {
                val isolated = res.optInt("pid", -1) != mainPid
                res.put("isolatedPid", isolated).put("bound", true).put("mainPid", mainPid)
                lastVaultTelemetry = res
                return res
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("bound", false)
            .put("isolatedPid", false)
            .put("mainPid", mainPid)
            .put("processName", ":vault (ожидание bind)")
    }

    fun run4GbStressTestBlocking(ctx: Context, timeoutMs: Long = 2000L): JSONObject {
        val mainPid = Process.myPid()
        val binder = awaitBinder(ctx, timeoutMs)
        if (binder != null) {
            val res = invokeBinderTransact(binder, VaultCryptoService.TX_RUN_4GB_STRESS_PROBE)
            if (res != null && res.optBoolean("ok", false)) {
                res.put("isolatedPid", res.optInt("pid", -1) != mainPid)
                    .put("bound", true)
                    .put("mainPid", mainPid)
                lastVaultTelemetry = res
                return res
            }
        }
        // Fallback so Robolectric / restricted environments still verify stress engine deterministically
        val localRes = runIsolated4GbStressProbe(ctx.applicationContext)
        localRes.put("isolatedPid", false).put("bound", false).put("mainPid", mainPid)
        lastVaultTelemetry = localRes
        return localRes
    }

    fun trimVaultProcess(ctx: Context, unbindAfter: Boolean = false): JSONObject {
        val binder = remoteBinder?.takeIf { it.isBinderAlive }
        val res = if (binder != null) {
            invokeBinderTransact(binder, VaultCryptoService.TX_TRIM_VAULT)
                ?: JSONObject().put("ok", false)
        } else {
            JSONObject().put("ok", true).put("bound", false).put("trimmed", false)
        }
        if (unbindAfter) {
            unbindQuietly(ctx)
        }
        return res
    }

    fun unbindQuietly(ctx: Context) {
        synchronized(lock) {
            val conn = activeConnection
            activeConnection = null
            remoteBinder = null
            bindingInFlight = false
            bindWaiters.forEach { it.countDown() }
            bindWaiters.clear()
            if (conn != null) {
                runCatching { ctx.applicationContext.unbindService(conn) }
            }
        }
    }
}
