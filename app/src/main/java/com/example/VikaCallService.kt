package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class VikaCallService : Service(), TextToSpeech.OnInitListener {

    enum class CallPhase { IDLE, RINGING, ACTIVE, ENDED }

    data class CallUiState(
        val phase: CallPhase = CallPhase.IDLE,
        val callerName: String = VikaCallManager.DEFAULT_CALLER_LABEL,
        val scenario: String = "tease",
        val scenarioLabel: String = "😈 Дерзкий пинок",
        val phraseText: String = "",
        val clipId: String = "",
        val clipTitle: String = "",
        val isRedial: Boolean = false,
        val isMuted: Boolean = false,
        val isSpeakerOn: Boolean = true,
        val isVideoMode: Boolean = false,
        val afterGreetingMode: String = "auto",
        val mouthX: Float = 0.50f,
        val mouthY: Float = 0.24f,
        val isSelfCamEnabled: Boolean = true,
        val isSpeakingOrPlaying: Boolean = false,
        val isListening: Boolean = false,
        val isThinking: Boolean = false,
        val liveDialogueEnabled: Boolean = true,
        val autoListenEnabled: Boolean = true,
        val partialTranscript: String = "",
        val activeSttLabel: String = "",
        val activeLlmLabel: String = "Оффлайн",
        val voiceEngineLabel: String = "Оффлайн",
        val voiceStatusHint: String = "",
        val micLevel: Float = 0f,
        val speechMouthEnergy: Float = 0f,
        val transcriptTurns: List<VikaCallManager.DialogueTurn> = emptyList(),
        val redialNoticeMin: Int = 5,
        val startedAtMs: Long = 0L,
        val elapsedSec: Int = 0,
        val playbackMode: String = "IDLE", // CLIP, GEMINI_TTS, TTS, IDLE
        val micFgsBlockedTextFallback: Boolean = false,
        val micSilencedByOs: Boolean = false,
        val accessibilityConnected: Boolean = false,
        val accessibilityListedInSettings: Boolean = false,
        val lastTurnLatencyHint: String = "",
        val lastAutoLogBadge: String = ""
    )

    companion object {
        private const val TAG = "AudioAlertSvc"
        const val CHANNEL_CALL_ID = "audio_alert_screen_v1"
        const val CHANNEL_CALL_ALERT_ID = "audio_alert_ring_v1"
        const val CHANNEL_CALL_QUIET_ID = "audio_alert_quiet_v1"
        const val NOTIF_ID = 2550
        const val MISSED_NOTIF_ID = 2551
        const val QUIET_NOTIF_ID = 2552

        const val ACTION_START_INCOMING = "com.veinytank.app.CALL_START_INCOMING"
        const val ACTION_ATTACH_RINGING = "com.veinytank.app.CALL_ATTACH_RINGING"
        const val ACTION_BROADCAST_DECLINE = "com.veinytank.app.BROADCAST_VIKA_CALL_DECLINE"
        const val ACTION_ANSWER = "com.veinytank.app.CALL_ANSWER"
        const val ACTION_DECLINE = "com.veinytank.app.CALL_DECLINE"
        const val ACTION_HANGUP = "com.veinytank.app.CALL_HANGUP"
        const val ACTION_REPLAY = "com.veinytank.app.CALL_REPLAY"
        const val ACTION_NEXT_PHRASE = "com.veinytank.app.CALL_NEXT_PHRASE"
        const val ACTION_TOGGLE_MUTE = "com.veinytank.app.CALL_TOGGLE_MUTE"
        const val ACTION_TOGGLE_SPEAKER = "com.veinytank.app.CALL_TOGGLE_SPEAKER"
        const val ACTION_FORCE_TTS = "com.veinytank.app.CALL_FORCE_TTS"
        const val ACTION_START_LISTENING = "com.veinytank.app.CALL_START_LISTENING"
        const val ACTION_STOP_LISTENING = "com.veinytank.app.CALL_STOP_LISTENING"
        const val ACTION_BARGE_IN = "com.veinytank.app.CALL_BARGE_IN"
        const val ACTION_SEND_QUICK_REPLY = "com.veinytank.app.CALL_SEND_QUICK_REPLY"
        const val ACTION_TOGGLE_AUTO_LISTEN = "com.veinytank.app.CALL_TOGGLE_AUTO_LISTEN"
        const val ACTION_TOGGLE_VIDEO_MODE = "com.veinytank.app.CALL_TOGGLE_VIDEO_MODE"
        const val ACTION_TOGGLE_SELF_CAM = "com.veinytank.app.CALL_TOGGLE_SELF_CAM"
        const val ACTION_ENABLE_SELF_CAM = "com.veinytank.app.CALL_ENABLE_SELF_CAM"
        const val ACTION_LOG_WATER_250 = "com.veinytank.app.CALL_LOG_WATER_250"
        const val ACTION_SET_SCREEN_VISIBLE = "com.veinytank.app.CALL_SET_SCREEN_VISIBLE"

        const val EXTRA_SCENARIO = "extra_scenario"
        const val EXTRA_PHRASE = "extra_phrase"
        const val EXTRA_CLIP_ID = "extra_clip_id"
        const val EXTRA_IS_REDIAL = "extra_is_redial"
        const val EXTRA_SLOT_MODE = "extra_slot_mode"
        const val EXTRA_AUTO_ANSWER = "extra_auto_answer"
        const val EXTRA_USER_TEXT = "extra_user_text"
        const val EXTRA_SCREEN_VISIBLE = "extra_screen_visible"

        @Volatile
        var isCallScreenVisible: Boolean = false
            private set

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Volatile
        internal var testForceForegroundStartFail: Boolean = false

        @Volatile
        internal var testForceMicForegroundFail: Boolean = false

        internal fun canProceedWithMicrophoneCapture(hasRecordPerm: Boolean, micFgsPromoted: Boolean): Boolean =
            hasRecordPerm && micFgsPromoted

        /**
         * Never use MODE_IN_CALL. On HyperOS 2.0 / Helio G85, speaker mode must stay in MODE_NORMAL
         * so AudioPolicyService does not engage VoIP capture suppression (isClientSilenced).
         */
        internal fun resolveDesiredAudioMode(speakerOn: Boolean): Int =
            if (speakerOn) AudioManager.MODE_NORMAL else AudioManager.MODE_IN_COMMUNICATION

        internal fun formatTurnLatencyHint(sttMs: Long, llmMs: Long, ttsMs: Long, ttsTag: String = ""): String {
            fun sec(ms: Long): String = String.format(java.util.Locale.US, "%.1fс", ms.coerceAtLeast(0L) / 1000.0)
            val ttsPart = if (ttsTag.isNotBlank()) "${sec(ttsMs)} ($ttsTag)" else sec(ttsMs)
            return "⚡ STT ${sec(sttMs)} · LLM ${sec(llmMs)} · TTS $ttsPart"
        }

        internal fun isZeroPcmOrSilenced(
            totalSamples: Int,
            sampleRate: Int,
            maxPeakAbs: Int,
            osSilenced: Boolean
        ): Boolean = osSilenced || (totalSamples >= sampleRate / 2 && maxPeakAbs == 0)

        fun refreshAccessibilityStatus(ctx: Context) {
            val (live, listed) = TankAccessibilityService.refreshStatus(ctx)
            val cur = _uiState.value
            if (cur.accessibilityConnected != live || cur.accessibilityListedInSettings != listed) {
                _uiState.value = cur.copy(
                    accessibilityConnected = live,
                    accessibilityListedInSettings = listed
                )
            }
        }

        internal fun normalizeEchoTokens(raw: String): List<String> {
            return raw.lowercase()
                .replace(Regex("""[^a-zа-яёіїєґ0-9\s]"""), " ")
                .trim()
                .split(Regex("""\s+"""))
                .filter { it.length >= 2 }
        }

        internal fun isEchoOfLastSpokenText(
            transcript: String,
            lastSpoken: String,
            elapsedSinceEndMs: Long
        ): Boolean {
            if (elapsedSinceEndMs !in 0L..14_000L) return false
            val tNorm = normalizeEchoTokens(transcript).joinToString(" ")
            val sNorm = normalizeEchoTokens(lastSpoken).joinToString(" ")
            if (tNorm.length < 4 || sNorm.length < 4) return false
            if (tNorm == sNorm) return true
            if (sNorm.contains(tNorm) && tNorm.length >= 10) return true
            val tTokens = tNorm.split(' ').filter { it.length >= 2 }.toSet()
            val sTokens = sNorm.split(' ').filter { it.length >= 2 }.toSet()
            if (tTokens.isEmpty() || sTokens.isEmpty()) return false
            val overlap = tTokens.count { it in sTokens }
            val recall = overlap.toDouble() / tTokens.size.toDouble()
            if (tTokens.size >= 3 && recall >= 0.65) return true
            if (elapsedSinceEndMs <= 4_500L && tTokens.size >= 2 && overlap >= 2 && recall >= 0.70) return true
            return false
        }

        private val _uiState = MutableStateFlow(CallUiState())
        val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

        fun ensureCallChannels(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            listOf("vika_incoming_call_v2", "vika_incoming_call_alert_v1", "vika_call_quiet_v1").forEach { oldId ->
                runCatching { nm.deleteNotificationChannel(oldId) }
            }
            val ch = NotificationChannel(
                CHANNEL_CALL_ID,
                "Аудио-напоминание (экран блокировки)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Пробуждение экрана блокировки при срабатывании таймера"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            nm.createNotificationChannel(ch)

            val ringUri = runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) }.getOrNull()
            val alertAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val alertCh = NotificationChannel(
                CHANNEL_CALL_ALERT_ID,
                "Фоновое аудио-напоминание (сигнал)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Звуковой сигнал при фоновом срабатывании таймера"
                if (ringUri != null) setSound(ringUri, alertAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 450L, 650L, 450L)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            nm.createNotificationChannel(alertCh)

            val quietCh = NotificationChannel(
                CHANNEL_CALL_QUIET_ID,
                "Активное напоминание (тихий режим)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Фоновый статус без всплывающего баннера"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            nm.createNotificationChannel(quietCh)
        }

        fun prepareIncomingState(
            ctx: Context,
            scenario: String,
            explicitPhrase: String,
            clipId: String,
            isRedial: Boolean
        ): CallUiState {
            val cfg = VikaCallManager.loadConfig(ctx)
            val normScenario = VikaCallManager.normalizeScenario(scenario)
            val clipObj = if (clipId.isNotEmpty()) {
                VikaCallManager.listClips(ctx).firstOrNull { it.id == clipId }
            } else null
            val initialPhrase = explicitPhrase.trim().ifBlank { VikaCallManager.buildOfflinePhrase(ctx, normScenario) }
            val initialVoiceLabel = when {
                clipObj != null -> "🎵 Голосовая запись"
                cfg.voiceOutputMode == "gemini_first" -> "🧠 Gemini / Android TTS"
                cfg.voiceOutputMode == "offline_only" -> "🔒 Оффлайн-фразы"
                else -> "🗣️ Android TTS"
            }
            val (accLive, accListed) = TankAccessibilityService.refreshStatus(ctx)
            val next = CallUiState(
                phase = CallPhase.RINGING,
                callerName = cfg.effectiveCallerName(),
                scenario = normScenario,
                scenarioLabel = VikaCallManager.scenarioLabelRu(normScenario),
                phraseText = initialPhrase,
                clipId = clipObj?.id ?: "",
                clipTitle = clipObj?.displayName?.let { VikaCallManager.prettifyClipTitle(it) } ?: "",
                isRedial = isRedial,
                isMuted = false,
                isSpeakerOn = true,
                isVideoMode = false,
                afterGreetingMode = VikaCallManager.normalizeAfterGreetingMode(cfg.afterGreetingMode),
                mouthX = VikaCallManager.clampMouthX(cfg.mouthX),
                mouthY = VikaCallManager.clampMouthY(cfg.mouthY),
                isSelfCamEnabled = true,
                isSpeakingOrPlaying = false,
                isListening = false,
                isThinking = false,
                liveDialogueEnabled = cfg.liveDialogueEnabled,
                autoListenEnabled = cfg.autoListenAfterReply,
                partialTranscript = "",
                activeSttLabel = "",
                activeLlmLabel = if (clipObj != null) "Голосовая запись" else "Оффлайн",
                voiceEngineLabel = initialVoiceLabel,
                voiceStatusHint = "",
                micLevel = 0f,
                transcriptTurns = emptyList(),
                redialNoticeMin = cfg.redialOnDeclineMinutes,
                startedAtMs = 0L,
                elapsedSec = 0,
                playbackMode = if (clipObj != null) "CLIP" else "TTS",
                micFgsBlockedTextFallback = false,
                micSilencedByOs = false,
                accessibilityConnected = accLive,
                accessibilityListedInSettings = accListed
            )
            _uiState.value = next
            return next
        }

        fun markEndedFromBroadcast() {
            _uiState.value = _uiState.value.copy(
                phase = CallPhase.ENDED,
                isSpeakingOrPlaying = false,
                isListening = false,
                isThinking = false
            )
        }

        fun dispatchAction(ctx: Context, actionStr: String, userText: String = "") {
            val i = Intent(ctx, VikaCallService::class.java).apply {
                action = actionStr
                if (userText.isNotBlank()) putExtra(EXTRA_USER_TEXT, userText)
            }
            runCatching { ctx.startService(i) }.onFailure {
                runCatching { ContextCompat.startForegroundService(ctx, i) }
            }
        }

        fun setCallScreenVisible(ctx: Context, visible: Boolean) {
            isCallScreenVisible = visible
            val phase = _uiState.value.phase
            if ((phase == CallPhase.RINGING || phase == CallPhase.ACTIVE) && isServiceRunning) {
                val i = Intent(ctx, VikaCallService::class.java).apply {
                    action = ACTION_SET_SCREEN_VISIBLE
                    putExtra(EXTRA_SCREEN_VISIBLE, visible)
                }
                runCatching { ctx.startService(i) }
            }
        }

        /**
         * Extracts normalized [0f..1f] mouth-energy frames (default 50 ms each) from a 16-bit PCM WAV file.
         * Used for real-time 2.5D lip-sync without needing hardware audio visualizer permissions.
         */
        fun computeWavSpeechEnvelope(wavFile: File, chunkMs: Int = 50): FloatArray {
            if (!wavFile.exists() || wavFile.length() < 46L) return FloatArray(0)
            val safeChunkMs = chunkMs.coerceIn(20, 200)
            return runCatching {
                val bytes = wavFile.readBytes()
                if (bytes.size < 46) return@runCatching FloatArray(0)
                val riff = String(bytes, 0, 4, Charsets.US_ASCII)
                val wave = String(bytes, 8, 4, Charsets.US_ASCII)
                if (riff != "RIFF" || wave != "WAVE") return@runCatching FloatArray(0)

                val sampleRate = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(8_000, 48_000)
                val channels = ByteBuffer.wrap(bytes, 22, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt().coerceIn(1, 2)
                val bitsPerSample = ByteBuffer.wrap(bytes, 34, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
                if (bitsPerSample != 16) return@runCatching FloatArray(0)

                var dataOffset = 44
                var dataSize = bytes.size - 44
                var cursor = 12
                while (cursor + 8 <= bytes.size && cursor < 512) {
                    val id = String(bytes, cursor, 4, Charsets.US_ASCII)
                    val sz = ByteBuffer.wrap(bytes, cursor + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceAtLeast(0)
                    if (id == "data") {
                        dataOffset = cursor + 8
                        dataSize = sz.coerceAtMost((bytes.size - dataOffset).coerceAtLeast(0))
                        break
                    }
                    cursor += 8 + sz
                }

                val frameBytes = channels * 2
                val samplesPerChunk = ((sampleRate * safeChunkMs) / 1000).coerceAtLeast(1)
                val chunkByteLen = samplesPerChunk * frameBytes
                if (dataSize < frameBytes || chunkByteLen <= 0) return@runCatching FloatArray(0)

                val totalChunks = (dataSize + chunkByteLen - 1) / chunkByteLen
                val out = FloatArray(totalChunks)
                var prev = 0f
                for (c in 0 until totalChunks) {
                    val start = dataOffset + c * chunkByteLen
                    val end = (start + chunkByteLen).coerceAtMost(dataOffset + dataSize)
                    var sumSq = 0.0
                    var count = 0
                    var pos = start
                    while (pos + 1 < end) {
                        val lo = bytes[pos].toInt() and 0xFF
                        val hi = bytes[pos + 1].toInt()
                        val pcm = (hi shl 8) or lo
                        sumSq += pcm.toDouble() * pcm.toDouble()
                        count++
                        pos += frameBytes
                    }
                    val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
                    val rawNorm = (rms / 6200f).coerceIn(0f, 1f)
                    val smoothed = (prev * 0.25f + rawNorm * 0.75f).coerceIn(0f, 1f)
                    out[c] = smoothed
                    prev = smoothed
                }
                out
            }.getOrDefault(FloatArray(0))
        }

        /**
         * Estimates real-time mouth-opening energy [0.18f..0.98f] from a spoken word/syllable slice
         * delivered by Android TextToSpeech.UtteranceProgressListener.onRangeStart().
         */
        fun computeWordSpeechEnergy(wordSlice: String): Float {
            val raw = wordSlice.trim()
            if (raw.isEmpty()) return 0.18f
            val trimmedPunct = raw.trim('.', ',', '!', '?', ';', ':', '-', '—', '(', ')', '"', '\'', '«', '»')
            if (trimmedPunct.isEmpty()) return 0.20f
            var vowels = 0
            var openVowels = 0
            for (ch in trimmedPunct.lowercase()) {
                when (ch) {
                    'а', 'о', 'у', 'я', 'ю', 'э', 'a', 'o', 'u' -> {
                        vowels++
                        openVowels++
                    }
                    'е', 'ё', 'и', 'ы', 'e', 'i', 'y' -> vowels++
                }
            }
            val lenFactor = (trimmedPunct.length.coerceAtMost(8) / 8f) * 0.18f
            val vowelRatio = (vowels.toFloat() / trimmedPunct.length.coerceAtLeast(1)).coerceIn(0f, 1f)
            val openBoost = if (openVowels > 0) 0.14f else 0.04f
            val energy = 0.42f + vowelRatio * 0.28f + lenFactor + openBoost
            return energy.coerceIn(0.24f, 0.98f)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val aiExecutor = Executors.newSingleThreadExecutor()
    private val micExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var ringMediaGen: Int = 0
    @Volatile
    private var voiceMediaGen: Int = 0
    @Volatile
    private var ttsUtteranceActive: Boolean = false
    @Volatile
    private var lastVikaSpokenText: String = ""
    @Volatile
    private var lastVikaSpeechEndedElapsedMs: Long = 0L

    private var ringPlayer: MediaPlayer? = null
    private var voicePlayer: MediaPlayer? = null
    private var currentWavEnvelope: FloatArray = FloatArray(0)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var pendingTtsSpeech: String? = null
    private var shouldAutoListenAfterSpeech = false
    private var currentConfig = VikaCallManager.CallConfig()

    @Volatile
    private var activeLlmLabel: String = ""
    private var activeSlotMode: String = "auto"
    @Volatile
    private var preloadedGreetingGen: Int = 0
    @Volatile
    private var preloadedGreetingWav: File? = null
    @Volatile
    private var preloadedGreetingText: String = ""
    @Volatile
    private var preloadedGreetingEngine: String = ""
    @Volatile
    private var greetingAiPending: Boolean = false
    @Volatile
    private var greetingDeliveredInCall: Boolean = false
    @Volatile
    private var waitingForAiGreetingOnActive: Boolean = false

    private fun cancelPendingGreetingWait(markDelivered: Boolean = true) {
        mainHandler.removeCallbacks(greetingWaitTimeoutRunnable)
        waitingForAiGreetingOnActive = false
        if (markDelivered) {
            greetingDeliveredInCall = true
        }
    }

    private val greetingWaitTimeoutRunnable = Runnable {
        if (!waitingForAiGreetingOnActive || greetingDeliveredInCall) return@Runnable
        waitingForAiGreetingOnActive = false
        val st = _uiState.value
        if (st.phase == CallPhase.ACTIVE && st.clipId.isEmpty()) {
            greetingDeliveredInCall = true
            _uiState.value = st.copy(
                voiceStatusHint = "🔒 Модель не успела — перешла на дерзкий оффлайн"
            )
            speakViaCascade(
                text = st.phraseText,
                allowGeminiTts = currentConfig.voiceOutputMode == "gemini_first",
                autoListenAfter = currentConfig.autoListenAfterReply
            )
        }
    }

    private fun clearPreloadedGreetingWav(deleteFile: Boolean = true) {
        val oldFile = preloadedGreetingWav
        preloadedGreetingWav = null
        preloadedGreetingText = ""
        preloadedGreetingEngine = ""
        if (deleteFile && oldFile != null) {
            runCatching { oldFile.delete() }
        }
    }

    private var audioFocusRequest: AudioFocusRequest? = null
    private var audioFocusGranted = false
    @Volatile
    private var lastSelfFocusAbandonMs: Long = 0L
    private var noisyReceiverRegistered = false
    private var audioDeviceCallbackRegistered = false

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    internal fun handleAudioFocusChange(focusChange: Int) {
        val st = _uiState.value
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Transient chimes / STT startup must NOT kill active mic capture or leave sticky errors.
                if (st.phase == CallPhase.RINGING && focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    stopRingtoneAndVibration()
                } else if (st.phase == CallPhase.ACTIVE && !st.isMuted) {
                    runCatching { voicePlayer?.setVolume(0.20f, 0.20f) }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                val selfReleaseRecent = (SystemClock.elapsedRealtime() - lastSelfFocusAbandonMs) in 0L..2_500L
                if (st.isListening || isWhisperRecording.get() || selfReleaseRecent) {
                    return
                }
                shouldAutoListenAfterSpeech = false
                mainHandler.removeCallbacks(autoListenRunnable)
                if (st.phase == CallPhase.RINGING) {
                    stopRingtoneAndVibration()
                } else if (st.phase == CallPhase.ACTIVE && st.isSpeakingOrPlaying) {
                    stopVoicePlaybackOnly()
                    _uiState.value = _uiState.value.copy(
                        voiceStatusHint = "🔇 Другой звук перехватил динамик — жми 🔄 Повтор"
                    )
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val vol = if (st.isMuted) 0f else 1f
                runCatching { voicePlayer?.setVolume(vol, vol) }
                if (st.voiceStatusHint.contains("перехват", ignoreCase = true) ||
                    st.voiceStatusHint.contains("Аудиофокус", ignoreCase = true)
                ) {
                    _uiState.value = _uiState.value.copy(voiceStatusHint = "")
                }
            }
        }
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _uiState.value.phase == CallPhase.ACTIVE) {
                applySpeakerRouting(_uiState.value.isSpeakerOn)
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (_uiState.value.phase == CallPhase.ACTIVE) {
                applySpeakerRouting(_uiState.value.isSpeakerOn)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (_uiState.value.phase == CallPhase.ACTIVE) {
                applySpeakerRouting(_uiState.value.isSpeakerOn)
            }
        }
    }

    private var speechRecognizer: SpeechRecognizer? = null
    private val isWhisperRecording = AtomicBoolean(false)
    private var currentTempWavFile: File? = null
    private var transcriptCommitted = false
    @Volatile
    private var consecutiveEmptySttRetries = 0
    @Volatile
    private var lastSttElapsedMs = 0L
    @Volatile
    private var lastLlmElapsedMs = 0L

    private val ringTimeoutRunnable = Runnable {
        handleMissedTimeout()
    }

    private val autoListenRunnable = Runnable {
        val st = _uiState.value
        if (st.phase == CallPhase.ACTIVE &&
            st.liveDialogueEnabled &&
            st.autoListenEnabled &&
            !st.isSpeakingOrPlaying &&
            !ttsUtteranceActive &&
            voicePlayer == null &&
            !st.isThinking &&
            !st.isListening &&
            hasRecordAudioPermission()
        ) {
            startListeningFlow()
        }
    }

    private var syntheticLipPhase = 0.0
    @Volatile
    private var currentTtsText: String = ""
    @Volatile
    private var ttsWordEnergyTarget: Float = 0f
    @Volatile
    private var ttsWordBurstUntilMs: Long = 0L

    private val mouthEnvelopeRunnable = object : Runnable {
        override fun run() {
            val st = _uiState.value
            if (!st.isSpeakingOrPlaying || st.isMuted || st.phase == CallPhase.ENDED || st.phase == CallPhase.IDLE) {
                if (st.speechMouthEnergy != 0f) {
                    _uiState.value = st.copy(speechMouthEnergy = 0f)
                }
                return
            }
            val nowUptime = SystemClock.uptimeMillis()
            syntheticLipPhase += 0.54
            val energy = when {
                voicePlayer != null && currentWavEnvelope.isNotEmpty() -> {
                    val posMs = runCatching { voicePlayer?.currentPosition ?: 0 }.getOrDefault(0)
                    val idx = (posMs / 50).coerceIn(0, currentWavEnvelope.lastIndex)
                    currentWavEnvelope[idx]
                }
                voicePlayer == null && ttsWordBurstUntilMs > 0L -> {
                    val ripple = 0.85f + 0.15f * sin(syntheticLipPhase * 1.4).toFloat()
                    if (nowUptime <= ttsWordBurstUntilMs) {
                        (ttsWordEnergyTarget * ripple).coerceIn(0.18f, 1.0f)
                    } else {
                        (ttsWordEnergyTarget * 0.36f + 0.10f * (0.5f + 0.5f * sin(syntheticLipPhase).toFloat())).coerceIn(0.12f, 0.45f)
                    }
                }
                else -> {
                    val wave = 0.48 + 0.34 * sin(syntheticLipPhase) + 0.16 * sin(syntheticLipPhase * 2.3)
                    wave.toFloat().coerceIn(0.12f, 0.96f)
                }
            }
            _uiState.value = st.copy(speechMouthEnergy = energy)
            mainHandler.postDelayed(this, 50L)
        }
    }

    private val callTickerRunnable = object : Runnable {
        override fun run() {
            val st = _uiState.value
            if (st.phase == CallPhase.ACTIVE && st.startedAtMs > 0L) {
                val sec = ((System.currentTimeMillis() - st.startedAtMs) / 1000L).toInt().coerceAtLeast(0)
                _uiState.value = _uiState.value.copy(elapsedSec = sec)
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        TankCrashLogger.installGlobalHandler(applicationContext)
        isServiceRunning = true
        ensureCallChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                ACTION_START_INCOMING -> handleStartIncoming(intent)
                ACTION_ATTACH_RINGING -> handleAttachRinging()
                ACTION_ANSWER -> handleAnswer()
                ACTION_DECLINE -> handleDecline()
                ACTION_HANGUP -> handleHangup()
                ACTION_REPLAY -> replayCurrentAudio()
                ACTION_NEXT_PHRASE -> playNextClipOrPhrase()
                ACTION_TOGGLE_MUTE -> toggleMute()
                ACTION_TOGGLE_SPEAKER -> toggleSpeaker()
                ACTION_FORCE_TTS -> speakViaCascade(
                    text = _uiState.value.phraseText,
                    allowGeminiTts = currentConfig.voiceOutputMode == "gemini_first",
                    autoListenAfter = false
                )
                ACTION_START_LISTENING -> {
                    consecutiveEmptySttRetries = 0
                    startListeningFlow()
                }
                ACTION_STOP_LISTENING -> stopListeningAndFinalizeWhisper()
                ACTION_BARGE_IN -> handleBargeIn()
                ACTION_SEND_QUICK_REPLY -> {
                    val txt = intent.getStringExtra(EXTRA_USER_TEXT)?.trim().orEmpty()
                    if (txt.isNotEmpty()) {
                        submitUserUtterance(txt, viaLabel = "💬 Быстрый ответ")
                    }
                }
                ACTION_TOGGLE_AUTO_LISTEN -> toggleAutoListen()
                ACTION_TOGGLE_VIDEO_MODE -> {
                    val freshCfg = VikaCallManager.loadConfig(this)
                    _uiState.value = _uiState.value.copy(
                        isVideoMode = !_uiState.value.isVideoMode,
                        afterGreetingMode = VikaCallManager.normalizeAfterGreetingMode(freshCfg.afterGreetingMode),
                        mouthX = VikaCallManager.clampMouthX(freshCfg.mouthX),
                        mouthY = VikaCallManager.clampMouthY(freshCfg.mouthY)
                    )
                }
                ACTION_TOGGLE_SELF_CAM -> _uiState.value = _uiState.value.copy(isSelfCamEnabled = !_uiState.value.isSelfCamEnabled)
                ACTION_ENABLE_SELF_CAM -> _uiState.value = _uiState.value.copy(isSelfCamEnabled = true)
                ACTION_LOG_WATER_250 -> handleLogWater250()
                ACTION_SET_SCREEN_VISIBLE -> {
                    val visible = intent.getBooleanExtra(EXTRA_SCREEN_VISIBLE, false)
                    handleSetScreenVisible(visible)
                }
                else -> {
                    if (_uiState.value.phase == CallPhase.IDLE) {
                        stopSelf()
                    }
                }
            }
        } catch (t: Throwable) {
            TankCrashLogger.recordCrash(applicationContext, "VikaCallService.onStartCommand", t)
            runCatching { stopSelfClean() }
        }
        return START_NOT_STICKY
    }

    private fun handleSetScreenVisible(visible: Boolean) {
        isCallScreenVisible = visible
        val st = _uiState.value
        if (st.phase != CallPhase.RINGING && st.phase != CallPhase.ACTIVE) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val isRinging = st.phase == CallPhase.RINGING
        if (visible) {
            val quietNotif = buildQuietForegroundCallNotification(st.callerName, isRinging)
            val includeMic = !isRinging && st.isListening
            val swapped = runCatching {
                ServiceCompat.startForeground(this, QUIET_NOTIF_ID, quietNotif, resolveForegroundTypeMask(includeMicrophone = includeMic))
                true
            }.getOrDefault(false)
            if (!swapped) {
                runCatching { nm.notify(QUIET_NOTIF_ID, quietNotif) }
            }
            // Cancel NOTIF_ID immediately so HyperOS/Android 15 drops the floating CallStyle banner over IncomingCallActivity
            runCatching { nm.cancel(NOTIF_ID) }
        } else {
            val fullNotif = if (isRinging) {
                buildIncomingCallNotification(st.callerName, st.isRedial)
            } else {
                buildOngoingCallNotification(st.callerName)
            }
            val includeMic = !isRinging && st.isListening
            val swapped = runCatching {
                ServiceCompat.startForeground(this, NOTIF_ID, fullNotif, resolveForegroundTypeMask(includeMicrophone = includeMic))
                true
            }.getOrDefault(false)
            if (!swapped) {
                runCatching { nm.notify(NOTIF_ID, fullNotif) }
            }
            runCatching { nm.cancel(QUIET_NOTIF_ID) }
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    internal fun resolveForegroundTypeMask(includeMicrophone: Boolean = false): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var mask = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (includeMicrophone && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasRecordAudioPermission()) {
            mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return mask
    }

    private fun ensureCallChannel() {
        ensureCallChannels(this)
    }

    private fun activeForegroundNotifId(): Int =
        if (isCallScreenVisible) QUIET_NOTIF_ID else NOTIF_ID

    private fun startForegroundOrAbort(notif: Notification, includeMicrophone: Boolean, sourceTag: String): Boolean {
        return try {
            if (testForceForegroundStartFail) {
                throw IllegalStateException("Forced test FGS start failure")
            }
            val targetId = activeForegroundNotifId()
            ServiceCompat.startForeground(this, targetId, notif, resolveForegroundTypeMask(includeMicrophone = includeMicrophone))
            if (targetId == QUIET_NOTIF_ID) {
                runCatching {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(NOTIF_ID)
                }
            }
            true
        } catch (err: Throwable) {
            TankCrashLogger.recordNonFatal(applicationContext, sourceTag, err)
            false
        }
    }

    private fun handleAttachRinging() {
        val st = _uiState.value
        if (st.phase != CallPhase.RINGING) {
            if (st.phase == CallPhase.IDLE || st.phase == CallPhase.ENDED) stopSelf()
            return
        }
        currentConfig = VikaCallManager.loadConfig(this)
        val notif = buildActiveServiceNotification(
            callerName = st.callerName,
            isRinging = true,
            isRedial = st.isRedial
        )
        if (!startForegroundOrAbort(notif, includeMicrophone = false, sourceTag = "VikaCallService.handleAttachRinging")) {
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, notif)
            }
            stopSelf()
            return
        }
        if (ringPlayer == null) {
            startRingtoneAndVibration()
        }
        mainHandler.removeCallbacks(ringTimeoutRunnable)
        mainHandler.postDelayed(ringTimeoutRunnable, currentConfig.ringTimeoutSeconds * 1000L)
    }

    private fun handleStartIncoming(intent: Intent) {
        stopAllMediaAndTimers()
        transcriptCommitted = false
        currentConfig = VikaCallManager.loadConfig(this)

        val scenario = VikaCallManager.normalizeScenario(intent.getStringExtra(EXTRA_SCENARIO))
        val explicitPhrase = intent.getStringExtra(EXTRA_PHRASE)?.trim().orEmpty()
        val clipId = intent.getStringExtra(EXTRA_CLIP_ID)?.trim().orEmpty()
        val isRedial = intent.getBooleanExtra(EXTRA_IS_REDIAL, false)
        val slotMode = VikaCallManager.normalizeSlotMode(intent.getStringExtra(EXTRA_SLOT_MODE))
        activeSlotMode = slotMode
        val prepared = prepareIncomingState(this, scenario, explicitPhrase, clipId, isRedial)

        val notif = buildActiveServiceNotification(
            callerName = prepared.callerName,
            isRinging = true,
            isRedial = isRedial
        )
        // CRITICAL for Android 14/15: if startForeground throws ForegroundServiceStartNotAllowedException,
        // NEVER leave service alive without startForeground() (otherwise OS kills main thread with ForegroundServiceDidNotStartInTimeException).
        if (!startForegroundOrAbort(notif, includeMicrophone = false, sourceTag = "VikaCallService.handleStartIncoming")) {
            VikaCallManager.postBackgroundIncomingCallFallback(
                ctx = applicationContext,
                scenario = prepared.scenario,
                phrase = prepared.phraseText,
                clipId = prepared.clipId,
                isRedial = isRedial,
                slotMode = slotMode
            )
            stopSelf()
            return
        }

        val kg = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val needsLockscreenWake = (kg?.isKeyguardLocked == true) || (pm?.isInteractive == false)

        val launchedActivity = runCatching {
            val activityIntent = Intent(this, IncomingCallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                putExtra(EXTRA_SCENARIO, prepared.scenario)
                putExtra(EXTRA_PHRASE, prepared.phraseText.take(320))
                putExtra(EXTRA_CLIP_ID, prepared.clipId.take(64))
                putExtra(EXTRA_IS_REDIAL, isRedial)
                putExtra(EXTRA_SLOT_MODE, slotMode)
            }
            startActivity(activityIntent)
            true
        }.getOrDefault(false)

        if (!needsLockscreenWake && launchedActivity) {
            isCallScreenVisible = true
        }

        startRingtoneAndVibration()
        mainHandler.postDelayed(ringTimeoutRunnable, currentConfig.ringTimeoutSeconds * 1000L)

        val shouldUseAiGreeting = when (slotMode) {
            "offline_clip" -> false
            "ai" -> prepared.clipId.isEmpty()
            else -> currentConfig.ttsOnlineAiEnabled && prepared.clipId.isEmpty() && currentConfig.voiceOutputMode != "offline_only"
        }
        if (slotMode == "offline_clip" && prepared.clipId.isEmpty()) {
            val hasScenarioClip = VikaCallManager.listClips(this).any { it.category == prepared.scenario }
            if (!hasScenarioClip) {
                val scLabel = VikaCallManager.scenarioLabelRu(prepared.scenario)
                _uiState.value = _uiState.value.copy(
                    voiceEngineLabel = "🗣️ Android TTS (резерв)",
                    voiceStatusHint = "⚠️ Нет .ogg клипов для «$scLabel» — озвучка через Android TTS"
                )
            }
        }
        if (shouldUseAiGreeting) {
            val greetGen = ++preloadedGreetingGen
            greetingAiPending = true
            greetingDeliveredInCall = false
            waitingForAiGreetingOnActive = false
            val voiceModeSnap = VikaCallManager.normalizeVoiceOutputMode(currentConfig.voiceOutputMode)
            val voiceNameSnap = currentConfig.geminiTtsVoice
            val ttsModelModeSnap = currentConfig.geminiTtsModelMode
            val scenarioSnap = prepared.scenario
            val fallbackSnap = prepared.phraseText
            val forceAiSnap = slotMode == "ai"
            aiExecutor.execute {
                val aiRes = runCatching {
                    VikaCallManager.tryGenerateAiCallResult(
                        ctx = applicationContext,
                        scenario = scenarioSnap,
                        fallbackPhrase = fallbackSnap,
                        forceAiOverride = forceAiSnap
                    )
                }.getOrElse {
                    VikaCallManager.DialogueAiResult(ok = false, text = fallbackSnap, providerLabel = "Оффлайн", fellBackToOffline = true)
                }
                val finalLine = VikaCallManager.stripVocalTagsForDisplay(aiRes.text.ifBlank { fallbackSnap })
                val finalTtsLine = aiRes.ttsText.ifBlank { finalLine }
                val llmLabel = aiRes.providerLabel.ifBlank { "Оффлайн" }
                if (greetGen != preloadedGreetingGen) return@execute

                mainHandler.post {
                    if (greetGen != preloadedGreetingGen) return@post
                    greetingAiPending = false
                    val cur = _uiState.value
                    val isWaitingActive = cur.phase == CallPhase.ACTIVE && waitingForAiGreetingOnActive && !greetingDeliveredInCall
                    if (cur.phase == CallPhase.RINGING || isWaitingActive) {
                        activeLlmLabel = llmLabel
                        val nextTurns = if (isWaitingActive && cur.transcriptTurns.isNotEmpty()) {
                            val first = cur.transcriptTurns.first().copy(
                                text = finalLine,
                                badge = if (aiRes.fellBackToOffline) "Оффлайн" else "Старт · $llmLabel"
                            )
                            listOf(first) + cur.transcriptTurns.drop(1)
                        } else {
                            cur.transcriptTurns
                        }
                        _uiState.value = cur.copy(
                            phraseText = finalLine,
                            transcriptTurns = nextTurns,
                            activeLlmLabel = llmLabel,
                            voiceEngineLabel = if (aiRes.fellBackToOffline) "🔒 Оффлайн" else cur.voiceEngineLabel,
                            voiceStatusHint = if (aiRes.fellBackToOffline) {
                                if (aiRes.errorReason.isNotBlank()) "🔒 ${aiRes.errorReason} -> оффлайн-фраза" else "🔒 Оффлайн-фраза готова"
                            } else {
                                "🧠 Готово: $llmLabel"
                            }
                        )
                        if (isWaitingActive) {
                            waitingForAiGreetingOnActive = false
                            greetingDeliveredInCall = true
                            mainHandler.removeCallbacks(greetingWaitTimeoutRunnable)
                            speakViaCascade(
                                text = finalLine,
                                allowGeminiTts = currentConfig.voiceOutputMode == "gemini_first",
                                autoListenAfter = currentConfig.autoListenAfterReply,
                                ttsTextOverride = finalTtsLine
                            )
                        }
                    }
                }

                // Pre-synthesize Gemini TTS WAV only while the call is still ringing (avoid wasting TTS quota after answer).
                if (voiceModeSnap == "gemini_first" && !aiRes.fellBackToOffline && finalLine.isNotBlank() &&
                    greetGen == preloadedGreetingGen && _uiState.value.phase == CallPhase.RINGING
                ) {
                    val ttsRes = runCatching {
                        VikaCallManager.synthesizeGeminiTtsWav(
                            ctx = applicationContext,
                            text = finalTtsLine,
                            voiceName = voiceNameSnap,
                            ttsModelMode = ttsModelModeSnap,
                            scenario = scenarioSnap
                        )
                    }.getOrNull()
                    if (ttsRes != null && ttsRes.ok && ttsRes.wavFile != null) {
                        val wavFile = ttsRes.wavFile
                        val ttsBadge = VikaCallManager.formatGeminiTtsBadgeLabel(ttsRes.reason, voiceNameSnap)
                        mainHandler.post {
                            if (greetGen == preloadedGreetingGen && _uiState.value.phase == CallPhase.RINGING) {
                                val prev = preloadedGreetingWav
                                preloadedGreetingWav = wavFile
                                preloadedGreetingText = finalLine
                                preloadedGreetingEngine = "🧠 $ttsBadge · $llmLabel"
                                if (prev != null && prev != wavFile) {
                                    runCatching { prev.delete() }
                                }
                                _uiState.value = _uiState.value.copy(
                                    activeLlmLabel = llmLabel,
                                    voiceEngineLabel = "🔊 $ttsBadge",
                                    voiceStatusHint = "⚡ Голос готов · $llmLabel"
                                )
                            } else {
                                runCatching { wavFile.delete() }
                            }
                        }
                    } else if (ttsRes != null) {
                        mainHandler.post {
                            if (greetGen == preloadedGreetingGen && _uiState.value.phase == CallPhase.RINGING) {
                                _uiState.value = _uiState.value.copy(
                                    voiceStatusHint = "⚠️ Gemini TTS (${ttsRes.reason}) -> повтор при ответе"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun buildIncomingCallNotification(callerName: String, isRedial: Boolean): Notification {
        val st = _uiState.value
        return VikaCallManager.buildIncomingCallNotificationCompat(
            ctx = this,
            callerName = callerName,
            scenario = st.scenario,
            phrase = st.phraseText,
            clipId = st.clipId,
            isRedial = isRedial,
            quietForVisibleScreen = false,
            useAlertSoundChannel = false
        )
    }

    private fun buildOngoingCallNotification(callerName: String): Notification {
        val openIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val openPi = PendingIntent.getActivity(
            this, NOTIF_ID + 3, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hangupIntent = Intent(this, VikaCallService::class.java).apply { action = ACTION_HANGUP }
        val hangupPi = PendingIntent.getService(
            this, NOTIF_ID + 4, hangupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val callerPerson = Person.Builder().setName(callerName).setImportant(true).build()

        val lsPublic = CoachScheduler.loadConfig(this).lockscreenVisible
        val publicOngoing = NotificationCompat.Builder(this, CHANNEL_CALL_ID)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle("Голосовая линия")
            .setContentText("Разблокируйте экран")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()

        return NotificationCompat.Builder(this, CHANNEL_CALL_ID)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(callerName)
            .setContentText("Живой разговор · нажми чтобы открыть")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(if (lsPublic) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicOngoing)
            .setOngoing(true)
            .setContentIntent(openPi)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangupPi))
            .build()
    }

    internal fun buildActiveServiceNotification(
        callerName: String,
        isRinging: Boolean,
        isRedial: Boolean
    ): Notification {
        if (isCallScreenVisible) {
            return buildQuietForegroundCallNotification(callerName, isRinging)
        }
        return if (isRinging) {
            buildIncomingCallNotification(callerName, isRedial)
        } else {
            buildOngoingCallNotification(callerName)
        }
    }

    internal fun buildQuietForegroundCallNotification(callerName: String, isRinging: Boolean): Notification {
        val openIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val openPi = PendingIntent.getActivity(
            this, NOTIF_ID + 5, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val lsPublic = CoachScheduler.loadConfig(this).lockscreenVisible
        val publicQuiet = NotificationCompat.Builder(this, CHANNEL_CALL_QUIET_ID)
            .setSmallIcon(if (isRinging) android.R.drawable.sym_call_incoming else android.R.drawable.sym_call_outgoing)
            .setContentTitle("Вызов")
            .setContentText("Активный экран")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        return NotificationCompat.Builder(this, CHANNEL_CALL_QUIET_ID)
            .setSmallIcon(if (isRinging) android.R.drawable.sym_call_incoming else android.R.drawable.sym_call_outgoing)
            .setContentTitle(callerName)
            .setContentText(if (isRinging) "Входящий вызов открыт" else "Голосовая линия активна")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(if (lsPublic) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicQuiet)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setContentIntent(openPi)
            .build()
    }

    private fun handleAnswer() {
        val st = _uiState.value
        if (st.phase == CallPhase.ACTIVE) return
        stopRingtoneAndVibration()
        mainHandler.removeCallbacks(ringTimeoutRunnable)
        VikaCallManager.cancelRedial(this)

        val freshCfg = VikaCallManager.loadConfig(this)
        currentConfig = freshCfg
        val mode = VikaCallManager.normalizeAfterGreetingMode(freshCfg.afterGreetingMode)
        val llmSnap = activeLlmLabel.takeIf { it.isNotBlank() }
        val openBadge = when {
            st.clipId.isNotEmpty() -> "🎵 ${VikaCallManager.prettifyClipTitle(st.clipTitle)}"
            llmSnap != null -> "Старт · $llmSnap"
            else -> "Старт звонка"
        }
        val openTurn = VikaCallManager.DialogueTurn(
            role = "assistant",
            text = st.phraseText,
            badge = openBadge
        )
        val autoVideo = st.isVideoMode || mode == "photo" || VikaCallManager.hasAnyCallVideo(this)
        val (accLive, accListed) = TankAccessibilityService.refreshStatus(this)
        consecutiveEmptySttRetries = 0
        _uiState.value = st.copy(
            phase = CallPhase.ACTIVE,
            isSpeakerOn = true,
            autoListenEnabled = true,
            liveDialogueEnabled = true,
            isVideoMode = autoVideo,
            afterGreetingMode = mode,
            mouthX = VikaCallManager.clampMouthX(freshCfg.mouthX),
            mouthY = VikaCallManager.clampMouthY(freshCfg.mouthY),
            activeLlmLabel = llmSnap ?: st.activeLlmLabel,
            accessibilityConnected = accLive,
            accessibilityListedInSettings = accListed,
            startedAtMs = System.currentTimeMillis(),
            elapsedSec = 0,
            transcriptTurns = listOf(openTurn)
        )
        mainHandler.postDelayed(callTickerRunnable, 1000L)

        val ongoingNotif = buildActiveServiceNotification(
            callerName = st.callerName,
            isRinging = false,
            isRedial = st.isRedial
        )
        val targetId = activeForegroundNotifId()
        runCatching {
            ServiceCompat.startForeground(this, targetId, ongoingNotif, resolveForegroundTypeMask(includeMicrophone = false))
            if (targetId == QUIET_NOTIF_ID) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIF_ID)
            }
        }.onFailure { err ->
            TankCrashLogger.recordNonFatal(applicationContext, "VikaCallService.handleAnswer", err)
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(targetId, ongoingNotif)
            }
        }
        requestCallAudioFocus()
        registerCallAudioCallbacks()
        applySpeakerRouting(_uiState.value.isSpeakerOn)

        val preWav = preloadedGreetingWav
        val preText = preloadedGreetingText
        val preEngine = preloadedGreetingEngine
        val usePreloadedWav = preWav != null && preWav.exists() && preWav.length() > 44L && preText == st.phraseText
        val stillWaitingAi = !usePreloadedWav && st.clipId.isEmpty() && greetingAiPending
        if (!stillWaitingAi) {
            // Only invalidate ring-time generation when we are NOT waiting for its AI text to arrive!
            preloadedGreetingGen++
        }
        if (usePreloadedWav) {
            clearPreloadedGreetingWav(deleteFile = false)
        } else {
            clearPreloadedGreetingWav(deleteFile = true)
        }

        val answerGen = voiceMediaGen
        val clipFile = if (st.clipId.isNotEmpty()) VikaCallManager.resolveClipFile(this, st.clipId) else null
        val preWavToPlay = if (usePreloadedWav) preWav else null
        val launchGreetingAudio: () -> Unit = {
            if (voiceMediaGen == answerGen && _uiState.value.phase == CallPhase.ACTIVE) {
                when {
                    clipFile != null -> {
                        greetingDeliveredInCall = true
                        playAudioFile(
                            clipFile,
                            label = "🎵 Голосовая запись",
                            deleteWhenDone = false,
                            autoListenAfter = true
                        )
                    }
                    preWavToPlay != null -> {
                        greetingDeliveredInCall = true
                        playAudioFile(
                            preWavToPlay,
                            label = preEngine.ifBlank { "🧠 Gemini TTS (${currentConfig.geminiTtsVoice})" },
                            deleteWhenDone = true,
                            autoListenAfter = true
                        )
                    }
                    stillWaitingAi && greetingAiPending -> {
                        // Hold briefly so quick answer (2-3s) receives the live NVIDIA/Cloudflare line instead of canned offline fallback.
                        waitingForAiGreetingOnActive = true
                        _uiState.value = _uiState.value.copy(
                            voiceStatusHint = "🧠 Вика на связи, жду живую фразу от модели..."
                        )
                        mainHandler.removeCallbacks(greetingWaitTimeoutRunnable)
                        mainHandler.postDelayed(greetingWaitTimeoutRunnable, 6_500L)
                    }
                    else -> {
                        greetingDeliveredInCall = true
                        val forceOfflineTts = activeSlotMode == "offline_clip"
                        speakViaCascade(
                            text = st.phraseText,
                            allowGeminiTts = !forceOfflineTts && currentConfig.voiceOutputMode == "gemini_first",
                            autoListenAfter = true
                        )
                    }
                }
            } else if (preWavToPlay != null) {
                runCatching { preWavToPlay.delete() }
            }
        }
        // Brief settle delay lets HyperOS/MTK finish routing ringtone -> active audio mode without clipping first syllable.
        mainHandler.postDelayed(launchGreetingAudio, 150L)
    }

    private fun handleDecline() {
        val st = _uiState.value
        stopAllMediaAndTimers()
        val scheduledAt = if (currentConfig.redialOnDeclineMinutes > 0) {
            VikaCallManager.scheduleFiveMinuteRedial(this, st.scenario, st.phraseText, st.clipId)
        } else 0L
        if (scheduledAt > 0L) {
            CoachScheduler.postCoachNotification(
                ctx = this,
                notifId = MISSED_NOTIF_ID,
                title = "📞 Перезвон через ${currentConfig.redialOnDeclineMinutes} мин",
                body = "Я не отстану, пока не закроешь шаг! Повторный звонок уже заряжен на таймер.",
                lockscreenVisible = CoachScheduler.loadConfig(this).lockscreenVisible,
                inboxSender = "Вика · Звонок",
                inboxBadge = "🔁 Перезвон через ${currentConfig.redialOnDeclineMinutes}м"
            )
        }
        _uiState.value = st.copy(phase = CallPhase.ENDED, isSpeakingOrPlaying = false, isListening = false, isThinking = false)
        stopSelfClean()
    }

    private fun handleMissedTimeout() {
        val st = _uiState.value
        if (st.phase != CallPhase.RINGING) return
        stopAllMediaAndTimers()
        val scheduledAt = if (currentConfig.redialOnDeclineMinutes > 0) {
            VikaCallManager.scheduleFiveMinuteRedial(this, st.scenario, st.phraseText, st.clipId)
        } else 0L
        if (scheduledAt > 0L) {
            CoachScheduler.postCoachNotification(
                ctx = this,
                notifId = MISSED_NOTIF_ID,
                title = CoachScheduler.compactNotificationTitle("📞 Пропущенный: ${st.callerName}", 30),
                body = "Не дождалась ответа — перезвоню через ${currentConfig.redialOnDeclineMinutes} минут!",
                lockscreenVisible = CoachScheduler.loadConfig(this).lockscreenVisible,
                inboxSender = "Вика · Звонок",
                inboxBadge = "📵 Пропущенный -> перезвон ${currentConfig.redialOnDeclineMinutes}м"
            )
        }
        _uiState.value = st.copy(phase = CallPhase.ENDED, isSpeakingOrPlaying = false, isListening = false, isThinking = false)
        stopSelfClean()
    }

    private fun commitTranscriptIfUseful() {
        if (transcriptCommitted) return
        val st = _uiState.value
        if (st.transcriptTurns.any { it.role == "user" } || st.transcriptTurns.size >= 2) {
            transcriptCommitted = true
            VikaCallManager.commitCallTranscriptToChat(
                ctx = applicationContext,
                callerName = st.callerName,
                scenario = st.scenario,
                turns = st.transcriptTurns,
                durationSec = st.elapsedSec
            )
        }
    }

    private fun handleHangup() {
        commitTranscriptIfUseful()
        stopAllMediaAndTimers()
        _uiState.value = _uiState.value.copy(
            phase = CallPhase.ENDED,
            isSpeakingOrPlaying = false,
            isListening = false,
            isThinking = false
        )
        stopSelfClean()
    }

    private fun replayCurrentAudio() {
        val st = _uiState.value
        if (st.phase != CallPhase.ACTIVE) return
        cancelPendingGreetingWait(markDelivered = true)
        val clipFile = if (st.clipId.isNotEmpty()) VikaCallManager.resolveClipFile(this, st.clipId) else null
        if (clipFile != null) {
            playAudioFile(clipFile, label = "🎵 Голосовая запись", deleteWhenDone = false, autoListenAfter = false)
        } else {
            speakViaCascade(st.phraseText, allowGeminiTts = currentConfig.voiceOutputMode == "gemini_first", autoListenAfter = false)
        }
    }

    private fun playNextClipOrPhrase() {
        val st = _uiState.value
        if (st.phase != CallPhase.ACTIVE) return
        cancelPendingGreetingWait(markDelivered = true)
        val nextClip = if (currentConfig.preferVoiceClips) {
            VikaCallManager.pickNextClip(this, st.scenario, avoidClipId = st.clipId)
        } else null
        val nextPhrase = VikaCallManager.buildOfflinePhrase(this, st.scenario, forceNext = true)

        if (nextClip != null && nextClip.id != st.clipId) {
            val clipFile = VikaCallManager.resolveClipFile(this, nextClip.id)
            if (clipFile != null) {
                _uiState.value = st.copy(
                    clipId = nextClip.id,
                    clipTitle = VikaCallManager.prettifyClipTitle(nextClip.displayName),
                    phraseText = nextPhrase,
                    playbackMode = "CLIP",
                    voiceEngineLabel = "🎵 Голосовая запись",
                    voiceStatusHint = ""
                )
                playAudioFile(clipFile, label = "🎵 Голосовая запись", deleteWhenDone = false, autoListenAfter = st.autoListenEnabled)
                return
            }
        }
        _uiState.value = st.copy(
            clipId = "",
            clipTitle = "",
            phraseText = nextPhrase,
            playbackMode = "TTS",
            voiceStatusHint = ""
        )
        speakViaCascade(nextPhrase, allowGeminiTts = currentConfig.voiceOutputMode == "gemini_first", autoListenAfter = st.autoListenEnabled)
    }

    private fun toggleMute() {
        val nextMuted = !_uiState.value.isMuted
        _uiState.value = _uiState.value.copy(isMuted = nextMuted)
        val vol = if (nextMuted) 0f else 1f
        runCatching { voicePlayer?.setVolume(vol, vol) }
        if (nextMuted) {
            shouldAutoListenAfterSpeech = false
            mainHandler.removeCallbacks(autoListenRunnable)
            runCatching { tts?.stop() }
        }
    }

    private fun toggleSpeaker() {
        val nextSpeaker = !_uiState.value.isSpeakerOn
        _uiState.value = _uiState.value.copy(isSpeakerOn = nextSpeaker)
        applySpeakerRouting(nextSpeaker)
    }

    private fun handleLogWater250() {
        val st = _uiState.value
        val newTotal = WaterSyncBus.enqueueFromSource(applicationContext, 250, "vika_call", slot = 0)
        val sips = WaterSyncBus.mlToSips(250)
        val msg = if (newTotal > 0) {
            "💧 +$sips ${WaterSyncBus.sipWordRu(sips)} записано (всего: $newTotal мл)"
        } else {
            "💧 +$sips ${WaterSyncBus.sipWordRu(sips)} (выбери Основной слот)"
        }
        _uiState.value = st.copy(voiceStatusHint = msg)
    }

    private fun toggleAutoListen() {
        val cur = _uiState.value
        val next = !cur.autoListenEnabled
        _uiState.value = cur.copy(
            autoListenEnabled = next,
            voiceStatusHint = if (next) "🎙️ Авто-микрофон после ответа: ВКЛ" else "⏸ Авто-микрофон выкл (жми кнопку вручную)"
        )
        if (!next) {
            mainHandler.removeCallbacks(autoListenRunnable)
        }
    }

    private fun requestCallAudioFocus(): Boolean {
        return runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val useMediaAttrs = _uiState.value.isSpeakerOn
            val attrs = AudioAttributes.Builder()
                .setUsage(if (useMediaAttrs) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(audioFocusListener, mainHandler)
                    .build()
                    .also { audioFocusRequest = it }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    if (useMediaAttrs) AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
            audioFocusGranted = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            audioFocusGranted
        }.getOrDefault(false)
    }

    private fun abandonCallAudioFocus() {
        lastSelfFocusAbandonMs = SystemClock.elapsedRealtime()
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        }
        audioFocusGranted = false
    }

    private fun registerCallAudioCallbacks() {
        if (!noisyReceiverRegistered) {
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    becomingNoisyReceiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                noisyReceiverRegistered = true
            }
        }
        if (!audioDeviceCallbackRegistered) {
            runCatching {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
                audioDeviceCallbackRegistered = true
            }
        }
    }

    private fun unregisterCallAudioCallbacks() {
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        if (audioDeviceCallbackRegistered) {
            runCatching {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.unregisterAudioDeviceCallback(audioDeviceCallback)
            }
            audioDeviceCallbackRegistered = false
        }
    }

    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val desiredMode = resolveDesiredAudioMode(speakerOn)
            am.mode = desiredMode
            if (speakerOn) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                } else {
                    @Suppress("DEPRECATION")
                    am.isBluetoothScoOn = false
                    @Suppress("DEPRECATION")
                    am.stopBluetoothSco()
                }
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = true
                return@runCatching
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = am.availableCommunicationDevices
                val targetDevice = devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                } ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (targetDevice != null) {
                    am.setCommunicationDevice(targetDevice)
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                val hasBtSco = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                val hasWiredOrUsb = outputs.any {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                @Suppress("DEPRECATION")
                if (hasBtSco && !hasWiredOrUsb) {
                    am.startBluetoothSco()
                    am.isBluetoothScoOn = true
                } else {
                    am.isBluetoothScoOn = false
                    am.stopBluetoothSco()
                }
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
        }
    }

    internal fun tryUpgradeForegroundForMicrophone(notif: Notification): Boolean {
        if (!hasRecordAudioPermission()) return false
        if (testForceMicForegroundFail) {
            TankCrashLogger.recordNonFatal(
                applicationContext,
                "VikaCallService.startListeningFlow",
                SecurityException("Forced test microphone FGS upgrade denial")
            )
            return false
        }
        return try {
            val mask = resolveForegroundTypeMask(includeMicrophone = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                (mask and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) == 0
            ) {
                return false
            }
            val targetId = activeForegroundNotifId()
            ServiceCompat.startForeground(this, targetId, notif, mask)
            true
        } catch (err: Throwable) {
            TankCrashLogger.recordNonFatal(applicationContext, "VikaCallService.startListeningFlow", err)
            false
        }
    }

    // --- LEVEL 2: MULTI-ENGINE STT (Android SpeechRecognizer + Gemini Transcribe + Groq Whisper) ---

    internal fun startListeningFlow() {
        val st = _uiState.value
        if (st.phase != CallPhase.ACTIVE || st.isThinking) return
        cancelPendingGreetingWait(markDelivered = true)
        val hasPerm = hasRecordAudioPermission()
        if (!hasPerm) {
            _uiState.value = st.copy(
                isListening = false,
                micLevel = 0f,
                voiceStatusHint = "⚠️ Нужен доступ к микрофону для диалога"
            )
            return
        }
        // P0-5: Mandatory fail-closed gate for microphone-FGS upgrade on Android 14/15
        val micUpgradeNotif = buildActiveServiceNotification(
            callerName = st.callerName,
            isRinging = false,
            isRedial = st.isRedial
        )
        val fgsPromoted = tryUpgradeForegroundForMicrophone(micUpgradeNotif)
        if (!canProceedWithMicrophoneCapture(hasPerm, fgsPromoted)) {
            _uiState.value = _uiState.value.copy(
                isListening = false,
                isThinking = false,
                micLevel = 0f,
                partialTranscript = "",
                micFgsBlockedTextFallback = true,
                voiceStatusHint = "🚫 ОС запретила микрофон в фоне — включён текстовый ввод ниже"
            )
            return
        }
        if (_uiState.value.micFgsBlockedTextFallback || _uiState.value.micSilencedByOs) {
            _uiState.value = _uiState.value.copy(
                micFgsBlockedTextFallback = false,
                micSilencedByOs = false
            )
        }

        mainHandler.removeCallbacks(autoListenRunnable)
        stopVoicePlaybackOnly()
        stopListeningInternal()
        applySpeakerRouting(_uiState.value.isSpeakerOn)

        val mode = VikaCallManager.normalizeSttMode(currentConfig.sttMode)
        val hasGeminiStt = VikaCallManager.findGoogleKeysForTts(this).isNotEmpty()
        val hasGroq = VikaCallManager.findGroqKeysForWhisper(this).isNotEmpty()
        val hasAndroidStt = runCatching { SpeechRecognizer.isRecognitionAvailable(applicationContext) }.getOrDefault(false)

        when {
            mode == "gemini" && hasGeminiStt -> startPcmCloudSttRecorder(engine = "gemini", allowGroqFallback = hasGroq, allowAndroidFallback = hasAndroidStt)
            mode == "gemini" && hasAndroidStt -> {
                _uiState.value = _uiState.value.copy(voiceStatusHint = "🎙️ Использую встроенный Android STT")
                startAndroidSpeechRecognizer(fallbackCloudEngine = if (hasGroq) "whisper" else "")
            }
            mode == "whisper" && hasGroq -> startPcmCloudSttRecorder(engine = "whisper", allowGroqFallback = false, allowAndroidFallback = hasAndroidStt)
            mode == "whisper" && hasGeminiStt -> {
                _uiState.value = _uiState.value.copy(voiceStatusHint = "🎙️ Whisper недоступен — слушаю через Gemini Transcribe")
                startPcmCloudSttRecorder(engine = "gemini", allowGroqFallback = false, allowAndroidFallback = hasAndroidStt)
            }
            mode == "whisper" && hasAndroidStt -> {
                _uiState.value = _uiState.value.copy(voiceStatusHint = "🎙️ Слушаю через встроенный Android STT")
                startAndroidSpeechRecognizer(fallbackCloudEngine = "")
            }
            mode == "android" && hasAndroidStt -> startAndroidSpeechRecognizer(fallbackCloudEngine = "")
            hasAndroidStt -> {
                val cloudFb = when {
                    hasGeminiStt -> "gemini"
                    hasGroq -> "whisper"
                    else -> ""
                }
                startAndroidSpeechRecognizer(fallbackCloudEngine = cloudFb)
            }
            hasGeminiStt -> startPcmCloudSttRecorder(engine = "gemini", allowGroqFallback = hasGroq, allowAndroidFallback = false)
            hasGroq -> startPcmCloudSttRecorder(engine = "whisper", allowGroqFallback = false, allowAndroidFallback = false)
            else -> {
                _uiState.value = _uiState.value.copy(
                    isListening = false,
                    voiceStatusHint = "⚠️ Распознавание речи недоступно — используй быстрые ответы ниже"
                )
            }
        }
    }

    private fun isAnyRecordingSilencedByOs(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.activeRecordingConfigurations.any { it.isClientSilenced }
        }.getOrDefault(false)
    }

    private fun startAndroidSpeechRecognizer(fallbackCloudEngine: String) {
        mainHandler.post {
            if (_uiState.value.phase != CallPhase.ACTIVE) return@post
            try {
                // Release our own playback AudioFocus before starting system STT so Google Voice Search does not get audio clash
                abandonCallAudioFocus()
                val sr = SpeechRecognizer.createSpeechRecognizer(applicationContext)
                speechRecognizer = sr
                _uiState.value = _uiState.value.copy(
                    isListening = true,
                    partialTranscript = "",
                    activeSttLabel = "🎤 Android STT",
                    voiceStatusHint = "Слушаю тебя, Саня... (говори сейчас)",
                    micLevel = 0.25f
                )

                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _uiState.value = _uiState.value.copy(isListening = true, micLevel = 0.35f)
                    }

                    override fun onBeginningOfSpeech() {
                        consecutiveEmptySttRetries = 0
                        _uiState.value = _uiState.value.copy(micLevel = 0.65f)
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0.1f, 1.0f)
                        _uiState.value = _uiState.value.copy(micLevel = norm)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        _uiState.value = _uiState.value.copy(isListening = false, micLevel = 0f)
                    }

                    override fun onError(error: Int) {
                        val osSilencedNow = isAnyRecordingSilencedByOs()
                        destroySpeechRecognizerOnly()
                        val st = _uiState.value
                        if (st.phase != CallPhase.ACTIVE) return
                        if (osSilencedNow || error == SpeechRecognizer.ERROR_AUDIO) {
                            val (accLive, accListed) = TankAccessibilityService.refreshStatus(applicationContext)
                            if (osSilencedNow || !accLive) {
                                _uiState.value = st.copy(
                                    isListening = false,
                                    micLevel = 0f,
                                    partialTranscript = "",
                                    micSilencedByOs = true,
                                    micFgsBlockedTextFallback = true,
                                    accessibilityConnected = accLive,
                                    accessibilityListedInSettings = accListed,
                                    voiceStatusHint = "🔇 HyperOS заглушил микрофон (Audio #$error) — включи Спец. сервис ниже или пиши текстом"
                                )
                                return
                            }
                        }
                        val shouldTryCloud = fallbackCloudEngine.isNotEmpty() && (
                            error == SpeechRecognizer.ERROR_NETWORK ||
                                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_SERVER ||
                                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                                error == SpeechRecognizer.ERROR_CLIENT
                            )
                        if (shouldTryCloud) {
                            val label = if (fallbackCloudEngine == "gemini") "Gemini Transcribe" else "Groq Whisper"
                            _uiState.value = st.copy(
                                isListening = false,
                                micLevel = 0f,
                                voiceStatusHint = "🔄 Переключаю микрофон на $label..."
                            )
                            startPcmCloudSttRecorder(
                                engine = fallbackCloudEngine,
                                allowGroqFallback = (fallbackCloudEngine == "gemini" && VikaCallManager.findGroqKeysForWhisper(applicationContext).isNotEmpty()),
                                allowAndroidFallback = false
                            )
                        } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            scheduleAutoListenRearmIfNeeded("🎙️ Слушаю — говори (тапни по Вике, чтобы перебить)")
                        } else {
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                    "Нет права RECORD_AUDIO — разреши микрофон"
                                else -> "Сбой Android STT (#$error) — тапни по Вике"
                            }
                            _uiState.value = st.copy(isListening = false, micLevel = 0f, partialTranscript = "", voiceStatusHint = msg)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty()
                        destroySpeechRecognizerOnly()
                        if (text.isNotEmpty()) {
                            val sinceEnd = SystemClock.elapsedRealtime() - lastVikaSpeechEndedElapsedMs
                            when {
                                isEchoOfLastSpokenText(text, lastVikaSpokenText, sinceEnd) -> {
                                    scheduleAutoListenRearmIfNeeded("🔇 Эхо отфильтровано — слушаю дальше...")
                                }
                                VikaCallManager.isLikelyNoiseOrGarbageTranscript(text, heardSpeech = true) -> {
                                    scheduleAutoListenRearmIfNeeded("🎙️ Не расслышала — скажи громче")
                                }
                                else -> {
                                    consecutiveEmptySttRetries = 0
                                    lastSttElapsedMs = 0L
                                    submitUserUtterance(text, viaLabel = "🎤 Android STT")
                                }
                            }
                        } else {
                            scheduleAutoListenRearmIfNeeded("🎙️ Слушаю тебя — говори...")
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val part = list?.firstOrNull()?.trim().orEmpty()
                        if (part.isNotEmpty()) {
                            _uiState.value = _uiState.value.copy(partialTranscript = part)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val savedLoc = SystemPrefsMigrator.prefs(this, "ui_locale_state", "TankUiLocale")
                    .getString("speech_locale", "ru-RU")?.takeIf { it.isNotBlank() } ?: "ru-RU"
                val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, savedLoc)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, savedLoc)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                sr.startListening(recIntent)
            } catch (t: Throwable) {
                destroySpeechRecognizerOnly()
                if (fallbackCloudEngine.isNotEmpty()) {
                    startPcmCloudSttRecorder(engine = fallbackCloudEngine, allowGroqFallback = false, allowAndroidFallback = false)
                } else {
                    _uiState.value = _uiState.value.copy(
                        isListening = false,
                        micLevel = 0f,
                        voiceStatusHint = "Ошибка микрофона: ${t.message ?: "unknown"}"
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startPcmCloudSttRecorder(
        engine: String = "whisper",
        allowGroqFallback: Boolean = false,
        allowAndroidFallback: Boolean = false
    ) {
        if (!hasRecordAudioPermission()) return
        if (isWhisperRecording.getAndSet(true)) return
        abandonCallAudioFocus()

        val isGeminiEngine = engine == "gemini"
        val engineTitle = if (isGeminiEngine) "🧠 Gemini Transcribe" else "🎙️ Groq Whisper"
        _uiState.value = _uiState.value.copy(
            isListening = true,
            partialTranscript = "",
            activeSttLabel = engineTitle,
            voiceStatusHint = "Запись речи для $engineTitle... (говори или жми ⏹)",
            micLevel = 0.2f
        )

        micExecutor.execute {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)
            var recorder: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            var wavFile: File? = null
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val osSilencedFlag = AtomicBoolean(false)
            var recordingCallback: AudioManager.AudioRecordingCallback? = null
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && am != null) {
                    val cb = object : AudioManager.AudioRecordingCallback() {
                        override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>?) {
                            if (configs?.any { it.isClientSilenced } == true) {
                                osSilencedFlag.set(true)
                            }
                        }
                    }
                    recordingCallback = cb
                    runCatching { am.registerAudioRecordingCallback(cb, mainHandler) }
                }

                val preferredSource = if (_uiState.value.isSpeakerOn) {
                    MediaRecorder.AudioSource.MIC
                } else {
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION
                }
                recorder = AudioRecord(
                    preferredSource,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { recorder.release() }
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    isWhisperRecording.set(false)
                    mainHandler.post {
                        _uiState.value = _uiState.value.copy(
                            isListening = false,
                            micLevel = 0f,
                            voiceStatusHint = "Не удалось открыть микрофон на этом устройстве"
                        )
                    }
                    return@execute
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = runCatching {
                        AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = runCatching {
                        NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                    }.getOrNull()
                }

                val maxSamples = sampleRate * 16 // up to 16 seconds per turn
                val captured = ShortArray(maxSamples)
                var totalRead = 0
                val chunk = ShortArray(minOf(1024, minBuf / 2).coerceAtLeast(320))
                var heardSpeech = false
                var silentSamples = 0
                var maxPeakAbs = 0
                val maxTrailingSilenceSamples = (sampleRate * 0.95).toInt()
                var uiStep = 0

                recorder.startRecording()
                if (isAnyRecordingSilencedByOs()) {
                    osSilencedFlag.set(true)
                }
                while (isWhisperRecording.get() && totalRead < maxSamples && _uiState.value.phase == CallPhase.ACTIVE) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val copyLen = minOf(read, maxSamples - totalRead)
                        System.arraycopy(chunk, 0, captured, totalRead, copyLen)
                        totalRead += copyLen

                        var sumAbs = 0L
                        for (i in 0 until copyLen) {
                            val a = abs(chunk[i].toInt())
                            sumAbs += a
                            if (a > maxPeakAbs) maxPeakAbs = a
                        }
                        val avgAmp = sumAbs / copyLen.coerceAtLeast(1)
                        val level = (avgAmp / 4000f).coerceIn(0.08f, 1.0f)
                        if (avgAmp > 450L) {
                            heardSpeech = true
                            silentSamples = 0
                        } else if (heardSpeech) {
                            silentSamples += copyLen
                        }
                        if ((++uiStep % 4) == 0) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isAnyRecordingSilencedByOs()) {
                                osSilencedFlag.set(true)
                            }
                            mainHandler.post {
                                if (isWhisperRecording.get()) {
                                    _uiState.value = _uiState.value.copy(micLevel = level)
                                }
                            }
                        }
                        if (osSilencedFlag.get()) {
                            break
                        }
                        if (heardSpeech && totalRead > sampleRate && silentSamples >= maxTrailingSilenceSamples) {
                            break
                        }
                    } else if (read < 0) {
                        break
                    }
                }
                isWhisperRecording.set(false)
                runCatching { recorder.stop() }

                if (isZeroPcmOrSilenced(totalRead, sampleRate, maxPeakAbs, osSilencedFlag.get())) {
                    mainHandler.post {
                        val (accLive, accListed) = TankAccessibilityService.refreshStatus(applicationContext)
                        _uiState.value = _uiState.value.copy(
                            isListening = false,
                            micLevel = 0f,
                            micSilencedByOs = true,
                            micFgsBlockedTextFallback = true,
                            accessibilityConnected = accLive,
                            accessibilityListedInSettings = accListed,
                            voiceStatusHint = "🔇 HyperOS заглушил микрофон (нулевой PCM / isClientSilenced) — включи Спец. сервис ниже или пиши текстом"
                        )
                    }
                    return@execute
                }

                if (!heardSpeech || totalRead < sampleRate / 4 || _uiState.value.phase != CallPhase.ACTIVE) {
                    mainHandler.post {
                        _uiState.value = _uiState.value.copy(
                            isListening = false,
                            micLevel = 0f,
                            voiceStatusHint = "Слишком тихо или коротко — нажми 🎙️ ещё раз"
                        )
                    }
                    return@execute
                }

                mainHandler.post {
                    _uiState.value = _uiState.value.copy(
                        isListening = false,
                        isThinking = true,
                        micLevel = 0f,
                        partialTranscript = if (isGeminiEngine) "Расшифровываю голос через Gemini..." else "Расшифровываю голос через Whisper..."
                    )
                }
                wavFile = File(cacheDir, "vika_stt_${System.currentTimeMillis()}.wav")
                currentTempWavFile = wavFile
                VikaCallManager.pcmShortsToWavFile(captured, totalRead, sampleRate, wavFile)

                var usedLabel = if (isGeminiEngine) "🧠 Gemini STT" else "🎙️ Whisper"
                val sttStartedElapsed = SystemClock.elapsedRealtime()
                var sttRes = if (isGeminiEngine) {
                    VikaCallManager.transcribeAudioWithGemini(applicationContext, wavFile)
                } else {
                    VikaCallManager.transcribeAudioWithGroqWhisper(applicationContext, wavFile)
                }
                var sttTotalElapsedMs = SystemClock.elapsedRealtime() - sttStartedElapsed
                if (!sttRes.ok && isGeminiEngine && allowGroqFallback && sttTotalElapsedMs < 5_200L) {
                    val groqFb = VikaCallManager.transcribeAudioWithGroqWhisper(applicationContext, wavFile)
                    sttTotalElapsedMs = SystemClock.elapsedRealtime() - sttStartedElapsed
                    if (groqFb.ok) {
                        sttRes = groqFb
                        usedLabel = "🎙️ Whisper"
                    }
                }
                val capturedSttMs = sttTotalElapsedMs.coerceAtLeast(0L)

                mainHandler.post {
                    if (sttRes.ok && sttRes.text.isNotBlank()) {
                        val sinceEnd = SystemClock.elapsedRealtime() - lastVikaSpeechEndedElapsedMs
                        when {
                            isEchoOfLastSpokenText(sttRes.text, lastVikaSpokenText, sinceEnd) -> {
                                _uiState.value = _uiState.value.copy(
                                    isThinking = false,
                                    partialTranscript = "",
                                    voiceStatusHint = "🔇 Эхо своей же речи отфильтровано — скажи ещё раз"
                                )
                            }
                            VikaCallManager.isLikelyNoiseOrGarbageTranscript(sttRes.text, heardSpeech = heardSpeech) -> {
                                _uiState.value = _uiState.value.copy(
                                    isThinking = false,
                                    partialTranscript = "",
                                    voiceStatusHint = "Не расслышала — скажи чуть громче"
                                )
                            }
                            else -> {
                                lastSttElapsedMs = capturedSttMs
                                submitUserUtterance(sttRes.text, viaLabel = usedLabel)
                            }
                        }
                    } else if (allowAndroidFallback && _uiState.value.phase == CallPhase.ACTIVE) {
                        _uiState.value = _uiState.value.copy(
                            isThinking = false,
                            partialTranscript = "",
                            voiceStatusHint = "🎙️ Облачный STT недоступен — переключила на Android STT"
                        )
                        startAndroidSpeechRecognizer(fallbackCloudEngine = "")
                    } else {
                        _uiState.value = _uiState.value.copy(
                            isThinking = false,
                            partialTranscript = "",
                            voiceStatusHint = when (sttRes.errorReason) {
                                "no_google_key", "no_groq_key" -> "Нужен API-ключ для выбранного облачного STT или выбери Android STT"
                                "gemini_stt_429", "whisper_429" -> "Лимит облачного STT (429) — выбери Android STT или подожди"
                                else -> "Не удалось разобрать речь (${sttRes.errorReason})"
                            }
                        )
                    }
                }
            } catch (t: Throwable) {
                isWhisperRecording.set(false)
                TankCrashLogger.recordNonFatal(applicationContext, "VikaCallService.sttRecorder", t)
                mainHandler.post {
                    _uiState.value = _uiState.value.copy(
                        isListening = false,
                        isThinking = false,
                        micLevel = 0f,
                        voiceStatusHint = "Сбой записи: ${t.message ?: "error"}"
                    )
                }
            } finally {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && recordingCallback != null && am != null) {
                    runCatching { am.unregisterAudioRecordingCallback(recordingCallback) }
                }
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { recorder?.release() }
                runCatching { wavFile?.delete() }
                currentTempWavFile = null
            }
        }
    }

    private fun stopListeningAndFinalizeWhisper() {
        if (isWhisperRecording.get()) {
            isWhisperRecording.set(false) // triggers Whisper loop exit & upload
            return
        }
        val cur = _uiState.value
        val sr = speechRecognizer
        if (sr != null) {
            mainHandler.post { runCatching { sr.stopListening() } }
        } else if (cur.isListening) {
            _uiState.value = cur.copy(isListening = false, micLevel = 0f)
        }
    }

    private fun destroySpeechRecognizerOnly() {
        val cleanup = {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post { cleanup() }
        }
    }

    internal fun handleBargeIn() {
        val st = _uiState.value
        if (st.phase != CallPhase.ACTIVE || st.isThinking) return
        consecutiveEmptySttRetries = 0
        mainHandler.removeCallbacks(autoListenRunnable)
        if (st.isListening) {
            stopListeningAndFinalizeWhisper()
            return
        }
        stopVoicePlaybackOnly()
        startListeningFlow()
    }

    private fun scheduleAutoListenRearmIfNeeded(activeHint: String) {
        val cur = _uiState.value
        if (cur.phase != CallPhase.ACTIVE || cur.isThinking || cur.isSpeakingOrPlaying || cur.isMuted || cur.micSilencedByOs || cur.micFgsBlockedTextFallback) {
            _uiState.value = cur.copy(isListening = false, micLevel = 0f, partialTranscript = "")
            return
        }
        consecutiveEmptySttRetries++
        if (consecutiveEmptySttRetries <= 4 && cur.autoListenEnabled && hasRecordAudioPermission()) {
            _uiState.value = cur.copy(
                isListening = false,
                micLevel = 0f,
                partialTranscript = "",
                voiceStatusHint = activeHint
            )
            mainHandler.removeCallbacks(autoListenRunnable)
            mainHandler.postDelayed(autoListenRunnable, 550L)
        } else {
            _uiState.value = cur.copy(
                isListening = false,
                micLevel = 0f,
                partialTranscript = "",
                voiceStatusHint = "🎙️ Тишина — тапни по Вике, чтобы заговорить"
            )
        }
    }

    private fun stopListeningInternal() {
        isWhisperRecording.set(false)
        destroySpeechRecognizerOnly()
        _uiState.value = _uiState.value.copy(isListening = false, micLevel = 0f)
    }

    // --- LEVEL 2: AI DIALOGUE BRAIN + 3-TIER VOICE CASCADE ---

    private fun submitUserUtterance(rawText: String, viaLabel: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _uiState.value.phase != CallPhase.ACTIVE) return
        consecutiveEmptySttRetries = 0
        cancelPendingGreetingWait(markDelivered = true)

        val stBefore = _uiState.value
        val userTurn = VikaCallManager.DialogueTurn(role = "user", text = text, badge = viaLabel)
        val updatedHistory = stBefore.transcriptTurns + userTurn
        _uiState.value = stBefore.copy(
            isListening = false,
            isThinking = true,
            micLevel = 0f,
            partialTranscript = "",
            activeSttLabel = viaLabel,
            voiceStatusHint = "Вика думает...",
            transcriptTurns = updatedHistory
        )

        val scenarioSnap = stBefore.scenario
        val voiceMode = VikaCallManager.normalizeVoiceOutputMode(currentConfig.voiceOutputMode)
        val autoListen = true

        aiExecutor.execute {
            val autoLogRes = runCatching {
                VoiceCallActionLogger.detectAndRecord(applicationContext, text)
            }.getOrNull()
            if (autoLogRes?.hasActions == true) {
                mainHandler.post {
                    val cur = _uiState.value
                    if (cur.phase == CallPhase.ACTIVE) {
                        _uiState.value = cur.copy(
                            lastAutoLogBadge = autoLogRes.badgeText,
                            voiceStatusHint = "${autoLogRes.badgeText} · Вика думает..."
                        )
                    }
                }
            }
            val llmStartedElapsed = SystemClock.elapsedRealtime()
            val aiRes = if (voiceMode == "offline_only") {
                VikaCallManager.DialogueAiResult(
                    ok = false,
                    text = VikaCallManager.buildContextualOfflineReply(applicationContext, scenarioSnap, text),
                    providerLabel = "Оффлайн",
                    fellBackToOffline = true
                )
            } else {
                VikaCallManager.generateDialogueReply(
                    ctx = applicationContext,
                    scenario = scenarioSnap,
                    history = updatedHistory.dropLast(1),
                    userUtterance = text,
                    autoLoggedSummary = autoLogRes?.promptHint.orEmpty()
                )
            }
            val llmElapsedMs = (SystemClock.elapsedRealtime() - llmStartedElapsed).coerceAtLeast(0L)
            lastLlmElapsedMs = llmElapsedMs

            mainHandler.post {
                val cur = _uiState.value
                if (cur.phase != CallPhase.ACTIVE) return@post
                val replyTurn = VikaCallManager.DialogueTurn(
                    role = "assistant",
                    text = aiRes.text,
                    badge = aiRes.providerLabel
                )
                activeLlmLabel = aiRes.providerLabel
                val pendingLatency = formatTurnLatencyHint(lastSttElapsedMs, llmElapsedMs, 0L, if (voiceMode == "gemini_first" && !aiRes.fellBackToOffline) "..." else "Android")
                val loggedBadge = if (autoLogRes?.hasActions == true) autoLogRes.badgeText else ""
                _uiState.value = cur.copy(
                    isThinking = false,
                    phraseText = aiRes.text,
                    clipId = "",
                    clipTitle = "",
                    transcriptTurns = cur.transcriptTurns + replyTurn,
                    activeLlmLabel = aiRes.providerLabel,
                    lastTurnLatencyHint = pendingLatency,
                    lastAutoLogBadge = loggedBadge,
                    voiceEngineLabel = if (aiRes.fellBackToOffline) "🔒 Оффлайн" else cur.voiceEngineLabel,
                    voiceStatusHint = if (aiRes.fellBackToOffline) {
                        if (aiRes.errorReason.isNotBlank()) "🔒 ${aiRes.errorReason} -> оффлайн-ответ" else "🔒 Нет сети/лимита AI -> оффлайн-ответ"
                    } else {
                        "🧠 Ответ: ${aiRes.providerLabel}"
                    }
                )

                val tryGeminiTts = voiceMode == "gemini_first" &&
                    (!aiRes.fellBackToOffline || VikaCallManager.findGoogleKeysForTts(applicationContext).isNotEmpty())
                speakViaCascade(
                    text = aiRes.text,
                    allowGeminiTts = tryGeminiTts,
                    autoListenAfter = autoListen,
                    ttsTextOverride = aiRes.ttsText
                )
            }
        }
    }

    private fun speakViaCascade(
        text: String,
        allowGeminiTts: Boolean,
        autoListenAfter: Boolean,
        ttsTextOverride: String = text
    ) {
        val clean = VikaCallManager.stripVocalTagsForDisplay(text).trim().ifBlank {
            VikaCallManager.buildOfflinePhrase(this, _uiState.value.scenario)
        }
        val vocalPayloadText = ttsTextOverride.trim().ifBlank { clean }
        val scenarioSnap = _uiState.value.scenario
        stopVoicePlaybackOnly()
        lastVikaSpokenText = clean
        shouldAutoListenAfterSpeech = autoListenAfter
        if (_uiState.value.isMuted) {
            _uiState.value = _uiState.value.copy(phraseText = clean, voiceEngineLabel = "🔇 Без звука")
            return
        }

        if (allowGeminiTts) {
            val synthGen = voiceMediaGen
            _uiState.value = _uiState.value.copy(
                phraseText = clean,
                isSpeakingOrPlaying = true,
                playbackMode = "GEMINI_TTS",
                voiceEngineLabel = "🧠 Gemini 3.8 TTS..."
            )
            aiExecutor.execute {
                val ttsStartedElapsed = SystemClock.elapsedRealtime()
                val ttsRes = VikaCallManager.synthesizeGeminiTtsWav(
                    ctx = applicationContext,
                    text = vocalPayloadText,
                    voiceName = currentConfig.geminiTtsVoice,
                    ttsModelMode = currentConfig.geminiTtsModelMode,
                    scenario = scenarioSnap
                )
                val ttsElapsedMs = (SystemClock.elapsedRealtime() - ttsStartedElapsed).coerceAtLeast(0L)
                mainHandler.post {
                    if (voiceMediaGen != synthGen || _uiState.value.phase != CallPhase.ACTIVE) {
                        runCatching { ttsRes.wavFile?.delete() }
                        return@post
                    }
                    if (ttsRes.ok && ttsRes.wavFile != null) {
                        _uiState.value = _uiState.value.copy(
                            lastTurnLatencyHint = formatTurnLatencyHint(lastSttElapsedMs, lastLlmElapsedMs, ttsElapsedMs, "Gemini")
                        )
                        val badge = VikaCallManager.formatGeminiTtsBadgeLabel(ttsRes.reason, currentConfig.geminiTtsVoice)
                        playAudioFile(
                            file = ttsRes.wavFile,
                            label = "🧠 $badge",
                            deleteWhenDone = true,
                            autoListenAfter = autoListenAfter
                        )
                    } else {
                        val hint = when (ttsRes.reason) {
                            "rate_limit_429", "cooldown_active" -> "⚡ Пауза Gemini TTS -> сразу Android TTS"
                            "timeout_cooldown" -> "⚡ Таймауты Gemini TTS -> на 45с Android TTS"
                            "no_google_key" -> "🗣️ Нет Google-ключа -> Android TTS"
                            else -> "🗣️ Android TTS (резерв после ${ttsRes.reason})"
                        }
                        _uiState.value = _uiState.value.copy(
                            voiceStatusHint = hint,
                            lastTurnLatencyHint = formatTurnLatencyHint(lastSttElapsedMs, lastLlmElapsedMs, ttsElapsedMs, "Android")
                        )
                        speakViaDeviceTts(clean, autoListenAfter = autoListenAfter)
                    }
                }
            }
            return
        }

        _uiState.value = _uiState.value.copy(
            lastTurnLatencyHint = formatTurnLatencyHint(lastSttElapsedMs, lastLlmElapsedMs, 0L, "Android")
        )
        speakViaDeviceTts(clean, autoListenAfter = autoListenAfter)
    }

    private fun speakViaDeviceTts(clean: String, autoListenAfter: Boolean) {
        val ttsReadyText = VikaCallManager.forTts(clean)
        shouldAutoListenAfterSpeech = autoListenAfter
        lastVikaSpokenText = clean
        _uiState.value = _uiState.value.copy(
            phraseText = clean,
            playbackMode = "TTS",
            voiceEngineLabel = if (currentConfig.voiceOutputMode == "offline_only") "🔒 Оффлайн-фраза" else "🗣️ Android TTS"
        )
        if (_uiState.value.isMuted) return

        if (ttsFailed) {
            triggerTier3ClipOrChimeFallback(clean, autoListenAfter)
            return
        }
        if (tts == null) {
            pendingTtsSpeech = ttsReadyText
            tts = TextToSpeech(applicationContext, this)
            return
        }
        if (ttsReady) {
            enqueueTtsUtterance(ttsReadyText)
        } else {
            pendingTtsSpeech = ttsReadyText
        }
    }

    private fun triggerTier3ClipOrChimeFallback(clean: String, autoListenAfter: Boolean) {
        val fallbackClip = VikaCallManager.pickNextClip(this, _uiState.value.scenario)
        val clipFile = fallbackClip?.let { VikaCallManager.resolveClipFile(this, it.id) }
        if (clipFile != null) {
            _uiState.value = _uiState.value.copy(
                voiceStatusHint = "🔊 TTS недоступен — перехожу на оффлайн-клип",
                clipId = fallbackClip.id,
                clipTitle = fallbackClip.displayName
            )
            playAudioFile(clipFile, label = "🔒 Оффлайн-фразы", deleteWhenDone = false, autoListenAfter = autoListenAfter)
            return
        }
        // Final graceful async chime fallback without main-thread prepare()
        val myGen = ++voiceMediaGen
        var chimePlayer: MediaPlayer? = null
        val startedAsync = runCatching {
            val afd = resources.openRawResourceFd(R.raw.tank_chime)
            val mp = MediaPlayer()
            chimePlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (_uiState.value.isSpeakerOn) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            afd.use { fd ->
                mp.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            mp.setOnPreparedListener { p ->
                if (voiceMediaGen == myGen && _uiState.value.phase == CallPhase.ACTIVE && !_uiState.value.isMuted) {
                    runCatching { p.start() }.onFailure {
                        runCatching { p.release() }
                        if (voicePlayer === p) voicePlayer = null
                        onSpeechOrAudioFinished(autoListenAfter)
                    }
                } else {
                    runCatching { p.release() }
                    if (voicePlayer === p) voicePlayer = null
                }
            }
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
                if (voicePlayer === player) voicePlayer = null
                mainHandler.post { onSpeechOrAudioFinished(autoListenAfter) }
            }
            mp.setOnErrorListener { player, _, _ ->
                runCatching { player.release() }
                if (voicePlayer === player) voicePlayer = null
                mainHandler.post { onSpeechOrAudioFinished(autoListenAfter) }
                true
            }
            voicePlayer = mp
            mp.prepareAsync()
            true
        }.getOrElse {
            runCatching { chimePlayer?.release() }
            if (voicePlayer === chimePlayer) voicePlayer = null
            false
        }
        if (!startedAsync) {
            mainHandler.post { onSpeechOrAudioFinished(autoListenAfter) }
        }
        _uiState.value = _uiState.value.copy(
            isSpeakingOrPlaying = false,
            phraseText = clean,
            voiceEngineLabel = "🔒 Текст / оффлайн",
            voiceStatusHint = "Перехожу на текстовый / оффлайн-режим"
        )
    }

    private fun onSpeechOrAudioFinished(autoListenAfter: Boolean) {
        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
        ttsUtteranceActive = false
        currentWavEnvelope = FloatArray(0)
        currentTtsText = ""
        ttsWordEnergyTarget = 0f
        ttsWordBurstUntilMs = 0L
        lastVikaSpeechEndedElapsedMs = SystemClock.elapsedRealtime()
        val cur = _uiState.value
        _uiState.value = cur.copy(isSpeakingOrPlaying = false, speechMouthEnergy = 0f)
        if (autoListenAfter &&
            cur.phase == CallPhase.ACTIVE &&
            cur.liveDialogueEnabled &&
            !cur.isMuted &&
            voicePlayer == null &&
            hasRecordAudioPermission()
        ) {
            val adaptiveTailMs = if (cur.isSpeakerOn) 380L else 220L
            mainHandler.removeCallbacks(autoListenRunnable)
            mainHandler.postDelayed(autoListenRunnable, adaptiveTailMs)
        }
    }

    // --- RINGTONE, PLAYER & ANDROID TTS ---

    private fun startAsyncChimeRingtone(expectedGen: Int) {
        var chimePlayer: MediaPlayer? = null
        runCatching {
            val afd = resources.openRawResourceFd(R.raw.tank_chime)
            val mp = MediaPlayer()
            chimePlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            afd.use { fd ->
                mp.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            mp.isLooping = true
            mp.setOnPreparedListener { p ->
                if (ringMediaGen == expectedGen && _uiState.value.phase == CallPhase.RINGING) {
                    runCatching { p.start() }
                } else {
                    runCatching { p.release() }
                    if (ringPlayer === p) ringPlayer = null
                }
            }
            mp.setOnErrorListener { p, _, _ ->
                runCatching { p.release() }
                if (ringPlayer === p) ringPlayer = null
                true
            }
            ringPlayer = mp
            mp.prepareAsync()
        }.onFailure {
            runCatching { chimePlayer?.release() }
            if (ringPlayer === chimePlayer) ringPlayer = null
        }
    }

    private fun startRingtoneAndVibration() {
        val myGen = ++ringMediaGen
        var localPlayer: MediaPlayer? = null
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val mp = MediaPlayer()
            localPlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(this@VikaCallService, uri)
            mp.isLooping = true
            mp.setOnPreparedListener { p ->
                if (ringMediaGen == myGen && _uiState.value.phase == CallPhase.RINGING) {
                    runCatching { p.start() }
                } else {
                    runCatching { p.release() }
                    if (ringPlayer === p) ringPlayer = null
                }
            }
            mp.setOnErrorListener { p, _, _ ->
                runCatching { p.release() }
                if (ringPlayer === p) ringPlayer = null
                if (ringMediaGen == myGen && _uiState.value.phase == CallPhase.RINGING) {
                    startAsyncChimeRingtone(myGen)
                }
                true
            }
            ringPlayer = mp
            mp.prepareAsync()
        }.onFailure {
            runCatching { localPlayer?.release() }
            if (ringPlayer === localPlayer) ringPlayer = null
            if (ringMediaGen == myGen && _uiState.value.phase == CallPhase.RINGING) {
                startAsyncChimeRingtone(myGen)
            }
        }

        runCatching {
            val pattern = longArrayOf(0L, 450L, 650L, 450L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(pattern, 0)
                }
            }
        }
    }

    private fun stopRingtoneAndVibration() {
        ringMediaGen++
        runCatching {
            ringPlayer?.stop()
            ringPlayer?.release()
        }
        ringPlayer = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.cancel()
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.cancel()
            }
        }
    }

    private fun playAudioFile(file: File, label: String, deleteWhenDone: Boolean, autoListenAfter: Boolean) {
        stopVoicePlaybackOnly()
        val myGen = ++voiceMediaGen
        var localPlayer: MediaPlayer? = null
        try {
            if (_uiState.value.phraseText.isNotBlank()) {
                lastVikaSpokenText = _uiState.value.phraseText
            }
            if (file.name.endsWith(".wav", ignoreCase = true)) {
                aiExecutor.execute {
                    val env = computeWavSpeechEnvelope(file, chunkMs = 50)
                    mainHandler.post {
                        if (voiceMediaGen == myGen) {
                            currentWavEnvelope = env
                        }
                    }
                }
            } else {
                currentWavEnvelope = FloatArray(0)
            }

            requestCallAudioFocus()
            var isPrepared = false
            val mp = MediaPlayer()
            localPlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (_uiState.value.isSpeakerOn) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            val vol = if (_uiState.value.isMuted) 0f else 1f
            mp.setVolume(vol, vol)
            mp.setOnPreparedListener { player ->
                isPrepared = true
                if (voiceMediaGen != myGen || _uiState.value.phase != CallPhase.ACTIVE) {
                    runCatching { player.release() }
                    if (voicePlayer === player) voicePlayer = null
                    if (deleteWhenDone) runCatching { file.delete() }
                    return@setOnPreparedListener
                }
                val liveVol = if (_uiState.value.isMuted) 0f else 1f
                runCatching {
                    player.setVolume(liveVol, liveVol)
                    player.start()
                    syntheticLipPhase = 0.0
                    mainHandler.removeCallbacks(mouthEnvelopeRunnable)
                    mainHandler.post(mouthEnvelopeRunnable)
                }.onFailure {
                    runCatching { player.release() }
                    if (voicePlayer === player) voicePlayer = null
                    if (deleteWhenDone) runCatching { file.delete() }
                    speakViaDeviceTts(_uiState.value.phraseText, autoListenAfter = autoListenAfter)
                }
            }
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
                if (voicePlayer === player) voicePlayer = null
                if (deleteWhenDone) runCatching { file.delete() }
                mainHandler.post {
                    if (voiceMediaGen == myGen) onSpeechOrAudioFinished(autoListenAfter)
                }
            }
            mp.setOnErrorListener { player, _, _ ->
                isPrepared = true
                runCatching { player.release() }
                if (voicePlayer === player) voicePlayer = null
                if (deleteWhenDone) runCatching { file.delete() }
                mainHandler.post {
                    if (voiceMediaGen == myGen && _uiState.value.phase == CallPhase.ACTIVE) {
                        speakViaDeviceTts(_uiState.value.phraseText, autoListenAfter = autoListenAfter)
                    }
                }
                true
            }
            voicePlayer = mp
            _uiState.value = _uiState.value.copy(
                isSpeakingOrPlaying = true,
                speechMouthEnergy = if (_uiState.value.isMuted) 0f else 0.35f,
                playbackMode = if (deleteWhenDone) "GEMINI_TTS" else "CLIP",
                voiceEngineLabel = label
            )
            mp.prepareAsync()
            mainHandler.postDelayed({
                if (!isPrepared && voiceMediaGen == myGen && voicePlayer === mp) {
                    Log.w(TAG, "Audio prepareAsync timeout for ${file.name}; falling back to TTS")
                    runCatching { mp.release() }
                    voicePlayer = null
                    if (deleteWhenDone) runCatching { file.delete() }
                    if (_uiState.value.phase == CallPhase.ACTIVE) {
                        speakViaDeviceTts(_uiState.value.phraseText, autoListenAfter = autoListenAfter)
                    }
                }
            }, 6_000L)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed playing audio ${file.name}, falling back to TTS: ${t.message}")
            runCatching { localPlayer?.release() }
            if (voicePlayer === localPlayer) voicePlayer = null
            currentWavEnvelope = FloatArray(0)
            if (deleteWhenDone) runCatching { file.delete() }
            speakViaDeviceTts(_uiState.value.phraseText, autoListenAfter = autoListenAfter)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            ttsFailed = false
            val ruRes = engine.setLanguage(Locale.forLanguageTag("ru-RU"))
            if (ruRes == TextToSpeech.LANG_MISSING_DATA || ruRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            } else {
                // Pick the highest-quality Russian female voice available as last-resort fallback.
                runCatching {
                    val ruVoices = engine.voices?.filter { it.locale?.language.equals("ru", ignoreCase = true) }.orEmpty()
                    val bestFemale = ruVoices.maxByOrNull { v ->
                        val n = v.name.lowercase()
                        var score = v.quality
                        if (!v.isNetworkConnectionRequired) score += 20
                        if (listOf("female", "irina", "milena", "yelena", "elena", "anna", "ruc", "rud", "ruf", "f00", "f01").any { n.contains(it) }) {
                            score += 150
                        }
                        if (listOf("male", "pavel", "dmitry", "yuri", "rue", "m00", "m01").any { n.contains(it) }) {
                            score -= 200
                        }
                        score
                    }
                    if (bestFemale != null) engine.voice = bestFemale
                }
            }
            engine.setSpeechRate(currentConfig.ttsRate)
            engine.setPitch(currentConfig.ttsPitch)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        currentWavEnvelope = FloatArray(0)
                        syntheticLipPhase = 0.0
                        ttsWordEnergyTarget = 0.44f
                        ttsWordBurstUntilMs = 0L
                        _uiState.value = _uiState.value.copy(
                            isSpeakingOrPlaying = true,
                            speechMouthEnergy = if (_uiState.value.isMuted) 0f else 0.42f
                        )
                        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
                        mainHandler.post(mouthEnvelopeRunnable)
                    }
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    val txt = currentTtsText
                    if (txt.isEmpty()) return
                    val safeStart = start.coerceIn(0, txt.length)
                    val safeEnd = end.coerceIn(safeStart, txt.length)
                    val slice = txt.substring(safeStart, safeEnd)
                    ttsWordEnergyTarget = computeWordSpeechEnergy(slice)
                    ttsWordBurstUntilMs = SystemClock.uptimeMillis() + 210L
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        onSpeechOrAudioFinished(shouldAutoListenAfterSpeech)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        onSpeechOrAudioFinished(shouldAutoListenAfterSpeech)
                    }
                }
            })
            ttsReady = true
            pendingTtsSpeech?.let { queued ->
                pendingTtsSpeech = null
                enqueueTtsUtterance(queued)
            }
        } else {
            Log.w(TAG, "TextToSpeech init failed status=$status")
            ttsFailed = true
            val queued = pendingTtsSpeech ?: _uiState.value.phraseText
            pendingTtsSpeech = null
            triggerTier3ClipOrChimeFallback(queued, shouldAutoListenAfterSpeech)
        }
    }

    private fun enqueueTtsUtterance(text: String) {
        val engine = tts ?: return
        requestCallAudioFocus()
        currentTtsText = text
        lastVikaSpokenText = text
        ttsUtteranceActive = true
        ttsWordEnergyTarget = 0.40f
        ttsWordBurstUntilMs = 0L
        val res = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vika_call_${System.currentTimeMillis()}")
        if (res == TextToSpeech.ERROR) {
            ttsUtteranceActive = false
            currentTtsText = ""
            triggerTier3ClipOrChimeFallback(text, shouldAutoListenAfterSpeech)
        }
    }

    private fun stopVoicePlaybackOnly() {
        voiceMediaGen++
        ttsUtteranceActive = false
        mainHandler.removeCallbacks(autoListenRunnable)
        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
        currentWavEnvelope = FloatArray(0)
        currentTtsText = ""
        ttsWordEnergyTarget = 0f
        ttsWordBurstUntilMs = 0L
        runCatching {
            if (voicePlayer?.isPlaying == true) voicePlayer?.stop()
        }
        runCatching { voicePlayer?.release() }
        voicePlayer = null
        runCatching { tts?.stop() }
        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false, speechMouthEnergy = 0f)
    }

    private fun stopAllMediaAndTimers() {
        mainHandler.removeCallbacks(ringTimeoutRunnable)
        mainHandler.removeCallbacks(callTickerRunnable)
        mainHandler.removeCallbacks(autoListenRunnable)
        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
        mainHandler.removeCallbacks(greetingWaitTimeoutRunnable)
        greetingAiPending = false
        greetingDeliveredInCall = false
        waitingForAiGreetingOnActive = false
        preloadedGreetingGen++
        clearPreloadedGreetingWav(deleteFile = true)
        activeLlmLabel = ""
        stopListeningInternal()
        stopRingtoneAndVibration()
        stopVoicePlaybackOnly()
        unregisterCallAudioCallbacks()
        abandonCallAudioFocus()
        runCatching { currentTempWavFile?.delete() }
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun stopSelfClean() {
        isCallScreenVisible = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID)
            nm.cancel(QUIET_NOTIF_ID)
        }
        stopSelf()
    }

    override fun onDestroy() {
        isServiceRunning = false
        isCallScreenVisible = false
        commitTranscriptIfUseful()
        stopAllMediaAndTimers()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        aiExecutor.shutdownNow()
        micExecutor.shutdownNow()
        _uiState.value = CallUiState(phase = CallPhase.IDLE)
        super.onDestroy()
    }
}
