package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.theme.MyApplicationTheme
import kotlin.random.Random

/**
 * Hardware VSYNC-synchronized Native PVT Activity (Part J).
 * Bypasses WebView DOM/JS bridge jitter:
 * - Latches stimulus onset on exact Choreographer.FrameCallback frameTimeNanos (System.nanoTime base).
 * - Reads touch down directly via AndroidView View.setOnTouchListener with monotonic nanosecond alignment.
 */
class NativePvtActivity : ComponentActivity() {

    companion object {
        const val EXTRA_FLAG_SECURE = "flag_secure"
        const val EXTRA_PVT_RESULT_JSON = "pvt_result_json"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var waitRunnable: Runnable? = null
    private var frameCallback: Choreographer.FrameCallback? = null

    private var phase by mutableStateOf(NativePvtEngine.Phase.IDLE)
    private var falseStarts by mutableIntStateOf(0)
    private var lastReactionMs by mutableIntStateOf(0)
    private var statusHint by mutableStateOf("Нажми на панель для старта серии из 5 замеров")
    private var frameBudgetMs by mutableFloatStateOf(16.7f)
    private var hzDisplay by mutableIntStateOf(60)
    private val trials = mutableStateListOf<Int>()
    private var completedStats by mutableStateOf<NativePvtEngine.SeriesStats?>(null)

    @Volatile
    private var stimulusOnsetNanos: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        if (intent.getBooleanExtra(EXTRA_FLAG_SECURE, true)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.importantForContentCapture = android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        calibrateDisplayHz()

        setContent {
            MyApplicationTheme {
                BackHandler { abortAndFinish() }
                NativePvtScreen(
                    phase = phase,
                    completedTrials = trials.size,
                    falseStarts = falseStarts,
                    lastReactionMs = lastReactionMs,
                    hzDisplay = hzDisplay,
                    frameBudgetMs = frameBudgetMs,
                    statusHint = statusHint,
                    stats = completedStats,
                    onRawTouchDown = { touchNanos -> handlePadTouchDown(touchNanos) },
                    onSaveAndClose = { finishWithResult() },
                    onRestart = { resetAndStartSeries() },
                    onClose = { abortAndFinish() }
                )
            }
        }
    }

    private fun calibrateDisplayHz() {
        val rate = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display?.refreshRate
            } else {
                @Suppress("DEPRECATION")
                (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.refreshRate
            }
        }.getOrNull() ?: 60f

        val safeHz = rate.coerceIn(30f, 240f)
        hzDisplay = safeHz.toInt()
        frameBudgetMs = (1000f / safeHz).coerceIn(4.0f, 35.0f)
    }

    private fun buzz(durationMs: Long) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vib ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    private fun cancelScheduledStimulus() {
        waitRunnable?.let { mainHandler.removeCallbacks(it) }
        waitRunnable = null
        frameCallback?.let {
            runCatching { Choreographer.getInstance().removeFrameCallback(it) }
        }
        frameCallback = null
    }

    private fun resetAndStartSeries() {
        cancelScheduledStimulus()
        trials.clear()
        falseStarts = 0
        lastReactionMs = 0
        completedStats = null
        stimulusOnsetNanos = 0L
        beginNextTrial()
    }

    private fun beginNextTrial() {
        cancelScheduledStimulus()
        stimulusOnsetNanos = 0L
        phase = NativePvtEngine.Phase.WAITING
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        statusHint = "Замер ${trials.size + 1} / ${NativePvtEngine.TOTAL_TRIALS} · не жми до красного"

        val delayMs = Random.nextLong(
            NativePvtEngine.MIN_WAIT_DELAY_MS,
            NativePvtEngine.MAX_WAIT_DELAY_MS
        )
        val r = Runnable {
            if (phase != NativePvtEngine.Phase.WAITING) return@Runnable
            phase = NativePvtEngine.Phase.ARMED_VSYNC
            val cb = Choreographer.FrameCallback { frameTimeNanos ->
                if (phase != NativePvtEngine.Phase.ARMED_VSYNC) return@FrameCallback
                stimulusOnsetNanos = frameTimeNanos
                phase = NativePvtEngine.Phase.READY
                statusHint = "ЖМИ МГНОВЕННО!"
            }
            frameCallback = cb
            Choreographer.getInstance().postFrameCallback(cb)
        }
        waitRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun handlePadTouchDown(touchNanos: Long) {
        when (phase) {
            NativePvtEngine.Phase.IDLE -> {
                resetAndStartSeries()
            }
            NativePvtEngine.Phase.WAITING, NativePvtEngine.Phase.ARMED_VSYNC -> {
                cancelScheduledStimulus()
                falseStarts += 1
                stimulusOnsetNanos = 0L
                phase = NativePvtEngine.Phase.FALSE_START
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                statusHint = "Фальстарт! Нажми, чтобы продолжить замер ${trials.size + 1}/${NativePvtEngine.TOTAL_TRIALS}"
                buzz(65L)
            }
            NativePvtEngine.Phase.FALSE_START -> {
                beginNextTrial()
            }
            NativePvtEngine.Phase.READY -> {
                val rtMs = NativePvtEngine.computeReactionMs(stimulusOnsetNanos, touchNanos)
                stimulusOnsetNanos = 0L
                if (rtMs < NativePvtEngine.MIN_VALID_RT_MS) {
                    falseStarts += 1
                    phase = NativePvtEngine.Phase.FALSE_START
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    statusHint = "Слишком рано ($rtMs мс < 100 мс)! Жми для повтора"
                    buzz(65L)
                    return
                }
                lastReactionMs = rtMs
                trials.add(rtMs)
                buzz(24L)
                if (trials.size < NativePvtEngine.TOTAL_TRIALS) {
                    beginNextTrial()
                } else {
                    phase = NativePvtEngine.Phase.COMPLETE
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val stats = NativePvtEngine.computeSeriesStats(
                        trialsRaw = trials.toList(),
                        falseStartsCount = falseStarts,
                        frameBudgetMs = frameBudgetMs
                    )
                    completedStats = stats
                    statusHint = "Серия 5/5 готова (${hzDisplay} Гц · ${String.format(java.util.Locale.US, "%.1f", frameBudgetMs)} мс)"
                }
            }
            NativePvtEngine.Phase.COMPLETE -> Unit
        }
    }

    private fun finishWithResult() {
        val stats = completedStats ?: return
        val data = Intent().putExtra(
            EXTRA_PVT_RESULT_JSON,
            stats.toResultJson(source = "native_vsync").toString()
        )
        setResult(Activity.RESULT_OK, data)
        finish()
    }

    private fun abortAndFinish() {
        cancelScheduledStimulus()
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (phase == NativePvtEngine.Phase.WAITING ||
            phase == NativePvtEngine.Phase.ARMED_VSYNC ||
            phase == NativePvtEngine.Phase.READY
        ) {
            cancelScheduledStimulus()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            phase = NativePvtEngine.Phase.FALSE_START
            statusHint = "Пауза (окно свёрнуто) — нажми для продолжения"
        }
    }

    override fun onDestroy() {
        cancelScheduledStimulus()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }
}

@Composable
private fun NativePvtScreen(
    phase: NativePvtEngine.Phase,
    completedTrials: Int,
    falseStarts: Int,
    lastReactionMs: Int,
    hzDisplay: Int,
    frameBudgetMs: Float,
    statusHint: String,
    stats: NativePvtEngine.SeriesStats?,
    onRawTouchDown: (Long) -> Unit,
    onSaveAndClose: () -> Unit,
    onRestart: () -> Unit,
    onClose: () -> Unit
) {
    val bgTop = Color(0xFF0A0F16)
    val bgBottom = Color(0xFF131B26)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("native_pvt_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Вернуться к приложению",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Column {
                        Text(
                            text = "НАТИВНЫЙ PVT · VSYNC",
                            color = MaterialTheme.colorScheme.secondary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Choreographer $hzDisplay Гц (${String.format(java.util.Locale.US, "%.1f", frameBudgetMs)} мс/кадр)",
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "$completedTrials / ${NativePvtEngine.TOTAL_TRIALS}",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp
                    )
                }
            }

            Text(
                text = statusHint,
                color = if (phase == NativePvtEngine.Phase.FALSE_START) {
                    Color(0xFFFF6B81)
                } else {
                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.88f)
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )

            if (lastReactionMs > 0 && phase != NativePvtEngine.Phase.COMPLETE) {
                Text(
                    text = "Посл.: $lastReactionMs мс · Фальстартов: $falseStarts",
                    color = MaterialTheme.colorScheme.secondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (phase == NativePvtEngine.Phase.COMPLETE && stats != null) {
                // Results summary card
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF141C28),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "${stats.medianMs} мс",
                            color = MaterialTheme.colorScheme.secondary,
                            fontSize = 46.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Медиана RT · MAD ${stats.madMs} мс · Средн. ${stats.meanMs} мс",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Лучший: ${stats.fastest10Ms} мс · Худший: ${stats.slowest10Ms} мс · Джиттер: ${stats.jitterMs} мс",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Замеры: ${stats.trials.joinToString(" / ")} мс",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (stats.lapses > 0 || stats.falseStarts > 0) {
                                "Провалов (>500 мс): ${stats.lapses} · Фальстартов: ${stats.falseStarts}"
                            } else {
                                "Чистая серия: 0 провалов · 0 фальстартов"
                            },
                            color = if (stats.lapses > 0 || stats.falseStarts > 0) Color(0xFFFFB74D) else Color(0xFF4ADE80),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onRestart,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("native_pvt_retry_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Ещё раз", maxLines = 1, softWrap = false, fontSize = 14.sp)
                    }
                    Button(
                        onClick = onSaveAndClose,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = Color(0xFF071315)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("native_pvt_save_btn")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Сохранить", maxLines = 1, softWrap = false, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                // Interactive low-latency hardware touch pad
                val isReady = phase == NativePvtEngine.Phase.READY
                val isFalseStart = phase == NativePvtEngine.Phase.FALSE_START
                val isWaiting = phase == NativePvtEngine.Phase.WAITING || phase == NativePvtEngine.Phase.ARMED_VSYNC

                val padColor = when {
                    isReady -> Color(0xFFD91E48)
                    isFalseStart -> Color(0xFF4B1622)
                    isWaiting -> Color(0xFF141B26)
                    else -> Color(0xFF172233)
                }
                val borderColor = when {
                    isReady -> Color(0xFFFF7A95)
                    isFalseStart -> Color(0xFFCF6679)
                    isWaiting -> Color(0xFF334155)
                    else -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                }
                val mainLabel = when {
                    isReady -> "ЖМИ!!!"
                    isFalseStart -> "ФАЛЬСТАРТ"
                    isWaiting -> "ЖДИ КРАСНОГО..."
                    else -> "СТАРТ PVT"
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("native_pvt_pad"),
                    shape = RoundedCornerShape(22.dp),
                    color = padColor,
                    border = BorderStroke(2.dp, borderColor)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Реакция PVT",
                                tint = if (isReady) Color.White else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = mainLabel,
                                color = Color.White,
                                fontSize = if (isReady) 40.sp else 26.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            if (phase == NativePvtEngine.Phase.IDLE) {
                                Text(
                                    text = "Тапни по полю · Без WebView-лага",
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // Transparent raw View touch receiver on top to capture hardware ACTION_DOWN nanoseconds immediately
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                FrameLayout(ctx).apply {
                                    isClickable = true
                                    isFocusable = true
                                    contentDescription = "Поле реакции PVT"
                                    setOnTouchListener { v, ev ->
                                        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                                            val touchNanos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                ev.eventTimeNanos
                                            } else {
                                                val eventAgeMs = (SystemClock.uptimeMillis() - ev.eventTime).coerceIn(0L, 45L)
                                                System.nanoTime() - eventAgeMs * 1_000_000L
                                            }
                                            onRawTouchDown(touchNanos)
                                            v.performClick()
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
