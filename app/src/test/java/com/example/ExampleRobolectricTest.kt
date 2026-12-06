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
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.MONDAY).contains("подоконника"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.TUESDAY).contains("Корникс".lowercase(), ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.WEDNESDAY).contains("Неумывакину"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.THURSDAY).contains("Ходьба", ignoreCase = true))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.FRIDAY).contains("баклагами"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.SATURDAY).contains("гиробол"))
    org.junit.Assert.assertTrue(CoachScheduler.weekdayWorkoutTask(java.util.Calendar.SUNDAY).contains("талии"))

    val customPlan = """
      Неделя 2.
      Пн: Присед Неумывакина 4x10 + планка
      Вт: Спина + турник
    """.trimIndent()
    assertEquals(
      "Присед Неумывакина 4x10 + планка",
      CoachScheduler.weekdayWorkoutTask(java.util.Calendar.MONDAY, customPlan)
    )
    assertEquals(
      "Спина + турник",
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
    org.junit.Assert.assertTrue(strictBody.contains("Присед Неумывакина 4x10 + планка"))

    val (_, calmBody) = CoachScheduler.pickOfflineFallback(
      checkpointIndex = 1,
      dayOfWeekCalendar = java.util.Calendar.WEDNESDAY,
      style = "calm_med",
      workoutPlanSummary = ""
    )
    org.junit.Assert.assertTrue(calmBody.contains("коллаген"))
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
}
