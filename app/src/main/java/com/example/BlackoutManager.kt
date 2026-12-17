package com.example

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Base64
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar
import java.util.Locale

object BlackoutManager {
    private const val PREFS = "TankBlackoutPrefs"
    private const val KEY_INTERVALS_JSON = "intervals_json"
    private const val KEY_UPDATED_AT_MS = "updated_at_ms"
    private const val KEY_SOURCE = "last_source"
    private const val KEY_RAW_PREVIEW = "raw_preview"
    private const val KEY_RAW_TEXT = "raw_schedule_text"
    private const val KEY_RAW_SAVED_AT_MS = "raw_saved_at_ms"
    private const val KEY_AUTOMATION_TOKEN = "automation_token"
    private const val KEY_AUTO_NOTIF_CATCH = "auto_notif_catch_enabled"
    private const val KEY_AI_WINDOW_LAST_KEY = "ai_synced_window_key"
    private const val KEY_AI_WINDOW_LAST_HASH = "ai_synced_intervals_hash"
    private const val KEY_LAST_MACRO_NOTE = "last_macro_note"
    private const val KEY_LAST_MACRO_AT = "last_macro_at"

    const val SCHEDULE_STALE_TTL_MS = 36L * 60L * 60L * 1000L

    const val ACTION_INGEST_EVENT = "com.veinytank.app.ACTION_INGEST_EVENT"
    const val ACTION_BLACKOUT_UPDATED = "com.veinytank.app.ACTION_BLACKOUT_UPDATED"
    const val PERM_SHIZUKU = "moe.shizuku.manager.permission.API_V23"
    const val PERM_TERMUX_RUN = "com.termux.permission.RUN_COMMAND"
    const val PKG_SHIZUKU = "moe.shizuku.privileged.api"
    const val PKG_TERMUX = "com.termux"
    const val PKG_MACRODROID = "com.arlosoft.macrodroid"

    private val OUTAGE_CONTEXT_REGEX = Regex(
        """(гпв|відключ|отключ|обмеж|огранич|світл|свет|електр|блекаут|blackout|черг|очеред|обленерго|oblenergo|choe|дтек|dtek|знеструм|графік\s+відкл|график\s+откл)""",
        RegexOption.IGNORE_CASE
    )
    private val TOMORROW_WORD_REGEX = Regex("""(?<!\p{L})(завтра|tomorrow)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val TODAY_WORD_REGEX = Regex("""(?<!\p{L})(сьогодні|сегодня|today|зараз|сейчас)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val EXPLICIT_DATE_REGEX = Regex("""\b(\d{4}-\d{2}-\d{2}|\d{1,2}[-./]\d{1,2}[-./]\d{2,4})\b""")

    data class BlackoutInterval(
        val startMs: Long,
        val endMs: Long,
        val kind: String = "GPV"
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("startMs", startMs)
            .put("endMs", endMs)
            .put("kind", kind)
    }

    @Synchronized
    fun getOrCreateAutomationToken(ctx: Context): String {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = sp.getString(KEY_AUTOMATION_TOKEN, null)
        if (!existing.isNullOrBlank() && existing.length >= 16) return existing
        val bytes = ByteArray(18).also { SecureRandom().nextBytes(it) }
        val fresh = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        sp.edit().putString(KEY_AUTOMATION_TOKEN, fresh).commit()
        return fresh
    }

    @Synchronized
    fun rotateAutomationToken(ctx: Context): String {
        val bytes = ByteArray(18).also { SecureRandom().nextBytes(it) }
        val fresh = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_AUTOMATION_TOKEN, fresh)
            .commit()
        return fresh
    }

    fun verifyAutomationToken(ctx: Context, candidate: String?): Boolean {
        if (candidate.isNullOrBlank()) return false
        val expected = getOrCreateAutomationToken(ctx).toByteArray(Charsets.UTF_8)
        val actual = candidate.trim().toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(expected, actual)
    }

    fun isAutoNotifCatchEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_NOTIF_CATCH, false)

    fun setAutoNotifCatchEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_NOTIF_CATCH, enabled)
            .commit()
    }

    fun hasOutageContext(text: String): Boolean =
        OUTAGE_CONTEXT_REGEX.containsMatchIn(text)

    private fun parseStrictLocalDate(dateRaw: String): LocalDate? {
        val trimmed = dateRaw.trim()
        if (trimmed.isEmpty()) return null
        val dParts = trimmed.split('-', '.', '/')
        if (dParts.size != 3) return null
        val a = dParts[0].toIntOrNull() ?: return null
        val b = dParts[1].toIntOrNull() ?: return null
        val c = dParts[2].toIntOrNull() ?: return null
        val (year, month, day) = if (a > 1000) {
            Triple(a, b, c)
        } else {
            val fullYear = if (c < 100) 2000 + c else c
            Triple(fullYear, b, a)
        }
        return try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun parseStrictLocalTime(timeRaw: String): LocalTime? {
        val tmParts = timeRaw.trim().split(':')
        if (tmParts.size != 2) return null
        val hh = tmParts[0].toIntOrNull() ?: return null
        val mm = tmParts[1].toIntOrNull() ?: return null
        if (hh !in 0..23 || mm !in 0..59) return null
        return try {
            LocalTime.of(hh, mm)
        } catch (_: DateTimeException) {
            null
        }
    }

    /**
     * Local 1ms regex/JSON parser (0 AI tokens!) for ChOE-bot / Oblenergo / generic outage text.
     * Supports:
     * 1) `Початок: DD-MM-YYYY HH:MM` ... `Закінчення: DD-MM-YYYY HH:MM` (also DD.MM.YYYY / YYYY-MM-DD / Початок:/Конец:)
     * 2) Ranges like `09:30 - 13:00` or `с 09:30 до 13:00` or `з 09:30 по 13:00` (ONLY when outage context is present)
     * 3) JSON array `[{"startMs":...,"endMs":...}]` or `[{"start":"09:30","end":"13:00"}]`
     */
    fun parseScheduleIntervals(rawText: String, refNowMs: Long = System.currentTimeMillis()): List<BlackoutInterval> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyList()

        // If a combined note preserves an [Авто-перехват]: section at the tail, parse the authoritative latest update first.
        val autoTag = "[Авто-перехват]:"
        val lastAutoIdx = trimmed.lastIndexOf(autoTag)
        if (lastAutoIdx > 0) {
            val tailSlice = trimmed.substring(lastAutoIdx + autoTag.length).trim()
            if (tailSlice.isNotEmpty()) {
                val tailIntervals = parseScheduleIntervals(tailSlice, refNowMs)
                if (tailIntervals.isNotEmpty()) return tailIntervals
            }
        }

        val zone = ZoneId.systemDefault()
        val refDate = Instant.ofEpochMilli(refNowMs).atZone(zone).toLocalDate()
        val collected = mutableListOf<BlackoutInterval>()

        // Path A: structured JSON array
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            runCatching {
                val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
                else JSONObject(trimmed).optJSONArray("intervals") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sMs = obj.optLong("startMs", 0L)
                    val eMs = obj.optLong("endMs", 0L)
                    val kind = obj.optString("kind", "GPV").ifBlank { "GPV" }
                    if (sMs > 0L && eMs > sMs) {
                        collected.add(BlackoutInterval(sMs, eMs, kind))
                    } else {
                        val sStr = obj.optString("start", "")
                        val eStr = obj.optString("end", "")
                        val dateStr = obj.optString("date", "")
                        val parsedPair = parseHhMmPair(sStr, eStr, dateStr, refNowMs)
                        if (parsedPair != null) {
                            collected.add(BlackoutInterval(parsedPair.first, parsedPair.second, kind))
                        }
                    }
                }
            }
        }

        // Path B: Oblenergo bot explicit Початок / Закінчення pairs (never cross another Початок)
        if (collected.isEmpty()) {
            val pairRegex = Regex(
                """(?:Початок|Начало)\s*:\s*(\d{2,4}[-./]\d{2}[-./]\d{2,4})?\s*(\d{1,2}:\d{2})(?:(?!(?:Початок|Начало)\s*:)[\s\S]){0,120}?(?:Закінчення|Конец|Кінець)\s*:\s*(\d{2,4}[-./]\d{2}[-./]\d{2,4})?\s*(\d{1,2}:\d{2})""",
                RegexOption.IGNORE_CASE
            )
            for (m in pairRegex.findAll(trimmed)) {
                val d1 = m.groupValues[1].trim()
                val t1 = m.groupValues[2].trim()
                val d2 = m.groupValues[3].trim().ifEmpty { d1 }
                val t2 = m.groupValues[4].trim()
                val startTime = parseStrictLocalTime(t1) ?: continue
                val endTime = parseStrictLocalTime(t2) ?: continue
                val startDate = if (d1.isNotEmpty()) parseStrictLocalDate(d1) ?: continue else refDate
                val endDateExplicit = if (d2.isNotEmpty()) parseStrictLocalDate(d2) ?: continue else startDate
                val startZdt = ZonedDateTime.of(startDate, startTime, zone)
                var endZdt = ZonedDateTime.of(endDateExplicit, endTime, zone)
                if (!endZdt.isAfter(startZdt)) {
                    endZdt = ZonedDateTime.of(endDateExplicit.plusDays(1), endTime, zone)
                }
                val startMs = startZdt.toInstant().toEpochMilli()
                val endMs = endZdt.toInstant().toEpochMilli()
                val prefixSlice = trimmed.substring(maxOf(0, m.range.first - 80), m.range.first).lowercase(Locale.ROOT)
                val kind = if (prefixSlice.contains("обмежен")) "LIMIT" else "GPV"
                collected.add(BlackoutInterval(startMs, endMs, kind))
            }
        }

        // Path C: Generic time ranges (`09:30-13:00`, `09.30-13.00`, `с 16:30 до 20:00`, `з 09:30 по 13:00`)
        // Requires explicit outage context to avoid turning office/bus hours into blackouts.
        if (collected.isEmpty() && hasOutageContext(trimmed)) {
            val rangeRegex = Regex("""(?:^|[\s,;(\[:])(?:[сз]\s+)?(\d{1,2}[:.]\d{2})\s*(?:[-–—]|до|по)\s*(\d{1,2}[:.]\d{2})(?=$|[\s,;.)\]])""")
            var sectionDate: LocalDate = refDate
            for (rawLine in trimmed.replace("\r\n", "\n").split('\n')) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                val lineDates = EXPLICIT_DATE_REGEX.findAll(line).toList()
                val lineTomorrow = TOMORROW_WORD_REGEX.findAll(line).toList()
                val lineToday = TODAY_WORD_REGEX.findAll(line).toList()

                // Update section date if line acts as header or sets context
                var headerDate = sectionDate
                val firstRangePos = rangeRegex.find(line)?.range?.first ?: Int.MAX_VALUE
                val headerSlice = if (firstRangePos == Int.MAX_VALUE) line else line.substring(0, firstRangePos)
                val headerExplicit = EXPLICIT_DATE_REGEX.findAll(headerSlice).lastOrNull()?.let { parseStrictLocalDate(it.groupValues[1]) }
                val headerTomPos = TOMORROW_WORD_REGEX.findAll(headerSlice).lastOrNull()?.range?.first ?: -1
                val headerTodPos = TODAY_WORD_REGEX.findAll(headerSlice).lastOrNull()?.range?.first ?: -1

                if (headerExplicit != null) {
                    headerDate = headerExplicit
                    sectionDate = headerExplicit
                } else if (headerTomPos > headerTodPos && headerTomPos >= 0) {
                    headerDate = refDate.plusDays(1)
                    sectionDate = headerDate
                } else if (headerTodPos > headerTomPos && headerTodPos >= 0) {
                    headerDate = refDate
                    sectionDate = headerDate
                }

                for (m in rangeRegex.findAll(line)) {
                    val pos = m.range.first
                    val latestExplicit = lineDates.lastOrNull { it.range.first <= pos }?.let {
                        parseStrictLocalDate(it.groupValues[1]) to it.range.first
                    }
                    val latestTomPos = lineTomorrow.lastOrNull { it.range.first <= pos }?.range?.first ?: -1
                    val latestTodPos = lineToday.lastOrNull { it.range.first <= pos }?.range?.first ?: -1

                    val baseDate = when {
                        latestExplicit?.first != null && latestExplicit.second > maxOf(latestTomPos, latestTodPos) -> latestExplicit.first!!
                        latestTomPos > latestTodPos && latestTomPos >= 0 -> refDate.plusDays(1)
                        latestTodPos > latestTomPos && latestTodPos >= 0 -> refDate
                        else -> headerDate
                    }
                    val t1 = m.groupValues[1].replace('.', ':')
                    val t2 = m.groupValues[2].replace('.', ':')
                    val pair = parseHhMmPair(t1, t2, "", refNowMs, baseDate) ?: continue
                    val lineKind = if (line.lowercase(Locale.ROOT).contains("обмежен")) "LIMIT" else "GPV"
                    collected.add(BlackoutInterval(pair.first, pair.second, lineKind))
                }
            }
        }

        if (collected.isEmpty()) return emptyList()

        val minKeepMs = refNowMs - 2L * 60L * 60L * 1000L
        val maxKeepMs = refNowMs + 48L * 60L * 60L * 1000L
        val sorted = collected
            .filter { it.endMs >= minKeepMs && it.startMs <= maxKeepMs && it.endMs > it.startMs }
            .sortedWith(compareBy<BlackoutInterval> { it.startMs }.thenBy { it.endMs })

        // Deduplicate exact or contained intervals cleanly
        val merged = mutableListOf<BlackoutInterval>()
        for (iv in sorted) {
            val last = merged.lastOrNull()
            if (last != null && iv.startMs <= last.endMs && iv.kind == last.kind) {
                merged[merged.lastIndex] = last.copy(endMs = maxOf(last.endMs, iv.endMs))
            } else {
                merged.add(iv)
            }
        }
        return merged
    }

    private fun parseDateAndTimeToMs(dateRaw: String, timeRaw: String, refNowMs: Long): Long? {
        val lt = parseStrictLocalTime(timeRaw) ?: return null
        val zone = ZoneId.systemDefault()
        val refDate = Instant.ofEpochMilli(refNowMs).atZone(zone).toLocalDate()
        val targetDate = if (dateRaw.trim().isNotEmpty()) {
            parseStrictLocalDate(dateRaw) ?: return null
        } else {
            refDate
        }
        return ZonedDateTime.of(targetDate, lt, zone).toInstant().toEpochMilli()
    }

    private fun parseHhMmPair(
        startStr: String,
        endStr: String,
        dateStr: String,
        refNowMs: Long,
        baseLocalDate: LocalDate? = null
    ): Pair<Long, Long>? {
        val st = parseStrictLocalTime(startStr) ?: return null
        val et = parseStrictLocalTime(endStr) ?: return null
        val zone = ZoneId.systemDefault()
        val refDate = baseLocalDate ?: Instant.ofEpochMilli(refNowMs).atZone(zone).toLocalDate()
        val targetDate = if (dateStr.trim().isNotEmpty()) {
            parseStrictLocalDate(dateStr) ?: return null
        } else {
            refDate
        }
        val startZdt = ZonedDateTime.of(targetDate, st, zone)
        var endZdt = ZonedDateTime.of(targetDate, et, zone)
        if (!endZdt.isAfter(startZdt)) {
            endZdt = ZonedDateTime.of(targetDate.plusDays(1), et, zone)
        }
        return startZdt.toInstant().toEpochMilli() to endZdt.toInstant().toEpochMilli()
    }

    fun sanitizeOutageRawText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val filteredLines = raw
            .replace("\r\n", "\n")
            .split('\n')
            .map { line ->
                line.replace(Regex("""(?:^|[\s|•👉🔹⚡🤖]+) *(?:о|ви)беріть пункт меню[.!:\s]*""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""(?:^|[\s|•👉🔹⚡🤖]+) *головне меню[.!:\s]*""", RegexOption.IGNORE_CASE), " ")
                    .trim()
            }
            .filter { line ->
                val clean = line.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), "")
                clean.isNotEmpty() &&
                    clean != "оберітьпунктменю" &&
                    clean != "виберітьпунктменю" &&
                    clean != "головнеменю" &&
                    clean != "меню"
            }
        return filteredLines.joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    fun hasSavedSchedule(ctx: Context): Boolean {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sanitizeOutageRawText(sp.getString(KEY_RAW_TEXT, null) ?: sp.getString(KEY_RAW_PREVIEW, null))
        return raw.isNotBlank() || sp.getLong(KEY_UPDATED_AT_MS, 0L) > 0L
    }

    @Synchronized
    fun ingestRawText(
        ctx: Context,
        rawText: String,
        source: String = "manual",
        nowMs: Long = System.currentTimeMillis(),
        preserveExistingOnEmpty: Boolean = false
    ): JSONObject {
        val trimmed = sanitizeOutageRawText(rawText)
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (trimmed.isEmpty()) {
            return getStatusJson(ctx, nowMs)
                .put("parsedCount", 0)
                .put("warningsArmed", 0)
                .put("preservedExisting", hasSavedSchedule(ctx))
                .put("ignoredMenuStub", true)
        }
        val parsed = parseScheduleIntervals(trimmed, nowMs)
        if (preserveExistingOnEmpty && parsed.isEmpty() && hasSavedSchedule(ctx)) {
            return getStatusJson(ctx, nowMs)
                .put("parsedCount", 0)
                .put("warningsArmed", 0)
                .put("preservedExisting", true)
        }
        val isAutoNotif = source.startsWith("notif", ignoreCase = true)
        val prevSource = sp.getString(KEY_SOURCE, "") ?: ""
        val prevWasNotif = prevSource.startsWith("notif", ignoreCase = true)
        val prevRaw = sanitizeOutageRawText(sp.getString(KEY_RAW_TEXT, null) ?: sp.getString(KEY_RAW_PREVIEW, ""))
        val prevSavedAt = sp.getLong(KEY_RAW_SAVED_AT_MS, sp.getLong(KEY_UPDATED_AT_MS, 0L))
        val prevIsFresh = prevSavedAt > 0L && (nowMs - prevSavedAt) in 0L..86_400_000L

        // When an auto-notification updates a previous auto-notification and carries concrete intervals,
        // replace instead of merging cancelled intervals; preserve longer non-notif manual header only once.
        val shouldAppendToManual = isAutoNotif && !prevWasNotif && prevIsFresh && prevRaw.length > trimmed.length
        val finalRawText = if (shouldAppendToManual) {
            if (prevRaw.contains(trimmed)) prevRaw
            else {
                val baseWithoutOldAuto = prevRaw.substringBefore("\n\n[Авто-перехват]:").trim()
                "$baseWithoutOldAuto\n\n[Авто-перехват]: $trimmed".take(6000)
            }
        } else {
            trimmed.take(6000)
        }
        val finalSavedAt = if (shouldAppendToManual && prevSavedAt > 0L) {
            prevSavedAt
        } else {
            nowMs
        }

        val arr = JSONArray()
        parsed.forEach { arr.put(it.toJson()) }
        sp.edit()
            .putString(KEY_INTERVALS_JSON, arr.toString())
            .putLong(KEY_UPDATED_AT_MS, nowMs)
            .putString(KEY_SOURCE, source.take(40))
            .putString(KEY_RAW_PREVIEW, finalRawText.take(400))
            .putString(KEY_RAW_TEXT, finalRawText)
            .putLong(KEY_RAW_SAVED_AT_MS, finalSavedAt)
            .commit()

        val warningsArmed = runCatching {
            CoachScheduler.scheduleBlackoutWarnings(ctx, nowMs)
        }.getOrDefault(0)

        return getStatusJson(ctx, nowMs)
            .put("parsedCount", parsed.size)
            .put("warningsArmed", warningsArmed)
            .put("noOutagesParsed", parsed.isEmpty() && trimmed.isNotEmpty())
    }

    @Synchronized
    fun clearSchedule(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_INTERVALS_JSON)
            .remove(KEY_UPDATED_AT_MS)
            .remove(KEY_SOURCE)
            .remove(KEY_RAW_PREVIEW)
            .remove(KEY_RAW_TEXT)
            .remove(KEY_RAW_SAVED_AT_MS)
            .remove(KEY_AI_WINDOW_LAST_KEY)
            .remove(KEY_AI_WINDOW_LAST_HASH)
            .commit()
        runCatching { CoachScheduler.cancelBlackoutWarnings(ctx) }
    }

    @Synchronized
    fun markPowerRestoredEarly(ctx: Context, nowMs: Long = System.currentTimeMillis()): JSONObject {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rawArr = runCatching { JSONArray(sp.getString(KEY_INTERVALS_JSON, "[]") ?: "[]") }.getOrDefault(JSONArray())
        val keptArr = JSONArray()
        val keptLabels = mutableListOf<String>()
        val zone = ZoneId.systemDefault()
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val restoredAtStr = String.format("%02d:%02d", nowZdt.hour, nowZdt.minute)

        for (i in 0 until rawArr.length()) {
            val o = rawArr.optJSONObject(i) ?: continue
            val sMs = o.optLong("startMs", 0L)
            val eMs = o.optLong("endMs", 0L)
            // Keep only strictly upcoming intervals; drop active outage containing nowMs
            if (sMs > nowMs && eMs > sMs) {
                keptArr.put(o)
                val sz = Instant.ofEpochMilli(sMs).atZone(zone)
                val ez = Instant.ofEpochMilli(eMs).atZone(zone)
                keptLabels.add(
                    String.format(
                        "%02d.%02d %02d:%02d-%02d:%02d",
                        sz.dayOfMonth, sz.monthValue, sz.hour, sz.minute, ez.hour, ez.minute
                    )
                )
            }
        }
        val reconciledRaw = if (keptLabels.isNotEmpty()) {
            "⚡ Свет дали досрочно в $restoredAtStr · Остались плановые: ${keptLabels.joinToString(", ")}"
        } else {
            "⚡ Свет дали досрочно в $restoredAtStr (активных отключений больше нет)."
        }

        sp.edit()
            .putString(KEY_INTERVALS_JSON, keptArr.toString())
            .putLong(KEY_UPDATED_AT_MS, nowMs)
            .putLong(KEY_RAW_SAVED_AT_MS, nowMs)
            .putString(KEY_SOURCE, "chat_restored")
            .putString(KEY_RAW_TEXT, reconciledRaw.take(6000))
            .putString(KEY_RAW_PREVIEW, reconciledRaw.take(400))
            .remove(KEY_AI_WINDOW_LAST_KEY)
            .remove(KEY_AI_WINDOW_LAST_HASH)
            .commit()
        runCatching {
            CoachScheduler.cancelBlackoutWarnings(ctx)
            CoachScheduler.scheduleBlackoutWarnings(ctx, nowMs)
        }
        return getStatusJson(ctx, nowMs)
    }

    @Synchronized
    fun recordMacroTrigger(ctx: Context, label: String, nowMs: Long = System.currentTimeMillis()) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_MACRO_NOTE, label.take(120))
            .putLong(KEY_LAST_MACRO_AT, nowMs)
            .commit()
    }

    /**
     * Enforces at most 2 half-day AI context sync windows per day:
     * - "AM" (05:00..14:59): Morning / first half of the day
     * - "PM" (20:30..23:59, plus 00:00..00:45 assigned to yesterday's late slot for delayed Oblenergo updates)
     * Intermediate hours map cleanly into the active half-day window ("AM" <15:00, "PM" >=15:00).
     */
    fun currentHalfDayWindowKey(nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        if (h == 0 && m <= 45) {
            cal.add(Calendar.DAY_OF_MONTH, -1)
            val prevDay = String.format(
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
            return "${prevDay}_PM"
        }
        val today = String.format(
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        return if (h < 15) "${today}_AM" else "${today}_PM"
    }

    fun getStatusJson(ctx: Context, nowMs: Long = System.currentTimeMillis()): JSONObject {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rawArr = runCatching { JSONArray(sp.getString(KEY_INTERVALS_JSON, "[]") ?: "[]") }.getOrDefault(JSONArray())
        val updatedAtMs = sp.getLong(KEY_UPDATED_AT_MS, 0L)
        val rawSavedAtMs = sp.getLong(KEY_RAW_SAVED_AT_MS, updatedAtMs)
        val source = sp.getString(KEY_SOURCE, "") ?: ""

        val intervals = mutableListOf<BlackoutInterval>()
        for (i in 0 until rawArr.length()) {
            val o = rawArr.optJSONObject(i) ?: continue
            val sMs = o.optLong("startMs", 0L)
            val eMs = o.optLong("endMs", 0L)
            if (sMs > 0L && eMs > sMs && eMs >= nowMs) {
                intervals.add(BlackoutInterval(sMs, eMs, o.optString("kind", "GPV")))
            }
        }
        intervals.sortBy { it.startMs }

        val activeNow = intervals.firstOrNull { nowMs in it.startMs until it.endMs }
        val nextUp = intervals.firstOrNull { it.startMs > nowMs }

        val fmtTime = { ms: Long ->
            val c = Calendar.getInstance().apply { timeInMillis = ms }
            String.format("%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        }
        val fmtDayTime = { ms: Long ->
            val c = Calendar.getInstance().apply { timeInMillis = ms }
            val nowC = Calendar.getInstance().apply { timeInMillis = nowMs }
            val sameDay = c.get(Calendar.YEAR) == nowC.get(Calendar.YEAR) &&
                c.get(Calendar.DAY_OF_YEAR) == nowC.get(Calendar.DAY_OF_YEAR)
            if (sameDay) fmtTime(ms)
            else String.format("%02d.%02d %02d:%02d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        }

        val freshnessRefMs = maxOf(updatedAtMs, rawSavedAtMs)
        val isFreshSchedule = freshnessRefMs > 0L && (nowMs - freshnessRefMs) <= SCHEDULE_STALE_TTL_MS

        val statusCode: String
        val badgeText: String
        var minutesUntilChange = -1L

        if (activeNow != null) {
            statusCode = "BLACKOUT_NOW"
            minutesUntilChange = ((activeNow.endMs - nowMs) / 60_000L).coerceAtLeast(0L)
            badgeText = "🕯 Без света до ${fmtTime(activeNow.endMs)}"
        } else if (nextUp != null) {
            statusCode = "UPCOMING"
            minutesUntilChange = ((nextUp.startMs - nowMs) / 60_000L).coerceAtLeast(0L)
            badgeText = "⚡ Свет до ${fmtDayTime(nextUp.startMs)}"
        } else if (updatedAtMs > 0L && isFreshSchedule) {
            statusCode = "CLEAR"
            badgeText = "⚡ По графику чисто"
        } else if (updatedAtMs > 0L) {
            statusCode = "STALE"
            badgeText = "⚡ График устарел"
        } else {
            statusCode = "NONE"
            badgeText = ""
        }

        val summaryLines = intervals.take(6).map { "${fmtDayTime(it.startMs)}–${fmtTime(it.endMs)}" }
        val aiSummary = when (statusCode) {
            "BLACKOUT_NOW" -> "Сейчас ОТКЛЮЧЕНИЕ света (до ${fmtTime(activeNow!!.endMs)}). График: ${summaryLines.joinToString(", ")}"
            "UPCOMING" -> "Свет ЕСТЬ до ${fmtDayTime(nextUp!!.startMs)} (через ${minutesUntilChange} мин откл.). График: ${summaryLines.joinToString(", ")}"
            "CLEAR" -> "По загруженному графику отключений на сегодня/завтра нет."
            "STALE" -> "Загруженный график света устарел (> 36 ч) — актуальность отключений неизвестна."
            else -> ""
        }

        val windowKey = currentHalfDayWindowKey(nowMs)
        val intervalHash = summaryLines.joinToString("|")
        val lastSyncedKey = sp.getString(KEY_AI_WINDOW_LAST_KEY, "") ?: ""
        val lastSyncedHash = sp.getString(KEY_AI_WINDOW_LAST_HASH, "") ?: ""
        val windowPendingForAi = aiSummary.isNotEmpty() && (windowKey != lastSyncedKey || (intervalHash != lastSyncedHash && windowKey.endsWith("_PM")))

        val outArr = JSONArray()
        intervals.forEach {
            outArr.put(it.toJson().put("label", "${fmtDayTime(it.startMs)}–${fmtTime(it.endMs)}"))
        }

        val savedRawText = sanitizeOutageRawText(sp.getString(KEY_RAW_TEXT, null) ?: sp.getString(KEY_RAW_PREVIEW, ""))

        return JSONObject()
            .put("ok", true)
            .put("status", statusCode)
            .put("badgeText", badgeText)
            .put("scheduleStale", statusCode == "STALE")
            .put("minutesUntilChange", minutesUntilChange)
            .put("activeEndTime", activeNow?.let { fmtTime(it.endMs) } ?: "")
            .put("nextStartTime", nextUp?.let { fmtDayTime(it.startMs) } ?: "")
            .put("aiSummary", aiSummary)
            .put("windowKey", windowKey)
            .put("aiWindowSynced", !windowPendingForAi)
            .put("updatedAtMs", updatedAtMs)
            .put("source", source)
            .put("rawText", savedRawText)
            .put("rawSavedAtMs", rawSavedAtMs)
            .put("intervals", outArr)
            .put("autoNotifCatchEnabled", isAutoNotifCatchEnabled(ctx))
            .put("lastMacroNote", sp.getString(KEY_LAST_MACRO_NOTE, "") ?: "")
            .put("lastMacroAt", sp.getLong(KEY_LAST_MACRO_AT, 0L))
    }

    @Synchronized
    fun markAiWindowSynced(ctx: Context, nowMs: Long = System.currentTimeMillis()) {
        val status = getStatusJson(ctx, nowMs)
        val windowKey = status.optString("windowKey", currentHalfDayWindowKey(nowMs))
        val arr = status.optJSONArray("intervals") ?: JSONArray()
        val labels = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val l = arr.optJSONObject(i)?.optString("label", "") ?: ""
            if (l.isNotEmpty()) labels.add(l)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_AI_WINDOW_LAST_KEY, windowKey)
            .putString(KEY_AI_WINDOW_LAST_HASH, labels.joinToString("|"))
            .commit()
    }

    fun isPackageInstalled(ctx: Context, packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun isNotificationListenerEnabled(ctx: Context): Boolean {
        val flat = runCatching {
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
        }.getOrNull() ?: return false
        return flat.contains("${ctx.packageName}/${TankNotificationListener::class.java.name}") ||
            flat.contains(ctx.packageName)
    }

    fun isAccessibilityEnabledForApp(ctx: Context): Boolean {
        if (TankAccessibilityService.isConnected()) return true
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

    fun canUseFullScreenIntentCompat(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() == true
        } else {
            true
        }
    }

    fun inspectAutomationCapabilities(ctx: Context): JSONObject {
        val shizukuInstalled = isPackageInstalled(ctx, PKG_SHIZUKU)
        val termuxInstalled = isPackageInstalled(ctx, PKG_TERMUX)
        val macrodroidInstalled = isPackageInstalled(ctx, PKG_MACRODROID)

        val shizukuPerm = ContextCompat.checkSelfPermission(ctx, PERM_SHIZUKU) == PackageManager.PERMISSION_GRANTED
        val termuxPerm = ContextCompat.checkSelfPermission(ctx, PERM_TERMUX_RUN) == PackageManager.PERMISSION_GRANTED
        val notifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }
        val exactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.canScheduleExactAlarms() == true
        } else {
            true
        }
        val batteryUnrestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        } else {
            true
        }
        val fullScreenIntentGranted = canUseFullScreenIntentCompat(ctx)

        return JSONObject()
            .put("shizukuInstalled", shizukuInstalled)
            .put("shizukuPermGranted", shizukuPerm)
            .put("termuxInstalled", termuxInstalled)
            .put("termuxPermGranted", termuxPerm)
            .put("macrodroidInstalled", macrodroidInstalled)
            .put("notifListenerGranted", isNotificationListenerEnabled(ctx))
            .put("accessibilityEnabled", isAccessibilityEnabledForApp(ctx))
            .put("accessibilityConnectedLive", TankAccessibilityService.isConnected())
            .put("postNotificationsGranted", notifPerm)
            .put("exactAlarmsGranted", exactAlarm)
            .put("fullScreenIntentGranted", fullScreenIntentGranted)
            .put("batteryUnrestricted", batteryUnrestricted)
            .put("automationToken", getOrCreateAutomationToken(ctx))
            .put("ingestAction", ACTION_INGEST_EVENT)
            .put("packageName", ctx.packageName)
    }
}
