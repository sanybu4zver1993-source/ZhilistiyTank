package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
    assertEquals("Жилистый Танк", appName)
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
  fun `CoachScheduler cascade matches verified 4-model list and schedules 9 checkpoints`() {
    assertEquals(
      listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-flash-lite-latest",
        "gemma-4-26b-a4b-it"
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
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.SATURDAY).contains("кошка-собака"))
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
      "customTimerName", "customTimerWorkSec", "customTimerRestSec", "customTimerRounds", "customTimerStatus",
      "customExName", "customExSets", "customExReps", "customExNote", "customExercisesList",
      "pvtSeriesBadge", "customCaffeineInput", "hidePrivateDossierFromAi", "settingFlagSecure"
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
      reason = "HTTP 429 (Фотограф)",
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
    org.junit.Assert.assertTrue(appJs.contains("гиробол (powerball)"))
    org.junit.Assert.assertTrue(appJs.contains("drainNativeCoachMessages"))

    BlackoutManager.clearSchedule(context)
    CoachScheduler.clearAll(context)
  }

  @Test
  fun `CoachScheduler daily comment skips completed checkpoints saves tokens respects morning outage override and wires UI`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    CoachScheduler.clearAll(context)
    BlackoutManager.clearSchedule(context)

    assertEquals("tank_coach_v3", CoachScheduler.CHANNEL_ID)
    assertEquals("tank_blackout_v3", CoachScheduler.CHANNEL_BLACKOUT_ID)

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
      "rewardUploadTagChips", "rewardPhotoNoteInput", "btnCaptureRewardCamera",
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
    org.junit.Assert.assertTrue(CoachScheduler.DAILY_CHECKPOINTS[2].focusPrompt.contains("Огулов"))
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
    org.junit.Assert.assertTrue(nextHint.contains("Огулов"))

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
    org.junit.Assert.assertTrue(aiJs.contains("проф. Огулов"))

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
      org.junit.Assert.assertTrue(workoutPhrases.any { it.contains("перерыв", ignoreCase = true) && it.contains("Огулов", ignoreCase = true) })

      val nowMs = 1_765_400_000_000L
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
    org.junit.Assert.assertTrue(appJs.contains("512 КБ"))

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

    // 5) Assets: Dec 2026 presets present, dead deepseek-chat-v3-0324:free removed, ZERO duplicate HTML IDs
    val indexHtml = context.assets.open("index.html").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(indexHtml.contains("deepseek-chat-v3-0324"))
    org.junit.Assert.assertFalse(indexHtml.contains("openrouter_deepseek"))
    org.junit.Assert.assertFalse(indexHtml.contains("applyCustomProviderPreset('trainer', 'cerebras')"))
    listOf(
      "btnTogglePotConstructor",
      "aiPoolCloudflareAccountWrap",
      "aiPoolCloudflareAccountId",
      "openrouter_dots3",
      "openrouter_nemotron_ultra",
      "openrouter_nemotron_fast",
      "kilo_vision",
      "sambanova_vision",
      "nvidia_vision",
      "axforge",
      "cohere",
      "ovhcloud",
      "toggleActivePotConstructorUI"
    ).forEach { token ->
      org.junit.Assert.assertTrue("index.html missing Part G token: $token", indexHtml.contains(token))
    }

    val idMatches = Regex("""\sid=["']([^"']+)["']""").findAll(indexHtml).map { it.groupValues[1] }.toList()
    val duplicateIds = idMatches.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    org.junit.Assert.assertTrue("Duplicate IDs found in index.html: $duplicateIds", duplicateIds.isEmpty())

    val aiJs = context.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertFalse(aiJs.contains("deepseek-chat-v3-0324"))
    org.junit.Assert.assertTrue(aiJs.contains("kilo-auto/free"))
    org.junit.Assert.assertTrue(aiJs.contains("dots-studio/dots-3-note-preview:free"))
    org.junit.Assert.assertTrue(aiJs.contains("GLM-5.3"))
    org.junit.Assert.assertTrue(aiJs.contains("zai-org/GLM-5.3-Flash"))
    org.junit.Assert.assertTrue(aiJs.contains("kepler.ai.cloud.ovh.net"))
    org.junit.Assert.assertTrue(aiJs.contains("onAiPoolCloudflareAccountChanged"))
    org.junit.Assert.assertTrue(aiJs.contains("st.rawText"))

    val foodJs = context.assets.open("food_pots.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(foodJs.contains("toggleActivePotConstructorUI"))

    val appJs = context.assets.open("app.js").bufferedReader().use { it.readText() }
    org.junit.Assert.assertTrue(appJs.contains("btnTogglePotConstructor"))
    org.junit.Assert.assertTrue(appJs.contains("aiPoolCloudflareAccountId"))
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
      "apkIntegrityStatusBox",
      "refreshApkIntegrityUI",
      "pinApkSignatureBaselineUI",
      "settingFlagSecure",
      "settingBgAutoLock"
    ).forEach { token ->
      org.junit.Assert.assertTrue("index.html missing Part E token: $token", indexHtml.contains(token))
    }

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
}




