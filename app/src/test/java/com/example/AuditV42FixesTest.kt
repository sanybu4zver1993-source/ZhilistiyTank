package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditV42FixesTest {

    @Test
    fun `PushConfig round-trip preserves privacy flags and defaults safely on legacy JSON`() {
        // Legacy JSON missing new privacy keys (upgrade-over-existing-APK migration safety)
        val legacyJson = JSONObject()
            .put("enabled", true)
            .put("aiEnabled", true)
            .put("lockscreenVisible", false)
            .put("scheduleMode", "full_day")
            .put("rewardDelaySec", 150)

        val migrated = CoachScheduler.PushConfig.fromJson(legacyJson)
        assertTrue(migrated.enabled)
        assertFalse(migrated.hideMediaPreviewInNotif)
        assertTrue(migrated.flagSecureEnabled)

        // New flags persist cleanly
        val updated = migrated.copy(
            hideMediaPreviewInNotif = true,
            flagSecureEnabled = false
        )
        val reloaded = CoachScheduler.PushConfig.fromJson(updated.toJson())
        assertTrue(reloaded.hideMediaPreviewInNotif)
        assertFalse(reloaded.flagSecureEnabled)
    }

    @Test
    fun `sanitizeExplicitForShade masks sensitive words while keeping neutral coaching text`() {
        val masked = CoachScheduler.sanitizeExplicitForShade("Хуйня, сиськи, 18+ но вода 500 мл и приседания 3x10")
        assertFalse(masked.contains("сиськи", ignoreCase = true))
        assertFalse(masked.contains("18+"))
        assertTrue(masked.contains("вода 500 мл"))
        assertTrue(masked.contains("приседания 3x10"))
        assertEquals("Сделай 3 подхода и выпей воды", CoachScheduler.sanitizeExplicitForShade("Сделай 3 подхода и выпей воды"))
    }

    @Test
    fun `WorkoutTimerService prefers monotonic elapsedRealtime over wall clock jump`() {
        val snap = WorkoutTimerSnapshot(
            active = true,
            isPaused = false,
            startedAtMs = 1_000_000L,
            segmentStartMs = 1_000_000L,
            pausedElapsedMs = 30_000L,
            exRunning = true,
            exStartedAtMs = 1_000_000L,
            exElapsedSec = 10,
            segmentStartElapsedMs = 500_000L,
            exStartedElapsedMs = 500_000L
        )
        // Wall clock jumps +1 hour backward/forward, monotonic advances exactly +45s
        val elapsedMs = WorkoutTimerService.computeElapsedMs(
            snap = snap,
            nowMs = 9_999_999L,
            nowElapsedMs = 545_000L
        )
        assertEquals(75_000L, elapsedMs)

        val exSec = WorkoutTimerService.computeExElapsedSec(
            snap = snap,
            nowMs = 9_999_999L,
            nowElapsedMs = 545_000L
        )
        assertEquals(55, exSec)
    }

    @Test
    fun `getCoachLiveSnapshot enforces allowlist and denylist without leaking secrets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
        assertTrue(aiJs.contains("window.getCoachLiveSnapshot ="))
        assertTrue(aiJs.contains("FORBIDDEN_KEY_PATTERN"))
        assertTrue(aiJs.contains("фон по городу (~11 км)"))
        assertTrue(aiJs.contains("stripForbiddenDeep(snapshot)"))
        assertTrue(aiJs.contains("body_weight_kg"))
        assertTrue(aiJs.contains("jeffJoints: exStatus(\"kav_daily_jeff_joints\")"))
        assertTrue(aiJs.contains("jeffScoliosis: exStatus(\"kav_daily_jeff_scoliosis\")"))
        assertTrue(aiJs.contains("jeffAbs: exStatus(\"kav_daily_jeff_abs\")"))
        assertTrue(aiJs.contains("<live_coach_snapshot>"))
        // Denylist keywords present in FORBIDDEN_KEY_PATTERN
        for (kw in listOf("api[_-]?key", "secret", "token", "pin", "decoy", "panic", "vault", "private[_-]?media")) {
            assertTrue("FORBIDDEN_KEY_PATTERN should cover $kw", aiJs.contains(kw))
        }
    }

    @Test
    fun `workout history merges untimed days, Jeff is split into 3 cards, and legacy Jeff preserved`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
        val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }

        // 3 separate Jeff cards + YouTube link support
        assertTrue(sabJs.contains("id: \"kav_daily_jeff_joints\""))
        assertTrue(sabJs.contains("id: \"kav_daily_jeff_scoliosis\""))
        assertTrue(sabJs.contains("id: \"kav_daily_jeff_abs\""))
        assertTrue(sabJs.contains("sabSaveYoutubeLink"))
        assertTrue(sabJs.contains("sabOpenYoutubeLink"))

        // Legacy Jeff archive kept intact
        assertTrue(appJs.contains("id: \"kav_daily_jeff\""))
        assertTrue(sabJs.contains("kav_daily_jeff: \"Джефф (архив: общий блок)\""))

        // Merged history includes untimed marked days ("без таймера")
        assertTrue(sabJs.contains("window.buildMergedWorkoutHistory"))
        assertTrue(sabJs.contains("без таймера"))
        assertTrue(sabJs.contains("buildWorkoutStatsHtml"))
        assertTrue(sabJs.contains("sabSetStatsPeriod"))

        // Unified Wednesday title
        assertTrue(sabJs.contains("Среда — Отдых + приседания 3-3-1-3"))
    }

    @Test
    fun `PVT debounce, RewardViewer stability, NativePvt clipping fix, and UI audit contracts hold`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
        val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
        val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
        val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }

        // PVT 300ms debounce & stale UI reset
        assertTrue(cnsJs.contains("pvtWaitStartedPerf"))
        assertTrue(cnsJs.contains("window.resetStalePvtUi"))
        assertTrue(appJs.contains("window.resetStalePvtUi()"))

        // Mega-pot dry weight guard
        assertTrue(foodJs.contains("Сухая!"))
        assertTrue(foodJs.contains("Добавить как варёную"))

        // Dashboard, privacy toggle, archive optgroups, dynamic SAB weight, bottom water toast
        assertTrue(html.contains("id=\"nextCoachTimesBadge\""))
        assertFalse(html.contains("id=\"airAlertSummaryBadge\""))
        assertTrue(html.contains("id=\"settingHideMediaPreviewNotif\""))
        assertTrue(html.contains("id=\"sabCardWeightVal\""))
        assertTrue(html.contains("optgroup label=\"Архив / Свой сервер\""))
        assertTrue(html.contains("id=\"suppLogDateHumanLabel\""))
        assertTrue(html.contains("placeholder=\"Код (4–24)\""))
        assertTrue(html.contains("Стиль: как у Тренера"))
        assertTrue(html.contains("id=\"visionStyleSelect\""))
        assertTrue(appJs.contains("hideMediaPreviewInNotif"))
        assertTrue(appJs.contains("showToast(`+\${ml} мл · \${quip}`, \"bottom\")"))
        assertTrue(appJs.contains("кэш от \${nowTimeStr}"))
        assertTrue(appJs.contains("window.__tankLastAppOpenMs = Date.now()"))

        // RewardViewerActivity respects EXTRA_FLAG_SECURE and waits for first frame
        val rvFile = File("src/main/java/com/example/RewardViewerActivity.kt").let {
            if (it.exists()) it else File("app/src/main/java/com/example/RewardViewerActivity.kt")
        }
        val rv = rvFile.readText()
        assertTrue(rv.contains("EXTRA_FLAG_SECURE"))
        assertTrue(rv.contains("MEDIA_INFO_VIDEO_RENDERING_START"))
        assertTrue(rv.contains("isFinishing && !isChangingConfigurations"))

        // NativePvtActivity buttons prevent clipping on narrow screens
        val pvtFile = File("src/main/java/com/example/NativePvtActivity.kt").let {
            if (it.exists()) it else File("app/src/main/java/com/example/NativePvtActivity.kt")
        }
        val pvt = pvtFile.readText()
        assertTrue(pvt.contains("maxLines = 1"))
        assertTrue(pvt.contains("softWrap = false"))
    }

    @Test
    fun `tankmon round-trip preserves untimed workout logsByDate and all 3 Jeff cards plus legacy Jeff`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prevOverride = MonolithBackupManager.testKdfIterationsOverride
        MonolithBackupManager.testKdfIterationsOverride = 10_000
        try {
            val payload = JSONObject().put(
                "sabProgram", JSONObject().put(
                    "logsByDate", JSONObject().put(
                        "2026-12-30", JSONObject()
                            .put("kav_daily_jeff_joints", JSONObject().put("status", "done").put("fact", "без таймера"))
                            .put("kav_daily_jeff_scoliosis", JSONObject().put("status", "done").put("fact", "без таймера"))
                            .put("kav_daily_jeff_abs", JSONObject().put("status", "partial").put("fact", "2x10"))
                            .put("kav_daily_jeff", JSONObject().put("status", "done").put("fact", "legacy archive"))
                            .put("kav_old_squat_3313", JSONObject().put("status", "done").put("fact", "3x10"))
                    )
                )
            )
            val pass = "TestPass#2026"
            val out = java.io.ByteArrayOutputStream()
            val expRes = MonolithBackupManager.exportMonolithArchive(
                context, pass, payload.toString().toByteArray(Charsets.UTF_8), out
            )
            assertTrue("Export failed: $expRes", expRes.optBoolean("ok", false))
            val archiveBytes = out.toByteArray()
            assertTrue(archiveBytes.size > 16)

            var restoredJson: JSONObject? = null
            val impRes = MonolithBackupManager.importMonolithArchive(
                context, pass, java.io.ByteArrayInputStream(archiveBytes)
            ) { bytes ->
                restoredJson = JSONObject(String(bytes, Charsets.UTF_8))
                JSONObject().put("ok", true)
            }
            assertTrue("Import failed: $impRes", impRes.optBoolean("ok", false))
            val logs = restoredJson!!.getJSONObject("sabProgram").getJSONObject("logsByDate").getJSONObject("2026-12-30")
            assertEquals("done", logs.getJSONObject("kav_daily_jeff_joints").getString("status"))
            assertEquals("без таймера", logs.getJSONObject("kav_daily_jeff_joints").getString("fact"))
            assertEquals("done", logs.getJSONObject("kav_daily_jeff_scoliosis").getString("status"))
            assertEquals("partial", logs.getJSONObject("kav_daily_jeff_abs").getString("status"))
            assertEquals("done", logs.getJSONObject("kav_daily_jeff").getString("status"))
            assertEquals("done", logs.getJSONObject("kav_old_squat_3313").getString("status"))
        } finally {
            MonolithBackupManager.testKdfIterationsOverride = prevOverride
        }
    }

    @Test
    fun `VikaCallManager migrateConflictingSlots shifts slots away from CoachScheduler checkpoints`() {
        val pushMins = CoachScheduler.DAILY_CHECKPOINTS.map { it.hour * 60 + it.minute }
        val input = listOf(
            VikaCallManager.CallSlot(9, 15, "morning", true),   // 5 min from 09:20
            VikaCallManager.CallSlot(15, 0, "midday", true),    // exact collision with 15:00
            VikaCallManager.CallSlot(21, 0, "evening", true)    // exact collision with 21:00
        )
        val (migrated, changed) = VikaCallManager.migrateConflictingSlots(input, pushMins, minGapMin = 10)
        assertTrue(changed)
        assertEquals(3, migrated.size)
        val migratedMins = migrated.map { it.hour * 60 + it.minute }
        assertEquals("Migrated call slots must stay unique", 3, migratedMins.toSet().size)
        for (m in migratedMins) {
            for (pm in pushMins) {
                val diff = kotlin.math.abs(m - pm)
                val wrapDiff = kotlin.math.min(diff, 1440 - diff)
                assertTrue("Slot $m is still too close ($wrapDiff min) to push $pm", wrapDiff >= 10)
            }
        }
        // Idempotent second pass
        val (_, changedAgain) = VikaCallManager.migrateConflictingSlots(migrated, pushMins, minGapMin = 10)
        assertFalse(changedAgain)
    }

    @Test
    fun `remaining audit contracts hold for AI hub, DNS, weight, squat dedup, cache honesty, air quality, and creatine presets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
        val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
        val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
        val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
        val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
        val css = context.assets.open("style.css").bufferedReader().use { it.readText() }

        // 1. Unified compact AI hub + preserved DOM order
        assertTrue(html.contains("id=\"aiUnifiedHubPanel\""))
        assertTrue(html.contains("id=\"aiUnifiedKeysListBox\""))
        assertTrue(html.contains("id=\"btnUnifiedAddAiKey\""))
        assertTrue(html.contains("id=\"settingsLegacyProviderDetails\""))
        assertTrue(aiJs.contains("window.renderUnifiedAiHubUI ="))
        val cIdx = html.indexOf("id=\"aiUnifiedCascadeCard\"")
        val gIdx = html.indexOf("id=\"settingsAccGemini\"")
        val rIdx = html.indexOf("id=\"settingsAccReserve\"")
        val pIdx = html.indexOf("id=\"settingsAccPool\"")
        assertTrue(cIdx in 0 until gIdx && gIdx < rIdx && rIdx < pIdx)

        // 2. DNS filter & SOCKS5 remote DNS
        val netFile = File("src/main/java/com/example/ResilientNetwork.kt").let {
            if (it.exists()) it else File("app/src/main/java/com/example/ResilientNetwork.kt")
        }
        val netSrc = netFile.readText()
        assertTrue(netSrc.contains("publicOnly = all.filterNot { isPrivateOrRestrictedAddress(it) || isSinkholeOrInvalid(it) }"))
        assertTrue(netSrc.contains("0x03"))

        // 3. Single-source weight (no hardcoded ~98 кг contradiction)
        val vikaFile = File("src/main/java/com/example/VikaCallManager.kt").let {
            if (it.exists()) it else File("app/src/main/java/com/example/VikaCallManager.kt")
        }
        val vikaSrc = vikaFile.readText()
        val coachFile = File("src/main/java/com/example/CoachScheduler.kt").let {
            if (it.exists()) it else File("app/src/main/java/com/example/CoachScheduler.kt")
        }
        val coachSrc = coachFile.readText()
        assertFalse(appJs.contains("~98 кг"))
        assertFalse(vikaSrc.contains("~98 кг"))
        assertTrue(aiJs.contains("pvtDrifted"))

        // 4. Squat duplicate collapsed in expanded day card, preserved in history/stats
        assertTrue(sabJs.contains("if (ex.id === \"kav_old_squat_3313\")"))
        assertTrue(sabJs.contains("отмечай ниже (1 тап)"))

        // 5. Cache honesty in all 4 AI channels (chat, briefing, push, call)
        assertTrue(aiJs.contains("ЧЕСТНОСТЬ О КЭШЕ: если dataFreshness содержит «кэш от»"))
        assertTrue(aiJs.contains("честно скажи «по кэшу на ЧЧ:ММ»"))
        assertTrue(coachSrc.contains("«по кэшу на ЧЧ:ММ»"))
        assertTrue(vikaSrc.contains("«по кэшу на ЧЧ:ММ»"))

        // 6. No "можно проветривать" advice in Open-Meteo air quality
        assertFalse(appJs.contains("можно проветривать", ignoreCase = true))
        assertFalse(aiJs.contains("можно проветривать", ignoreCase = true))

        // 7. No "Grog" typo anywhere in assets
        assertFalse(html.contains("Grog"))
        assertFalse(aiJs.contains("Grog"))

        // 8. Creatine presets, "Постоянно (без курса)", customExPresetSelect padding
        assertTrue(cnsJs.contains("placeholder=\"Постоянно (без курса)\""))
        assertTrue(cnsJs.contains("stark_creatine"))
        assertTrue(cnsJs.contains("ostrovit_mango"))
        assertTrue(cnsJs.contains("2600 мг моногидрата / 2288 мг чистого в 3 г"))
        assertTrue(css.contains("#customExPresetSelect"))
    }
}
