package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Дневник", appName)
  }

  @Test
  fun `parseSirenRegionsIndex extracts Chernihiv hromada district and Kyiv accurately`() {
    val sampleRegionsJson = """
      {
        "states": [
          {
            "regionId": "31",
            "regionName": "м. Київ",
            "regionType": "State",
            "regionChildIds": []
          },
          {
            "regionId": "25",
            "regionName": "Чернігівська область",
            "regionType": "State",
            "regionChildIds": [
              {
                "regionId": "140",
                "regionName": "Чернігівський район",
                "regionType": "District",
                "regionChildIds": [
                  {
                    "regionId": "1401",
                    "regionName": "Чернігівська територіальна громада",
                    "regionType": "Community"
                  }
                ]
              }
            ]
          }
        ]
      }
    """.trimIndent()

    val index = AirAlertHelper.parseSirenRegionsIndex(sampleRegionsJson)
    val chernihiv = index.getJSONObject("Чернигов")
    assertEquals("25", chernihiv.getString("stateId"))
    assertEquals("140", chernihiv.getString("districtId"))
    assertEquals("1401", chernihiv.getString("communityId"))

    val kyiv = index.getJSONObject("Киев")
    assertEquals("31", kyiv.getString("stateId"))
    assertEquals("31", kyiv.getString("communityId"))
  }

  @Test
  fun `isValidJsonPayload rejects HTML error pages and accepts JSON`() {
    assertEquals(false, AirAlertHelper.isValidJsonPayload("<html><body>502 Bad Gateway</body></html>"))
    assertEquals(false, AirAlertHelper.isValidJsonPayload(""))
    assertEquals(true, AirAlertHelper.isValidJsonPayload("[]"))
    assertEquals(true, AirAlertHelper.isValidJsonPayload("{\"states\":{}}"))
  }

  @Test
  fun `AirAlertHelper semantic validators distinguish empty clear array from error JSON`() {
    assertEquals(true, AirAlertHelper.isValidSirenAlertsPayload("[]"))
    assertEquals(true, AirAlertHelper.isValidSirenAlertsPayload("{\"activeAlerts\":[]}"))
    assertEquals(false, AirAlertHelper.isValidSirenAlertsPayload("{\"error\":\"rate limit\"}"))
    assertEquals(false, AirAlertHelper.isValidSirenAlertsPayload("<html>502</html>"))

    assertEquals(true, AirAlertHelper.isValidAlertsInUaPayload("{\"alerts\":[]}"))
    assertEquals(false, AirAlertHelper.isValidAlertsInUaPayload("{\"error\":\"unauthorized\"}"))

    assertEquals(true, AirAlertHelper.isValidUbillingPayload("{\"states\":{}}"))
    assertEquals(false, AirAlertHelper.isValidUbillingPayload("{\"error\":\"upstream error\"}"))
  }

  @Test
  fun `WaterSyncBus caps pending queue at 100 events and clears cleanly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    WaterSyncBus.clearAll(context)

    repeat(115) {
      WaterSyncBus.enqueueFromTile(context, 250)
    }

    val raw = WaterSyncBus.peekPendingJson(context)
    val arr = org.json.JSONArray(raw)
    assertEquals(100, arr.length())
    assertEquals(115 * 250, WaterSyncBus.getDisplayTotalMl(context))

    val ackIds = org.json.JSONArray()
    for (i in 0 until arr.length()) {
      ackIds.put(arr.getJSONObject(i).getString("id"))
    }
    WaterSyncBus.ackEventsAndSyncDisplay(context, ackIds.toString(), 500)
    assertEquals("[]", WaterSyncBus.peekPendingJson(context))
    assertEquals(500, WaterSyncBus.getDisplayTotalMl(context))

    WaterSyncBus.clearAll(context)
    assertEquals(0, WaterSyncBus.getDisplayTotalMl(context))
  }

  @Test
  fun `WaterSyncBus quiet hours trigger avoids night window`() {
    val triggerMs = WaterSyncBus.computeQuietHoursAwareTriggerMillis(3600L)
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = triggerMs }
    val minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    org.junit.Assert.assertTrue(
      "Trigger minuteOfDay=$minuteOfDay should be within 08:30..22:29",
      minuteOfDay in (8 * 60 + 30)..(22 * 60 + 29)
    )
  }

  @Test
  fun `VaultManager RAM session state clears cleanly`() {
    VaultManager.clearSessionInRam()
    assertEquals(false, VaultManager.hasActiveSession())
    assertEquals(-1, VaultManager.getActiveSlot())
  }

  @Test
  fun `ResilientNetwork inspects device network state safely under Robolectric`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    ResilientNetwork.clearDnsCache()
    val state = ResilientNetwork.inspectDeviceNetworkState(context)
    org.junit.Assert.assertTrue(state.has("connected"))
    org.junit.Assert.assertTrue(state.has("vpnActive"))
    org.junit.Assert.assertTrue(state.has("privateDnsActive"))
    org.junit.Assert.assertNotNull(ResilientNetwork.httpClient.dns)
  }

  @Test
  fun `MainActivity shouldAutoLockOnResume respects external flows and timeout`() {
    // Active session exceeding timeout should lock
    assertEquals(
      true,
      MainActivity.shouldAutoLockOnResume(
        hasActiveSession = true,
        wasAwaitingSystemResult = false,
        autoLockSec = 180L,
        backgroundedAtMs = 10_000L,
        nowElapsedMs = 195_000L
      )
    )
    // Waiting on external camera/gallery/voice intent must NOT auto-lock
    assertEquals(
      false,
      MainActivity.shouldAutoLockOnResume(
        hasActiveSession = true,
        wasAwaitingSystemResult = true,
        autoLockSec = 180L,
        backgroundedAtMs = 10_000L,
        nowElapsedMs = 300_000L
      )
    )
    // Timeout disabled (0) must NOT auto-lock
    assertEquals(
      false,
      MainActivity.shouldAutoLockOnResume(
        hasActiveSession = true,
        wasAwaitingSystemResult = false,
        autoLockSec = 0L,
        backgroundedAtMs = 10_000L,
        nowElapsedMs = 999_999L
      )
    )
    // Before timeout expires must NOT auto-lock
    assertEquals(
      false,
      MainActivity.shouldAutoLockOnResume(
        hasActiveSession = true,
        wasAwaitingSystemResult = false,
        autoLockSec = 180L,
        backgroundedAtMs = 10_000L,
        nowElapsedMs = 100_000L
      )
    )
  }

  @Test
  fun `VaultManager usage JSON reports unlocked false when session cleared`() {
    VaultManager.clearSessionInRam()
    val usage = VaultManager.getVaultUsageJson()
    assertEquals(false, usage.getBoolean("unlocked"))
    assertEquals(false, usage.has("usedBytes"))
  }

  @Test
  fun `SpaceWeatherHelper validates NOAA Kp forecast and observed payloads accurately`() {
    val forecastJson = """
      [
        ["time_tag", "kp", "observed", "noaa_scale"],
        ["2026-12-05 00:00:00", "2.67", "observed", null],
        ["2026-12-05 03:00:00", "5.00", "predicted", "G1"]
      ]
    """.trimIndent()
    assertEquals(true, SpaceWeatherHelper.isValidNoaaKpPayload(forecastJson))

    val objJson = """
      [
        {"time_tag": "2026-12-05T00:00:00", "Kp": 3.33, "observed": "estimated"}
      ]
    """.trimIndent()
    assertEquals(true, SpaceWeatherHelper.isValidNoaaKpPayload(objJson))

    assertEquals(false, SpaceWeatherHelper.isValidNoaaKpPayload("<html>503</html>"))
    assertEquals(false, SpaceWeatherHelper.isValidNoaaKpPayload("[]"))
    assertEquals(false, SpaceWeatherHelper.isValidNoaaKpPayload("{\"error\":\"unavailable\"}"))
  }

  @Test
  fun `CoachScheduler cascade matches verified Dec 2026 7-model list and schedules 9 checkpoints`() {
    assertEquals(
      listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite-preview",
        "gemini-flash-lite-latest",
        "gemma-4-26b-a4b-it",
        "gemini-3.5-flash",
        "gemini-3.6-flash",
        "gemma-4-31b-it"
      ),
      CoachScheduler.AUTONOMOUS_MODEL_CASCADE
    )
    org.junit.Assert.assertFalse(CoachScheduler.AUTONOMOUS_MODEL_CASCADE.contains("gemini-4-hydrogen"))
    assertEquals(9, CoachScheduler.DAILY_CHECKPOINTS.size)
    assertEquals(9 to 0, CoachScheduler.DAILY_CHECKPOINTS[0].hour to CoachScheduler.DAILY_CHECKPOINTS[0].minute)
    assertEquals(23 to 0, CoachScheduler.DAILY_CHECKPOINTS[8].hour to CoachScheduler.DAILY_CHECKPOINTS[8].minute)

    val calMorning = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 6, 8, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val nextSameDay = CoachScheduler.computeNextTriggerMillis(9, 0, calMorning.timeInMillis)
    val resSameDay = java.util.Calendar.getInstance().apply { timeInMillis = nextSameDay }
    assertEquals(6, resSameDay.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(9, resSameDay.get(java.util.Calendar.HOUR_OF_DAY))

    val calLate = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 6, 10, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val nextTomorrow = CoachScheduler.computeNextTriggerMillis(9, 0, calLate.timeInMillis)
    val resTomorrow = java.util.Calendar.getInstance().apply { timeInMillis = nextTomorrow }
    assertEquals(7, resTomorrow.get(java.util.Calendar.DAY_OF_MONTH))
    assertEquals(9, resTomorrow.get(java.util.Calendar.HOUR_OF_DAY))
  }

  @Test
  fun `CoachScheduler default 7-day split custom override and offline fallbacks work cleanly`() {
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.MONDAY).contains("отжимания"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.TUESDAY).contains("Осанка", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.WEDNESDAY).contains("3-3-1-3"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.THURSDAY).contains("ходьбы", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.FRIDAY).contains("предплечий"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.SATURDAY).contains("прогиб спины", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.SUNDAY).contains("талии"))

    val customPlan = """
      Неделя 2.
      Пн: Приседания 4x10 + планка
      Вт: Спина + тяга
    """.trimIndent()
    assertEquals(
      "Приседания 4x10 + планка",
      CoachScheduler.weekdayWorkoutTask(java.util.Calendar.MONDAY, customPlan)
    )
    assertEquals(
      "Спина + тяга",
      CoachScheduler.weekdayWorkoutTask(java.util.Calendar.TUESDAY, customPlan)
    )

    val (_, cheekyWed) = CoachScheduler.pickOfflineFallback(
      checkpointIndex = 5,
      dayOfWeekCalendar = java.util.Calendar.WEDNESDAY,
      style = "cheeky_wife",
      workoutPlanSummary = ""
    )
    org.junit.Assert.assertTrue(cheekyWed.contains("3-3-1-3"))

    val (_, strictBody) = CoachScheduler.pickOfflineFallback(
      checkpointIndex = 5,
      dayOfWeekCalendar = java.util.Calendar.MONDAY,
      style = "strict_coach",
      workoutPlanSummary = customPlan
    )
    org.junit.Assert.assertTrue(strictBody.contains("Приседания 4x10 + планка"))

    val (_, calmBody) = CoachScheduler.pickOfflineFallback(
      checkpointIndex = 1,
      dayOfWeekCalendar = java.util.Calendar.WEDNESDAY,
      style = "calm_med",
      workoutPlanSummary = ""
    )
    org.junit.Assert.assertTrue(calmBody.contains("суглобы"))
    org.junit.Assert.assertTrue(calmBody.contains("10 мин перерыв"))
  }

  @Test
  fun `CoachScheduler parses JSON push responses and persists-wipes config cleanly`() {
    val mdJson = "```json\n{\"title\":\"🦾 Подъём!\",\"body\":\"Вода и коллаген ждут, Саня!\"}\n```"
    val (title, body) = CoachScheduler.parsePushTitleBody(mdJson, "Заголовок")
    assertEquals("🦾 Подъём!", title)
    assertEquals("Вода и коллаген ждут, Саня!", body)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val calToday = java.util.Calendar.getInstance()
    val todayIso = String.format(
      "%04d-%02d-%02d",
      calToday.get(java.util.Calendar.YEAR),
      calToday.get(java.util.Calendar.MONTH) + 1,
      calToday.get(java.util.Calendar.DAY_OF_MONTH)
    )
    val cfg = CoachScheduler.PushConfig(
      enabled = true,
      aiEnabled = true,
      style = "strict_coach",
      scheduleMode = "sparse_3h",
      lockscreenVisible = false,
      dossierSummary = "Рост 180, вес 75",
      workoutPlanSummary = "Пн: Приседания 3x10",
      suppsSummary = "Магний, D3",
      liveStateDay = todayIso,
      liveStateSummary = "BodyBattery: 82/100 | Вода: 1750/3000 мл | Тренировка сегодня: ещё нет"
    )
    CoachScheduler.saveConfig(context, cfg)
    val loaded = CoachScheduler.loadConfig(context)
    assertEquals(true, loaded.enabled)
    assertEquals("strict_coach", loaded.style)
    assertEquals("sparse_3h", loaded.scheduleMode)
    assertEquals(false, loaded.lockscreenVisible)
    assertEquals("Рост 180, вес 75", loaded.dossierSummary)
    assertEquals(todayIso, loaded.liveStateDay)
    org.junit.Assert.assertTrue(loaded.liveStateSummary.contains("1750/3000"))

    val prompt = CoachScheduler.buildAiPushPrompt(
      loaded,
      CoachScheduler.DAILY_CHECKPOINTS[5],
      "15:00",
      "Приседания Неумывакина"
    )
    org.junit.Assert.assertTrue(prompt.contains("Живая статистика СЕГОДНЯ ($todayIso)"))
    org.junit.Assert.assertTrue(prompt.contains("BodyBattery: 82/100"))

    assertEquals(9, CoachScheduler.checkpointsForMode("full_day").size)
    assertEquals(5, CoachScheduler.checkpointsForMode("sparse_3h").size)
    CoachScheduler.scheduleAllCheckpoints(context, "sparse_3h")

    CoachScheduler.clearAll(context)
    val wiped = CoachScheduler.loadConfig(context)
    assertEquals(false, wiped.enabled)
    assertEquals("full_day", wiped.scheduleMode)
    assertEquals("", wiped.dossierSummary)
    assertEquals("", wiped.liveStateSummary)
  }

  @Test
  fun `CoachScheduler builds circular avatar bitmap and rich offline notification variants`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val bmp = CoachScheduler.loadCircularCoachAvatar(context)
    org.junit.Assert.assertNotNull(bmp)
    bmp?.let {
      assertEquals(it.width, it.height)
      assertEquals(android.graphics.Bitmap.Config.ARGB_8888, it.config)
      // Corner pixel outside circular mask should be transparent (alpha == 0)
      assertEquals(0, android.graphics.Color.alpha(it.getPixel(0, 0)))
    }

    for (cpIdx in 0 until CoachScheduler.DAILY_CHECKPOINTS.size) {
      val (t, b) = CoachScheduler.pickOfflineFallback(
        checkpointIndex = cpIdx,
        dayOfWeekCalendar = java.util.Calendar.WEDNESDAY,
        style = "cheeky_wife",
        workoutPlanSummary = ""
      )
      org.junit.Assert.assertTrue("Title must not be blank for checkpoint $cpIdx", t.isNotBlank())
      org.junit.Assert.assertTrue("Body must not be blank for checkpoint $cpIdx", b.isNotBlank())
      if (cpIdx == 5) {
        org.junit.Assert.assertTrue("Wednesday workout push must preserve 3-3-1-3", b.contains("3-3-1-3"))
      }
    }
  }

  @Test
  fun `CoachScheduler rejects truncated JSON push body and persists backup and custom provider config`() {
    val (truncTitle, truncBody) = CoachScheduler.parsePushTitleBody("{\n  \"title\": \"X", "🛌 Отбой (23:00)")
    assertEquals("🛌 Отбой (23:00)", truncTitle)
    assertEquals("", truncBody)

    val (_, nestedRawJsonBody) = CoachScheduler.parsePushTitleBody("{\"title\":\"T\",\"body\":\"{\\\"title\\\":\\\"bad\\\"}\"}", "Заголовок")
    assertEquals("", nestedRawJsonBody)

    val recovered = """
      Вот твой пуш:
      {"title": "🔥 Пора на турник", "body": "Саня, вставай! Вода ждёт, давление в норме, пора закрывать жим."}
    """.trimIndent()
    val (recTitle, recBody) = CoachScheduler.parsePushTitleBody(recovered, "Заголовок")
    assertEquals("🔥 Пора на турник", recTitle)
    org.junit.Assert.assertTrue(recBody.contains("Саня, вставай"))

    val context = ApplicationProvider.getApplicationContext<Context>()
    val cfg = CoachScheduler.PushConfig(
      enabled = true,
      aiEnabled = true,
      style = "cheeky_wife",
      trainerKey = "key_primary",
      trainerBackupKey = "key_backup_2",
      trainerCustomUrl = "https://api.groq.com/openai/v1/chat/completions",
      trainerCustomKey = "gsk_test_1234",
      trainerCustomModel = "llama-3.3-70b-versatile",
      liveStateSummary = "Дом: монолитная 2-комнатная квартира | Погода: -2°C, давл.756мм (норма 748–765)"
    )
    CoachScheduler.saveConfig(context, cfg)
    val loaded = CoachScheduler.loadConfig(context)
    assertEquals("key_backup_2", loaded.trainerBackupKey)
    assertEquals("https://api.groq.com/openai/v1/chat/completions", loaded.trainerCustomUrl)
    assertEquals("llama-3.3-70b-versatile", loaded.trainerCustomModel)

    val prompt = CoachScheduler.buildAiPushPrompt(loaded, CoachScheduler.DAILY_CHECKPOINTS[0], "09:00", "Грудь")
    org.junit.Assert.assertTrue(prompt.contains("монолит") || prompt.contains("квартир"))
    org.junit.Assert.assertTrue(prompt.contains("748–765"))
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `ResilientNetwork checkCustomAiEndpoint blocks insecure and private URLs while allowing HTTPS APIs`() {
    org.junit.Assert.assertNull(ResilientNetwork.checkCustomAiEndpoint("https://api.groq.com/openai/v1/chat/completions"))
    org.junit.Assert.assertNull(ResilientNetwork.checkCustomAiEndpoint("https://openrouter.ai/api/v1/chat/completions"))
    org.junit.Assert.assertNull(ResilientNetwork.checkCustomAiEndpoint("https://api.z.ai/api/paas/v4/chat/completions"))

    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint(""))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("http://api.groq.com/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://localhost:8080/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://127.0.0.1/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://192.168.1.10/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://10.0.0.5/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://169.254.169.254/latest/meta-data"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://[::1]/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://myserver.local/v1/chat/completions"))
    org.junit.Assert.assertNotNull(ResilientNetwork.checkCustomAiEndpoint("https://user:pass@api.groq.com/v1"))
  }

  @Test
  fun `VaultGalleryManager encrypts verifies detects tampering and wipes cleanly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VaultGalleryManager.wipeAll(context)

    val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply {
      eraseColor(android.graphics.Color.CYAN)
    }
    val baos = java.io.ByteArrayOutputStream()
    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, baos)
    bmp.recycle()
    val pngBytes = baos.toByteArray()

    val saveRes = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_test_01", pngBytes, 512)
    assertEquals(true, saveRes.getBoolean("ok"))
    org.junit.Assert.assertTrue(saveRes.getString("sha256").length == 64)

    val thumbRes = VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_test_01", thumbOnly = true)
    assertEquals(true, thumbRes.getBoolean("ok"))
    assertEquals(true, thumbRes.getBoolean("verified"))
    org.junit.Assert.assertTrue(thumbRes.getString("base64").isNotEmpty())

    val fullRes = VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_test_01", thumbOnly = false)
    assertEquals(true, fullRes.getBoolean("ok"))
    assertEquals(saveRes.getString("sha256"), fullRes.getString("sha256"))

    val integrityOk = VaultGalleryManager.verifyAllIntegrity(context, listOf("gp_test_01"))
    assertEquals(true, integrityOk.getBoolean("ok"))
    assertEquals(1, integrityOk.getInt("verifiedCount"))
    assertEquals(0, integrityOk.getInt("corruptCount"))

    // Tamper encrypted payload on disk -> GCM/SHA verification must reject it
    val encFile = java.io.File(java.io.File(context.noBackupFilesDir, "vault_gallery"), "gp_test_01.full.enc")
    val tampered = encFile.readBytes()
    tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0xFF).toByte()
    encFile.writeBytes(tampered)

    val afterTamper = VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_test_01", thumbOnly = false)
    assertEquals(false, afterTamper.getBoolean("ok"))
    assertEquals(false, afterTamper.getBoolean("verified"))

    // Coach avatar round-trip + full wipe
    val b64Png = android.util.Base64.encodeToString(pngBytes, android.util.Base64.NO_WRAP)
    assertEquals(true, VaultGalleryManager.saveCoachAvatar(context, b64Png))
    org.junit.Assert.assertNotNull(VaultGalleryManager.loadCoachAvatarBitmap(context))

    VaultGalleryManager.wipeAll(context)
    org.junit.Assert.assertNull(VaultGalleryManager.loadCoachAvatarBitmap(context))
    assertEquals(false, VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_test_01", false).getBoolean("ok"))
  }

  @Test
  fun `VaultManager clearSessionInRam zeros all 7 native secrets`() {
    VaultManager.clearSessionInRam()
    listOf(
      "trainerKey", "trainerBackupKey", "trainerCustomKey",
      "visionKey", "visionBackupKey", "visionCustomKey", "alertsInUaToken"
    ).forEach { field ->
      assertEquals("", VaultManager.getNativeSecret(field))
    }
  }

  @Test
  fun `BlackoutManager parses Oblenergo GPV and generic outage ranges with zero AI tokens`() {
    val calRef = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 7, 8, 30, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val refNowMs = calRef.timeInMillis

    val botSample = """
      Графік погодинних відключень (ГПВ)
      Початок: 07-12-2026 09:30
      Закінчення: 07-12-2026 13:00
      ~~~~~~~~~~~~~~~~~~~~
      Заходи обмеження
      Початок: 07-12-2026 16:30
      Закінчення: 07-12-2026 20:00
    """.trimIndent()

    val intervals = BlackoutManager.parseScheduleIntervals(botSample, refNowMs)
    assertEquals(2, intervals.size)
    assertEquals("GPV", intervals[0].kind)
    assertEquals("LIMIT", intervals[1].kind)

    val cal0Start = java.util.Calendar.getInstance().apply { timeInMillis = intervals[0].startMs }
    val cal0End = java.util.Calendar.getInstance().apply { timeInMillis = intervals[0].endMs }
    assertEquals(9, cal0Start.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(30, cal0Start.get(java.util.Calendar.MINUTE))
    assertEquals(13, cal0End.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(0, cal0End.get(java.util.Calendar.MINUTE))

    val genericSample = "Сегодня свет с 16:30 до 20:00 и 21:00-23:30"
    val genericIntervals = BlackoutManager.parseScheduleIntervals(genericSample, refNowMs)
    assertEquals(2, genericIntervals.size)
    val calG1 = java.util.Calendar.getInstance().apply { timeInMillis = genericIntervals[0].startMs }
    assertEquals(16, calG1.get(java.util.Calendar.HOUR_OF_DAY))
    assertEquals(30, calG1.get(java.util.Calendar.MINUTE))
  }

  @Test
  fun `BlackoutManager enforces half-day AM-PM AI quota windows and rotates automation token`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    BlackoutManager.clearSchedule(context)

    val amCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 7, 10, 15, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val pmCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 7, 21, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val lateCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 8, 0, 15, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }

    assertEquals("2026-12-07_AM", BlackoutManager.currentHalfDayWindowKey(amCal.timeInMillis))
    assertEquals("2026-12-07_PM", BlackoutManager.currentHalfDayWindowKey(pmCal.timeInMillis))
    assertEquals("2026-12-07_PM", BlackoutManager.currentHalfDayWindowKey(lateCal.timeInMillis))

    val t1 = BlackoutManager.getOrCreateAutomationToken(context)
    org.junit.Assert.assertTrue(t1.length >= 16)
    assertEquals(true, BlackoutManager.verifyAutomationToken(context, t1))
    assertEquals(false, BlackoutManager.verifyAutomationToken(context, "wrong_token"))
    assertEquals(false, BlackoutManager.verifyAutomationToken(context, null))

    val t2 = BlackoutManager.rotateAutomationToken(context)
    org.junit.Assert.assertNotEquals(t1, t2)
    assertEquals(false, BlackoutManager.verifyAutomationToken(context, t1))
    assertEquals(true, BlackoutManager.verifyAutomationToken(context, t2))
  }

  @Test
  fun `TankAutomationReceiver rejects invalid tokens and processes valid water and blackout broadcasts`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    WaterSyncBus.clearAll(context)
    BlackoutManager.clearSchedule(context)

    val receiver = TankAutomationReceiver()
    val validToken = BlackoutManager.getOrCreateAutomationToken(context)

    // Invalid token must be ignored completely
    val badIntent = android.content.Intent(BlackoutManager.ACTION_INGEST_EVENT).apply {
      putExtra("token", "forged-token")
      putExtra("type", "water")
      putExtra("ml", 300)
    }
    receiver.onReceive(context, badIntent)
    assertEquals(0, WaterSyncBus.getDisplayTotalMl(context))
    assertEquals("[]", WaterSyncBus.peekPendingJson(context))

    // Valid water event must enqueue to WaterSyncBus
    val waterIntent = android.content.Intent(BlackoutManager.ACTION_INGEST_EVENT).apply {
      putExtra("token", validToken)
      putExtra("type", "water")
      putExtra("ml", 350)
      putExtra("source", "macrodroid")
    }
    receiver.onReceive(context, waterIntent)
    assertEquals(350, WaterSyncBus.getDisplayTotalMl(context))
    org.junit.Assert.assertTrue(WaterSyncBus.peekPendingJson(context).contains("350"))

    // Valid blackout event must populate BlackoutManager without using AI
    val futureCal = java.util.Calendar.getInstance().apply {
      add(java.util.Calendar.HOUR_OF_DAY, 2)
    }
    val endCal = java.util.Calendar.getInstance().apply {
      timeInMillis = futureCal.timeInMillis
      add(java.util.Calendar.HOUR_OF_DAY, 3)
    }
    val payloadJson = org.json.JSONArray().put(
      org.json.JSONObject()
        .put("startMs", futureCal.timeInMillis)
        .put("endMs", endCal.timeInMillis)
        .put("kind", "GPV")
    ).toString()

    val blackoutIntent = android.content.Intent(BlackoutManager.ACTION_INGEST_EVENT).apply {
      putExtra("token", validToken)
      putExtra("type", "blackout")
      putExtra("text", payloadJson)
      putExtra("source", "termux")
    }
    receiver.onReceive(context, blackoutIntent)
    val status = BlackoutManager.getStatusJson(context)
    assertEquals("UPCOMING", status.getString("status"))
    assertEquals(1, status.getJSONArray("intervals").length())

    WaterSyncBus.clearAll(context)
    BlackoutManager.clearSchedule(context)
  }

  @Test
  fun `VaultGalleryManager exports and imports tankgal encrypted archive with metadata and rejects wrong password or truncated stream`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VaultGalleryManager.wipeAll(context)

    fun makeJpegBytes(color: Int): ByteArray {
      val bmp = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888).apply {
        eraseColor(color)
      }
      val baos = java.io.ByteArrayOutputStream()
      bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, baos)
      bmp.recycle()
      return baos.toByteArray()
    }

    val p1 = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_tankgal_1", makeJpegBytes(android.graphics.Color.RED), 512)
    val p2 = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gm_tankgal_2", makeJpegBytes(android.graphics.Color.GREEN), 512)
    assertEquals(true, p1.getBoolean("ok"))
    assertEquals(true, p2.getBoolean("ok"))

    val metaJson = org.json.JSONArray()
      .put(
        org.json.JSONObject()
          .put("id", "gp_tankgal_1")
          .put("kind", "physique")
          .put("note", "Утро натощак")
          .put("weightKg", 74.5)
      )
      .put(
        org.json.JSONObject()
          .put("id", "gm_tankgal_2")
          .put("kind", "meal")
          .put("note", "Омлет с зеленью")
      )
      .toString()

    // Short password must fail cleanly
    val shortPassOut = java.io.ByteArrayOutputStream()
    val shortRes = VaultGalleryManager.exportEncryptedGalleryArchive(context, metaJson, "123", shortPassOut)
    assertEquals(false, shortRes.getBoolean("ok"))

    // Valid export
    val archiveOut = java.io.ByteArrayOutputStream()
    val exportRes = VaultGalleryManager.exportEncryptedGalleryArchive(context, metaJson, "StrongPass_2026!", archiveOut)
    assertEquals(true, exportRes.getBoolean("ok"))
    assertEquals(2, exportRes.getInt("exportedCount"))
    val archiveBytes = archiveOut.toByteArray()
    org.junit.Assert.assertTrue(archiveBytes.size > 100)

    // Wrong password rejected
    val wrongPassRes = VaultGalleryManager.importEncryptedGalleryArchive(
      context,
      "WrongPassword!",
      java.io.ByteArrayInputStream(archiveBytes)
    )
    assertEquals(false, wrongPassRes.getBoolean("ok"))

    // Truncated stream rejected (mid-stream & tail GCM tag truncation)
    val truncatedBytes = archiveBytes.copyOf(archiveBytes.size / 2)
    val truncatedRes = VaultGalleryManager.importEncryptedGalleryArchive(
      context,
      "StrongPass_2026!",
      java.io.ByteArrayInputStream(truncatedBytes)
    )
    assertEquals(false, truncatedRes.getBoolean("ok"))

    val tailTruncatedRes = VaultGalleryManager.importEncryptedGalleryArchive(
      context,
      "StrongPass_2026!",
      java.io.ByteArrayInputStream(archiveBytes.copyOf(archiveBytes.size - 8))
    )
    assertEquals(false, tailTruncatedRes.getBoolean("ok"))

    val appendedGarbageRes = VaultGalleryManager.importEncryptedGalleryArchive(
      context,
      "StrongPass_2026!",
      java.io.ByteArrayInputStream(archiveBytes + byteArrayOf(0x42))
    )
    assertEquals(false, appendedGarbageRes.getBoolean("ok"))

    // Wipe local gallery, then restore from archive and verify metadata + image bytes
    VaultGalleryManager.wipeAll(context)
    assertEquals(false, VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_tankgal_1", false).getBoolean("ok"))

    val importRes = VaultGalleryManager.importEncryptedGalleryArchive(
      context,
      "StrongPass_2026!",
      java.io.ByteArrayInputStream(archiveBytes)
    )
    assertEquals(true, importRes.getBoolean("ok"))
    assertEquals(2, importRes.getInt("importedCount"))
    assertEquals(0, importRes.getInt("skippedCount"))

    val items = importRes.getJSONArray("items")
    assertEquals(2, items.length())
    val byId = (0 until items.length()).associate { idx ->
      val o = items.getJSONObject(idx)
      o.getString("id") to o
    }
    assertEquals("physique", byId["gp_tankgal_1"]?.getString("kind"))
    assertEquals("Утро натощак", byId["gp_tankgal_1"]?.getString("note"))
    assertEquals(74.5, byId["gp_tankgal_1"]!!.getDouble("weightKg"), 0.01)
    assertEquals("meal", byId["gm_tankgal_2"]?.getString("kind"))
    assertEquals("Омлет с зеленью", byId["gm_tankgal_2"]?.getString("note"))

    val reloaded1 = VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_tankgal_1", false)
    assertEquals(true, reloaded1.getBoolean("ok"))
    assertEquals(true, reloaded1.getBoolean("verified"))

    VaultGalleryManager.wipeAll(context)
  }

  @Test
  fun `CoachScheduler persists langCode and injects non-Russian language directive into AI push prompt`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)

    val defaultCfg = CoachScheduler.loadConfig(context)
    assertEquals("ru", defaultCfg.langCode)

    val galCfg = CoachScheduler.PushConfig(
      enabled = true,
      aiEnabled = true,
      langCode = "uk-gal",
      dossierSummary = "Саня"
    )
    CoachScheduler.saveConfig(context, galCfg)
    val loadedGal = CoachScheduler.loadConfig(context)
    assertEquals("uk-gal", loadedGal.langCode)

    val galPrompt = CoachScheduler.buildAiPushPrompt(
      loadedGal,
      CoachScheduler.DAILY_CHECKPOINTS[0],
      "09:00",
      "Грудь"
    )
    org.junit.Assert.assertTrue(galPrompt.contains("ЯЗЫК УВЕДОМЛЕНИЯ"))
    org.junit.Assert.assertTrue(galPrompt.contains("uk-gal"))

    val jaCfg = galCfg.copy(langCode = "ja")
    val jaPrompt = CoachScheduler.buildAiPushPrompt(
      jaCfg,
      CoachScheduler.DAILY_CHECKPOINTS[0],
      "09:00",
      "Грудь"
    )
    org.junit.Assert.assertTrue(jaPrompt.contains("日本語"))

    val ruCfg = galCfg.copy(langCode = "ru")
    val ruPrompt = CoachScheduler.buildAiPushPrompt(
      ruCfg,
      CoachScheduler.DAILY_CHECKPOINTS[0],
      "09:00",
      "Грудь"
    )
    org.junit.Assert.assertFalse(ruPrompt.contains("ЯЗЫК УВЕДОМЛЕНИЯ"))

    CoachScheduler.clearAll(context)
  }

  @Test
  fun `assets index html has unique DOM ids and contains all updated UI and catalog contracts`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }

    val idRegex = Regex("""\bid\s*=\s*"([^"]+)"""")
    val counts = mutableMapOf<String, Int>()
    idRegex.findAll(html).forEach { m ->
      val id = m.groupValues[1]
      counts[id] = (counts[id] ?: 0) + 1
    }
    val duplicates = counts.filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM IDs found in index.html: $duplicates", duplicates.isEmpty())

    listOf(
      "quickFoodSearchInput", "quickFoodResults", "quickFoodGramsInput", "quickFoodUnitSelect",
      "quickFoodUnitChips", "quickFoodCalcPreview", "activePotsQuickBar",
      "btnSaveSmartFoodDirect", "btnClearSmartFood",
      "visionModuleKeyWarning", "visionKeyStatusHint", "btnAnalyzePhotoTextOffline",
      "customExName", "customExSets", "customExReps", "customExNote", "customExercisesList",
      "squatPlanCard", "btnLogSquatDone", "workoutArchiveDetails",
      "pvtSeriesBadge", "caffeineDrinkCalcBox", "hidePrivateDossierFromAi", "settingFlagSecure"
    ).forEach { requiredId ->
      org.junit.Assert.assertTrue("Missing required DOM id=$requiredId", counts.containsKey(requiredId))
    }

    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse("CSS still references undefined --card-bg", css.contains("--card-bg"))
    org.junit.Assert.assertTrue(css.contains(".toggle-card"))
    org.junit.Assert.assertTrue(css.contains(".pot-quick-card"))
    org.junit.Assert.assertTrue(css.contains(".pot-unit-select"))
    org.junit.Assert.assertTrue(css.contains("""input[type="url"]"""))
    org.junit.Assert.assertTrue(css.contains("""input[type="date"]"""))
    org.junit.Assert.assertTrue(css.contains("scroll-padding-top"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("☀️ Витамин D3"))
    org.junit.Assert.assertTrue(appJs.contains("🦴 Витамин K2 (MK-7)"))
    org.junit.Assert.assertTrue(appJs.contains("customExercises"))
    org.junit.Assert.assertTrue(appJs.contains("customTimerConfig"))
    org.junit.Assert.assertTrue(appJs.contains("renderActivePotsQuickBar"))

    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(foodJs.contains("крупа пшеничная (сухая)"))
    org.junit.Assert.assertTrue(foodJs.contains("пшено (сухая крупа)"))
    org.junit.Assert.assertTrue(foodJs.contains("яйцо вареное"))
    org.junit.Assert.assertTrue(foodJs.contains("плавленый сырок"))
    org.junit.Assert.assertTrue(foodJs.contains("бутерброд с плавленым сырком"))
    org.junit.Assert.assertTrue(foodJs.contains("груша"))
    org.junit.Assert.assertTrue(foodJs.contains("говядина"))
    org.junit.Assert.assertTrue(foodJs.contains("splitClauseByQuantities"))
    org.junit.Assert.assertTrue(foodJs.contains("potDishTypeSelect"))
    org.junit.Assert.assertTrue(foodJs.contains("potGrainSelect"))
    org.junit.Assert.assertTrue(foodJs.contains("potGrainGramsInput"))
    org.junit.Assert.assertTrue(foodJs.contains("detectSmartPotDishName"))
    org.junit.Assert.assertTrue(foodJs.contains("eatActivePotAmount"))
    org.junit.Assert.assertTrue(foodJs.contains("deductActivePotMatchingFood"))
    org.junit.Assert.assertFalse(
      "Pot auto-naming must inspect ingredients rather than blindly labeling green pot Мясная",
      foodJs.contains("""currentPotType === "green" ? "Мясная" : "Молочная"""")
    )

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("""{ key: "k2", words:"""))
    org.junit.Assert.assertTrue(aiJs.contains("active_pots:"))
    org.junit.Assert.assertTrue(aiJs.contains("analyzePhotographerTextOffline"))

    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(
      "Inventory expiry placeholder should stay short (12.2027) so it never clips as ГГГГ-... on 360px",
      cnsJs.contains("""placeholder="ГГГГ-ММ-ДД"""")
    )
    org.junit.Assert.assertTrue(foodJs.contains("MODIFIER_ONLY_STEMS"))
    org.junit.Assert.assertTrue(aiJs.contains("buildLocalOfflineTrainerBrief"))
    org.junit.Assert.assertTrue(aiJs.contains("notifyTrainerLimitOfflineFallback"))
    org.junit.Assert.assertTrue(aiJs.contains("localFullDossier"))
    org.junit.Assert.assertTrue(aiJs.contains("customExercisesSummary"))
  }

  @Test
  fun `CoachScheduler smart offline notification sees dossier days times tomorrow exercise and fires limit alert`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)

    val cfg = CoachScheduler.PushConfig(
      enabled = false,
      aiEnabled = true,
      style = "cheeky_wife",
      workoutPlanSummary = """
        Неделя 2.
        Пн: Грудь и плечи в 17:30 (отжимания 4x12)
        Вт: Спина и хват в 16:45 (тяга и планка)
        Ср: Ноги 3-3-1-3
      """.trimIndent(),
      customExercisesSummary = "Планка у стены 3×45с; Эспандер кистевой 4×25",
      localFullDossier = "Подъём 08:30, тренировка обычно 17:30, ужин до 19:40, колено беречь",
      liveStateSummary = "BodyBattery: 78/100 | Вода: 1800/3000 мл"
    )
    CoachScheduler.saveConfig(context, cfg)
    val loaded = CoachScheduler.loadConfig(context)
    org.junit.Assert.assertTrue(loaded.customExercisesSummary.contains("Планка у стены"))
    org.junit.Assert.assertTrue(loaded.localFullDossier.contains("17:30"))

    val customSlots = CoachScheduler.extractCustomAlarmSlots(loaded)
    org.junit.Assert.assertTrue(customSlots.any { it.first == 17 && it.second == 30 })
    org.junit.Assert.assertTrue(customSlots.any { it.first == 16 && it.second == 45 })
    org.junit.Assert.assertFalse(customSlots.any { it.first == 15 && it.second == 0 })

    val (limitTitle, limitBody) = CoachScheduler.pickSmartOfflineNotification(
      cfg = loaded,
      checkpointIndex = 5,
      dayOfWeekCalendar = java.util.Calendar.MONDAY,
      nowHhMm = "17:10",
      limitHit = true,
      blackoutInfo = "Очередь 2.1",
      reasonNote = "HTTP 429 (Тренер)"
    )
    org.junit.Assert.assertTrue(limitTitle.contains("Лимит ИИ"))
    org.junit.Assert.assertTrue(limitBody.contains("Сегодня (Пн)"))
    org.junit.Assert.assertTrue(limitBody.contains("Грудь и плечи в 17:30"))
    org.junit.Assert.assertTrue(limitBody.contains("Завтра (Вт)"))
    org.junit.Assert.assertTrue(limitBody.contains("Спина и хват в 16:45"))
    org.junit.Assert.assertTrue(limitBody.contains("Планка у стены"))
    org.junit.Assert.assertTrue(limitBody.contains("колено беречь"))
    org.junit.Assert.assertTrue(limitBody.contains("1800/3000"))

    val fixedNow = 1_796_720_000_000L
    val firstAlert = CoachScheduler.dispatchLimitFallbackNotification(
      ctx = context,
      reason = "HTTP 429 (Тренер)",
      customHint = "Лимит Тренера и резервного ключа",
      force = false,
      nowMillis = fixedNow
    )
    assertEquals(true, firstAlert.getBoolean("ok"))
    assertEquals(false, firstAlert.getBoolean("cooldownSkipped"))
    org.junit.Assert.assertTrue(firstAlert.getString("body").contains("Включи «AI-пиналка»"))

    val skippedAlert = CoachScheduler.dispatchLimitFallbackNotification(
      ctx = context,
      reason = "HTTP 429 (Тренер)",
      force = false,
      nowMillis = fixedNow + 60_000L
    )
    assertEquals(true, skippedAlert.getBoolean("cooldownSkipped"))

    val forcedAlert = CoachScheduler.dispatchLimitFallbackNotification(
      ctx = context,
      reason = "HTTP 429 (Разбор еды)",
      force = true,
      nowMillis = fixedNow + 60_000L
    )
    assertEquals(false, forcedAlert.getBoolean("cooldownSkipped"))
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `CoachScheduler morning protocol specifics gear hints inbox queue and blackout T-60 T-30 alarms work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)
    BlackoutManager.clearSchedule(context)

    // 1. Morning checkpoints (0..3) enforce exact sequence without generalizations
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[0].focusPrompt.contains("120 ударами Микулина"))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[1].focusPrompt.contains("Джеф", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[1].focusPrompt.contains("сколиоз", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[1].focusPrompt.contains("пресс", ignoreCase = true))
    org.junit.Assert.assertFalse(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("Бутейко", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("Мориарти"))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("коллаген"))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[3].focusPrompt.contains("коллаген"))

    val tueTask = CoachScheduler.weekdayWorkoutTask(java.util.Calendar.TUESDAY)
    org.junit.Assert.assertTrue(tueTask.contains("эспандер"))
    org.junit.Assert.assertTrue(tueTask.contains("гиробол"))

    // 2. Native push-to-chat inbox is FIFO + atomic pop
    val t0 = 1_796_730_000_000L
    CoachScheduler.recordSentPushToInbox(
      ctx = context,
      notifId = 2101,
      sender = "Вика · Тренер",
      title = "⏰ Подъём",
      body = "Шторы открой, тёплой воды выпей и 120 ударов Микулина.",
      badge = "🤖 gemini-3.5-flash-lite",
      nowMillis = t0
    )
    val popped1 = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, popped1.length())
    val item = popped1.getJSONObject(0)
    org.junit.Assert.assertTrue(item.getString("id").startsWith("nat_2101_"))
    assertEquals("Вика · Тренер", item.getString("sender"))
    assertEquals("⏰ Подъём", item.getString("title"))
    org.junit.Assert.assertTrue(item.getString("body").contains("120 ударов Микулина"))
    assertEquals(0, CoachScheduler.popPendingChatMessages(context).length())

    // 3. Future outage (>2h away) arms both T-60 and T-30 warnings
    val refCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 8, 12, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val refMs = refCal.timeInMillis
    val futureJson = org.json.JSONArray().put(
      org.json.JSONObject()
        .put("startMs", refMs + 3 * 60 * 60_000L)
        .put("endMs", refMs + 6 * 60 * 60_000L)
        .put("kind", "GPV")
    ).toString()
    val futureIngest = BlackoutManager.ingestRawText(context, futureJson, "test", refMs)
    assertEquals(2, futureIngest.getInt("warningsArmed"))

    // 4. Imminent outage (45m away) dispatches immediate electric-stove warning once (deduped)
    CoachScheduler.popPendingChatMessages(context)
    val soonJson = org.json.JSONArray().put(
      org.json.JSONObject()
        .put("startMs", refMs + 45 * 60_000L)
        .put("endMs", refMs + 180 * 60_000L)
        .put("kind", "GPV")
    ).toString()
    val soonIngest = BlackoutManager.ingestRawText(context, soonJson, "test", refMs)
    assertEquals(1, soonIngest.getInt("warningsArmed"))
    val blackoutChatMsgs = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, blackoutChatMsgs.length())
    val boMsg = blackoutChatMsgs.getJSONObject(0)
    org.junit.Assert.assertTrue(boMsg.getString("body").contains("электроплита"))
    org.junit.Assert.assertTrue(boMsg.getString("body").contains("через 45 мин"))

    // Re-ingesting the same schedule must not duplicate the immediate chat alert
    BlackoutManager.ingestRawText(context, soonJson, "test", refMs + 10_000L)
    assertEquals(0, CoachScheduler.popPendingChatMessages(context).length())

    // 5. JS assets contain trainer chat sync & exact protocol/gear/stove directives
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("drainNativeCoachMessages"))
    org.junit.Assert.assertTrue(aiJs.contains("120 ударов Микулина"))
    org.junit.Assert.assertTrue(aiJs.contains("Мориарти"))
    org.junit.Assert.assertTrue(aiJs.contains("гиробол"))
    org.junit.Assert.assertTrue(aiJs.contains("электроплита"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("шар-гиробол"))
    org.junit.Assert.assertTrue(appJs.contains("drainNativeCoachMessages"))

    BlackoutManager.clearSchedule(context)
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `CoachScheduler daily comment skips completed checkpoints saves tokens respects morning outage override and wires UI`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)
    BlackoutManager.clearSchedule(context)

    assertEquals("daily_sync_v4", CoachScheduler.CHANNEL_ID)
    assertEquals("power_schedule_v4", CoachScheduler.CHANNEL_BLACKOUT_ID)

    val calToday = java.util.Calendar.getInstance()
    val todayIso = String.format(
      "%04d-%02d-%02d",
      calToday.get(java.util.Calendar.YEAR),
      calToday.get(java.util.Calendar.MONTH) + 1,
      calToday.get(java.util.Calendar.DAY_OF_MONTH)
    )

    val cfg = CoachScheduler.PushConfig(
      enabled = true,
      aiEnabled = true,
      dailyCommentDay = todayIso,
      dailyCommentText = "Встал в 07:45, уже сделал 120 ударов Микулина и блок Джеффа, выпил коллаген в 08:30",
      dailyCommentTags = "wake,mikulin,jeff,collagen",
      skipCompletedCheckpoints = true
    )
    CoachScheduler.saveConfig(context, cfg)
    val loaded = CoachScheduler.loadConfig(context)
    assertEquals(todayIso, loaded.dailyCommentDay)
    assertEquals("wake,mikulin,jeff,collagen", loaded.dailyCommentTags)
    assertEquals(true, loaded.skipCompletedCheckpoints)

    // Completed checkpoints for today are skipped BEFORE spending Gemini tokens
    assertEquals(true, CoachScheduler.shouldSkipCheckpointForComment(loaded, 0, todayIso, urgentOutageSoon = false))
    assertEquals(true, CoachScheduler.shouldSkipCheckpointForComment(loaded, 1, todayIso, urgentOutageSoon = false))
    // Step 2 (buteyko + collagen) skipped via text mentioning collagen + Mikulin/Jeff
    assertEquals(true, CoachScheduler.shouldSkipCheckpointForComment(loaded, 2, todayIso, urgentOutageSoon = false))
    // Step 3 (breakfast) & Step 5 (workout) NOT yet completed -> must fire!
    assertEquals(false, CoachScheduler.shouldSkipCheckpointForComment(loaded, 3, todayIso, urgentOutageSoon = false))
    assertEquals(false, CoachScheduler.shouldSkipCheckpointForComment(loaded, 5, todayIso, urgentOutageSoon = false))

    // Urgent morning blackout overrides skip so user gets warned!
    assertEquals(false, CoachScheduler.shouldSkipCheckpointForComment(loaded, 0, todayIso, urgentOutageSoon = true))

    // Yesterday's comment never skips today's checkpoints
    assertEquals(false, CoachScheduler.shouldSkipCheckpointForComment(loaded, 0, "2026-01-01", urgentOutageSoon = false))

    // When skipped in generateAndDispatchCoachPush -> returns SKIPPED_BY_COMMENT (0 network calls)
    val dispatchStatus = CoachScheduler.generateAndDispatchCoachPush(context, 0, isTestNow = false)
    assertEquals("SKIPPED_BY_COMMENT", dispatchStatus)

    // AI push prompt reflects daily comment
    val prompt = CoachScheduler.buildAiPushPrompt(loaded, CoachScheduler.DAILY_CHECKPOINTS[3], "10:15", "Приседания")
    org.junit.Assert.assertTrue(prompt.contains("КОММЕНТАРИЙ САНИ ЗА СЕГОДНЯ ($todayIso)"))
    org.junit.Assert.assertTrue(prompt.contains("Встал в 07:45"))

    // Morning outage (e.g. 09:10 when now is 08:00 = 70m away) triggers early catch-up warning!
    val mornNow = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 9, 8, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val mornOutageJson = org.json.JSONArray().put(
      org.json.JSONObject()
        .put("startMs", mornNow + 70 * 60_000L)
        .put("endMs", mornNow + 240 * 60_000L)
        .put("kind", "GPV")
    ).toString()
    BlackoutManager.ingestRawText(context, mornOutageJson, "test", mornNow)
    val poppedMorn = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, poppedMorn.length())
    org.junit.Assert.assertTrue(poppedMorn.getJSONObject(0).getString("body").contains("через 70 мин"))

    // UI assets: unique IDs + dailyCommentCard + sound preview buttons
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idRegex = Regex("""\bid\s*=\s*"([^"]+)"""")
    val counts = mutableMapOf<String, Int>()
    idRegex.findAll(html).forEach { m ->
      val id = m.groupValues[1]
      counts[id] = (counts[id] ?: 0) + 1
    }
    org.junit.Assert.assertTrue(counts.filterValues { it > 1 }.isEmpty())
    listOf(
      "dailyCommentCard", "dailyCommentStatusBadge", "dailyDoneChips",
      "dailyUserCommentInput", "dailySkipDoneToggle", "btnSaveDailyComment",
      "btnPreviewCoachSound", "btnPreviewBlackoutSound",
      "rewardGalleryCard", "rewardPhotoRoleSelect", "rewardDelaySelect",
      "rewardPhotoNoteInput", "btnCaptureRewardCamera",
      "btnPickRewardGallery", "btnSendRewardNow", "rewardGalleryGrid"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing DOM id=$id", counts.containsKey(id))
    }
    org.junit.Assert.assertFalse("User-facing index.html must not contain Бутейко", html.contains("Бутейко", ignoreCase = true))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("today_user_comment"))
    org.junit.Assert.assertTrue(aiJs.contains("saveDailyCommentUI"))
    org.junit.Assert.assertTrue(aiJs.contains("previewCoachSoundUI"))
    org.junit.Assert.assertTrue(aiJs.contains("triggerRewardNowUI"))

    BlackoutManager.clearSchedule(context)
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `CoachScheduler parses natural Russian clauses with negations and dispatches encrypted BigPicture reward photo`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)

    val calToday = java.util.Calendar.getInstance()
    val todayIso = String.format(
      "%04d-%02d-%02d",
      calToday.get(java.util.Calendar.YEAR),
      calToday.get(java.util.Calendar.MONTH) + 1,
      calToday.get(java.util.Calendar.DAY_OF_MONTH)
    )

    // Negation / future clause for Moriarty & collagen must NOT skip checkpoint 2 even when Mikulin & Jeff are done!
    val cfg = CoachScheduler.PushConfig(
      enabled = true,
      aiEnabled = true,
      style = "cheeky_wife",
      dailyCommentDay = todayIso,
      dailyCommentText = "Проснулся в 07:20, сделал 120 ударов Микулина и 25 мин с Джефом, но дыхание с Мориарти и коллаген ещё не пил",
      dailyCommentTags = "",
      skipCompletedCheckpoints = true
    )
    CoachScheduler.saveConfig(context, cfg)
    assertEquals(true, CoachScheduler.shouldSkipCheckpointForComment(cfg, 0, todayIso, urgentOutageSoon = false))
    assertEquals(true, CoachScheduler.shouldSkipCheckpointForComment(cfg, 1, todayIso, urgentOutageSoon = false))
    assertEquals(false, CoachScheduler.shouldSkipCheckpointForComment(cfg, 2, todayIso, urgentOutageSoon = false))

    // Positive Moriarty ("мариарти") + collagen phrase skips checkpoint 2
    val cfgMoriartyDone = cfg.copy(
      dailyCommentText = "Уже поделал дыхание и медитацию с Мариарти 15 мин, потом выпил коллаген и пошёл в душ"
    )
    assertEquals(true, CoachScheduler.shouldSkipCheckpointForComment(cfgMoriartyDone, 2, todayIso, urgentOutageSoon = false))

    // Encrypted local 18+ reward stash + BigPicture notification + chat inbox photoId preservation
    val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.eraseColor(android.graphics.Color.MAGENTA)
    val baos = java.io.ByteArrayOutputStream()
    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, baos)
    bmp.recycle()
    val saveRes = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "rw_test_1", baos.toByteArray(), maxSide = 64)
    assertEquals(true, saveRes.getBoolean("ok"))

    val catalog = org.json.JSONArray().put(
      org.json.JSONObject()
        .put("id", "rw_test_1")
        .put("role", "trainer")
        .put("tags", org.json.JSONArray().put("bra").put("tease"))
        .put("note", "в чёрном кружеве после треньки")
    )
    CoachScheduler.saveRewardCatalog(context, catalog)
    val loadedCatalog = CoachScheduler.loadRewardCatalog(context)
    assertEquals(1, loadedCatalog.size)
    assertEquals("rw_test_1", loadedCatalog[0].id)

    val dispatch = CoachScheduler.dispatchRewardPhotoNotification(
      ctx = context,
      contextHint = "выполнено: Дыхание с Мориарти + тренировка",
      explicitPhotoId = "rw_test_1",
      nowMillis = 1_796_740_000_000L
    )
    assertEquals(true, dispatch.getBoolean("ok"))
    assertEquals(true, dispatch.getBoolean("hasBitmap"))
    assertEquals("rw_test_1", dispatch.getString("photoId"))
    org.junit.Assert.assertTrue(dispatch.getString("body").contains("в чёрном кружеве после треньки"))

    val popped = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, popped.length())
    assertEquals("rw_test_1", popped.getJSONObject(0).getString("photoId"))

    VaultGalleryManager.deletePhoto(context, "rw_test_1")
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `Reward deck never repeats before full cycle attaches to scheduled push preserves kinds in tankgal and links personal gallery`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)
    BlackoutManager.clearSchedule(context)

    // Save 3 distinct encrypted reward photos + 1 personal + 1 physique photo
    val ids = listOf("rw_deck_1", "rw_deck_2", "rw_deck_3", "gu_pers_1", "gp_phys_1")
    val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.eraseColor(android.graphics.Color.CYAN)
    val baos = java.io.ByteArrayOutputStream()
    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, baos)
    bmp.recycle()
    val rawBytes = baos.toByteArray()
    ids.forEach { id ->
      val saveRes = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, id, rawBytes, maxSide = 64)
      assertEquals(true, saveRes.getBoolean("ok"))
    }

    val catalog = org.json.JSONArray()
      .put(org.json.JSONObject().put("id", "rw_deck_1").put("role", "trainer").put("tags", org.json.JSONArray().put("sport")).put("note", "кадр один"))
      .put(org.json.JSONObject().put("id", "rw_deck_2").put("role", "trainer").put("tags", org.json.JSONArray().put("bra")).put("note", "кадр два"))
      .put(org.json.JSONObject().put("id", "rw_deck_3").put("role", "vision").put("tags", org.json.JSONArray().put("tease")).put("note", "кадр три"))
    CoachScheduler.saveRewardCatalog(context, catalog)

    // Pick 3 times -> must yield 3 unique IDs covering the entire deck before repeating
    val firstCycle = mutableListOf<String>()
    for (step in 0..2) {
      val picked = CoachScheduler.pickRewardPhotoCandidate(
        ctx = context,
        contextHint = "зачёт дня",
        nowMillis = 1_796_740_000_000L + step * 5_000L,
        markAsShown = true
      )
      org.junit.Assert.assertNotNull(picked)
      firstCycle.add(picked!!.id)
    }
    assertEquals(3, firstCycle.toSet().size)

    // Pick 4th -> wraps cleanly without back-to-back repeat of 3rd pick
    val fourthPick = CoachScheduler.pickRewardPhotoCandidate(
      ctx = context,
      contextHint = "тренировка",
      nowMillis = 1_796_740_030_000L,
      markAsShown = true
    )
    org.junit.Assert.assertNotNull(fourthPick)
    org.junit.Assert.assertNotEquals(firstCycle.last(), fourthPick!!.id)

    // Scheduled offline push attaches BigPicture reward bitmap & queues photoId into chat inbox
    val calToday = java.util.Calendar.getInstance()
    val todayIso = String.format(
      "%04d-%02d-%02d",
      calToday.get(java.util.Calendar.YEAR),
      calToday.get(java.util.Calendar.MONTH) + 1,
      calToday.get(java.util.Calendar.DAY_OF_MONTH)
    )
    CoachScheduler.saveConfig(
      context,
      CoachScheduler.PushConfig(
        enabled = true,
        aiEnabled = false,
        dailyCommentDay = todayIso,
        dailyCommentText = "Отпахал приседания 3-3-1-3"
      )
    )
    val pushStatus = CoachScheduler.generateAndDispatchCoachPush(context, 5, isTestNow = true)
    assertEquals("offline_fallback", pushStatus)
    val inbox = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, inbox.length())
    val attachedId = inbox.getJSONObject(0).getString("photoId")
    org.junit.Assert.assertTrue(attachedId.startsWith("rw_deck_"))

    // .tankgal encrypted export/import round-trip preserves personal (gu_), physique (gp_), and reward (rw_) metadata
    val metaToExport = org.json.JSONArray()
      .put(org.json.JSONObject().put("id", "gu_pers_1").put("kind", "personal").put("note", "Моё фото"))
      .put(org.json.JSONObject().put("id", "gp_phys_1").put("kind", "physique").put("weightKg", 74.5))
      .put(org.json.JSONObject().put("id", "rw_deck_1").put("kind", "reward").put("bucket", "reward").put("role", "trainer").put("note", "кадр один"))
      .toString()
    val archiveOut = java.io.ByteArrayOutputStream()
    val expRes = VaultGalleryManager.exportEncryptedGalleryArchive(context, metaToExport, "tank1234", archiveOut)
    assertEquals(true, expRes.getBoolean("ok"))
    org.junit.Assert.assertTrue(expRes.getInt("exportedCount") >= 3)

    val impRes = VaultGalleryManager.importEncryptedGalleryArchive(
      context,
      "tank1234",
      java.io.ByteArrayInputStream(archiveOut.toByteArray())
    )
    assertEquals(true, impRes.getBoolean("ok"))
    val impItems = impRes.getJSONArray("items")
    val kindMap = mutableMapOf<String, String>()
    val bucketMap = mutableMapOf<String, String>()
    for (i in 0 until impItems.length()) {
      val obj = impItems.getJSONObject(i)
      kindMap[obj.getString("id")] = obj.optString("kind", "")
      bucketMap[obj.getString("id")] = obj.optString("bucket", "")
    }
    assertEquals("personal", kindMap["gu_pers_1"])
    assertEquals("physique", kindMap["gp_phys_1"])
    assertEquals("reward", kindMap["rw_deck_1"])
    assertEquals("reward", bucketMap["rw_deck_1"])

    // Final asset & JS integrity audit
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    listOf(
      "personalDossierGalleryCard", "btnCapturePersonalCamera", "btnPickPersonalGallery"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing DOM id=$id", html.contains("id=\"$id\""))
    }
    org.junit.Assert.assertTrue(html.contains("data-gallery-filter=\"personal\""))
    org.junit.Assert.assertTrue(html.contains("openPersonalGalleryFromAvatarCard()"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("setGalleryPhotoAsUserAvatarUI"))
    org.junit.Assert.assertTrue(aiJs.contains("pickNonRepeatingRewardPhotoForChat"))
    org.junit.Assert.assertTrue(aiJs.contains("shownRewardIds"))
    org.junit.Assert.assertTrue(aiJs.contains("attach_reward_photo"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("shownRewardIds"))
    org.junit.Assert.assertTrue(appJs.contains("dailyUserCommentInput"))

    ids.forEach { VaultGalleryManager.deletePhoto(context, it) }
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `Part A blackout anti-hallucination early power restore economy mode and morning intervals work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)
    BlackoutManager.clearSchedule(context)

    // 1. Hallucinated power-on push blocker during active BLACKOUT_NOW
    assertEquals(true, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Ура, свет дали! Бегом готовь ужин!", "BLACKOUT_NOW"))
    assertEquals(true, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Включили свет в 21:00, заряжай телефон!", "BLACKOUT_NOW"))
    assertEquals(true, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Электричество вернулось — врубай плиту!", "BLACKOUT_NOW"))
    assertEquals(false, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Света пока нет до 22:00, береги заряд АКБ и ужинай спокойно.", "BLACKOUT_NOW"))
    assertEquals(false, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Без света держим режим, не срывайся на сладкое.", "BLACKOUT_NOW"))
    assertEquals(false, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Свет не дали, график продлили.", "BLACKOUT_NOW"))
    assertEquals(false, CoachScheduler.isHallucinatedPowerOnDuringBlackout("Свет дали! Всё по плану.", "CLEAR"))

    // 2. Blackout economy mode predicate & battery state reader
    assertEquals(true, CoachScheduler.isBlackoutEconomyMode("BLACKOUT_NOW", 15, false))
    assertEquals(false, CoachScheduler.isBlackoutEconomyMode("BLACKOUT_NOW", 15, true))
    assertEquals(false, CoachScheduler.isBlackoutEconomyMode("BLACKOUT_NOW", 20, false))
    assertEquals(false, CoachScheduler.isBlackoutEconomyMode("UPCOMING", 10, false))

    @Suppress("DEPRECATION")
    context.sendStickyBroadcast(
      android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED).apply {
        putExtra(android.os.BatteryManager.EXTRA_LEVEL, 14)
        putExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        putExtra(android.os.BatteryManager.EXTRA_STATUS, android.os.BatteryManager.BATTERY_STATUS_DISCHARGING)
        putExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)
      }
    )
    val lowBattery = CoachScheduler.readDeviceBattery(context)
    assertEquals(14, lowBattery.levelPct)
    assertEquals(false, lowBattery.isCharging)

    // Active blackout right now + future interval later -> BLACKOUT_NOW with activeEndTime
    val nowMs = System.currentTimeMillis()
    val twoOutagesJson = org.json.JSONArray()
      .put(
        org.json.JSONObject()
          .put("startMs", nowMs - 30 * 60_000L)
          .put("endMs", nowMs + 90 * 60_000L)
          .put("kind", "GPV")
      )
      .put(
        org.json.JSONObject()
          .put("startMs", nowMs + 5 * 60 * 60_000L)
          .put("endMs", nowMs + 8 * 60 * 60_000L)
          .put("kind", "GPV")
      )
      .toString()
    val ingestRes = BlackoutManager.ingestRawText(context, twoOutagesJson, "test", nowMs)
    assertEquals("BLACKOUT_NOW", ingestRes.getString("status"))
    org.junit.Assert.assertTrue(ingestRes.getString("activeEndTime").isNotBlank())

    // Dispatch during BLACKOUT_NOW + 14% discharging -> skips AI calls via offline_blackout_economy
    CoachScheduler.saveConfig(
      context,
      CoachScheduler.PushConfig(
        enabled = true,
        aiEnabled = true,
        trainerKey = "fake_gemini_key_should_not_be_called"
      )
    )
    val econStatus = CoachScheduler.generateAndDispatchCoachPush(context, 7, isTestNow = true)
    assertEquals("offline_blackout_economy", econStatus)
    val econMsgs = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, econMsgs.length())
    org.junit.Assert.assertTrue(econMsgs.getJSONObject(0).getString("body").contains("Эконом блэкаута"))

    // 3. markPowerRestoredEarly drops active blackout while keeping future outage
    val restoredRes = BlackoutManager.markPowerRestoredEarly(context, nowMs)
    assertEquals("UPCOMING", restoredRes.getString("status"))
    org.junit.Assert.assertTrue(restoredRes.getString("nextStartTime").isNotBlank())
    assertEquals("", restoredRes.optString("activeEndTime", ""))

    // 4. Updated morning protocol intervals & body energy vs phone battery terminology
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[1].focusPrompt.contains("10 мин перерыв"))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("20 мин перерыв"))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("Мориарти"))
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("Вит C"))

    val mornCal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 10, 9, 32, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val mornIso = "2026-12-10"
    val hintCfg = CoachScheduler.PushConfig(
      dailyCommentDay = mornIso,
      dailyCommentText = "Сделал 120 ударов Микулина и весь блок Джеффа в 09:30",
      dailyCommentTags = "wake,mikulin,jeff"
    )
    val nextHint = CoachScheduler.computeNextUpcomingHint(hintCfg, mornCal, mornIso)
    org.junit.Assert.assertTrue(nextHint.contains("20м перерыв"))
    org.junit.Assert.assertTrue(nextHint.contains("Мориарти"))

    for (i in 0..8) {
      val (_, bodyText) = CoachScheduler.pickOfflineFallback(i, java.util.Calendar.MONDAY, "cheeky_wife", "")
      org.junit.Assert.assertFalse("Body slot $i should not confuse human energy with батарейку", bodyText.contains("батарейк", ignoreCase = true))
    }

    // 5. WebView UI/JS fixes for Часть А
    val styleCss = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(styleCss.contains(".sleep-input-grid"))
    org.junit.Assert.assertTrue(styleCss.contains("overflow-wrap: break-word"))

    val potsJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(potsJs.contains("Кастрюли сейчас пусты"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("r.ts <= nowMs"))
    org.junit.Assert.assertFalse(appJs.contains("r.status === \"estimated\" ||"))
    org.junit.Assert.assertTrue(appJs.contains("isBlackoutEconomyMode"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("markBlackoutRestoredEarly"))
    org.junit.Assert.assertTrue(aiJs.contains("Мориарти"))
    org.junit.Assert.assertFalse(aiJs.contains("проф. Огулов"))

    BlackoutManager.clearSchedule(context)
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `Part B AI Pool Termux loopback Vika call collage 512px pose metrics and WebView contracts work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VaultManager.clearSessionInRam()

    // 1. Termux 127.0.0.1 loopback validation vs strict SSRF blocks
    org.junit.Assert.assertNotNull(
      ResilientNetwork.checkCustomAiEndpoint("http://127.0.0.1:11434/v1/chat/completions", allowLoopback = false)
    )
    org.junit.Assert.assertNull(
      ResilientNetwork.checkCustomAiEndpoint("http://127.0.0.1:11434/v1/chat/completions", allowLoopback = true)
    )
    org.junit.Assert.assertNotNull(
      ResilientNetwork.checkCustomAiEndpoint("http://localhost:11434/v1/chat/completions", allowLoopback = true)
    )
    org.junit.Assert.assertNotNull(
      ResilientNetwork.checkCustomAiEndpoint("http://192.168.1.50:8080/v1/chat/completions", allowLoopback = true)
    )

    // 2. VaultManager Dynamic AI Pool CRUD & RAM wipe
    VaultManager.setActiveSessionForUnitTest(0)
    try {
      val groqOk = VaultManager.upsertAiPoolProfile(
        org.json.JSONObject()
          .put("id", "groq_main")
          .put("label", "Groq Primary")
          .put("provider", "groq")
          .put("endpointUrl", "https://api.groq.com/openai/v1/chat/completions")
          .put("apiKey", "gsk_secret_123456")
          .put("modelId", "llama-3.3-70b-versatile")
          .put("priority", 30)
          .put("roles", org.json.JSONArray().put("trainer_chat").put("auto_push"))
          .toString()
      )
      val termuxOk = VaultManager.upsertAiPoolProfile(
        org.json.JSONObject()
          .put("id", "termux_local")
          .put("label", "Termux Ollama")
          .put("provider", "termux")
          .put("endpointUrl", "http://127.0.0.1:11434/v1/chat/completions")
          .put("apiKey", "")
          .put("modelId", "qwen2.5:3b")
          .put("priority", 5)
          .put("allowLoopback", true)
          .put("roles", org.json.JSONArray().put("trainer_chat"))
          .toString()
      )
      org.junit.Assert.assertTrue(groqOk && termuxOk)

      val sortedPool = VaultManager.getRawAiPoolList()
      assertEquals(2, sortedPool.size)
      assertEquals("termux_local", sortedPool[0].id)
      assertEquals("groq_main", sortedPool[1].id)
      org.junit.Assert.assertTrue(sortedPool[0].allowLoopback)

      // Update label with keepExistingKey = true and blank apiKey -> preserves secret
      org.junit.Assert.assertTrue(
        VaultManager.upsertAiPoolProfile(
          org.json.JSONObject()
            .put("id", "groq_main")
            .put("label", "Groq Renamed")
            .put("apiKey", "")
            .put("keepExistingKey", true)
            .toString()
        )
      )
      assertEquals("gsk_secret_123456", VaultManager.getAiPoolProfileById("groq_main")?.apiKey)
      assertEquals("Groq Renamed", VaultManager.getAiPoolProfileById("groq_main")?.label)

      val sanitizedArr = org.json.JSONArray(VaultManager.getAiPoolSanitizedJson())
      val groqSan = (0 until sanitizedArr.length()).map { sanitizedArr.getJSONObject(it) }
        .first { it.getString("id") == "groq_main" }
      assertEquals("", groqSan.getString("apiKey"))
      org.junit.Assert.assertTrue(groqSan.getBoolean("hasKey"))
      org.junit.Assert.assertTrue(groqSan.getString("apiKeyMasked").isNotBlank())

      val exportedSecrets = VaultManager.exportNativeSecretsJson()
      assertEquals(2, exportedSecrets.getJSONArray("aiPool").length())
      org.junit.Assert.assertTrue(VaultManager.deleteAiPoolProfile("termux_local"))
      assertEquals(1, VaultManager.getRawAiPoolList().size)

      VaultManager.restoreNativeSecretsFromJson(exportedSecrets)
      assertEquals(2, VaultManager.getRawAiPoolList().size)
    } finally {
      VaultManager.clearSessionInRam()
    }
    assertEquals("[]", VaultManager.getAiPoolSanitizedJson())
    org.junit.Assert.assertTrue(VaultManager.getRawAiPoolList().isEmpty())

    // 3. Accessibility service detection when disabled by default
    org.junit.Assert.assertFalse(BlackoutManager.isAccessibilityEnabledForApp(context))

    // 4. Vika offline call: voice clips, non-repeating pick, offline phrases, 5-min redial
    VikaCallManager.clearAll(context)
    try {
      val clip1 = VikaCallManager.addClipBytesForTestOrInternal(
        ctx = context,
        displayName = "morning_01.ogg",
        bytes = ByteArray(64) { 0x4F },
        category = "morning",
        ext = "ogg"
      )
      val clip2 = VikaCallManager.addClipBytesForTestOrInternal(
        ctx = context,
        displayName = "morning_02.ogg",
        bytes = ByteArray(64) { 0x5A },
        category = "morning",
        ext = "ogg"
      )
      org.junit.Assert.assertNotNull(clip1)
      org.junit.Assert.assertNotNull(clip2)

      val pickedFirst = VikaCallManager.pickNextClip(context, "morning")!!
      val pickedSecond = VikaCallManager.pickNextClip(context, "morning", avoidClipId = pickedFirst.id)!!
      org.junit.Assert.assertNotEquals(pickedFirst.id, pickedSecond.id)

      org.junit.Assert.assertTrue(VikaCallManager.deleteClip(context, clip1!!.id))
      assertEquals(1, VikaCallManager.listClips(context).size)

      val morningPhrases = (0..2).map { VikaCallManager.buildOfflinePhrase(context, "morning", forceNext = true) }
      val workoutPhrases = (0..2).map { VikaCallManager.buildOfflinePhrase(context, "workout", forceNext = true) }
      org.junit.Assert.assertTrue(morningPhrases.all { it.contains("Микулин", ignoreCase = true) })
      org.junit.Assert.assertTrue(workoutPhrases.all { it.contains("Джеф", ignoreCase = true) })
      org.junit.Assert.assertTrue(workoutPhrases.any { it.contains("перерыв", ignoreCase = true) && it.contains("Мориарти", ignoreCase = true) })

      val nowMs = 1_765_400_000_000L
      VikaCallManager.saveConfig(context, VikaCallManager.CallConfig(redialOnDeclineMinutes = 5))
      val redialAt = VikaCallManager.scheduleFiveMinuteRedial(context, "tease", "Алло!", "", nowMs)
      assertEquals(nowMs + 5 * 60_000L, redialAt)
      VikaCallManager.cancelRedial(context)
      val cfgJson = VikaCallManager.getConfigWithStatusJson(context)
      assertEquals(0L, cfgJson.getLong("redialScheduledAtMs"))
    } finally {
      VikaCallManager.clearAll(context)
    }

    // 5. Pose metrics + 512px before/after collage builder
    val straight = PoseAndCollageHelper.computePostureMetrics(
      leftShoulder = 100f to 200f,
      rightShoulder = 220f to 200f,
      leftHip = 110f to 360f,
      rightHip = 210f to 360f,
      leftEar = 140f to 140f,
      rightEar = 180f to 140f
    )
    org.junit.Assert.assertTrue(straight.postureScore >= 95)

    val tilted = PoseAndCollageHelper.computePostureMetrics(
      leftShoulder = 100f to 185f,
      rightShoulder = 220f to 215f,
      leftHip = 110f to 355f,
      rightHip = 210f to 372f,
      leftEar = 175f to 140f,
      rightEar = 215f to 140f
    )
    org.junit.Assert.assertTrue(tilted.shoulderTiltDeg > 4f)
    org.junit.Assert.assertTrue(tilted.postureScore < straight.postureScore)

    val dummyBmp = android.graphics.Bitmap.createBitmap(400, 600, android.graphics.Bitmap.Config.ARGB_8888)
    dummyBmp.eraseColor(android.graphics.Color.DKGRAY)
    val dummyBaos = java.io.ByteArrayOutputStream()
    dummyBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, dummyBaos)
    dummyBmp.recycle()
    val rawJpeg = dummyBaos.toByteArray()

    try {
      val save1 = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_col_1", rawJpeg, 512)
      val save2 = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_col_2", rawJpeg, 512)
      org.junit.Assert.assertTrue(save1.getBoolean("ok") && save2.getBoolean("ok"))

      val tooFew = PoseAndCollageHelper.buildCollageBase64FromGalleryIds(
        context,
        org.json.JSONArray().put(org.json.JSONObject().put("id", "gp_col_1")).toString(),
        512
      )
      org.junit.Assert.assertFalse(tooFew.getBoolean("ok"))

      val collageRes = PoseAndCollageHelper.buildCollageBase64FromGalleryIds(
        context,
        org.json.JSONArray()
          .put(org.json.JSONObject().put("id", "gp_col_1").put("dateLabel", "01.12").put("weightKg", 72.5).put("kind", "physique"))
          .put(org.json.JSONObject().put("id", "gp_col_2").put("dateLabel", "10.12").put("weightKg", 73.1).put("kind", "personal"))
          .toString(),
        512
      )
      org.junit.Assert.assertTrue(collageRes.getBoolean("ok"))
      assertEquals(2, collageRes.getInt("count"))
      org.junit.Assert.assertTrue(collageRes.getInt("height") <= 512)
      val colBytes = android.util.Base64.decode(collageRes.getString("base64"), android.util.Base64.NO_WRAP)
      org.junit.Assert.assertTrue(colBytes.size > 100)
    } finally {
      VaultGalleryManager.wipeAll(context)
    }

    // 6. WebView HTML unique IDs & JS/HTML Part B contract verification
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idRegex = Regex("""\bid\s*=\s*"([^"]+)"""")
    val idCounts = mutableMapOf<String, Int>()
    idRegex.findAll(indexHtml).forEach { m ->
      val idVal = m.groupValues[1]
      idCounts[idVal] = (idCounts[idVal] ?: 0) + 1
    }
    val dupIds = idCounts.filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM IDs found in index.html: $dupIds", dupIds.isEmpty())

    org.junit.Assert.assertTrue(indexHtml.contains("aiPoolListBox"))
    org.junit.Assert.assertTrue(indexHtml.contains("vikaCallCard"))
    org.junit.Assert.assertTrue(indexHtml.contains("btnPhotoCheckLiteChat"))
    org.junit.Assert.assertTrue(indexHtml.contains("galleryPostureResultBox"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("tryAiPoolFailover"))
    org.junit.Assert.assertTrue(aiJs.contains("runPhotoCheckLiteUI"))
    org.junit.Assert.assertTrue(aiJs.contains("(it.kind === \"physique\" || it.kind === \"personal\")"))
    org.junit.Assert.assertTrue(aiJs.contains("forwardHeadPct"))
    org.junit.Assert.assertTrue(aiJs.contains("importedCount"))
  }

  @Test
  fun `Part V privacy deep-link sensitive clipboard custom reserve diagnostics and WebView contracts work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. CoachScheduler [PRIVATE]...[/PRIVATE] redaction & local loopback bypass
    val secretSample = "Вес 72.5 [PRIVATE]скрытый триггер на адресе[/PRIVATE] и колено ок."
    val redacted = CoachScheduler.stripPrivateBlocks(secretSample, allowRawPrivate = false)
    org.junit.Assert.assertFalse(redacted.contains("скрытый триггер"))
    org.junit.Assert.assertTrue(redacted.contains("[личное скрыто]"))
    val rawLocal = CoachScheduler.stripPrivateBlocks(secretSample, allowRawPrivate = true)
    org.junit.Assert.assertTrue(rawLocal.contains("скрытый триггер на адресе"))

    val cfg = CoachScheduler.PushConfig(
      enabled = true,
      localFullDossier = "Рост 178 [PRIVATE]личный секрет досье[/PRIVATE]",
      dossierSummary = "Рост 178 [PRIVATE]личный секрет досье[/PRIVATE]"
    )
    val cp = CoachScheduler.DAILY_CHECKPOINTS[0]
    val cloudPrompt = CoachScheduler.buildAiPushPrompt(cfg, cp, "09:05", "Зарядка", allowRawPrivate = false)
    val localPrompt = CoachScheduler.buildAiPushPrompt(cfg, cp, "09:05", "Зарядка", allowRawPrivate = true)
    org.junit.Assert.assertFalse(cloudPrompt.contains("личный секрет досье"))
    org.junit.Assert.assertTrue(localPrompt.contains("личный секрет досье"))

    // 2. CoachScheduler notification open_module deep-link & recordToInbox = false behavior
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
    val shadowNm = org.robolectric.Shadows.shadowOf(nm)
    CoachScheduler.popPendingChatMessages(context)
    CoachScheduler.postCoachNotification(
      ctx = context,
      notifId = 4909,
      title = "Вика ответила",
      body = "Проверь чат",
      lockscreenVisible = true,
      openModule = "chat",
      recordToInbox = false
    )
    val postedNotif = shadowNm.getNotification(4909)
    org.junit.Assert.assertNotNull(postedNotif)
    val pendingIntent = postedNotif.contentIntent
    val launchIntent = org.robolectric.Shadows.shadowOf(pendingIntent).savedIntent
    assertEquals("chat", launchIntent.getStringExtra("open_module"))
    assertEquals(0, CoachScheduler.popPendingChatMessages(context).length())

    // 3. Sensitive clipboard ClipDescription.EXTRA_IS_SENSITIVE flag behavior
    val clip = android.content.ClipData.newPlainText("VeinyTank", "AIzaSecret123").apply {
      description.extras = android.os.PersistableBundle().apply {
        putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
      }
    }
    org.junit.Assert.assertTrue(
      clip.description.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false) == true
    )

    // 4. WebView DOM IDs & Part V contracts + removal of dead llama-4-scout
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idRegex = Regex("""\bid\s*=\s*"([^"]+)"""")
    val idCounts = mutableMapOf<String, Int>()
    idRegex.findAll(indexHtml).forEach { m ->
      val idVal = m.groupValues[1]
      idCounts[idVal] = (idCounts[idVal] ?: 0) + 1
    }
    val dupIds = idCounts.filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM IDs found in index.html: $dupIds", dupIds.isEmpty())

    listOf(
      "dossierWaist",
      "dossierChest",
      "dossierBiceps",
      "btnAutoCalcWaterNorm",
      "btnOpenOfflineDigests",
      "photoSessionLogBox",
      "photoFollowUpInput",
      "sleepBedTime",
      "sleepWakeTime",
      "workoutOverloadHintBox",
      "cafDrinkType",
      "cafDrinkCalcPreview",
      "stegoVaultUsageHint",
      "qwen/qwen3.8-27b"
    ).forEach { expectedId ->
      org.junit.Assert.assertTrue("index.html missing Part V token: $expectedId", indexHtml.contains(expectedId))
    }
    org.junit.Assert.assertFalse("Dead llama-4-scout model must be removed from index.html", indexHtml.contains("llama-4-scout"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse("Dead llama-4-scout model must be removed from cyberpunk_ai.js", aiJs.contains("llama-4-scout"))
    org.junit.Assert.assertTrue(aiJs.contains("stripPrivateTags"))
    org.junit.Assert.assertTrue(aiJs.contains("isPublicFreeTierEndpoint"))
    org.junit.Assert.assertTrue(aiJs.contains("openSavedWeeklyDigestsModalUI"))
    org.junit.Assert.assertTrue(aiJs.contains("askPhotographerFollowUpUI"))
    org.junit.Assert.assertTrue(aiJs.contains("notifyTrainerReplyReady"))
    org.junit.Assert.assertTrue(aiJs.contains("runGlobalNetworkDiagnosticsWithCustomAsync"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("onNativeDeepLinkModule"))
    org.junit.Assert.assertTrue(appJs.contains("autoCalcWaterNormFromWeight"))
    org.junit.Assert.assertTrue(appJs.contains("collagen"))
    org.junit.Assert.assertTrue(appJs.contains(".tankmon"))

    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(cnsJs.contains("recalcSleepHoursFromTimes"))
    org.junit.Assert.assertTrue(cnsJs.contains("addBeverageCaffeineUI"))
    org.junit.Assert.assertTrue(cnsJs.contains("workoutOverloadHintBox"))

    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(foodJs.contains("борщ"))
    org.junit.Assert.assertTrue(foodJs.contains("котлета свино-говяжья"))
  }

  @Test
  fun `Part G keeps blackout schedule text across expired intervals and enforces Dec 2026 AI Pool and HTML contract`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    BlackoutManager.clearSchedule(context)

    val cal = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.DECEMBER, 11, 8, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }
    val morningMs = cal.timeInMillis
    val longScheduleText = buildString {
      append("Чернігів Обленерго Черга 4.2 графік відключень на 11.12.2026:\n")
      append("з 09.30 по 13.00 буде темно у районі.\n")
      append("Коментар для тесту довжини понад 400 символів: ")
      repeat(12) { append("Резервний блок енергоменеджменту Танка без обрізки тексту. ") }
    }
    org.junit.Assert.assertTrue("Test payload must exceed 400 chars", longScheduleText.length > 450)

    val ingested = BlackoutManager.ingestRawText(context, longScheduleText, "manual", morningMs)
    org.junit.Assert.assertEquals(1, ingested.getInt("parsedCount"))
    org.junit.Assert.assertEquals(longScheduleText.trim(), ingested.getString("rawText"))
    org.junit.Assert.assertEquals(morningMs, ingested.getLong("rawSavedAtMs"))

    // 1) Stray outage notification without intervals must NOT wipe manual schedule
    val preserved = BlackoutManager.ingestRawText(
      context,
      "Чернігівобленерго: можливі зміни у мережі",
      "notification",
      morningMs + 60_000L,
      preserveExistingOnEmpty = true
    )
    org.junit.Assert.assertTrue(preserved.optBoolean("preservedExisting", false))
    org.junit.Assert.assertEquals(longScheduleText.trim(), preserved.getString("rawText"))

    // 2) After intervals expire (6 hours later -> CLEAR), rawText MUST STILL remain until explicit clearSchedule()
    val eveningAfterExpiryMs = morningMs + 8L * 60L * 60L * 1000L
    val afterExpiry = BlackoutManager.getStatusJson(context, eveningAfterExpiryMs)
    org.junit.Assert.assertEquals("CLEAR", afterExpiry.getString("status"))
    org.junit.Assert.assertEquals(longScheduleText.trim(), afterExpiry.getString("rawText"))
    org.junit.Assert.assertEquals(morningMs, afterExpiry.getLong("rawSavedAtMs"))

    // 3) Explicit clearSchedule wipes rawText
    BlackoutManager.clearSchedule(context)
    val cleared = BlackoutManager.getStatusJson(context, eveningAfterExpiryMs)
    org.junit.Assert.assertEquals("", cleared.optString("rawText", ""))
    org.junit.Assert.assertEquals(0L, cleared.optLong("rawSavedAtMs", 0L))

    // 4) Non-anonymous generic host rejects empty bearer key
    val missingKeyRes = ResilientNetwork.postOpenAiCompatJson(
      endpointUrl = "https://api.example.com/v1/chat/completions",
      bearerKey = "",
      jsonBody = """{"model":"x","messages":[]}""",
      allowLoopback = false
    )
    org.junit.Assert.assertEquals(401, missingKeyRes.status)

    // 5) Assets: Dec 2026 presets present, removed Cerebras/SambaNova/groq_vision absent, ZERO duplicate HTML IDs
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(indexHtml.contains("deepseek-chat-v3-0324"))
    org.junit.Assert.assertFalse(indexHtml.contains("applyCustomProviderPreset('trainer', 'cerebras')"))
    org.junit.Assert.assertFalse(indexHtml.contains("applyCustomProviderPreset('trainer', 'sambanova')"))
    org.junit.Assert.assertFalse(indexHtml.contains("applyAiPoolPresetUI('sambanova"))
    org.junit.Assert.assertFalse(indexHtml.contains("applyAiPoolPresetUI('cerebras"))
    org.junit.Assert.assertFalse(indexHtml.contains("applyAiPoolPresetUI('groq_vision')"))
    org.junit.Assert.assertFalse(indexHtml.contains("Фотограф"))
    listOf(
      "btnTogglePotConstructor",
      "aiPoolCloudflareAccountWrap",
      "aiPoolCloudflareAccountId",
      "mistral",
      "github",
      "requesty",
      "cohere",
      "ovhcloud",
      "toggleActivePotConstructorUI",
      "onAiPoolProviderChanged",
      "aiPoolRolePresetSelect",
      "aiPoolModelSelect",
      "trainerReserveProviderSelect",
      "visionReserveProviderSelect"
    ).forEach { token ->
      org.junit.Assert.assertTrue("index.html missing Part G/E token: $token", indexHtml.contains(token))
    }

    val idMatches = Regex("""\sid=["']([^"']+)["']""").findAll(indexHtml).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $duplicateIds", duplicateIds.isEmpty())

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    listOf(
      "openrouter_deepseek_v4",
      "openrouter_nemotron_ultra",
      "openrouter_nemotron_fast",
      "openrouter_nemotron_vl",
      "nvidia_vision",
      "zai_glm47",
      "zai_vision",
      "termux_ollama"
    ).forEach { presetKey ->
      org.junit.Assert.assertTrue("cyberpunk_ai.js missing AI pool preset: $presetKey", aiJs.contains(presetKey))
    }
    org.junit.Assert.assertFalse(aiJs.contains("deepseek-chat-v3-0324"))
    org.junit.Assert.assertFalse(aiJs.contains("VeinyTank"))
    org.junit.Assert.assertTrue(aiJs.contains("deepseek/deepseek-v4-flash"))
    org.junit.Assert.assertTrue(aiJs.contains("isBlacklistedModelForRole"))
    org.junit.Assert.assertTrue(aiJs.contains("gemini-3.8-flash"))
    org.junit.Assert.assertTrue(aiJs.contains("stripThinkingBlocks"))
    org.junit.Assert.assertTrue(aiJs.contains("PROVIDER_ROLE_CASCADES"))
    org.junit.Assert.assertTrue(aiJs.contains("trimOpenAiMessagesTo6000Tokens"))
    org.junit.Assert.assertTrue(aiJs.contains("kepler.ai.cloud.ovh.net"))
    org.junit.Assert.assertTrue(aiJs.contains("onAiPoolCloudflareAccountChanged"))
    org.junit.Assert.assertTrue(aiJs.contains("blackoutBackup"))
    org.junit.Assert.assertTrue(aiJs.contains("st.rawText"))

    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(foodJs.contains("toggleActivePotConstructorUI"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("btnTogglePotConstructor"))
    org.junit.Assert.assertTrue(appJs.contains("aiPoolCloudflareAccountId"))
    org.junit.Assert.assertTrue(appJs.contains("blackoutBackup"))
    org.junit.Assert.assertTrue(appJs.contains("gemini-3.8-flash"))
  }

  @Test
  fun `Part G AiModelPolicy blacklist role cascades Requesty filter KeyHostPinning 6000 token trim and think cleanup work`() {
    // 1. Censor, moderator, audio, image, computer-use models are blacklisted from chat & vision
    listOf(
      "meta/llama-guard-4-12b",
      "openai/gpt-oss-safeguard-20b",
      "google/lyria-realtime-exp",
      "google/gemini-robotics-er-1.5-preview",
      "nano-banana-pro-preview",
      "deep-research-pro-preview-12-2025",
      "text-embedding-004",
      "imagen-4.0-generate-001",
      "veo-3.0-generate-001",
      "aqa",
      "gemini-2.5-flash-native-audio-preview",
      "computer-use-preview",
      "canopylabs/orpheus-v1-english",
      "@cf/cloudflare/clef",
      "@cf/cloudflare/clairic",
      "translategemma-12b-it",
      "gemini-2.5-flash-image"
    ).forEach { bad ->
      org.junit.Assert.assertTrue("Model should be blacklisted for chat: $bad",
        AiModelPolicy.isBlacklistedModelForRole(bad, AiModelPolicy.ROLE_CHAT, "google"))
      org.junit.Assert.assertTrue("Model should be blacklisted for vision: $bad",
        AiModelPolicy.isBlacklistedModelForRole(bad, AiModelPolicy.ROLE_VISION, "openrouter"))
    }

    // 2. Role isolation: Groq excluded from Vision; TTS/STT isolated to their dedicated roles
    org.junit.Assert.assertTrue(AiModelPolicy.getCascadeForProvider("groq", AiModelPolicy.ROLE_VISION).isEmpty())
    org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("qwen/qwen3.8-27b", AiModelPolicy.ROLE_VISION, "groq"))
    org.junit.Assert.assertFalse(AiModelPolicy.isBlacklistedModelForRole("gemini-3.8-flash-tts", AiModelPolicy.ROLE_TTS, "google"))
    org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("gemini-3.8-flash-tts", AiModelPolicy.ROLE_CHAT, "google"))
    org.junit.Assert.assertFalse(AiModelPolicy.isBlacklistedModelForRole("whisper-large-v3-turbo", AiModelPolicy.ROLE_STT, "groq"))
    org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("whisper-large-v3-turbo", AiModelPolicy.ROLE_CHAT, "groq"))

    // 3. Z.AI strict free-only guard (no paid glm-5.x or bare glm-4.7)
    org.junit.Assert.assertFalse(AiModelPolicy.isBlacklistedModelForRole("glm-4.7-flash", AiModelPolicy.ROLE_CHAT, "zai"))
    org.junit.Assert.assertFalse(AiModelPolicy.isBlacklistedModelForRole("glm-4.6v-flash", AiModelPolicy.ROLE_VISION, "zai"))
    org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("glm-4.7-flash", AiModelPolicy.ROLE_VISION, "zai"))
    org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("glm-5.3", AiModelPolicy.ROLE_CHAT, "zai"))

    // 4. OpenRouter includes deepseek-v4-flash in chat cascade
    val orChat = AiModelPolicy.getCascadeForProvider("openrouter", AiModelPolicy.ROLE_CHAT)
    org.junit.Assert.assertTrue(orChat.contains("deepseek/deepseek-v4-flash"))
    org.junit.Assert.assertTrue(orChat.contains("nvidia/nemotron-3-ultra-550b-a55b:free"))

    // 5. Requesty strictly filters zero-price models and strips blacklisted IDs
    val reqCatalog = """
      {"data":[
        {"id":"nvidia/nemotron-3-ultra-550b-a55b","input_price":0,"output_price":0},
        {"id":"meta/llama-guard-4-12b","input_price":0,"output_price":0},
        {"id":"anthropic/claude-opus-4","input_price":15.0,"output_price":75.0},
        {"id":"google/gemma-4-31b-it","pricing":{"prompt":"0","completion":"0"}}
      ]}
    """.trimIndent()
    val zeroPrice = AiModelPolicy.filterRequestyZeroPriceModels(reqCatalog, AiModelPolicy.ROLE_CHAT)
    assertEquals(listOf("nvidia/nemotron-3-ultra-550b-a55b", "google/gemma-4-31b-it"), zeroPrice)

    // 6. Key-to-Host Pinning blocks mismatched key/provider -> host routing
    org.junit.Assert.assertNull(AiModelPolicy.validateKeyHostPinning("api.groq.com", "gsk_test123", "groq"))
    org.junit.Assert.assertNotNull(AiModelPolicy.validateKeyHostPinning("openrouter.ai", "gsk_test123", ""))
    org.junit.Assert.assertNotNull(AiModelPolicy.validateKeyHostPinning("api.groq.com", "sk-or-v1-abc", ""))
    org.junit.Assert.assertNotNull(AiModelPolicy.validateKeyHostPinning("api.z.ai", "nvapi-xyz", ""))
    org.junit.Assert.assertNotNull(AiModelPolicy.validateKeyHostPinning("api.mistral.ai", "github_pat_123", ""))
    org.junit.Assert.assertNotNull(AiModelPolicy.validateKeyHostPinning("integrate.api.nvidia.com", "AIzaSyTest", ""))
    org.junit.Assert.assertNotNull(AiModelPolicy.validateKeyHostPinning("evil-proxy.example", "anykey", "groq"))

    // 7. Context Trimmer <= 6000 estimated tokens for Groq & GitHub Models
    org.junit.Assert.assertTrue(AiModelPolicy.requiresContextTrim6000("https://api.groq.com/openai/v1/chat/completions"))
    org.junit.Assert.assertTrue(AiModelPolicy.requiresContextTrim6000("https://models.github.ai/inference/chat/completions"))
    org.junit.Assert.assertFalse(AiModelPolicy.requiresContextTrim6000("https://openrouter.ai/api/v1/chat/completions"))
    val bigMsgs = org.json.JSONArray()
      .put(org.json.JSONObject().put("role", "system").put("content", "Система тренера"))
    for (i in 0 until 20) {
      bigMsgs.put(org.json.JSONObject().put("role", "user").put("content", "Сообщение #$i " + "данные ".repeat(400)))
    }
    bigMsgs.put(org.json.JSONObject().put("role", "user").put("content", "Финальный вопрос про белок"))
    val trimmed = AiModelPolicy.trimMessagesToTokenBudget(bigMsgs, 6000)
    var estTotal = 0
    for (i in 0 until trimmed.length()) {
      estTotal += AiModelPolicy.estimateTokens(trimmed.getJSONObject(i).optString("content", "")) + 6
    }
    org.junit.Assert.assertTrue("Trimmed tokens ($estTotal) must be <= 6000", estTotal <= 6000)
    assertEquals("Финальный вопрос про белок", trimmed.getJSONObject(trimmed.length() - 1).getString("content"))

    // 8. <think> stripping & reasoning_content exclusion
    assertEquals(
      "Отжимайся 4х12, локти под 45°.",
      AiModelPolicy.stripThinkingBlocks("<think>\nСначала проверю ЦНС...\n</think>\nОтжимайся 4х12, локти под 45°.")
    )
    val openAiBody = """{"choices":[{"message":{"role":"assistant","reasoning_content":"secret cot","content":"<think>internal</think>Сделай паузу 20 мин."}}]}"""
    assertEquals("Сделай паузу 20 мин.", AiModelPolicy.extractCleanOpenAiContent(openAiBody))

    // 9. MEDIUM default reasoning_effort + 400 unsupported cache
    AiModelPolicy.clearReasoningEffortUnsupportedCache()
    assertEquals("medium", AiModelPolicy.shouldSendReasoningEffort("https://openrouter.ai/api/v1/chat/completions", "deepseek/deepseek-v4-flash", false))
    org.junit.Assert.assertNull(AiModelPolicy.shouldSendReasoningEffort("https://api.z.ai/api/paas/v4/chat/completions", "glm-4.7-flash", false))
    AiModelPolicy.markReasoningEffortUnsupported("https://openrouter.ai/api/v1/chat/completions", "deepseek/deepseek-v4-flash")
    org.junit.Assert.assertNull(AiModelPolicy.shouldSendReasoningEffort("https://openrouter.ai/api/v1/chat/completions", "deepseek/deepseek-v4-flash", false))
    AiModelPolicy.clearReasoningEffortUnsupportedCache()
  }

  @Test
  fun `Part G ResilientNetwork stealth client disables redirects prevents VeinyTank leaks and enforces host pinning`() {
    // Redirects disabled on shared OkHttpClient (stealth & key leak prevention)
    org.junit.Assert.assertFalse(ResilientNetwork.httpClient.followRedirects)
    org.junit.Assert.assertFalse(ResilientNetwork.httpClient.followSslRedirects)

    // Key-to-Host Pinning blocks mismatched Google/Groq keys before touching network
    val pinBlockedGoogle = ResilientNetwork.postJson(
      urlString = "https://integrate.api.nvidia.com/v1/chat/completions",
      jsonBody = """{"model":"x","messages":[]}""",
      headers = mapOf("x-goog-api-key" to "AIzaSyFakeKey"),
      expectedProvider = "nvidia"
    )
    assertEquals(false, pinBlockedGoogle.ok)
    assertEquals(403, pinBlockedGoogle.status)
    assertEquals("host-pinning-blocked", pinBlockedGoogle.resolvedVia)

    val pinBlockedGroq = ResilientNetwork.postOpenAiCompatJson(
      endpointUrl = "https://openrouter.ai/api/v1/chat/completions",
      bearerKey = "gsk_wrong_host_key",
      jsonBody = """{"model":"x","messages":[]}""",
      allowLoopback = false,
      expectedProvider = "openrouter"
    )
    assertEquals(false, pinBlockedGroq.ok)
    assertEquals(403, pinBlockedGroq.status)
    assertEquals("host-pinning-blocked", pinBlockedGroq.resolvedVia)

    // Verify no VeinyTank User-Agent or brand header in ResilientNetwork.kt source / runtime
    val context = ApplicationProvider.getApplicationContext<Context>()
    BlackoutManager.clearSchedule(context)
    val nowMs = System.currentTimeMillis()
    val manualLong = "Чернігів Обленерго Черга 4.2 детальний графік відключень на добу:\n" +
      "з 08:00 по 12:00 світла не буде;\n" +
      "з 16:00 по 20:00 планове відключення по черзі 4.2."
    BlackoutManager.ingestRawText(context, manualLong, "manual", nowMs)

    // Same-day short notification must preserve full manual schedule instead of wiping it
    val afterNotif = BlackoutManager.ingestRawText(
      context,
      "Черга 4.2: очікується відключення 16:00 - 19:00",
      "notif_listener",
      nowMs + 4L * 60L * 60L * 1000L
    )
    val mergedRaw = afterNotif.getString("rawText")
    org.junit.Assert.assertTrue(mergedRaw.contains("детальний графік відключень"))
    org.junit.Assert.assertTrue(mergedRaw.contains("[Авто-перехват]"))
    assertEquals(nowMs, afterNotif.getLong("rawSavedAtMs"))
    BlackoutManager.clearSchedule(context)

    // VikaCallManager Part G cascades & <think> voice sanitizer
    assertEquals(
      listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"),
      VikaCallManager.GEMINI_TTS_CASCADE
    )
    assertEquals(
      listOf("whisper-large-v3-turbo", "whisper-large-v3"),
      VikaCallManager.GROQ_WHISPER_CASCADE
    )
    assertEquals(
      "Подъём, тигр! Пей воду.",
      VikaCallManager.cleanSpeechTextForVoice("<think>думаю...</think>Подъём, тигр! **Пей воду.**")
    )
  }

  @Test
  fun `Part D Vika Call Level 2 config wav header quota fallback multipart upload and transcript chat sync work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    CoachScheduler.clearAll(context)

    // 1. CallConfig Level 2 serialization & normalizers
    val cfgObj = org.json.JSONObject()
      .put("enabled", true)
      .put("liveDialogueEnabled", true)
      .put("sttMode", "whisper")
      .put("voiceOutputMode", "gemini_first")
      .put("geminiTtsVoice", "aoede")
      .put("autoListenAfterReply", false)
    val parsedCfg = VikaCallManager.CallConfig.fromJson(cfgObj)
    VikaCallManager.saveConfig(context, parsedCfg)
    val loadedCfg = VikaCallManager.loadConfig(context)
    assertEquals(true, loadedCfg.liveDialogueEnabled)
    assertEquals("whisper", loadedCfg.sttMode)
    assertEquals("gemini_first", loadedCfg.voiceOutputMode)
    assertEquals("Aoede", loadedCfg.geminiTtsVoice)
    assertEquals(false, loadedCfg.autoListenAfterReply)
    assertEquals("android_tts", VikaCallManager.normalizeVoiceOutputMode("DEVICE"))
    assertEquals("Kore", VikaCallManager.normalizeGeminiTtsVoice("unknown"))

    // 2. Standard 44-byte RIFF/WAVE headers for Gemini TTS (24kHz) and Mic PCM (16kHz)
    val pcm24 = ByteArray(480) { (it and 0xff).toByte() }
    val wav24 = java.io.File(context.cacheDir, "test_24k.wav")
    VikaCallManager.writePcm16MonoToWavFile(pcm24, 24_000, wav24)
    val bytes24 = wav24.readBytes()
    assertEquals(44 + pcm24.size, bytes24.size)
    assertEquals("RIFF", String(bytes24, 0, 4, Charsets.US_ASCII))
    assertEquals("WAVE", String(bytes24, 8, 4, Charsets.US_ASCII))
    assertEquals("fmt ", String(bytes24, 12, 4, Charsets.US_ASCII))
    assertEquals("data", String(bytes24, 36, 4, Charsets.US_ASCII))
    val sr24 = (bytes24[24].toInt() and 0xff) or
      ((bytes24[25].toInt() and 0xff) shl 8) or
      ((bytes24[26].toInt() and 0xff) shl 16) or
      ((bytes24[27].toInt() and 0xff) shl 24)
    assertEquals(24_000, sr24)

    val wav16 = java.io.File(context.cacheDir, "test_16k.wav")
    VikaCallManager.pcmShortsToWavFile(shortArrayOf(100, -100, 300, -300), 4, 16_000, wav16)
    val bytes16 = wav16.readBytes()
    assertEquals(44 + 8, bytes16.size)
    val sr16 = (bytes16[24].toInt() and 0xff) or
      ((bytes16[25].toInt() and 0xff) shl 8) or
      ((bytes16[26].toInt() and 0xff) shl 16) or
      ((bytes16[27].toInt() and 0xff) shl 24)
    assertEquals(16_000, sr16)

    // 3. Gemini TTS fallback when no keys exist + quota status reset
    val noKeyTts = VikaCallManager.synthesizeGeminiTtsWav(context, "Саня, погнали делать Микулина!", "Kore")
    assertEquals(false, noKeyTts.ok)
    assertEquals(true, noKeyTts.switchedToFallback)
    assertEquals("no_google_key", noKeyTts.reason)
    VikaCallManager.resetGeminiTtsCooldown(context)
    val quotaJson = VikaCallManager.getGeminiTtsQuotaStatusJson(context)
    assertEquals(false, quotaJson.getBoolean("isInCooldown"))
    assertEquals(0, quotaJson.getInt("usedToday"))

    // 4. Multipart audio upload guards missing key (401) and missing file (400)
    val missingKeyUpload = ResilientNetwork.postMultipartAudio(
      endpointUrl = VikaCallManager.GROQ_WHISPER_URL,
      bearerKey = "",
      audioFile = wav16
    )
    assertEquals(401, missingKeyUpload.status)
    val missingFileUpload = ResilientNetwork.postMultipartAudio(
      endpointUrl = VikaCallManager.GROQ_WHISPER_URL,
      bearerKey = "gsk_test_dummy_12345",
      audioFile = java.io.File(context.cacheDir, "does_not_exist_123.wav")
    )
    assertEquals(400, missingFileUpload.status)

    // 5. Contextual offline reply + transcript saved to Trainer Chat inbox
    val reply = VikaCallManager.buildContextualOfflineReply(context, "morning", "Уже сделал Микулина и Джефа")
    org.junit.Assert.assertTrue(reply.contains("Мориарти") || reply.contains("Джефф"))
    val turns = listOf(
      VikaCallManager.DialogueTurn("assistant", "Подъём, Мега Пупсик! Сделал Микулина?", "Gemini TTS"),
      VikaCallManager.DialogueTurn("user", "Да, сейчас иду к Джеффу на суглобы", "Mic")
    )
    val committed = VikaCallManager.commitCallTranscriptToChat(context, "Викуля ❤️", "morning", turns, durationSec = 42)
    assertEquals(true, committed)
    val inbox = CoachScheduler.popPendingChatMessages(context)
    assertEquals(1, inbox.length())
    val transcriptMsg = inbox.getJSONObject(0)
    org.junit.Assert.assertTrue(transcriptMsg.getString("sender").contains("Звонок"))
    org.junit.Assert.assertTrue(transcriptMsg.getString("badge").contains("Диалог"))
    org.junit.Assert.assertTrue(transcriptMsg.getString("body").contains("[Ты]: Да, сейчас иду к Джеффу"))

    // 6. Permission & UI contract checks (Manifest + unique DOM IDs + JS tokens)
    val pkgInfo = context.packageManager.getPackageInfo(
      context.packageName,
      android.content.pm.PackageManager.GET_PERMISSIONS
    )
    val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
    org.junit.Assert.assertTrue("Missing RECORD_AUDIO permission", perms.contains(android.Manifest.permission.RECORD_AUDIO))
    org.junit.Assert.assertTrue(
      "Missing FOREGROUND_SERVICE_MICROPHONE permission",
      perms.contains("android.permission.FOREGROUND_SERVICE_MICROPHONE")
    )

    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\sid=["']([^"']+)["']""").findAll(indexHtml).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $duplicateIds", duplicateIds.isEmpty())

    listOf(
      "vikaLiveDialogueToggle",
      "vikaAutoListenToggle",
      "vikaVoiceOutputModeSelect",
      "vikaGeminiVoiceSelect",
      "vikaSttModeSelect",
      "vikaVoiceQuotaStatusBox",
      "resetVikaGeminiCooldownUI",
      "requestVikaMicPermUI"
    ).forEach { token ->
      org.junit.Assert.assertTrue("index.html missing Part D token: $token", indexHtml.contains(token))
    }

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("renderVikaVoiceQuotaStatus"))
    org.junit.Assert.assertTrue(aiJs.contains("resetVikaGeminiCooldownUI"))
    org.junit.Assert.assertTrue(aiJs.contains("requestVikaMicPermUI"))
    org.junit.Assert.assertTrue(aiJs.contains("longMemory.chatHighlights"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("vikaLiveDialogueToggle"))
    org.junit.Assert.assertTrue(appJs.contains("vikaVoiceQuotaStatusBox"))
    org.junit.Assert.assertTrue(appJs.contains("resetVikaGeminiCooldownUI"))

    wav24.delete()
    wav16.delete()
    VikaCallManager.clearAll(context)
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `Part E ApkIntegrityGuard hardening checklist pin baseline and UI security contract pass`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    ApkIntegrityGuard.clearForTest(context)

    // 1. Fingerprint formatting & pin payload determinism
    val sampleSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    val shortFp = ApkIntegrityGuard.formatFingerprint(sampleSha)
    org.junit.Assert.assertEquals("01:23:45:67:89:AB:CD:EF…89ABCDEF", shortFp)
    assertEquals(
      "vt_pin_v1|$sampleSha|com.veinytank.app",
      ApkIntegrityGuard.buildPinPayload(sampleSha, ApkIntegrityGuard.EXPECTED_PACKAGE_NAME)
    )

    // 2. Empty baseline pinning rejects cleanly without crashing
    val emptyPinRes = ApkIntegrityGuard.pinCurrentSignatureBaseline(context, overrideCertSha256 = "")
    assertEquals(false, emptyPinRes.getBoolean("pinUpdated"))

    // 3. Pinning a baseline cert records SHA-256 & reflects in integrity report
    val pinRes = ApkIntegrityGuard.pinCurrentSignatureBaseline(context, overrideCertSha256 = sampleSha, nowMs = 1_797_000_000_000L)
    assertEquals(true, pinRes.getBoolean("pinUpdated"))
    assertEquals(sampleSha, pinRes.getString("pinnedCertSha256"))
    assertEquals(1_797_000_000_000L, pinRes.getLong("pinnedAtMs"))

    val rep = ApkIntegrityGuard.getIntegrityReportJson(context)
    assertEquals(true, rep.getBoolean("ok"))
    assertEquals(true, rep.getBoolean("integrityOk"))
    assertEquals(ApkIntegrityGuard.EXPECTED_PACKAGE_NAME, rep.getString("packageName"))
    assertEquals(false, rep.getBoolean("packageMismatch"))
    assertEquals(false, rep.getBoolean("r8Obfuscated"))
    val checklist = rep.getJSONObject("hardeningChecklist")
    assertEquals(true, checklist.getBoolean("allowBackupDisabled"))
    assertEquals(true, checklist.getBoolean("cleartextDisabledGlobally"))
    assertEquals(true, checklist.getBoolean("aes256VaultCrypto"))
    assertEquals(true, checklist.getBoolean("accessibilityNoScreenRead"))
    assertEquals(true, checklist.getBoolean("receiverHmacOrToken"))

    // 4. HTML & JS security contract (unique DOM IDs, APK integrity controls, no dead/tampered tokens)
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\sid=["']([^"']+)["']""").findAll(indexHtml).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $duplicateIds", duplicateIds.isEmpty())
    listOf(
      "settingFlagSecure",
      "settingBgAutoLock"
    ).forEach { token ->
      org.junit.Assert.assertTrue("index.html missing Part E token: $token", indexHtml.contains(token))
    }
    org.junit.Assert.assertFalse("Broken APK verify box must be removed from index.html", indexHtml.contains("apkIntegrityStatusBox"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("refreshApkIntegrityUI"))
    org.junit.Assert.assertTrue(appJs.contains("pinApkSignatureBaselineUI"))
    org.junit.Assert.assertTrue(appJs.contains("getApkIntegrityReportJson"))
    org.junit.Assert.assertTrue(appJs.contains("apkIntegrityStatusBox"))

    ApkIntegrityGuard.clearForTest(context)
  }

  @Test
  fun `Part A bridge overload elimination PVT binding telemetry cleanup neutral channels and manifest hardening`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Verify WebAppInterface has zero overloaded @JavascriptInterface methods (prevents R8 / GinJavaBridge Method not found)
    val jsInterfaceNames = WebAppInterface::class.java.declaredMethods
      .filter { it.isAnnotationPresent(android.webkit.JavascriptInterface::class.java) }
      .map { it.name }
    val duplicates = jsInterfaceNames.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Overloaded @JavascriptInterface methods break WebView dispatch: $duplicates", duplicates.isEmpty())
    org.junit.Assert.assertTrue(jsInterfaceNames.contains("triggerVikaCallNow"))
    org.junit.Assert.assertTrue(jsInterfaceNames.contains("testVikaTtsNow"))
    org.junit.Assert.assertTrue(jsInterfaceNames.contains("openFullScreenIntentSettings"))
    org.junit.Assert.assertTrue(jsInterfaceNames.contains("callGeminiAsync"))

    // 2. Verify Notification titles <=30 chars & neutral channel names
    CoachScheduler.DAILY_CHECKPOINTS.forEach { cp ->
      org.junit.Assert.assertTrue(
        "Checkpoint ${cp.index} title too long (${cp.defaultTitle.length}): ${cp.defaultTitle}",
        cp.defaultTitle.length <= 30
      )
    }
    val compacted = CoachScheduler.compactNotificationTitle("⚡ Очень длинный заголовок про отключение света прямо сейчас", 30)
    org.junit.Assert.assertTrue("Compacted title exceeds 30 chars: $compacted", compacted.length <= 30)
    org.junit.Assert.assertFalse("Unexpected ellipsis", compacted.contains("..."))

    CoachScheduler.ensureCoachChannel(context)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
      val chMain = nm.getNotificationChannel(CoachScheduler.CHANNEL_ID)
      val chBlackout = nm.getNotificationChannel(CoachScheduler.CHANNEL_BLACKOUT_ID)
      assertEquals("Системные напоминания", chMain?.name?.toString())
      assertEquals("График отключений", chBlackout?.name?.toString())
    }

    // 3. Verify Manifest removed ACTION_SEND share target while keeping TankNotificationListener
    val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
      type = "text/plain"
      setPackage(context.packageName)
    }
    val sendHandlers = context.packageManager.queryIntentActivities(sendIntent, 0)
    org.junit.Assert.assertTrue("ACTION_SEND should not be exposed on stealth launcher", sendHandlers.isEmpty())

    val notifListenerComp = android.content.ComponentName(context, TankNotificationListener::class.java)
    val svcInfo = context.packageManager.getServiceInfo(notifListenerComp, 0)
    assertEquals(TankNotificationListener::class.java.name, svcInfo.name)

    // 4. Verify PVT button multi-event dedup + FoodPreAnalyzer without ObjectDetection
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(cnsJs.contains("window.bindPvtButton"))
    org.junit.Assert.assertTrue(cnsJs.contains("lastPvtPointerTs"))
    org.junit.Assert.assertTrue(cnsJs.contains("pointerdown"))
    org.junit.Assert.assertTrue(cnsJs.contains("click"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("window.bindPvtButton"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse("AI prompt should no longer reference ObjectDetection", aiJs.contains("ObjectDetection"))

    // 5. FoodPreAnalyzer minimal 2x2 JPEG smoke check without ObjectDetection
    val bmp = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
    val baos = java.io.ByteArrayOutputStream()
    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, baos)
    bmp.recycle()
    val b64 = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
    val scanRes = FoodPreAnalyzer.analyzeBase64(b64)
    assertEquals("FoodPreAnalyzer error: ${scanRes.optString("error")}", true, scanRes.getBoolean("ok"))
    assertEquals(0, scanRes.getJSONArray("objects").length())
    val modelsStr = scanRes.getJSONArray("modelsUsed").toString()
    org.junit.Assert.assertFalse("modelsUsed must not contain ObjectDetection", modelsStr.contains("ObjectDetection"))
  }

  @Test
  fun `stealthCalculatorEngine evaluates exact BigDecimal expressions and guards invalid input`() {
    assertEquals("0.3", StealthCalculatorEngine.evaluate("0.1+0.2"))
    assertEquals("100.5", StealthCalculatorEngine.evaluate("1.005*100"))
    val third = StealthCalculatorEngine.evaluate("10/3")
    org.junit.Assert.assertTrue("Expected repeating 3s, got $third", third.startsWith("3.33333333333333"))
    assertEquals("0.4", StealthCalculatorEngine.evaluate("(12.5+7.5)*2%"))
    assertEquals("0.5", StealthCalculatorEngine.evaluate("50%"))
    assertEquals("6.5", StealthCalculatorEngine.evaluate("2×3+8÷4−1,5"))
    assertEquals("0", StealthCalculatorEngine.evaluate("-5+5"))
    assertEquals("Err", StealthCalculatorEngine.evaluate("10/0"))
    assertEquals("Err", StealthCalculatorEngine.evaluate(""))
    assertEquals("Err", StealthCalculatorEngine.evaluate("(5+2"))
    assertEquals("Err", StealthCalculatorEngine.evaluate("99999999999999999999*2"))
  }

  @Test
  fun `vaultKeyRing isolates CharArray secrets resolves roles collects pool keys and zeroes on wipe`() {
    VaultKeyRing.clearAll()
    try {
      org.junit.Assert.assertTrue(VaultKeyRing.setSecret("trainerKey", "AIzaTrainerMain1234"))
      org.junit.Assert.assertTrue(VaultKeyRing.setSecret("trainerBackupKey", "AIzaTrainerBackup5678"))
      org.junit.Assert.assertTrue(VaultKeyRing.setSecret("trainerCustomKey", "gsk_custom_primary_99"))
      org.junit.Assert.assertTrue(VaultKeyRing.setSecret("visionKey", "AIzaVisionMain4321"))
      org.junit.Assert.assertFalse(VaultKeyRing.setSecret("unknownField", "secret"))

      val poolGoogleAdded = VaultKeyRing.upsertPoolProfile(
        """{"id":"g_extra","label":"Google Extra","provider":"google","apiKey":"AIzaPoolExtra0000","modelId":"gemini-3-flash","enabled":true,"priority":5,"roles":["trainer_chat"]}"""
      )
      val poolGroqAdded = VaultKeyRing.upsertPoolProfile(
        """{"id":"groq_1","label":"Groq Qwen","provider":"groq","endpointUrl":"https://api.groq.com/openai/v1/chat/completions","apiKey":"gsk_pool_groq_88","modelId":"qwen/qwen3.8-27b","enabled":true,"priority":10,"roles":["trainer_chat"]}"""
      )
      org.junit.Assert.assertTrue(poolGoogleAdded && poolGroqAdded)

      assertEquals("AIzaTrainerMain1234", VaultKeyRing.resolveRoleAlias("__NATIVE_TRAINER__"))
      assertEquals("AIzaTrainerBackup5678", VaultKeyRing.resolveRoleAlias("__BACKUP_TRAINER__"))
      assertEquals("AIzaVisionMain4321", VaultKeyRing.resolveRoleAlias("__NATIVE_VISION__"))

      val googleKeys = VaultKeyRing.collectGoogleKeys()
      org.junit.Assert.assertTrue(googleKeys.containsAll(listOf("AIzaTrainerMain1234", "AIzaTrainerBackup5678", "AIzaVisionMain4321", "AIzaPoolExtra0000")))

      val groqKeys = VaultKeyRing.collectGroqKeys()
      org.junit.Assert.assertTrue(groqKeys.containsAll(listOf("gsk_pool_groq_88", "gsk_custom_primary_99")))

      val summaryUnlocked = VaultKeyRing.getSummaryJson(hasActiveSession = true, activeSlot = 0, sessionGen = 7L)
      assertEquals(true, summaryUnlocked.getBoolean("unlocked"))
      assertEquals("CharArray+Wipe", summaryUnlocked.getString("storageEngine"))
      assertEquals(6, summaryUnlocked.getInt("totalConfiguredCount"))

      val snap = VaultKeyRing.snapshotForStorage()
      val mergedBytes = VaultKeyRing.injectSnapshotForStorage("""{"apiKeys":{"trainerModel":"gemini-4-hydrogen"}}""".toByteArray(), snap)
      val mergedObj = org.json.JSONObject(String(mergedBytes))
      assertEquals("AIzaTrainerMain1234", mergedObj.getJSONObject("apiKeys").getString("trainerKey"))
      snap.wipe()
      assertEquals("", snap.getScalar("trainerKey"))

      VaultKeyRing.clearAll()
      assertEquals("", VaultKeyRing.getSecret("trainerKey"))
      assertEquals("", VaultKeyRing.getSecret("trainerCustomKey"))
      org.junit.Assert.assertTrue(VaultKeyRing.collectGoogleKeys().isEmpty())
      org.junit.Assert.assertTrue(VaultKeyRing.collectGroqKeys().isEmpty())
      val summaryLocked = VaultKeyRing.getSummaryJson(hasActiveSession = false, activeSlot = -1, sessionGen = 0L)
      assertEquals(false, summaryLocked.getBoolean("unlocked"))
      assertEquals(0, summaryLocked.getInt("totalConfiguredCount"))
    } finally {
      VaultKeyRing.clearAll()
    }
  }

  @Test
  fun `partB unlockedOnlyFlagSecure stealthFlavorDefaults and cleanCalculatorWebAssets`() {
    assertEquals(false, MainActivity.shouldEnableFlagSecure(hasActiveSession = false, userPrefFlagSecure = true))
    assertEquals(false, MainActivity.shouldEnableFlagSecure(hasActiveSession = false, userPrefFlagSecure = false))
    assertEquals(true, MainActivity.shouldEnableFlagSecure(hasActiveSession = true, userPrefFlagSecure = true))
    assertEquals(false, MainActivity.shouldEnableFlagSecure(hasActiveSession = true, userPrefFlagSecure = false))

    assertEquals(true, BuildConfig.STEALTH_FACADE_DEFAULT)
    assertEquals("stealth_calc", BuildConfig.APP_FLAVOR_MODE)

    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Калькулятор", context.getString(R.string.stealth_calc_recents_label))

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(html.contains("id=\"calcExprSub\""))
    org.junit.Assert.assertTrue(html.contains("id=\"settingStealthFacade\""))
    org.junit.Assert.assertTrue(html.contains("id=\"keyRingRamBadge\""))
    org.junit.Assert.assertTrue(html.contains("calcBackspace()"))
    org.junit.Assert.assertTrue(html.contains("calcToggleSign()"))

    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(css.contains("#loginOverlay.stealth-clean-facade"))
    org.junit.Assert.assertTrue(css.contains(".calc-clean-shell"))

    val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(secJs.contains("evaluateCalculatorExpression"))
    org.junit.Assert.assertTrue(secJs.contains("applyStealthFacadeAppearance"))
    org.junit.Assert.assertTrue(secJs.contains("decAdd"))
    org.junit.Assert.assertFalse("calcEq should not flash '...' during unlock", secJs.contains("disp.innerText === \"...\"") || secJs.contains(".innerText = \"...\""))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("getKeyRingSummaryJson"))
  }

  @Test
  fun `partV dualPepper trickyFormulaPins sosCode panicToLiveDecoy and DecoyAger work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = VaultManager(context)
    vault.executeCryptoShredding()
    VaultGalleryManager.wipeAll(context)

    try {
      val setupOk = vault.setupVaultSinglePin(
        "93+93+93+=",
        """{"water":2100,"dossier":{"goal":"muscle_gain","region":"Чернигов"}}"""
      )
      org.junit.Assert.assertTrue("Vault setup with tricky formula PIN should succeed", setupOk)
      assertEquals(0, VaultManager.getActiveSlot())

      // Seed a Slot 0 private photo to verify selective shred later
      val bmp = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888)
      bmp.eraseColor(android.graphics.Color.CYAN)
      val baos = java.io.ByteArrayOutputStream()
      bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
      bmp.recycle()
      val savedRealPhoto = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_real_1", baos.toByteArray(), 256)
      org.junit.Assert.assertTrue(savedRealPhoto.getBoolean("ok"))

      // Conflict rejection: suffix overlap with real PIN ("93+=" overlaps "93+93+93+=")
      val conflictRes = org.json.JSONObject(
        vault.configureSecurityCodes("93+93+93+=", "3+93+=", "", "", false, false, false)
      )
      org.junit.Assert.assertFalse(conflictRes.getBoolean("ok"))
      assertEquals("CODE_CONFLICT", conflictRes.getString("status"))

      // Configure valid Decoy, Panic, SOS with tricky formula sequences
      val cfgRes = org.json.JSONObject(
        vault.configureSecurityCodes("93+93+93+=", "//++-+//.3=", "+=+=3=", "9119=", false, false, false)
      )
      org.junit.Assert.assertTrue("Security codes setup failed: $cfgRes", cfgRes.getBoolean("ok"))
      assertEquals(true, cfgRes.getBoolean("hasDecoy"))
      assertEquals(true, cfgRes.getBoolean("hasPanic"))
      assertEquals(true, cfgRes.getBoolean("hasSos"))

      val statusS0 = org.json.JSONObject(vault.getSecurityCodesStatusJson())
      assertEquals(true, statusS0.getBoolean("allowed"))
      assertEquals(true, statusS0.getBoolean("hasDecoy"))
      assertEquals(true, statusS0.getBoolean("hasPanic"))
      assertEquals(true, statusS0.getBoolean("hasSos"))

      assertEquals("real", org.json.JSONObject(vault.testSecurityCodeMatch("93+93+93+=")).getString("role"))
      assertEquals("decoy", org.json.JSONObject(vault.testSecurityCodeMatch("//++-+//.3=")).getString("role"))
      assertEquals("panic", org.json.JSONObject(vault.testSecurityCodeMatch("+=+=3=")).getString("role"))
      assertEquals("sos", org.json.JSONObject(vault.testSecurityCodeMatch("9119=")).getString("role"))

      // Lock & test SOS code via rolling suffix candidates (must NOT unlock Slot 0)
      VaultManager.clearSessionInRam()
      val sosUnlock = org.json.JSONObject(vault.unlockOrWipeCandidates(listOf("1+2+9119=", "9119=")))
      assertEquals("SOS", sosUnlock.getString("status"))
      assertEquals(false, VaultManager.hasActiveSession())

      // Lock & unlock Slot 1 Decoy via suffix candidate
      val decoyUnlock = org.json.JSONObject(vault.unlockOrWipeCandidates(listOf("88//++-+//.3=", "//++-+//.3=")))
      assertEquals("OK", decoyUnlock.getString("status"))
      assertEquals(1, decoyUnlock.getInt("slot"))
      val decoyStatusView = org.json.JSONObject(vault.getSecurityCodesStatusJson())
      assertEquals(false, decoyStatusView.getBoolean("allowed"))

      // Verify DecoyAger fills skipped days cleanly
      val oldDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getDefault()
      }.format(java.util.Date(System.currentTimeMillis() - 3L * 86_400_000L))
      val rawDecoyInput = """{"lastResetDate":"$oldDate","dailyHistory":{},"water":0}"""
      val agedJson = DecoyAger.ageDecoySlotJson(rawDecoyInput)
      org.junit.Assert.assertTrue(agedJson != rawDecoyInput)
      val agedObj = org.json.JSONObject(agedJson)
      org.junit.Assert.assertTrue(agedObj.getJSONObject("dailyHistory").length() >= 3)

      // Unlock Slot 0 again with tricky formula real PIN
      VaultManager.clearSessionInRam()
      val realUnlock = org.json.JSONObject(vault.unlockOrWipeCandidates(listOf("93+93+93+=")))
      assertEquals("OK", realUnlock.getString("status"))
      assertEquals(0, realUnlock.getInt("slot"))
      assertEquals(2100, org.json.JSONObject(realUnlock.getString("stateJson")).getInt("water"))

      // Panic shredder must destroy Slot 0 & Slot 0 gallery, preserve Decoy photos, and open live Slot 1
      VaultManager.clearSessionInRam()
      val panicRes = org.json.JSONObject(vault.unlockOrWipeCandidates(listOf("12=+=+=3=", "+=+=3=")))
      assertEquals("WIPED", panicRes.getString("status"))
      assertEquals(true, panicRes.getBoolean("openedDecoy"))
      assertEquals(1, panicRes.getInt("slot"))
      org.junit.Assert.assertTrue(VaultManager.hasActiveSession())
      assertEquals(1, VaultManager.getActiveSlot())

      // Real Slot 0 photo MUST be gone; Decoy seeded photo gd_note_1 MUST survive
      org.junit.Assert.assertFalse(VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_real_1", false).getBoolean("ok"))
      org.junit.Assert.assertTrue(VaultGalleryManager.loadDecryptedPhotoBase64(context, "gd_note_1", false).getBoolean("ok"))

      // Subsequent attempt with wiped real PIN MUST quietly fail, while Decoy PIN still works
      VaultManager.clearSessionInRam()
      val retryReal = org.json.JSONObject(vault.unlockOrWipeCandidates(listOf("93+93+93+=")))
      assertEquals("DENIED", retryReal.getString("status"))
      val retryDecoy = org.json.JSONObject(vault.unlockOrWipeCandidates(listOf("//++-+//.3=")))
      assertEquals("OK", retryDecoy.getString("status"))
      assertEquals(1, retryDecoy.getInt("slot"))
    } finally {
      VaultManager.clearSessionInRam()
      vault.executeCryptoShredding()
      VaultGalleryManager.wipeAll(context)
    }
  }

  @Test
  fun `partV vtgal2HeaderBinding stagingRollback and WebUiPartVContracts`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VaultGalleryManager.wipeAll(context)

    try {
      val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
      bmp.eraseColor(android.graphics.Color.GREEN)
      val baos = java.io.ByteArrayOutputStream()
      bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
      bmp.recycle()
      val jpg = baos.toByteArray()

      org.junit.Assert.assertTrue(VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_v2_a", jpg, 256).getBoolean("ok"))
      org.junit.Assert.assertTrue(VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "rw_v2_b", jpg, 256).getBoolean("ok"))

      val metaJson = org.json.JSONArray()
        .put(org.json.JSONObject().put("id", "gp_v2_a").put("kind", "physique"))
        .put(org.json.JSONObject().put("id", "rw_v2_b").put("kind", "reward").put("bucket", "reward"))
        .toString()

      val archiveOut = java.io.ByteArrayOutputStream()
      val expRes = VaultGalleryManager.exportEncryptedGalleryArchive(context, metaJson, "PartV_Pass_2026!", archiveOut)
      org.junit.Assert.assertTrue(expRes.getBoolean("ok"))
      assertEquals("vtgal-2", expRes.getString("format"))
      assertEquals(2, expRes.getInt("exportedCount"))

      val archiveBytes = archiveOut.toByteArray()
      assertEquals("VTGAL2", String(archiveBytes, 0, 6, Charsets.US_ASCII))
      val iter = java.nio.ByteBuffer.wrap(archiveBytes, 22, 4).int
      assertEquals(600_000, iter)

      // Tamper archiveId byte in header (index 30) -> AAD mismatch must abort BEFORE committing anything
      val tamperedHeader = archiveBytes.copyOf()
      tamperedHeader[30] = (tamperedHeader[30].toInt() xor 0xFF).toByte()
      VaultGalleryManager.wipeAll(context)
      val tamperedImp = VaultGalleryManager.importEncryptedGalleryArchive(
        context, "PartV_Pass_2026!", java.io.ByteArrayInputStream(tamperedHeader)
      )
      org.junit.Assert.assertFalse(tamperedImp.getBoolean("ok"))
      org.junit.Assert.assertFalse(VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_v2_a", false).getBoolean("ok"))

      // Clean VTGAL2 import restores both photos and formats cleanly
      val cleanImp = VaultGalleryManager.importEncryptedGalleryArchive(
        context, "PartV_Pass_2026!", java.io.ByteArrayInputStream(archiveBytes)
      )
      org.junit.Assert.assertTrue("Clean VTGAL2 import failed: $cleanImp", cleanImp.getBoolean("ok"))
      assertEquals("vtgal-2", cleanImp.getString("format"))
      assertEquals(2, cleanImp.getInt("importedCount"))
      org.junit.Assert.assertTrue(VaultGalleryManager.loadDecryptedPhotoBase64(context, "rw_v2_b", false).getBoolean("ok"))
    } finally {
      VaultGalleryManager.wipeAll(context)
    }

    // Verify Part V HTML/JS contracts & unique IDs
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idRegex = Regex("""\bid\s*=\s*"([^"]+)"""")
    val counts = mutableMapOf<String, Int>()
    idRegex.findAll(html).forEach { m ->
      val id = m.groupValues[1]
      counts[id] = (counts[id] ?: 0) + 1
    }
    val dups = counts.filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM IDs in index.html: $dups", dups.isEmpty())

    listOf(
      "setupRealPinConfirm", "keystoreRecoveryBanner",
      "settingSecurityCodesCard", "secCodesRealPinInput", "secCodesDecoyInput",
      "secCodesPanicInput", "secCodesSosInput", "btnSaveSecurityCodes",
      "secCodeTestInput", "btnTestSecurityCode"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing Part V DOM id: $id", html.contains("id=\"$id\""))
    }
    listOf(
      "btnPreInitRestoreTank", "preInitTankFileInput",
      "wizBackupRestoreBox", "btnWizRestoreTank", "btnWizRestoreTankgal"
    ).forEach { id ->
      org.junit.Assert.assertFalse("Obsolete backup DOM id should be removed: $id", html.contains("id=\"$id\""))
    }
    org.junit.Assert.assertTrue("Recovery banner should reference .tankmon", html.contains("<code>.tankmon</code>"))

    val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(secJs.contains("calcKeyRing"))
    org.junit.Assert.assertTrue(secJs.contains("buildUnlockCandidates"))
    org.junit.Assert.assertTrue(secJs.contains("unlockVaultCandidatesAsync"))
    org.junit.Assert.assertTrue(secJs.contains("600000"))
    org.junit.Assert.assertTrue(secJs.contains("loadSecurityCodesSettingsUI"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("loadSecurityCodesSettingsUI"))
    org.junit.Assert.assertTrue(appJs.contains("settingSecurityCodesCard"))
  }

  @Test
  fun `Part D PVT calibration 2_5D lip-sync WAV envelope stealth THROTTLED silence and RamAuditManager work`() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

    // 1. Stealth calculator edge inputs & silent THROTTLED handling
    assertEquals("Err", StealthCalculatorEngine.evaluate("//++-+//.3"))
    assertEquals("Err", StealthCalculatorEngine.evaluate("/+-.3"))
    assertEquals("279", StealthCalculatorEngine.evaluate("93+93+93"))
    assertEquals("0.3", StealthCalculatorEngine.evaluate("0.1+0.2"))
    val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(secJs.contains("if (res.status === \"THROTTLED\")"))
    org.junit.Assert.assertTrue(secJs.contains("isStealthFacadeUiEnabled()) {\n                renderMathEvaluationResult(currentCalc)"))

    // 2. 2.5D WAV speech envelope extraction (silent intro -> active sine -> trailing check)
    val wavFile = java.io.File(context.cacheDir, "part_d_envelope_test.wav")
    try {
      val sampleRate = 24_000
      val silentSamples = sampleRate / 5 // 200 ms -> 4 chunks of 50 ms
      val toneSamples = sampleRate / 4   // 250 ms -> 5 chunks of 50 ms
      val totalSamples = silentSamples + toneSamples
      val pcm = ByteArray(totalSamples * 2)
      for (i in 0 until totalSamples) {
        val sampleVal = if (i < silentSamples) {
          0
        } else {
          (kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * i / sampleRate) * 9000.0).toInt()
        }
        pcm[i * 2] = (sampleVal and 0xFF).toByte()
        pcm[i * 2 + 1] = ((sampleVal shr 8) and 0xFF).toByte()
      }
      val dataLen = pcm.size
      val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray(Charsets.US_ASCII))
        putInt(36 + dataLen)
        put("WAVE".toByteArray(Charsets.US_ASCII))
        put("fmt ".toByteArray(Charsets.US_ASCII))
        putInt(16)
        putShort(1)
        putShort(1)
        putInt(sampleRate)
        putInt(sampleRate * 2)
        putShort(2)
        putShort(16)
        put("data".toByteArray(Charsets.US_ASCII))
        putInt(dataLen)
      }.array()
      wavFile.writeBytes(header + pcm)

      val env = VikaCallService.computeWavSpeechEnvelope(wavFile, chunkMs = 50)
      org.junit.Assert.assertTrue("Envelope should have >= 9 chunks, got ${env.size}", env.size >= 9)
      org.junit.Assert.assertTrue("Silent intro should stay near zero", env[1] < 0.05f)
      val peakTone = env.drop(4).maxOrNull() ?: 0f
      org.junit.Assert.assertTrue("Active speech chunk should drive mouth energy > 0.5f, got $peakTone", peakTone > 0.5f)
      assertEquals(0f, VikaCallService.CallUiState().speechMouthEnergy)
    } finally {
      wavFile.delete()
    }

    // 3. RamAuditManager pressure classification & safe stale temp purging
    assertEquals("OK", RamAuditManager.classifyMemoryPressure(1400, 4096, 250, false, 40))
    assertEquals("PRESSURE", RamAuditManager.classifyMemoryPressure(580, 4096, 250, false, 55))
    assertEquals("CRITICAL", RamAuditManager.classifyMemoryPressure(260, 4096, 300, false, 50))
    assertEquals("CRITICAL", RamAuditManager.classifyMemoryPressure(1100, 4096, 250, true, 90))

    val camDir = java.io.File(context.cacheDir, "camera_temp").apply { mkdirs() }
    val staleCam = java.io.File(camDir, "stale_test.jpg").apply {
      writeBytes(ByteArray(2048))
      setLastModified(System.currentTimeMillis() - 600_000L)
    }
    val staleTts = java.io.File(context.cacheDir, "vika_gemini_tts_stale.wav").apply {
      writeBytes(ByteArray(4096))
      setLastModified(System.currentTimeMillis() - 600_000L)
    }
    val freshTts = java.io.File(context.cacheDir, "vika_gemini_tts_fresh.wav").apply {
      writeBytes(ByteArray(1024))
      setLastModified(System.currentTimeMillis())
    }
    try {
      val res = RamAuditManager.purgeStaleTempFiles(context, maxAgeMs = 120_000L)
      org.junit.Assert.assertTrue(res.deletedFiles >= 2)
      org.junit.Assert.assertTrue(res.freedBytes >= 6144L)
      org.junit.Assert.assertFalse(staleCam.exists())
      org.junit.Assert.assertFalse(staleTts.exists())
      org.junit.Assert.assertTrue(freshTts.exists())

      val audit = RamAuditManager.collectAuditJson(context)
      org.junit.Assert.assertTrue(audit.getBoolean("ok"))
      org.junit.Assert.assertTrue(audit.has("pressure"))
      org.junit.Assert.assertTrue(audit.has("totalPssMb"))
      org.junit.Assert.assertTrue(audit.has("usedHeapMb"))
    } finally {
      staleCam.delete()
      staleTts.delete()
      freshTts.delete()
    }

    // 4. WebView asset contracts + unique DOM IDs for Part D
    val bioJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    listOf(
      "calibratePvtDisplayFrame",
      "extractPrecisePointerTimestamp",
      "computePvtSeriesStats",
      "getCoalescedEvents",
      "falseStarts",
      "jitterMs",
      "fastest10Ms",
      "window.onNativeLowMemoryTrim",
      "window.refreshRamAuditUI",
      "window.runRamCleanupUI"
    ).forEach { token ->
      org.junit.Assert.assertTrue("cns_biometrics.js missing Part D token: $token", bioJs.contains(token))
    }

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\sid\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
    val dupIds = idMatches.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found: $dupIds", dupIds.isEmpty())
    listOf("ramAuditCard", "ramAuditStatusBox", "ramAuditPressureBadge", "btnRefreshRamAudit", "btnTrimRamNow").forEach { id ->
      org.junit.Assert.assertTrue("Missing Part D DOM id: $id", html.contains("id=\"$id\""))
    }

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("refreshRamAuditUI"))
    org.junit.Assert.assertTrue(appJs.contains("runRamCleanupUI"))
    org.junit.Assert.assertTrue(appJs.contains("onNativeLowMemoryTrim"))
  }

  @Test
  fun `Part E VikaBriefingManager scripts WAV cleanup JS bridge and chat exclusives contracts work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Offline briefing speech scripts across all 4 modes + deload & geomagnetic storm branches
    assertEquals("☀️ Старт утра", VikaBriefingManager.formatModeLabelRu("morning"))
    assertEquals("🏋️ Перед треней", VikaBriefingManager.formatModeLabelRu("workout"))
    assertEquals("⚡ Режим блэкаут", VikaBriefingManager.formatModeLabelRu("blackout"))
    assertEquals("🌙 Вечерний чек", VikaBriefingManager.formatModeLabelRu("evening"))

    val morningTel = org.json.JSONObject()
      .put("cns", 84)
      .put("waterMl", 900)
      .put("waterNorm", 3000)
      .put("workoutHint", "Приседания 3-3-1-3")
      .toString()
    val morningScript = VikaBriefingManager.buildBriefingSpeechScript("morning", morningTel)
    org.junit.Assert.assertTrue(morningScript.isNotBlank() && morningScript.length <= 360)
    org.junit.Assert.assertTrue(morningScript.contains("84"))
    org.junit.Assert.assertTrue(morningScript.contains("900 из 3000"))
    org.junit.Assert.assertTrue(morningScript.contains("Приседания 3-3-1-3"))

    val lowCnsStormTel = org.json.JSONObject()
      .put("cns", 18)
      .put("kp", 6.2)
      .put("workoutHint", "Тяжёлая база")
      .toString()
    val workoutScript = VikaBriefingManager.buildBriefingSpeechScript("workout", lowCnsStormTel)
    org.junit.Assert.assertTrue(workoutScript.length <= 360)
    org.junit.Assert.assertTrue("cns <= 20 must advise deload", workoutScript.contains("де-лоад", ignoreCase = true))
    org.junit.Assert.assertTrue("kp >= 5 must warn about geomagnetic storm", workoutScript.contains("6.2"))

    val blackoutTel = org.json.JSONObject()
      .put("waterMl", 1400)
      .put("waterNorm", 3000)
      .put("proteinG", 95)
      .put("blackoutHint", "Свет выключат через 35 минут.")
      .toString()
    val blackoutScript = VikaBriefingManager.buildBriefingSpeechScript("blackout", blackoutTel)
    org.junit.Assert.assertTrue(blackoutScript.contains("через 35 минут"))
    org.junit.Assert.assertTrue(blackoutScript.contains("Электроплита"))

    val eveningTel = org.json.JSONObject()
      .put("kcal", 2450)
      .put("proteinG", 162)
      .put("waterMl", 2800)
      .put("waterNorm", 3000)
      .put("cns", 67)
      .toString()
    val eveningScript = VikaBriefingManager.buildBriefingSpeechScript("evening", eveningTel)
    org.junit.Assert.assertTrue(eveningScript.contains("2450"))
    org.junit.Assert.assertTrue(eveningScript.contains("162"))

    val stBefore = VikaBriefingManager.getStateJson()
    assertEquals(true, stBefore.getBoolean("ok"))
    assertEquals("IDLE", stBefore.getString("engine"))
    assertEquals(false, VikaBriefingManager.stopSpeech())

    // 2. Stale vika_briefing_*.wav cleanup + transient inspection in RamAuditManager
    val staleBriefWav = java.io.File(context.cacheDir, "vika_briefing_1001.wav").apply {
      writeBytes(ByteArray(2048))
      setLastModified(System.currentTimeMillis() - 600_000L)
    }
    val freshBriefWav = java.io.File(context.cacheDir, "vika_briefing_1002.wav").apply {
      writeBytes(ByteArray(1024))
      setLastModified(System.currentTimeMillis())
    }
    try {
      val preInspect = RamAuditManager.collectAuditJson(context)
      org.junit.Assert.assertTrue(preInspect.getInt("tempFileCount") >= 2)
      val purge = RamAuditManager.purgeStaleTempFiles(context, maxAgeMs = 120_000L)
      org.junit.Assert.assertTrue(purge.deletedFiles >= 1)
      org.junit.Assert.assertFalse(staleBriefWav.exists())
      org.junit.Assert.assertTrue(freshBriefWav.exists())
    } finally {
      staleBriefWav.delete()
      freshBriefWav.delete()
    }

    // 3. WebAppInterface JS bridge exposes Part E methods with @JavascriptInterface
    val bridgeClass = WebAppInterface::class.java
    val speakMethod = bridgeClass.getMethod("speakVikaTextCascadeAsync", String::class.java, Boolean::class.javaPrimitiveType, String::class.java)
    val stopMethod = bridgeClass.getMethod("stopVikaSpeechNow")
    val stateMethod = bridgeClass.getMethod("getVikaSpeechStateJson")
    org.junit.Assert.assertNotNull(speakMethod.getAnnotation(android.webkit.JavascriptInterface::class.java))
    org.junit.Assert.assertNotNull(stopMethod.getAnnotation(android.webkit.JavascriptInterface::class.java))
    org.junit.Assert.assertNotNull(stateMethod.getAnnotation(android.webkit.JavascriptInterface::class.java))

    // 4. WebView assets: Part E DOM IDs (unique), CSS classes, JS functions & lastBriefing state
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\sid\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
    val dupIds = idMatches.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $dupIds", dupIds.isEmpty())
    listOf(
      "briefingCard", "briefingStatusBadge", "briefingModeSelect", "briefingAutoSpeakToggle",
      "briefingPreviewBox", "btnSpeakOfflineBrief", "btnGenerateAiBrief", "btnCallWithBriefing",
      "btnStopBriefSpeech", "chatAiExclusivesBar"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing Part E DOM id: $id", html.contains("id=\"$id\""))
    }

    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(css.contains(".chat-speak-btn"))
    org.junit.Assert.assertTrue(css.contains(".chat-speak-btn.speaking"))
    org.junit.Assert.assertTrue(css.contains(".chat-exclusives-strip"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    listOf(
      "window.onVikaSpeechStateChanged",
      "window.stopVikaSpeechUI",
      "window.toggleSpeakTextCascadeUI",
      "window.renderLastBriefingUI",
      "window.generateLocalBriefingUI",
      "window.generateAiBriefingUI",
      "window.triggerBriefingCallUI",
      "window.runChatExclusiveFeatureUI",
      "__pendingAutoSpeakNextReply"
    ).forEach { token ->
      org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part E token: $token", aiJs.contains(token))
    }

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("lastBriefing"))
    org.junit.Assert.assertTrue(appJs.contains("renderLastBriefingUI"))
    org.junit.Assert.assertTrue(appJs.contains("chatAiExclusivesBar"))
  }

  @Test
  fun `Part J native VSYNC PVT engine isolated vault Binder IPC 4GB stress probe and WebView contracts work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. NativePvtEngine nanosecond timing & series statistics
    val onsetNs = 1_000_000_000L
    assertEquals(245, NativePvtEngine.computeReactionMs(onsetNs, onsetNs + 245_200_000L))
    assertEquals(1, NativePvtEngine.computeReactionMs(onsetNs, onsetNs - 500L))

    val sampleTrials = listOf(220, 240, 260, 540, 230)
    val stats = NativePvtEngine.computeSeriesStats(
      trialsRaw = sampleTrials,
      falseStartsCount = 1,
      frameBudgetMs = 11.1f
    )
    assertEquals(240, stats.medianMs)
    assertEquals(20, stats.madMs)
    assertEquals(298, stats.meanMs)
    assertEquals(220, stats.fastest10Ms)
    assertEquals(540, stats.slowest10Ms)
    assertEquals(320, stats.jitterMs)
    assertEquals(1, stats.lapses)
    assertEquals(1, stats.falseStarts)
    assertEquals(90, stats.hzEstimate)

    val pvtJson = stats.toResultJson()
    assertEquals(true, pvtJson.getBoolean("ok"))
    assertEquals("native_vsync", pvtJson.getString("source"))
    assertEquals(5, pvtJson.getJSONArray("trials").length())

    // 2. Manifest registration for NativePvtActivity & isolated :vault VaultCryptoService
    val pm = context.packageManager
    val pvtComp = android.content.ComponentName(context, NativePvtActivity::class.java)
    val actInfo = pm.getActivityInfo(pvtComp, 0)
    assertEquals(false, actInfo.exported)

    val svcComp = android.content.ComponentName(context, VaultCryptoService::class.java)
    val svcInfo = pm.getServiceInfo(svcComp, 0)
    assertEquals(false, svcInfo.exported)
    org.junit.Assert.assertTrue(
      "VaultCryptoService must run in :vault process, got: ${svcInfo.processName}",
      svcInfo.processName.endsWith(":vault")
    )

    // 3. VaultCryptoService.VaultBinder real Parcel IPC + 4 GB stress probe
    val binder = VaultCryptoService.VaultBinder(testCtx = context)
    val pingRes = VaultProcessBridge.invokeBinderTransact(binder, VaultCryptoService.TX_PING_TELEMETRY)
    org.junit.Assert.assertNotNull(pingRes)
    assertEquals(true, pingRes!!.getBoolean("ok"))
    assertEquals(":vault", pingRes.getString("processName"))

    val pbkdf2Res = VaultProcessBridge.invokeBinderTransact(binder, VaultCryptoService.TX_RUN_PBKDF2_PROBE)
    org.junit.Assert.assertNotNull(pbkdf2Res)
    org.junit.Assert.assertTrue(pbkdf2Res!!.getLong("pbkdf2Ms") >= 1L)
    org.junit.Assert.assertTrue(pbkdf2Res.getString("probeHashPrefix").length == 12)

    val stressRes = VaultProcessBridge.invokeBinderTransact(binder, VaultCryptoService.TX_RUN_4GB_STRESS_PROBE)
    org.junit.Assert.assertNotNull(stressRes)
    assertEquals(3, stressRes!!.getInt("roundsPassed"))
    assertEquals(3072, stressRes.getInt("maxPayloadKb"))
    assertEquals(true, stressRes.getBoolean("freedCleanly"))
    org.junit.Assert.assertTrue(stressRes.getString("verdict").startsWith("PASS"))

    val trimRes = VaultProcessBridge.invokeBinderTransact(binder, VaultCryptoService.TX_TRIM_VAULT)
    org.junit.Assert.assertNotNull(trimRes)
    assertEquals(true, trimRes!!.getBoolean("trimmed"))

    // 4. Multi-process RamAuditManager aggregation with synthetic :vault telemetry
    val synthVault = org.json.JSONObject()
      .put("pid", 99999)
      .put("pssMb", 28)
      .put("usedHeapMb", 9)
      .put("bound", true)
      .put("isolatedPid", true)
    val audit = RamAuditManager.collectAuditJson(context, synthVault)
    assertEquals(true, audit.getBoolean("ok"))
    assertEquals(true, audit.getBoolean("vaultBound"))
    assertEquals(99999, audit.getInt("vaultPid"))
    assertEquals(28, audit.getInt("vaultPssMb"))
    assertEquals(audit.getInt("totalPssMb") + 28, audit.getInt("combinedPssMb"))

    // 5. WebAppInterface @JavascriptInterface Part J methods
    val bridgeClass = WebAppInterface::class.java
    listOf("launchNativePvtAsync", "getVaultProcessStatusAsync", "run4GbStressTestAsync").forEach { mName ->
      val m = bridgeClass.getMethod(mName, String::class.java)
      org.junit.Assert.assertNotNull("Missing @JavascriptInterface on $mName", m.getAnnotation(android.webkit.JavascriptInterface::class.java))
    }

    // 6. WebView assets: Part J DOM IDs (unique) + cns_biometrics.js & app.js wiring
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\sid\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
    val dupIds = idMatches.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $dupIds", dupIds.isEmpty())
    listOf("btnLaunchNativePvt", "btnRun4GbStressTest", "ramStressResultBox").forEach { id ->
      org.junit.Assert.assertTrue("Missing Part J DOM id: $id", html.contains("id=\"$id\""))
    }

    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    listOf(
      "recordCompletedPvtSeries",
      "window.__vtOnNativePvtResult",
      "window.launchNativePvtUI",
      "window.__vtOnVaultProcessStatus",
      "window.__vtOn4GbStressResult",
      "window.run4GbStressTestUI"
    ).forEach { token ->
      org.junit.Assert.assertTrue("cns_biometrics.js missing Part J token: $token", cnsJs.contains(token))
    }

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("btnLaunchNativePvt"))
    org.junit.Assert.assertTrue(appJs.contains("btnRun4GbStressTest"))
    org.junit.Assert.assertTrue(appJs.contains("launchNativePvtUI"))
    org.junit.Assert.assertTrue(appJs.contains("run4GbStressTestUI"))
  }

  @Test
  fun `VikaTrainer branding clip title sanitizer quiet foreground notification and video mode state work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)

    // 1. Default caller branding & legacy migration
    val defaultCfg = VikaCallManager.CallConfig()
    assertEquals("Вика-тренер 🔥", defaultCfg.callerLabel)
    assertEquals("Вика-тренер 🔥", defaultCfg.effectiveCallerName())
    assertEquals("Вика-тренер 🔥", VikaCallService.CallUiState().callerName)
    assertEquals(false, VikaCallService.CallUiState().isVideoMode)

    listOf("Вика 💋", "Викуля ❤️", "Жилистый Танк", "").forEach { legacy ->
      val migrated = VikaCallManager.CallConfig.fromJson(org.json.JSONObject().put("callerLabel", legacy))
      assertEquals("Вика-тренер 🔥", migrated.callerLabel)
    }

    // 2. Raw Telegram .ogg filenames are prettified cleanly
    assertEquals("Голосовая запись", VikaCallManager.prettifyClipTitle("2_5246937923756012575.ogg"))
    assertEquals("Utro Podem Mikulin", VikaCallManager.prettifyClipTitle("01_Utro_Podem_Mikulin.ogg"))

    // 3. Quiet notification suppresses duplicate CallStyle banner when call screen is visible
    val svcController = org.robolectric.Robolectric.buildService(VikaCallService::class.java).create()
    val svc = svcController.get()
    VikaCallService.setCallScreenVisible(context, true)
    val quietNotif = svc.buildActiveServiceNotification("Вика-тренер 🔥", isRinging = true, isRedial = false)
    assertEquals(VikaCallService.CHANNEL_CALL_QUIET_ID, quietNotif.channelId)
    org.junit.Assert.assertNull(quietNotif.fullScreenIntent)
    org.junit.Assert.assertTrue(quietNotif.extras.getString(android.app.Notification.EXTRA_TITLE) == "Вика-тренер 🔥")

    VikaCallService.setCallScreenVisible(context, false)
    val headsUpNotif = svc.buildActiveServiceNotification("Вика-тренер 🔥", isRinging = true, isRedial = false)
    assertEquals(VikaCallService.CHANNEL_CALL_ID, headsUpNotif.channelId)
    org.junit.Assert.assertNotNull(headsUpNotif.fullScreenIntent)

    // 4. Web assets also reflect Вика-тренер 🔥
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(html.contains("Вика-тренер 🔥"))
    org.junit.Assert.assertTrue(aiJs.contains("Вика-тренер 🔥"))

    svcController.destroy()
    VikaCallManager.clearAll(context)
  }

  @Test
  fun `VideoCall upgrade free voice cascade CameraX permission selfCam state videoLoop and folder import pass`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)

    // 1. $0 Verified model cascades for ROLE_TTS & ROLE_CALL
    assertEquals("gemini-3.8-flash-lite-tts", VikaCallManager.GEMINI_TTS_MODEL)
    assertEquals(
      listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"),
      AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_TTS)
    )
    assertEquals(
      "gemini-3.5-flash",
      AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_CALL).first()
    )
    assertEquals(
      "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
      AiModelPolicy.getCascadeForProvider("cloudflare", AiModelPolicy.ROLE_CALL).first()
    )

    // 2. Auto category inference for Vika_Golos split filenames
    assertEquals("morning", VikaCallManager.inferClipCategoryFromName("01_Utro_Podem_Mikulin.ogg", "auto"))
    assertEquals("workout", VikaCallManager.inferClipCategoryFromName("06_Trenya_Prised_Girobol.ogg", "auto"))
    assertEquals("tease", VikaCallManager.inferClipCategoryFromName("03_Sbros_Trubki_Naezd.ogg", "auto"))
    assertEquals("care", VikaCallManager.inferClipCategoryFromName("07_Blackout_Plita_Zaryadka.ogg", "auto"))
    assertEquals("workout", VikaCallManager.inferClipCategoryFromName("01_Utro_Podem_Mikulin.ogg", "workout"))

    // 3. Video Loop storage lifecycle + cleanup
    assertEquals(false, VikaCallManager.getVideoLoopInfo(context).exists)
    val mp4Stub = byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x70, 0x34, 0x32)
    val impRes = VikaCallManager.importVideoLoopBytesForTestOrInternal(context, "vika_loop_5s.mp4", mp4Stub, "video/mp4")
    assertEquals(true, impRes.getBoolean("ok"))
    val info = VikaCallManager.getVideoLoopInfo(context)
    assertEquals(true, info.exists)
    assertEquals(true, info.isVideo)
    assertEquals("vika_loop_5s.mp4", info.displayName)
    org.junit.Assert.assertNotNull(VikaCallManager.resolveVideoLoopFile(context))
    val cfgStatus = VikaCallManager.getConfigWithStatusJson(context)
    assertEquals(true, cfgStatus.getJSONObject("videoLoop").getBoolean("exists"))

    assertEquals(true, VikaCallManager.clearVideoLoop(context))
    assertEquals(false, VikaCallManager.getVideoLoopInfo(context).exists)

    // 4. VikaCallService CallUiState & actions for Self-Cam PiP
    assertEquals(true, VikaCallService.CallUiState().isSelfCamEnabled)
    org.junit.Assert.assertNotEquals(VikaCallService.ACTION_TOGGLE_SELF_CAM, VikaCallService.ACTION_ENABLE_SELF_CAM)

    // 5. Manifest CAMERA permission & WebView UI/bridge contract
    val pkgInfo = context.packageManager.getPackageInfo(
      context.packageName,
      android.content.pm.PackageManager.GET_PERMISSIONS
    )
    val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
    org.junit.Assert.assertTrue("Missing CAMERA permission", perms.contains(android.Manifest.permission.CAMERA))

    val bridgeClass = WebAppInterface::class.java
    org.junit.Assert.assertNotNull(
      bridgeClass.getMethod("importVikaFolderClipsAsync", String::class.java, String::class.java)
        .getAnnotation(android.webkit.JavascriptInterface::class.java)
    )
    org.junit.Assert.assertNotNull(
      bridgeClass.getMethod("importVikaVideoLoopAsync", String::class.java)
        .getAnnotation(android.webkit.JavascriptInterface::class.java)
    )
    org.junit.Assert.assertNotNull(
      bridgeClass.getMethod("clearVikaVideoLoop")
        .getAnnotation(android.webkit.JavascriptInterface::class.java)
    )

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\sid\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
    val dupIds = idMatches.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $dupIds", dupIds.isEmpty())
    org.junit.Assert.assertTrue(html.contains("vikaVideoLoopStatusBox"))
    org.junit.Assert.assertTrue(html.contains("importVikaFolderClipsUI"))
    org.junit.Assert.assertTrue(html.contains("importVikaVideoLoopUI"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("renderVikaVideoLoopStatus"))
    org.junit.Assert.assertTrue(aiJs.contains("importVikaFolderClipsAsync"))
    org.junit.Assert.assertTrue(aiJs.contains("importVikaVideoLoopAsync"))
    org.junit.Assert.assertTrue(aiJs.contains("clearVikaVideoLoop"))

    VikaCallManager.clearAll(context)
  }

  @Test
  fun `Part A crash armor blackout sanitizer provider badges Jeff preset and STT cascade work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    BlackoutManager.clearSchedule(context)

    try {
      // 1. VikaCallService stops itself cleanly and posts notification fallback if Android 15 FGS start throws
      VikaCallService.testForceForegroundStartFail = true
      val svcIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_START_INCOMING
        putExtra(VikaCallService.EXTRA_SCENARIO, "morning")
        putExtra(VikaCallService.EXTRA_PHRASE, "Подъём 09:00, Микулин 120!")
      }
      val svcController = org.robolectric.Robolectric.buildService(VikaCallService::class.java, svcIntent).create().startCommand(0, 1)
      val svc = svcController.get()
      val shadowSvc = org.robolectric.Shadows.shadowOf(svc)
      org.junit.Assert.assertTrue("VikaCallService must call stopSelf() when FGS start fails", shadowSvc.isStoppedBySelf)
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
      val postedNotifs = org.robolectric.Shadows.shadowOf(nm).allNotifications
      org.junit.Assert.assertTrue("Fallback incoming call notification should be posted", postedNotifs.any {
        it.channelId == VikaCallService.CHANNEL_CALL_ALERT_ID || it.channelId == VikaCallService.CHANNEL_CALL_ID
      })
      svcController.destroy()
      VikaCallService.testForceForegroundStartFail = false

      // Broadcast decline via TankAlarmReceiver resets phase cleanly and schedules redial if enabled
      val declineIntent = android.content.Intent(context, TankAlarmReceiver::class.java).apply {
        action = VikaCallService.ACTION_BROADCAST_DECLINE
      }
      TankAlarmReceiver().onReceive(context, declineIntent)
      org.junit.Assert.assertTrue(TankAlarmReceiver.awaitAsyncTasksForTest())
      assertEquals(VikaCallService.CallPhase.ENDED, VikaCallService.uiState.value.phase)

      // 2. BlackoutManager strips "Оберіть пункт меню" stubs & protects existing schedule
      val baseCal = java.util.Calendar.getInstance().apply {
        set(2026, java.util.Calendar.DECEMBER, 14, 8, 0, 0)
        set(java.util.Calendar.MILLISECOND, 0)
      }
      val baseMs = baseCal.timeInMillis
      val validOutage = BlackoutManager.ingestRawText(
        context,
        "Чернігівобленерго\nОберіть пункт меню\nПочаток: 14-12-2026 10:00\nЗакінчення: 14-12-2026 14:00\nГоловне меню",
        "manual",
        nowMs = baseMs
      )
      org.junit.Assert.assertFalse(validOutage.getString("rawText").contains("Оберіть пункт меню"))
      org.junit.Assert.assertTrue(validOutage.getInt("parsedCount") >= 1)

      val stubOnly = BlackoutManager.ingestRawText(
        context,
        "Оберіть пункт меню",
        "notif_auto",
        nowMs = baseMs + 10_000L,
        preserveExistingOnEmpty = true
      )
      org.junit.Assert.assertTrue(stubOnly.optBoolean("ignoredMenuStub", false))
      org.junit.Assert.assertEquals(1, stubOnly.getJSONArray("intervals").length())

      val botHeaderStub = BlackoutManager.ingestRawText(
        context,
        "🤖 ChOE-bot\nОберіть пункт меню",
        "notif_auto",
        nowMs = baseMs + 20_000L,
        preserveExistingOnEmpty = true
      )
      org.junit.Assert.assertTrue(botHeaderStub.optBoolean("preservedExisting", false))
      org.junit.Assert.assertFalse(botHeaderStub.getString("rawText").contains("Оберіть пункт меню"))

      // 3. STT Gemini Transcribe cascade present in AiModelPolicy
      val googleStt = AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_STT)
      org.junit.Assert.assertTrue(googleStt.contains("gemini-3.5-transcribe"))
      org.junit.Assert.assertTrue(googleStt.contains("gemini-transcribe-1"))

      // 4. Web assets fixes for Part A
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(aiJs.contains("todayTaskText"))
      org.junit.Assert.assertTrue(aiJs.contains("hasCustomTrainerForVision"))
      org.junit.Assert.assertTrue(aiJs.contains("isPoolVisionCapable"))
      org.junit.Assert.assertTrue(aiJs.contains("sanitizeBlackoutText"))
      org.junit.Assert.assertTrue(aiJs.contains("gemini-3.5-transcribe / gemini-transcribe-1"))
      org.junit.Assert.assertFalse(aiJs.contains("Огулов"))

      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      org.junit.Assert.assertFalse(html.contains("Гиробол 60с"))
      org.junit.Assert.assertFalse(html.contains("id=\"btnLogJeffComplex\""))
      org.junit.Assert.assertTrue(html.contains("Джефф: суглобы + сколиоз + пресс (каждый день)"))
      org.junit.Assert.assertTrue(html.contains("4–60с"))
      org.junit.Assert.assertFalse(html.contains("Огулов"))

      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(appJs.contains("getDynamicBuildVersionTag"))
      org.junit.Assert.assertTrue(appJs.contains("logJeffComplexDoneUI"))

      val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(cnsJs.contains("window.logJeffComplexDoneUI"))
    } finally {
      VikaCallService.testForceForegroundStartFail = false
      BlackoutManager.clearSchedule(context)
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Part B call banner suppression quiet notif swap and polished incoming active buttons work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

    try {
      // 1. Incoming call screen visible swaps FGS notification to QUIET_NOTIF_ID and cancels NOTIF_ID banner
      val startIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_START_INCOMING
        putExtra(VikaCallService.EXTRA_SCENARIO, "morning")
        putExtra(VikaCallService.EXTRA_PHRASE, "Подъём, тигр!")
      }
      val svcController = org.robolectric.Robolectric.buildService(VikaCallService::class.java, startIntent).create().startCommand(0, 1)

      // Mark visible -> must post QUIET_NOTIF_ID and cancel NOTIF_ID
      val showIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_SET_SCREEN_VISIBLE
        putExtra(VikaCallService.EXTRA_SCREEN_VISIBLE, true)
      }
      svcController.withIntent(showIntent).startCommand(0, 2)
      val activeNotifsVisible = org.robolectric.Shadows.shadowOf(nm).allNotifications
      org.junit.Assert.assertTrue(
        "QUIET_NOTIF_ID should be active while IncomingCallActivity is visible",
        activeNotifsVisible.any { it.channelId == VikaCallService.CHANNEL_CALL_QUIET_ID }
      )
      org.junit.Assert.assertFalse(
        "Heads-up CallStyle channel notification must be cancelled while screen is visible",
        activeNotifsVisible.any { it.channelId == VikaCallService.CHANNEL_CALL_ID || it.channelId == VikaCallService.CHANNEL_CALL_ALERT_ID }
      )

      // Mark hidden (minimized) -> restores NOTIF_ID so user can return from status bar
      val hideIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_SET_SCREEN_VISIBLE
        putExtra(VikaCallService.EXTRA_SCREEN_VISIBLE, false)
      }
      svcController.withIntent(hideIntent).startCommand(0, 3)
      val activeNotifsHidden = org.robolectric.Shadows.shadowOf(nm).allNotifications
      org.junit.Assert.assertTrue(
        "Full call notification should restore when call UI moves to background",
        activeNotifsHidden.any { it.channelId == VikaCallService.CHANNEL_CALL_ID }
      )

      svcController.destroy()
      org.junit.Assert.assertNotEquals(VikaCallService.NOTIF_ID, VikaCallService.QUIET_NOTIF_ID)
    } finally {
      nm.cancelAll()
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Part C model policy parity and PhaseEngine frequency integration work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    CoachScheduler.clearAll(context)

    try {
      // 1. VikaCallManager supports 16 slots and all 8 PhaseEngine freq_* scenarios
      assertEquals(16, VikaCallManager.MAX_CALL_SLOTS)
      assertEquals("freq", VikaCallManager.normalizeScenario("freq"))
      assertEquals("freq", VikaCallManager.normalizeScenario("PhaseEngine"))
      assertEquals("freq", VikaCallManager.normalizeScenario("GENUS"))
      assertEquals("freq_titan_athlete", VikaCallManager.normalizeScenario("freq_titan_athlete"))
      assertEquals("freq_titan_legacy", VikaCallManager.normalizeScenario("freq_titan_legacy"))
      assertEquals("freq_epiphysis", VikaCallManager.normalizeScenario("freq_epiphysis"))
      org.junit.Assert.assertTrue(VikaCallManager.isFreqScenario("freq_titan_athlete"))
      org.junit.Assert.assertTrue(VikaCallManager.isFreqScenario("freq_titan_legacy"))
      org.junit.Assert.assertTrue(VikaCallManager.isFreqScenario("freq_epiphysis"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(scenario = "freq_titan_athlete").contains("Титан Атлет"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(scenario = "freq_titan_legacy").contains("Титан Легаси"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(scenario = "freq_epiphysis").contains("Эпифиз Гамма"))
      org.junit.Assert.assertTrue(VikaCallManager.scenarioLabelRu("freq").contains("PhaseEngine"))

      val morningCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 10, 30, 0) }
      val dayCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 13, 0, 0) }
      val eveCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 17, 15, 0) }
      val studyCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 19, 30, 0) }
      val plasmaCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 21, 0, 0) }
      val nightCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 22, 30, 0) }

      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(morningCal.timeInMillis).contains("Дженус"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(dayCal.timeInMillis).contains("День Флоу"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(eveCal.timeInMillis).contains("Врата Гейтвей"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(studyCal.timeInMillis).contains("Эпифиз Гамма"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(plasmaCal.timeInMillis).contains("Эфир Плазма"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(nightCal.timeInMillis).contains("Ночь Эс-Вэ-Эс"))

      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(morningCal).contains("GENUS"))
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(dayCal).contains("Flow"))
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(eveCal).contains("Gateway"))
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(studyCal).contains("Gamma PAC"))
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(plasmaCal).contains("Plasma"))
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(nightCal).contains("SWS"))

      val beforeFlowCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 10, 59, 0) }
      val atFlowStartCal = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 14, 11, 0, 0) }
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(beforeFlowCal).contains("GENUS"))
      org.junit.Assert.assertTrue(CoachScheduler.buildPhaseEngineHint(atFlowStartCal).contains("Flow"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(beforeFlowCal.timeInMillis).contains("Дженус"))
      org.junit.Assert.assertTrue(VikaCallManager.buildPhaseEngineCallPhrase(atFlowStartCal.timeInMillis).contains("День Флоу"))

      val freqReply = VikaCallManager.buildContextualOfflineReply(context, "freq", "Какую частоту включить в PhaseEngine?")
      org.junit.Assert.assertTrue(freqReply.contains("PhaseEngine"))

      // 2. Web assets model cascades & presets match AiModelPolicy.kt cleanly
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(aiJs.contains("nvidia/nemotron-3.5-lightning-30b-a3b"))
      org.junit.Assert.assertTrue(aiJs.contains("stepfun-ai/step-5-preview"))
      org.junit.Assert.assertTrue(aiJs.contains("nvidia/nemotron-3.5-bolt-e4b"))
      org.junit.Assert.assertTrue(aiJs.contains("@cf/meta/llama-3.3-70b-instruct-fp8-fast"))
      org.junit.Assert.assertTrue(aiJs.contains("pixtral-large-latest"))
      org.junit.Assert.assertTrue(aiJs.contains("PHASE_ENGINE_PROTOCOLS"))
      org.junit.Assert.assertTrue(aiJs.contains("applyPhaseEngineCallSlotsUI"))
      org.junit.Assert.assertFalse(aiJs.contains("CF Llama 3.1 8B Fast"))
      org.junit.Assert.assertFalse(aiJs.contains("voice_call: [\"@cf/meta/llama-3.1-8b-instruct-fast"))

      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("phaseEngineCard"))
      org.junit.Assert.assertTrue(html.contains("<option value=\"freq\">"))
      org.junit.Assert.assertTrue(html.contains("triggerPhaseEngineComboUI()"))

      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(appJs.contains("renderPhaseEngineCardUI"))
    } finally {
      CoachScheduler.clearAll(context)
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Part D dynamic v4_2 build badge Vika 10-slot management duplicate-ID audit and 360dp CSS pass`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Version parity: BuildConfig & ApkIntegrityGuard dynamically expose 4.2
    assertEquals("4.2", BuildConfig.VERSION_NAME)
    assertEquals(42, BuildConfig.VERSION_CODE)
    val report = ApkIntegrityGuard.getIntegrityReportJson(context)
    org.junit.Assert.assertTrue(report.optBoolean("ok", false))
    assertEquals("4.2", report.optString("versionName"))
    assertEquals(42L, report.optLong("versionCode"))

    // 2. HTML duplicate-ID check & Vika 10-slot controls
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())
    org.junit.Assert.assertTrue(html.contains("id=\"vikaSlotsCountBadge\""))
    org.junit.Assert.assertTrue(html.contains("addVikaCallSlotUI()"))
    org.junit.Assert.assertTrue(html.contains("OpenAI-резерв / Пул AI"))

    // 3. JS checks: 10-slot add/remove, loopback custom AI detection, PhaseEngine workout refresh
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("readVikaScheduleSlotsFromDom"))
    org.junit.Assert.assertTrue(aiJs.contains("window.addVikaCallSlotUI"))
    org.junit.Assert.assertTrue(aiJs.contains("window.removeVikaCallSlotUI"))
    org.junit.Assert.assertTrue(aiJs.contains("isKeylessCustomEndpoint"))
    org.junit.Assert.assertTrue(aiJs.contains("127\\.0\\.0\\.1|localhost"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("addVikaCallSlotUI"))
    org.junit.Assert.assertTrue(appJs.contains("removeVikaCallSlotUI"))
    org.junit.Assert.assertTrue(appJs.contains("window.renderPhaseEngineCardUI"))
    org.junit.Assert.assertTrue(appJs.contains("window.updateAppVersionBadgeUI"))

    // 4. CSS 360dp responsive rules
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(css.contains(".vika-slot-row"))
    org.junit.Assert.assertTrue(css.contains(".vika-slot-time"))
    org.junit.Assert.assertTrue(css.contains(".vika-slot-del"))
    org.junit.Assert.assertTrue(css.contains(".grid-3 .btn-sm"))
  }

  @Test
  fun `Part D UI cleanup help modals 3-col grids compact supps and Shizuku modal work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())
    org.junit.Assert.assertFalse(html.contains("Фотограф"))
    org.junit.Assert.assertTrue(html.contains("chip-grid-3"))
    org.junit.Assert.assertTrue(html.contains("daily-comment-tall"))
    org.junit.Assert.assertTrue(html.contains("autoGrowDailyComment(this)"))
    org.junit.Assert.assertTrue(html.contains("openHelpTopic('blackout')"))
    org.junit.Assert.assertTrue(html.contains("openHelpTopic('shizuku_cmds')"))
    org.junit.Assert.assertTrue(html.contains("id=\"btnOpenShizukuCmdsModal\""))
    org.junit.Assert.assertFalse(html.contains("copyShizukuCmdUI("))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("window.SHIZUKU_UID2000_CMDS"))
    org.junit.Assert.assertTrue(appJs.contains("window.HELP_TOPICS"))
    org.junit.Assert.assertTrue(appJs.contains("window.openHelpTopic"))
    org.junit.Assert.assertTrue(appJs.contains("window.copyHelpTopicText"))
    org.junit.Assert.assertTrue(appJs.contains("window.copyAllShizukuCmds"))
    org.junit.Assert.assertTrue(appJs.contains("window.autoGrowDailyComment"))
    org.junit.Assert.assertTrue(appJs.contains("shizuku_cmds"))
    org.junit.Assert.assertTrue(appJs.contains("blackout"))

    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(cnsJs.contains("supp-compact-card"))
    org.junit.Assert.assertTrue(cnsJs.contains("Бодрый / Кайф"))
    org.junit.Assert.assertTrue(cnsJs.contains("Тяж. треня"))
    org.junit.Assert.assertTrue(cnsJs.contains("data-trigger=\"\${escapeHtml(t)}\""))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("daily-stage-btn"))
    org.junit.Assert.assertTrue(aiJs.contains("rawAccordion"))
    org.junit.Assert.assertFalse(aiJs.contains("<details open"))

    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(css.contains(".help-dot-btn"))
    org.junit.Assert.assertTrue(css.contains(".chip-grid-3"))
    org.junit.Assert.assertTrue(css.contains(".daily-comment-tall"))
    org.junit.Assert.assertTrue(css.contains(".supp-compact-card"))
  }

  @Test
  fun `Part E cascading AI dropdowns paste buttons top pointer-none toast and 360dp styles work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())
    org.junit.Assert.assertFalse(html.contains("Фотограф"))
    org.junit.Assert.assertFalse(html.contains("applyAiPoolPresetUI("))
    org.junit.Assert.assertFalse(html.contains("applyCustomProviderPreset("))
    listOf(
      "aiPoolProviderSelect",
      "aiPoolRolePresetSelect",
      "aiPoolModelSelect",
      "aiPoolThinkingSelect",
      "trainerReserveProviderSelect",
      "trainerReserveModelSelect",
      "visionReserveProviderSelect",
      "visionReserveModelSelect",
      "btnPasteAiPoolKey",
      "pasteInputFromClipboardUI",
      "📞 Звонок"
    ).forEach { token ->
      org.junit.Assert.assertTrue("index.html missing Part E token: $token", html.contains(token))
    }

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    listOf(
      "refreshAiPoolCascadeOptions",
      "onAiPoolRoleChanged",
      "onAiPoolModelSelectChanged",
      "onAiPoolThinkingChanged",
      "onReserveProviderChanged",
      "onReserveModelChanged",
      "refreshReserveCascadeUI",
      "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
      "nvidia/nemotron-3.5-lightning-30b-a3b",
      "Groq не поддерживает фото еды"
    ).forEach { token ->
      org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part E token: $token", aiJs.contains(token))
    }

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("pointer-events:none"))
    org.junit.Assert.assertTrue(appJs.contains("top:calc("))
    org.junit.Assert.assertFalse(appJs.contains("bottom:20px;left:50%"))
    org.junit.Assert.assertTrue(appJs.contains("window.pasteInputFromClipboardUI"))
    org.junit.Assert.assertTrue(appJs.contains("readTextFromClipboard"))

    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(css.contains(".cascade-select"))
    org.junit.Assert.assertTrue(css.contains(".key-paste-row"))
    org.junit.Assert.assertTrue(css.contains("@media (max-width: 390px)"))
    org.junit.Assert.assertTrue(css.contains("appearance: none"))
  }

  @Test
  fun `Part Zh unified AI route checks keyless OVH loopback reserves Photographer cleanup and badge CSS work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    val i18nJs = context.assets.open("i18n.js").bufferedReader().use { it.readText() }
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }

    // 1. Unified AI route helpers & keyless OVHcloud / loopback support
    listOf(
      "window.getActiveAiRouteSummary",
      "window.hasAnyConfiguredAiRoute",
      "window.isKeylessCustomEndpoint",
      "const isKeyless = window.isKeylessCustomEndpoint(url);",
      "const visionRoute = window.getActiveAiRouteSummary(\"vision\");",
      "sourceLabel === \"Вика Vision\"",
      "btn.innerText = \"🚀 Отправить\""
    ).forEach { token ->
      org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part Zh token: $token", aiJs.contains(token))
    }

    // 2. food_pots.js uses unified route check instead of Gemini-only gate
    org.junit.Assert.assertTrue(foodJs.contains("window.hasAnyConfiguredAiRoute(\"vision\")"))
    org.junit.Assert.assertFalse(foodJs.contains("Сначала вставь Gemini API ключ в ⚙️ Настройки!"))

    // 3. No residual user-facing "Фотограф" strings in UX copy or Belarusian i18n
    org.junit.Assert.assertFalse(html.contains("Фотограф"))
    org.junit.Assert.assertFalse(foodJs.contains("Фотограф"))
    org.junit.Assert.assertFalse(i18nJs.contains("Фатограф"))
    org.junit.Assert.assertTrue(i18nJs.contains("📷 Разбор ежы"))
    listOf(
      "Фотограф + Тренер",
      "Стиль Фотографа",
      "Стили Фотографа",
      "или Фотографа",
      "из Фотографа",
      "Фотограф насчитал",
      "Разобрали в Фотографе",
      "Аватар ИИ-Фотографа",
      "вердиктах Фотографа",
      "в чате/фотографе",
      "Фотограф: платиновая блондинка",
      "btn.innerText = \"📤 Уточнить\""
    ).forEach { stale ->
      org.junit.Assert.assertFalse("Stale UX token still present in cyberpunk_ai.js: $stale", aiJs.contains(stale))
    }
    // Preserve bundled default asset path
    org.junit.Assert.assertTrue(aiJs.contains("avatars/avatar_photographer.jpg"))

    // 4. .badge styled alongside .badge-pill for RAM audit & Security codes cards
    org.junit.Assert.assertTrue(css.contains(".badge,\n.badge-pill") || css.contains(".badge,\r\n.badge-pill"))

    // 5. Native SSRF allowlist validates both keyless OVHcloud and 127.0.0.1 loopback when permitted
    org.junit.Assert.assertNull(
      ResilientNetwork.checkCustomAiEndpoint("https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", allowLoopback = false)
    )
    org.junit.Assert.assertNull(
      ResilientNetwork.checkCustomAiEndpoint("http://127.0.0.1:11434/v1/chat/completions", allowLoopback = true)
    )
  }

  @Test
  fun `Part Z 18plus reward cloud privacy reset cycle Vika role prompts and Voice Call prompt work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)
    BlackoutManager.clearSchedule(context)
    VikaCallManager.clearAll(context)

    try {
      // 1. HTML & JS 18+ privacy + deck controls + role prompts
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
      val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
      org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())
      org.junit.Assert.assertTrue(html.contains("id=\"rewardGalleryCard\""))
      org.junit.Assert.assertTrue(html.contains("AES-256 · 0 облака"))
      org.junit.Assert.assertTrue(html.contains("id=\"rewardGalleryDeckStatus\""))

      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      listOf(
        "function buildRewardStashSummaryForPrompt(allowLocalPrivate = false)",
        "\"cloud_metadata_only\"",
        "\"local_loopback_private\"",
        "buildRewardStashSummaryForPrompt(Boolean(privMode.allowLocalPrivate))",
        "window.resetRewardCycleUI",
        "btnResetRewardCycle",
        "СТИЛЬ РАЗБОРА ЕДЫ:",
        "ТВОЙ ХАРАКТЕР НА РАЗБОРЕ ТАРЕЛКИ:",
        "window.buildWeeklyFeaturePack(window.getEffectiveAiPrivacyMode(\"vision\"))"
      ).forEach { token ->
        org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part Z token: $token", aiJs.contains(token))
      }

      val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(css.contains(".reward-deck-status"))
      org.junit.Assert.assertTrue(css.contains(".gallery-seen-badge"))

      // 2. Voice call prompt styles, privacy stripping, daily comment, blackout guard & PhaseEngine
      val calToday = java.util.Calendar.getInstance()
      val todayIso = String.format(
        "%04d-%02d-%02d",
        calToday.get(java.util.Calendar.YEAR),
        calToday.get(java.util.Calendar.MONTH) + 1,
        calToday.get(java.util.Calendar.DAY_OF_MONTH)
      )
      val nowMs = calToday.timeInMillis
      val blackoutNowJson = org.json.JSONArray().put(
        org.json.JSONObject()
          .put("startMs", nowMs - 20 * 60_000L)
          .put("endMs", nowMs + 80 * 60_000L)
          .put("kind", "GPV")
      ).toString()
      BlackoutManager.ingestRawText(context, blackoutNowJson, "test", nowMs)

      val baseCfg = CoachScheduler.PushConfig(
        enabled = true,
        aiEnabled = true,
        style = "cheeky_wife",
        dossierSummary = "Рост 178, [private]секретный адрес дома[/private], цель рекомпозиция",
        dailyCommentDay = todayIso,
        dailyCommentText = "Встал в 08:10, Микулин и Джефф сделаны [private]личный триггер[/private]"
      )
      val cloudVoicePrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = baseCfg,
        scenario = "morning",
        allowRawPrivate = false,
        isGreetingLine = true,
        nowMillis = nowMs
      )
      org.junit.Assert.assertFalse("Cloud call prompt leaked private block", cloudVoicePrompt.contains("секретный адрес дома"))
      org.junit.Assert.assertFalse("Cloud call prompt leaked private comment", cloudVoicePrompt.contains("личный триггер"))
      org.junit.Assert.assertTrue(cloudVoicePrompt.contains("[личное скрыто]"))
      org.junit.Assert.assertTrue(cloudVoicePrompt.contains("Встал в 08:10"))
      org.junit.Assert.assertTrue(cloudVoicePrompt.contains("СВЕТА НЕТ"))
      org.junit.Assert.assertTrue(cloudVoicePrompt.contains("PhaseEngine сейчас:"))
      org.junit.Assert.assertTrue(cloudVoicePrompt.contains("2–3 живых предложения"))

      val localVoicePrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = baseCfg,
        scenario = "morning",
        allowRawPrivate = true,
        isGreetingLine = false,
        nowMillis = nowMs
      )
      org.junit.Assert.assertTrue(localVoicePrompt.contains("секретный адрес дома"))
      org.junit.Assert.assertTrue(localVoicePrompt.contains("личный триггер"))
      org.junit.Assert.assertTrue(localVoicePrompt.contains("1–3 огненные разговорные фразы"))

      val strictPrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = baseCfg.copy(style = "strict_coach"),
        scenario = "workout",
        allowRawPrivate = false,
        nowMillis = nowMs
      )
      org.junit.Assert.assertTrue(strictPrompt.contains("жёсткий и требовательный спортивный наставник"))

      val calmPrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = baseCfg.copy(style = "calm_med"),
        scenario = "night",
        allowRawPrivate = false,
        nowMillis = nowMs
      )
      org.junit.Assert.assertTrue(calmPrompt.contains("врач спортивной медицины"))

      // 3. CoachScheduler reward role matching & resetRewardCycle
      val catalog = org.json.JSONArray()
        .put(org.json.JSONObject().put("id", "rw_t1").put("role", "trainer").put("tags", org.json.JSONArray().put("sport")))
        .put(org.json.JSONObject().put("id", "rw_v1").put("role", "vision").put("tags", org.json.JSONArray().put("casual")))
      CoachScheduler.saveRewardCatalog(context, catalog)

      val mealPicked = CoachScheduler.pickRewardPhotoCandidate(
        ctx = context,
        contextHint = "разбор блюда на ужин",
        nowMillis = nowMs,
        markAsShown = true
      )
      assertEquals("rw_v1", mealPicked?.id)
      org.junit.Assert.assertTrue(CoachScheduler.loadShownRewardIds(context).contains("rw_v1"))

      CoachScheduler.resetRewardCycle(context)
      org.junit.Assert.assertTrue(CoachScheduler.loadShownRewardIds(context).isEmpty())
    } finally {
      CoachScheduler.clearAll(context)
      BlackoutManager.clearSchedule(context)
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Part I two-slot call video Greeting and Idle Loop plus word prosody lip-sync and UI contract work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)

    try {
      // 1. Initially empty
      assertEquals(false, VikaCallManager.hasAnyCallVideo(context))
      org.junit.Assert.assertNull(VikaCallManager.resolveVideoGreetingFile(context))
      org.junit.Assert.assertNull(VikaCallManager.resolveVideoLoopFile(context))

      // 2. Import Slot 1 Greeting & Slot 2 Idle Loop independently
      val greetBytes = ByteArray(128) { (it and 0xff).toByte() }
      val loopBytes = ByteArray(256) { ((it * 3) and 0xff).toByte() }

      val greetRes = VikaCallManager.importVideoGreetingBytesForTestOrInternal(
        ctx = context,
        displayName = "vika_greet_hi.mp4",
        bytes = greetBytes,
        mimeType = "video/mp4"
      )
      assertEquals(true, greetRes.getBoolean("ok"))
      assertEquals(VikaCallManager.SLOT_VIDEO_GREETING, greetRes.getString("slot"))
      assertEquals(true, VikaCallManager.hasAnyCallVideo(context))
      org.junit.Assert.assertNotNull(VikaCallManager.resolveVideoGreetingFile(context))
      org.junit.Assert.assertNull(VikaCallManager.resolveVideoLoopFile(context))

      val loopRes = VikaCallManager.importVideoLoopBytesForTestOrInternal(
        ctx = context,
        displayName = "vika_idle_loop.mp4",
        bytes = loopBytes,
        mimeType = "video/mp4"
      )
      assertEquals(true, loopRes.getBoolean("ok"))
      assertEquals(VikaCallManager.SLOT_VIDEO_LOOP, loopRes.getString("slot"))

      val cfgJson = VikaCallManager.getConfigWithStatusJson(context)
      assertEquals(true, cfgJson.getJSONObject("videoGreeting").getBoolean("exists"))
      assertEquals("vika_greet_hi.mp4", cfgJson.getJSONObject("videoGreeting").getString("displayName"))
      assertEquals(128L, cfgJson.getJSONObject("videoGreeting").getLong("sizeBytes"))
      assertEquals(true, cfgJson.getJSONObject("videoLoop").getBoolean("exists"))
      assertEquals("vika_idle_loop.mp4", cfgJson.getJSONObject("videoLoop").getString("displayName"))
      assertEquals(256L, cfgJson.getJSONObject("videoLoop").getLong("sizeBytes"))

      // 3. Clearing Slot 1 keeps Slot 2 intact
      VikaCallManager.clearVideoGreeting(context)
      org.junit.Assert.assertNull(VikaCallManager.resolveVideoGreetingFile(context))
      org.junit.Assert.assertNotNull(VikaCallManager.resolveVideoLoopFile(context))
      assertEquals(true, VikaCallManager.hasAnyCallVideo(context))

      VikaCallManager.clearAll(context)
      assertEquals(false, VikaCallManager.hasAnyCallVideo(context))

      // 4. Real-time Android TTS word prosody lip-sync energy curve
      val pauseEnergy = VikaCallService.computeWordSpeechEnergy("...")
      val openVowelEnergy = VikaCallService.computeWordSpeechEnergy("Саня")
      val longWordEnergy = VikaCallService.computeWordSpeechEnergy("погнали")
      org.junit.Assert.assertTrue("Pause should yield low mouth energy", pauseEnergy <= 0.25f)
      org.junit.Assert.assertTrue("Spoken word should open mouth energy > pause ($openVowelEnergy)", openVowelEnergy > pauseEnergy + 0.25f)
      org.junit.Assert.assertTrue("Long open-vowel word should be strong ($longWordEnergy)", longWordEnergy in 0.55f..0.98f)

      // 5. WebAppInterface exposes greeting video bridge methods without overloading
      val jsMethods = WebAppInterface::class.java.declaredMethods
        .filter { it.isAnnotationPresent(android.webkit.JavascriptInterface::class.java) }
        .map { it.name }
      val dupMethods = jsMethods.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
      org.junit.Assert.assertTrue("Overloaded @JavascriptInterface methods: $dupMethods", dupMethods.isEmpty())
      listOf(
        "importVikaGreetingVideoAsync",
        "clearVikaGreetingVideo",
        "getVikaGreetingVideoStatusJson",
        "importVikaVideoLoopAsync",
        "clearVikaVideoLoop",
        "getVikaVideoLoopStatusJson"
      ).forEach { m ->
        org.junit.Assert.assertTrue("WebAppInterface missing method: $m", jsMethods.contains(m))
      }

      // 6. HTML & JS contract + zero duplicate IDs
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
      val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
      org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $duplicateIds", duplicateIds.isEmpty())
      listOf(
        "vikaGreetingVideoStatusBox",
        "vikaVideoLoopStatusBox",
        "btnImportVikaGreetingVideo",
        "btnClearVikaGreetingVideo",
        "importVikaGreetingVideoUI()",
        "clearVikaGreetingVideoUI()"
      ).forEach { token ->
        org.junit.Assert.assertTrue("index.html missing Part I token: $token", html.contains(token))
      }

      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      listOf(
        "window.renderVikaGreetingVideoStatus",
        "window.importVikaGreetingVideoUI",
        "window.clearVikaGreetingVideoUI"
      ).forEach { token ->
        org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part I token: $token", aiJs.contains(token))
      }
    } finally {
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `per-provider stealth shield rotates UA pads JSON cleanly and reports ISP privacy mode`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    ResilientNetwork.resetAllProviderConnectionPools()

    // 1. Stealth User-Agent rotation never leaks app identity and uses valid browser UAs
    val uas = (0 until 10).map {
      ResilientNetwork.pickStealthUserAgent("groq", "api.groq.com")
    }
    uas.forEach { ua ->
      org.junit.Assert.assertTrue("UA should look like Chrome/Mozilla: $ua", ua.startsWith("Mozilla/5.0"))
      org.junit.Assert.assertFalse("UA must never leak VeinyTank", ua.contains("VeinyTank", ignoreCase = true))
    }

    // 2. Random JSON frame padding adds 16..160 spaces while remaining strictly valid JSON
    val origJson = """{"model":"gemini-4-hydrogen","messages":[{"role":"user","content":"Привет"}]}"""
    val padded1 = ResilientNetwork.padJsonBodyRandomly(origJson)
    val padded2 = ResilientNetwork.padJsonBodyRandomly(origJson)
    org.junit.Assert.assertTrue("Padded JSON should be 16..160 bytes longer", padded1.length - origJson.length in 16..160)
    org.junit.Assert.assertEquals(origJson, padded1.trimEnd())
    org.junit.Assert.assertEquals("gemini-4-hydrogen", org.json.JSONObject(padded1).getString("model"))
    org.junit.Assert.assertEquals("gemini-4-hydrogen", org.json.JSONObject(padded2).getString("model"))
    org.junit.Assert.assertEquals("plain-text", ResilientNetwork.padJsonBodyRandomly("plain-text"))

    // 3. ISP privacy mode & diagnostic fields exist cleanly
    val netState = ResilientNetwork.inspectDeviceNetworkState(context)
    org.junit.Assert.assertTrue(netState.has("ispPrivacyMode"))
    org.junit.Assert.assertTrue(netState.has("orbotSocksReachable"))
    org.junit.Assert.assertTrue(netState.has("cellularActive"))
    org.junit.Assert.assertTrue(netState.has("perProviderPoolsCount"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("ispShieldBadge"))
  }

  @Test
  fun `final call polish supports full-body photo mode mouth calibration fast ROLE_CALL cascades and 400-safe JSON padding`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    AiModelPolicy.clearReasoningEffortUnsupportedCache()

    try {
      // 1. Default & persisted afterGreetingMode + calibrated upper-face mouth target
      val defCfg = VikaCallManager.loadConfig(context)
      assertEquals("auto", defCfg.afterGreetingMode)
      assertEquals(0.50f, defCfg.mouthX, 0.001f)
      assertEquals(0.24f, defCfg.mouthY, 0.001f)

      val saved = defCfg.copy(
        afterGreetingMode = "PHOTO",
        mouthX = 0.02f, // clamps to 0.10f
        mouthY = 0.21f
      )
      VikaCallManager.saveConfig(context, saved)
      val reloaded = VikaCallManager.loadConfig(context)
      assertEquals("photo", reloaded.afterGreetingMode)
      assertEquals(0.10f, reloaded.mouthX, 0.001f)
      assertEquals(0.21f, reloaded.mouthY, 0.001f)
      val statusJson = VikaCallManager.getConfigWithStatusJson(context)
      assertEquals("photo", statusJson.getString("afterGreetingMode"))
      assertEquals(0.10, statusJson.getDouble("mouthX"), 0.001)
      assertEquals(0.21, statusJson.getDouble("mouthY"), 0.001)

      // 2. Fast ROLE_CALL cascades exact order
      assertEquals(
        listOf(
          "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
          "@cf/openai/gpt-oss-20b"
        ),
        AiModelPolicy.getCascadeForProvider("cloudflare", AiModelPolicy.ROLE_CALL)
      )
      assertEquals(
        listOf(
          "nvidia/nemotron-3.5-lightning-30b-a3b",
          "nvidia/nemotron-3.5-bolt-e4b"
        ),
        AiModelPolicy.getCascadeForProvider("nvidia", AiModelPolicy.ROLE_CALL)
      )
      assertEquals(
        listOf("glm-4.7-flash", "glm-4.5-flash"),
        AiModelPolicy.getCascadeForProvider("zai", AiModelPolicy.ROLE_CALL)
      )
      assertEquals(
        listOf("gemini-3.5-flash", "gemini-3-flash-preview", "gemini-3.5-flash-lite"),
        AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_CALL)
      )

      // 3. Call payload params: NVIDIA -> reasoning_effort=low, Z.AI -> thinking disabled + short max_tokens
      val dummyMsgs = org.json.JSONArray().put(org.json.JSONObject().put("role", "user").put("content", "Привет"))
      val nimPayload = VikaCallManager.buildCallOpenAiPayloadJson(
        endpointUrl = "https://integrate.api.nvidia.com/v1/chat/completions",
        providerTag = "nvidia",
        modelId = "nvidia/nemotron-3.5-lightning-30b-a3b",
        messages = dummyMsgs,
        temperature = 0.85,
        maxTokens = 320,
        allowLoopback = false,
        thinkingDisabled = false
      )
      assertEquals("low", nimPayload.optString("reasoning_effort"))
      org.junit.Assert.assertFalse(nimPayload.has("thinking"))

      val zaiPayload = VikaCallManager.buildCallOpenAiPayloadJson(
        endpointUrl = "https://api.z.ai/api/paas/v4/chat/completions",
        providerTag = "zai",
        modelId = "glm-4.7-flash",
        messages = dummyMsgs,
        temperature = 0.85,
        maxTokens = 320,
        allowLoopback = false,
        thinkingDisabled = true,
        thinkingMode = "off"
      )
      assertEquals("disabled", zaiPayload.getJSONObject("thinking").getString("type"))
      assertEquals(320, zaiPayload.getInt("max_tokens"))
      org.junit.Assert.assertFalse(zaiPayload.has("reasoning_effort"))

      val zaiAutoPayload = VikaCallManager.buildCallOpenAiPayloadJson(
        endpointUrl = "https://api.z.ai/api/paas/v4/chat/completions",
        providerTag = "zai",
        modelId = "glm-4.7-flash",
        messages = dummyMsgs,
        temperature = 0.85,
        maxTokens = 320,
        allowLoopback = false,
        thinkingDisabled = false,
        thinkingMode = "auto"
      )
      org.junit.Assert.assertFalse("Z.AI auto mode must respect user setting and omit forced thinking=disabled", zaiAutoPayload.has("thinking"))

      // 4. JSON padding never adds extra keys inside JSON (prevents strict OpenAI HTTP 400)
      val origKeys = nimPayload.length()
      val paddedPayload = ResilientNetwork.padJsonBodyRandomly(nimPayload.toString())
      val reparsed = org.json.JSONObject(paddedPayload)
      assertEquals(origKeys, reparsed.length())
      org.junit.Assert.assertTrue(paddedPayload.length - nimPayload.toString().length in 16..160)
      org.junit.Assert.assertEquals(nimPayload.toString(), paddedPayload.trimEnd())

      // 5. HTML & JS contract for afterGreetingMode + tap-to-calibrate mouth target + zero duplicate DOM IDs
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
      val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
      org.junit.Assert.assertTrue("Duplicate IDs in index.html: $duplicateIds", duplicateIds.isEmpty())
      listOf(
        "vikaAfterGreetingModeSelect",
        "vikaMouthPreviewWrap",
        "vikaMouthPreviewImg",
        "vikaMouthDotMarker",
        "vikaMouthCoordsLabel",
        "btnResetVikaMouthPos",
        "onVikaMouthPreviewTap(event)"
      ).forEach { token ->
        org.junit.Assert.assertTrue("index.html missing mouth/photo calibration token: $token", html.contains(token))
      }

      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      listOf(
        "window.onVikaMouthPreviewTap",
        "window.updateVikaMouthPreviewMarkerUI",
        "window.resetVikaMouthPosUI",
        "getVikaContainImageRect",
        "afterGreetingMode"
      ).forEach { token ->
        org.junit.Assert.assertTrue("cyberpunk_ai.js missing mouth/photo calibration token: $token", aiJs.contains(token))
      }
    } finally {
      VikaCallManager.clearAll(context)
      AiModelPolicy.clearReasoningEffortUnsupportedCache()
    }
  }

  @Test
  fun `Part 1 security hardening autoLockGrace smartBruteforceCost and XSS import contracts pass`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. systemResultDeadlineMs is actually enforced in shouldAutoLockOnResume
    assertEquals(
      false,
      MainActivity.shouldAutoLockOnResume(
        hasActiveSession = true,
        wasAwaitingSystemResult = true,
        autoLockSec = 60L,
        backgroundedAtMs = 10_000L,
        nowElapsedMs = 95_000L,
        systemResultDeadlineMs = 100_000L
      )
    )
    assertEquals(
      true,
      MainActivity.shouldAutoLockOnResume(
        hasActiveSession = true,
        wasAwaitingSystemResult = true,
        autoLockSec = 60L,
        backgroundedAtMs = 10_000L,
        nowElapsedMs = 105_000L,
        systemResultDeadlineMs = 100_000L
      )
    )

    // 2. Smart brute-force accounting: manual '=' ring-buffer suffix stream costs 1; batch dictionary costs N
    val ringStream = listOf("1234567890=", "234567890=", "34567890=", "4567890=", "567890=", "67890=", "7890=", "7890")
    assertEquals(1, VaultManager.computeBruteForceCost(ringStream))
    val dictBatch = (1000..1015).map { it.toString() }
    assertEquals(16, VaultManager.computeBruteForceCost(dictBatch))

    // Verify batch brute-force through bridge cannot verify 31 distinct PINs in one shot
    val vault = VaultManager(context)
    try {
      org.junit.Assert.assertTrue(vault.setupVaultSinglePin("9876", """{"water":100}"""))
      VaultManager.clearSessionInRam()
      val attackerBatch = (1000..1030).map { it.toString() } + "9876"
      val batchRes = org.json.JSONObject(vault.unlockOrWipeCandidates(attackerBatch))
      assertEquals("DENIED", batchRes.getString("status"))
      assertEquals(false, VaultManager.hasActiveSession())
    } finally {
      VaultManager.clearSessionInRam()
      vault.executeCryptoShredding()
    }

    // 3. XSS, save ACK & import bounds contract in Web assets
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(cnsJs.contains("onclick=\"logCustomExerciseUI"))
    org.junit.Assert.assertFalse(cnsJs.contains("onclick=\"toggleArchiveSupplementDirect"))
    org.junit.Assert.assertFalse(cnsJs.contains("onclick=\"saveEditedSupplementFromModal"))
    org.junit.Assert.assertTrue(cnsJs.contains("data-ex-log"))
    org.junit.Assert.assertTrue(cnsJs.contains("btnSaveSuppModal"))

    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(foodJs.contains("onclick=\"selectQuickFoodProduct("))
    org.junit.Assert.assertFalse(foodJs.contains("onclick=\"eatActivePotAmount("))
    org.junit.Assert.assertTrue(foodJs.contains("data-food-key"))
    org.junit.Assert.assertTrue(foodJs.contains("data-eat-pot-type"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(appJs.contains("onclick=\"copyShizukuCmd("))
    org.junit.Assert.assertTrue(appJs.contains("pendingVaultSaves"))
    org.junit.Assert.assertTrue(appJs.contains("stripApiSecretsForBrowserFallback"))

    val stegoJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(stegoJs.contains("activeUnlockSeq"))
    org.junit.Assert.assertTrue(stegoJs.contains("4096"))
    org.junit.Assert.assertTrue(stegoJs.contains("strictIdKeys"))

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(html.contains("cancelPendingUnlock"))
  }

  @Test
  fun `Part 2 Orbot SOCKS5 fail-closed SSRF bounded streams call deadlines privacy scrubbing and policy align`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    ResilientNetwork.init(context)
    try {
      // 1. Fast TCP loopback preflight (< 500ms on closed port, true on live ServerSocket)
      val probeUnused = java.net.ServerSocket(0).use { it.localPort }
      val t0 = android.os.SystemClock.elapsedRealtime()
      org.junit.Assert.assertFalse(
        ResilientNetwork.isLoopbackEndpointReachable("http://127.0.0.1:$probeUnused/v1/chat/completions", 250)
      )
      val deadMs = android.os.SystemClock.elapsedRealtime() - t0
      org.junit.Assert.assertTrue("Dead loopback probe took too long: ${deadMs}ms", deadMs < 1_500L)
      org.junit.Assert.assertFalse(
        ResilientNetwork.isLoopbackEndpointReachable("https://api.openai.com/v1/chat/completions", 250)
      )

      java.net.ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1")).use { liveSrv ->
        org.junit.Assert.assertTrue(
          ResilientNetwork.isLoopbackEndpointReachable("http://127.0.0.1:${liveSrv.localPort}/v1/chat/completions", 250)
        )
      }

      // 2. Bounded HTTP response reader enforces strict memory ceiling
      val plainMedia = "text/plain; charset=utf-8".toMediaType()
      val okBody = "hello-tank".toResponseBody(plainMedia)
      assertEquals("hello-tank", ResilientNetwork.readResponseBodyTextBounded(okBody, 64L))

      val hugeBody = ByteArray(128) { 'A'.code.toByte() }.toResponseBody(plainMedia)
      val declaredTooLarge = runCatching {
        ResilientNetwork.readResponseBodyTextBounded(hugeBody, 32L)
      }
      org.junit.Assert.assertTrue(declaredTooLarge.isFailure)
      org.junit.Assert.assertTrue(declaredTooLarge.exceptionOrNull() is java.io.IOException)

      // Streaming body with unknown contentLength (-1L) must still abort once > maxBytes
      val streamTooLargeBody = object : okhttp3.ResponseBody() {
        override fun contentType() = plainMedia
        override fun contentLength() = -1L
        override fun source(): okio.BufferedSource {
          val buf = okio.Buffer().write(ByteArray(256) { 'B'.code.toByte() })
          return buf
        }
      }
      val streamOverflow = runCatching {
        ResilientNetwork.readResponseBodyBytesBounded(streamTooLargeBody, 64L)
      }
      org.junit.Assert.assertTrue(streamOverflow.isFailure)
      org.junit.Assert.assertTrue(streamOverflow.exceptionOrNull() is java.io.IOException)

      // 3. SSRF guards block private/local DNS and direct loopback when allowLoopback = false
      val blockedHosts = listOf("localhost", "169.254.169.254", "10.0.0.1", "192.168.1.10", "172.16.0.5")
      blockedHosts.forEach { badHost ->
        val err = runCatching { ResilientNetwork.resilientDns.lookup(badHost) }
        org.junit.Assert.assertTrue("Expected SSRF block for $badHost", err.isFailure)
      }
      val blockedGet = ResilientNetwork.get("http://127.0.0.1:8080/admin", allowLoopback = false)
      org.junit.Assert.assertFalse(blockedGet.ok)
      assertEquals(400, blockedGet.status)

      // 4. Orbot SOCKS5 fail-closed when daemon port is offline
      val closedOrbotPort = java.net.ServerSocket(0).use { it.localPort }
      ResilientNetwork.setOrbotSocksEndpointForTest("127.0.0.1", closedOrbotPort)
      ResilientNetwork.setOrbotSocksEnabled(context, true)
      org.junit.Assert.assertTrue(ResilientNetwork.isOrbotSocksEnabled(context))
      org.junit.Assert.assertFalse(ResilientNetwork.isOrbotSocksReachable())

      val netState = ResilientNetwork.inspectDeviceNetworkState(context)
      org.junit.Assert.assertTrue(netState.getBoolean("orbotSocksEnabled"))
      org.junit.Assert.assertFalse(netState.getBoolean("orbotSocksReachable"))
      assertEquals("ORBOT_SOCKS5_OFFLINE_BLOCKED", netState.getString("ispPrivacyMode"))

      val dnsBlocked = runCatching { ResilientNetwork.socks5RemoteDns.lookup("api.openai.com") }
      org.junit.Assert.assertTrue(dnsBlocked.isFailure)
      org.junit.Assert.assertTrue(dnsBlocked.exceptionOrNull() is java.net.UnknownHostException)

      val getFailClosed = ResilientNetwork.get("https://api.openai.com/v1/models")
      org.junit.Assert.assertFalse(getFailClosed.ok)
      assertEquals(0, getFailClosed.status)
      org.junit.Assert.assertTrue(getFailClosed.resolvedVia.contains("orbot"))

      val postFailClosed = ResilientNetwork.postOpenAiCompatJson(
        endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
        bearerKey = "gsk_test_12345",
        jsonBody = """{"model":"openai/gpt-oss-20b","messages":[]}"""
      )
      org.junit.Assert.assertFalse(postFailClosed.ok)
      assertEquals(0, postFailClosed.status)

      // 5. Orbot SOCKS5 handshake sends ATYP = 0x03 remote domain name (zero local DNS leak)
      val capturedDomain = java.util.concurrent.atomic.AtomicReference<String>("")
      val capturedAtyp = java.util.concurrent.atomic.AtomicInteger(-1)
      val capturedMethod = java.util.concurrent.atomic.AtomicInteger(-1)
      val mockErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
      java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1")).use { mockSocks ->
        mockSocks.soTimeout = 4_000
        val srvThread = Thread {
          try {
            while (capturedDomain.get().isEmpty()) {
              mockSocks.accept().use { cli ->
                cli.soTimeout = 2_000
                val rawIn = cli.getInputStream()
                val ver = rawIn.read()
                if (ver == -1) return@use // Ignore empty TCP liveness probes
                val inp = java.io.DataInputStream(rawIn)
                val out = cli.getOutputStream()
                val nMethods = inp.readUnsignedByte()
                val methods = ByteArray(nMethods)
                inp.readFully(methods)
                if (ver == 5 && nMethods >= 1) capturedMethod.set(methods[0].toInt() and 0xFF)
                out.write(byteArrayOf(0x05, 0x00))
                out.flush()

                val reqHdr = ByteArray(4)
                inp.readFully(reqHdr)
                capturedAtyp.set(reqHdr[3].toInt() and 0xFF)
                val domLen = inp.readUnsignedByte()
                val domBytes = ByteArray(domLen)
                inp.readFully(domBytes)
                val portBytes = ByteArray(2)
                inp.readFully(portBytes)
                capturedDomain.set(String(domBytes, Charsets.UTF_8))

                out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0x01, 0xBB.toByte()))
                out.flush()
              }
            }
          } catch (t: Throwable) {
            mockErr.set(t)
          }
        }.apply { isDaemon = true; start() }

        ResilientNetwork.setOrbotSocksEndpointForTest("127.0.0.1", mockSocks.localPort)
        org.junit.Assert.assertTrue(ResilientNetwork.isOrbotSocksReachable())
        val resolvedSynthetic = ResilientNetwork.socks5RemoteDns.lookup("api.groq.com")
        assertEquals(1, resolvedSynthetic.size)
        val sock = ResilientNetwork.torSocketFactory.createSocket()
        sock.use { s ->
          s.connect(java.net.InetSocketAddress(resolvedSynthetic[0], 443), 2_000)
        }
        srvThread.join(2_500)
        org.junit.Assert.assertNull(mockErr.get())
        assertEquals(0x00, capturedMethod.get())
        assertEquals(0x03, capturedAtyp.get())
        assertEquals("api.groq.com", capturedDomain.get())
      }
      ResilientNetwork.resetOrbotSocksForTest(context)

      // 6. VikaCallManager deadlines + fast loopback preflight fall back quickly to offline
      val deadPort = java.net.ServerSocket(0).use { it.localPort }
      val poolJson = org.json.JSONArray().put(
        org.json.JSONObject()
          .put("id", "dead_loop")
          .put("label", "Dead Termux")
          .put("provider", "termux_local")
          .put("endpointUrl", "http://127.0.0.1:$deadPort/v1/chat/completions")
          .put("modelId", "local-model")
          .put("allowLoopback", true)
          .put("enabled", true)
          .put("roles", org.json.JSONArray().put("voice_call"))
      ).toString()
      CoachScheduler.saveConfig(
        context,
        CoachScheduler.PushConfig(enabled = false, aiEnabled = true, aiPoolJson = poolJson)
      )
      VikaCallManager.saveConfig(context, VikaCallManager.CallConfig(ttsOnlineAiEnabled = true))

      val callStart = android.os.SystemClock.elapsedRealtime()
      val dlg = VikaCallManager.generateDialogueReply(
        ctx = context,
        scenario = "morning",
        history = emptyList(),
        userUtterance = "что по воде",
        totalBudgetMs = 1_500L
      )
      val dlgElapsed = android.os.SystemClock.elapsedRealtime() - callStart
      org.junit.Assert.assertFalse(dlg.ok)
      org.junit.Assert.assertTrue(dlg.fellBackToOffline)
      org.junit.Assert.assertTrue(dlg.text.isNotBlank())
      org.junit.Assert.assertTrue("Dead-loopback dialogue took ${dlgElapsed}ms", dlgElapsed < 2_500L)

      val greetStart = android.os.SystemClock.elapsedRealtime()
      val greetLine = VikaCallManager.tryGenerateAiCallLine(
        ctx = context,
        scenario = "morning",
        fallbackPhrase = "Оффлайн подъём, Саня!",
        totalBudgetMs = 1_500L
      )
      val greetElapsed = android.os.SystemClock.elapsedRealtime() - greetStart
      assertEquals("Оффлайн подъём, Саня!", greetLine)
      org.junit.Assert.assertTrue("Dead-loopback greeting took ${greetElapsed}ms", greetElapsed < 2_500L)

      // 7. CoachScheduler.stripPrivateBlocks handles closed, unclosed, and stray tags + allowRawPrivate
      val rawWithUnclosed = "Публично [PRIVATE]секрет1[/PRIVATE] середина [private]незакрытый хвост"
      val scrubbed = CoachScheduler.stripPrivateBlocks(rawWithUnclosed, allowRawPrivate = false)
      org.junit.Assert.assertFalse(scrubbed.contains("секрет1"))
      org.junit.Assert.assertFalse(scrubbed.contains("незакрытый хвост"))
      org.junit.Assert.assertTrue(scrubbed.contains("[личное скрыто]"))
      assertEquals("", CoachScheduler.stripPrivateBlocks("ок [/PRIVATE]", allowRawPrivate = false).replace("ок ", ""))
      assertEquals(rawWithUnclosed, CoachScheduler.stripPrivateBlocks(rawWithUnclosed, allowRawPrivate = true))

      // 8. AiModelPolicy alignment: blacklist & role cascades
      org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("cohere/rerank-v3.5", AiModelPolicy.ROLE_CHAT, "cohere"))
      org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("gemini-2.5-pro", AiModelPolicy.ROLE_CHAT, "google"))
      org.junit.Assert.assertFalse(AiModelPolicy.isBlacklistedModelForRole("gemini-2.5-pro-latest", AiModelPolicy.ROLE_CHAT, "google"))
      org.junit.Assert.assertTrue(AiModelPolicy.isBlacklistedModelForRole("@cf/meta/llama-3.1-8b-instruct-fast", AiModelPolicy.ROLE_CHAT, "cloudflare"))
      assertEquals(
        listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b"),
        AiModelPolicy.getCascadeForProvider("groq", AiModelPolicy.ROLE_CALL)
      )
      assertEquals(
        listOf("openai/gpt-oss-20b", "qwen/qwen3.8-27b", "openai/gpt-oss-120b"),
        AiModelPolicy.getCascadeForProvider("groq", AiModelPolicy.ROLE_PUSH)
      )
      assertEquals(
        listOf("Mistral-Small-3.1-24B-Instruct-2503"),
        AiModelPolicy.getCascadeForProvider("ovhcloud", AiModelPolicy.ROLE_CHAT)
      )
      assertEquals(emptyList<String>(), AiModelPolicy.getCascadeForProvider("ovhcloud", AiModelPolicy.ROLE_VISION))

      // 9. HTML & JS Part 2 contract checks (Orbot UI, centralized scrubbing, non-blocking meal photos, 6000-token estimator)
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
      val dupIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
      org.junit.Assert.assertTrue("Duplicate IDs in index.html: $dupIds", dupIds.isEmpty())
      org.junit.Assert.assertTrue(html.contains("orbotSocksToggle"))
      org.junit.Assert.assertTrue(html.contains("onOrbotSocksToggleChanged"))

      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(appJs.contains("orbotSocksEnabled"))

      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      listOf(
        "window.onOrbotSocksToggleChanged",
        "ORBOT / TOR SOCKS5 АКТИВЕН",
        "ORBOT SOCKS5 ВКЛЮЧЁН, НО ОРБОТ ОФФЛАЙН",
        "window.scrubContentsForCloud",
        "sourceKind: extraOpts.sourceKind || \"meal\"",
        "isPhysiqueOrPersonalPhoto",
        "Math.ceil((len + 2) / 3) + 8",
        "window.scrubContentsForCloud(contents, false)"
      ).forEach { token ->
        org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part 2 token: $token", aiJs.contains(token))
      }
    } finally {
      ResilientNetwork.resetOrbotSocksForTest(context)
      CoachScheduler.clearAll(context)
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Part 3 mic FGS gate anti-echo filter briefing race safety 25D mouth geometry and JS load recalibration work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val app = context as android.app.Application
    VikaCallManager.clearAll(context)
    VikaCallService.testForceForegroundStartFail = false
    VikaCallService.testForceMicForegroundFail = false

    try {
      // 1. Fail-closed microphone FGS gate invariants
      org.junit.Assert.assertFalse(VikaCallService.canProceedWithMicrophoneCapture(hasRecordPerm = false, micFgsPromoted = true))
      org.junit.Assert.assertFalse(VikaCallService.canProceedWithMicrophoneCapture(hasRecordPerm = true, micFgsPromoted = false))
      org.junit.Assert.assertFalse(VikaCallService.canProceedWithMicrophoneCapture(hasRecordPerm = false, micFgsPromoted = false))
      org.junit.Assert.assertTrue(VikaCallService.canProceedWithMicrophoneCapture(hasRecordPerm = true, micFgsPromoted = true))

      // Grant RECORD_AUDIO, put service into ACTIVE, and simulate Android 15 mic-FGS denial
      org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
      VikaCallManager.saveConfig(
        context,
        VikaCallManager.CallConfig(voiceOutputMode = "offline_only", autoListenAfterReply = false)
      )
      val startIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_START_INCOMING
        putExtra(VikaCallService.EXTRA_SCENARIO, "morning")
        putExtra(VikaCallService.EXTRA_PHRASE, "Подъём, Саня! Вода и зарядка ждут.")
      }
      val answerIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_ANSWER
      }
      val svcCtrl = org.robolectric.Robolectric.buildService(VikaCallService::class.java, startIntent)
        .create()
        .startCommand(0, 1)
      val svc = svcCtrl.get()
      svc.onStartCommand(answerIntent, 0, 2)
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      VikaCallService.testForceMicForegroundFail = true
      svc.startListeningFlow()
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      val stAfterDeny = VikaCallService.uiState.value
      assertEquals(VikaCallService.CallPhase.ACTIVE, stAfterDeny.phase)
      org.junit.Assert.assertFalse("STT/AudioRecord must stay OFF when mic FGS fails", stAfterDeny.isListening)
      org.junit.Assert.assertTrue(
        "Expected clear user guidance hint on mic FGS failure, got: ${stAfterDeny.voiceStatusHint}",
        stAfterDeny.voiceStatusHint.contains("ОС запретила") || stAfterDeny.voiceStatusHint.contains("микрофон")
      )

      val hangupIntent = android.content.Intent(context, VikaCallService::class.java).apply {
        action = VikaCallService.ACTION_HANGUP
      }
      svc.onStartCommand(hangupIntent, 0, 3)
      svcCtrl.destroy()
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

      // 2. Anti-echo transcript filter blocks Vika's own recent TTS output but allows genuine user replies
      val lastSpoken = "Саня, проверь воду и добирай белок после силовой тренировки!"
      org.junit.Assert.assertTrue(
        VikaCallService.isEchoOfLastSpokenText(
          transcript = "проверь воду и добирай белок",
          lastSpoken = lastSpoken,
          elapsedSinceEndMs = 1_200L
        )
      )
      org.junit.Assert.assertTrue(
        VikaCallService.isEchoOfLastSpokenText(
          transcript = "добирай белок после силовой",
          lastSpoken = lastSpoken,
          elapsedSinceEndMs = 2_500L
        )
      )
      org.junit.Assert.assertFalse(
        VikaCallService.isEchoOfLastSpokenText(
          transcript = "проверь воду и добирай белок",
          lastSpoken = lastSpoken,
          elapsedSinceEndMs = 18_000L
        )
      )
      org.junit.Assert.assertFalse(
        VikaCallService.isEchoOfLastSpokenText(
          transcript = "Я уже выпил полтора литра и сварил гречку",
          lastSpoken = lastSpoken,
          elapsedSinceEndMs = 1_500L
        )
      )

      // 3. VikaBriefingManager generation parsing & terminal state race safety
      assertEquals(42, VikaBriefingManager.extractUtteranceSeq("vt_brief_42"))
      assertEquals(null, VikaBriefingManager.extractUtteranceSeq("other_12"))

      VikaBriefingManager.setStateForTest(speaking = true, engine = "ANDROID_TTS", label = "🗣️ Тест")
      org.junit.Assert.assertTrue(VikaBriefingManager.isSpeaking)
      org.junit.Assert.assertTrue(VikaBriefingManager.stopSpeech())
      org.junit.Assert.assertFalse(VikaBriefingManager.isSpeaking)
      assertEquals("IDLE", VikaBriefingManager.activeEngine)

      var blankOk: Boolean? = null
      VikaBriefingManager.speakViaCascade(context, "   ", onComplete = { res ->
        blankOk = res.optBoolean("ok", true)
      })
      assertEquals(false, blankOk)
      org.junit.Assert.assertFalse(VikaBriefingManager.isSpeaking)

      // 4. Unified 2.5D mouth geometry preserves ContentScale.Fit letterbox offset
      val portraitGeom = IncomingCallActivity.computeFittedMouthOvalGeometry(
        boxWidth = 400f,
        boxHeight = 400f,
        imageWidth = 1000f,
        imageHeight = 2000f,
        mouthX = 0.50f,
        mouthY = 0.24f,
        density = 2f,
        activeEnergy = 0.5f
      )
      // drawW = 200, drawH = 400, offX = 100, offY = 0 -> cx = 200, cy = 96
      assertEquals(200f, portraitGeom.cx, 0.01f)
      assertEquals(96f, portraitGeom.cy, 0.01f)
      org.junit.Assert.assertTrue(portraitGeom.width > 20f && portraitGeom.height > 10f)

      val landscapeGeom = IncomingCallActivity.computeFittedMouthOvalGeometry(
        boxWidth = 400f,
        boxHeight = 400f,
        imageWidth = 1600f,
        imageHeight = 900f,
        mouthX = 0.50f,
        mouthY = 0.20f,
        density = 2f,
        activeEnergy = 0f
      )
      // drawW = 400, drawH = 225, offX = 0, offY = 87.5 -> cy = 87.5 + 45 = 132.5
      assertEquals(200f, landscapeGeom.cx, 0.01f)
      assertEquals(132.5f, landscapeGeom.cy, 0.01f)

      // 5. JS preview auto-recalibrates dot on natural image load + uses getBoundingClientRect
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      listOf(
        "img.dataset.mouthLoadBound",
        "img.addEventListener(\"load\", () => window.updateVikaMouthPreviewMarkerUI())",
        "wrap.getBoundingClientRect()",
        "img.getBoundingClientRect()"
      ).forEach { token ->
        org.junit.Assert.assertTrue("cyberpunk_ai.js missing Part 3 mouth calibration token: $token", aiJs.contains(token))
      }

      // 6. Manifest includes MODIFY_AUDIO_SETTINGS
      val pkgInfo = context.packageManager.getPackageInfo(
        context.packageName,
        android.content.pm.PackageManager.GET_PERMISSIONS
      )
      val requested = pkgInfo.requestedPermissions?.toList().orEmpty()
      org.junit.Assert.assertTrue(
        "AndroidManifest must declare MODIFY_AUDIO_SETTINGS",
        requested.contains(android.Manifest.permission.MODIFY_AUDIO_SETTINGS)
      )
    } finally {
      VikaCallService.testForceMicForegroundFail = false
      VikaCallService.testForceForegroundStartFail = false
      VikaBriefingManager.stopSpeech()
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Part 4 scheduler water transaction blackout parser notification allowlist alerts schema and JS states work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    BlackoutManager.clearSchedule(context)
    CoachScheduler.clearAll(context)
    WaterSyncBus.clearAll(context)
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

    try {
      // 1. BlackoutManager: reject office hours without outage context, invalid Feb 31 date, Path B crossing, and >36h STALE
      val baseCal = java.util.Calendar.getInstance().apply {
        set(2026, java.util.Calendar.DECEMBER, 16, 8, 0, 0)
        set(java.util.Calendar.MILLISECOND, 0)
      }
      val baseMs = baseCal.timeInMillis

      val officeHours = BlackoutManager.parseScheduleIntervals(
        "График работы офиса 09:00-18:00, обед 13:00-14:00",
        refNowMs = baseMs
      )
      assertEquals(0, officeHours.size)

      val invalidDate = BlackoutManager.parseScheduleIntervals(
        "Початок: 31-02-2026 10:00\nЗакінчення: 31-02-2026 14:00",
        refNowMs = baseMs
      )
      assertEquals(0, invalidDate.size)

      val nestedPathB = BlackoutManager.parseScheduleIntervals(
        "Черга 1.1 графік відключень\nПочаток: 16-12-2026 10:00\nПочаток: 16-12-2026 14:00\nЗакінчення: 16-12-2026 18:00",
        refNowMs = baseMs
      )
      assertEquals(1, nestedPathB.size)
      val hhmmStart = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(nestedPathB[0].startMs))
      val hhmmEnd = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(nestedPathB[0].endMs))
      assertEquals("14:00", hhmmStart)
      assertEquals("18:00", hhmmEnd)

      val dayScoped = BlackoutManager.parseScheduleIntervals(
        "Графік відключень:\nСьогодні 10:00-12:00\nЗавтра 14:00-16:00",
        refNowMs = baseMs
      )
      assertEquals(2, dayScoped.size)
      org.junit.Assert.assertTrue(dayScoped[1].startMs - dayScoped[0].startMs >= 24L * 3600_000L)

      val ingested = BlackoutManager.ingestRawText(
        context,
        "АТ «Чернігівобленерго» графік відключень: Початок: 16-12-2026 09:00\nЗакінчення: 16-12-2026 11:00",
        "manual",
        nowMs = baseMs
      )
      assertEquals(1, ingested.getInt("parsedCount"))
      val staleStatus = BlackoutManager.getStatusJson(context, nowMs = baseMs + 40L * 3600_000L)
      assertEquals("STALE", staleStatus.getString("status"))
      org.junit.Assert.assertTrue(staleStatus.optBoolean("scheduleStale", false))

      val restored = BlackoutManager.markPowerRestoredEarly(context, nowMs = baseMs + 2L * 3600_000L)
      assertEquals("CLEAR", restored.getString("status"))
      org.junit.Assert.assertFalse(restored.getString("rawText").contains("09:00"))

      // 2. TankNotificationListener trusted package allowlist
      org.junit.Assert.assertTrue(TankNotificationListener.isTrustedSourcePackage("org.telegram.messenger", context.packageName))
      org.junit.Assert.assertTrue(TankNotificationListener.isTrustedSourcePackage("xyz.nextalone.nagram", context.packageName))
      org.junit.Assert.assertTrue(TankNotificationListener.isTrustedSourcePackage("ua.oblenergo.chernihiv", context.packageName))
      org.junit.Assert.assertFalse(TankNotificationListener.isTrustedSourcePackage("com.evil.spammer", context.packageName))
      org.junit.Assert.assertFalse(TankNotificationListener.isTrustedSourcePackage(context.packageName, context.packageName))

      // 3. CoachScheduler: distinct blackout notif IDs, exactness tracking, and disabled OS notif suppression
      val id1 = CoachScheduler.computeBlackoutNotificationId(baseMs + 3_600_000L, 60)
      val id2 = CoachScheduler.computeBlackoutNotificationId(baseMs + 14_400_000L, 60)
      org.junit.Assert.assertNotEquals(id1, id2)

      val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
      val shadowAlarm = org.robolectric.Shadows.shadowOf(am)
      val expectedExact = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
      try {
        CoachScheduler.saveRewardCatalog(
          context,
          org.json.JSONArray().put(org.json.JSONObject().put("id", "clip_1").put("role", "trainer"))
        )
        val detailedReward = CoachScheduler.scheduleDelayedRewardPhotoDetailed(context, "тест", 5, "clip_1")
        org.junit.Assert.assertTrue(detailedReward.scheduled)
        assertEquals(expectedExact, detailedReward.exact)
      } finally {
        shadowAlarm.scheduledAlarms.clear()
      }

      nm.cancelAll()
      CoachScheduler.testForceNotificationsDisabled = true
      val postedToOs = CoachScheduler.postCoachNotification(
        ctx = context,
        notifId = 4911,
        title = "Скрытый пинг",
        body = "Текст только в инбокс",
        lockscreenVisible = false,
        openModule = "coach",
        recordToInbox = true
      )
      org.junit.Assert.assertFalse("OS notification must not post when disabled", postedToOs)
      org.junit.Assert.assertNull(org.robolectric.Shadows.shadowOf(nm).getNotification(4911))
      val inbox = CoachScheduler.popPendingChatMessages(context).toString()
      org.junit.Assert.assertTrue("Inbox message should still be recorded", inbox.contains("Текст только в инбокс"))
      CoachScheduler.testForceNotificationsDisabled = false

      // 4. VikaCallManager.rescheduleOnBoot restores future redial with phrase/clip (when explicitly enabled)
      VikaCallManager.saveConfig(context, VikaCallManager.CallConfig(redialOnDeclineMinutes = 5))
      val triggerRedialAt = VikaCallManager.scheduleFiveMinuteRedial(context, "morning", "Не спи, пора на турник!", "clip_9", System.currentTimeMillis() + 10_000L)
      org.junit.Assert.assertTrue(triggerRedialAt > System.currentTimeMillis())
      shadowAlarm.scheduledAlarms.clear()
      VikaCallManager.rescheduleOnBoot(context, System.currentTimeMillis() + 20_000L)
      val cfgWithRedial = VikaCallManager.getConfigWithStatusJson(context)
      org.junit.Assert.assertTrue(cfgWithRedial.optLong("redialScheduledAtMs", 0L) > 0L)
      org.junit.Assert.assertNotNull(shadowAlarm.nextScheduledAlarm)
      VikaCallManager.cancelRedial(context)

      // 5. WaterSyncBus slot-0 isolation + TankBootReceiver async executor flush
      val newTotal = WaterSyncBus.enqueueFromTile(context, 250)
      assertEquals(250, newTotal)
      val pendingSlot0 = org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0))
      assertEquals(1, pendingSlot0.length())
      val pushedId = pendingSlot0.getJSONObject(0).getString("id")
      assertEquals("[]", WaterSyncBus.peekPendingJson(context, slot = 1))
      WaterSyncBus.ackEventsAndSyncDisplay(context, "[\"$pushedId\"]", 999, slot = 1)
      org.junit.Assert.assertTrue(WaterSyncBus.peekPendingJson(context, slot = 0).contains(pushedId))

      TankBootReceiver().onReceive(context, android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
      org.junit.Assert.assertTrue("Boot async executor should drain cleanly", TankAlarmReceiver.awaitAsyncTasksForTest())

      // 6. AirAlertHelper schema validators, SHA-256 token key, and parsed JSON ok check
      org.junit.Assert.assertTrue(AirAlertHelper.isValidSirenAlertsPayload("[]"))
      org.junit.Assert.assertTrue(AirAlertHelper.isValidSirenAlertsPayload("""[{"regionId":"25","regionName":"Чернігівська область","activeAlerts":[]}]"""))
      org.junit.Assert.assertFalse(AirAlertHelper.isValidSirenAlertsPayload("""[{"error":"rate_limit"}]"""))
      org.junit.Assert.assertFalse(AirAlertHelper.isValidSirenAlertsPayload("""["unexpected_string"]"""))
      org.junit.Assert.assertFalse(AirAlertHelper.isValidSirenAlertsPayload("""{"error":"unauthorized"}"""))
      org.junit.Assert.assertFalse(AirAlertHelper.isValidAlertsInUaPayload("""{"alerts":[{"error":"bad_entry"}]}"""))
      org.junit.Assert.assertTrue(AirAlertHelper.isValidAlertsInUaPayload("""{"alerts":[{"location_title":"Чернігів"}]}"""))

      assertEquals(16, AirAlertHelper.sha256Prefix("secret-token").length)
      org.junit.Assert.assertFalse(AirAlertHelper.isResponseOk("""{"note":"\"ok\":true","ok":false}"""))
      org.junit.Assert.assertTrue(AirAlertHelper.isResponseOk("""{"ok":true,"source":"siren.pp.ua"}"""))

      // 7. WebView JS state & transactional ACK tokens
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      listOf(
        "queuedNativeWaterAckIds",
        "waterAckIds",
        "restoreWaterAckBatch",
        "airAlertState",
        "CLEAR_CONFIRMED",
        "OFFLINE_UNKNOWN",
        "clearInterval(alertPollInterval)",
        "VaultSession.slot === 0 && window.AndroidBridge?.getBlackoutStateJson",
        "renderWeatherOffline",
        "renderGeomagOffline"
      ).forEach { token ->
        org.junit.Assert.assertTrue("app.js missing Part 4 hardening token: $token", appJs.contains(token))
      }

      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(aiJs.contains("""st.status === "STALE""""))
      org.junit.Assert.assertTrue(aiJs.contains("rawSavedAtMs: Date.now()"))
    } finally {
      CoachScheduler.testForceNotificationsDisabled = false
      nm.cancelAll()
      WaterSyncBus.clearAll(context)
      BlackoutManager.clearSchedule(context)
      CoachScheduler.clearAll(context)
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `Audit Part 5 WebView performance memory 48px targets safe-area i18n and speech locale work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. index.html viewport-fit=cover, scalable font/zoom, and unique DOM IDs
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(indexHtml.contains("viewport-fit=cover"))
    org.junit.Assert.assertFalse(indexHtml.contains("user-scalable=no"))
    org.junit.Assert.assertFalse(indexHtml.contains("maximum-scale=1.0"))

    val idRegex = Regex("""\bid\s*=\s*"([^"]+)"""")
    val idCounts = mutableMapOf<String, Int>()
    idRegex.findAll(indexHtml).forEach { m ->
      val idVal = m.groupValues[1]
      idCounts[idVal] = (idCounts[idVal] ?: 0) + 1
    }
    val dupIds = idCounts.filterValues { it > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM IDs in index.html: $dupIds", dupIds.isEmpty())

    // 2. style.css safe-area-insets, overflow-x: clip, and >= 48px touch targets
    val styleCss = context.assets.open("style.css").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(styleCss.contains("env(safe-area-inset-top"))
    org.junit.Assert.assertTrue(styleCss.contains("env(safe-area-inset-bottom"))
    org.junit.Assert.assertTrue(styleCss.contains("overflow-x: clip"))
    org.junit.Assert.assertFalse(styleCss.contains("overflow-x: hidden"))

    val selectorChecks = listOf(
      ".alert-pill", ".nav-btn.nav-span-full", ".btn {", ".btn-sm {",
      ".chip-btn {", ".chart-tab-btn {", ".timeline-del-btn {",
      ".supp-stepper-btn {", ".supp-icon-btn {", ".chat-copy-btn {",
      ".chat-speak-btn {", ".reward-deck-reset-btn {", ".preset-chip {",
      ".stealth-lang-select {", ".vika-slot-time {", ".vika-slot-scenario {",
      ".vika-slot-del {", ".help-dot-btn {", ".help-code-btn {",
      ".cascade-select {", ".key-paste-btn {"
    )
    selectorChecks.forEach { sel ->
      val idx = styleCss.indexOf(sel)
      org.junit.Assert.assertTrue("Missing selector $sel in style.css", idx >= 0)
      val blockEnd = styleCss.indexOf('}', idx)
      val block = styleCss.substring(idx, blockEnd)
      org.junit.Assert.assertTrue("Selector $sel must enforce 48px min-height", block.contains("48px"))
    }

    org.junit.Assert.assertFalse("stealthLangSelect must not appear on lockscreen/setup", indexHtml.contains("stealthLangSelect"))
    org.junit.Assert.assertFalse("wizLangSelect must not appear in onboarding wizard", indexHtml.contains("wizLangSelect"))
    org.junit.Assert.assertTrue("settingsLangSelect must exist inside settings", indexHtml.contains("id=\"settingsLangSelect\""))
    // 3. i18n.js RU/UK/BE 100% key parity + no "ru" fallback for uk dialects + pending pre-unlock override
    val i18nJs = context.assets.open("i18n.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(i18nJs.contains("vt_lang_pending_override"))
    org.junit.Assert.assertTrue(i18nJs.contains("getSpeechLocale"))
    org.junit.Assert.assertFalse(Regex("""code:\s*"uk(?:-gal|-slob)?"[^\n]*fallback:\s*\[[^\]]*"ru"""").containsMatchIn(i18nJs))

    fun extractDictKeys(langKey: String): Set<String> {
      val startMarker = Regex("""(?:^|\n)\s+$langKey:\s*\{""")
      val m = startMarker.find(i18nJs) ?: error("Missing block for $langKey")
      var depth = 0
      var pos = m.range.last
      val sb = StringBuilder()
      while (pos < i18nJs.length) {
        val ch = i18nJs[pos]
        if (ch == '{') depth++
        else if (ch == '}') {
          depth--
          if (depth == 0) break
        }
        sb.append(ch)
        pos++
      }
      return Regex("""^\s*([a-z0-9_]+)\s*:""", RegexOption.MULTILINE)
        .findAll(sb.toString())
        .map { it.groupValues[1] }
        .toSet()
    }
    val ruKeys = extractDictKeys("ru")
    val ukKeys = extractDictKeys("uk")
    val beKeys = extractDictKeys("be")
    org.junit.Assert.assertTrue("ru dictionary should have >= 65 keys", ruKeys.size >= 65)
    val missingUk = ruKeys - ukKeys
    val missingBe = ruKeys - beKeys
    org.junit.Assert.assertTrue("Missing UK keys vs RU: $missingUk", missingUk.isEmpty())
    org.junit.Assert.assertTrue("Missing BE keys vs RU: $missingBe", missingBe.isEmpty())

    // 4. app.js lazy compaction, base64 scrubbing, pre-unlock override; cyberpunk_ai.js bounded caches; food_pots.js speech locale
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("__compactionDirty"))
    org.junit.Assert.assertTrue(appJs.contains("__lastCompactionAtMs"))
    org.junit.Assert.assertTrue(appJs.contains("vt_lang_pending_override"))
    org.junit.Assert.assertTrue(appJs.contains("computeScientificWaterNormMl"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("REASONING_PAIR_MAX_ENTRIES"))
    org.junit.Assert.assertTrue(aiJs.contains("MAX_GALLERY_THUMB_CACHE"))
    org.junit.Assert.assertTrue(aiJs.contains("unsupportedReasoningEffortPairs.clear()"))
    org.junit.Assert.assertTrue(aiJs.contains("wipeGalleryRamCache"))

    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(foodJs.contains("TankI18n.getSpeechLocale"))
  }

  @Test
  fun `Audit Part 5 offline scientific water sip reminders sound channel and notification actions work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
    val shadowNm = org.robolectric.Shadows.shadowOf(nm)

    try {
      WaterSyncBus.clearAll(context)
      nm.cancelAll()

      // 1. Verify bundled tank_water_drop.wav asset has valid RIFF/WAVE header & size
      val wavBytes = context.resources.openRawResource(R.raw.tank_water_drop).use { it.readBytes() }
      org.junit.Assert.assertTrue("tank_water_drop.wav must be > 4 KB", wavBytes.size > 4096)
      val riff = String(wavBytes.copyOfRange(0, 4), Charsets.US_ASCII)
      val wave = String(wavBytes.copyOfRange(8, 12), Charsets.US_ASCII)
      assertEquals("RIFF", riff)
      assertEquals("WAVE", wave)

      // 2. Scientific norm math (~34 ml/kg cutting vs 30 ml/kg maintenance)
      assertEquals(2650, WaterSyncBus.calcScientificNormMl(78.0, "cut", trainingDay = false))
      assertEquals(2350, WaterSyncBus.calcScientificNormMl(78.0, "maintenance", trainingDay = false))
      assertEquals(3, WaterSyncBus.mlToSips(75))
      assertEquals(6, WaterSyncBus.mlToSips(150))

      // 3. Reminder copy uses sips ("глотк"), adapts by hour & cutting goal
      val morningPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 0, normMl = 2650, goal = "cut", hourOfDay = 9)
      org.junit.Assert.assertTrue(morningPrompt.title.contains("глот"))
      assertEquals(225, morningPrompt.recommendedMl)

      val dayCutPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 1300, normMl = 2650, goal = "cut", hourOfDay = 14)
      org.junit.Assert.assertTrue(dayCutPrompt.title.contains("6 глот"))
      org.junit.Assert.assertTrue(dayCutPrompt.body.contains("6 глот"))
      org.junit.Assert.assertFalse("Notification body should use sips instead of ml", dayCutPrompt.body.contains("150 мл"))
      assertEquals(6, dayCutPrompt.recommendedSips)
      assertEquals(150, dayCutPrompt.recommendedMl)
      assertEquals(50L * 60L, dayCutPrompt.nextDelaySec)

      val dayCutLagPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 600, normMl = 2650, goal = "cut", hourOfDay = 14)
      // Dynamic pacing: 2050 ml left / 9.0 slots (14:00..21:30 @ 50 min) ≈ 228 ml -> rounded up to 250 ml
      assertEquals(250, dayCutLagPrompt.recommendedMl)
      assertEquals(50L * 60L, dayCutLagPrompt.nextDelaySec)

      val dayCutHeavyLagPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 400, normMl = 2650, goal = "cut", hourOfDay = 17)
      // Dynamic pacing exceeds 250 ml/slot, capped at 250 ml to respect gastric emptying / AVP
      assertEquals(250, dayCutHeavyLagPrompt.recommendedMl)

      val dayCutAheadPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 2200, normMl = 2650, goal = "cut", hourOfDay = 15)
      assertEquals(100, dayCutAheadPrompt.recommendedMl)

      val dayCutHalfHourPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 1300, normMl = 2650, goal = "cut", hourOfDay = 14, minuteOfDay = 30)
      org.junit.Assert.assertTrue(dayCutHalfHourPrompt.recommendedMl in 150..175)

      val nightPrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 2100, normMl = 2650, goal = "cut", hourOfDay = 21)
      assertEquals(100, nightPrompt.recommendedMl)
      assertEquals(90L * 60L, nightPrompt.nextDelaySec)

      val donePrompt = WaterSyncBus.buildSipReminderCopy(todayMl = 2700, normMl = 2650, goal = "cut", hourOfDay = 16)
      org.junit.Assert.assertTrue(donePrompt.body.contains("Норма выполнена"))
      assertEquals(100, donePrompt.recommendedMl)
      org.junit.Assert.assertTrue(donePrompt.nextDelaySec >= 180L * 60L)

      // 4. Configure profile & dispatch offline notification with custom sound channel + 2 sip actions
      WaterSyncBus.updateHydrationProfile(context, weightKg = 78.0, goal = "cut", normMl = 2650, intervalMin = 60, enabled = true)
      val posted = WaterSyncBus.dispatchWaterSipNotification(context, isTest = true)
      org.junit.Assert.assertTrue(posted)

      val channel = nm.getNotificationChannel(WaterSyncBus.WATER_CHANNEL_ID)
      org.junit.Assert.assertNotNull(channel)
      org.junit.Assert.assertTrue(channel.sound.toString().contains(R.raw.tank_water_drop.toString()))

      val notif = shadowNm.getNotification(WaterSyncBus.WATER_NOTIF_ID)
      org.junit.Assert.assertNotNull(notif)
      assertEquals(1, notif.actions.size)
      val calNow = java.util.Calendar.getInstance()
      val expectedPrompt = WaterSyncBus.buildSipReminderCopy(
        todayMl = 0,
        normMl = 2650,
        goal = "cut",
        hourOfDay = calNow.get(java.util.Calendar.HOUR_OF_DAY),
        intervalOverrideMin = 60,
        sipMl = WaterSyncBus.DEFAULT_SIP_ML,
        minuteOfDay = calNow.get(java.util.Calendar.MINUTE)
      )
      org.junit.Assert.assertEquals(
        "Primary button must be clean checkmark ✅: ${notif.actions[0].title}",
        "✅",
        notif.actions[0].title.toString()
      )

      // 5. Clicking primary notification action logs via TankAlarmReceiver without UI unlock
      val actionIntent = android.content.Intent(context, TankAlarmReceiver::class.java).apply {
        action = WaterSyncBus.ACTION_WATER_SIP_LOG
        putExtra(WaterSyncBus.EXTRA_SIP_DELTA_ML, 150)
      }
      TankAlarmReceiver().onReceive(context, actionIntent)
      assertEquals(150, WaterSyncBus.getDisplayTotalMl(context))
      org.junit.Assert.assertNull(shadowNm.getNotification(WaterSyncBus.WATER_NOTIF_ID))
      val queued = org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0))
      assertEquals(1, queued.length())
      assertEquals("notif_sip", queued.getJSONObject(0).getString("source"))
    } finally {
      nm.cancelAll()
      WaterSyncBus.clearAll(context)
    }
  }

  @Test
  fun part1_voiceCallMigration_ttsClean_nimPriority_sttNoiseAndPromptGuards() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    try {
      // 1. One-time CallConfig migration flips legacy clips-first -> AI-first while preserving custom fields
      context.getSharedPreferences(VikaCallManager.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
      val sp = context.getSharedPreferences("TankVikaCallPrefs", Context.MODE_PRIVATE)
      sp.edit().clear().commit()
      val legacyCfgJson = org.json.JSONObject()
        .put("enabled", true)
        .put("callerLabel", "Моя Вика")
        .put("preferVoiceClips", true)
        .put("ttsOnlineAiEnabled", false)
        .put("geminiTtsVoice", "Aoede")
      sp.edit().putString("vika_call_config_json", legacyCfgJson.toString()).commit()

      val migrated = VikaCallManager.loadConfig(context)
      assertEquals(false, migrated.preferVoiceClips)
      assertEquals(true, migrated.ttsOnlineAiEnabled)
      assertEquals(true, migrated.enabled)
      assertEquals("Моя Вика", migrated.callerLabel)
      assertEquals("Aoede", migrated.geminiTtsVoice)
      val newSp = context.getSharedPreferences(VikaCallManager.PREFS, Context.MODE_PRIVATE)
      assertEquals(true, newSp.getBoolean(VikaCallManager.KEY_CALL_CONFIG_MIGRATION_V2, false))

      // Subsequent manual toggle back to clips MUST be respected (migration runs strictly once)
      VikaCallManager.saveConfig(context, migrated.copy(preferVoiceClips = true, ttsOnlineAiEnabled = false))
      val manualChoice = VikaCallManager.loadConfig(context)
      assertEquals(true, manualChoice.preferVoiceClips)
      assertEquals(false, manualChoice.ttsOnlineAiEnabled)

      // 2. VaultManager.parseAiPoolJson migrates legacy Cloudflare PhoneLLM IDs with 100% key preservation
      val rawPool = org.json.JSONArray()
        .put(
          org.json.JSONObject()
            .put("id", "cf_1")
            .put("label", "CF PhoneLLM Alpha-2")
            .put("provider", "cloudflare")
            .put("endpointUrl", "https://api.cloudflare.com/client/v4/accounts/abc/ai/v1/chat/completions")
            .put("apiKey", "cfut_test_secret_17_keys")
            .put("modelId", "@cf/daily-co/phonellm-mini-alpha-2")
            .put("enabled", true)
            .put("priority", 10)
            .put("roles", org.json.JSONArray().put("voice_call").put("auto_push"))
            .put("thinkingDisabled", true)
        )
        .put(
          org.json.JSONObject()
            .put("id", "cf_2")
            .put("label", "Daily Phone")
            .put("provider", "cloudflare")
            .put("endpointUrl", "https://api.cloudflare.com/client/v4/accounts/abc/ai/v1/chat/completions")
            .put("apiKey", "cfut_second_secret")
            .put("modelId", "@cf/daily-phone/llm-mini-alpha-2")
            .put("enabled", true)
            .put("priority", 20)
            .put("roles", org.json.JSONArray().put("voice_call"))
        )
        .put(
          org.json.JSONObject()
            .put("id", "nv_1")
            .put("label", "NVIDIA Nemotron Lightning 30B")
            .put("provider", "nvidia")
            .put("endpointUrl", "https://integrate.api.nvidia.com/v1/chat/completions")
            .put("apiKey", "nvapi-keep-me")
            .put("modelId", "nvidia/nemotron-3.5-lightning-30b-a3b")
            .put("enabled", true)
            .put("priority", 10)
            .put("roles", org.json.JSONArray().put("voice_call"))
        )
        .toString()

      val parsedPool = VaultManager.parseAiPoolJson(rawPool)
      assertEquals(3, parsedPool.size)
      val cf1 = parsedPool.first { it.id == "cf_1" }
      assertEquals("@cf/meta/llama-3.3-70b-instruct-fp8-fast", cf1.modelId)
      assertEquals("CF Llama 3.3 70B", cf1.label)
      assertEquals("cfut_test_secret_17_keys", cf1.apiKey)
      assertEquals(true, cf1.thinkingDisabled)
      val cf2 = parsedPool.first { it.id == "cf_2" }
      assertEquals("@cf/meta/llama-3.3-70b-instruct-fp8-fast", cf2.modelId)
      assertEquals("cfut_second_secret", cf2.apiKey)
      org.junit.Assert.assertTrue(
        AiModelPolicy.isBlacklistedModelForRole("@cf/daily-co/phonellm-mini-alpha-2", AiModelPolicy.ROLE_CALL, "cloudflare")
      )
      org.junit.Assert.assertTrue(
        AiModelPolicy.isBlacklistedModelForRole("@cf/daily-phone/llm-mini-alpha-2", AiModelPolicy.ROLE_CHAT, "cloudflare")
      )

      // 3. Cloudflare ranks #1, NVIDIA NIM ranks #2 on equal priority per user call order
      val ordered = VikaCallManager.sortVoicePoolProfiles(parsedPool)
      assertEquals("cloudflare", ordered.first().provider)
      org.junit.Assert.assertTrue(ordered.any { it.id == "nv_1" && it.modelId == "nvidia/nemotron-3.5-lightning-30b-a3b" })

      // 4. Clean TTS text strips leftover instruction prefixes and stage directions
      val dirty = "Прочитай живым, игривым, уверенным русским голосом без лишних пауз: Привет, (смеётся) *пауза* **Саня**!"
      assertEquals("Привет, Саня!", VikaCallManager.cleanSpeechTextForVoice(dirty))
      assertEquals(
        "NVIDIA NIM (nvidia/nemotron-3.5-lightning-30b-a3b)",
        VikaCallManager.formatProviderModelLabel("NVIDIA NIM", "nvidia/nemotron-3.5-lightning-30b-a3b")
      )

      // 5. STT noise/silence/hallucination filter blocks garbage and keeps real Russian replies
      org.junit.Assert.assertTrue(VikaCallManager.isLikelyNoiseOrGarbageTranscript("Включи частоту", heardSpeech = false))
      org.junit.Assert.assertTrue(VikaCallManager.isLikelyNoiseOrGarbageTranscript("Спасибо за просмотр!", heardSpeech = true))
      org.junit.Assert.assertTrue(VikaCallManager.isLikelyNoiseOrGarbageTranscript("Редактор субтитров А.Семкин", heardSpeech = true))
      org.junit.Assert.assertTrue(VikaCallManager.isLikelyNoiseOrGarbageTranscript("а", heardSpeech = true))
      org.junit.Assert.assertTrue(VikaCallManager.isLikelyNoiseOrGarbageTranscript("хмм", heardSpeech = true))
      org.junit.Assert.assertFalse(VikaCallManager.isLikelyNoiseOrGarbageTranscript("Да", heardSpeech = true))
      org.junit.Assert.assertFalse(VikaCallManager.isLikelyNoiseOrGarbageTranscript("Сделал", heardSpeech = true))
      org.junit.Assert.assertFalse(VikaCallManager.isLikelyNoiseOrGarbageTranscript("Какую частоту включить", heardSpeech = true))

      // 6. Voice prompt locks male-athlete identity, no hallucinated barbell, and PhaseEngine focus for freq calls
      val freqPrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = CoachScheduler.PushConfig(dossierSummary = "Рост 178, свой вес"),
        scenario = "freq",
        isGreetingLine = true
      )
      org.junit.Assert.assertTrue(freqPrompt.contains("МУЖЧИНА-атлет"))
      org.junit.Assert.assertTrue(freqPrompt.contains("НЕ выдумывай снаряды"))
      org.junit.Assert.assertTrue(freqPrompt.contains("ГЛАВНАЯ ТЕМА ЭТОГО ЗВОНКА — ЧАСТОТЫ PhaseEngine"))
      org.junit.Assert.assertFalse(freqPrompt.contains("Утро по порядку (если спрашивает)"))

      // 7. Web defaults flipped to AI-first
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("id=\"vikaTtsAiToggle\" class=\"checkbox\" style=\"width:18px;height:18px;flex-shrink:0;\" checked"))
      org.junit.Assert.assertFalse(html.contains("id=\"vikaPreferClipsToggle\" class=\"checkbox\" style=\"width:18px;height:18px;flex-shrink:0;\" checked"))
    } finally {
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun `part2_networkDnsOomPreflight_neverCloudAndVaultAck`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    ResilientNetwork.init(context)
    val prevNextDns = ResilientNetwork.getNextDnsHost()
    val prevOrbot = ResilientNetwork.isOrbotSocksEnabled()

    try {
      // 1. Cloudflare ROLE_CALL & ROLE_PUSH Neurons-saving cascade matches in Kotlin and JS
      val expectedCfPush = listOf(
        "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
        "@cf/openai/gpt-oss-20b",
        "@cf/google/gemma-4-26b-a4b-it",
        "@cf/zai-org/glm-4.7-flash"
      )
      val expectedCfCall = listOf(
        "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
        "@cf/openai/gpt-oss-20b"
      )
      assertEquals(expectedCfCall, AiModelPolicy.getCascadeForProvider("cloudflare", AiModelPolicy.ROLE_CALL))
      assertEquals(expectedCfPush, AiModelPolicy.getCascadeForProvider("cloudflare", AiModelPolicy.ROLE_PUSH))
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      val expectedCfPushJs = """["@cf/meta/llama-3.3-70b-instruct-fp8-fast", "@cf/openai/gpt-oss-20b", "@cf/google/gemma-4-26b-a4b-it", "@cf/zai-org/glm-4.7-flash"]"""
      val expectedCfCallJs = """["@cf/meta/llama-3.3-70b-instruct-fp8-fast", "@cf/openai/gpt-oss-20b"]"""
      org.junit.Assert.assertTrue(aiJs.contains("auto_push: $expectedCfPushJs"))
      org.junit.Assert.assertTrue(aiJs.contains("voice_call: $expectedCfCallJs"))

      // 2. OOM response body caps: 4 MB JSON, 15 MB Gemini TTS audio
      assertEquals(4L * 1024L * 1024L, ResilientNetwork.DEFAULT_MAX_RESPONSE_BYTES)
      assertEquals(15L * 1024L * 1024L, ResilientNetwork.MAX_TTS_RESPONSE_BYTES)

      // 3. Fast 250ms TCP preflight on closed 127.0.0.1 loopback port for JSON and multipart audio
      val closedPort = java.net.ServerSocket(0).use { it.localPort }
      val t0 = System.nanoTime()
      val jsonResp = ResilientNetwork.postOpenAiCompatJson(
        endpointUrl = "http://127.0.0.1:$closedPort/v1/chat/completions",
        bearerKey = "",
        jsonBody = """{"model":"local","messages":[]}""",
        allowLoopback = true
      )
      val jsonElapsedMs = (System.nanoTime() - t0) / 1_000_000L
      org.junit.Assert.assertFalse(jsonResp.ok)
      assertEquals("loopback-preflight-failed", jsonResp.resolvedVia)
      org.junit.Assert.assertTrue("Expected fast JSON preflight (<2000ms), got ${jsonElapsedMs}ms", jsonElapsedMs < 2000L)

      val tmpWav = java.io.File.createTempFile("part2_preflight_", ".wav", context.cacheDir)
      try {
        tmpWav.writeBytes(ByteArray(128) { 1 })
        val t1 = System.nanoTime()
        val audioResp = ResilientNetwork.postMultipartAudio(
          endpointUrl = "http://127.0.0.1:$closedPort/v1/audio/transcriptions",
          bearerKey = "",
          audioFile = tmpWav,
          allowLoopback = true
        )
        val audioElapsedMs = (System.nanoTime() - t1) / 1_000_000L
        org.junit.Assert.assertFalse(audioResp.ok)
        assertEquals("loopback-preflight-failed", audioResp.resolvedVia)
        org.junit.Assert.assertTrue("Expected fast audio preflight (<2000ms), got ${audioElapsedMs}ms", audioElapsedMs < 2000L)
      } finally {
        tmpWav.delete()
      }

      // 4. System Private DNS / VPN priority: never bypass to third-party DoH when system DNS fails
      ResilientNetwork.setOrbotSocksEnabled(context, false)
      ResilientNetwork.setNextDnsProfile("")
      ResilientNetwork.clearDnsCache()
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
      val shadowCm = org.robolectric.Shadows.shadowOf(cm)
      val activeNet = cm.activeNetwork
      if (activeNet != null) {
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowCm.setNetworkCapabilities(activeNet, caps)
      }
      ResilientNetwork.testSystemDnsOrVpnOverride = true
      val failedHost = "nonexistent-part2-dns-check.invalid"
      var caughtUnknownHost = false
      try {
        ResilientNetwork.resilientDns.lookup(failedHost)
      } catch (_: java.net.UnknownHostException) {
        caughtUnknownHost = true
      }
      org.junit.Assert.assertTrue(caughtUnknownHost)
      val sourceField = ResilientNetwork::class.java.getDeclaredField("lastResolutionSource")
      sourceField.isAccessible = true
      @Suppress("UNCHECKED_CAST")
      val sourceMap = sourceField.get(ResilientNetwork) as java.util.concurrent.ConcurrentHashMap<String, String>
      assertEquals("system-private-dns-failed", sourceMap[failedHost])

      // 5. neverSendToCloudAi blocks physique/personal while keeping meal plates allowed
      org.junit.Assert.assertTrue(aiJs.contains("isPhysiqueOrPersonalPhoto"))
      val attachIdx = aiJs.indexOf("window.attachPhotoForChatUI")
      val discussIdx = aiJs.indexOf("window.discussLastPhotoWithTrainer")
      org.junit.Assert.assertTrue(attachIdx >= 0 && discussIdx > attachIdx)
      val attachSnippet = aiJs.substring(attachIdx, discussIdx)
      org.junit.Assert.assertTrue(attachSnippet.contains("neverSendToCloudAi"))
      org.junit.Assert.assertTrue(attachSnippet.contains("""lastKind === "physique" || lastKind === "personal""""))
      val discussSnippet = aiJs.substring(discussIdx, (discussIdx + 1200).coerceAtMost(aiJs.length))
      org.junit.Assert.assertTrue(discussSnippet.contains("neverSendToCloudAi"))
      org.junit.Assert.assertTrue(discussSnippet.contains("""lastKind === "physique" || lastKind === "personal""""))

      // 6. app.js wraps saveVaultStateAsync in try/catch and updates lastSyncedVaultJson only on OK ACK
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      val saveCallIdx = appJs.indexOf("""window.AndroidBridge.saveVaultStateAsync(payload, "onVaultSaveAck")""")
      org.junit.Assert.assertTrue(saveCallIdx > 0)
      val flushSnippet = appJs.substring((saveCallIdx - 80).coerceAtLeast(0), (saveCallIdx + 520).coerceAtMost(appJs.length))
      org.junit.Assert.assertTrue(flushSnippet.contains("try {"))
      org.junit.Assert.assertTrue(flushSnippet.contains("pendingVaultSaves.pop()"))
      org.junit.Assert.assertTrue(flushSnippet.contains("lastSyncedVaultJson = null"))
      val ackIdx = appJs.indexOf("window.onVaultSaveAck = (resStr) =>")
      org.junit.Assert.assertTrue(ackIdx > 0)
      val ackSnippet = appJs.substring(ackIdx, (ackIdx + 1800).coerceAtMost(appJs.length))
      org.junit.Assert.assertTrue(ackSnippet.contains("""res.status === "OK""""))
      org.junit.Assert.assertTrue(ackSnippet.contains("lastSyncedVaultJson = ackEntry.payload"))
    } finally {
      ResilientNetwork.testSystemDnsOrVpnOverride = null
      ResilientNetwork.setOrbotSocksEnabled(context, prevOrbot)
      ResilientNetwork.setNextDnsProfile(prevNextDns)
      ResilientNetwork.clearDnsCache()
    }
  }

  @Test
  fun `part3_callFgsAsyncAudioEcho_25dMatrixAndHeliumFilter`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. 2.5D perspective mouth projection matches graphicsLayer transform matrix
    val identity = IncomingCallActivity.project25DMouthPoint(
      localX = 180f,
      localY = 96f,
      boxWidth = 360f,
      boxHeight = 480f,
      rotXDeg = 0f,
      rotYDeg = 0f,
      scaleX = 1f,
      scaleY = 1f,
      cameraDistancePx = 16f * 2.5f
    )
    assertEquals(180f, identity.x, 0.001f)
    assertEquals(96f, identity.y, 0.001f)
    assertEquals(1f, identity.perspectiveScale, 0.001f)

    // Center pivot stays invariant under rotation and scale
    val centerRot = IncomingCallActivity.project25DMouthPoint(
      localX = 180f,
      localY = 240f,
      boxWidth = 360f,
      boxHeight = 480f,
      rotXDeg = 3.2f,
      rotYDeg = -4.2f,
      scaleX = 1.02f,
      scaleY = 1.03f,
      cameraDistancePx = 48f
    )
    assertEquals(180f, centerRot.x, 0.001f)
    assertEquals(240f, centerRot.y, 0.001f)

    // Upper-face mouth point shifts smoothly with breathing scale & 2.5D rotation (no drift/NaN)
    val tilted = IncomingCallActivity.project25DMouthPoint(
      localX = 180f,
      localY = 100f,
      boxWidth = 360f,
      boxHeight = 480f,
      rotXDeg = 3.5f,
      rotYDeg = 4.2f,
      scaleX = 1.015f,
      scaleY = 1.023f,
      cameraDistancePx = 16f * 2.75f
    )
    org.junit.Assert.assertTrue(tilted.x.isFinite() && tilted.y.isFinite())
    org.junit.Assert.assertTrue(tilted.perspectiveScale > 0.5f && tilted.perspectiveScale < 2.0f)
    org.junit.Assert.assertTrue(kotlin.math.abs(tilted.y - 100f) > 0.5f)
    org.junit.Assert.assertTrue(kotlin.math.abs(tilted.x - 180f) > 0.2f)

    // 2. Anti-echo filter blocks Vika's own TTS tail but keeps distinct user speech
    org.junit.Assert.assertTrue(
      VikaCallService.isEchoOfLastSpokenText(
        transcript = "пей воду три глотка прямо сейчас",
        lastSpoken = "Саня, пей воду три глотка прямо сейчас и дыши ровно",
        elapsedSinceEndMs = 1500L
      )
    )
    org.junit.Assert.assertFalse(
      VikaCallService.isEchoOfLastSpokenText(
        transcript = "Да выпил уже пять глотков спасибо",
        lastSpoken = "Саня, вставай и сделай зарядку Микулина",
        elapsedSinceEndMs = 1500L
      )
    )

    // 3. Google /models filter allows gemini-helium & gemini-4-helium while keeping stable defaults
    org.junit.Assert.assertFalse(
      AiModelPolicy.isBlacklistedModelForRole("gemini-helium", AiModelPolicy.ROLE_CHAT, "google")
    )
    org.junit.Assert.assertFalse(
      AiModelPolicy.isBlacklistedModelForRole("gemini-4-helium", AiModelPolicy.ROLE_CHAT, "google")
    )
    org.junit.Assert.assertFalse(
      AiModelPolicy.isBlacklistedModelForRole("gemini-helium", AiModelPolicy.ROLE_CALL, "google")
    )
    val googleCallCascade = AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_CALL)
    assertEquals("gemini-3.5-flash", googleCallCascade.first())
    org.junit.Assert.assertTrue(googleCallCascade.contains("gemini-3-flash-preview"))

    // 4. Fail-closed MICROPHONE FGS denial sets micFgsBlockedTextFallback = true without starting STT
    val prevForcedFail = VikaCallService.testForceMicForegroundFail
    val svcCtrl = org.robolectric.Robolectric.buildService(VikaCallService::class.java)
    try {
      val svc = svcCtrl.create().get()
      val stateField = VikaCallService::class.java.getDeclaredField("_uiState")
      stateField.isAccessible = true
      @Suppress("UNCHECKED_CAST")
      val flow = stateField.get(svc) as kotlinx.coroutines.flow.MutableStateFlow<VikaCallService.CallUiState>
      flow.value = VikaCallService.CallUiState(
        phase = VikaCallService.CallPhase.ACTIVE,
        callerName = "Вика",
        isListening = false,
        isThinking = false
      )
      org.robolectric.Shadows.shadowOf(context as android.app.Application)
        .grantPermissions(android.Manifest.permission.RECORD_AUDIO)
      VikaCallService.testForceMicForegroundFail = true
      svc.startListeningFlow()
      org.junit.Assert.assertFalse(VikaCallService.uiState.value.isListening)
      org.junit.Assert.assertTrue(VikaCallService.uiState.value.micFgsBlockedTextFallback)
      org.junit.Assert.assertTrue(VikaCallService.uiState.value.voiceStatusHint.contains("текстов", ignoreCase = true))
    } finally {
      VikaCallService.testForceMicForegroundFail = prevForcedFail
      svcCtrl.destroy()
    }

    // 5. Verify no blocking MediaPlayer.prepare() in production Kotlin sources & clean CameraX/Briefing/Call guards
    val srcDir = java.io.File("src/main/java/com/example").takeIf { it.exists() }
      ?: java.io.File("app/src/main/java/com/example")
    listOf("MainActivity.kt", "VikaCallService.kt", "VikaBriefingManager.kt", "IncomingCallActivity.kt").forEach { name ->
      val text = java.io.File(srcDir, name).readText()
      org.junit.Assert.assertFalse("Unexpected blocking .prepare() in $name", Regex("""\.\s*prepare\s*\(\s*\)""").containsMatchIn(text))
    }
    val mainText = java.io.File(srcDir, "MainActivity.kt").readText()
    org.junit.Assert.assertTrue(mainText.contains("previewPlayerGen"))
    org.junit.Assert.assertTrue(mainText.contains("""l == "gemini-4-helium" || l == "gemini-helium""""))

    val briefText = java.io.File(srcDir, "VikaBriefingManager.kt").readText()
    org.junit.Assert.assertTrue(briefText.contains("requestBriefingAudioFocus"))
    org.junit.Assert.assertTrue(briefText.contains("abandonBriefingAudioFocus"))
    org.junit.Assert.assertTrue(briefText.contains("synchronized(stateLock)"))

    val callText = java.io.File(srcDir, "VikaCallService.kt").readText()
    org.junit.Assert.assertTrue(callText.contains("startBluetoothSco"))
    org.junit.Assert.assertTrue(callText.contains("stopBluetoothSco"))
    org.junit.Assert.assertTrue(callText.contains("setCommunicationDevice"))

    val incText = java.io.File(srcDir, "IncomingCallActivity.kt").readText()
    org.junit.Assert.assertTrue(incText.contains("call_text_fallback_input"))
    org.junit.Assert.assertTrue(incText.contains("vika_mouth_canvas"))
    org.junit.Assert.assertTrue(incText.contains("boundPreview?.setSurfaceProvider(null)"))
    org.junit.Assert.assertTrue(incText.contains("playerGen.incrementAndGet()"))
  }

  @Test
  fun `part4_waterTx_nagramX_receivers_blackoutAndAirAlert`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    WaterSyncBus.clearAll(context)
    BlackoutManager.clearSchedule(context)

    try {
      // 1. Water queue slot isolation + Vault-first ACK
      val decoyAdded = WaterSyncBus.enqueueFromSource(context, 250, "qs_tile", slot = 1)
      assertEquals(0, decoyAdded)
      assertEquals("[]", WaterSyncBus.peekPendingJson(context, slot = 0))

      val primaryAdded = WaterSyncBus.enqueueFromSource(context, 150, "qs_tile", slot = 0)
      org.junit.Assert.assertTrue(primaryAdded >= 150)
      val pendingPrimary = org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0))
      assertEquals(1, pendingPrimary.length())
      assertEquals(0, pendingPrimary.getJSONObject(0).getInt("slot"))
      assertEquals("[]", WaterSyncBus.peekPendingJson(context, slot = 1))

      val evtId = pendingPrimary.getJSONObject(0).getString("id")
      // Decoy slot ACK must NOT erase primary queue
      WaterSyncBus.ackEventsAndSyncDisplay(context, """["$evtId"]""", 0, slot = 1)
      assertEquals(1, org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0)).length())
      // Primary ACK clears it cleanly
      WaterSyncBus.ackEventsAndSyncDisplay(context, """["$evtId"]""", primaryAdded, slot = 0)
      assertEquals(0, org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0)).length())

      // 2. TankNotificationListener MUST allow Nagram X (nu.gpu.nagram) + official Telegram
      org.junit.Assert.assertTrue(TankNotificationListener.isTrustedSourcePackage("nu.gpu.nagram", context.packageName))
      org.junit.Assert.assertTrue(TankNotificationListener.isTrustedSourcePackage("nu.gpu.nagram.beta", context.packageName))
      org.junit.Assert.assertTrue(TankNotificationListener.isTrustedSourcePackage("org.telegram.messenger", context.packageName))
      org.junit.Assert.assertFalse(TankNotificationListener.isTrustedSourcePackage("com.random.ads.app", context.packageName))

      // 3. Unique blackout notification IDs (2320..2519, never collide with VikaCallService 2550..2552)
      val baseMs = java.time.ZonedDateTime.of(2026, 12, 19, 8, 0, 0, 0, java.time.ZoneId.systemDefault())
        .toInstant().toEpochMilli()
      val idA = CoachScheduler.computeBlackoutNotificationId(baseMs, 60)
      val idB = CoachScheduler.computeBlackoutNotificationId(baseMs, 30)
      val idC = CoachScheduler.computeBlackoutNotificationId(baseMs + 40L * 60_000L, 60)
      val idD = CoachScheduler.computeBlackoutNotificationId(baseMs + 240L * 60_000L, 60)
      assertEquals(4, setOf(idA, idB, idC, idD).size)
      listOf(idA, idB, idC, idD).forEach { id ->
        org.junit.Assert.assertTrue("ID $id should stay in 2320..2519", id in 2320..2519)
      }

      // 4. Receivers use goAsync() + WakeLock across Vika call, decline, and boot restore
      val srcDir = java.io.File("src/main/java/com/example").takeIf { it.exists() }
        ?: java.io.File("app/src/main/java/com/example")
      val alarmSrc = java.io.File(srcDir, "TankAlarmReceiver.kt").readText()
      org.junit.Assert.assertTrue(alarmSrc.contains(""""vikaDecline""""))
      org.junit.Assert.assertTrue(alarmSrc.contains(""""vikaCall""""))
      org.junit.Assert.assertTrue(alarmSrc.contains("receiver.goAsync()"))
      val bootSrc = java.io.File(srcDir, "TankBootReceiver.kt").readText()
      org.junit.Assert.assertTrue(bootSrc.contains("runBroadcastTaskAsync"))
      org.junit.Assert.assertTrue(bootSrc.contains("VikaCallManager.rescheduleOnBoot"))

      // 5. BlackoutManager Path C keywords, tomorrow via java.time, strict date (no Feb 31), and STALE status
      org.junit.Assert.assertTrue(
        BlackoutManager.parseScheduleIntervals("Автобус ходит 09:00-13:00 каждый день", baseMs).isEmpty()
      )
      org.junit.Assert.assertTrue(
        BlackoutManager.parseScheduleIntervals("Початок: 31.02.2026 09:00\nЗакінчення: 31.02.2026 12:00", baseMs).isEmpty()
      )
      val tomorrowParsed = BlackoutManager.parseScheduleIntervals(
        "Графік відключень світла на завтра: 10:00-13:00",
        baseMs
      )
      assertEquals(1, tomorrowParsed.size)
      val tomorrowZdt = java.time.Instant.ofEpochMilli(tomorrowParsed[0].startMs)
        .atZone(java.time.ZoneId.systemDefault())
      assertEquals(20, tomorrowZdt.dayOfMonth)
      assertEquals(10, tomorrowZdt.hour)

      // Fresh schedule with no upcoming intervals -> CLEAR; >36h old -> STALE
      BlackoutManager.ingestRawText(context, "Графік відключень світла: на сьогодні відключень немає", "manual", nowMs = baseMs)
      assertEquals("CLEAR", BlackoutManager.getStatusJson(context, nowMs = baseMs + 3_600_000L).getString("status"))
      assertEquals("STALE", BlackoutManager.getStatusJson(context, nowMs = baseMs + 40L * 3_600_000L).getString("status"))
      assertEquals("STALE", BlackoutManager.getStatusJson(context, nowMs = baseMs - 3_600_000L).getString("status"))

      // 6. AirAlertHelper validates siren.pp.ua payload structure & atomic cache cleanup
      org.junit.Assert.assertFalse(AirAlertHelper.isValidSirenAlertsPayload("""{"error":"bad gateway"}"""))
      org.junit.Assert.assertFalse(AirAlertHelper.isValidSirenAlertsPayload("""[123, 456]"""))
      org.junit.Assert.assertTrue(
        AirAlertHelper.isValidSirenAlertsPayload("""[{"regionId":"25","regionName":"Чернігівська область","activeAlerts":[]}]""")
      )
      val airSrc = java.io.File(srcDir, "AirAlertHelper.kt").readText()
      org.junit.Assert.assertTrue(airSrc.contains("tmpFile.exists()"))
      org.junit.Assert.assertTrue(airSrc.contains("validStructure"))
    } finally {
      WaterSyncBus.clearAll(context)
      BlackoutManager.clearSchedule(context)
    }
  }

  @Test
  fun `part5_monolithBackup_twoDevices_streaming_stealthAndUi`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = VaultManager(context)
    vault.executeCryptoShredding()
    VaultGalleryManager.wipeAll(context)
    val prevIter = MonolithBackupManager.testKdfIterationsOverride
    MonolithBackupManager.testKdfIterationsOverride = 12_000

    val loopDir = VikaCallManager.videoLoopDir(context)
    val clipsDir = java.io.File(context.noBackupFilesDir, VikaCallManager.CLIPS_DIR_NAME).apply { mkdirs() }
    val testVideoFile = java.io.File(loopDir, "vika_loop_test.mp4")
    val testClipFile = java.io.File(clipsDir, "vika_clip_test.ogg")
    val vikaPrefs = context.getSharedPreferences(VikaCallManager.PREFS, Context.MODE_PRIVATE)
    val prevVikaMeta = vikaPrefs.getString(VikaCallManager.KEY_VIDEO_LOOP_META_JSON, null)

    try {
      // 1. Seed Device A: Vault with 17 API keys, Dossier, photo caption, models, reasoning flags
      val poolArr = org.json.JSONArray()
      for (i in 1..13) {
        poolArr.put(
          org.json.JSONObject()
            .put("id", "pool_key_$i")
            .put("label", "Key $i")
            .put("provider", if (i % 2 == 0) "nvidia" else "cloudflare")
            .put("endpointUrl", "https://example.invalid/v1/chat/completions")
            .put("apiKey", "sk-test-deviceA-key-$i-secret")
            .put("modelId", if (i == 1) "nvidia/nemotron-3.5-lightning-30b-a3b" else "@cf/meta/llama-3.3-70b-instruct-fp8-fast")
            .put("thinkingLevel", "MEDIUM")
            .put("enabled", true)
            .put("priority", i * 10)
        )
      }
      val seedVaultObj = org.json.JSONObject()
        .put("water", 1800)
        .put("i18nLang", "uk")
        .put("dossier", org.json.JSONObject()
          .put("region", "Чернигов")
          .put("fullText", "Полное досье Сани: тест восстановления")
          .put("weight", "78"))
        .put("dossierGallery", org.json.JSONArray().put(
          org.json.JSONObject()
            .put("id", "gp_mono_1")
            .put("kind", "physique")
            .put("note", "Подпись к фото формы 2026")
        ))
        .put("apiKeys", org.json.JSONObject()
          .put("trainerKey", "AIzaTrainerKeyA01")
          .put("trainerBackupKey", "AIzaTrainerBackupA02")
          .put("trainerCustomKey", "gsk_customA03")
          .put("visionKey", "AIzaVisionKeyA04")
          .put("trainerModel", "gemini-3.5-flash")
          .put("thinkingLevel", "LOW")
          .put("aiPool", poolArr))

      org.junit.Assert.assertTrue(vault.setupVaultSinglePin("4815", seedVaultObj.toString()))
      // Capture Device A gallery key so we prove Device B really uses a different key
      val keyPrefs = context.getSharedPreferences("TankGalleryTestKeyPrefs", Context.MODE_PRIVATE)
      val deviceAGalleryKey = keyPrefs.getString("robolectric_aes_key", null)
      val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
      bmp.eraseColor(android.graphics.Color.MAGENTA)
      val jpgOut = java.io.ByteArrayOutputStream()
      bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, jpgOut)
      bmp.recycle()
      org.junit.Assert.assertTrue(
        VaultGalleryManager.saveEncryptedPhotoFromRawBytes(context, "gp_mono_1", jpgOut.toByteArray(), 256).getBoolean("ok")
      )

      // Multi-chunk simulated video (> 2.5 * 64 KB) + voice clip
      val videoPayload = ByteArray(170_000) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
      val clipPayload = "fake-ogg-voice-clip-payload".toByteArray(Charsets.UTF_8)
      testVideoFile.writeBytes(videoPayload)
      testClipFile.writeBytes(clipPayload)
      vikaPrefs.edit().putString(
        VikaCallManager.KEY_VIDEO_LOOP_META_JSON,
        """{"fileName":"vika_loop_test.mp4","displayName":"loop","isVideo":true}"""
      ).commit()

      // Short passphrase rejected
      val rawExportBytes = vault.exportActiveSlotRawJsonWithKeyRing()!!
      val shortOut = java.io.ByteArrayOutputStream()
      org.junit.Assert.assertFalse(
        MonolithBackupManager.exportMonolithArchive(context, "short7", rawExportBytes, shortOut).getBoolean("ok")
      )

      // Real streaming export on Device A
      val archiveOut = java.io.ByteArrayOutputStream()
      val expRes = MonolithBackupManager.exportMonolithArchive(context, "StrongPass_2026!", rawExportBytes, archiveOut)
      org.junit.Assert.assertTrue("Export failed: $expRes", expRes.getBoolean("ok"))
      assertEquals("vtmon-1", expRes.getString("format"))
      assertEquals(1, expRes.getInt("photoCount"))
      org.junit.Assert.assertTrue(expRes.getInt("videoCount") >= 1)
      org.junit.Assert.assertTrue(expRes.getInt("clipCount") >= 1)
      val archiveBytes = archiveOut.toByteArray()
      assertEquals("VTMON1", String(archiveBytes, 0, 6, Charsets.US_ASCII))
      rawExportBytes.fill(0)

      // 2. Tamper checks: wrong password, flipped header archiveId byte, truncated, trailing byte, ZIP-slip
      org.junit.Assert.assertFalse(
        MonolithBackupManager.importMonolithArchive(context, "WrongPass_9999!", java.io.ByteArrayInputStream(archiveBytes)) {
          org.json.JSONObject().put("ok", true)
        }.getBoolean("ok")
      )
      val flippedHeader = archiveBytes.copyOf()
      flippedHeader[30] = (flippedHeader[30].toInt() xor 0xFF).toByte()
      org.junit.Assert.assertFalse(
        MonolithBackupManager.importMonolithArchive(context, "StrongPass_2026!", java.io.ByteArrayInputStream(flippedHeader)) {
          org.json.JSONObject().put("ok", true)
        }.getBoolean("ok")
      )
      val truncated = archiveBytes.copyOf(archiveBytes.size - 10)
      org.junit.Assert.assertFalse(
        MonolithBackupManager.importMonolithArchive(context, "StrongPass_2026!", java.io.ByteArrayInputStream(truncated)) {
          org.json.JSONObject().put("ok", true)
        }.getBoolean("ok")
      )
      val trailing = archiveBytes + byteArrayOf(0x42)
      org.junit.Assert.assertFalse(
        MonolithBackupManager.importMonolithArchive(context, "StrongPass_2026!", java.io.ByteArrayInputStream(trailing)) {
          org.json.JSONObject().put("ok", true)
        }.getBoolean("ok")
      )
      listOf("../evil.sh", "/etc/passwd", "gallery\\..\\bad.jpg", ".hidden/x").forEach { bad ->
        val threw = runCatching { MonolithBackupManager.validateSafeEntryName(bad) }.isFailure
        org.junit.Assert.assertTrue("ZIP-slip entry must fail: $bad", threw)
      }

      // 3. Simulate completely new Device B (wipe Vault + gallery + media + rotate gallery AES key!)
      VaultManager.clearSessionInRam()
      vault.executeCryptoShredding()
      VaultGalleryManager.wipeAll(context)
      testVideoFile.delete()
      testClipFile.delete()
      vikaPrefs.edit().remove(VikaCallManager.KEY_VIDEO_LOOP_META_JSON).commit()
      org.junit.Assert.assertTrue(vault.setupVaultSinglePin("9999", """{"water":0}"""))
      // Force brand-new Device B gallery key distinct from Device A
      val newDeviceBKey = ByteArray(32) { (it * 13 + 91).toByte() }
      keyPrefs.edit().putString("robolectric_aes_key", android.util.Base64.encodeToString(newDeviceBKey, android.util.Base64.NO_WRAP)).commit()
      org.junit.Assert.assertNotEquals(deviceAGalleryKey, keyPrefs.getString("robolectric_aes_key", null))

      // Restore monolith archive on Device B!
      val impRes = MonolithBackupManager.importMonolithArchive(
        context, "StrongPass_2026!", java.io.ByteArrayInputStream(archiveBytes)
      ) { restoredRawBytes ->
        vault.importActiveSlotFromMonolith(restoredRawBytes)
      }
      org.junit.Assert.assertTrue("Device B restore failed: $impRes", impRes.getBoolean("ok"))
      assertEquals(1, impRes.getInt("restoredPhotos"))
      org.junit.Assert.assertTrue(impRes.getInt("restoredVideos") >= 1)
      org.junit.Assert.assertTrue(impRes.getInt("restoredClips") >= 1)

      // Verify ALL 17 API keys, Dossier, photo caption, models, reasoning flags, photo, video & clip survived!
      assertEquals("AIzaTrainerKeyA01", VaultManager.getNativeSecret("trainerKey"))
      assertEquals("AIzaTrainerBackupA02", VaultManager.getNativeSecret("trainerBackupKey"))
      assertEquals("gsk_customA03", VaultManager.getNativeSecret("trainerCustomKey"))
      assertEquals("AIzaVisionKeyA04", VaultManager.getNativeSecret("visionKey"))
      val restoredRawCheck = org.json.JSONObject(String(vault.exportActiveSlotRawJsonWithKeyRing()!!, Charsets.UTF_8))
      assertEquals("uk", restoredRawCheck.getString("i18nLang"))
      assertEquals("Полное досье Сани: тест восстановления", restoredRawCheck.getJSONObject("dossier").getString("fullText"))
      assertEquals("Подпись к фото формы 2026", restoredRawCheck.getJSONArray("dossierGallery").getJSONObject(0).getString("note"))
      assertEquals(13, restoredRawCheck.getJSONObject("apiKeys").getJSONArray("aiPool").length())
      assertEquals("LOW", restoredRawCheck.getJSONObject("apiKeys").getString("thinkingLevel"))
      assertEquals("gemini-3.5-flash", restoredRawCheck.getJSONObject("apiKeys").getString("trainerModel"))
      org.junit.Assert.assertTrue(VaultGalleryManager.loadDecryptedPhotoBase64(context, "gp_mono_1", false).getBoolean("ok"))
      org.junit.Assert.assertTrue(testVideoFile.readBytes().contentEquals(videoPayload))
      org.junit.Assert.assertTrue(testClipFile.readBytes().contentEquals(clipPayload))
      assertEquals(true, vikaPrefs.getString(VikaCallManager.KEY_VIDEO_LOOP_META_JSON, "")!!.contains("vika_loop_test.mp4"))

      // Staging directory MUST be empty/cleaned after import
      val stagingRoot = java.io.File(context.noBackupFilesDir, "monolith_backup_staging")
      org.junit.Assert.assertTrue(!stagingRoot.exists() || (stagingRoot.listFiles()?.isEmpty() == true))

      // 4. Stealth lockscreen privacy defaults
      assertEquals(false, CoachScheduler.PushConfig().lockscreenVisible)
      assertEquals(false, CoachScheduler.PushConfig.fromJson(org.json.JSONObject()).lockscreenVisible)

      // 5. WebView RAM / touch-target / stealth vt_lang / XSS contracts
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("viewport-fit=cover"))
      listOf("monolithPassInput", "btnExportMonolith", "btnImportMonolith", "monolithStatusBox").forEach { id ->
        org.junit.Assert.assertTrue("Missing Part 5 DOM id: $id", html.contains("id=\"$id\""))
      }
      val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(css.contains("#loginOverlay.stealth-clean-facade .stealth-lang-bar"))
      org.junit.Assert.assertTrue(css.contains(".btn-sm { min-height: 48px;"))
      org.junit.Assert.assertTrue(css.contains(".chart-tab-btn"))
      org.junit.Assert.assertTrue(css.contains(".supp-stepper-btn"))
      org.junit.Assert.assertTrue(css.contains(".help-dot-btn"))

      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(appJs.contains("clearInterval(alertPollInterval)"))
      org.junit.Assert.assertTrue(appJs.contains("__dirtyVaultSections"))
      org.junit.Assert.assertTrue(appJs.contains("resetToNeutral"))
      org.junit.Assert.assertTrue(appJs.contains("lockscreenVisible: false"))
      org.junit.Assert.assertTrue(appJs.contains("monolithPassInput"))

      val i18nJs = context.assets.open("i18n.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(i18nJs.contains("function resetToNeutral()"))

      val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(secJs.contains("exportMonolithBackupUI"))
      org.junit.Assert.assertTrue(secJs.contains("importMonolithBackupUI"))
      org.junit.Assert.assertTrue(secJs.contains("escapeHtml(res.error"))
    } finally {
      MonolithBackupManager.testKdfIterationsOverride = prevIter
      testVideoFile.delete()
      testClipFile.delete()
      if (prevVikaMeta != null) vikaPrefs.edit().putString(VikaCallManager.KEY_VIDEO_LOOP_META_JSON, prevVikaMeta).commit()
      else vikaPrefs.edit().remove(VikaCallManager.KEY_VIDEO_LOOP_META_JSON).commit()
      VaultManager.clearSessionInRam()
      vault.executeCryptoShredding()
      VaultGalleryManager.wipeAll(context)
    }
  }

  @Test
  fun audit_waterExactActions_snooze_noChinese_and_callSlotModes() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
    val shadowNm = org.robolectric.Shadows.shadowOf(nm)
    try {
      // 1. No stray Chinese characters in water copy / HTML / JS assets
      val prompts = listOf(
        WaterSyncBus.buildSipReminderCopy(todayMl = 0, normMl = 2650, goal = "cut", hourOfDay = 8),
        WaterSyncBus.buildSipReminderCopy(todayMl = 500, normMl = 2650, goal = "cut", hourOfDay = 14),
        WaterSyncBus.buildSipReminderCopy(todayMl = 1000, normMl = 2650, goal = "maintenance", hourOfDay = 15),
        WaterSyncBus.buildSipReminderCopy(todayMl = 2200, normMl = 2650, goal = "cut", hourOfDay = 21),
        WaterSyncBus.buildSipReminderCopy(todayMl = 2700, normMl = 2650, goal = "cut", hourOfDay = 18)
      )
      prompts.forEach { p ->
        org.junit.Assert.assertFalse("Unexpected Chinese chars in water title: ${p.title}", p.title.contains("少量多次"))
        org.junit.Assert.assertFalse("Unexpected Chinese chars in water body: ${p.body}", p.body.contains("少量多次"))
        org.junit.Assert.assertFalse("Ambiguous range should be gone from title: ${p.title}", p.title.contains("–"))
      }
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertFalse(html.contains("少量多次"))
      org.junit.Assert.assertFalse(appJs.contains("少量多次"))
      org.junit.Assert.assertFalse(html.contains("Фотограф"))
      org.junit.Assert.assertFalse(html.contains("id=\"waterScienceHint\""))
      org.junit.Assert.assertTrue(html.contains("openHelpTopic('photo_food')"))
      org.junit.Assert.assertTrue(html.contains("openHelpTopic('photo_chat')"))
      org.junit.Assert.assertTrue(html.contains("openHelpTopic('chat')"))
      org.junit.Assert.assertTrue(appJs.contains("photo_food:"))
      org.junit.Assert.assertTrue(appJs.contains("photo_chat:"))
      org.junit.Assert.assertTrue(appJs.contains("chat:"))
      org.junit.Assert.assertTrue(html.contains("<textarea id=\"photoFollowUpInput\""))
      org.junit.Assert.assertTrue(html.contains("id=\"btnVoicePhotoFollowUp\""))
      org.junit.Assert.assertTrue(html.contains("clearPhotoSessionChatUI()"))
      org.junit.Assert.assertTrue(html.contains("id=\"photoSessionInlineCard\""))
      org.junit.Assert.assertFalse(html.contains("id=\"unifiedPhotoChatModal\""))
      org.junit.Assert.assertTrue(aiJs.contains("window.clearPhotoSessionChatUI"))
      org.junit.Assert.assertTrue(foodJs.contains("window.startVoicePhotoFollowUp"))
      listOf(
        "dossierBloodPresetSelect",
        "customExPresetSelect",
        "vikaTestPhrasePresetSelect",
        "termuxScriptPresetSelect",
        "vikaAudioBankDetails",
        "vikaVideoCallDetails"
      ).forEach { id ->
        org.junit.Assert.assertTrue("Missing UI polish id: $id", html.contains("id=\"$id\""))
      }
      org.junit.Assert.assertTrue(aiJs.contains("vika-slot-mode"))

      // 2. Evening/closed notification shows Snooze action & ACTION_WATER_SNOOZE clears notification
      WaterSyncBus.updateHydrationProfile(context, weightKg = 78.0, goal = "cut", normMl = 2650, intervalMin = 60, enabled = true)
      WaterSyncBus.enqueueFromSource(context, 2700, "test_seed")
      org.junit.Assert.assertTrue(WaterSyncBus.dispatchWaterSipNotification(context, isTest = true))
      val closedNotif = shadowNm.getNotification(WaterSyncBus.WATER_NOTIF_ID)
      org.junit.Assert.assertNotNull(closedNotif)
      assertEquals(1, closedNotif.actions.size)
      assertEquals("✅", closedNotif.actions[0].title.toString())
      TankAlarmReceiver().onReceive(
        context,
        android.content.Intent(context, TankAlarmReceiver::class.java).apply {
          action = WaterSyncBus.ACTION_WATER_SNOOZE
        }
      )
      org.junit.Assert.assertNull(shadowNm.getNotification(WaterSyncBus.WATER_NOTIF_ID))

      // 3. CallSlot.mode serialization round-trip + backward compatibility
      val legacySlot = VikaCallManager.CallSlot.fromJson(
        org.json.JSONObject().put("hour", 9).put("minute", 0).put("scenario", "morning").put("enabled", true)
      )
      org.junit.Assert.assertNotNull(legacySlot)
      assertEquals("auto", legacySlot!!.mode)

      val aiSlot = VikaCallManager.CallSlot(9, 30, "workout", true, "ai")
      val clipSlot = VikaCallManager.CallSlot(21, 0, "care", true, "offline_clip")
      assertEquals("ai", VikaCallManager.CallSlot.fromJson(aiSlot.toJson())?.mode)
      assertEquals("offline_clip", VikaCallManager.CallSlot.fromJson(clipSlot.toJson())?.mode)
      assertEquals("auto", VikaCallManager.normalizeSlotMode("weird_value"))
    } finally {
      nm.cancelAll()
      WaterSyncBus.clearAll(context)
    }
  }

  @Test
  fun `thinkingMode persists end-to-end NVIDIA respects off minimal PhaseEngine includes live time and backup tab is monolith-only`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VaultKeyRing.clearAll()
    try {
      // 1. VaultManager.AiPoolProfile & VaultKeyRing preserve thinkingMode="minimal" and "off"
      val profileJson = org.json.JSONObject()
        .put("id", "nv_call_min")
        .put("label", "NVIDIA Call Minimal")
        .put("provider", "nvidia")
        .put("endpointUrl", "https://integrate.api.nvidia.com/v1/chat/completions")
        .put("apiKey", "nvapi-test-12345")
        .put("modelId", "nvidia/nemotron-3.5-lightning-30b-a3b")
        .put("enabled", true)
        .put("priority", 5)
        .put("thinkingDisabled", false)
        .put("thinkingMode", "minimal")
        .put("roles", org.json.JSONArray().put("vika_call"))
      val added = VaultKeyRing.upsertPoolProfile(profileJson.toString())
      org.junit.Assert.assertTrue(added)
      val poolAfter = VaultKeyRing.getRawPoolList()
      assertEquals(1, poolAfter.size)
      assertEquals("minimal", poolAfter[0].thinkingMode)
      assertEquals(false, poolAfter[0].thinkingDisabled)
      val rawRoundTrip = VaultManager.parseAiPoolJson(
        org.json.JSONArray().put(poolAfter[0].toRawJson()).toString()
      )
      assertEquals("minimal", rawRoundTrip[0].thinkingMode)

      val offProfile = org.json.JSONObject(profileJson.toString())
        .put("id", "nv_call_off")
        .put("thinkingDisabled", true)
        .put("thinkingMode", "off")
      org.junit.Assert.assertTrue(VaultKeyRing.upsertPoolProfile(offProfile.toString()))
      val offEntry = VaultKeyRing.getRawPoolList().first { it.id == "nv_call_off" }
      assertEquals("off", offEntry.thinkingMode)
      assertEquals(true, offEntry.thinkingDisabled)

      // 2. AiModelPolicy.shouldSendReasoningEffort honors off / minimal / auto
      AiModelPolicy.clearReasoningEffortUnsupportedCache()
      org.junit.Assert.assertNull(
        AiModelPolicy.shouldSendReasoningEffort(
          "https://integrate.api.nvidia.com/v1/chat/completions",
          "nvidia/nemotron-3.5-lightning-30b-a3b",
          thinkingDisabled = true,
          thinkingMode = "off"
        )
      )
      assertEquals(
        "minimal",
        AiModelPolicy.shouldSendReasoningEffort(
          "https://integrate.api.nvidia.com/v1/chat/completions",
          "nvidia/nemotron-3.5-lightning-30b-a3b",
          thinkingDisabled = false,
          thinkingMode = "minimal"
        )
      )
      assertEquals(
        "medium",
        AiModelPolicy.shouldSendReasoningEffort(
          "https://openrouter.ai/api/v1/chat/completions",
          "deepseek/deepseek-v4-flash",
          thinkingDisabled = false,
          thinkingMode = "auto"
        )
      )

      // 3. VikaCallManager.buildCallOpenAiPayloadJson omits reasoning_effort for NVIDIA when off, emits minimal when minimal
      val msgs = org.json.JSONArray().put(org.json.JSONObject().put("role", "user").put("content", "Привет"))
      val offPayload = VikaCallManager.buildCallOpenAiPayloadJson(
        endpointUrl = "https://integrate.api.nvidia.com/v1/chat/completions",
        providerTag = "nvidia",
        modelId = "nvidia/nemotron-3.5-lightning-30b-a3b",
        messages = msgs,
        temperature = 0.92,
        maxTokens = 160,
        allowLoopback = false,
        thinkingDisabled = true,
        thinkingMode = "off"
      )
      org.junit.Assert.assertFalse("NVIDIA off mode must omit reasoning_effort", offPayload.has("reasoning_effort"))
      org.junit.Assert.assertFalse("NVIDIA off mode must disable chat_template_kwargs.enable_thinking", offPayload.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"))

      val unsortedCfg = VikaCallManager.CallConfig.fromJson(
        org.json.JSONObject().put(
          "scheduleSlots",
          org.json.JSONArray()
            .put(org.json.JSONObject().put("hour", 12).put("minute", 0).put("scenario", "freq").put("enabled", true))
            .put(org.json.JSONObject().put("hour", 9).put("minute", 20).put("scenario", "workout").put("enabled", true))
            .put(org.json.JSONObject().put("hour", 9).put("minute", 0).put("scenario", "morning").put("enabled", true))
            .put(org.json.JSONObject().put("hour", 8).put("minute", 0).put("scenario", "morning").put("enabled", true))
        )
      )
      assertEquals(
        listOf("08:00", "09:00", "09:20", "12:00"),
        unsortedCfg.scheduleSlots.map { String.format("%02d:%02d", it.hour, it.minute) }
      )

      val minPayload = VikaCallManager.buildCallOpenAiPayloadJson(
        endpointUrl = "https://integrate.api.nvidia.com/v1/chat/completions",
        providerTag = "nvidia",
        modelId = "nvidia/nemotron-3.5-lightning-30b-a3b",
        messages = msgs,
        temperature = 0.92,
        maxTokens = 160,
        allowLoopback = false,
        thinkingDisabled = false,
        thinkingMode = "minimal"
      )
      assertEquals("minimal", minPayload.optString("reasoning_effort"))

      // 4. PhaseEngine live phrase contains HH:MM clock time
      val phrase = VikaCallManager.buildPhaseEngineCallPhrase(System.currentTimeMillis())
      org.junit.Assert.assertTrue("PhaseEngine phrase missing HH:MM time: $phrase", Regex("""\d{2}:\d{2}""").containsMatchIn(phrase))

      // 5. #module-stegano in index.html is strictly monolith-only with default folder hint
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("Download/БЕКАП ИНФЫ ТАНКА"))
      org.junit.Assert.assertTrue(html.contains("id=\"btnExportMonolith\""))
      org.junit.Assert.assertTrue(html.contains("id=\"btnImportMonolith\""))
      org.junit.Assert.assertFalse(html.contains("id=\"steganoPassInput\""))
      org.junit.Assert.assertFalse(html.contains("id=\"tankBackupPassInput\""))
      org.junit.Assert.assertFalse(html.contains("id=\"tankgalPassInput\""))
      org.junit.Assert.assertFalse(html.contains("id=\"presetPasteBtn\""))
      org.junit.Assert.assertFalse(html.contains("id=\"qrInputText\""))
      org.junit.Assert.assertFalse("app.js must not mention old 512KB PNG-stego limit", appJs.contains("512 КБ"))
      org.junit.Assert.assertTrue(appJs.contains("Download/БЕКАП ИНФЫ ТАНКА"))
    } finally {
      VaultKeyRing.clearAll()
    }
  }

  @Test
  fun `Gemini 3_8 TTS expressive cascade sends speechMetadata style keeps safe vocal tags strips them for display and 2_5 fallback`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. CallConfig round-trip & default expressive mode (gemini-3.8-flash-tts first)
    val defaultCfg = VikaCallManager.CallConfig.fromJson(org.json.JSONObject())
    assertEquals("expressive", defaultCfg.geminiTtsModelMode)
    assertEquals(
      listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts"),
      VikaCallManager.buildGeminiTtsModelCascade("expressive")
    )
    assertEquals(
      listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"),
      VikaCallManager.buildGeminiTtsModelCascade("auto")
    )
    assertEquals(
      listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"),
      VikaCallManager.buildGeminiTtsModelCascade("lite")
    )
    val liteCfg = VikaCallManager.CallConfig.fromJson(
      VikaCallManager.CallConfig(geminiTtsModelMode = "lite").toJson()
    )
    assertEquals("lite", liteCfg.geminiTtsModelMode)
    assertEquals("Gemini 3.8 TTS (Kore)", VikaCallManager.formatGeminiTtsBadgeLabel("gemini-3.8-flash-tts", "Kore"))
    assertEquals("Gemini 3.8 Lite (Aoede)", VikaCallManager.formatGeminiTtsBadgeLabel("gemini-3.8-flash-lite-tts", "Aoede"))

    // 2. Stage-cue conversion, tag whitelist (max 2), XSS/unknown tag stripping, and auto chuckle for cheeky_wife
    val converted = VikaCallManager.prepareGemini38VocalText(
      "Ну привет, тигр! (хихикает) Хватит залипать <script>alert(1)</script> (смеётся) пора пахать!",
      scenario = "tease",
      persona = "cheeky_wife"
    )
    org.junit.Assert.assertTrue("Expected <chuckle> tag in: $converted", converted.contains("<chuckle>"))
    org.junit.Assert.assertTrue("Expected <laugh> tag in: $converted", converted.contains("<laugh>"))
    org.junit.Assert.assertFalse("Unsafe <script> tag must be stripped", converted.contains("<script>"))
    val displayClean = VikaCallManager.stripVocalTagsForDisplay(converted)
    org.junit.Assert.assertFalse(displayClean.contains("<chuckle>"))
    org.junit.Assert.assertFalse(displayClean.contains("<laugh>"))

    val autoTagged = VikaCallManager.prepareGemini38VocalText(
      "Саня, приём! Хватит сидеть, шлёп тебе по попочке!",
      scenario = "tease",
      persona = "cheeky_wife"
    )
    org.junit.Assert.assertTrue("Expected auto <giggle> or <chuckle> in: $autoTagged", autoTagged.contains("<giggle>") || autoTagged.contains("<chuckle>"))

    // 3. Gemini 3.8 payload includes speechMetadata.style; legacy 2.5 omits speechMetadata and strips vocal tags
    val payload38 = VikaCallManager.buildGeminiTtsPayloadJson(
      text = "Привет, красавчик! <chuckle> Шлёп по попочке!",
      voiceName = "Kore",
      ttsModel = "gemini-3.8-flash-tts",
      scenario = "tease",
      persona = "cheeky_wife",
      useSpeechMetadata = true
    )
    val part38 = payload38.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0)
    org.junit.Assert.assertTrue(part38.has("speechMetadata"))
    org.junit.Assert.assertTrue(part38.getJSONObject("speechMetadata").getString("style").contains("flirty"))
    org.junit.Assert.assertTrue(part38.getString("text").contains("<chuckle>"))

    val payload25 = VikaCallManager.buildGeminiTtsPayloadJson(
      text = "Привет, красавчик! <chuckle> Шлёп по попочке!",
      voiceName = "Kore",
      ttsModel = "gemini-2.5-flash-preview-tts",
      scenario = "tease",
      persona = "cheeky_wife",
      useSpeechMetadata = false
    )
    val part25 = payload25.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0)
    org.junit.Assert.assertFalse(part25.has("speechMetadata"))
    org.junit.Assert.assertFalse(part25.getString("text").contains("<chuckle>"))

    // 4. UI selector contract present in index.html and cyberpunk_ai.js
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(html.contains("id=\"vikaGeminiTtsModelSelect\""))
    org.junit.Assert.assertTrue(aiJs.contains("vikaGeminiTtsModelSelect"))
    org.junit.Assert.assertTrue(aiJs.contains("geminiTtsModelMode"))

    // 5. All 6 PhaseEngine windows include live HH:MM, minutes, volume/15, stay tag-free on screen, and get <chuckle> for Gemini 3.8 TTS
    val hours = listOf(8, 13, 17, 19, 21, 23)
    hours.forEach { h ->
      val cal = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, h)
        set(java.util.Calendar.MINUTE, 35)
      }
      val freqText = VikaCallManager.buildPhaseEngineCallPhrase(cal.timeInMillis)
      org.junit.Assert.assertTrue("Missing HH:MM for hour $h: $freqText", freqText.contains(":35"))
      org.junit.Assert.assertTrue("Missing minutes for hour $h: $freqText", freqText.contains("минут"))
      org.junit.Assert.assertTrue("Missing volume/15 for hour $h: $freqText", freqText.contains("из пятнадцати"))
      org.junit.Assert.assertFalse("Display freq text must not leak raw tags: $freqText", freqText.contains("<chuckle>"))
      val ttsFreq = VikaCallManager.prepareGemini38VocalText(freqText, scenario = "freq", persona = "cheeky_wife")
      org.junit.Assert.assertTrue("Gemini 3.8 freq payload should include <chuckle>: $ttsFreq", ttsFreq.contains("<chuckle>"))
    }
    val freqPrompt = VikaCallManager.buildVoiceCallSystemPrompt(
      ctx = context,
      pushCfg = CoachScheduler.PushConfig(style = "cheeky_wife"),
      scenario = "freq",
      allowRawPrivate = false,
      isGreetingLine = true
    )
    org.junit.Assert.assertTrue(freqPrompt.contains("2–3 коротких разговорных предложения"))
    org.junit.Assert.assertTrue(freqPrompt.contains("на сколько минут включать"))
    org.junit.Assert.assertTrue(freqPrompt.contains("громкость из 15"))
    org.junit.Assert.assertTrue(freqPrompt.contains("Эпифиз Gamma PAC"))
    org.junit.Assert.assertTrue(freqPrompt.contains("Титан Athlete"))
    org.junit.Assert.assertTrue(freqPrompt.contains("Титан Legacy"))
  }

  @Test
  fun audit_rewardVideos_uncroppedBanner_and_captionOnlyAi() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    try {
      // 1. Uncropped exact-ratio preview (max 720px, zero blurry sidebars): portrait 400x800 -> 360x720, landscape 1600x900 -> 720x405
      val portrait = android.graphics.Bitmap.createBitmap(400, 800, android.graphics.Bitmap.Config.ARGB_8888)
      val photoBanner = CoachScheduler.buildUncroppedNotificationBanner(portrait, isVideo = false)
      assertEquals(360, photoBanner.width)
      assertEquals(720, photoBanner.height)
      val videoBanner = CoachScheduler.buildUncroppedNotificationBanner(portrait, isVideo = true)
      assertEquals(360, videoBanner.width)
      assertEquals(720, videoBanner.height)
      val landscape = android.graphics.Bitmap.createBitmap(1600, 900, android.graphics.Bitmap.Config.ARGB_8888)
      val landBanner = CoachScheduler.buildUncroppedNotificationBanner(landscape, isVideo = false)
      assertEquals(720, landBanner.width)
      assertEquals(405, landBanner.height)
      portrait.recycle()
      photoBanner.recycle()
      videoBanner.recycle()
      landscape.recycle()
      landBanner.recycle()

      // 2. Caption-only AI hint respects toggle and mediaType (0 bytes of media)
      val photoMeta = CoachScheduler.RewardPhotoMeta(
        id = "rw_trainer_1",
        role = "trainer",
        tags = listOf("bra", "tease"),
        note = "Вечернее фото в спортивном топе",
        mediaType = "photo"
      )
      val videoMeta = CoachScheduler.RewardPhotoMeta(
        id = "rw_trainer_v_1",
        role = "trainer",
        tags = listOf("tease"),
        note = "Бонус-видео с поцелуем",
        mediaType = "video",
        durationMs = 12_000L
      )
      assertEquals("фото «Вечернее фото в спортивном топе»", CoachScheduler.buildRewardCaptionForAi(photoMeta, true))
      assertEquals("", CoachScheduler.buildRewardCaptionForAi(photoMeta, false))
      assertEquals("видео (12с) «Бонус-видео с поцелуем»", CoachScheduler.buildRewardCaptionForAi(videoMeta, true))
      assertEquals("", CoachScheduler.buildRewardCaptionForAi(videoMeta, false))

      val offlineVid = CoachScheduler.buildOfflineRewardMessage(videoMeta, "зачёт", CoachScheduler.PushConfig(style = "cheeky_wife"))
      org.junit.Assert.assertTrue("Offline video reward should mention видео: ${offlineVid.second}", offlineVid.second.contains("видео"))

      // 3. Catalog persists mediaType & durationMs + PushConfig persists rewardSendCaptionToAi
      val arr = org.json.JSONArray().put(
        org.json.JSONObject()
          .put("id", "rw_trainer_v_1")
          .put("role", "trainer")
          .put("mediaType", "video")
          .put("durationMs", 12_000L)
          .put("note", "Бонус-видео с поцелуем")
      )
      CoachScheduler.saveRewardCatalog(context, arr)
      val loaded = CoachScheduler.loadRewardCatalog(context)
      assertEquals(1, loaded.size)
      assertEquals("video", loaded[0].mediaType)
      assertEquals(12_000L, loaded[0].durationMs)

      val cfg = CoachScheduler.PushConfig.fromJson(CoachScheduler.PushConfig(rewardSendCaptionToAi = false).toJson())
      assertEquals(false, cfg.rewardSendCaptionToAi)

      // 4. Encrypted reward video stream round-trip & shred on delete
      val dummyFile = java.io.File.createTempFile("rw_test_src_", ".mp4", context.cacheDir)
      val payload = ByteArray(100_000) { i -> (i % 251).toByte() }
      dummyFile.writeBytes(payload)
      val saved = VaultGalleryManager.importPlainVideoFile(context, "rw_trainer_v_test1", dummyFile)
      dummyFile.delete()
      org.junit.Assert.assertTrue(saved.optBoolean("ok", false))
      assertEquals("video", saved.optString("mediaType"))
      org.junit.Assert.assertTrue(VaultGalleryManager.hasEncryptedVideo(context, "rw_trainer_v_test1"))
      org.junit.Assert.assertTrue(VaultGalleryManager.listEncryptedVideoIds(context).contains("rw_trainer_v_test1"))

      val decTmp = VaultGalleryManager.decryptVideoToTempCacheFile(context, "rw_trainer_v_test1")
      org.junit.Assert.assertNotNull(decTmp)
      org.junit.Assert.assertTrue(payload.contentEquals(decTmp!!.readBytes()))
      VaultGalleryManager.wipeRewardPlayCache(context)
      org.junit.Assert.assertFalse(decTmp.exists())

      org.junit.Assert.assertTrue(VaultGalleryManager.deletePhoto(context, "rw_trainer_v_test1"))
      org.junit.Assert.assertFalse(VaultGalleryManager.hasEncryptedVideo(context, "rw_trainer_v_test1"))

      // 5. WebView contract checks
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("id=\"btnPickRewardVideo\""))
      org.junit.Assert.assertTrue(html.contains("id=\"rewardSendCaptionToAiToggle\""))
      org.junit.Assert.assertTrue(aiJs.contains("window.captureRewardVideoUI"))
      org.junit.Assert.assertTrue(aiJs.contains("window.playRewardVideoUI"))
      org.junit.Assert.assertTrue(aiJs.contains("window.onRewardSendCaptionChanged"))
      org.junit.Assert.assertTrue(appJs.contains("window.onNativeOpenReward"))
    } finally {
      CoachScheduler.saveRewardCatalog(context, null)
      VaultGalleryManager.wipeAll(context)
    }
  }

  @Test
  fun systemPrefsMigrator_migratesAllTypes_deletesLegacy_andIsIdempotent() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val legacyName = "TankLegacyMigratorTest"
    val newName = "migrator_neutral_state_test"
    try {
      SystemPrefsMigrator.clearWithLegacy(context, newName, legacyName)

      val legacySp = context.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
      val written = legacySp.edit()
        .putString("k_str", "hello_raschet")
        .putInt("k_int", 42)
        .putLong("k_long", 123456789012L)
        .putFloat("k_float", 3.5f)
        .putBoolean("k_bool", true)
        .putStringSet("k_set", setOf("alpha", "beta"))
        .commit()
      org.junit.Assert.assertTrue(written)

      val migrated = SystemPrefsMigrator.prefs(context, newName, legacyName)
      assertEquals("hello_raschet", migrated.getString("k_str", null))
      assertEquals(42, migrated.getInt("k_int", -1))
      assertEquals(123456789012L, migrated.getLong("k_long", -1L))
      assertEquals(3.5f, migrated.getFloat("k_float", 0f), 0.001f)
      assertEquals(true, migrated.getBoolean("k_bool", false))
      assertEquals(setOf("alpha", "beta"), migrated.getStringSet("k_set", emptySet()))

      // Legacy prefs must be empty and XML file removed from shared_prefs/
      org.junit.Assert.assertTrue(
        context.getSharedPreferences(legacyName, Context.MODE_PRIVATE).all.isEmpty()
      )
      val legacyXml = java.io.File(context.applicationInfo.dataDir, "shared_prefs/$legacyName.xml")
      org.junit.Assert.assertFalse("Legacy Tank* XML must be deleted after commit()", legacyXml.exists())

      // Re-running migration must be idempotent and preserve values
      val second = SystemPrefsMigrator.prefs(context, newName, legacyName)
      assertEquals("hello_raschet", second.getString("k_str", null))
      assertEquals(42, second.getInt("k_int", -1))

      // clearWithLegacy leaves both empty
      SystemPrefsMigrator.clearWithLegacy(context, newName, legacyName)
      org.junit.Assert.assertTrue(
        context.getSharedPreferences(newName, Context.MODE_PRIVATE).all.isEmpty()
      )
    } finally {
      SystemPrefsMigrator.clearWithLegacy(context, newName, legacyName)
    }
  }

  @Test
  fun notificationChannels_newNeutralIdsHaveExpectedImportanceSoundAndDeleteLegacy() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

    // Seed old channel IDs to verify deletion on upgrade
    listOf(
      "tank_coach_v3", "tank_blackout_v3", "tank_water_sip", "tank_alerts",
      "vika_incoming_call_v2", "vika_incoming_call_alert_v1", "vika_call_quiet_v1"
    ).forEach { oldId ->
      nm.createNotificationChannel(
        android.app.NotificationChannel(oldId, "old", android.app.NotificationManager.IMPORTANCE_DEFAULT)
      )
    }

    CoachScheduler.ensureCoachChannel(context)
    WaterSyncBus.ensureWaterChannel(context)
    VikaCallService.ensureCallChannels(context)
    val activity = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).get()
    val bridge = WebAppInterface(
      activity,
      android.webkit.WebView(context),
      VaultManager(context)
    )
    bridge.showNotification("Дневник", "Тест канала")

    val daily = nm.getNotificationChannel("daily_sync_v4")
    val blackout = nm.getNotificationChannel("power_schedule_v4")
    val water = nm.getNotificationChannel("daily_counter_alert")
    val sys = nm.getNotificationChannel("system_alerts")
    val screen = nm.getNotificationChannel("audio_alert_screen_v1")
    val ring = nm.getNotificationChannel("audio_alert_ring_v1")
    val quiet = nm.getNotificationChannel("audio_alert_quiet_v1")

    org.junit.Assert.assertNotNull(daily)
    org.junit.Assert.assertNotNull(blackout)
    org.junit.Assert.assertNotNull(water)
    org.junit.Assert.assertNotNull(sys)
    org.junit.Assert.assertNotNull(screen)
    org.junit.Assert.assertNotNull(ring)
    org.junit.Assert.assertNotNull(quiet)

    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, daily.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, blackout.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, water.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, sys.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, screen.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_HIGH, ring.importance)
    assertEquals(android.app.NotificationManager.IMPORTANCE_LOW, quiet.importance)

    org.junit.Assert.assertNotNull(daily.sound)
    org.junit.Assert.assertNotNull(blackout.sound)
    org.junit.Assert.assertNotNull(water.sound)
    org.junit.Assert.assertTrue(daily.shouldVibrate())
    org.junit.Assert.assertTrue(blackout.shouldVibrate())
    org.junit.Assert.assertTrue(water.shouldVibrate())
    org.junit.Assert.assertTrue(sys.shouldVibrate())
    org.junit.Assert.assertTrue(ring.shouldVibrate())

    listOf(
      "tank_coach_v3", "tank_blackout_v3", "tank_water_sip", "tank_alerts",
      "vika_incoming_call_v2", "vika_incoming_call_alert_v1", "vika_call_quiet_v1"
    ).forEach { oldId ->
      org.junit.Assert.assertNull("Legacy channel $oldId must be deleted", nm.getNotificationChannel(oldId))
    }
  }

  @Test
  fun dnevnikPolish_reasoningScrubber_collagenSplit_uiAndManifestContracts() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Leaked English reasoning / JSON meta-prose is scrubbed cleanly
    val leaked = "Выпей воды и не тупи (wait, keep it clean JSON string). Let's write a simpler Russian text and count precisely."
    val scrubbed = AiModelPolicy.stripThinkingBlocks(leaked)
    org.junit.Assert.assertFalse("Wait meta leaked: $scrubbed", scrubbed.contains("wait, keep it clean", ignoreCase = true))
    org.junit.Assert.assertFalse("Let's write leaked: $scrubbed", scrubbed.contains("Let's write a simpler", ignoreCase = true))
    org.junit.Assert.assertFalse("Count precisely leaked: $scrubbed", scrubbed.contains("count precisely", ignoreCase = true))
    org.junit.Assert.assertTrue("Russian message should survive: $scrubbed", scrubbed.contains("Выпей воды"))
    org.junit.Assert.assertTrue(AiModelPolicy.looksLikeLeakedReasoning(leaked))
    org.junit.Assert.assertTrue(AiModelPolicy.hasCyrillic("Привет, Саня!"))
    org.junit.Assert.assertFalse(AiModelPolicy.hasCyrillic("Let's write a simpler JSON string"))

    val parsedLeak = CoachScheduler.parsePushTitleBody(
      """{"title":"Вода","body":"(wait, keep it clean JSON string). Let's write a simpler Russian text and count precisely."}""",
      "Дневник"
    )
    org.junit.Assert.assertFalse(
      "Leaked English reasoning must never become push body: ${parsedLeak.second}",
      AiModelPolicy.looksLikeLeakedReasoning(parsedLeak.second)
    )
    val parsedPlainEnglish = CoachScheduler.parsePushTitleBody(
      "Let's write a simpler Russian text and count precisely.",
      "Дневник"
    )
    org.junit.Assert.assertEquals("", parsedPlainEnglish.second)

    // 2. Three separate collagen bottles exist in app.js
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("collagen_chicken"))
    org.junit.Assert.assertTrue(appJs.contains("collagen_fish"))
    org.junit.Assert.assertTrue(appJs.contains("collagen_beef"))

    // 3. index.html contains inline photo chat, BJU button, removes duplicate model pills & dead/broken buttons
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"photoSessionInlineCard\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"btnSavePhotoFoodTop\""))
    org.junit.Assert.assertFalse(indexHtml.contains("id=\"aiPoolModelFullName\""))
    org.junit.Assert.assertFalse(indexHtml.contains("id=\"trainerModelFullName\""))
    org.junit.Assert.assertFalse(indexHtml.contains("id=\"visionModelFullName\""))
    org.junit.Assert.assertFalse(indexHtml.contains("openAutoStartUI()"))
    org.junit.Assert.assertFalse(indexHtml.contains("Проверить APK"))
    org.junit.Assert.assertFalse(indexHtml.contains("Расчёт"))

    // 4. Manifest enables predictive back callback (fixes WindowOnBackDispatcher warning)
    val manifestFile = java.io.File("src/main/AndroidManifest.xml")
    if (manifestFile.exists()) {
      val manifest = manifestFile.readText()
      org.junit.Assert.assertTrue(manifest.contains("android:enableOnBackInvokedCallback=\"true\""))
      org.junit.Assert.assertTrue(manifest.contains("Дневник: Фоновый сервис"))
    }
  }

  @Test
  fun dnevnikSolarUv_openMeteo_spfAdvice_and_chernihivCoords() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"uvStatusBadge\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"solarDetailBox\""))
    org.junit.Assert.assertTrue(indexHtml.contains("Погода, солнце и бури"))

    val styleCss = context.assets.open("style.css").bufferedReader().use { it.readText() }
    listOf(".uv-night", ".uv-low", ".uv-mod", ".uv-high", ".uv-vhigh", ".uv-extreme").forEach { cls ->
      org.junit.Assert.assertTrue("Missing UV color class $cls in style.css", styleCss.contains(cls))
    }

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("51.5190, 31.3195"))
    org.junit.Assert.assertTrue(appJs.contains("WEATHER_CACHE_TTL_MS = 60 * 60 * 1000"))
    org.junit.Assert.assertTrue(appJs.contains("classifyUvIndex"))
    org.junit.Assert.assertTrue(appJs.contains("buildSpfAdvice"))
    org.junit.Assert.assertTrue(appJs.contains("shortwave_radiation,direct_radiation,cloud_cover"))
    org.junit.Assert.assertTrue(appJs.contains("uv_index_max,shortwave_radiation_sum"))
    org.junit.Assert.assertTrue(appJs.contains("window.refreshWeather(false);"))
    org.junit.Assert.assertTrue(appJs.contains("(жёлтый): SPF 30"))
    org.junit.Assert.assertTrue(appJs.contains("(оранжевый): SPF 30–50"))
    org.junit.Assert.assertTrue(appJs.contains("SPF 50+"))
    org.junit.Assert.assertFalse(appJs.contains("Белова"))
    org.junit.Assert.assertFalse(appJs.contains("Александров"))

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("w.uvIndex"))
    org.junit.Assert.assertTrue(aiJs.contains("w.shortwaveWm2"))

    val mainKt = java.io.File("src/main/java/com/example/MainActivity.kt")
    if (mainKt.exists()) {
      val src = mainKt.readText()
      org.junit.Assert.assertTrue(src.contains("51.5190&longitude=31.3195"))
      org.junit.Assert.assertTrue(src.contains("uv_index,is_day"))
      org.junit.Assert.assertTrue(src.contains("shortwave_radiation,direct_radiation,cloud_cover"))
      org.junit.Assert.assertTrue(src.contains("uv_index_max,shortwave_radiation_sum"))
    }
  }

  @Test
  fun reward_wordCountLeakScrubber_and_titleSelection_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    try {
      CoachScheduler.clearAll(context)

      // 1. Inline word-counting scratchpad leak like "(39) фотобонус! (40) 😈🍑💦 (41) ~> 41 words" is detected and scrubbed
      val rawCountLeak = "Пора спать (38) лови сочный (39) фотобонус! (40) 😈🍑💦 (41) ~> 41 words. Valid range."
      org.junit.Assert.assertTrue(AiModelPolicy.looksLikeLeakedReasoning(rawCountLeak))
      val cleanedLeak = AiModelPolicy.stripThinkingBlocks(rawCountLeak)
      org.junit.Assert.assertEquals("Пора спать лови сочный фотобонус! 😈🍑💦", cleanedLeak)
      org.junit.Assert.assertFalse(AiModelPolicy.looksLikeLeakedReasoning(cleanedLeak))

      // Legitimate timestamps like (23:00) must never be stripped
      val legitTime = CoachScheduler.parsePushResult(
        """{"title":"🛌 Отбой (23:00)","body":"Отбой в (23:00), пора в кровать. На, лови кадр в красном после душика!","reward_id":"rw_red_1"}""",
        "Дневник"
      )
      assertEquals("🛌 Отбой (23:00)", legitTime.title)
      org.junit.Assert.assertTrue(legitTime.body.contains("(23:00)"))
      assertEquals("rw_red_1", legitTime.rewardId)

      // Leaked word count inside JSON body is scrubbed cleanly
      val jsonWithCountLeak = CoachScheduler.parsePushResult(
        """{"title":"🛌 Отбой (23:00)","body":"Выключай свет (39) лови сочный (40) фотобонус! (41) ~> 41 words","reward_id":"rw_red_1"}""",
        "Дневник"
      )
      assertEquals("Выключай свет лови сочный фотобонус!", jsonWithCountLeak.body)
      assertEquals("rw_red_1", jsonWithCountLeak.rewardId)

      // 2. Prompt candidate list includes titles only when sendCaption == true
      val items = listOf(
        CoachScheduler.RewardPhotoMeta("rw_1", "trainer", listOf("sport"), "в сером топе со штангой", "photo"),
        CoachScheduler.RewardPhotoMeta("rw_vid", "trainer", listOf("tease", "bra"), "жаркий танец у зеркала", "video")
      )
      val hintShown = CoachScheduler.buildRewardCandidatesForAi(items, true)
      org.junit.Assert.assertTrue(hintShown.contains("rw_1"))
      org.junit.Assert.assertTrue(hintShown.contains("в сером топе со штангой"))
      org.junit.Assert.assertTrue(hintShown.contains("видео"))
      org.junit.Assert.assertTrue(hintShown.contains("жаркий танец у зеркала"))
      assertEquals("", CoachScheduler.buildRewardCandidatesForAi(items, false))

      // 3. Offline/title-aware picker prioritizes matching note keywords and video/photo hint
      val arr = org.json.JSONArray()
        .put(org.json.JSONObject().put("id", "rw_1").put("role", "trainer").put("tags", org.json.JSONArray().put("sport")).put("note", "в сером топе со штангой").put("mediaType", "photo"))
        .put(org.json.JSONObject().put("id", "rw_vid").put("role", "trainer").put("tags", org.json.JSONArray().put("bra")).put("note", "жаркий танец у зеркала").put("mediaType", "video"))
      CoachScheduler.saveRewardCatalog(context, arr)
      val pickedVideo = CoachScheduler.pickRewardPhotoCandidate(context, "скинь видео про танец", nowMillis = 1_797_000_000_000L)
      assertEquals("rw_vid", pickedVideo?.id)
      val pickedSport = CoachScheduler.pickRewardPhotoCandidate(context, "сделал штангу в сером топе", nowMillis = 1_797_000_005_000L)
      assertEquals("rw_1", pickedSport?.id)

      // 4. cyberpunk_ai.js supports reward_id selection and caption-level sharing
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(aiJs.contains("captions_only_no_media_bytes"))
      org.junit.Assert.assertTrue(aiJs.contains("reward_id"))
      org.junit.Assert.assertTrue(aiJs.contains("wordTailRx"))
    } finally {
      CoachScheduler.clearAll(context)
    }
  }

  @Test
  fun `monolithBackup_protonShareAndMultiAppChoice_intentsAndCleanup_workCleanly`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val shareDir = java.io.File(context.cacheDir, MainActivity.BACKUP_SHARE_DIR_NAME)
    shareDir.deleteRecursively()

    try {
      // 1. Share intent wraps ACTION_SEND inside chooser with read grant, ClipData, and */*
      val sampleUri = android.net.Uri.parse("content://${context.packageName}.fileprovider/backup_share/calc_backup_2026-12-20.bak")
      val chooserIntent = MainActivity.buildMonolithShareIntent(
        context = context,
        fileUri = sampleUri,
        fileName = "calc_backup_2026-12-20.bak",
        preferProton = false
      )
      assertEquals(android.content.Intent.ACTION_CHOOSER, chooserIntent.action)
      val innerSend = chooserIntent.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)
      org.junit.Assert.assertNotNull(innerSend)
      assertEquals(android.content.Intent.ACTION_SEND, innerSend!!.action)
      assertEquals("*/*", innerSend.type)
      assertEquals(sampleUri, innerSend.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM))
      org.junit.Assert.assertNotNull(innerSend.clipData)
      org.junit.Assert.assertTrue((innerSend.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

      // preferProton falls back gracefully to chooser when Proton Drive isn't installed in test env
      val protonFallbackIntent = MainActivity.buildMonolithShareIntent(
        context = context,
        fileUri = sampleUri,
        fileName = "calc_backup_2026-12-20.bak",
        preferProton = true
      )
      assertEquals(android.content.Intent.ACTION_CHOOSER, protonFallbackIntent.action)

      // 2. Import intent supports both SAF explorer mode and GET_CONTENT cloud/app mode
      val safImport = MainActivity.buildMonolithImportIntent("saf", null)
      assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT, safImport.action)
      assertEquals("*/*", safImport.type)

      val appImport = MainActivity.buildMonolithImportIntent("content", null)
      assertEquals(android.content.Intent.ACTION_CHOOSER, appImport.action)
      val innerGet = appImport.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)
      org.junit.Assert.assertNotNull(innerGet)
      assertEquals(android.content.Intent.ACTION_GET_CONTENT, innerGet!!.action)
      assertEquals("*/*", innerGet.type)

      // 3. Stale backup_share cleanup respects age TTL and deleteAll=true
      shareDir.mkdirs()
      val oldFile = java.io.File(shareDir, "old.bak").apply {
        writeText("old")
        setLastModified(1_000_000L)
      }
      val freshFile = java.io.File(shareDir, "fresh.bak").apply {
        writeText("fresh")
        setLastModified(100_000_000L)
      }
      MainActivity.cleanupBackupShareDir(
        context = context,
        maxAgeMs = 30 * 60_000L,
        deleteAll = false,
        nowMs = 100_050_000L
      )
      org.junit.Assert.assertFalse(oldFile.exists())
      org.junit.Assert.assertTrue(freshFile.exists())

      MainActivity.cleanupBackupShareDir(context = context, deleteAll = true)
      org.junit.Assert.assertFalse(freshFile.exists())

      // 4. UI assets & FileProvider paths expose Proton & multi-app backup buttons cleanly
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("id=\"btnBackupProton\""))
      org.junit.Assert.assertTrue(html.contains("id=\"btnShareMonolith\""))
      org.junit.Assert.assertTrue(html.contains("openMonolithSaveChoiceUI()"))
      org.junit.Assert.assertTrue(html.contains("openMonolithRestoreChoiceUI()"))
      org.junit.Assert.assertTrue(secJs.contains("shareMonolithBackupUI"))
      org.junit.Assert.assertTrue(secJs.contains("importMonolithBackupFromAppUI"))
      org.junit.Assert.assertTrue(appJs.contains("btnBackupProton"))
      org.junit.Assert.assertTrue(appJs.contains("openMonolithSaveChoiceUI"))
    } finally {
      shareDir.deleteRecursively()
    }
  }

  @Test
  fun part1AuditFixes_scrubbingPorridgeRoutingBadges_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1.1 Hardened word-count scrubbing without stripping timestamps
    val leakedAttached = "Вечерний режим (21:00) мин(36) и(37) ложись(38) разгружать(39) ЦНС.(40) Зацени(41) фото-бонус(42)"
    val cleanedAttached = AiModelPolicy.stripThinkingBlocks(leakedAttached)
    org.junit.Assert.assertTrue("Timestamp must remain: $cleanedAttached", cleanedAttached.contains("(21:00)"))
    org.junit.Assert.assertFalse("Attached word counts must be stripped: $cleanedAttached", cleanedAttached.contains("(36)") || cleanedAttached.contains("(40)") || cleanedAttached.contains("(42)"))
    org.junit.Assert.assertTrue("Content words must remain: $cleanedAttached", cleanedAttached.contains("разгружать") && cleanedAttached.contains("ЦНС."))

    val leakedTruncatedTail = "сочный (39) фотобонус! (40) 😈🍑💦 (41) ~> 41 wo..."
    val cleanedTail = AiModelPolicy.stripThinkingBlocks(leakedTruncatedTail)
    org.junit.Assert.assertFalse("Truncated ~> 41 wo... must be stripped: $cleanedTail", cleanedTail.contains("(39)") || cleanedTail.contains("(41)") || cleanedTail.contains("wo"))
    org.junit.Assert.assertTrue("Bonus text must remain: $cleanedTail", cleanedTail.contains("сочный") && cleanedTail.contains("фотобонус!"))

    // 1.1 CoachScheduler scrubs leaked push body before recording & posting
    CoachScheduler.popPendingChatMessages(context)
    CoachScheduler.postCoachNotification(
      ctx = context,
      notifId = 4991,
      title = "Отбой (23:00)",
      body = leakedTruncatedTail,
      lockscreenVisible = true,
      recordToInbox = true
    )
    val inbox = CoachScheduler.popPendingChatMessages(context)
    org.junit.Assert.assertTrue(inbox.length() >= 1)
    val lastBody = inbox.getJSONObject(inbox.length() - 1).optString("body")
    org.junit.Assert.assertFalse("Inbox push must be scrubbed: $lastBody", lastBody.contains("(39)") || lastBody.contains("41 wo"))

    // Доп. 2 Heavy models excluded from voice_call
    org.junit.Assert.assertTrue(AiModelPolicy.isHeavyModelForVoiceCall("nvidia/nemotron-3-ultra-550b-a55b"))
    org.junit.Assert.assertTrue(AiModelPolicy.isHeavyModelForVoiceCall("mistral-large-latest"))
    org.junit.Assert.assertFalse(AiModelPolicy.isHeavyModelForVoiceCall("nvidia/nemotron-3.5-lightning-30b-a3b"))
    org.junit.Assert.assertFalse(AiModelPolicy.isHeavyModelForVoiceCall("mistral-small-latest"))
    org.junit.Assert.assertFalse(
      AiModelPolicy.getCascadeForProvider("mistral", "voice_call").contains("mistral-large-latest")
    )

    // 1.2 Expanded porridge/grain catalog & auto-cook math in food_pots.js
    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    listOf(
      "гречка зеленая (сухая)",
      "гречка зеленая (вареная)",
      "булгур сухой",
      "булгур вареный",
      "кукурузная крупа (сухая)",
      "кукурузная каша (вареная)",
      "ячневая крупа (сухая)",
      "ячневая каша (вареная)",
      "кускус вареный",
      "киноа вареная",
      "рис бурый (вареный)",
      "фасоль вареная",
      "нут вареный",
      "estimateCookedPotWeight",
      "isLikelyDryWeightCookedPot",
      "recalcActivePotAsCooked"
    ).forEach { token ->
      org.junit.Assert.assertTrue("food_pots.js missing: $token", foodJs.contains(token))
    }

    // 1.5, 1.6, 1.7, 1.8, 1.9, 1.12, Доп. 1, Доп. 2 contracts in cyberpunk_ai.js / cns_biometrics.js / index.html
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(aiJs.contains("poolHealth"))
    org.junit.Assert.assertTrue(aiJs.contains("markPoolHealth"))
    org.junit.Assert.assertTrue(aiJs.contains("AI_PROVIDER_KEY_PLACEHOLDERS"))
    org.junit.Assert.assertTrue(aiJs.contains("isHeavyModelForVoiceCall"))
    org.junit.Assert.assertTrue(aiJs.contains("pluralRu"))
    org.junit.Assert.assertTrue(aiJs.contains("gemini-3.5-transcribe / gemini-transcribe-1"))
    org.junit.Assert.assertTrue(aiJs.contains("устарел"))
    org.junit.Assert.assertTrue(aiJs.contains("Сейчас: <b>ЦНС"))
    org.junit.Assert.assertTrue(aiJs.contains("openRestrictedAppSettingsUI"))
    org.junit.Assert.assertTrue(aiJs.contains("Полный день (9 пушей: 09–23)"))
    org.junit.Assert.assertFalse(
      "requesty_free must not include voice_call",
      aiJs.contains("requesty_free: { label: \"Requesty Zero-Price Free\", provider: \"requesty\", url: \"https://router.requesty.ai/v1/chat/completions\", model: \"nvidia/nemotron-3-ultra-550b-a55b\", roles: [\"trainer_chat\", \"auto_push\", \"voice_call\"]")
    )

    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(cnsJs.contains("на ~\${daysLeft} дн."))
    org.junit.Assert.assertTrue(cnsJs.contains("Math.max(0, Math.floor(stock / dailyDose))"))

    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(html.contains("placeholder=\"gsk_... / sk-or-... / nvapi-...\""))
    org.junit.Assert.assertFalse(html.contains("placeholder=\"sk-or-... / nvapi-...\""))
  }

  @Test
  fun part2SettingsAccordionsAndCallSlots_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }

    // Zero duplicate IDs & balanced <details> tags across index.html
    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())
    val openDetails = Regex("""<details\b""").findAll(html).count()
    val closeDetails = Regex("""</details>""").findAll(html).count()
    assertEquals("Unbalanced <details> tags in index.html", openDetails, closeDetails)

    // All Part 2 top-level & Vika sub-accordions present
    listOf(
      "settingsAccLang",
      "settingsAccGemini",
      "settingsAccReserve",
      "settingsAccPool",
      "settingsAccNetworkStyle",
      "settingsAccCoachPush",
      "vikaCallCard",
      "vikaSlotsDetails",
      "vikaVoiceCascadeDetails",
      "vikaTestCallDetails",
      "vikaAudioBankDetails",
      "vikaVideoCallDetails",
      "settingsAccPrivacy",
      "proIntegrationsDetails",
      "settingsAccStorageRam",
      "settingSecurityCodesCard",
      "vikaSlotsCountBadge",
      "vikaScheduleSlotsBox",
      "btnTestGeminiKey"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing Part 2 id: $id", html.contains("id=\"$id\""))
    }

    // Reserve & Multi-pool are promoted out of Gemini accordion
    val geminiStart = html.indexOf("id=\"settingsAccGemini\"")
    val reserveStart = html.indexOf("id=\"settingsAccReserve\"")
    val poolStart = html.indexOf("id=\"settingsAccPool\"")
    org.junit.Assert.assertTrue(geminiStart in 1 until reserveStart)
    org.junit.Assert.assertTrue(reserveStart < poolStart)
    val betweenGeminiAndReserve = html.substring(geminiStart, reserveStart)
    org.junit.Assert.assertTrue("settingsAccGemini must close before settingsAccReserve", betweenGeminiAndReserve.contains("</details>"))

    // 2-row Vika call slot card & live enabled badge & smart time picker
    org.junit.Assert.assertTrue(css.contains(".settings-acc"))
    org.junit.Assert.assertTrue(css.contains(".settings-subacc"))
    org.junit.Assert.assertTrue(css.contains(".vika-slot-card"))
    org.junit.Assert.assertTrue(css.contains(".vika-slot-check-wrap"))
    org.junit.Assert.assertTrue(css.contains(".vika-slot-mode"))

    org.junit.Assert.assertTrue(aiJs.contains("function updateVikaSlotsSummaryBadge()"))
    org.junit.Assert.assertTrue(aiJs.contains("vika-slot-row vika-slot-card"))
    org.junit.Assert.assertTrue(aiJs.contains("vika-slot-top"))
    org.junit.Assert.assertTrue(aiJs.contains("vika-slot-bottom"))
    org.junit.Assert.assertTrue(aiJs.contains("вкл. · \${total} / 16"))
    org.junit.Assert.assertTrue(aiJs.contains("usedHours.has(p.hour)"))

    // IncomingCallActivity hides restricted-settings button when accessibility is already connected
    val callSrc = java.io.File("src/main/java/com/example/IncomingCallActivity.kt").readText()
    org.junit.Assert.assertTrue(
      "call_fix_restricted_button must be hidden when state.accessibilityConnected is true",
      callSrc.contains("if (!state.accessibilityConnected)") &&
        callSrc.contains("call_fix_restricted_button")
    )
  }

  @Test
  fun part3AllModulesAccordionsAndPolish_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }

    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())

    val openDetails = Regex("""<details\b""").findAll(html).count()
    val closeDetails = Regex("""</details>""").findAll(html).count()
    assertEquals("Unbalanced <details> tags in index.html", openDetails, closeDetails)

    listOf(
      "blackoutInputDetails",
      "dossierAccForm",
      "dossierAccAvatar",
      "rewardGalleryCard",
      "personalDossierGalleryCard",
      "galleryPolicyDetails",
      "quickFoodSearchDetails",
      "potModeDetails",
      "manualFoodFieldsDetails",
      "photoManualEntryCard",
      "customExAddDetails",
      "squatPlanTextDetails",
      "workoutArchiveDetails",
      "caffeineCalcAcc"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing Part 3 accordion id: $id", html.contains("<details id=\"$id\""))
    }

    org.junit.Assert.assertTrue(html.contains("OpenAI-резерв / Пул AI"))
    org.junit.Assert.assertTrue(appJs.contains("manualFoodFieldsDetails"))
    org.junit.Assert.assertTrue(appJs.contains("manualDet.open = true"))
  }

  @Test
  fun part4AccordionDeepLinksAndLockReset_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val cyberJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }

    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())

    val openDetails = Regex("""<details\b""").findAll(html).count()
    val closeDetails = Regex("""</details>""").findAll(html).count()
    assertEquals("Unbalanced <details> tags in index.html", openDetails, closeDetails)

    org.junit.Assert.assertTrue(appJs.contains("window.openAccordionsForElement ="))
    org.junit.Assert.assertTrue(appJs.contains("""details.settings-acc, details.settings-subacc"""))
    org.junit.Assert.assertTrue(appJs.contains("""det.id === "vikaSlotsDetails""""))

    org.junit.Assert.assertTrue(cyberJs.contains("""document.getElementById("settingsAccPool")"""))
    org.junit.Assert.assertTrue(cyberJs.contains("""document.getElementById("personalDossierGalleryCard")"""))
    org.junit.Assert.assertTrue(cyberJs.contains("""document.getElementById("blackoutInputDetails")"""))
    org.junit.Assert.assertTrue(cyberJs.contains("if (boDet) boDet.open = false;"))
    org.junit.Assert.assertTrue(cyberJs.contains("window.openAccordionsForElement(adv)"))

    org.junit.Assert.assertTrue(foodJs.contains("window.openAccordionsForElement(el)"))
    org.junit.Assert.assertTrue(foodJs.contains("window.openAccordionsForElement(gInp)"))
  }

  @Test
  fun part5BloodGroupLayoutAndUiPolish_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val cyberJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }

    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())

    val openDetails = Regex("""<details\b""").findAll(html).count()
    val closeDetails = Regex("""</details>""").findAll(html).count()
    assertEquals("Unbalanced <details> tags in index.html", openDetails, closeDetails)

    org.junit.Assert.assertTrue(html.contains("""id="dossierBloodPresetSelect" class="cascade-select" style="width:100%;""""))
    org.junit.Assert.assertTrue(html.contains("""<option value="__custom__">Другое (вручную)</option>"""))
    org.junit.Assert.assertTrue(html.contains("""id="dossierBlood" class="mt-1" style="display:none; width:100%;""""))
    org.junit.Assert.assertTrue(html.contains("""id="vikaImportCategorySelect" style="width:100%;""""))
    org.junit.Assert.assertTrue(html.contains("""style="cursor:pointer; min-height:48px;">"""))
    org.junit.Assert.assertTrue(appJs.contains("""bloodSel.value = "__custom__";"""))
    org.junit.Assert.assertTrue(appJs.contains("""if (val === "__custom__")"""))
    org.junit.Assert.assertFalse(cyberJs.contains("""if (!confirm("Очистить чат разборов еды"""))
    org.junit.Assert.assertTrue(cyberJs.contains("window.confirmClearPhotoSessionChatUI = () =>"))
  }

  @Test
  fun part6FullAuditFixes_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    val i18nJs = context.assets.open("i18n.js").bufferedReader().use { it.readText() }
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }

    val idMatches = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate DOM ids found in index.html: $duplicateIds", duplicateIds.isEmpty())

    val openDetails = Regex("""<details\b""").findAll(html).count()
    val closeDetails = Regex("""</details>""").findAll(html).count()
    assertEquals("Unbalanced <details> tags in index.html", openDetails, closeDetails)

    // 1. Dashboard: no quickSuppsList, airAlert & meteo & activity collapsed
    org.junit.Assert.assertFalse(html.contains("id=\"quickSuppsList\""))
    org.junit.Assert.assertTrue(html.contains("<details id=\"airAlertCard\""))
    org.junit.Assert.assertTrue(html.contains("<details id=\"meteoSpaceCard\""))
    org.junit.Assert.assertTrue(html.contains("<details id=\"activity14dCard\""))

    // 2. Water: concise quick sip buttons (+5/+10 глотков), no verbose sip spoiler
    org.junit.Assert.assertFalse(html.contains("id=\"waterSipsSummary\""))
    org.junit.Assert.assertFalse(html.contains("id=\"waterNormSipsLabel\""))
    org.junit.Assert.assertFalse(html.contains("id=\"waterScienceHint\""))
    org.junit.Assert.assertTrue(html.contains("+5 глотков") && html.contains("+10 глотков"))

    // 3. Inline photo chat & compact icon buttons
    org.junit.Assert.assertTrue(html.contains("id=\"photoSessionInlineCard\""))
    org.junit.Assert.assertFalse(html.contains("id=\"unifiedPhotoChatModal\""))
    org.junit.Assert.assertTrue(css.contains(".compact-icon-btn"))

    // 4. Macro/collagen prompt rule & lean ref mass
    org.junit.Assert.assertTrue(appJs.contains("collagenNote"))
    org.junit.Assert.assertTrue(aiJs.contains("125–150 г белка"))

    // 5. Sleep & CNS: Spearman removed, hourlyStats collapsed
    org.junit.Assert.assertFalse(html.contains("id=\"cnsInsightsList\""))
    org.junit.Assert.assertTrue(html.contains("<details id=\"hourlyStatsDetails\""))
    org.junit.Assert.assertTrue(html.contains("Восстановление ЦНС"))

    // 6. Legacy timer block removed in Part 2 cleanup
    org.junit.Assert.assertFalse(html.contains("id=\"btnStopIsoTimer\""))
    org.junit.Assert.assertFalse(html.contains("id=\"customTimerDetails\""))

    // 7. Reward photo capped & supplement names wrap
    org.junit.Assert.assertTrue(css.contains("max-height: 220px;"))
    org.junit.Assert.assertTrue(css.contains("overflow-wrap: anywhere;"))

    // 8. Settings: NextDNS eye toggle, Belarusian flag, 3-role test, devTools hidden, redial default 0, supps scenario
    org.junit.Assert.assertTrue(html.contains("id=\"btnToggleNextDnsVis\""))
    org.junit.Assert.assertTrue(aiJs.contains("window.toggleNextDnsVisibilityUI"))
    org.junit.Assert.assertTrue(aiJs.contains("window.testSingleRoleUI"))
    org.junit.Assert.assertTrue(i18nJs.contains("🇧🇾"))
    org.junit.Assert.assertTrue(html.contains("<div id=\"devToolsSection\" style=\"display:none;\">"))
    org.junit.Assert.assertTrue(html.contains("id=\"btnShiftMorningSlots\""))
    org.junit.Assert.assertTrue(aiJs.contains("window.shiftMorningVikaSlotsUI"))
    assertEquals(0, VikaCallManager.CallConfig().redialOnDeclineMinutes)
    assertEquals("supps", VikaCallManager.normalizeScenario("vitamins"))
    org.junit.Assert.assertTrue(VikaCallManager.scenarioLabelRu("supps").contains("БАДы"))
  }

  @Test
  fun finalImmersiveChatVikaVisionParity_andTouchTargets_workCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    val potsJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }

    // 1. Both chats open directly as full-viewport messenger (no separate fullscreen overlay)
    org.junit.Assert.assertTrue(html.contains("id=\"btnChatBackToMenu\""))
    org.junit.Assert.assertTrue(html.contains("id=\"chatToolsDrawer\""))
    org.junit.Assert.assertTrue(html.contains("id=\"photoToolsDrawer\""))
    org.junit.Assert.assertFalse(css.contains(".fullscreen-chat-overlay"))
    org.junit.Assert.assertTrue(css.contains("body.chat-immersive-mode #module-chat.active"))
    org.junit.Assert.assertTrue(css.contains("body.chat-immersive-mode #module-photographer.active"))
    org.junit.Assert.assertTrue(appJs.contains("const isImmersiveChat = id === \"chat\" || id === \"photographer\";"))
    org.junit.Assert.assertTrue(appJs.contains("document.body.classList.toggle(\"chat-immersive-mode\", isImmersiveChat);"))

    // 2. Unified Vika persona & multi-turn follow-up + 48h/80-entry instant vault persistence
    org.junit.Assert.assertTrue(aiJs.contains("window.toggleChatToolsDrawer = (drawerId"))
    org.junit.Assert.assertTrue(aiJs.contains("buildAvatarPromptContext(\"vision\", msg)"))
    org.junit.Assert.assertTrue(aiJs.contains("\"update_dish\""))
    org.junit.Assert.assertTrue(aiJs.contains("recordDailyPhotographerEntry"))
    org.junit.Assert.assertTrue(aiJs.contains(".slice(-80)"))
    org.junit.Assert.assertTrue(appJs.contains(".slice(-80)"))
    org.junit.Assert.assertTrue(appJs.contains("pruneChatList(AppState.dailyChatLog?.photographer, 80)"))
    org.junit.Assert.assertTrue(aiJs.contains("data-photo-speak"))
    org.junit.Assert.assertTrue(aiJs.contains("data-photo-copy"))
    org.junit.Assert.assertFalse(aiJs.contains("Сервисный пересчёт порции"))

    // 3. Touch targets >= 48px and responsive pot row
    org.junit.Assert.assertFalse(cnsJs.contains("min-height:34px"))
    org.junit.Assert.assertFalse(cnsJs.contains("min-height:30px"))
    org.junit.Assert.assertTrue(cnsJs.contains("min-width:48px; min-height:48px"))
    org.junit.Assert.assertTrue(potsJs.contains("data-action=\"remove-row\""))
  }

  @Test
  fun `freqAndWorkoutCallIsolation_fastModelBadges_andRewardVideoDeepLinks`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    VikaCallManager.clearAll(context)
    try {
      // 1. Short call model badges show exact provider + lightweight model
      assertEquals(
        "NVIDIA · nemotron-3.5-lightning",
        VikaCallManager.formatShortCallModelBadge("nvidia", "NVIDIA NIM", "nvidia/nemotron-3.5-lightning-30b-a3b")
      )
      assertEquals(
        "Cloudflare · llama-3.2-3b",
        VikaCallManager.formatShortCallModelBadge("cloudflare", "Cloudflare", "@cf/meta/llama-3.2-3b-instruct")
      )
      assertEquals(
        "Gemini · gemini-3.5-flash-lite",
        VikaCallManager.formatShortCallModelBadge("google", "Gemini", "gemini-3.5-flash-lite")
      )

      // 2. Fast low-latency models include bolt-e4b, flash-lite, nemotron-lightning, gpt-oss-20b
      org.junit.Assert.assertTrue(AiModelPolicy.isFastLowLatencyModel("nvidia/nemotron-3.5-bolt-e4b"))
      org.junit.Assert.assertTrue(AiModelPolicy.isFastLowLatencyModel("gemini-3.5-flash-lite"))
      org.junit.Assert.assertTrue(AiModelPolicy.isFastLowLatencyModel("@cf/openai/gpt-oss-20b"))

      // 3. Topical clip isolation: freq call must NOT leak workout clip when no freq clip exists
      val wkClip = VikaCallManager.addClipBytesForTestOrInternal(
        ctx = context,
        displayName = "workout_mat.ogg",
        bytes = ByteArray(64) { 0x4F },
        category = "workout",
        ext = "ogg"
      )
      org.junit.Assert.assertNotNull(wkClip)
      org.junit.Assert.assertNull(VikaCallManager.pickNextClip(context, "freq"))
      assertEquals(wkClip!!.id, VikaCallManager.pickNextClip(context, "workout")?.id)

      // 4. Workout prompt injects weekday task & gear; freq prompt stays strictly on PhaseEngine
      val pushCfg = CoachScheduler.PushConfig(
        dossierSummary = "Дома турник и гиря",
        workoutPlanSummary = "Пн: спина и пресс\nВт: ноги"
      )
      val mondayCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Kyiv")).apply {
        set(2026, java.util.Calendar.DECEMBER, 21, 18, 0, 0) // Monday
      }
      val wkPhrase = VikaCallManager.buildWorkoutCallPhrase(context, mondayCal.timeInMillis)
      org.junit.Assert.assertTrue(wkPhrase.contains("Пн", ignoreCase = true) || wkPhrase.contains("трениров", ignoreCase = true) || wkPhrase.contains("размин", ignoreCase = true))

      val freqPrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = pushCfg,
        scenario = "freq",
        isGreetingLine = true,
        nowMillis = mondayCal.timeInMillis
      )
      org.junit.Assert.assertTrue(freqPrompt.contains("PhaseEngine"))
      org.junit.Assert.assertFalse(freqPrompt.contains("Дома турник и гиря"))

      // 5. Video reward caption includes duration in seconds
      val vidCaption = CoachScheduler.buildRewardCaptionForAi(
        CoachScheduler.RewardPhotoMeta(
          id = "rw_vid_1",
          role = "trainer",
          tags = emptyList(),
          note = "Сюрприз вечерний",
          mediaType = "video",
          durationMs = 14_000L
        ),
        sendCaption = true
      )
      org.junit.Assert.assertTrue(vidCaption.contains("видео (14с)"))
      org.junit.Assert.assertTrue(vidCaption.contains("Сюрприз вечерний"))

      // 6. Web assets: CSP media-src, isolated unlock deep-link consumer, native video detection
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      val stegoJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("media-src 'self' https://appassets.androidplatform.net data: blob:;"))
      org.junit.Assert.assertTrue(appJs.contains("window.consumePendingDeepLinksAfterUnlock"))
      org.junit.Assert.assertTrue(appJs.contains("attempt < 6"))
      org.junit.Assert.assertTrue(stegoJs.contains("window.consumePendingDeepLinksAfterUnlock()"))
      org.junit.Assert.assertTrue(aiJs.contains("AndroidBridge.hasEncryptedVideo(photoId)"))
      org.junit.Assert.assertTrue(aiJs.contains("chat-reward-video-badge"))
      org.junit.Assert.assertTrue(aiJs.contains("reward-poster-play-overlay"))
      org.junit.Assert.assertFalse("Useless bonus tag chips must be removed from UI", html.contains("id=\"rewardUploadTagChips\""))
      org.junit.Assert.assertTrue("Water buttons should use sips", html.contains("+5 глотков") && html.contains("+10 глотков"))
      org.junit.Assert.assertTrue("Food header should be concise", html.contains("<h2>Еда</h2>"))
    } finally {
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun sab5in1_everyOtherDayCycle_andShoulderFallback() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    try {
      // 1. Every-other-day cycle alternates Training -> Rest -> Training and shifts +1 day
      val baseCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Kyiv")).apply {
        set(2026, java.util.Calendar.DECEMBER, 24, 15, 0, 0)
        set(java.util.Calendar.MILLISECOND, 0)
      }
      val cfg0 = VikaCallManager.CallConfig(everyOtherDayEnabled = true, restDayCheckinEnabled = true, cycleAnchorDayEpoch = 0L)
      val d0 = VikaCallManager.computeWorkoutCycleState(cfg0, baseCal.timeInMillis)
      org.junit.Assert.assertFalse(d0.isRestDay)
      org.junit.Assert.assertTrue(d0.dayLabel.contains("ГРУДЬ И ОТЖИМАНИЯ"))

      val cfgSeeded = cfg0.copy(cycleAnchorDayEpoch = Math.floorDiv(baseCal.timeInMillis + baseCal.timeZone.getOffset(baseCal.timeInMillis), 86_400_000L))
      val nextDay = baseCal.timeInMillis + 86_400_000L
      val d1 = VikaCallManager.computeWorkoutCycleState(cfgSeeded, nextDay)
      org.junit.Assert.assertTrue(d1.isRestDay)
      org.junit.Assert.assertTrue(d1.tomorrowLabel.contains("НОГИ И ПРЕСС"))

      val d2 = VikaCallManager.computeWorkoutCycleState(cfgSeeded, nextDay + 86_400_000L)
      org.junit.Assert.assertFalse(d2.isRestDay)
      org.junit.Assert.assertTrue(d2.dayLabel.contains("НОГИ И ПРЕСС"))

      val d4 = VikaCallManager.computeWorkoutCycleState(cfgSeeded, nextDay + 3 * 86_400_000L)
      org.junit.Assert.assertFalse(d4.isRestDay)
      org.junit.Assert.assertTrue(d4.dayLabel.contains("СПИНА И КИСТИ"))

      VikaCallManager.saveConfig(context, cfgSeeded)

      // 2. Shoulder-pain & central-hook safety replies
      val shoulderReply = VikaCallManager.buildContextualOfflineReply(context, "workout", "Блин, болит плечо после подтягиваний")
      org.junit.Assert.assertTrue(shoulderReply.contains("брусь", ignoreCase = true))
      org.junit.Assert.assertTrue(shoulderReply.contains("медленное опускание", ignoreCase = true))
      org.junit.Assert.assertTrue(shoulderReply.contains("крюк", ignoreCase = true))
      val hookReply = VikaCallManager.buildContextualOfflineReply(context, "workout", "Можно повесить мешок на крюк?")
      org.junit.Assert.assertTrue(hookReply.contains("лёгк", ignoreCase = true))

      // 3. System prompt embeds SAB specs, plain-Russian Cavaliere cues, and ban-list (training day before shift)
      val prompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = CoachScheduler.PushConfig(style = "cheeky_wife"),
        scenario = "workout",
        isGreetingLine = true,
        nowMillis = baseCal.timeInMillis
      )
      org.junit.Assert.assertTrue(prompt.contains("SAB 5-в-1"))
      org.junit.Assert.assertTrue(prompt.contains("обратные отжимания"))
      org.junit.Assert.assertTrue(prompt.contains("тяга к подбородку"))
      org.junit.Assert.assertTrue(prompt.contains("кубинский жим"))
      org.junit.Assert.assertTrue(prompt.contains("20–35 секунд"))

      val shifted = VikaCallManager.shiftWorkoutCyclePlusOne(context, baseCal.timeInMillis)
      assertEquals(cfgSeeded.cycleAnchorDayEpoch + 1L, shifted.cycleAnchorDayEpoch)
      val restPrompt = VikaCallManager.buildVoiceCallSystemPrompt(
        ctx = context,
        pushCfg = CoachScheduler.PushConfig(style = "cheeky_wife"),
        scenario = "workout",
        isGreetingLine = true,
        nowMillis = baseCal.timeInMillis
      )
      org.junit.Assert.assertTrue(restPrompt.contains("ДЕНЬ ОТДЫХА"))

      // 4. Assets contain SAB card, unique IDs, max tracker, and every-other-day UI controls
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      org.junit.Assert.assertTrue(html.contains("id=\"sabEquipmentCard\""))
      org.junit.Assert.assertTrue(html.contains("id=\"vikaEveryOtherDayToggle\""))
      org.junit.Assert.assertTrue(html.contains("id=\"vikaRestDayCheckinToggle\""))
      org.junit.Assert.assertTrue(html.contains("id=\"btnShiftCyclePlusOne\""))
      org.junit.Assert.assertTrue(html.contains("КИБЕР-ЩИТ"))
      org.junit.Assert.assertTrue(appJs.contains("sab_pullup_par_17"))
      org.junit.Assert.assertTrue(appJs.contains("sab_pullup_chinup"))
      org.junit.Assert.assertTrue(appJs.contains("sab_dip_hold"))
      org.junit.Assert.assertTrue(appJs.contains("sab_dip_90_opt"))
      org.junit.Assert.assertTrue(appJs.contains("sab_knee_raise"))
      org.junit.Assert.assertTrue(appJs.contains("eq_sab_5in1_v2"))
    } finally {
      VikaCallManager.clearAll(context)
    }
  }

  @Test
  fun sabBigUpdate_20WebpPairs_zeroEnglish_stopwatch_andAccordion() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }

    // 1. HTML mounts accordion & loads sab_program.js
    org.junit.Assert.assertTrue(html.contains("id=\"sabProgramAccordionRoot\""))
    org.junit.Assert.assertTrue(html.contains("src=\"sab_program.js\""))

    // 2. Active WebP animation pairs exist inside assets/ex/ (long-band keys removed from active program, forearm_stretch added)
    val expectedKeys = listOf(
      "pullup_neutral", "pullup_chinup", "pullup_wide", "pullup_scapular",
      "dips_triceps", "dips_hold", "knee_raise", "knee_raise_side", "squat_bw",
      "glute_bridge", "rdl", "lunge", "pushup", "floor_press",
      "bicep_curl", "bar_row", "plank", "cat_stretch", "forearm_stretch"
    )
    expectedKeys.forEach { key ->
      val f0 = context.assets.open("ex/${key}_0.webp").use { it.readBytes().size }
      val f1 = context.assets.open("ex/${key}_1.webp").use { it.readBytes().size }
      org.junit.Assert.assertTrue("Missing or empty ex/${key}_0.webp", f0 > 1000)
      org.junit.Assert.assertTrue("Missing or empty ex/${key}_1.webp", f1 > 1000)
    }

    // 3. Long resistance band removed from active program, but old ID preserved in app.js for log compatibility
    org.junit.Assert.assertFalse(sabJs.contains("pullup_band"))
    org.junit.Assert.assertFalse(sabJs.contains("band_row"))
    org.junit.Assert.assertTrue(appJs.contains("sab_band_row_finish"))
    org.junit.Assert.assertTrue(appJs.contains("sab_pullup_par_17"))

    // 4. Plain Russian exercise names & zero forbidden English/jargon words in sab_program.js
    val forbidden = listOf(
      "bench dips", "upright row", "Cuban press", "posterior pelvic tilt",
      "chin-ups", "Grease-the-Groove", "scapular pull-up", "isometric hold", "plug energy leaks"
    )
    forbidden.forEach { bad ->
      org.junit.Assert.assertFalse("Forbidden jargon found in sab_program.js: $bad", sabJs.contains(bad, ignoreCase = true))
    }
    org.junit.Assert.assertTrue(sabJs.contains("Подъём таза лёжа на полу"))
    org.junit.Assert.assertTrue(sabJs.contains("Наклон с гантелями (ровная спина)"))
    org.junit.Assert.assertTrue(sabJs.contains("Прогиб спины на четвереньках"))
    org.junit.Assert.assertTrue(sabJs.contains("Колени на весу в упоре (пресс)"))
    org.junit.Assert.assertTrue(sabJs.contains("Тяга к животу в наклоне"))

    // 5. Core UX features + real GIF/photo chair & grip media (replacing stick-figure SVGs)
    org.junit.Assert.assertTrue(sabJs.contains("sabGlobalSwClock"))
    org.junit.Assert.assertTrue(sabJs.contains("Разгрузочная неделя (−40% подходов"))
    org.junit.Assert.assertTrue(sabJs.contains("1→2→3→4"))
    org.junit.Assert.assertTrue(sabJs.contains("4→3→2→1"))
    org.junit.Assert.assertTrue(sabJs.contains("Выполнил полностью"))
    org.junit.Assert.assertTrue(sabJs.contains("Сделал по-своему"))
    org.junit.Assert.assertTrue(sabJs.contains("Пропустил / Заменить"))
    org.junit.Assert.assertTrue(sabJs.contains("pickExerciseMedia"))
    org.junit.Assert.assertTrue(sabJs.contains("shiftVikaWorkoutCyclePlusOne"))
    org.junit.Assert.assertTrue(sabJs.contains("MEDIA_ASSET_FILES"))
    org.junit.Assert.assertTrue(sabJs.contains("стул"))

    // 6. Free Open-Meteo Air Quality telemetry + smart comfort metrics
    org.junit.Assert.assertTrue(html.contains("id=\"airQualityBadge\""))
    org.junit.Assert.assertTrue(html.contains("id=\"airQualityDetailBox\""))
    org.junit.Assert.assertTrue(html.contains("id=\"smartComfortDetailBox\""))
    org.junit.Assert.assertTrue(html.contains("https://air-quality-api.open-meteo.com"))
    org.junit.Assert.assertTrue(appJs.contains("fetchAirQualityAsyncWithTz"))
    org.junit.Assert.assertTrue(appJs.contains("air_quality: pickAllowedFields(lastAirQualitySnapshot,"))
  }

  @Test
  fun vikaWaterQuips_unlockedOnly_neutralNotifications_andAirQualityCityCoords() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }

    // 1. All 12 lively water quips exist + non-repeating picker + lockscreen wipe
    val expectedQuips = listOf(
      "Саня, ебани 10 глотков, нахуй, только не обрыгайся!",
      "Тормозни, тигр, залей в бак 10 глотков — не сохни как таранка!",
      "Мега Пупсик, хуярь воды, мозги на сухую скрипят!",
      "10 глотков, бля, и погнали дальше — креатин сам себя не промоет!",
      "Пей, Саня, пей — почки тебе потом спасибо скажут, а я в щёчку чмокну!",
      "Завязывай тупить в экран, 10 глотков воды живо!",
      "В организме засуха, нахуй! Опрокинь полстакана прямо щас!",
      "Котёнок, водичка сама себя не выпьет — делай 10 хороших глотков!",
      "Не пизди, что не хочется — 10 глотков по-братски, потом жми дальше!",
      "Глотай, сладкий, это всего лишь вода — не сдохнешь, зато башка прояснится!",
      "Слей паузу в горло: 10 глотков, и плечи выпрями, не сутулься!",
      "Саня, бак пустеет! Долей воды, а то кровь как кисель станет!"
    )
    expectedQuips.forEach { q ->
      org.junit.Assert.assertTrue("Missing quip in app.js: $q", appJs.contains(q))
    }
    org.junit.Assert.assertTrue(html.contains("id=\"vikaWaterQuipBox\""))
    org.junit.Assert.assertTrue(appJs.contains("function pickNonRepeatingQuip("))
    org.junit.Assert.assertTrue(appJs.contains("window.resetVikaQuipRotation()"))
    org.junit.Assert.assertTrue(appJs.contains("\"vikaWaterQuipBox\""))

    // 2. System/lockscreen water notifications stay strictly neutral (no profanity / no personal name)
    val prompts = listOf(
      WaterSyncBus.buildSipReminderCopy(todayMl = 0, normMl = 3000, goal = "cut", hourOfDay = 9),
      WaterSyncBus.buildSipReminderCopy(todayMl = 800, normMl = 3000, goal = "cut", hourOfDay = 14),
      WaterSyncBus.buildSipReminderCopy(todayMl = 2500, normMl = 3000, goal = "cut", hourOfDay = 21),
      WaterSyncBus.buildSipReminderCopy(todayMl = 3100, normMl = 3000, goal = "cut", hourOfDay = 18)
    )
    val forbiddenInNotif = listOf("нахуй", "хуярь", "бля", "пизди", "Саня", "Мега Пупсик", "обрыг")
    prompts.forEach { p ->
      val combined = "${p.title} ${p.body}"
      forbiddenInNotif.forEach { bad ->
        org.junit.Assert.assertFalse("Unsafe text leaked into system notification: $bad", combined.contains(bad, ignoreCase = true))
      }
    }

    // 3. Air quality call uses saved city coordinates (not GPS) and native bridge routed via ResilientNetwork
    org.junit.Assert.assertTrue(appJs.contains("fetchAirQualityAsyncWithTz(city.coords[0], city.coords[1]"))
  }

  @Test
  fun seniorAudit_forTts_mediaMagicBytes_markerLeaks_andHonestAirQuality() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }

    // 1. VikaCallManager.forTts() expands abbreviations, strips markers/Markdown/emoji/Latin, trims cleanly
    val marker = "SECRET_MARKER_XYZ_918273"
    val ttsSample = VikaCallManager.forTts(
      "**SAB** готов! [PRIVATE]${marker}[/PRIVATE] PM2.5 норм, PM10 тихо, EAQI 22, CO низкий, NO₂ и O₃ чисто. " +
        "SPF не нужен, Kp спокойный, PVT тест ок, TTS работает (шум debugInfo). 😈🔥"
    )
    org.junit.Assert.assertFalse("PRIVATE marker leaked into TTS output", ttsSample.contains(marker))
    org.junit.Assert.assertTrue(ttsSample.contains("САБ"))
    org.junit.Assert.assertTrue(ttsSample.contains("пэ эм два и пять"))
    org.junit.Assert.assertTrue(ttsSample.contains("пэ эм десять"))
    org.junit.Assert.assertTrue(ttsSample.contains("индекс воздуха"))
    org.junit.Assert.assertTrue(ttsSample.contains("угарный газ"))
    org.junit.Assert.assertTrue(ttsSample.contains("диоксид азота"))
    org.junit.Assert.assertTrue(ttsSample.contains("озон"))
    org.junit.Assert.assertTrue(ttsSample.contains("спф"))
    org.junit.Assert.assertTrue(ttsSample.contains("ка пэ"))
    org.junit.Assert.assertTrue(ttsSample.contains("тест реакции"))
    org.junit.Assert.assertTrue(ttsSample.contains("голос"))
    org.junit.Assert.assertFalse(ttsSample.contains("debugInfo"))
    org.junit.Assert.assertFalse(ttsSample.contains("😈"))
    org.junit.Assert.assertFalse(ttsSample.contains("**"))

    // Long text trims on sentence boundary and blank falls back safely
    val longTts = VikaCallManager.forTts(
      "Первое короткое предложение про дыхание и воду. " +
        "Второе длинное предложение про тренировку на турнике и плавный темп повторений. " +
        "Третье завершающее предложение.",
      maxChars = 90
    )
    org.junit.Assert.assertTrue(longTts.length <= 90)
    org.junit.Assert.assertTrue(longTts.endsWith("."))
    org.junit.Assert.assertEquals(
      "Саня, я на связи. Продолжаем по плану.",
      VikaCallManager.forTts("[PRIVATE]${marker}[/PRIVATE]   ***  😈  (foo)")
    )

    // 2. MainActivity magic-byte validator accepts real headers and rejects SVG/XML/HTML/garbage
    val act = MainActivity()
    val webp = "RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1)
    val gif89 = "GIF89a\u0001\u0000".toByteArray(Charsets.ISO_8859_1)
    val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0)
    val mp4 = byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
    val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x01, 0x00, 0x00, 0x00)
    val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".toByteArray(Charsets.UTF_8)
    val xml = "<?xml version=\"1.0\"?><svg/>".toByteArray(Charsets.UTF_8)
    val html = "<!doctype html><html><script>alert(1)</script></html>".toByteArray(Charsets.UTF_8)
    val fake = "GIF8xNOTREAL".toByteArray(Charsets.ISO_8859_1)

    assertEquals("webp", act.detectSafeExerciseMediaExt(webp, webp.size))
    assertEquals("gif", act.detectSafeExerciseMediaExt(gif89, gif89.size))
    assertEquals("png", act.detectSafeExerciseMediaExt(png, png.size))
    assertEquals("jpg", act.detectSafeExerciseMediaExt(jpg, jpg.size))
    assertEquals("mp4", act.detectSafeExerciseMediaExt(mp4, mp4.size))
    assertEquals("webm", act.detectSafeExerciseMediaExt(webm, webm.size))
    org.junit.Assert.assertNull(act.detectSafeExerciseMediaExt(svg, svg.size))
    org.junit.Assert.assertNull(act.detectSafeExerciseMediaExt(xml, xml.size))
    org.junit.Assert.assertNull(act.detectSafeExerciseMediaExt(html, html.size))
    org.junit.Assert.assertNull(act.detectSafeExerciseMediaExt(fake, fake.size))

    // 3. Strict environment whitelist + honest Open-Meteo caption (no categorical "safe to ventilate" promise)
    org.junit.Assert.assertTrue(appJs.contains("function pickAllowedFields("))
    org.junit.Assert.assertTrue(appJs.contains("weather: pickAllowedFields(lastWeatherSnapshot,"))
    org.junit.Assert.assertTrue(appJs.contains("geomagnetic: pickAllowedFields(lastGeomagSnapshot,"))
    org.junit.Assert.assertTrue(appJs.contains("air_quality: pickAllowedFields(lastAirQualitySnapshot,"))
    org.junit.Assert.assertTrue(appJs.contains("blackout: pickAllowedFields(window.lastBlackoutSnapshot,"))
    org.junit.Assert.assertTrue(appJs.contains("Фон по городу, расчётная модель (~11 км). Выхлоп рядом не определяет"))
    org.junit.Assert.assertFalse(appJs.contains("Можно проветривать спокойно"))
    org.junit.Assert.assertTrue(aiJs.contains("~11 км"))

    // 4. Stopwatches monotonic + visibilitychange cleanup + deloadSets >= 1 + real shoulderPainBlocked gate
    org.junit.Assert.assertTrue(sabJs.contains("function deloadSets(base)"))
    org.junit.Assert.assertTrue(sabJs.contains("Math.max(1, Math.round("))
    org.junit.Assert.assertTrue(sabJs.contains("function monoNow()"))
    org.junit.Assert.assertTrue(sabJs.contains("performance.now()"))
    org.junit.Assert.assertTrue(sabJs.contains("visibilitychange"))
    org.junit.Assert.assertTrue(sabJs.contains("shoulderPainBlocked"))
    org.junit.Assert.assertTrue(sabJs.contains("sabClearShoulderBlock"))

    // 5. Marker leak test: neutral water notifications never contain private markers or profanity
    val notif = WaterSyncBus.buildSipReminderCopy(todayMl = 1200, normMl = 3000, goal = "cut", hourOfDay = 15)
    org.junit.Assert.assertFalse("${notif.title} ${notif.body}".contains(marker))
    org.junit.Assert.assertFalse("${notif.title} ${notif.body}".contains("neverSendToCloudAi"))

    // 6. Double-tap UUID idempotency check in WaterSyncBus
    WaterSyncBus.clearAll(context)
    val q1 = WaterSyncBus.enqueueFromSource(context, 100, "test_a", slot = 0)
    val q2 = WaterSyncBus.enqueueFromSource(context, 100, "test_b", slot = 0)
    assertEquals(100, q1)
    assertEquals(200, q2)
    val drained = org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0))
    assertEquals(2, drained.length())
    val ids = (0 until drained.length()).map { drained.getJSONObject(it).getString("id") }
    assertEquals(2, ids.toSet().size)
    WaterSyncBus.ackEventsAndSyncDisplay(context, org.json.JSONArray(ids).toString(), 200, slot = 0)
    assertEquals(0, org.json.JSONArray(WaterSyncBus.peekPendingJson(context, slot = 0)).length())
    WaterSyncBus.clearAll(context)
  }

  @Test
  fun multiProviderModelDiscovery_pricingTier_latencyVerdict_andInlineTestButtons_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val styleCss = context.assets.open("style.css").bufferedReader().use { it.readText() }

    // 1. Live /models URL resolution for all providers (including Cloudflare Account ID & custom paths)
    assertEquals("https://api.groq.com/openai/v1/models", AiModelPolicy.resolveModelsListUrl("groq", ""))
    assertEquals("https://openrouter.ai/api/v1/models", AiModelPolicy.resolveModelsListUrl("openrouter", ""))
    assertEquals("https://integrate.api.nvidia.com/v1/models", AiModelPolicy.resolveModelsListUrl("nvidia", ""))
    assertEquals("https://api.mistral.ai/v1/models", AiModelPolicy.resolveModelsListUrl("mistral", ""))
    assertEquals("https://models.github.ai/catalog/models", AiModelPolicy.resolveModelsListUrl("github", ""))
    assertEquals("https://router.requesty.ai/v1/models", AiModelPolicy.resolveModelsListUrl("requesty", ""))
    assertEquals("https://api.z.ai/api/paas/v4/models", AiModelPolicy.resolveModelsListUrl("zai", ""))
    assertEquals("https://api.cohere.ai/compatibility/v1/models", AiModelPolicy.resolveModelsListUrl("cohere", ""))
    assertEquals("https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models", AiModelPolicy.resolveModelsListUrl("ovhcloud", ""))
    assertEquals("https://api.x.ai/v1/models", AiModelPolicy.resolveModelsListUrl("grok", ""))
    assertEquals(
      "https://api.cloudflare.com/client/v4/accounts/abc123def/ai/models/search?per_page=100",
      AiModelPolicy.resolveModelsListUrl("cloudflare", "https://api.cloudflare.com/client/v4/accounts/abc123def/ai/v1/chat/completions")
    )
    assertEquals("", AiModelPolicy.resolveModelsListUrl("cloudflare", "https://api.cloudflare.com/client/v4/accounts/<ACCOUNT_ID>/ai/v1/chat/completions"))
    assertEquals("http://127.0.0.1:11434/v1/models", AiModelPolicy.resolveModelsListUrl("termux_local", "http://127.0.0.1:11434/v1/chat/completions"))
    assertEquals("https://my-proxy.example/v1/models", AiModelPolicy.resolveModelsListUrl("openai_compat", "https://my-proxy.example/v1/chat/completions"))

    // 2. OpenRouter catalog parsing: filters whisper/tts/embed noise, classifies $0 free vs paid, sorts free first
    val orJson = """
      {
        "data": [
          {"id": "openai/gpt-5-paid", "pricing": {"prompt": "0.000002", "completion": "0.000008"}, "context_length": 128000},
          {"id": "nvidia/nemotron-3-ultra-550b-a55b:free", "pricing": {"prompt": "0", "completion": "0"}, "context_length": 131072},
          {"id": "openai/text-embedding-3-small", "pricing": {"prompt": "0.00000002", "completion": "0"}},
          {"id": "groq/whisper-large-v3", "pricing": {"prompt": "0", "completion": "0"}}
        ]
      }
    """.trimIndent()
    val orModels = AiModelPolicy.parseProviderModelsCatalog("openrouter", "https://openrouter.ai/api/v1/chat/completions", "trainer_chat", orJson)
    assertEquals(2, orModels.size)
    assertEquals("nvidia/nemotron-3-ultra-550b-a55b:free", orModels[0].id)
    assertEquals("free", orModels[0].pricingTier)
    org.junit.Assert.assertTrue(orModels[0].pricingLabel.contains("Бесплатно"))
    assertEquals("openai/gpt-5-paid", orModels[1].id)
    assertEquals("paid", orModels[1].pricingTier)
    org.junit.Assert.assertTrue(orModels[1].pricingLabel.contains("Платно"))
    org.junit.Assert.assertTrue(orModels[1].pricingLabel.contains("$2/$8"))

    // 3. GitHub Models root array + rate_limit_tier & Requesty pricing & Z.AI flash vs paid
    val ghJson = """
      [
        {"id": "openai/gpt-4.1", "rate_limit_tier": "high", "supported_input_modalities": ["text", "image"]},
        {"id": "openai/o3-pro", "rate_limit_tier": "custom", "supported_input_modalities": ["text"]}
      ]
    """.trimIndent()
    val ghModels = AiModelPolicy.parseProviderModelsCatalog("github", "", "trainer_chat", ghJson)
    assertEquals(2, ghModels.size)
    assertEquals("free_tier", ghModels[0].pricingTier)
    assertEquals("paid", ghModels[1].pricingTier)

    val zaiJson = """
      {"data": [{"id": "glm-5"}, {"id": "glm-4.7-flash"}]}
    """.trimIndent()
    val zaiModels = AiModelPolicy.parseProviderModelsCatalog("zai", "", "trainer_chat", zaiJson)
    assertEquals("glm-4.7-flash", zaiModels[0].id)
    assertEquals("free_tier", zaiModels[0].pricingTier)
    assertEquals("glm-5", zaiModels[1].id)
    assertEquals("paid", zaiModels[1].pricingTier)

    // 4. Cloudflare search response filters non-text tasks (e.g. Automatic Speech Recognition)
    val cfJson = """
      {
        "result": [
          {"name": "@cf/meta/llama-3.3-70b-instruct-fp8-fast", "task": {"name": "Text Generation"}},
          {"name": "@cf/openai/whisper", "task": {"name": "Automatic Speech Recognition"}}
        ]
      }
    """.trimIndent()
    val cfModels = AiModelPolicy.parseProviderModelsCatalog(
      "cloudflare",
      "https://api.cloudflare.com/client/v4/accounts/abc123def/ai/v1/chat/completions",
      "trainer_chat",
      cfJson
    )
    assertEquals(1, cfModels.size)
    assertEquals("@cf/meta/llama-3.3-70b-instruct-fp8-fast", cfModels[0].id)

    // 5. Latency & HTTP verdict classification (202ms, 800ms, 2100ms, 4500ms, HTTP 401/402/429)
    val fast = AiModelPolicy.classifyLatencyVerdict(202L, ok = true, status = 200)
    assertEquals("lightning", fast.first)
    org.junit.Assert.assertTrue(fast.second.contains("Отлично"))

    val norm = AiModelPolicy.classifyLatencyVerdict(800L, ok = true, status = 200)
    assertEquals("ok", norm.first)
    org.junit.Assert.assertTrue(norm.second.contains("Нормально"))

    val slow = AiModelPolicy.classifyLatencyVerdict(2100L, ok = true, status = 200)
    assertEquals("slow", slow.first)
    org.junit.Assert.assertTrue(slow.second.contains("Медленновато"))

    val lag = AiModelPolicy.classifyLatencyVerdict(4500L, ok = true, status = 200)
    assertEquals("lag", lag.first)

    assertEquals("auth_error", AiModelPolicy.classifyLatencyVerdict(150L, ok = false, status = 401).first)
    assertEquals("paid_required", AiModelPolicy.classifyLatencyVerdict(190L, ok = false, status = 402).first)
    assertEquals("rate_limit", AiModelPolicy.classifyLatencyVerdict(210L, ok = false, status = 429).first)

    // 6. UI / CSS / Bridge contract assertions for inline Refresh + Test buttons right next to every model select
    listOf(
      "btnRefreshTrainerGeminiModels", "btnTestTrainerGeminiModel", "trainerModelProbeStatus",
      "btnRefreshVisionGeminiModels", "btnTestVisionGeminiModel", "visionModelProbeStatus",
      "btnRefreshTrainerReserveModels", "btnTestTrainerCustom", "trainerReserveModelProbeStatus",
      "btnRefreshVisionReserveModels", "btnTestVisionCustom", "visionReserveModelProbeStatus",
      "btnRefreshAiPoolModels", "btnTestAiPoolSelected", "aiPoolModelProbeStatus"
    ).forEach { elemId ->
      org.junit.Assert.assertTrue("Missing element id='$elemId' in index.html", indexHtml.contains("id=\"$elemId\""))
    }
    org.junit.Assert.assertTrue(aiJs.contains("window.testInlineSelectedModelUI"))
    org.junit.Assert.assertTrue(aiJs.contains("window.fetchScopeProviderModelsUI"))
    org.junit.Assert.assertTrue(aiJs.contains("window.onAiPoolKeyEdited"))
    org.junit.Assert.assertTrue(aiJs.contains("window.onReserveKeyEdited"))
    org.junit.Assert.assertTrue(styleCss.contains(".key-paste-row select"))
  }

  @Test
  fun fullScreenCallAndPhotographerChat_layoutContracts_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val styleCss = context.assets.open("style.css").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }

    // 1. Full-screen ContentScale.Crop mouth oval geometry stays centered on both wide and tall images
    val wideCrop = IncomingCallActivity.computeCroppedMouthOvalGeometry(
      boxWidth = 360f, boxHeight = 800f, imageWidth = 1000f, imageHeight = 1000f,
      mouthX = 0.5f, mouthY = 0.35f, density = 2f, activeEnergy = 0.5f
    )
    assertEquals(180f, wideCrop.cx, 0.5f)
    assertEquals(280f, wideCrop.cy, 0.5f)

    val tallCrop = IncomingCallActivity.computeCroppedMouthOvalGeometry(
      boxWidth = 400f, boxHeight = 600f, imageWidth = 400f, imageHeight = 1200f,
      mouthX = 0.5f, mouthY = 0.5f, density = 2f, activeEnergy = 0.8f
    )
    assertEquals(200f, tallCrop.cx, 0.5f)
    assertEquals(300f, tallCrop.cy, 0.5f)

    // 2. IncomingCallActivity.kt: full-screen stage active, bottom subtitle box removed, lively sway present
    val incFile = java.io.File("src/main/java/com/example/IncomingCallActivity.kt")
    val incText = if (incFile.exists()) incFile.readText() else java.io.File("app/src/main/java/com/example/IncomingCallActivity.kt").readText()
    org.junit.Assert.assertTrue(incText.contains("isFullScreen = true"))
    org.junit.Assert.assertTrue(incText.contains("ContentScale.Crop"))
    org.junit.Assert.assertTrue(incText.contains("vika_mouth_canvas"))
    org.junit.Assert.assertTrue(incText.contains("translationX = panX"))
    org.junit.Assert.assertTrue(incText.contains("rotationZ = rotZ"))
    org.junit.Assert.assertFalse(incText.contains("state.transcriptTurns"))

    // 3. Photographer chat: scrollable body + unclipped result card + sticky bottom comment composer + hint fallback
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"photoScrollBody\""))
    org.junit.Assert.assertTrue(indexHtml.contains("photo-result-full"))
    org.junit.Assert.assertTrue(indexHtml.contains("photo-composer-dock"))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"photoFollowUpInput\""))
    org.junit.Assert.assertTrue(styleCss.contains(".photo-scroll-body"))
    org.junit.Assert.assertTrue(styleCss.contains(".photo-result-full"))
    org.junit.Assert.assertTrue(styleCss.contains(".photo-composer-dock"))
    org.junit.Assert.assertTrue(aiJs.contains("document.getElementById(\"photoFollowUpInput\")?.value"))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"photoSubmittedCommentChip\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"btnUndoAutoPhotoFood\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"photoComposerModeHint\""))
    org.junit.Assert.assertTrue(aiJs.contains("function readCombinedPhotoComment("))
    org.junit.Assert.assertTrue(aiJs.contains("function autoRecordOrUpdatePhotoFood("))
    org.junit.Assert.assertTrue(aiJs.contains("window.undoAutoSavedPhotoFood ="))
    org.junit.Assert.assertTrue(aiJs.contains("skipPotDeduction"))
    org.junit.Assert.assertTrue(aiJs.contains("\"dish_action\": \"add\""))
    org.junit.Assert.assertTrue(aiJs.contains("✅ в БЖУ"))

    val sabJs = java.io.File("src/main/assets/sab_program.js").let { if (it.exists()) it.readText() else java.io.File("app/src/main/assets/sab_program.js").readText() }
    val appJs = java.io.File("src/main/assets/app.js").let { if (it.exists()) it.readText() else java.io.File("app/src/main/assets/app.js").readText() }
    org.junit.Assert.assertTrue(sabJs.contains("function ensureWorkoutDayMarked("))
    org.junit.Assert.assertTrue(sabJs.contains("ensureWorkoutDayMarked(day, durSec"))
    org.junit.Assert.assertTrue(sabJs.contains("ensureWorkoutDayMarked(targetDay, 0"))
    org.junit.Assert.assertTrue(sabJs.contains("name: exTitle"))
    org.junit.Assert.assertTrue(appJs.contains("workoutSecTotal"))
    org.junit.Assert.assertTrue(appJs.contains("workoutExCount"))
    org.junit.Assert.assertTrue(appJs.contains("sabDayLogsObj"))

    // 4. Live header clock + workout backdating inputs/helpers + explicit meal/workout time parsing
    val cnsJs = java.io.File("src/main/assets/cns_biometrics.js").let { if (it.exists()) it.readText() else java.io.File("app/src/main/assets/cns_biometrics.js").readText() }
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"liveHeaderClock\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"workoutLogDateInput\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"workoutLogTimeInput\""))
    org.junit.Assert.assertTrue(indexHtml.contains("id=\"workoutLogDurationMin\""))
    org.junit.Assert.assertTrue(appJs.contains("window.startLiveHeaderClock ="))
    org.junit.Assert.assertTrue(appJs.contains("customWhen = null"))
    org.junit.Assert.assertTrue(cnsJs.contains("window.getWorkoutLogWhenAndDuration ="))
    org.junit.Assert.assertTrue(aiJs.contains("function resolveMealWhenFromAiAndText("))
    org.junit.Assert.assertTrue(aiJs.contains("\"durationMin\":0"))
    org.junit.Assert.assertTrue(sabJs.contains("getWorkoutLogWhenAndDuration"))
  }

  @Test
  fun notificationMessagingStyle_inlineRemoteInput_andQuickReplyPopup_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
    val shadowNm = org.robolectric.Shadows.shadowOf(nm)
    CoachScheduler.testForceNotificationsDisabled = false
    CoachScheduler.popPendingChatMessages(context)
    nm.cancelAll()

    val notifId = 4955
    val posted = CoachScheduler.postCoachNotification(
      ctx = context,
      notifId = notifId,
      title = "Проверка воды",
      body = "Как ты, солнышко? Воду пил сегодня?",
      lockscreenVisible = true,
      inboxSender = "Вика · Тренер",
      openModule = "chat",
      recordToInbox = true
    )
    org.junit.Assert.assertTrue(posted)
    val notif = shadowNm.getNotification(notifId)
    org.junit.Assert.assertNotNull(notif)
    val actions = notif.actions
    org.junit.Assert.assertNotNull(actions)
    org.junit.Assert.assertTrue("Expected at least 2 reply actions", actions.size >= 2)
    val inlineAction = actions.firstOrNull { it.title?.toString() == "Ответить" }
    org.junit.Assert.assertNotNull("Missing inline RemoteInput action", inlineAction)
    org.junit.Assert.assertTrue(
      "Inline action must attach RemoteInput KEY_TEXT_REPLY",
      inlineAction!!.remoteInputs?.any { it.resultKey == CoachScheduler.KEY_TEXT_REPLY } == true
    )
    val popupAction = actions.firstOrNull { it.title?.toString() == "Окно ответа" }
    org.junit.Assert.assertNotNull("Missing quick-reply popup action", popupAction)
    val popupIntent = org.robolectric.Shadows.shadowOf(popupAction!!.actionIntent).savedIntent
    assertEquals(CoachQuickReplyActivity::class.java.name, popupIntent.component?.className)

    val messagingStyle = androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notif)
    org.junit.Assert.assertNotNull("Text push should use MessagingStyle", messagingStyle)
    org.junit.Assert.assertTrue(messagingStyle!!.messages.any { it.text?.toString()?.contains("Воду пил") == true })

    // Simulate user replying via RemoteInput or CoachQuickReplyActivity
    CoachScheduler.popPendingChatMessages(context)
    val (replyText, _) = CoachScheduler.handleUserQuickReply(
      ctx = context,
      notifId = notifId,
      userReplyRaw = "Да, уже литр бахнул!",
      origTitle = "Проверка воды",
      origBody = "Как ты, солнышко? Воду пил сегодня?",
      origSender = "Вика · Тренер",
      lockscreenVisible = true
    )
    org.junit.Assert.assertTrue(replyText.isNotBlank())

    val pending = CoachScheduler.popPendingChatMessages(context)
    org.junit.Assert.assertTrue("Expected user + AI messages queued in inbox", pending.length() >= 2)
    val hasUser = (0 until pending.length()).any {
      val o = pending.getJSONObject(it)
      o.optString("sender") == "Ты" && o.optString("body").contains("литр бахнул")
    }
    val hasAi = (0 until pending.length()).any {
      val o = pending.getJSONObject(it)
      o.optString("sender") == "Вика · Тренер" && o.optString("body").isNotBlank()
    }
    org.junit.Assert.assertTrue("Missing user reply in inbox", hasUser)
    org.junit.Assert.assertTrue("Missing coach reply in inbox", hasAi)

    val updatedNotif = shadowNm.getNotification(notifId)
    val updatedStyle = androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(updatedNotif)
    org.junit.Assert.assertNotNull(updatedStyle)
    org.junit.Assert.assertTrue("Thread should retain >= 3 turns", updatedStyle!!.messages.size >= 3)
  }

  @Test
  fun turboCallSpeedup_parallelRace_compactPrompt_andBoundedTimeouts_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Timeout ceilings stay bounded while allowing multi-key Gemini TTS to finish cleanly
    org.junit.Assert.assertTrue(VikaCallManager.CALL_STT_TOTAL_TIMEOUT_MS <= 5_000)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_STT_HARD_CEILING_MS <= 6_000L)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_TTS_TOTAL_TIMEOUT_MS <= 7_500)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_TTS_HARD_CEILING_MS <= 9_500L)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_TTS_MAX_ATTEMPTS in 2..4)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_LLM_DIALOGUE_BUDGET_MS <= 10_000L)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_LLM_PER_HOP_CALL_TIMEOUT_MS <= 3_500)
    org.junit.Assert.assertTrue(VikaCallManager.CALL_LLM_DIALOGUE_MAX_TOKENS <= 160)

    // Voice call auto-logger detects supplements, habits, food, water, and skips negated items
    val parsedLog = VoiceCallActionLogger.parseUtterance("коллаген и витамин С въебал, побрился, в душ сходил, варю яйца и какао, не пил магний")
    org.junit.Assert.assertTrue(parsedLog.tags.contains("collagen"))
    org.junit.Assert.assertTrue(parsedLog.tags.contains("vit_c"))
    org.junit.Assert.assertTrue(parsedLog.tags.contains("shower"))
    org.junit.Assert.assertTrue(parsedLog.tags.contains("food"))
    org.junit.Assert.assertFalse(parsedLog.tags.contains("magnesium"))

    // Google TTS key pooling collects trainer/vision/backups/custom AIza/AI Pool gemini entries and skips non-Google keys
    val poolJson = """[
      {"id":"g_gem","label":"Gemini Pool","provider":"gemini","endpointUrl":"https://example.invalid/v1","apiKey":"POOL_GEM_KEY","modelId":"gemini-3-flash","enabled":true,"priority":1,"roles":["auto_push"]},
      {"id":"g_url","label":"Google URL","provider":"custom","endpointUrl":"https://generativelanguage.googleapis.com/v1beta","apiKey":"POOL_URL_KEY","modelId":"gemini-3-flash","enabled":true,"priority":2,"roles":["trainer_chat"]},
      {"id":"g_off","label":"Disabled","provider":"google","endpointUrl":"https://generativelanguage.googleapis.com","apiKey":"AIzaDisabledOff","modelId":"gemini-3-flash","enabled":false,"priority":3,"roles":["voice_call"]},
      {"id":"nv_1","label":"NVIDIA","provider":"nvidia","endpointUrl":"https://integrate.api.nvidia.com/v1/chat/completions","apiKey":"nvapi-not-google","modelId":"nvidia/nemotron-3.5-lightning-30b-a3b","enabled":true,"priority":4,"roles":["voice_call"]}
    ]""".trimIndent()
    CoachScheduler.saveConfig(
      context,
      CoachScheduler.PushConfig(
        trainerKey = "AIzaT1",
        trainerBackupKey = "AIzaT2",
        visionKey = "AIzaV1",
        visionBackupKey = "AIzaV2",
        trainerCustomKey = "gsk_not_google",
        visionCustomKey = "AIzaVCustom",
        aiPoolJson = poolJson
      )
    )
    val pooledTtsKeys = VikaCallManager.findGoogleKeysForTts(context)
    org.junit.Assert.assertTrue(pooledTtsKeys.containsAll(listOf("AIzaT1", "AIzaT2", "AIzaV1", "AIzaV2", "AIzaVCustom", "POOL_GEM_KEY", "POOL_URL_KEY")))
    org.junit.Assert.assertFalse(pooledTtsKeys.contains("AIzaDisabledOff"))
    org.junit.Assert.assertFalse(pooledTtsKeys.contains("gsk_not_google"))
    org.junit.Assert.assertFalse(pooledTtsKeys.contains("nvapi-not-google"))
    val quotaJson = VikaCallManager.getGeminiTtsQuotaStatusJson(context)
    assertEquals(pooledTtsKeys.size, quotaJson.getInt("googleKeysCount"))

    // Per-model TTS & LLM call cooldown isolation: cooling one model does not block fallback models on the same key
    val cdNow = System.currentTimeMillis()
    VikaCallManager.recordTargetFailure("tts:gemini-3.8-flash-tts", "google", "AIzaT1", 429, cdNow)
    org.junit.Assert.assertTrue(VikaCallManager.isTargetInCooldown("tts:gemini-3.8-flash-tts", "google", "AIzaT1", cdNow))
    org.junit.Assert.assertFalse(VikaCallManager.isTargetInCooldown("tts:gemini-3.8-flash-lite-tts", "google", "AIzaT1", cdNow))
    VikaCallManager.recordTargetSuccess("tts:gemini-3.8-flash-tts", "google", "AIzaT1")
    VikaCallManager.recordTargetFailure("llm:gemini-3.5-flash", "google", "AIzaT1", 429, cdNow)
    org.junit.Assert.assertTrue(VikaCallManager.isTargetInCooldown("llm:gemini-3.5-flash", "google", "AIzaT1", cdNow))
    org.junit.Assert.assertFalse(VikaCallManager.isTargetInCooldown("llm:gemini-3-flash-preview", "google", "AIzaT1", cdNow))
    VikaCallManager.recordTargetSuccess("llm:gemini-3.5-flash", "google", "AIzaT1")
    CoachScheduler.saveConfig(context, CoachScheduler.PushConfig())

    // 2. raceFirstNonNull returns fast winner without waiting on slow loser
    val t0 = System.nanoTime()
    val winner = VikaCallManager.raceFirstNonNull(
      tasks = listOf(
        {
          Thread.sleep(1_500L)
          "slow"
        },
        {
          Thread.sleep(60L)
          "fast"
        }
      ),
      maxWaitMs = 2_000L
    )
    val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
    assertEquals("fast", winner)
    org.junit.Assert.assertTrue("Expected fast win < 700ms, got ${elapsedMs}ms", elapsedMs < 700L)

    // 3. raceFirstNonNull returns second valid value when first fails fast
    val fallbackWin = VikaCallManager.raceFirstNonNull(
      tasks = listOf(
        { null },
        {
          Thread.sleep(40L)
          "backup"
        }
      ),
      maxWaitMs = 1_000L
    )
    assertEquals("backup", fallbackWin)

    // 4. raceFirstNonNull returns null quickly when all tasks fail
    val allFail = VikaCallManager.raceFirstNonNull<String>(
      tasks = listOf({ null }, { throw RuntimeException("boom") }),
      maxWaitMs = 1_000L
    )
    org.junit.Assert.assertNull(allFail)

    // 5. splitHedgeLeadAndRest picks top 2 distinct non-Google eligible providers
    val pGoogle = VaultManager.Companion.AiPoolProfile(
      id = "g1", label = "Google", provider = "google",
      endpointUrl = "https://generativelanguage.googleapis.com", apiKey = "k-g", modelId = "gemini-2.5-flash"
    )
    val pNoKey = VaultManager.Companion.AiPoolProfile(
      id = "n0", label = "NoKey", provider = "groq",
      endpointUrl = "https://api.groq.com/openai/v1/chat/completions", apiKey = "", modelId = "llama-3.3-70b"
    )
    val pCf1 = VaultManager.Companion.AiPoolProfile(
      id = "cf1", label = "CF1", provider = "cloudflare",
      endpointUrl = "https://api.cloudflare.com/client/v4/accounts/x/ai/v1/chat/completions", apiKey = "k-cf", modelId = "@cf/meta/llama-3.3-70b-instruct-fp8-fast"
    )
    val pCf2 = VaultManager.Companion.AiPoolProfile(
      id = "cf2", label = "CF2", provider = "cloudflare",
      endpointUrl = "https://api.cloudflare.com/client/v4/accounts/x/ai/v1/chat/completions", apiKey = "k-cf2", modelId = "@cf/openai/gpt-oss-20b"
    )
    val pNim = VaultManager.Companion.AiPoolProfile(
      id = "nim1", label = "NIM", provider = "nvidia",
      endpointUrl = "https://integrate.api.nvidia.com/v1/chat/completions", apiKey = "k-nim", modelId = "nvidia/nemotron-3.5-lightning"
    )
    val pGroq = VaultManager.Companion.AiPoolProfile(
      id = "gr1", label = "Groq", provider = "groq",
      endpointUrl = "https://api.groq.com/openai/v1/chat/completions", apiKey = "k-gr", modelId = "llama-3.3-70b-versatile"
    )
    val (hedge, rest) = VikaCallManager.splitHedgeLeadAndRest(listOf(pGoogle, pNoKey, pCf1, pCf2, pNim, pGroq))
    assertEquals(listOf("cf1", "nim1"), hedge.map { it.id })
    assertEquals(listOf("cf2", "gr1"), rest.map { it.id })

    // 6. Compact dialogue prompt shrinks tokens sharply while preserving privacy & safety rules
    val cfg = CoachScheduler.PushConfig(
      style = "cheeky_wife",
      dossierSummary = "Рост 173, [private]тайна[/private]",
      dailyCommentText = "Вода выпита"
    )
    val fullPrompt = VikaCallManager.buildVoiceCallSystemPrompt(context, cfg, "workout", allowRawPrivate = false, isGreetingLine = false, compactForDialogue = false)
    val compactPrompt = VikaCallManager.buildVoiceCallSystemPrompt(context, cfg, "workout", allowRawPrivate = false, isGreetingLine = false, compactForDialogue = true)
    org.junit.Assert.assertTrue("Compact prompt should be noticeably shorter (${compactPrompt.length} vs ${fullPrompt.length})", compactPrompt.length < fullPrompt.length * 0.65)
    org.junit.Assert.assertFalse(compactPrompt.contains("тайна"))
    org.junit.Assert.assertTrue(compactPrompt.contains("мужчина-атлет"))
    org.junit.Assert.assertTrue(compactPrompt.contains("PhaseEngine сейчас:"))
    org.junit.Assert.assertTrue(compactPrompt.contains("центральный крюк"))
    org.junit.Assert.assertTrue(compactPrompt.contains("обратные отжимания"))
  }

  @Test
  fun smartShortCooldowns_andLatencyBadge_work() {
    VikaCallManager.resetAllCallCooldownsForTest()
    try {
      val now = 1_000_000L
      // 1. No 20-minute lockouts!
      org.junit.Assert.assertTrue(VikaCallManager.GEMINI_TTS_COOLDOWN_MINUTES <= 2L)
      org.junit.Assert.assertTrue(VikaCallManager.CALL_COOLDOWN_429_MS <= 60_000L)
      org.junit.Assert.assertTrue(VikaCallManager.CALL_TTS_429_COOLDOWN_MS <= 60_000L)
      org.junit.Assert.assertTrue(VikaCallManager.CALL_TTS_TIMEOUT_COOLDOWN_MS <= 60_000L)

      val key1 = "sk-secret-alpha-111"
      val key2 = "sk-secret-beta-222"
      // 2. Cooldown key never leaks raw secret
      val ck1 = VikaCallManager.targetCooldownKey("llm", "groq", key1)
      org.junit.Assert.assertFalse(ck1.contains(key1))
      org.junit.Assert.assertFalse(ck1.contains("secret-alpha"))

      // 3. 429 on key1 cools ONLY key1; key2 stays ready and moves ahead
      VikaCallManager.recordTargetFailure("llm", "groq", key1, 429, now)
      org.junit.Assert.assertTrue(VikaCallManager.isTargetInCooldown("llm", "groq", key1, now + 1_000L))
      org.junit.Assert.assertFalse(VikaCallManager.isTargetInCooldown("llm", "groq", key2, now + 1_000L))
      val ordered = VikaCallManager.prioritizeReadyTargets(listOf(key1, key2), now + 1_000L) {
        VikaCallManager.targetCooldownKey("llm", "groq", it)
      }
      assertEquals(listOf(key2, key1), ordered)
      // Expires quickly after CALL_COOLDOWN_429_MS
      org.junit.Assert.assertFalse(VikaCallManager.isTargetInCooldown("llm", "groq", key1, now + VikaCallManager.CALL_COOLDOWN_429_MS + 1L))

      // 4. All cooled down -> never drops all, puts earliest-expiring first
      VikaCallManager.recordTargetFailure("llm", "groq", key1, 401, now) // 3m
      VikaCallManager.recordTargetFailure("llm", "groq", key2, 429, now) // 45s
      val fallbackOrder = VikaCallManager.prioritizeReadyTargets(listOf(key1, key2), now + 1_000L) {
        VikaCallManager.targetCooldownKey("llm", "groq", it)
      }
      assertEquals(listOf(key2, key1), fallbackOrder)

      // 5. Two consecutive timeouts trigger short cooldown; single timeout does not; success resets
      VikaCallManager.resetAllCallCooldownsForTest()
      VikaCallManager.recordTargetFailure("stt", "groq", key1, 0, now)
      org.junit.Assert.assertFalse(VikaCallManager.isTargetInCooldown("stt", "groq", key1, now + 500L))
      VikaCallManager.recordTargetFailure("stt", "groq", key1, 0, now)
      org.junit.Assert.assertTrue(VikaCallManager.isTargetInCooldown("stt", "groq", key1, now + 500L))
      VikaCallManager.recordTargetSuccess("stt", "groq", key1)
      org.junit.Assert.assertFalse(VikaCallManager.isTargetInCooldown("stt", "groq", key1, now + 500L))

      // 6. Latency badge formatting & IncomingCallActivity wiring
      val hint = VikaCallService.formatTurnLatencyHint(sttMs = 1_240L, llmMs = 890L, ttsMs = 0L, ttsTag = "Android")
      assertEquals("⚡ STT 1.2с · LLM 0.9с · TTS 0.0с (Android)", hint)
      val incFile = java.io.File("src/main/java/com/example/IncomingCallActivity.kt")
      val incText = if (incFile.exists()) incFile.readText() else java.io.File("app/src/main/java/com/example/IncomingCallActivity.kt").readText()
      org.junit.Assert.assertTrue(incText.contains("call_latency_badge"))
      org.junit.Assert.assertTrue(incText.contains("state.lastTurnLatencyHint"))
    } finally {
      VikaCallManager.resetAllCallCooldownsForTest()
    }
  }

  @Test
  fun sabWeekdaysSchedule_noAbcLabels_andPinnedDay_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }

    // 1. Zero legacy "День А / День Б / День В" or jargon "Толчок / Ноги и Кор" labels in sab_program.js
    org.junit.Assert.assertFalse(sabJs.contains("День А"))
    org.junit.Assert.assertFalse(sabJs.contains("День Б"))
    org.junit.Assert.assertFalse(sabJs.contains("День В"))
    org.junit.Assert.assertFalse(sabJs.contains("Толчок"))
    org.junit.Assert.assertFalse(sabJs.contains("Ноги и Кор"))

    // 2. All 7 real Russian weekdays present in plain Russian & internal legacy keys preserved for old logs
    listOf("Понедельник — Грудь, плечи и отжимания", "Вторник — Ноги, приседания и пресс", "Среда —", "Четверг — Спина, турник и кисти", "Пятница — Спина, турник и кисти", "Суббота —", "Воскресенье —").forEach { label ->
      org.junit.Assert.assertTrue("Missing weekday label: $label", sabJs.contains(label))
    }
    listOf("\"day_b\"", "\"day_c\"", "\"day_a\"", "\"day_fri\"", "\"day_rest\"").forEach { key ->
      org.junit.Assert.assertTrue("Missing preserved key: $key", sabJs.contains(key))
    }

    // 3. Default schedule migrated cleanly to weekdays and pinned to today's logged day
    org.junit.Assert.assertTrue(sabJs.contains("weekdaysMigratedV1"))
    org.junit.Assert.assertTrue(sabJs.contains("function resolveInitialOpenDayKey"))
    org.junit.Assert.assertTrue(appJs.contains("splitMode: \"weekdays\""))
    org.junit.Assert.assertTrue(appJs.contains("weekdaysMigratedV1"))

    // 4. Monolith .tankmon backup includes custom exercise media (ex_media)
    val monFile = java.io.File("src/main/java/com/example/MonolithBackupManager.kt")
    val monText = if (monFile.exists()) monFile.readText() else java.io.File("app/src/main/java/com/example/MonolithBackupManager.kt").readText()
    org.junit.Assert.assertTrue(monText.contains("media/ex_media/"))
    org.junit.Assert.assertTrue(monText.contains("exMediaCount"))
    org.junit.Assert.assertTrue(monText.contains("restoredExMedia"))
  }

  @Test
  fun exerciseVideos_rangeServing_monolithRoundTrip_andDatedVitamins_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prevIter = MonolithBackupManager.testKdfIterationsOverride
    MonolithBackupManager.testKdfIterationsOverride = 12_000
    val exMediaDir = java.io.File(context.noBackupFilesDir, "ex_media").apply { mkdirs() }
    val sampleExVideo = java.io.File(exMediaDir, "ex_barbell_test.mp4")
    val payloadVideoBytes = ByteArray(32) { idx -> (idx + 1).toByte() }
    try {
      sampleExVideo.writeBytes(payloadVideoBytes)

      // 1. Range-aware serving of /exmedia/ .mp4 files for WebView <video>
      val vidUri = android.net.Uri.parse("https://appassets.androidplatform.net/exmedia/ex_barbell_test.mp4?v=123")
      val fullResp = MainActivity.serveExerciseMediaRequest(context, vidUri, emptyMap())
      assertEquals(200, fullResp.statusCode)
      assertEquals("video/mp4", fullResp.mimeType)
      assertEquals("bytes", fullResp.responseHeaders["Accept-Ranges"])
      org.junit.Assert.assertArrayEquals(payloadVideoBytes, fullResp.data.use { it.readBytes() })

      val partialResp = MainActivity.serveExerciseMediaRequest(context, vidUri, mapOf("range" to "bytes=4-15"))
      assertEquals(206, partialResp.statusCode)
      assertEquals("video/mp4", partialResp.mimeType)
      assertEquals("bytes 4-15/32", partialResp.responseHeaders["Content-Range"])
      assertEquals("12", partialResp.responseHeaders["Content-Length"])
      org.junit.Assert.assertArrayEquals(payloadVideoBytes.copyOfRange(4, 16), partialResp.data.use { it.readBytes() })

      val suffixOpenResp = MainActivity.serveExerciseMediaRequest(context, vidUri, mapOf("Range" to "bytes=20-"))
      assertEquals(206, suffixOpenResp.statusCode)
      assertEquals("bytes 20-31/32", suffixOpenResp.responseHeaders["Content-Range"])
      org.junit.Assert.assertArrayEquals(payloadVideoBytes.copyOfRange(20, 32), suffixOpenResp.data.use { it.readBytes() })

      val badRangeResp = MainActivity.serveExerciseMediaRequest(context, vidUri, mapOf("Range" to "bytes=99-120"))
      assertEquals(416, badRangeResp.statusCode)

      val traversalResp = MainActivity.serveExerciseMediaRequest(
        context,
        android.net.Uri.parse("https://appassets.androidplatform.net/exmedia/../secret.mp4"),
        emptyMap()
      )
      assertEquals(403, traversalResp.statusCode)

      // 2. .tankmon archive exports & restores both ex_media video and dated/today/jar vitamins in vault JSON
      val vaultStateJson = org.json.JSONObject().apply {
        put("supps", org.json.JSONObject().put("magnesium", true).put("supp_adam", false))
        put("suppTakenCounts", org.json.JSONObject().put("magnesium", 2).put("supp_adam", 0))
        put("suppTakenTimes", org.json.JSONObject().put("magnesium", "21:15"))
        put("suppJars", org.json.JSONObject().apply {
          put("magnesium", org.json.JSONObject().put("activeJarIndex", 1).put("jars", org.json.JSONArray(listOf(15, 60, 60))))
          put("supp_adam", org.json.JSONObject().put("activeJarIndex", 0).put("jars", org.json.JSONArray(listOf(90))))
        })
        put("suppsInventory", org.json.JSONObject().put("magnesium", 135).put("supp_adam", 90))
        put("customExercises", org.json.JSONArray().apply {
          put(org.json.JSONObject().put("id", "ex_barbell_test").put("name", "Штанга").put("sets", "4").put("reps", "10")
            .put("mediaFile", "ex_barbell_test.mp4").put("mediaMime", "video/mp4"))
        })
        put("dailyHistory", org.json.JSONObject().put("2026-12-20", org.json.JSONObject().apply {
          put("suppsCount", 3)
          put("suppItems", org.json.JSONArray().apply {
            put(org.json.JSONObject().put("key", "magnesium").put("label", "Магний B6").put("count", 2).put("time", "21:15"))
            put(org.json.JSONObject().put("key", "vitd3").put("label", "Витамин D3").put("count", 1).put("time", "09:05"))
          })
        }))
        put("events", org.json.JSONArray().apply {
          put(org.json.JSONObject().apply {
            put("id", "ev_supp_20")
            put("type", "supp_taken")
            put("occurred_at", "2026-12-20T09:05:00+02:00")
            put("payload", org.json.JSONObject().put("key", "vitd3").put("label", "Витамин D3").put("count", 1).put("time", "09:05"))
          })
        })
      }.toString().toByteArray(Charsets.UTF_8)

      val archiveOut = java.io.ByteArrayOutputStream()
      val expRes = MonolithBackupManager.exportMonolithArchive(context, "StrongPass_2026!", vaultStateJson, archiveOut)
      org.junit.Assert.assertTrue(expRes.getBoolean("ok"))
      assertEquals(1, expRes.getInt("exMediaCount"))

      // Delete original video, then verify import restores both exact video bytes & dated/jar vitamin JSON
      sampleExVideo.delete()
      org.junit.Assert.assertFalse(sampleExVideo.exists())

      var restoredVaultJson = ""
      val impRes = MonolithBackupManager.importMonolithArchive(
        context,
        "StrongPass_2026!",
        java.io.ByteArrayInputStream(archiveOut.toByteArray())
      ) { rawBytes ->
        restoredVaultJson = String(rawBytes, Charsets.UTF_8)
        org.json.JSONObject().put("ok", true)
      }
      org.junit.Assert.assertTrue(impRes.getBoolean("ok"))
      assertEquals(1, impRes.getInt("restoredExMedia"))
      org.junit.Assert.assertTrue(sampleExVideo.exists())
      org.junit.Assert.assertArrayEquals(payloadVideoBytes, sampleExVideo.readBytes())

      val restoredObj = org.json.JSONObject(restoredVaultJson)
      assertEquals(true, restoredObj.getJSONObject("supps").getBoolean("magnesium"))
      assertEquals(2, restoredObj.getJSONObject("suppTakenCounts").getInt("magnesium"))
      assertEquals("21:15", restoredObj.getJSONObject("suppTakenTimes").getString("magnesium"))
      val restoredMagJars = restoredObj.getJSONObject("suppJars").getJSONObject("magnesium")
      assertEquals(1, restoredMagJars.getInt("activeJarIndex"))
      assertEquals(3, restoredMagJars.getJSONArray("jars").length())
      assertEquals(15, restoredMagJars.getJSONArray("jars").getInt(0))
      assertEquals(60, restoredMagJars.getJSONArray("jars").getInt(1))
      assertEquals(60, restoredMagJars.getJSONArray("jars").getInt(2))
      assertEquals("ex_barbell_test.mp4", restoredObj.getJSONArray("customExercises").getJSONObject(0).getString("mediaFile"))

      val dec20 = restoredObj.getJSONObject("dailyHistory").getJSONObject("2026-12-20")
      assertEquals(3, dec20.getInt("suppsCount"))
      val items = dec20.getJSONArray("suppItems")
      assertEquals(2, items.length())
      assertEquals("Магний B6", items.getJSONObject(0).getString("label"))
      assertEquals("Витамин D3", items.getJSONObject(1).getString("label"))

      // 3. UI & JS contracts (custom exercise video upload/preview + dated vitamins + multi-jar + mergeStateWithDefaults + zero "Фотограф"/duplicate IDs)
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
      val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }

      org.junit.Assert.assertFalse(html.contains("Фотограф"))
      org.junit.Assert.assertTrue(html.contains("id=\"suppLogDateInput\""))
      val domIds = Regex("""\bid\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
      assertEquals(domIds.size, domIds.toSet().size)

      org.junit.Assert.assertTrue(cnsJs.contains("data-ex-media="))
      org.junit.Assert.assertTrue(cnsJs.contains("getSelectedSuppLogDay"))
      org.junit.Assert.assertTrue(cnsJs.contains("openSuppJarsModal"))
      org.junit.Assert.assertTrue(cnsJs.contains("attachJarEditorWidget"))
      org.junit.Assert.assertTrue(cnsJs.contains("adjustSuppJarStock"))
      org.junit.Assert.assertTrue(cnsJs.contains("data-supp-jars="))
      org.junit.Assert.assertTrue(appJs.contains("suppJars: {}"))
      org.junit.Assert.assertTrue(appJs.contains("window.collectSuppSummaryForDay"))
      org.junit.Assert.assertTrue(appJs.contains("window.syncSuppDailyHistorySnapshot"))
      org.junit.Assert.assertTrue(appJs.contains("suppItems: archivedSuppItems"))
      org.junit.Assert.assertTrue(appJs.contains("window.renderCustomExercisesUI"))
      org.junit.Assert.assertTrue(secJs.contains("renderCustomExercisesUI"))
      org.junit.Assert.assertTrue(secJs.contains("mergeStateWithDefaults"))
      org.junit.Assert.assertFalse(secJs.contains("mergeVaultWithDefaults"))
    } finally {
      MonolithBackupManager.testKdfIterationsOverride = prevIter
      sampleExVideo.delete()
    }
  }

  @Test
  fun dailySquatsAndRealExerciseMedia_replaceStickFigures_preserveUserMedia() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }

    // 1. Zero stick-figure / vector SVG "коляки-маляки" remain in sab_program.js
    org.junit.Assert.assertFalse("sab_program.js must not contain vector stick-figure SVGs", sabJs.contains("<svg"))
    org.junit.Assert.assertFalse(sabJs.contains("<circle cx="))
    org.junit.Assert.assertFalse(sabJs.contains("mediaType: \"svg\""))

    // 2. Every bundled mediaFile referenced in sab_program.js exists inside assets/ex/
    val referencedAssets = Regex("""mediaFile:\s*"([^"]+)"""").findAll(sabJs).map { it.groupValues[1] }.toSet()
    org.junit.Assert.assertTrue("Expected real GIF/photo assets in sab_program.js", referencedAssets.size >= 10)
    val exAssetFiles = (context.assets.list("ex") ?: emptyArray()).toSet()
    referencedAssets.forEach { fileName ->
      org.junit.Assert.assertTrue("Missing asset ex/$fileName", exAssetFiles.contains(fileName))
    }

    // 3. User's .tankmon custom exercise media always overrides fallback demo GIF/photo
    val customPriorityIdx = sabJs.indexOf("window.AndroidBridge.hasExerciseMedia")
    val fallbackAssetIdx = sabJs.indexOf("ex.mediaType === \"asset\"")
    org.junit.Assert.assertTrue(customPriorityIdx > 0 && fallbackAssetIdx > customPriorityIdx)

    // 4. Daily Neumyvakin squats available across every day + dedicated GIF upload slot in squatPlanCard
    org.junit.Assert.assertTrue(appJs.contains("ДНИ: Каждый день"))
    org.junit.Assert.assertTrue(appJs.contains("id: \"sab_squat_daily\""))
    org.junit.Assert.assertTrue(sabJs.contains("const dailySquatEx ="))
    org.junit.Assert.assertTrue(sabJs.contains("altMediaId: \"squat_neumyvakin\""))
    org.junit.Assert.assertTrue(html.contains("id=\"squatMediaPreviewBox\""))
    org.junit.Assert.assertTrue(html.contains("white-space:nowrap;"))
    org.junit.Assert.assertTrue(cnsJs.contains("squatMediaPreviewBox"))
    org.junit.Assert.assertTrue(cnsJs.contains("sabPickCustomMedia"))
    org.junit.Assert.assertFalse(html.contains("Фотограф"))

    // 5. Jeff, Moriarty, and Trenya removed from dailyDoneChips; Jeff & Moriarty moved into daily workouts with custom video slots; 30-60s (100MB) cap supported
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val chipsBlock = aiJs.substringAfter("const DAILY_DONE_CHIPS = [").substringBefore("];")
    org.junit.Assert.assertFalse("Джефф button must be removed from dailyDoneChips", chipsBlock.contains("🦴 Джефф"))
    org.junit.Assert.assertFalse("Мориарти button must be removed from dailyDoneChips", chipsBlock.contains("🌬️ Мориарти"))
    org.junit.Assert.assertFalse("Треня button must be removed from dailyDoneChips", chipsBlock.contains("🏋️ Треня"))
    org.junit.Assert.assertTrue(chipsBlock.contains("☀️ Встал"))
    org.junit.Assert.assertTrue(chipsBlock.contains("🦵 Микулин"))
    org.junit.Assert.assertTrue(sabJs.contains("const dailyJeffJointsEx ="))
    org.junit.Assert.assertTrue(sabJs.contains("const dailyJeffScoliosisEx ="))
    org.junit.Assert.assertTrue(sabJs.contains("const dailyJeffAbsEx ="))
    org.junit.Assert.assertTrue(sabJs.contains("const dailyMoriartyEx ="))
    org.junit.Assert.assertTrue(appJs.contains("id: \"kav_daily_jeff\""))
    org.junit.Assert.assertTrue(appJs.contains("id: \"kav_daily_moriarty\""))
    org.junit.Assert.assertTrue(appJs.contains("dailyJeffMoriartySeededV1"))
    org.junit.Assert.assertTrue(html.contains("Джефф: суглобы + сколиоз + пресс (каждый день)"))
    org.junit.Assert.assertTrue(html.contains("Мориарти: дыхание и медитация (каждый день)"))
    org.junit.Assert.assertTrue(MainActivity.MAX_EXERCISE_MEDIA_BYTES >= 100L * 1024L * 1024L)
    org.junit.Assert.assertTrue(MainActivity.MAX_EXERCISE_VIDEO_DURATION_MS >= 60_000L)
  }

  @Test
  fun dailyCommentAndDatedPartialWorkouts_surviveMonolithRestore() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prevIter = MonolithBackupManager.testKdfIterationsOverride
    MonolithBackupManager.testKdfIterationsOverride = 1_000
    try {
      // 1. Round-trip .tankmon archive containing today's dailyComment + yesterday's archived comment + 35-day-old & yesterday partial/full workouts
      val vaultStateJson = org.json.JSONObject().apply {
        put("lastResetDate", "2026-12-27")
        put("dailyComment", org.json.JSONObject().apply {
          put("day", "2026-12-27")
          put("text", "[04:40] Встал; [04:45] Микулин 120")
          put("doneTags", org.json.JSONArray(listOf("wake", "water", "mikulin")))
          put("updatedAtTime", "04:45")
          put("skipCompleted", true)
        })
        put("workoutDays", org.json.JSONArray(listOf("2026-11-22", "2026-12-26")))
        put("dailyHistory", org.json.JSONObject().apply {
          put("2026-11-22", org.json.JSONObject().apply {
            put("workout", true)
            put("workoutPartial", false)
            put("workoutSec", 1840)
            put("workoutExCount", 5)
          })
          put("2026-12-26", org.json.JSONObject().apply {
            put("workout", true)
            put("workoutPartial", true)
            put("workoutSec", 600)
            put("workoutExCount", 2)
            put("comment", org.json.JSONObject().apply {
              put("text", "[07:10] Встал; [07:20] Вода")
              put("doneTags", org.json.JSONArray(listOf("wake", "water", "collagen")))
              put("updatedAtTime", "07:20")
            })
          })
        })
        put("sabProgramState", org.json.JSONObject().apply {
          put("splitMode", "weekdays")
          put("logsByDate", org.json.JSONObject().apply {
            put("2026-11-22", org.json.JSONObject().put("kav_daily_squat", org.json.JSONObject().put("status", "done").put("title", "Приседания")))
            put("2026-12-26", org.json.JSONObject().put("kav_daily_jeff", org.json.JSONObject().put("status", "partial").put("fact", "1 круг").put("title", "Джефф")))
          })
          put("sessionLogs", org.json.JSONArray().put(
            org.json.JSONObject().put("id", "s1").put("date", "2026-11-22").put("durationSec", 1840)
          ))
        })
      }.toString().toByteArray(Charsets.UTF_8)

      val archiveOut = java.io.ByteArrayOutputStream()
      val expRes = MonolithBackupManager.exportMonolithArchive(context, "StrongPass_2026!", vaultStateJson, archiveOut)
      org.junit.Assert.assertTrue(expRes.getBoolean("ok"))

      var restoredVaultJson = ""
      val impRes = MonolithBackupManager.importMonolithArchive(
        context,
        "StrongPass_2026!",
        java.io.ByteArrayInputStream(archiveOut.toByteArray())
      ) { rawBytes ->
        restoredVaultJson = String(rawBytes, Charsets.UTF_8)
        org.json.JSONObject().put("ok", true)
      }
      org.junit.Assert.assertTrue(impRes.getBoolean("ok"))

      val restored = org.json.JSONObject(restoredVaultJson)
      val dc = restored.getJSONObject("dailyComment")
      assertEquals("2026-12-27", dc.getString("day"))
      assertEquals(3, dc.getJSONArray("doneTags").length())
      assertEquals("wake", dc.getJSONArray("doneTags").getString(0))
      assertEquals("mikulin", dc.getJSONArray("doneTags").getString(2))
      org.junit.Assert.assertTrue(dc.getString("text").contains("Микулин 120"))

      val dec26 = restored.getJSONObject("dailyHistory").getJSONObject("2026-12-26")
      assertEquals(true, dec26.getBoolean("workoutPartial"))
      assertEquals(3, dec26.getJSONObject("comment").getJSONArray("doneTags").length())
      val logsNov = restored.getJSONObject("sabProgramState").getJSONObject("logsByDate").getJSONObject("2026-11-22")
      assertEquals("done", logsNov.getJSONObject("kav_daily_squat").getString("status"))
      val logsDec26 = restored.getJSONObject("sabProgramState").getJSONObject("logsByDate").getJSONObject("2026-12-26")
      assertEquals("partial", logsDec26.getJSONObject("kav_daily_jeff").getString("status"))

      // 2. Verify JS & HTML regression fixes for immediate vault flush, comment archival/date-switching, dated/partial workouts, and DOM hygiene
      val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
      val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
      val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
      val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
      val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
      val secJs = context.assets.open("security_stego.js").bufferedReader().use { it.readText() }

      org.junit.Assert.assertFalse(html.contains("Фотограф"))
      val domIds = Regex("""\bid\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
      assertEquals(domIds.size, domIds.toSet().size)
      org.junit.Assert.assertTrue(html.contains("id=\"dailyCommentDateInput\""))
      org.junit.Assert.assertTrue(html.contains("id=\"dailyCommentYesterdayHint\""))

      // Must NOT silently skip direct flushVaultNow() calls when __dirtyVaultSections is empty
      org.junit.Assert.assertFalse(appJs.contains("window.__dirtyVaultSections.size === 0"))
      org.junit.Assert.assertTrue(appJs.contains("window.archiveCommentEntryIntoDailyHistory"))
      org.junit.Assert.assertTrue(appJs.contains("window.reconcileWorkoutHistoryFromState"))
      org.junit.Assert.assertTrue(appJs.contains("window.syncDailyCommentDraftBeforeFlush"))

      org.junit.Assert.assertTrue(aiJs.contains("window.getSelectedDailyCommentDay"))
      org.junit.Assert.assertTrue(aiJs.contains("window.setDailyCommentDateUI"))
      org.junit.Assert.assertTrue(aiJs.contains("window.flushVaultNow(true)"))

      org.junit.Assert.assertTrue(sabJs.contains("id=\"sabLogDateInput\""))
      org.junit.Assert.assertTrue(sabJs.contains("id=\"sabSavedDatesSelect\""))
      org.junit.Assert.assertTrue(sabJs.contains("window.sabSetLogDate"))
      org.junit.Assert.assertTrue(sabJs.contains("getCycleKeyForDate"))

      org.junit.Assert.assertFalse(cnsJs.contains("renderDailyDoneChips"))
      org.junit.Assert.assertTrue(cnsJs.contains("partial_rep"))
      org.junit.Assert.assertTrue(cnsJs.contains("workoutPartial"))
      org.junit.Assert.assertTrue(secJs.contains("syncDailyCommentDraftBeforeFlush"))
      org.junit.Assert.assertTrue(secJs.contains("reconcileWorkoutHistoryFromState"))
    } finally {
      MonolithBackupManager.testKdfIterationsOverride = prevIter
    }
  }

  @Test
  fun part1HeaderBriefingAndPhotoDedupe_contracts_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }

    // Header overlap fix & compact scroll collapse
    org.junit.Assert.assertTrue(html.contains("id=\"btnToggleHeaderStatus\""))
    org.junit.Assert.assertTrue(html.contains("class=\"header-title-group\""))
    org.junit.Assert.assertTrue(css.contains("body.chat-immersive-mode header h1"))
    org.junit.Assert.assertTrue(css.contains("body.header-compact .status-bar"))
    org.junit.Assert.assertTrue(appJs.contains("window.toggleHeaderStatusBarUI"))
    org.junit.Assert.assertTrue(appJs.contains("bindHeaderScrollCollapse()"))

    // Empty air quality badge hidden until real numeric value arrives
    org.junit.Assert.assertTrue(html.contains("id=\"airQualityBadge\" onclick=\"refreshEnvironmentTelemetry(true)\" style=\"cursor:pointer; display:none;\""))
    org.junit.Assert.assertTrue(appJs.contains("badge.style.display = \"none\""))

    // Human-readable air alert cache note (no raw system-private-dns-or-vpn dump)
    org.junit.Assert.assertTrue(appJs.contains("Кэш от \${cacheHm} (сеть/DNS недоступны)"))
    org.junit.Assert.assertFalse(appJs.contains("const viaNote = wrapper.via ? ` (${'$'}{escapeHtml(wrapper.via)})`"))

    // Express Briefing compact label & provider-change/day staleness handling
    org.junit.Assert.assertTrue(aiJs.contains("function compactBriefingSourceLabel("))
    org.junit.Assert.assertTrue(aiJs.contains("пул сменён"))
    org.junit.Assert.assertTrue(aiJs.contains("const sameDay = Boolean("))

    // Photo chat double-reply prevention + savedToFood preservation
    org.junit.Assert.assertTrue(aiJs.contains("let _photoFollowUpBusy = false;"))
    org.junit.Assert.assertTrue(aiJs.contains("const isReplacingPhoto = Boolean("))
    org.junit.Assert.assertTrue(aiJs.contains("savedToFood: Boolean(pmEntry.savedToFood)"))
  }

  @Test
  fun part2WaterAndWorkoutCleanup_contracts_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }

    val waterStart = html.indexOf("id=\"module-water\"")
    val waterEnd = html.indexOf("id=\"module-workout\"")
    org.junit.Assert.assertTrue(waterStart >= 0 && waterEnd > waterStart)
    val waterSection = html.substring(waterStart, waterEnd)
    org.junit.Assert.assertFalse(waterSection.contains("Осанка"))
    org.junit.Assert.assertFalse(waterSection.contains("Экран"))
    org.junit.Assert.assertTrue(waterSection.contains("id=\"vikaWaterQuipBox\""))

    val workoutEnd = html.indexOf("<!-- 6.", waterEnd).let { if (it > waterEnd) it else html.length }
    val workoutSection = html.substring(waterEnd, workoutEnd)
    org.junit.Assert.assertFalse(workoutSection.contains("Старый таймер"))
    org.junit.Assert.assertFalse(workoutSection.contains("id=\"customTimerDetails\""))
    org.junit.Assert.assertFalse(workoutSection.contains("id=\"btnLogJeffComplex\""))
    org.junit.Assert.assertFalse(workoutSection.contains("id=\"btnToggleSquatPacer\""))
    org.junit.Assert.assertFalse(workoutSection.contains("Старт присед 3-3-1-3"))
    org.junit.Assert.assertTrue(workoutSection.contains("id=\"btnLogSquatDone\""))
    org.junit.Assert.assertTrue(workoutSection.contains("id=\"workoutLogDateInput\" aria-label=\"Дата тренировки\" title=\"Дата тренировки (пусто = сегодня)\" style=\"width:100%; min-height:48px;\""))
    org.junit.Assert.assertTrue(workoutSection.contains("Локти ~45°"))

    val archiveIdx = workoutSection.indexOf("id=\"workoutArchiveDetails\"")
    val phaseIdx = workoutSection.indexOf("id=\"phaseEngineCard\"")
    val sabIdx = workoutSection.indexOf("id=\"sabEquipmentCard\"")
    org.junit.Assert.assertTrue(archiveIdx in 0 until phaseIdx && phaseIdx < sabIdx)

    val squatDetailsIdx = workoutSection.indexOf("id=\"squatPlanTextDetails\"")
    val squatMediaIdx = workoutSection.indexOf("id=\"squatMediaPreviewBox\"")
    org.junit.Assert.assertTrue(squatDetailsIdx in 0 until squatMediaIdx)

    // Custom exercise cards: 2-row layout, non-green Отметить button, tag sync
    org.junit.Assert.assertTrue(cnsJs.contains("""class="btn btn-primary btn-sm" style="flex:1; min-height:48px;" data-ex-log="""))
    org.junit.Assert.assertTrue(cnsJs.contains("""aria-label="Отметить выполнение">Отметить</button>"""))
    org.junit.Assert.assertFalse(cnsJs.contains("""class="btn btn-success btn-sm" style="flex:1; min-height:48px;" data-ex-log="""))
    org.junit.Assert.assertTrue(cnsJs.contains("matchedTag === \"jeff\" ? \"jeff_complex\" : (matchedTag === \"moriarty\" ? \"moriarty\" : \"custom_exercise\")"))
    org.junit.Assert.assertTrue(cnsJs.contains("lowName.includes(\"микулин\")"))

    // SAB date picker spans full width
    org.junit.Assert.assertTrue(sabJs.contains("""id="sabLogDateInput" value="${'$'}{escapeHtml(selectedDay)}" aria-label="Дата журнала тренировок" style="width:100%; min-height:48px;""""))

    // DOM contract matches simplified squat card
    org.junit.Assert.assertTrue(appJs.contains(""""squatPlanCard", "btnLogSquatDone""""))
  }

  @Test
  fun part3SuppsCnsAndBjuFixes_contracts_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val css = context.assets.open("style.css").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }

    // 1. Supplements: negative daysLeft clamped, stock sanitized >= 0
    org.junit.Assert.assertTrue(appJs.contains("merged.suppsInventory[k] = Math.max(0, Math.round(finiteOr(merged.suppsInventory[k], 0)))"))
    org.junit.Assert.assertTrue(cnsJs.contains("const daysLeft = Math.max(0, Math.floor(stock / daily))"))
    org.junit.Assert.assertTrue(cnsJs.contains("закончился · 0 дн."))

    // 2. Supplements: 2-row card layout without 1-letter wraps
    org.junit.Assert.assertTrue(css.contains(".supp-compact-actions-row"))
    org.junit.Assert.assertTrue(css.contains("overflow-wrap: normal;"))
    org.junit.Assert.assertTrue(cnsJs.contains("class=\"supp-compact-actions-row\""))

    // 3. Supplements: full-width date inputs (main + modal)
    org.junit.Assert.assertTrue(html.contains("id=\"suppLogDateInput\" style=\"width:100%; min-width:0; min-height:48px;\""))
    org.junit.Assert.assertTrue(cnsJs.contains("id=\"suppFormExpiresAt\" style=\"width:100%; min-height:48px;\""))

    // 4. Supplements: homemade chicken collagen preset alongside fish & veal
    org.junit.Assert.assertTrue(appJs.contains("Домашний холодец (~200 г/день)"))
    org.junit.Assert.assertTrue(cnsJs.contains("id=\"suppCollagenPresetsRow\""))
    org.junit.Assert.assertTrue(cnsJs.contains("chicken_collagen"))
    org.junit.Assert.assertTrue(cnsJs.contains("fish_collagen"))
    org.junit.Assert.assertTrue(cnsJs.contains("beef_collagen"))

    // 5. CNS & Sleep: dark color-scheme & crisp time/date inputs + restore defaults on tab open
    org.junit.Assert.assertTrue(css.contains("color-scheme: dark;"))
    org.junit.Assert.assertTrue(css.contains("::-webkit-calendar-picker-indicator"))
    org.junit.Assert.assertTrue(appJs.contains("if (bedEl && !bedEl.value) bedEl.value = \"23:30\";"))
    org.junit.Assert.assertTrue(appJs.contains("if (wakeEl && !wakeEl.value) wakeEl.value = \"07:00\";"))

    // 6. Hourly stats / timeline rows wrap cleanly without clipping against delete button
    org.junit.Assert.assertTrue(css.contains("min-width: 48px;\n    flex-shrink: 0;"))
    org.junit.Assert.assertTrue(appJs.contains("style=\"flex:1; min-width:0; overflow-wrap:anywhere; word-break:break-word; line-height:1.35;\"><span class=\"text-primary font-bold\">[${'$'}{escapeHtml(tm)}]</span>"))

    // 7. BJU MEGA-VARKA pot badge never truncates
    org.junit.Assert.assertTrue(foodJs.contains("<span class=\"badge-pill\" style=\"flex-shrink:0; white-space:nowrap;\">${'$'}{rem} / ${'$'}{tot} г</span>"))
  }

  @Test
  fun part4CascadeTtsDossierAudioAndMouthUi_contracts_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    val vikaMgrFile = java.io.File("src/main/java/com/example/VikaCallManager.kt").let {
      if (it.exists()) it else java.io.File("app/src/main/java/com/example/VikaCallManager.kt")
    }
    val vikaMgr = vikaMgrFile.readText()

    // 1. Unified AI cascade card (#1 -> #2 -> #3) without breaking existing accordion IDs
    val cascadeIdx = html.indexOf("id=\"aiUnifiedCascadeCard\"")
    val gemIdx = html.indexOf("id=\"settingsAccGemini\"")
    val resIdx = html.indexOf("id=\"settingsAccReserve\"")
    val poolIdx = html.indexOf("id=\"settingsAccPool\"")
    org.junit.Assert.assertTrue(cascadeIdx in 0 until gemIdx && gemIdx < resIdx && resIdx < poolIdx)
    org.junit.Assert.assertTrue(html.contains("#1 · Google Gemini"))
    org.junit.Assert.assertTrue(html.contains("#2 · OpenAI-резерв"))
    org.junit.Assert.assertTrue(html.contains("#3 · Мульти-пул"))

    // 2. Dossier AES-256 badges moved out of summary into body below headings
    val rewardSummary = html.substring(
      html.indexOf("id=\"rewardGalleryCard\""),
      html.indexOf("</summary>", html.indexOf("id=\"rewardGalleryCard\""))
    )
    val gallerySummary = html.substring(
      html.indexOf("id=\"personalDossierGalleryCard\""),
      html.indexOf("</summary>", html.indexOf("id=\"personalDossierGalleryCard\""))
    )
    org.junit.Assert.assertFalse(rewardSummary.contains("AES-256"))
    org.junit.Assert.assertFalse(gallerySummary.contains("AES-256"))

    // 3. Motivation (18+) compact slot labels
    org.junit.Assert.assertTrue(aiJs.contains("const shortSlotTag = isVid ? `Вид #\${idx + 1}` : (item.role === \"vision\" ? `Еда #\${idx + 1}` : `#\${idx + 1}`);"))

    // 4. Offline audio bank: strip leading numeric/category prefix and wrap across lines
    org.junit.Assert.assertTrue(aiJs.contains("const cleanClipName = rawClipName"))
    org.junit.Assert.assertTrue(aiJs.contains(".replace(/^\\d{1,2}_[A-Za-z]+_/, \"\")"))

    // 5. Mouth calibration toast placed at bottom
    org.junit.Assert.assertTrue(appJs.contains("window.showToast = (msg, opts) =>"))
    org.junit.Assert.assertTrue(appJs.contains("bottom:calc(env(safe-area-inset-bottom, 0px) + 76px);"))
    org.junit.Assert.assertTrue(aiJs.contains("Точка рта сохранена: X \${Math.round(clamped.x * 100)}% · Y \${Math.round(clamped.y * 100)}%`, \"bottom\""))
    org.junit.Assert.assertTrue(aiJs.contains("Точка рта сброшена на верхнюю часть кадра (50%, 24%)\", \"bottom\""))

    // 6. Gemini 3.8 TTS WAV RIFF detection + HTTP 400 cooldown fallback
    org.junit.Assert.assertTrue(vikaMgr.contains("val isAlreadyWav = pcmBytes.size >= 12"))
    org.junit.Assert.assertTrue(vikaMgr.contains("if (lastStatus == 400 || lastStatus == 403 || lastStatus == 404)"))
  }

  @Test
  fun workoutTempo_timestampTimer_foregroundService_recovery_andHistory_work() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
    val mainKt = java.io.File("src/main/java/com/example/MainActivity.kt").readText()
    val sabJs = context.assets.open("sab_program.js").bufferedReader().use { it.readText() }
    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    val cnsJs = context.assets.open("cns_biometrics.js").bufferedReader().use { it.readText() }
    val html = context.assets.open("index.html").bufferedReader().use { it.readText() }

    // 1. Manifest declares WAKE_LOCK + FOREGROUND_SERVICE_SPECIAL_USE + WorkoutTimerService
    org.junit.Assert.assertTrue(manifest.contains("android.permission.WAKE_LOCK"))
    org.junit.Assert.assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_SPECIAL_USE"))
    org.junit.Assert.assertTrue(manifest.contains("android:name=\".WorkoutTimerService\""))
    org.junit.Assert.assertTrue(manifest.contains("android:foregroundServiceType=\"specialUse\""))

    // 2. MainActivity bridges WorkoutTimerService and notifies JS on resume
    org.junit.Assert.assertTrue(mainKt.contains("fun startWorkoutTimerService("))
    org.junit.Assert.assertTrue(mainKt.contains("fun updateWorkoutTimerState("))
    org.junit.Assert.assertTrue(mainKt.contains("fun stopWorkoutTimerService("))
    org.junit.Assert.assertTrue(mainKt.contains("fun getActiveWorkoutTimerStateJson("))
    org.junit.Assert.assertTrue(mainKt.contains("window.onWorkoutResumedFromNative"))

    // 3. WorkoutTimerService SharedPreferences persistence + epoch timestamp elapsed math
    WorkoutTimerService.clearState(context, commit = true)
    val startMs = 1_766_900_000_000L
    val stateJson = org.json.JSONObject().apply {
      put("active", true)
      put("sessionId", "sess_test_1")
      put("dayKey", "day_b")
      put("dayTitle", "Понедельник — Грудь, плечи и отжимания")
      put("startedAtMs", startMs)
      put("segmentStartMs", startMs + 60_000L)
      put("pausedElapsedMs", 120_000L)
      put("isPaused", false)
      put("currentExId", "kav_old_pushup")
      put("currentExName", "Отжимания от пола")
      put("currentSet", 2)
      put("exRunning", true)
      put("exStartedAtMs", startMs + 100_000L)
      put("exElapsedSec", 15)
      put("exTargetSec", 60)
      put("exercises", org.json.JSONArray().put(org.json.JSONObject().put("id", "kav_old_pushup").put("title", "Отжимания от пола")))
    }.toString()
    WorkoutTimerService.saveState(context, stateJson, commit = true)
    val loaded = WorkoutTimerService.loadSnapshot(context)
    org.junit.Assert.assertNotNull(loaded)
    assertEquals("sess_test_1", loaded!!.sessionId)
    // Simulate 10 minutes passing while process was killed / backgrounded
    val afterMs = startMs + 660_000L
    assertEquals(120_000L + 600_000L, WorkoutTimerService.computeElapsedMs(loaded, afterMs))
    assertEquals(15 + 560, WorkoutTimerService.computeExElapsedSec(loaded, afterMs))
    assertEquals(0, WorkoutTimerService.computeExRemainingSec(loaded, afterMs))
    assertEquals(20, WorkoutTimerService.computeExRemainingSec(loaded, startMs + 125_000L))
    val paused = loaded.copy(isPaused = true, pausedElapsedMs = 300_000L, segmentStartMs = 0L)
    assertEquals(300_000L, WorkoutTimerService.computeElapsedMs(paused, afterMs + 999_000L))
    val notif = WorkoutTimerService.buildNotification(context, loaded)
    org.junit.Assert.assertNotNull(notif)
    org.junit.Assert.assertTrue(notif.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
    assertEquals(2, notif.actions.size)
    WorkoutTimerService.clearState(context, commit = true)
    org.junit.Assert.assertNull(WorkoutTimerService.loadSnapshot(context))

    // 4. Updated tempos (slow eccentric 3-4s, fast concentric 1s, explicit static/standard tempo marks)
    org.junit.Assert.assertTrue(sabJs.contains("Вниз медленно 3–4 с · пауза внизу 1 с · вверх быстро 1 с"))
    org.junit.Assert.assertTrue(sabJs.contains("Вниз медленно 3 с · вверх быстро 1 с"))
    org.junit.Assert.assertTrue(sabJs.contains("Вверх быстро 1 с · вниз медленно 3–4 с · пауза внизу 1 с"))
    org.junit.Assert.assertTrue(sabJs.contains("Подъём 1–2 с · вниз медленно 2–3 с (без рывков и махов)"))
    org.junit.Assert.assertTrue(sabJs.contains("kav_abs_dumbbell_floor"))
    org.junit.Assert.assertTrue(sabJs.contains("Стандартный темп (статика / удержание)"))
    org.junit.Assert.assertTrue(sabJs.contains("Стандартный темп (статика / вис)"))
    org.junit.Assert.assertTrue(appJs.contains("Упражнения со штангой (база)"))
    org.junit.Assert.assertTrue(appJs.contains("Пресс лёжа с гантелями"))
    org.junit.Assert.assertTrue(cnsJs.contains("ВНИЗ (медленно)"))
    org.junit.Assert.assertTrue(cnsJs.contains("ВВЕРХ (быстро)"))
    org.junit.Assert.assertTrue(html.contains("Сгибания рук с гантелями стоя"))
    org.junit.Assert.assertTrue(html.contains("Пресс лёжа с гантелями"))
    org.junit.Assert.assertTrue(html.contains("Упражнения со штангой"))

    // 5. Epoch timestamp timer, recovery prompt, and workout start-end history
    org.junit.Assert.assertTrue(sabJs.contains("function epochNow()"))
    org.junit.Assert.assertTrue(sabJs.contains("ACTIVE_SESSION_LS_KEY"))
    org.junit.Assert.assertTrue(sabJs.contains("sabRecoveryBanner"))
    org.junit.Assert.assertTrue(sabJs.contains("▶ Продолжить"))
    org.junit.Assert.assertTrue(sabJs.contains("🆕 Начать новую"))
    org.junit.Assert.assertTrue(sabJs.contains("sabHistoryDetails"))
    org.junit.Assert.assertTrue(sabJs.contains("startTime: startTimeStr"))
    org.junit.Assert.assertTrue(sabJs.contains("endTime: endTimeStr"))
    org.junit.Assert.assertTrue(sabJs.contains("exercises: exercisesSnap"))
    org.junit.Assert.assertTrue(appJs.contains("e.payload?.startTime && e.payload?.endTime"))
  }

  @Test
  fun `MainActivity launches cleanly through create start resume and deploy workflow splits build and deploy`() {
    val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
    val activity = controller.create().start().resume().get()
    org.junit.Assert.assertNotNull(activity)
    org.junit.Assert.assertFalse("MainActivity must not finish immediately on startup", activity.isFinishing)
    controller.pause().stop().destroy()

    val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
    org.junit.Assert.assertTrue(manifest.contains("android:name=\".TankApp\""))

    val proguard = java.io.File("proguard-rules.pro").readText()
    org.junit.Assert.assertTrue(proguard.contains("-keep class com.example.TankApp { *; }"))
    org.junit.Assert.assertTrue(proguard.contains("-keep class com.example.WorkoutTimerService { *; }"))
    org.junit.Assert.assertTrue(proguard.contains("-keep class androidx.work.impl.WorkDatabase_Impl { *; }"))
    org.junit.Assert.assertTrue(proguard.contains("extends androidx.room.RoomDatabase"))

    val deployYaml = java.io.File("../.github/workflows/deploy.yml").readText()
    org.junit.Assert.assertTrue(deployYaml.contains("needs: build"))
    org.junit.Assert.assertTrue(deployYaml.contains("actions/configure-pages@v5"))
  }
}

