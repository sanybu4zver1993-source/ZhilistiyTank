package com.example

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VikaCallUpgradeRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun tankAccessibilityService_dualStateTracking_and_zeroInspectionXmlContract() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // Zero-UI-inspection XML contract
        val xmlFile = java.io.File("src/main/res/xml/tank_accessibility_config.xml")
        if (xmlFile.exists()) {
            val xml = xmlFile.readText()
            assertTrue(xml.contains("android:canRetrieveWindowContent=\"false\""))
            assertFalse(xml.contains("typeWindowStateChanged"))
            assertFalse(xml.contains("typeWindowContentChanged"))
            assertFalse(xml.contains("typeNotificationStateChanged"))
            assertFalse(xml.contains("packageNames"))
        }

        // Listed in Settings vs live connection mismatch (HyperOS "Crashed services" / Restricted Settings)
        val prevFlat = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        try {
            Settings.Secure.putString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                "${ctx.packageName}/${TankAccessibilityService::class.java.name}"
            )
            val (live, listed) = TankAccessibilityService.refreshStatus(ctx)
            assertFalse(live)
            assertTrue(listed)
            assertFalse(TankAccessibilityService.isConnectedFlow.value)
            assertTrue(TankAccessibilityService.isListedInSettingsFlow.value)
            assertTrue(TankAccessibilityService.getCompactStatusHint(ctx).contains("заглушен HyperOS"))

            val caps = BlackoutManager.inspectAutomationCapabilities(ctx)
            assertFalse(caps.optBoolean("accessibilityConnectedLive"))
            assertTrue(caps.optBoolean("accessibilityListedInSettings"))
            assertTrue(caps.optBoolean("accessibilityEnabled"))

            val callStatus = VikaCallManager.getConfigWithStatusJson(ctx)
            assertFalse(callStatus.optBoolean("accessibilityConnectedLive"))
            assertTrue(callStatus.optBoolean("accessibilityListedInSettings"))
        } finally {
            Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, prevFlat)
            TankAccessibilityService.setStateForTest(connected = false, listedInSettings = false)
        }
    }

    @Test
    fun vikaCallService_audioModeNeverInCall_zeroPcmDetection_and_water250Action() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // Audio mode policy: never MODE_IN_CALL
        assertEquals(AudioManager.MODE_NORMAL, VikaCallService.resolveDesiredAudioMode(speakerOn = true))
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, VikaCallService.resolveDesiredAudioMode(speakerOn = false))

        // Zero-PCM & OS-silenced detection
        assertTrue(VikaCallService.isZeroPcmOrSilenced(totalSamples = 100, sampleRate = 16000, maxPeakAbs = 500, osSilenced = true))
        assertTrue(VikaCallService.isZeroPcmOrSilenced(totalSamples = 8000, sampleRate = 16000, maxPeakAbs = 0, osSilenced = false))
        assertFalse(VikaCallService.isZeroPcmOrSilenced(totalSamples = 4000, sampleRate = 16000, maxPeakAbs = 0, osSilenced = false))
        assertFalse(VikaCallService.isZeroPcmOrSilenced(totalSamples = 16000, sampleRate = 16000, maxPeakAbs = 120, osSilenced = false))

        // Default CallUiState pipeline fields
        val def = VikaCallService.CallUiState()
        assertEquals("Оффлайн", def.activeLlmLabel)
        assertFalse(def.micSilencedByOs)

        // ACTION_LOG_WATER_250 enqueues +250 ml cleanly via WaterSyncBus
        WaterSyncBus.clearAll(ctx)
        val controller = Robolectric.buildService(
            VikaCallService::class.java,
            Intent(ctx, VikaCallService::class.java).setAction(VikaCallService.ACTION_LOG_WATER_250)
        )
        val service = controller.create().get()
        service.onStartCommand(
            Intent(ctx, VikaCallService::class.java).setAction(VikaCallService.ACTION_LOG_WATER_250),
            0,
            1
        )
        assertEquals(250, WaterSyncBus.getDisplayTotalMl(ctx))
        assertTrue(VikaCallService.uiState.value.voiceStatusHint.contains("+10 глотков"))

        // Transient AudioFocus loss (notification chime / STT startup) must NOT show sticky interception error
        service.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(VikaCallService.uiState.value.voiceStatusHint.contains("Аудиофокус перехвачен"))
        service.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)

        WaterSyncBus.clearAll(ctx)
    }

    @Test
    fun vikaCallManager_dialogueAiResult_carriesErrorReason() {
        val failRes = VikaCallManager.DialogueAiResult(
            ok = false,
            text = "Локальный фоллбэк",
            providerLabel = "Оффлайн",
            fellBackToOffline = true,
            errorReason = "HTTP 429 rate limit"
        )
        assertEquals("HTTP 429 rate limit", failRes.errorReason)
    }

    @Test
    fun incomingCallScreen_cellularDialerControls_bargeIn_and_emergencyFallback() {
        var bargeInClicks = 0
        var hangupClicks = 0
        val testState = VikaCallService.CallUiState(
            phase = VikaCallService.CallPhase.ACTIVE,
            callerName = "Вика-тренер",
            phraseText = "Саня, попей воды прямо сейчас!",
            isSpeakerOn = true,
            isSpeakingOrPlaying = true,
            activeSttLabel = "Google STT",
            activeLlmLabel = "Gemini 2.5",
            voiceEngineLabel = "TTS",
            micSilencedByOs = true,
            accessibilityConnected = false,
            accessibilityListedInSettings = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                IncomingCallScreen(
                    state = testState,
                    hasCameraPermission = false,
                    onAnswer = {},
                    onDecline = {},
                    onHangup = { hangupClicks++ },
                    onToggleSelfCam = {},
                    onBargeIn = { bargeInClicks++ },
                    onQuickReply = {},
                    onCloseFallback = {}
                )
            }
        }

        // Cellular dialer UX: NO crowded bottom action bar buttons
        composeTestRule.onNodeWithTag("call_mic_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("call_done_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("call_water_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("call_replay_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("call_speaker_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("call_more_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("call_more_sheet").assertDoesNotExist()

        // Tap-to-barge-in on avatar & single red hangup button work cleanly
        composeTestRule.onNodeWithTag("call_pipeline_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_avatar_barge_in").assertIsDisplayed().performClick()
        assertEquals(1, bargeInClicks)
        composeTestRule.onNodeWithTag("call_hangup_button").assertIsDisplayed().performClick()
        assertEquals(1, hangupClicks)

        // Emergency HyperOS repair banner & fallback input still appear when OS silences mic
        composeTestRule.onNodeWithTag("call_mic_blocked_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_fix_accessibility_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_fix_restricted_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_text_fallback_input").assertIsDisplayed()
    }

    @Test
    fun webAssets_exposeRestrictedSettingsRepairButton_and_turkishI18nParity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val html = ctx.assets.open("index.html").bufferedReader().use { it.readText() }
        val js = ctx.assets.open("cyberpunk_ai.js").bufferedReader().use { it.readText() }
        val i18nJs = ctx.assets.open("i18n.js").bufferedReader().use { it.readText() }

        assertTrue(html.contains("openRestrictedAppSettingsUI()"))
        assertTrue(js.contains("window.openRestrictedAppSettingsUI"))
        assertTrue(js.contains("accessibilityConnectedLive"))
        assertTrue(js.contains("accessibilityListedInSettings"))

        // Turkish (tr) has no legacy Veiny Tank brand string and matches ru key set 100%
        assertFalse("i18n.js must not leak Veiny Tank", i18nJs.contains("Veiny Tank"))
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
        val missingTr = extractDictKeys("ru") - extractDictKeys("tr")
        assertTrue("Missing TR keys vs RU: $missingTr", missingTr.isEmpty())
        assertTrue(i18nJs.contains("app_title: \"Günlük\""))
    }
}
