package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class VikaCallService : Service(), TextToSpeech.OnInitListener {

    enum class CallPhase { IDLE, RINGING, ACTIVE, ENDED }

    data class CallUiState(
        val phase: CallPhase = CallPhase.IDLE,
        val callerName: String = "Вика 💋",
        val scenario: String = "tease",
        val scenarioLabel: String = "😈 Дерзкий пинок",
        val phraseText: String = "",
        val clipId: String = "",
        val clipTitle: String = "",
        val isRedial: Boolean = false,
        val isMuted: Boolean = false,
        val isSpeakerOn: Boolean = true,
        val isSpeakingOrPlaying: Boolean = false,
        val redialNoticeMin: Int = 5,
        val startedAtMs: Long = 0L,
        val elapsedSec: Int = 0,
        val playbackMode: String = "IDLE" // CLIP, TTS, IDLE
    )

    companion object {
        private const val TAG = "VeinyTankCallSvc"
        const val CHANNEL_CALL_ID = "vika_incoming_call_v2"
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

        const val EXTRA_SCENARIO = "extra_scenario"
        const val EXTRA_PHRASE = "extra_phrase"
        const val EXTRA_CLIP_ID = "extra_clip_id"
        const val EXTRA_IS_REDIAL = "extra_is_redial"
        const val EXTRA_AUTO_ANSWER = "extra_auto_answer"

        private val _uiState = MutableStateFlow(CallUiState())
        val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

        fun dispatchAction(ctx: Context, actionStr: String) {
            val i = Intent(ctx, VikaCallService::class.java).apply { action = actionStr }
            runCatching { ctx.startService(i) }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val aiExecutor = Executors.newSingleThreadExecutor()

    private var ringPlayer: MediaPlayer? = null
    private var voicePlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingTtsSpeech: String? = null
    private var currentConfig = VikaCallManager.CallConfig()

    private val ringTimeoutRunnable = Runnable {
        handleMissedTimeout()
    }

    private val callTickerRunnable = object : Runnable {
        override fun run() {
            val st = _uiState.value
            if (st.phase == CallPhase.ACTIVE && st.startedAtMs > 0L) {
                val sec = ((System.currentTimeMillis() - st.startedAtMs) / 1000L).toInt().coerceAtLeast(0)
                _uiState.value = st.copy(elapsedSec = sec)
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
            ACTION_FORCE_TTS -> speakPhraseNow(_uiState.value.phraseText)
            else -> {
                if (_uiState.value.phase == CallPhase.IDLE) {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureCallChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_CALL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_CALL_ID,
                "📞 Звонки от Вики",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Полноэкранный входящий вызов и голосовые напоминания"
                setSound(null, null) // Service plays & stops MediaPlayer ringtone cleanly
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun handleStartIncoming(intent: Intent) {
        stopAllMediaAndTimers()
        currentConfig = VikaCallManager.loadConfig(this)

        val scenario = VikaCallManager.normalizeScenario(intent.getStringExtra(EXTRA_SCENARIO))
        val explicitPhrase = intent.getStringExtra(EXTRA_PHRASE)?.trim().orEmpty()
        val clipId = intent.getStringExtra(EXTRA_CLIP_ID)?.trim().orEmpty()
        val isRedial = intent.getBooleanExtra(EXTRA_IS_REDIAL, false)
        val clipObj = if (clipId.isNotEmpty()) VikaCallManager.listClips(this).firstOrNull { it.id == clipId } else null
        val initialPhrase = explicitPhrase.ifBlank { VikaCallManager.buildOfflinePhrase(this, scenario) }

        _uiState.value = CallUiState(
            phase = CallPhase.RINGING,
            callerName = currentConfig.effectiveCallerName(),
            scenario = scenario,
            scenarioLabel = VikaCallManager.scenarioLabelRu(scenario),
            phraseText = initialPhrase,
            clipId = clipObj?.id ?: "",
            clipTitle = clipObj?.displayName ?: "",
            isRedial = isRedial,
            isMuted = false,
            isSpeakerOn = true,
            isSpeakingOrPlaying = false,
            redialNoticeMin = currentConfig.redialOnDeclineMinutes,
            startedAtMs = 0L,
            elapsedSec = 0,
            playbackMode = if (clipObj != null) "CLIP" else "TTS"
        )

        val notif = buildIncomingCallNotification(currentConfig.effectiveCallerName(), isRedial)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notif, fgsType)

        startRingtoneAndVibration()
        mainHandler.postDelayed(ringTimeoutRunnable, currentConfig.ringTimeoutSeconds * 1000L)

        // Optionally enrich TTS line in background if enabled & online
        if (currentConfig.ttsOnlineAiEnabled && clipObj == null) {
            aiExecutor.execute {
                val aiLine = runCatching { VikaCallManager.tryGenerateAiCallLine(applicationContext, scenario, initialPhrase) }.getOrDefault(initialPhrase)
                mainHandler.post {
                    val cur = _uiState.value
                    if (cur.phase == CallPhase.RINGING && aiLine.isNotBlank()) {
                        _uiState.value = cur.copy(phraseText = aiLine)
                    }
                }
            }
        }

        // Launch full-screen activity directly when unlocked/active as well
        runCatching {
            val activityIntent = Intent(this, IncomingCallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(activityIntent)
        }
    }

    private fun buildIncomingCallNotification(callerName: String, isRedial: Boolean): Notification {
        val fullScreenIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val fullScreenPi = PendingIntent.getActivity(
            this,
            NOTIF_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_AUTO_ANSWER, true)
        }
        val answerPi = PendingIntent.getActivity(
            this,
            NOTIF_ID + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(this, VikaCallService::class.java).apply { action = ACTION_DECLINE }
        val declinePi = PendingIntent.getService(
            this,
            NOTIF_ID + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerPerson = Person.Builder()
            .setName(callerName)
            .setImportant(true)
            .build()

        val subtitle = if (isRedial) "🔁 Повторный вызов (через 5 мин)" else "📞 Входящий вызов"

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
            this,
            NOTIF_ID + 3,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hangupIntent = Intent(this, VikaCallService::class.java).apply { action = ACTION_HANGUP }
        val hangupPi = PendingIntent.getService(
            this,
            NOTIF_ID + 4,
            hangupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val callerPerson = Person.Builder()
            .setName(callerName)
            .setImportant(true)
            .build()

        return NotificationCompat.Builder(this, CHANNEL_CALL_ID)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(callerName)
            .setContentText("Разговор · нажми чтобы открыть")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(openPi)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangupPi))
            .build()
    }

    private fun handleAnswer() {
        val st = _uiState.value
        if (st.phase == CallPhase.ACTIVE) return
        stopRingtoneAndVibration()
        mainHandler.removeCallbacks(ringTimeoutRunnable)
        VikaCallManager.cancelRedial(this)

        _uiState.value = st.copy(
            phase = CallPhase.ACTIVE,
            startedAtMs = System.currentTimeMillis(),
            elapsedSec = 0
        )
        mainHandler.postDelayed(callTickerRunnable, 1000L)

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildOngoingCallNotification(st.callerName))
        applySpeakerRouting(_uiState.value.isSpeakerOn)

        val clipFile = if (st.clipId.isNotEmpty()) VikaCallManager.resolveClipFile(this, st.clipId) else null
        if (clipFile != null) {
            playAudioFile(clipFile)
        } else {
            speakPhraseNow(st.phraseText)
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
                title = "📞 Сбросил? Перезвоню через ${currentConfig.redialOnDeclineMinutes} мин 😈",
                body = "Я не отстану, пока не закроешь шаг! Повторный звонок уже заряжен на таймер.",
                lockscreenVisible = true,
                inboxSender = "Вика · Звонок",
                inboxBadge = "🔁 Перезвон через ${currentConfig.redialOnDeclineMinutes}м"
            )
        }
        _uiState.value = st.copy(phase = CallPhase.ENDED, isSpeakingOrPlaying = false)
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
                title = "📞 Пропущенный от ${st.callerName}",
                body = "Не дождалась ответа — перезвоню через ${currentConfig.redialOnDeclineMinutes} минут!",
                lockscreenVisible = true,
                inboxSender = "Вика · Звонок",
                inboxBadge = "📵 Пропущенный -> перезвон ${currentConfig.redialOnDeclineMinutes}м"
            )
        }
        _uiState.value = st.copy(phase = CallPhase.ENDED, isSpeakingOrPlaying = false)
        stopSelfClean()
    }

    private fun handleHangup() {
        stopAllMediaAndTimers()
        _uiState.value = _uiState.value.copy(phase = CallPhase.ENDED, isSpeakingOrPlaying = false)
        stopSelfClean()
    }

    private fun replayCurrentAudio() {
        val st = _uiState.value
        if (st.phase != CallPhase.ACTIVE) return
        val clipFile = if (st.clipId.isNotEmpty()) VikaCallManager.resolveClipFile(this, st.clipId) else null
        if (clipFile != null) {
            playAudioFile(clipFile)
        } else {
            speakPhraseNow(st.phraseText)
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
                    clipTitle = nextClip.displayName,
                    phraseText = nextPhrase,
                    playbackMode = "CLIP"
                )
                playAudioFile(clipFile)
                return
            }
        }
        _uiState.value = st.copy(
            clipId = "",
            clipTitle = "",
            phraseText = nextPhrase,
            playbackMode = "TTS"
        )
        speakPhraseNow(nextPhrase)
    }

    private fun toggleMute() {
        val nextMuted = !_uiState.value.isMuted
        _uiState.value = _uiState.value.copy(isMuted = nextMuted)
        val vol = if (nextMuted) 0f else 1f
        runCatching { voicePlayer?.setVolume(vol, vol) }
        if (nextMuted) {
            runCatching { tts?.stop() }
        }
    }

    private fun toggleSpeaker() {
        val nextSpeaker = !_uiState.value.isSpeakerOn
        _uiState.value = _uiState.value.copy(isSpeakerOn = nextSpeaker)
        applySpeakerRouting(nextSpeaker)
    }

    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = speakerOn
        }
    }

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

    private fun playAudioFile(file: File) {
        stopVoicePlaybackOnly()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                val vol = if (_uiState.value.isMuted) 0f else 1f
                setVolume(vol, vol)
                setOnCompletionListener {
                    mainHandler.post {
                        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false)
                    }
                }
                setOnErrorListener { _, _, _ ->
                    mainHandler.post {
                        speakPhraseNow(_uiState.value.phraseText)
                    }
                    true
                }
                prepare()
                start()
            }
            voicePlayer = mp
            _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = true, playbackMode = "CLIP")
        } catch (t: Throwable) {
            Log.w(TAG, "Failed playing clip ${file.name}, falling back to TTS: ${t.message}")
            speakPhraseNow(_uiState.value.phraseText)
        }
    }

    private fun speakPhraseNow(text: String) {
        stopVoicePlaybackOnly()
        val clean = text.trim().ifBlank { VikaCallManager.buildOfflinePhrase(this, _uiState.value.scenario) }
        _uiState.value = _uiState.value.copy(phraseText = clean, playbackMode = "TTS")
        if (_uiState.value.isMuted) return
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

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val ruRes = engine.setLanguage(Locale("ru", "RU"))
            if (ruRes == TextToSpeech.LANG_MISSING_DATA || ruRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
            engine.setSpeechRate(currentConfig.ttsRate)
            engine.setPitch(currentConfig.ttsPitch)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = true)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false)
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
            _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false)
        }
    }

    private fun enqueueTtsUtterance(text: String) {
        val engine = tts ?: return
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vika_call_${System.currentTimeMillis()}")
    }

    private fun stopVoicePlaybackOnly() {
        runCatching {
            voicePlayer?.stop()
            voicePlayer?.release()
        }
        voicePlayer = null
        runCatching { tts?.stop() }
        _uiState.value = _uiState.value.copy(isSpeakingOrPlaying = false)
    }

    private fun stopAllMediaAndTimers() {
        mainHandler.removeCallbacks(ringTimeoutRunnable)
        mainHandler.removeCallbacks(callTickerRunnable)
        stopRingtoneAndVibration()
        stopVoicePlaybackOnly()
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun stopSelfClean() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopAllMediaAndTimers()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        aiExecutor.shutdownNow()
        _uiState.value = CallUiState(phase = CallPhase.IDLE)
        super.onDestroy()
    }
}
