package com.example

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.io.File

/**
 * Lossless one-time SharedPreferences migrator used when transitioning
 * legacy preference filenames to neutral technical names across app upgrades.
 *
 * Uses synchronous commit() and deletes the legacy file only after commit() == true
 * so no Tank*.xml remnants linger in shared_prefs/ after an upgrade.
 */
object SystemPrefsMigrator {

    @Synchronized
    fun prefs(context: Context, newName: String, legacyName: String): SharedPreferences {
        val target = context.getSharedPreferences(newName, Context.MODE_PRIVATE)
        if (legacyName != newName && target.all.isEmpty()) {
            val legacy = context.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
            val all = legacy.all
            if (all.isNotEmpty()) {
                val editor = target.edit()
                for ((key, value) in all) {
                    when (value) {
                        is String -> editor.putString(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Float -> editor.putFloat(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Set<*> -> {
                            @Suppress("UNCHECKED_CAST")
                            editor.putStringSet(key, HashSet(value as Set<String>))
                        }
                    }
                }
                if (editor.commit()) {
                    deleteLegacyPrefs(context, legacyName)
                }
            }
        }
        return target
    }

    /**
     * Also removes the legacy preference file so panic wipes or explicit resets
     * never leave Tank*.xml remnants or re-hydrate stale entries on the next read.
     */
    @Synchronized
    fun clearWithLegacy(context: Context, newName: String, legacyName: String) {
        context.getSharedPreferences(newName, Context.MODE_PRIVATE).edit().clear().commit()
        if (legacyName != newName) {
            deleteLegacyPrefs(context, legacyName)
        }
    }

    private fun deleteLegacyPrefs(context: Context, legacyName: String) {
        runCatching {
            context.getSharedPreferences(legacyName, Context.MODE_PRIVATE).edit().clear().commit()
        }
        val deleted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { context.deleteSharedPreferences(legacyName) }.getOrDefault(false)
        } else {
            false
        }
        if (!deleted) {
            runCatching {
                val dataDir = context.applicationInfo?.dataDir
                if (!dataDir.isNullOrBlank()) {
                    val xml = File(dataDir, "shared_prefs/$legacyName.xml")
                    if (xml.exists()) xml.delete()
                }
            }
        }
    }
}
