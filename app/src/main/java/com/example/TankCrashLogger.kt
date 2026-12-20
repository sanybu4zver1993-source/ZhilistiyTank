package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent local ring-buffer crash & non-fatal error logger (last 10 entries, max 16 KB).
 * Redacts API keys and tokens before writing to disk.
 */
object TankCrashLogger {

    private const val PREFS = "diag_event_state"
    private const val LEGACY_PREFS = "TankCrashPrefs"
    private const val KEY_COUNT = "crash_count"
    private const val LOG_FILE_NAME = "tank_crash_log.json"
    private const val MAX_ENTRIES = 10
    private const val MAX_BYTES = 16 * 1024

    @Volatile
    private var handlerInstalled = false

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    private val lock = Any()

    fun sanitize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var out: String = raw
        val patterns = listOf(
            Regex("""AIza[0-9A-Za-z_-]{12,}"""),
            Regex("""AQ\.[0-9A-Za-z_.-]{12,}"""),
            Regex("""gsk_[0-9A-Za-z_-]{12,}"""),
            Regex("""nvapi-[0-9A-Za-z_-]{12,}"""),
            Regex("""cfut_[0-9A-Za-z_-]{12,}"""),
            Regex("""sk-[0-9A-Za-z_-]{12,}"""),
            Regex("""(Bearer\s+)[0-9A-Za-z_.-]{8,}""", RegexOption.IGNORE_CASE),
            Regex("""((?:key|token|apiKey|password|secret)["']?\s*[:=]\s*["']?)([^\s"',&}]+)""", RegexOption.IGNORE_CASE)
        )
        for (i in 0..5) {
            out = out.replace(patterns[i], "[REDACTED]")
        }
        out = out.replace(patterns[6]) { "${it.groupValues[1]}[REDACTED]" }
        out = out.replace(patterns[7]) { "${it.groupValues[1]}[REDACTED]" }
        return out
    }

    fun installGlobalHandler(appCtx: Context) {
        if (handlerInstalled) return
        synchronized(lock) {
            if (handlerInstalled) return
            val safeCtx = appCtx.applicationContext ?: appCtx
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            previousHandler = prev
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    recordEntry(
                        ctx = safeCtx,
                        kind = "FATAL",
                        source = "uncaught:${thread.name}",
                        throwable = throwable,
                        note = ""
                    )
                }
                prev?.uncaughtException(thread, throwable)
            }
            handlerInstalled = true
        }
    }

    fun recordCrash(ctx: Context, source: String, throwable: Throwable, note: String = "") {
        recordEntry(ctx, "FATAL", source, throwable, note)
    }

    fun recordNonFatal(ctx: Context, source: String, throwable: Throwable?, note: String = "") {
        recordEntry(ctx, "NON_FATAL", source, throwable, note)
    }

    private fun logFile(ctx: Context): File {
        val dir = runCatching { ctx.noBackupFilesDir }.getOrNull() ?: ctx.filesDir
        return File(dir, LOG_FILE_NAME)
    }

    private fun formatStack(throwable: Throwable?): String {
        if (throwable == null) return ""
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        pw.flush()
        return sanitize(sw.toString()).take(1600)
    }

    private fun recordEntry(
        ctx: Context,
        kind: String,
        source: String,
        throwable: Throwable?,
        note: String
    ) {
        synchronized(lock) {
            runCatching {
                val safeCtx = ctx.applicationContext ?: ctx
                val f = logFile(safeCtx)
                val existing = loadEntriesLocked(f)
                val now = System.currentTimeMillis()
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                val msg = sanitize(
                    buildString {
                        if (throwable != null) {
                            append(throwable::class.java.simpleName)
                            val tm = throwable.message
                            if (!tm.isNullOrBlank()) append(": ").append(tm)
                        }
                        if (note.isNotBlank()) {
                            if (isNotEmpty()) append(" | ")
                            append(note)
                        }
                    }.ifBlank { source }
                ).take(400)

                val entry = JSONObject()
                    .put("ts", now)
                    .put("time", fmt.format(Date(now)))
                    .put("kind", kind)
                    .put("source", sanitize(source).take(100))
                    .put("message", msg)
                    .put("stack", formatStack(throwable))

                val list = mutableListOf<JSONObject>()
                for (i in 0 until existing.length()) {
                    existing.optJSONObject(i)?.let { list.add(it) }
                }
                list.add(0, entry)
                while (list.size > MAX_ENTRIES) {
                    list.removeAt(list.size - 1)
                }

                // Shrink down until JSON payload fits MAX_BYTES
                var arr = JSONArray(list)
                while (arr.toString().toByteArray(Charsets.UTF_8).size > MAX_BYTES && list.size > 1) {
                    list.removeAt(list.size - 1)
                    arr = JSONArray(list)
                }

                f.parentFile?.mkdirs()
                f.writeText(arr.toString(), Charsets.UTF_8)
                SystemPrefsMigrator.prefs(safeCtx, PREFS, LEGACY_PREFS).edit()
                    .putInt(KEY_COUNT, list.size)
                    .commit()
            }
        }
    }

    private fun loadEntriesLocked(f: File): JSONArray {
        if (!f.exists() || f.length() <= 0L) return JSONArray()
        return runCatching {
            JSONArray(f.readText(Charsets.UTF_8))
        }.getOrElse { JSONArray() }
    }

    fun getReportJson(ctx: Context): JSONObject {
        synchronized(lock) {
            val safeCtx = ctx.applicationContext ?: ctx
            val arr = loadEntriesLocked(logFile(safeCtx))
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                sb.append("[").append(o.optString("time")).append("] ")
                    .append(o.optString("kind")).append(" · ")
                    .append(o.optString("source")).append("\n")
                    .append(o.optString("message"))
                val st = o.optString("stack")
                if (st.isNotBlank()) {
                    sb.append("\n").append(st.lines().take(6).joinToString("\n"))
                }
                if (i < arr.length() - 1) sb.append("\n----------------\n")
            }
            return JSONObject()
                .put("ok", true)
                .put("count", arr.length())
                .put("entries", arr)
                .put("formattedText", sb.toString())
        }
    }

    fun clear(ctx: Context): JSONObject {
        synchronized(lock) {
            val safeCtx = ctx.applicationContext ?: ctx
            runCatching { logFile(safeCtx).delete() }
            SystemPrefsMigrator.prefs(safeCtx, PREFS, LEGACY_PREFS).edit()
                .putInt(KEY_COUNT, 0)
                .commit()
            return JSONObject().put("ok", true).put("count", 0)
        }
    }
}
