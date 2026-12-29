package com.example

import android.app.Application
import android.content.Context

/**
 * Earliest-possible Application entry point so the persistent crash logger is installed
 * before ContentProviders (MlKitInitProvider, InitializationProvider) and MainActivity run.
 */
class TankApp : Application() {
    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (base != null) {
            runCatching {
                TankCrashLogger.installGlobalHandler(base.applicationContext ?: base)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching {
            TankCrashLogger.installGlobalHandler(applicationContext)
        }
    }
}
