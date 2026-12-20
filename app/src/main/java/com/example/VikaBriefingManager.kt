package com.example

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * In-app TTS Briefing & Chat Voice Synthesis engine (Part E).
 * Uses the exact same multi-tier cascade as VikaCallService:
 * 1) Gemini TTS (if mode == gemini_first, Google key available & not in 429 cooldown)
 * 2) Built-in Android TextToSpeech (ru-RU, unlimited offline)
 * 3) Graceful text/chime fallback if TTS engine is unavailable.
 */
object VikaBriefingManager {
    private const val TAG = "VeinyTankBriefing"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val synthExecutor = Executors.newSingleThreadExecutor()
    private val seqGen = AtomicInteger(0)

    @Volatile
    var isSpeaking: Boolean = false
        private set
    @Volatile
    var activeEngine: String = "IDLE" // GEMINI_TTS | ANDROID_TTS | IDLE
        private set
    @Volatile
    var activeLabel: String = "Готов"
        private set

    private val stateLock = Any()
    private var player: MediaPlayer? = null
    private var currentWavFile: File? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var pendingTtsText: String? = null
    private var pendingTtsSeq: Int = 0
    private var pendingTtsCfg: VikaCallManager.CallConfig? = null
    private var pendingCallback: ((JSONObject) -> Unit)? = null
    private var stateBroadcastHook: ((JSONObject) -> Unit)? = null
    private var prepareTimeoutRunnable: Runnable? = null
    private var focusAppContext: Context? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            mainHandler.post { stopSpeech() }
        }
    }

    private fun requestBriefingAudioFocus(ctx: Context): Boolean {
        val appCtx = ctx.applicationContext
        focusAppContext = appCtx
        return runCatching {
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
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
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
            res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)
    }

    private fun abandonBriefingAudioFocus() {
        val appCtx = focusAppContext ?: return
        runCatching {
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        }
    }

    internal fun extractUtteranceSeq(utteranceId: String?): Int? {
        if (utteranceId.isNullOrBlank()) return null
        if (!utteranceId.startsWith("vt_brief_")) return null
        return utteranceId.removePrefix("vt_brief_").toIntOrNull()
    }

    internal fun setStateForTest(speaking: Boolean, engine: String, label: String) {
        isSpeaking = speaking
        activeEngine = engine
        activeLabel = label
    }

    fun formatModeLabelRu(mode: String): String = when (mode.trim().lowercase()) {
        "morning" -> "☀️ Старт утра"
        "workout" -> "🏋️ Перед треней"
        "blackout" -> "⚡ Режим блэкаут"
        "evening" -> "🌙 Вечерний чек"
        else -> "🎙️ Сводка Вики"
    }

    /**
     * Builds a crisp, natural speech-ready briefing script (<= 360 chars for snappy Gemini/Android TTS)
     * using real telemetry JSON passed from JS/Native without hallucinated figures.
     */
    fun buildBriefingSpeechScript(mode: String, telemetryJson: String): String {
        val obj = runCatching { JSONObject(telemetryJson) }.getOrNull() ?: JSONObject()
        val waterMl = obj.optInt("waterMl", 0)
        val waterNorm = obj.optInt("waterNorm", 3000).coerceAtLeast(500)
        val proteinG = obj.optInt("proteinG", 0)
        val kcal = obj.optInt("kcal", 0)
        val cns = obj.optInt("cns", 80)
        val blackoutHint = obj.optString("blackoutHint", "").trim()
        val workoutHint = obj.optString("workoutHint", "").trim()
        val kpVal = obj.optDouble("kp", -1.0)

        val parts = mutableListOf<String>()
        when (mode.trim().lowercase()) {
            "morning" -> {
                parts += "Саня, доброе утро! Ресурс ЦНС $cns из 100."
                if (workoutHint.isNotBlank()) parts += workoutHint
                parts += "Вода сейчас $waterMl из $waterNorm миллилитров. Старт: вода, зарядка, сто двадцать ударов Микулина и Джефф."
            }
            "workout" -> {
                parts += "Саня, готовимся к работе! Ресурс ЦНС $cns."
                if (cns <= 20) {
                    parts += "ЦНС просела, включай щадящий де-лоад без отказа."
                } else if (workoutHint.isNotBlank()) {
                    parts += "План дня: $workoutHint."
                }
                if (kpVal >= 5.0) parts += "Геомагнитная буря Кей-пи %.1f — следи за давлением и водой.".format(Locale.US, kpVal)
            }
            "blackout" -> {
                if (blackoutHint.isNotBlank()) {
                    parts += blackoutHint
                } else {
                    parts += "Проверь график отключений и заряди павербанки."
                }
                parts += "Электроплита требует запаса: разогрей еду заранее. Вода $waterMl из $waterNorm, белок $proteinG грамм."
            }
            "evening" -> {
                parts += "Вечерний итог дня, солнышко! Калории $kcal, белок $proteinG грамм, вода $waterMl из $waterNorm миллилитров."
                parts += "Ресурс ЦНС $cns. Добирай вечерние добавки, гаси синий свет и береги сон."
            }
            else -> {
                parts += "Оперативная сводка, Саня! ЦНС $cns, вода $waterMl из $waterNorm, белок $proteinG грамм, калории $kcal."
                if (blackoutHint.isNotBlank()) parts += blackoutHint
            }
        }
        return VikaCallManager.cleanSpeechTextForVoice(parts.joinToString(" ")).take(360)
    }

    fun getStateJson(): JSONObject = JSONObject()
        .put("ok", true)
        .put("speaking", isSpeaking)
        .put("engine", activeEngine)
        .put("label", activeLabel)

    private fun emitState(hook: ((JSONObject) -> Unit)? = stateBroadcastHook) {
        val payload = getStateJson()
        mainHandler.post { hook?.invoke(payload) }
    }

    private fun cancelPrepareWatchdog() {
        prepareTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        prepareTimeoutRunnable = null
    }

    private fun finishBriefing(
        expectedSeq: Int,
        ok: Boolean,
        engine: String,
        label: String = "Готов",
        error: String? = null,
        fallbackCb: ((JSONObject) -> Unit)? = null
    ) {
        val cb: ((JSONObject) -> Unit)?
        synchronized(stateLock) {
            if (seqGen.get() != expectedSeq) return
            cancelPrepareWatchdog()
            pendingTtsText = null
            pendingTtsCfg = null
            if (!ok) {
                runCatching { player?.release() }
                player = null
                runCatching { currentWavFile?.delete() }
                currentWavFile = null
                runCatching { tts?.stop() }
            }
            abandonBriefingAudioFocus()
            isSpeaking = false
            activeEngine = "IDLE"
            activeLabel = label
            cb = pendingCallback ?: fallbackCb
            pendingCallback = null
        }
        emitState()
        val payload = JSONObject().put("ok", ok)
        if (ok) {
            payload.put("engine", engine)
        } else {
            payload.put("error", error ?: "Ошибка озвучки")
        }
        cb?.invoke(payload)
    }

    fun speakViaCascade(
        ctx: Context,
        rawText: String,
        preferLocalOnly: Boolean = false,
        onStateChanged: ((JSONObject) -> Unit)? = null,
        onComplete: ((JSONObject) -> Unit)? = null
    ) {
        val appCtx = ctx.applicationContext
        if (onStateChanged != null) stateBroadcastHook = onStateChanged

        val clean = VikaCallManager.cleanSpeechTextForVoice(rawText).take(380)
        if (clean.isBlank()) {
            onComplete?.invoke(JSONObject().put("ok", false).put("error", "Пустой текст для озвучки"))
            return
        }

        val mySeq = synchronized(stateLock) {
            val next = seqGen.incrementAndGet()
            cancelPrepareWatchdog()
            stopMediaOnly(deleteFile = true)
            pendingTtsText = null
            pendingTtsCfg = null
            pendingCallback = onComplete
            focusAppContext = appCtx
            next
        }

        val cfg = VikaCallManager.loadConfig(appCtx)
        val tryGeminiFirst = !preferLocalOnly &&
            cfg.voiceOutputMode == "gemini_first" &&
            VikaCallManager.findGoogleKeysForTts(appCtx).isNotEmpty() &&
            !VikaCallManager.getGeminiTtsQuotaStatusJson(appCtx).optBoolean("isInCooldown", false)

        if (tryGeminiFirst) {
            isSpeaking = true
            activeEngine = "PREPARING"
            activeLabel = "🧠 Синтез Gemini TTS..."
            emitState(onStateChanged)

            synthExecutor.execute {
                val ttsRes = VikaCallManager.synthesizeGeminiTtsWav(
                    ctx = appCtx,
                    text = clean,
                    voiceName = cfg.geminiTtsVoice,
                    ttsModelMode = cfg.geminiTtsModelMode,
                    scenario = "general"
                )
                if (seqGen.get() != mySeq) {
                    ttsRes.wavFile?.delete()
                    return@execute
                }
                if (ttsRes.ok && ttsRes.wavFile != null) {
                    // Rename into explicit briefing temp prefix so RamAuditManager cleans it safely
                    val wavFile = File(appCtx.cacheDir, "vika_briefing_${System.currentTimeMillis()}.wav")
                    if (!ttsRes.wavFile.renameTo(wavFile)) {
                        ttsRes.wavFile.copyTo(wavFile, overwrite = true)
                        ttsRes.wavFile.delete()
                    }
                    mainHandler.post {
                        if (seqGen.get() != mySeq) {
                            runCatching { wavFile.delete() }
                            return@post
                        }
                        playWavFile(appCtx, wavFile, cfg.geminiTtsVoice, clean, mySeq, onComplete)
                    }
                } else {
                    val hint = if (ttsRes.reason == "rate_limit_429" || ttsRes.reason == "cooldown_active") {
                        "⚡ Лимит Gemini TTS -> Android TTS"
                    } else {
                        "🗣️ Android TTS"
                    }
                    mainHandler.post {
                        if (seqGen.get() != mySeq) return@post
                        speakViaAndroidTts(appCtx, clean, hint, mySeq, cfg, onComplete)
                    }
                }
            }
            return
        }

        mainHandler.post {
            if (seqGen.get() != mySeq) return@post
            speakViaAndroidTts(appCtx, clean, "🗣️ Android TTS", mySeq, cfg, onComplete)
        }
    }

    private fun playWavFile(
        ctx: Context,
        wavFile: File,
        voiceName: String,
        fallbackText: String,
        mySeq: Int,
        onComplete: ((JSONObject) -> Unit)?
    ) {
        var localMp: MediaPlayer? = null
        try {
            requestBriefingAudioFocus(ctx)
            currentWavFile = wavFile
            isSpeaking = true
            activeEngine = "PREPARING"
            activeLabel = "🧠 Буферизация Gemini TTS..."
            emitState()

            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(wavFile.absolutePath)
                setOnPreparedListener { p ->
                    cancelPrepareWatchdog()
                    if (seqGen.get() != mySeq) {
                        runCatching { p.release() }
                        if (player === p) player = null
                        runCatching { wavFile.delete() }
                        if (currentWavFile === wavFile) currentWavFile = null
                        return@setOnPreparedListener
                    }
                    player = p
                    isSpeaking = true
                    activeEngine = "GEMINI_TTS"
                    activeLabel = "🧠 Gemini TTS ($voiceName)"
                    emitState()
                    runCatching { p.start() }.onFailure { err ->
                        Log.w(TAG, "Gemini WAV start() failed: ${err.message}")
                        runCatching { p.release() }
                        if (player === p) player = null
                        runCatching { wavFile.delete() }
                        if (currentWavFile === wavFile) currentWavFile = null
                        val cfg = VikaCallManager.loadConfig(ctx)
                        speakViaAndroidTts(ctx, fallbackText, "🗣️ Android TTS", mySeq, cfg, onComplete)
                    }
                }
                setOnCompletionListener { p ->
                    runCatching { p.release() }
                    if (seqGen.get() == mySeq) {
                        cancelPrepareWatchdog()
                        if (player === p) player = null
                        runCatching { wavFile.delete() }
                        if (currentWavFile === wavFile) currentWavFile = null
                        finishBriefing(
                            expectedSeq = mySeq,
                            ok = true,
                            engine = "GEMINI_TTS",
                            fallbackCb = onComplete
                        )
                    } else {
                        runCatching { wavFile.delete() }
                    }
                }
                setOnErrorListener { p, _, _ ->
                    runCatching { p.release() }
                    if (seqGen.get() == mySeq) {
                        cancelPrepareWatchdog()
                        if (player === p) player = null
                        runCatching { wavFile.delete() }
                        if (currentWavFile === wavFile) currentWavFile = null
                        val cfg = VikaCallManager.loadConfig(ctx)
                        speakViaAndroidTts(ctx, fallbackText, "🗣️ Android TTS", mySeq, cfg, onComplete)
                    } else {
                        runCatching { wavFile.delete() }
                    }
                    true
                }
                localMp = this
                player = this
                prepareAsync()
            }

            val watchdog = Runnable {
                if (seqGen.get() == mySeq && player === mp && activeEngine == "PREPARING") {
                    Log.w(TAG, "Gemini WAV prepareAsync() timed out after 6000ms")
                    runCatching { mp.release() }
                    if (player === mp) player = null
                    runCatching { wavFile.delete() }
                    if (currentWavFile === wavFile) currentWavFile = null
                    val cfg = VikaCallManager.loadConfig(ctx)
                    speakViaAndroidTts(ctx, fallbackText, "🗣️ Android TTS", mySeq, cfg, onComplete)
                }
            }
            prepareTimeoutRunnable = watchdog
            mainHandler.postDelayed(watchdog, 6_000L)
        } catch (t: Throwable) {
            Log.w(TAG, "Gemini WAV playback setup failed: ${t.message}")
            cancelPrepareWatchdog()
            runCatching { localMp?.release() }
            if (player === localMp) player = null
            runCatching { wavFile.delete() }
            currentWavFile = null
            if (seqGen.get() == mySeq) {
                val cfg = VikaCallManager.loadConfig(ctx)
                speakViaAndroidTts(ctx, fallbackText, "🗣️ Android TTS", mySeq, cfg, onComplete)
            }
        }
    }

    private fun speakViaAndroidTts(
        ctx: Context,
        text: String,
        label: String,
        mySeq: Int,
        cfg: VikaCallManager.CallConfig,
        onComplete: ((JSONObject) -> Unit)?
    ) {
        if (seqGen.get() != mySeq) return
        if (ttsFailed) {
            finishBriefing(
                expectedSeq = mySeq,
                ok = false,
                engine = "ANDROID_TTS",
                label = "TTS недоступен",
                error = "TTS движок недоступен на устройстве",
                fallbackCb = onComplete
            )
            return
        }
        requestBriefingAudioFocus(ctx)
        isSpeaking = true
        activeEngine = "ANDROID_TTS"
        activeLabel = label
        emitState()

        pendingTtsText = text
        pendingTtsSeq = mySeq
        pendingTtsCfg = cfg
        if (onComplete != null) pendingCallback = onComplete

        if (tts == null) {
            tts = TextToSpeech(ctx.applicationContext) { status ->
                mainHandler.post {
                    val engine = tts
                    if (engine == null) {
                        ttsFailed = true
                        finishBriefing(
                            expectedSeq = pendingTtsSeq,
                            ok = false,
                            engine = "ANDROID_TTS",
                            label = "TTS недоступен",
                            error = "Android TTS engine null"
                        )
                        return@post
                    }
                    if (status == TextToSpeech.SUCCESS) {
                        ttsFailed = false
                        val activeCfg = pendingTtsCfg ?: cfg
                        val ru = engine.setLanguage(Locale.Builder().setLanguage("ru").setRegion("RU").build())
                        if (ru == TextToSpeech.LANG_MISSING_DATA || ru == TextToSpeech.LANG_NOT_SUPPORTED) {
                            engine.setLanguage(Locale.getDefault())
                        }
                        engine.setSpeechRate(activeCfg.ttsRate)
                        engine.setPitch(activeCfg.ttsPitch)
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                val doneSeq = extractUtteranceSeq(utteranceId) ?: seqGen.get()
                                mainHandler.post {
                                    finishBriefing(
                                        expectedSeq = doneSeq,
                                        ok = true,
                                        engine = "ANDROID_TTS"
                                    )
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                val errSeq = extractUtteranceSeq(utteranceId) ?: seqGen.get()
                                mainHandler.post {
                                    finishBriefing(
                                        expectedSeq = errSeq,
                                        ok = false,
                                        engine = "ANDROID_TTS",
                                        error = "Ошибка Android TTS"
                                    )
                                }
                            }
                        })
                        ttsReady = true
                        val queued = pendingTtsText
                        val targetSeq = pendingTtsSeq
                        pendingTtsText = null
                        pendingTtsCfg = null
                        if (!queued.isNullOrBlank() && seqGen.get() == targetSeq) {
                            val rc = engine.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "vt_brief_${targetSeq}")
                            if (rc == TextToSpeech.ERROR) {
                                finishBriefing(
                                    expectedSeq = targetSeq,
                                    ok = false,
                                    engine = "ANDROID_TTS",
                                    error = "Android TTS queue error"
                                )
                            }
                        } else if (seqGen.get() == targetSeq) {
                            finishBriefing(
                                expectedSeq = targetSeq,
                                ok = false,
                                engine = "ANDROID_TTS",
                                error = "Пустой текст после инициализации TTS"
                            )
                        }
                    } else {
                        ttsFailed = true
                        ttsReady = false
                        finishBriefing(
                            expectedSeq = pendingTtsSeq,
                            ok = false,
                            engine = "ANDROID_TTS",
                            label = "TTS недоступен",
                            error = "Android TTS init error ($status)"
                        )
                    }
                }
            }
            return
        }

        if (ttsReady) {
            val engine = tts
            pendingTtsText = null
            pendingTtsCfg = null
            if (engine == null) {
                finishBriefing(
                    expectedSeq = mySeq,
                    ok = false,
                    engine = "ANDROID_TTS",
                    error = "TTS движок не инициализирован",
                    fallbackCb = onComplete
                )
                return
            }
            engine.setSpeechRate(cfg.ttsRate)
            engine.setPitch(cfg.ttsPitch)
            val rc = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vt_brief_${mySeq}")
            if (rc == TextToSpeech.ERROR) {
                finishBriefing(
                    expectedSeq = mySeq,
                    ok = false,
                    engine = "ANDROID_TTS",
                    error = "Android TTS queue error",
                    fallbackCb = onComplete
                )
            }
        }
    }

    private fun stopMediaOnly(deleteFile: Boolean) {
        cancelPrepareWatchdog()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        if (deleteFile) {
            runCatching { currentWavFile?.delete() }
            currentWavFile = null
        }
        runCatching { tts?.stop() }
    }

    fun stopSpeech(): Boolean {
        val wasSpeaking: Boolean
        synchronized(stateLock) {
            wasSpeaking = isSpeaking
            seqGen.incrementAndGet()
            pendingTtsText = null
            pendingTtsCfg = null
            pendingCallback = null
            stopMediaOnly(deleteFile = true)
            abandonBriefingAudioFocus()
            isSpeaking = false
            activeEngine = "IDLE"
            activeLabel = "Готов"
        }
        emitState()
        return wasSpeaking
    }

    fun shutdown() {
        stopSpeech()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        ttsFailed = false
        stateBroadcastHook = null
    }
}
