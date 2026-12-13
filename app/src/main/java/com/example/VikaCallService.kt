package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
        val isSelfCamEnabled: Boolean = true,
        val isSpeakingOrPlaying: Boolean = false,
        val isListening: Boolean = false,
        val isThinking: Boolean = false,
        val liveDialogueEnabled: Boolean = true,
        val autoListenEnabled: Boolean = true,
        val partialTranscript: String = "",
        val activeSttLabel: String = "",
        val voiceEngineLabel: String = "Оффлайн",
        val voiceStatusHint: String = "",
        val micLevel: Float = 0f,
        val speechMouthEnergy: Float = 0f,
        val transcriptTurns: List<VikaCallManager.DialogueTurn> = emptyList(),
        val redialNoticeMin: Int = 5,
        val startedAtMs: Long = 0L,
        val elapsedSec: Int = 0,
        val playbackMode: String = "IDLE" // CLIP, GEMINI_TTS, TTS, IDLE
    )

    companion object {
        private const val TAG = "VeinyTankCallSvc"
        const val CHANNEL_CALL_ID = "vika_incoming_call_v2"
        const val CHANNEL_CALL_QUIET_ID = "vika_call_quiet_v1"
        const val NOTIF_ID = 2550
        const val MISSED_NOTIF_ID = 2551

        const val ACTION_START_INCOMING = "com.veinytank.app.CALL_START_INCOMING"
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
        const val ACTION_SEND_QUICK_REPLY = "com.veinytank.app.CALL_SEND_QUICK_REPLY"
        const val ACTION_TOGGLE_AUTO_LISTEN = "com.veinytank.app.CALL_TOGGLE_AUTO_LISTEN"
        const val ACTION_TOGGLE_VIDEO_MODE = "com.veinytank.app.CALL_TOGGLE_VIDEO_MODE"
        const val ACTION_TOGGLE_SELF_CAM = "com.veinytank.app.CALL_TOGGLE_SELF_CAM"
        const val ACTION_ENABLE_SELF_CAM = "com.veinytank.app.CALL_ENABLE_SELF_CAM"
        const val ACTION_SET_SCREEN_VISIBLE = "com.veinytank.app.CALL_SET_SCREEN_VISIBLE"

        const val EXTRA_SCENARIO = "extra_scenario"
        const val EXTRA_PHRASE = "extra_phrase"
        const val EXTRA_CLIP_ID = "extra_clip_id"
        const val EXTRA_IS_REDIAL = "extra_is_redial"
        const val EXTRA_AUTO_ANSWER = "extra_auto_answer"
        const val EXTRA_USER_TEXT = "extra_user_text"
        const val EXTRA_SCREEN_VISIBLE = "extra_screen_visible"

        @Volatile
        var isCallScreenVisible: Boolean = false
            private set

        private val _uiState = MutableStateFlow(CallUiState())
        val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

        fun dispatchAction(ctx: Context, actionStr: String, userText: String = "") {
            val i = Intent(ctx, VikaCallService::class.java).apply {
                action = actionStr
                if (userText.isNotBlank()) putExtra(EXTRA_USER_TEXT, userText)
            }
            runCatching { ctx.startService(i) }
        }

        fun setCallScreenVisible(ctx: Context, visible: Boolean) {
            isCallScreenVisible = visible
            val phase = _uiState.value.phase
            if (phase == CallPhase.RINGING || phase == CallPhase.ACTIVE) {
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
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val aiExecutor = Executors.newSingleThreadExecutor()
    private val micExecutor = Executors.newSingleThreadExecutor()

    private var ringPlayer: MediaPlayer? = null
    private var voicePlayer: MediaPlayer? = null
    private var currentWavEnvelope: FloatArray = FloatArray(0)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var pendingTtsSpeech: String? = null
    private var shouldAutoListenAfterSpeech = false
    private var currentConfig = VikaCallManager.CallConfig()

    private var speechRecognizer: SpeechRecognizer? = null
    private val isWhisperRecording = AtomicBoolean(false)
    private var currentTempWavFile: File? = null
    private var transcriptCommitted = false

    private val ringTimeoutRunnable = Runnable {
        handleMissedTimeout()
    }

    private val autoListenRunnable = Runnable {
        val st = _uiState.value
        if (st.phase == CallPhase.ACTIVE &&
            st.liveDialogueEnabled &&
            st.autoListenEnabled &&
            !st.isSpeakingOrPlaying &&
            !st.isThinking &&
            !st.isListening &&
            hasRecordAudioPermission()
        ) {
            startListeningFlow()
        }
    }

    private var syntheticLipPhase = 0.0
    private val mouthEnvelopeRunnable = object : Runnable {
        override fun run() {
            val st = _uiState.value
            if (!st.isSpeakingOrPlaying || st.isMuted || st.phase == CallPhase.ENDED || st.phase == CallPhase.IDLE) {
                if (st.speechMouthEnergy != 0f) {
                    _uiState.value = st.copy(speechMouthEnergy = 0f)
                }
                return
            }
            val energy = when {
                voicePlayer != null && currentWavEnvelope.isNotEmpty() -> {
                    val posMs = runCatching { voicePlayer?.currentPosition ?: 0 }.getOrDefault(0)
                    val idx = (posMs / 50).coerceIn(0, currentWavEnvelope.lastIndex)
                    currentWavEnvelope[idx]
                }
                else -> {
                    syntheticLipPhase += 0.48
                    val wave = 0.50 + 0.34 * sin(syntheticLipPhase) + 0.16 * sin(syntheticLipPhase * 2.3)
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
        ensureCallChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_INCOMING -> handleStartIncoming(intent)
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
            ACTION_START_LISTENING -> startListeningFlow()
            ACTION_STOP_LISTENING -> stopListeningAndFinalizeWhisper()
            ACTION_SEND_QUICK_REPLY -> {
                val txt = intent.getStringExtra(EXTRA_USER_TEXT)?.trim().orEmpty()
                if (txt.isNotEmpty()) {
                    submitUserUtterance(txt, viaLabel = "💬 Быстрый ответ")
                }
            }
            ACTION_TOGGLE_AUTO_LISTEN -> toggleAutoListen()
            ACTION_TOGGLE_VIDEO_MODE -> _uiState.value = _uiState.value.copy(isVideoMode = !_uiState.value.isVideoMode)
            ACTION_TOGGLE_SELF_CAM -> _uiState.value = _uiState.value.copy(isSelfCamEnabled = !_uiState.value.isSelfCamEnabled)
            ACTION_ENABLE_SELF_CAM -> _uiState.value = _uiState.value.copy(isSelfCamEnabled = true)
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
        return START_NOT_STICKY
    }

    private fun handleSetScreenVisible(visible: Boolean) {
        isCallScreenVisible = visible
        val st = _uiState.value
        if (st.phase != CallPhase.RINGING && st.phase != CallPhase.ACTIVE) return
        val notif = buildActiveServiceNotification(
            callerName = st.callerName,
            isRinging = st.phase == CallPhase.RINGING,
            isRedial = st.isRedial
        )
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notif)
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun resolveForegroundTypeMask(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var mask = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasRecordAudioPermission()) {
            mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return mask
    }

    private fun ensureCallChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_CALL_ID,
            "Голосовые вызовы (экран блокировки)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Пробуждение экрана блокировки при входящем звонке"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)

        val quietCh = NotificationChannel(
            CHANNEL_CALL_QUIET_ID,
            "Активный вызов (тихий режим)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Фоновый статус без всплывающего баннера поверх окна звонка"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(quietCh)
    }

    private fun handleStartIncoming(intent: Intent) {
        stopAllMediaAndTimers()
        transcriptCommitted = false
        currentConfig = VikaCallManager.loadConfig(this)

        val scenario = VikaCallManager.normalizeScenario(intent.getStringExtra(EXTRA_SCENARIO))
        val explicitPhrase = intent.getStringExtra(EXTRA_PHRASE)?.trim().orEmpty()
        val clipId = intent.getStringExtra(EXTRA_CLIP_ID)?.trim().orEmpty()
        val isRedial = intent.getBooleanExtra(EXTRA_IS_REDIAL, false)
        val clipObj = if (clipId.isNotEmpty()) VikaCallManager.listClips(this).firstOrNull { it.id == clipId } else null
        val initialPhrase = explicitPhrase.ifBlank { VikaCallManager.buildOfflinePhrase(this, scenario) }

        val initialVoiceLabel = when {
            clipObj != null -> "🎵 Голосовая запись"
            currentConfig.voiceOutputMode == "gemini_first" -> "🧠 Gemini / Android TTS"
            currentConfig.voiceOutputMode == "offline_only" -> "🔒 Оффлайн-фразы"
            else -> "🗣️ Android TTS"
        }

        _uiState.value = CallUiState(
            phase = CallPhase.RINGING,
            callerName = currentConfig.effectiveCallerName(),
            scenario = scenario,
            scenarioLabel = VikaCallManager.scenarioLabelRu(scenario),
            phraseText = initialPhrase,
            clipId = clipObj?.id ?: "",
            clipTitle = clipObj?.displayName?.let { VikaCallManager.prettifyClipTitle(it) } ?: "",
            isRedial = isRedial,
            isMuted = false,
            isSpeakerOn = true,
            isVideoMode = false,
            isSelfCamEnabled = true,
            isSpeakingOrPlaying = false,
            isListening = false,
            isThinking = false,
            liveDialogueEnabled = currentConfig.liveDialogueEnabled,
            autoListenEnabled = currentConfig.autoListenAfterReply,
            partialTranscript = "",
            activeSttLabel = "",
            voiceEngineLabel = initialVoiceLabel,
            voiceStatusHint = "",
            micLevel = 0f,
            transcriptTurns = emptyList(),
            redialNoticeMin = currentConfig.redialOnDeclineMinutes,
            startedAtMs = 0L,
            elapsedSec = 0,
            playbackMode = if (clipObj != null) "CLIP" else "TTS"
        )

        val kg = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val needsLockscreenWake = (kg?.isKeyguardLocked == true) || (pm?.isInteractive == false)

        val launchedActivity = runCatching {
            val activityIntent = Intent(this, IncomingCallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(activityIntent)
            true
        }.getOrDefault(false)

        if (!needsLockscreenWake && launchedActivity) {
            isCallScreenVisible = true
        }

        val notif = buildActiveServiceNotification(
            callerName = currentConfig.effectiveCallerName(),
            isRinging = true,
            isRedial = isRedial
        )
        ServiceCompat.startForeground(this, NOTIF_ID, notif, resolveForegroundTypeMask())

        startRingtoneAndVibration()
        mainHandler.postDelayed(ringTimeoutRunnable, currentConfig.ringTimeoutSeconds * 1000L)

        if (currentConfig.ttsOnlineAiEnabled && clipObj == null) {
            aiExecutor.execute {
                val aiLine = runCatching {
                    VikaCallManager.tryGenerateAiCallLine(applicationContext, scenario, initialPhrase)
                }.getOrDefault(initialPhrase)
                mainHandler.post {
                    val cur = _uiState.value
                    if (cur.phase == CallPhase.RINGING && aiLine.isNotBlank()) {
                        _uiState.value = cur.copy(phraseText = aiLine)
                    }
                }
            }
        }
    }

    private fun buildIncomingCallNotification(callerName: String, isRedial: Boolean): Notification {
        val fullScreenIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val fullScreenPi = PendingIntent.getActivity(
            this, NOTIF_ID, fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_AUTO_ANSWER, true)
        }
        val answerPi = PendingIntent.getActivity(
            this, NOTIF_ID + 1, answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(this, VikaCallService::class.java).apply { action = ACTION_DECLINE }
        val declinePi = PendingIntent.getService(
            this, NOTIF_ID + 2, declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerPerson = Person.Builder().setName(callerName).setImportant(true).build()
        val subtitle = if (isRedial) "Повторный вызов" else "Входящий голосовой вызов"

        return NotificationCompat.Builder(this, CHANNEL_CALL_ID)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(callerName)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePi, answerPi))
            .build()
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

        return NotificationCompat.Builder(this, CHANNEL_CALL_ID)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(callerName)
            .setContentText("Живой разговор · нажми чтобы открыть")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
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
        return NotificationCompat.Builder(this, CHANNEL_CALL_QUIET_ID)
            .setSmallIcon(if (isRinging) android.R.drawable.sym_call_incoming else android.R.drawable.sym_call_outgoing)
            .setContentTitle(callerName)
            .setContentText(if (isRinging) "Входящий вызов открыт" else "Голосовая линия активна")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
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

        val openTurn = VikaCallManager.DialogueTurn(
            role = "assistant",
            text = st.phraseText,
            badge = if (st.clipId.isNotEmpty()) "🎵 ${VikaCallManager.prettifyClipTitle(st.clipTitle)}" else "Старт звонка"
        )
        _uiState.value = st.copy(
            phase = CallPhase.ACTIVE,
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
        runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID, ongoingNotif, resolveForegroundTypeMask())
        }.onFailure {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, ongoingNotif)
        }
        applySpeakerRouting(_uiState.value.isSpeakerOn)

        val clipFile = if (st.clipId.isNotEmpty()) VikaCallManager.resolveClipFile(this, st.clipId) else null
        if (clipFile != null) {
            playAudioFile(clipFile, label = "🎵 Голосовая запись", deleteWhenDone = false, autoListenAfter = currentConfig.autoListenAfterReply)
        } else {
            speakViaCascade(
                text = st.phraseText,
                allowGeminiTts = currentConfig.voiceOutputMode == "gemini_first",
                autoListenAfter = currentConfig.autoListenAfterReply
            )
        }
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
                lockscreenVisible = true,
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
                lockscreenVisible = true,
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
        speakViaCascade(nextPhrase, allowGeminiTts = false, autoListenAfter = st.autoListenEnabled)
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

    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = speakerOn
        }
    }

    // --- LEVEL 2: DUAL STT (Android SpeechRecognizer + Groq Whisper) ---

    private fun startListeningFlow() {
        val st = _uiState.value
        if (st.phase != CallPhase.ACTIVE || st.isThinking) return
        if (!hasRecordAudioPermission()) {
            _uiState.value = st.copy(voiceStatusHint = "⚠️ Нужен доступ к микрофону для диалога")
            return
        }
        // Upgrade FGS type cleanly now that microphone permission is granted
        runCatching {
            val micUpgradeNotif = buildActiveServiceNotification(
                callerName = st.callerName,
                isRinging = false,
                isRedial = st.isRedial
            )
            ServiceCompat.startForeground(this, NOTIF_ID, micUpgradeNotif, resolveForegroundTypeMask())
        }

        mainHandler.removeCallbacks(autoListenRunnable)
        stopVoicePlaybackOnly()
        stopListeningInternal()

        val mode = VikaCallManager.normalizeSttMode(currentConfig.sttMode)
        val hasGroq = VikaCallManager.findGroqKeysForWhisper(this).isNotEmpty()
        val hasAndroidStt = runCatching { SpeechRecognizer.isRecognitionAvailable(applicationContext) }.getOrDefault(false)

        when {
            mode == "whisper" && hasGroq -> startWhisperAudioRecorder()
            mode == "whisper" && hasAndroidStt -> {
                _uiState.value = _uiState.value.copy(voiceStatusHint = "ℹ️ Нет Groq-ключа — использую Android STT")
                startAndroidSpeechRecognizer(allowWhisperFallback = false)
            }
            mode == "android" && hasAndroidStt -> startAndroidSpeechRecognizer(allowWhisperFallback = false)
            hasAndroidStt -> startAndroidSpeechRecognizer(allowWhisperFallback = hasGroq)
            hasGroq -> startWhisperAudioRecorder()
            else -> {
                _uiState.value = _uiState.value.copy(
                    isListening = false,
                    voiceStatusHint = "⚠️ Ни Android STT, ни Groq Whisper недоступны — используй быстрые ответы ниже"
                )
            }
        }
    }

    private fun startAndroidSpeechRecognizer(allowWhisperFallback: Boolean) {
        mainHandler.post {
            if (_uiState.value.phase != CallPhase.ACTIVE) return@post
            try {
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
                        destroySpeechRecognizerOnly()
                        val st = _uiState.value
                        if (st.phase != CallPhase.ACTIVE) return
                        val shouldTryWhisper = allowWhisperFallback && (
                            error == SpeechRecognizer.ERROR_NETWORK ||
                                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_SERVER ||
                                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                                error == SpeechRecognizer.ERROR_CLIENT
                            )
                        if (shouldTryWhisper) {
                            _uiState.value = st.copy(
                                isListening = false,
                                micLevel = 0f,
                                voiceStatusHint = "🔄 Переключаю микрофон на Groq Whisper..."
                            )
                            startWhisperAudioRecorder()
                        } else {
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                                    "Не расслышала — нажми 🎙️ или скажи громче"
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                    "Нет права RECORD_AUDIO — разреши микрофон"
                                else -> "Сбой Android STT (#$error) — попробуй ещё раз"
                            }
                            _uiState.value = st.copy(isListening = false, micLevel = 0f, partialTranscript = "", voiceStatusHint = msg)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = list?.firstOrNull()?.trim().orEmpty()
                        destroySpeechRecognizerOnly()
                        if (text.isNotEmpty()) {
                            submitUserUtterance(text, viaLabel = "🎤 Android STT")
                        } else {
                            _uiState.value = _uiState.value.copy(
                                isListening = false,
                                micLevel = 0f,
                                partialTranscript = "",
                                voiceStatusHint = "Пусто — нажми 🎙️ и повтори"
                            )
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

                val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                sr.startListening(recIntent)
            } catch (t: Throwable) {
                destroySpeechRecognizerOnly()
                if (allowWhisperFallback) {
                    startWhisperAudioRecorder()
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
    private fun startWhisperAudioRecorder() {
        if (!hasRecordAudioPermission()) return
        if (isWhisperRecording.getAndSet(true)) return

        _uiState.value = _uiState.value.copy(
            isListening = true,
            partialTranscript = "",
            activeSttLabel = "🎙️ Groq Whisper",
            voiceStatusHint = "Запись для Whisper... (скажи фразу или жми ⏹ Стоп)",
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
            var wavFile: File? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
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

                val maxSamples = sampleRate * 16 // up to 16 seconds per turn
                val captured = ShortArray(maxSamples)
                var totalRead = 0
                val chunk = ShortArray(minOf(1024, minBuf / 2).coerceAtLeast(320))
                var heardSpeech = false
                var silentSamples = 0
                val maxTrailingSilenceSamples = (sampleRate * 1.55).toInt()
                var uiStep = 0

                recorder.startRecording()
                while (isWhisperRecording.get() && totalRead < maxSamples && _uiState.value.phase == CallPhase.ACTIVE) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val copyLen = minOf(read, maxSamples - totalRead)
                        System.arraycopy(chunk, 0, captured, totalRead, copyLen)
                        totalRead += copyLen

                        var sumAbs = 0L
                        for (i in 0 until copyLen) {
                            sumAbs += abs(chunk[i].toInt())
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
                            mainHandler.post {
                                if (isWhisperRecording.get()) {
                                    _uiState.value = _uiState.value.copy(micLevel = level)
                                }
                            }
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

                if (totalRead < sampleRate / 4 || _uiState.value.phase != CallPhase.ACTIVE) {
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
                        partialTranscript = "Расшифровываю голос через Whisper..."
                    )
                }
                wavFile = File(cacheDir, "vika_stt_${System.currentTimeMillis()}.wav")
                currentTempWavFile = wavFile
                VikaCallManager.pcmShortsToWavFile(captured, totalRead, sampleRate, wavFile)

                val sttRes = VikaCallManager.transcribeAudioWithGroqWhisper(applicationContext, wavFile)
                mainHandler.post {
                    if (sttRes.ok && sttRes.text.isNotBlank()) {
                        submitUserUtterance(sttRes.text, viaLabel = "🎙️ Whisper")
                    } else {
                        _uiState.value = _uiState.value.copy(
                            isThinking = false,
                            partialTranscript = "",
                            voiceStatusHint = when (sttRes.errorReason) {
                                "no_groq_key" -> "Нет Groq-ключа для Whisper — переключи STT на Android"
                                "whisper_429" -> "Лимит Whisper 429 — выбери Android STT или подожди"
                                else -> "Whisper не разобрал речь (${sttRes.errorReason})"
                            }
                        )
                    }
                }
            } catch (t: Throwable) {
                isWhisperRecording.set(false)
                mainHandler.post {
                    _uiState.value = _uiState.value.copy(
                        isListening = false,
                        isThinking = false,
                        micLevel = 0f,
                        voiceStatusHint = "Сбой записи: ${t.message ?: "error"}"
                    )
                }
            } finally {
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
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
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
        val autoListen = stBefore.autoListenEnabled

        aiExecutor.execute {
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
                    userUtterance = text
                )
            }

            mainHandler.post {
                val cur = _uiState.value
                if (cur.phase != CallPhase.ACTIVE) return@post
                val replyTurn = VikaCallManager.DialogueTurn(
                    role = "assistant",
                    text = aiRes.text,
                    badge = aiRes.providerLabel
                )
                _uiState.value = cur.copy(
                    isThinking = false,
                    phraseText = aiRes.text,
                    clipId = "",
                    clipTitle = "",
                    transcriptTurns = cur.transcriptTurns + replyTurn,
                    voiceStatusHint = if (aiRes.fellBackToOffline) "🔒 Нет сети/лимита AI -> оффлайн-ответ" else "🧠 Ответ: ${aiRes.providerLabel}"
                )

                val tryGeminiTts = !aiRes.fellBackToOffline && voiceMode == "gemini_first"
                speakViaCascade(
                    text = aiRes.text,
                    allowGeminiTts = tryGeminiTts,
                    autoListenAfter = autoListen
                )
            }
        }
    }

    private fun speakViaCascade(text: String, allowGeminiTts: Boolean, autoListenAfter: Boolean) {
        val clean = text.trim().ifBlank { VikaCallManager.buildOfflinePhrase(this, _uiState.value.scenario) }
        stopVoicePlaybackOnly()
        shouldAutoListenAfterSpeech = autoListenAfter

        if (_uiState.value.isMuted) {
            _uiState.value = _uiState.value.copy(phraseText = clean, voiceEngineLabel = "🔇 Без звука")
            return
        }

        if (allowGeminiTts) {
            _uiState.value = _uiState.value.copy(
                phraseText = clean,
                isSpeakingOrPlaying = true,
                playbackMode = "GEMINI_TTS",
                voiceEngineLabel = "🧠 Gemini TTS..."
            )
            aiExecutor.execute {
                val ttsRes = VikaCallManager.synthesizeGeminiTtsWav(
                    ctx = applicationContext,
                    text = clean,
                    voiceName = currentConfig.geminiTtsVoice
                )
                mainHandler.post {
                    if (_uiState.value.phase != CallPhase.ACTIVE) {
                        runCatching { ttsRes.wavFile?.delete() }
                        return@post
                    }
                    if (ttsRes.ok && ttsRes.wavFile != null) {
                        playAudioFile(
                            file = ttsRes.wavFile,
                            label = "🧠 Gemini TTS (${currentConfig.geminiTtsVoice})",
                            deleteWhenDone = true,
                            autoListenAfter = autoListenAfter
                        )
                    } else {
                        val hint = when (ttsRes.reason) {
                            "rate_limit_429", "cooldown_active" -> "⚡ Лимит Gemini TTS -> перешла на Android TTS"
                            "no_google_key" -> "🗣️ Нет Google-ключа -> Android TTS"
                            else -> "🗣️ Android TTS (резерв после ${ttsRes.reason})"
                        }
                        _uiState.value = _uiState.value.copy(voiceStatusHint = hint)
                        speakViaDeviceTts(clean, autoListenAfter = autoListenAfter)
                    }
                }
            }
            return
        }

        speakViaDeviceTts(clean, autoListenAfter = autoListenAfter)
    }

    private fun speakViaDeviceTts(clean: String, autoListenAfter: Boolean) {
        shouldAutoListenAfterSpeech = autoListenAfter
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
            pendingTtsSpeech = clean
            tts = TextToSpeech(applicationContext, this)
            return
        }
        if (ttsReady) {
            enqueueTtsUtterance(clean)
        } else {
            pendingTtsSpeech = clean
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
        // Final graceful fallback: play gentle chime + mark text ready
        runCatching {
            val mp = MediaPlayer.create(this, R.raw.tank_chime)
            mp?.setOnCompletionListener { player ->
                runCatching { player.release() }
                mainHandler.post { onSpeechOrAudioFinished(autoListenAfter) }
            }
            mp?.start()
        }.onFailure {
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
        currentWavEnvelope = FloatArray(0)
        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false, speechMouthEnergy = 0f)
        if (autoListenAfter &&
            _uiState.value.phase == CallPhase.ACTIVE &&
            _uiState.value.liveDialogueEnabled &&
            _uiState.value.autoListenEnabled &&
            !_uiState.value.isMuted &&
            hasRecordAudioPermission()
        ) {
            mainHandler.removeCallbacks(autoListenRunnable)
            mainHandler.postDelayed(autoListenRunnable, 480L)
        }
    }

    // --- RINGTONE, PLAYER & ANDROID TTS ---

    private fun startRingtoneAndVibration() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@VikaCallService, uri)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure {
            runCatching {
                val mp = MediaPlayer.create(this, R.raw.tank_chime)
                mp?.isLooping = true
                mp?.start()
                ringPlayer = mp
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
        try {
            currentWavEnvelope = if (file.name.endsWith(".wav", ignoreCase = true)) {
                computeWavSpeechEnvelope(file, chunkMs = 50)
            } else {
                FloatArray(0)
            }
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                val vol = if (_uiState.value.isMuted) 0f else 1f
                setVolume(vol, vol)
                setOnCompletionListener { player ->
                    runCatching { player.release() }
                    if (voicePlayer === player) voicePlayer = null
                    if (deleteWhenDone) runCatching { file.delete() }
                    mainHandler.post { onSpeechOrAudioFinished(autoListenAfter) }
                }
                setOnErrorListener { player, _, _ ->
                    runCatching { player.release() }
                    if (voicePlayer === player) voicePlayer = null
                    if (deleteWhenDone) runCatching { file.delete() }
                    mainHandler.post {
                        speakViaDeviceTts(_uiState.value.phraseText, autoListenAfter = autoListenAfter)
                    }
                    true
                }
                prepare()
                start()
            }
            voicePlayer = mp
            _uiState.value = _uiState.value.copy(
                isSpeakingOrPlaying = true,
                speechMouthEnergy = if (_uiState.value.isMuted) 0f else 0.35f,
                playbackMode = if (deleteWhenDone) "GEMINI_TTS" else "CLIP",
                voiceEngineLabel = label
            )
            syntheticLipPhase = 0.0
            mainHandler.removeCallbacks(mouthEnvelopeRunnable)
            mainHandler.post(mouthEnvelopeRunnable)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed playing audio ${file.name}, falling back to TTS: ${t.message}")
            currentWavEnvelope = FloatArray(0)
            if (deleteWhenDone) runCatching { file.delete() }
            speakViaDeviceTts(_uiState.value.phraseText, autoListenAfter = autoListenAfter)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            ttsFailed = false
            val ruRes = engine.setLanguage(Locale("ru", "RU"))
            if (ruRes == TextToSpeech.LANG_MISSING_DATA || ruRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
            engine.setSpeechRate(currentConfig.ttsRate)
            engine.setPitch(currentConfig.ttsPitch)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        currentWavEnvelope = FloatArray(0)
                        syntheticLipPhase = 0.0
                        _uiState.value = _uiState.value.copy(
                            isSpeakingOrPlaying = true,
                            speechMouthEnergy = if (_uiState.value.isMuted) 0f else 0.42f
                        )
                        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
                        mainHandler.post(mouthEnvelopeRunnable)
                    }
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
        val res = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vika_call_${System.currentTimeMillis()}")
        if (res == TextToSpeech.ERROR) {
            triggerTier3ClipOrChimeFallback(text, shouldAutoListenAfterSpeech)
        }
    }

    private fun stopVoicePlaybackOnly() {
        mainHandler.removeCallbacks(autoListenRunnable)
        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
        currentWavEnvelope = FloatArray(0)
        runCatching {
            voicePlayer?.stop()
            voicePlayer?.release()
        }
        voicePlayer = null
        runCatching { tts?.stop() }
        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false, speechMouthEnergy = 0f)
    }

    private fun stopAllMediaAndTimers() {
        mainHandler.removeCallbacks(ringTimeoutRunnable)
        mainHandler.removeCallbacks(callTickerRunnable)
        mainHandler.removeCallbacks(autoListenRunnable)
        mainHandler.removeCallbacks(mouthEnvelopeRunnable)
        stopListeningInternal()
        stopRingtoneAndVibration()
        stopVoicePlaybackOnly()
        runCatching { currentTempWavFile?.delete() }
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun stopSelfClean() {
        isCallScreenVisible = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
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
