package com.example

import android.content.Context
import android.content.SharedPreferences

/**
 * Lossless one-time SharedPreferences migrator used when transitioning
 * legacy preference filenames to neutral technical names across app upgrades.
 */
object SystemPrefsMigrator {

    @Synchronized
    fun prefs(context: Context, newName: String, legacyName: String): SharedPreferences {
        val target = context.getSharedPreferences(newName, Context.MODE_PRIVATE)
        if (target.all.isEmpty() && legacyName != newName) {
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
                editor.commit()
            }
        }
        return target
    }

    /**
     * Also clears the legacy preference file so panic wipes or explicit resets
     * do not accidentally re-hydrate stale entries on the next read.
     */
    fun clearWithLegacy(context: Context, newName: String, legacyName: String) {
        context.getSharedPreferences(newName, Context.MODE_PRIVATE).edit().clear().commit()
        if (legacyName != newName) {
            context.getSharedPreferences(legacyName, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
