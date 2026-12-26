package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/**
 * Instant, deterministic voice-action detector and queue for live Vika calls.
 * Detects supplements, water, morning habits, food, and workouts spoken by the user,
 * immediately updates CoachScheduler's daily comment so subsequent call turns and pushes
 * know about them, and queues entries for safe import into encrypted AppState on resume.
 */
object VoiceCallActionLogger {
    private const val PREFS = "voice_call_actions_state"
    private const val LEGACY_PREFS = "TankVoiceCallActions"
    private const val KEY_QUEUE = "pending_actions_json"
    private const val MAX_QUEUE_ITEMS = 40

    data class VoiceLogResult(
        val labels: List<String>,
        val tags: List<String>,
        val waterMl: Int,
        val badgeText: String,
        val promptHint: String
    ) {
        val hasActions: Boolean get() = labels.isNotEmpty() || waterMl > 0
    }

    private val NEGATION_REGEX = Regex(
        """(?i)(?<![а-яёa-z])(?:не|потом|завтра|ещ[её]\s+не|забыл|надо|собираюсь|хочу)(?![а-яёa-z])\s+[\p{L}\d\s]{0,18}$"""
    )

    private data class TagRule(
        val tag: String,
        val label: String,
        val patterns: List<Regex>
    )

    private val TAG_RULES = listOf(
        TagRule(
            tag = "collagen",
            label = "коллаген",
            patterns = listOf(Regex("""(?i)коллаген|collagen"""))
        ),
        TagRule(
            tag = "vit_c",
            label = "витамин C",
            patterns = listOf(Regex("""(?i)витамин\s*[cс](?![а-яёa-z])|вит\.?\s*[cс](?![а-яёa-z])|аскорбин"""))
        ),
        TagRule(
            tag = "d3_k2",
            label = "D3/K2",
            patterns = listOf(Regex("""(?i)(?<![а-яёa-z])(?:d|д)\s*3(?![а-яёa-z\d])|(?<![а-яёa-z])(?:k|к)\s*2(?![а-яёa-z\d])"""))
        ),
        TagRule(
            tag = "omega3",
            label = "Омега-3",
            patterns = listOf(Regex("""(?i)омег|omega"""))
        ),
        TagRule(
            tag = "magnesium",
            label = "магний",
            patterns = listOf(Regex("""(?i)(?<![а-яёa-z])магни[йяюе]"""))
        ),
        TagRule(
            tag = "creatine",
            label = "креатин",
            patterns = listOf(Regex("""(?i)креатин|creatine"""))
        ),
        TagRule(
            tag = "mikulin",
            label = "Микулин",
            patterns = listOf(Regex("""(?i)микулин|120\s*удар"""))
        ),
        TagRule(
            tag = "jeff",
            label = "зарядка/Джефф",
            patterns = listOf(Regex("""(?i)джефф|зарядк|суглоб|сустав|сколиоз"""))
        ),
        TagRule(
            tag = "moriarty",
            label = "дыхание/Мориарти",
            patterns = listOf(Regex("""(?i)мориарти|дыхани|медитац"""))
        ),
        TagRule(
            tag = "shower",
            label = "душ/гигиена",
            patterns = listOf(Regex("""(?i)(?<![а-яёa-z])душ(?![а-яёa-z])|в\s+душ|помыл|побрил"""))
        ),
        TagRule(
            tag = "food",
            label = "еда/завтрак",
            patterns = listOf(Regex("""(?i)завтрак|поел|съел|вар[юи]\s+яйц|яйц|каш[ауи]|какао|булочк|банан|обед|ужин|перекус"""))
        ),
        TagRule(
            tag = "workout",
            label = "тренировка",
            patterns = listOf(Regex("""(?i)потренил|тренировк|подтянул|отжал|присел|гантел|турник|брусь|эспандер|гиробол|корникс"""))
        )
    )

    private val WATER_ACTION_REGEX = Regex(
        """(?i)(?:выпил|залил|хлебнул|бахнул|в[ъь]ебал)\s+[\p{L}\d\s]{0,14}(?:вод|стакан|мл)"""
    )
    private val WATER_ML_REGEX = Regex("""(?i)(\d{2,4})\s*мл""")

    internal fun parseUtterance(rawText: String): VoiceLogResult {
        val text = rawText.trim()
        if (text.length < 3) {
            return VoiceLogResult(emptyList(), emptyList(), 0, "", "")
        }
        val lower = text.lowercase()
        val matchedTags = mutableListOf<String>()
        val matchedLabels = mutableListOf<String>()

        for (rule in TAG_RULES) {
            var matched = false
            for (pat in rule.patterns) {
                val m = pat.find(lower) ?: continue
                val prefix = lower.substring(0, m.range.first).takeLast(28)
                if (!NEGATION_REGEX.containsMatchIn(prefix)) {
                    matched = true
                    break
                }
            }
            if (matched) {
                matchedTags += rule.tag
                matchedLabels += rule.label
            }
        }

        var waterMl = 0
        val wm = WATER_ACTION_REGEX.find(lower)
        if (wm != null) {
            val prefix = lower.substring(0, wm.range.first).takeLast(24)
            if (!NEGATION_REGEX.containsMatchIn(prefix)) {
                val mlMatch = WATER_ML_REGEX.find(lower)
                waterMl = mlMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(50, 1500) ?: 250
                matchedLabels += "вода +${waterMl}мл"
            }
        }

        if (matchedLabels.isEmpty() && waterMl <= 0) {
            return VoiceLogResult(emptyList(), emptyList(), 0, "", "")
        }
        val joined = matchedLabels.distinct().joinToString(", ")
        return VoiceLogResult(
            labels = matchedLabels.distinct(),
            tags = matchedTags.distinct(),
            waterMl = waterMl,
            badgeText = "✅ Записано: $joined",
            promptHint = "УЖЕ АВТОМАТИЧЕСКИ ЗАПИСАНО ИЗ РЕЧИ САНИ: $joined. Обязательно коротко и по-свойски подтверди, что записала!"
        )
    }

    fun detectAndRecord(
        ctx: Context,
        utterance: String,
        nowMs: Long = System.currentTimeMillis()
    ): VoiceLogResult {
        val parsed = parseUtterance(utterance)
        if (!parsed.hasActions) return parsed

        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val todayIso = String.format(
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        val hhmm = String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))

        if (parsed.waterMl > 0) {
            runCatching {
                WaterSyncBus.enqueueFromSource(ctx, parsed.waterMl, "vika_call", slot = 0)
            }
        }

        val noteLine = "[$hhmm · звонок] ${parsed.labels.joinToString(", ")}: ${utterance.trim().take(160)}"

        // 1. Immediately merge into CoachScheduler daily comment so next call turn & pushes know right away
        runCatching {
            val cfg = CoachScheduler.loadConfig(ctx)
            val prevTags = if (cfg.dailyCommentDay == todayIso && cfg.dailyCommentTags.isNotBlank()) {
                cfg.dailyCommentTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            val mergedTags = (prevTags + parsed.tags).distinct().joinToString(",").take(250)
            val prevText = if (cfg.dailyCommentDay == todayIso) cfg.dailyCommentText.trim() else ""
            val mergedText = if (prevText.isBlank()) noteLine else "$prevText\n$noteLine"
            CoachScheduler.saveConfig(
                ctx,
                cfg.copy(
                    dailyCommentDay = todayIso,
                    dailyCommentTags = mergedTags,
                    dailyCommentText = mergedText.takeLast(1500)
                )
            )
        }

        // 2. Queue event for safe WebView import into encrypted AppState on resume/unlock
        enqueuePendingAction(
            ctx = ctx,
            day = todayIso,
            hhmm = hhmm,
            ts = nowMs,
            tags = parsed.tags,
            labels = parsed.labels,
            note = noteLine.take(240),
            waterMl = parsed.waterMl
        )
        return parsed
    }

    @Synchronized
    private fun enqueuePendingAction(
        ctx: Context,
        day: String,
        hhmm: String,
        ts: Long,
        tags: List<String>,
        labels: List<String>,
        note: String,
        waterMl: Int
    ) {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val arr = runCatching { JSONArray(sp.getString(KEY_QUEUE, "[]") ?: "[]") }.getOrElse { JSONArray() }
        val item = JSONObject()
            .put("id", "vc_${UUID.randomUUID().toString().take(12)}")
            .put("day", day)
            .put("hhmm", hhmm)
            .put("ts", ts)
            .put("tags", JSONArray(tags))
            .put("labels", JSONArray(labels))
            .put("note", note)
            .put("waterMl", waterMl)
        arr.put(item)
        val trimmed = JSONArray()
        val start = (arr.length() - MAX_QUEUE_ITEMS).coerceAtLeast(0)
        for (i in start until arr.length()) {
            trimmed.put(arr.optJSONObject(i))
        }
        sp.edit().putString(KEY_QUEUE, trimmed.toString()).commit()
    }

    @Synchronized
    fun peekPendingJson(ctx: Context): String {
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        return sp.getString(KEY_QUEUE, "[]") ?: "[]"
    }

    @Synchronized
    fun ackPendingIds(ctx: Context, ackIdsJson: String) {
        val ackArr = runCatching { JSONArray(ackIdsJson) }.getOrNull() ?: return
        if (ackArr.length() == 0) return
        val ackSet = mutableSetOf<String>()
        for (i in 0 until ackArr.length()) {
            val id = ackArr.optString(i, "")
            if (id.isNotBlank()) ackSet += id
        }
        if (ackSet.isEmpty()) return
        val sp = SystemPrefsMigrator.prefs(ctx, PREFS, LEGACY_PREFS)
        val cur = runCatching { JSONArray(sp.getString(KEY_QUEUE, "[]") ?: "[]") }.getOrElse { JSONArray() }
        val kept = JSONArray()
        for (i in 0 until cur.length()) {
            val obj = cur.optJSONObject(i) ?: continue
            if (obj.optString("id") !in ackSet) kept.put(obj)
        }
        sp.edit().putString(KEY_QUEUE, kept.toString()).commit()
    }
}
