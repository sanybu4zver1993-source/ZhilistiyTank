package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ui.theme.MyApplicationTheme
import kotlin.math.PI
import kotlin.math.sin

class IncomingCallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockscreenFlags()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingIntentAction(intent)

        setContent {
            MyApplicationTheme {
                val callState by VikaCallService.uiState.collectAsState()
                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_START_LISTENING)
                    } else {
                        Toast.makeText(
                            this,
                            "Микрофон не разрешён — используй быстрые ответы или разреши в настройках",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

                LaunchedEffect(callState.phase) {
                    if (callState.phase == VikaCallService.CallPhase.ENDED) {
                        finish()
                    }
                }

                IncomingCallScreen(
                    state = callState,
                    onAnswer = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_ANSWER) },
                    onDecline = {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_DECLINE)
                        finish()
                    },
                    onHangup = {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_HANGUP)
                        finish()
                    },
                    onReplay = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_REPLAY) },
                    onNextPhrase = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_NEXT_PHRASE) },
                    onForceTts = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_FORCE_TTS) },
                    onToggleSpeaker = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_TOGGLE_SPEAKER) },
                    onToggleMute = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_TOGGLE_MUTE) },
                    onToggleAutoListen = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_TOGGLE_AUTO_LISTEN) },
                    onMicPressed = {
                        if (callState.isListening) {
                            VikaCallService.dispatchAction(this, VikaCallService.ACTION_STOP_LISTENING)
                        } else {
                            val hasMic = ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic) {
                                VikaCallService.dispatchAction(this, VikaCallService.ACTION_START_LISTENING)
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    onQuickReply = { txt ->
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_SEND_QUICK_REPLY, txt)
                    },
                    onCloseFallback = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntentAction(intent)
    }

    private fun handleIncomingIntentAction(incoming: Intent?) {
        if (incoming?.getBooleanExtra(VikaCallService.EXTRA_AUTO_ANSWER, false) == true) {
            incoming.removeExtra(VikaCallService.EXTRA_AUTO_ANSWER)
            VikaCallService.dispatchAction(this, VikaCallService.ACTION_ANSWER)
        }
    }

    private fun configureLockscreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun IncomingCallScreen(
    state: VikaCallService.CallUiState,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangup: () -> Unit,
    onReplay: () -> Unit,
    onNextPhrase: () -> Unit,
    onForceTts: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAutoListen: () -> Unit,
    onMicPressed: () -> Unit,
    onQuickReply: (String) -> Unit,
    onCloseFallback: () -> Unit
) {
    val ctx = LocalContext.current
    val avatarBmp = remember(ctx) {
        VaultGalleryManager.loadCoachAvatarBitmap(ctx)
            ?: runCatching { BitmapFactory.decodeResource(ctx.resources, R.drawable.img_avatar_trainer) }.getOrNull()
    }
    val pulseTransition = rememberInfiniteTransition(label = "call_pulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_scale"
    )

    val neonCyan = Color(0xFF00F0FF)
    val neonMagenta = Color(0xFFFF2A85)
    val obsidianTop = Color(0xFF070B12)
    val obsidianMid = Color(0xFF101827)
    val isActive = state.phase == VikaCallService.CallPhase.ACTIVE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(obsidianTop, obsidianMid, Color(0xFF0A0D16))
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        (if (state.isListening) Color(0xFF10B981) else if (isActive) neonCyan else neonMagenta).copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.24f),
                    radius = size.minDimension * 0.65f
                )
            )
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Status Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFF182235),
                        tonalElevation = 4.dp
                    ) {
                        Text(
                            text = when {
                                isActive -> {
                                    val mm = state.elapsedSec / 60
                                    val ss = state.elapsedSec % 60
                                    "🔊 %02d:%02d".format(mm, ss)
                                }
                                state.isRedial -> "🔁 ПОВТОР"
                                else -> "📞 ЗВОНОК"
                            },
                            color = if (isActive) neonCyan else neonMagenta,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFF151E2E),
                        border = BorderStroke(1.dp, Color(0xFF283752))
                    ) {
                        Text(
                            text = state.voiceEngineLabel,
                            color = Color(0xFFC8D7E6),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.scenarioLabel,
                    color = Color(0xFF9FB3C8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Center Content: Compact Avatar + Live Transcript Bubbles when Active, Full Ringing Avatar when Ringing
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = if (isActive) Arrangement.Top else Arrangement.Center
            ) {
                val ringBoxSize = if (isActive) 114.dp else 196.dp
                val avatarSize = if (isActive) 84.dp else 142.dp

                Spacer(modifier = Modifier.height(if (isActive) 6.dp else 0.dp))

                Vika25DPortraitAvatar(
                    avatarBmp = avatarBmp,
                    callerName = state.callerName,
                    isActive = isActive,
                    isRinging = state.phase == VikaCallService.CallPhase.RINGING,
                    isSpeaking = state.isSpeakingOrPlaying,
                    isListening = state.isListening,
                    isThinking = state.isThinking,
                    speechMouthEnergy = state.speechMouthEnergy,
                    micLevel = state.micLevel,
                    ringScale = ringScale,
                    ringBoxSize = ringBoxSize,
                    avatarSize = avatarSize,
                    neonCyan = neonCyan,
                    neonMagenta = neonMagenta
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = state.callerName,
                    color = Color.White,
                    fontSize = if (isActive) 22.sp else 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                val statusSubtitle = when (state.phase) {
                    VikaCallService.CallPhase.RINGING ->
                        if (state.redialNoticeMin > 0) "Сброс = перезвон через ${state.redialNoticeMin} мин 😈" else "Жилистый Танк · Линия Вики"
                    VikaCallService.CallPhase.ACTIVE -> when {
                        state.isListening -> "${state.activeSttLabel.ifBlank { "🎙️" }}: слушаю..."
                        state.isThinking -> "🧠 Вика формулирует ответ..."
                        state.isSpeakingOrPlaying -> "🔊 Вика говорит..."
                        state.voiceStatusHint.isNotBlank() -> state.voiceStatusHint
                        else -> "Нажми «🎙️ Сказать Вике» для живого диалога"
                    }
                    else -> "Звонок завершён"
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusSubtitle,
                    color = if (state.isListening) Color(0xFF34D399) else Color(0xFFAEC2D6),
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (isActive && state.isListening) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { state.micLevel.coerceIn(0.06f, 1f) },
                        color = Color(0xFF10B981),
                        trackColor = Color(0xFF1E293B),
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }

                if (isActive) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.transcriptTurns.size, state.partialTranscript) {
                        if (state.transcriptTurns.isNotEmpty()) {
                            listState.animateScrollToItem(state.transcriptTurns.lastIndex)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF0E1522),
                        border = BorderStroke(1.dp, Color(0xFF223149)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            ) {
                                items(state.transcriptTurns) { turn ->
                                    val isUser = turn.role == "user"
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isUser) Color(0xFF12343B) else Color(0xFF1A2234),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isUser) Color(0xFF10B981).copy(alpha = 0.5f) else Color(0xFF334155)
                                            ),
                                            modifier = Modifier.widthIn(max = 285.dp)
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                                Text(
                                                    text = (if (isUser) "Ты" else "Вика") + if (turn.badge.isNotBlank()) " · ${turn.badge}" else "",
                                                    color = if (isUser) Color(0xFF34D399) else neonCyan,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = turn.text,
                                                    color = Color(0xFFE6EDF3),
                                                    fontSize = 13.5.sp,
                                                    lineHeight = 18.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.partialTranscript.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "💬 ${state.partialTranscript}",
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom Action Controls
            when (state.phase) {
                VikaCallService.CallPhase.RINGING -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onDecline,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .height(62.dp)
                                .weight(1f)
                                .testTag("call_decline_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Сбросить")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Сбросить", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Button(
                            onClick = onAnswer,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .height(62.dp)
                                .weight(1f)
                                .testTag("call_answer_button")
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = "Ответить")
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Ответить", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }

                VikaCallService.CallPhase.ACTIVE -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Quick silent replies
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val quickChips = listOf(
                                "👍 Понял, погнали",
                                "✅ Сделал блок",
                                "💧 Выпил воды",
                                "🕯️ Света нет",
                                "😴 Напомни позже"
                            )
                            items(quickChips) { chip ->
                                FilledTonalButton(
                                    onClick = { onQuickReply(chip.substringAfter(' ')) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text(chip, fontSize = 11.5.sp, maxLines = 1)
                                }
                            }
                        }

                        // Primary Voice Dialogue Button + Auto-Listen Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onMicPressed,
                                enabled = !state.isThinking,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isListening) Color(0xFFF59E0B) else Color(0xFF10B981)
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .testTag("call_mic_button")
                            ) {
                                Text(
                                    text = when {
                                        state.isThinking -> "🧠 Думаю..."
                                        state.isListening -> "⏹ Стоп / Отправить"
                                        else -> "🎙️ Сказать Вике"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    color = Color.Black
                                )
                            }

                            FilledTonalButton(
                                onClick = onToggleAutoListen,
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("call_auto_listen_button")
                            ) {
                                Text(
                                    if (state.autoListenEnabled) "🔄 Авто" else "⏸ Ручн.",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onToggleSpeaker,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_speaker_button")
                            ) {
                                Text(if (state.isSpeakerOn) "🔊 Динамик" else "📱 Ухо", fontSize = 12.sp)
                            }
                            FilledTonalButton(
                                onClick = onToggleMute,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_mute_button")
                            ) {
                                Text(if (state.isMuted) "🔇 Тихо" else "🔈 Звук", fontSize = 12.sp)
                            }
                            FilledTonalButton(
                                onClick = onReplay,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_replay_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Повтор", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Повтор", fontSize = 12.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onNextPhrase,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_next_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Дальше", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("След. клип", fontSize = 12.sp)
                            }
                            FilledTonalButton(
                                onClick = onForceTts,
                                modifier = Modifier
                                    .weight(0.9f)
                                    .height(48.dp)
                                    .testTag("call_tts_button")
                            ) {
                                Text("🗣️ TTS", fontSize = 12.sp)
                            }
                            Button(
                                onClick = onHangup,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .height(48.dp)
                                    .testTag("call_hangup_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Завершить", modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Сброс", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            }
                        }
                    }
                }

                else -> {
                    Button(
                        onClick = onCloseFallback,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("call_close_button")
                    ) {
                        Text("Закрыть", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun Vika25DPortraitAvatar(
    avatarBmp: android.graphics.Bitmap?,
    callerName: String,
    isActive: Boolean,
    isRinging: Boolean,
    isSpeaking: Boolean,
    isListening: Boolean,
    isThinking: Boolean,
    speechMouthEnergy: Float,
    micLevel: Float,
    ringScale: Float,
    ringBoxSize: Dp,
    avatarSize: Dp,
    neonCyan: Color,
    neonMagenta: Color
) {
    val density = LocalDensity.current.density
    val anim = rememberInfiniteTransition(label = "vika_25d")

    val swayPhase by anim.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sway"
    )
    val scanProgress by anim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scan"
    )
    val smoothSpeech by animateFloatAsState(
        targetValue = if (isSpeaking) speechMouthEnergy.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "smooth_speech"
    )
    val smoothMic by animateFloatAsState(
        targetValue = if (isListening) micLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "smooth_mic"
    )

    val activeEnergy = if (isSpeaking) smoothSpeech else smoothMic
    val accentTint = when {
        isListening -> Color(0xFF10B981)
        isThinking -> Color(0xFFF59E0B)
        isSpeaking -> neonCyan
        isActive -> neonCyan
        else -> neonMagenta
    }
    val tiltY = sin(swayPhase) * (if (isSpeaking) 6.8f else 4.2f)
    val tiltX = sin(swayPhase * 0.7f + 1.1f) * 3.0f
    val floatY = sin(swayPhase * 1.2f) * 3.2f * density
    val speakBump = 1f + activeEnergy * 0.045f
    val blinkCycle = scanProgress > 0.94f

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(ringBoxSize)
            .testTag("vika_25d_avatar")
    ) {
        // Outer holographic aura + rotating segmented radar arc
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baseR = size.minDimension * 0.37f
            val pulsing = isRinging || isSpeaking || isListening
            val voicePulse = 1f + activeEnergy * 0.22f
            val effectiveScale = (if (pulsing) ringScale else 1.04f) * voicePulse

            drawCircle(
                color = accentTint.copy(alpha = (0.20f + activeEnergy * 0.24f).coerceIn(0f, 0.52f)),
                radius = baseR * effectiveScale
            )
            drawCircle(
                color = neonMagenta.copy(alpha = 0.12f + activeEnergy * 0.12f),
                radius = baseR * effectiveScale * 1.14f
            )

            val arcDiameter = size.minDimension * 0.86f
            val arcTopLeft = Offset((size.width - arcDiameter) / 2f, (size.height - arcDiameter) / 2f)
            val sweepAngle = scanProgress * 360f
            drawArc(
                color = accentTint.copy(alpha = 0.65f),
                startAngle = sweepAngle,
                sweepAngle = 74f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = Size(arcDiameter, arcDiameter),
                style = Stroke(width = 2.2f * density, cap = StrokeCap.Round)
            )
            drawArc(
                color = neonMagenta.copy(alpha = 0.45f),
                startAngle = sweepAngle + 180f,
                sweepAngle = 48f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = Size(arcDiameter, arcDiameter),
                style = Stroke(width = 1.6f * density, cap = StrokeCap.Round)
            )
        }

        // 2.5D tilted portrait capsule
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(avatarSize)
                .graphicsLayer {
                    cameraDistance = 14f * density
                    rotationY = tiltY
                    rotationX = tiltX
                    translationY = floatY
                    scaleX = speakBump
                    scaleY = speakBump
                }
                .clip(CircleShape)
                .border(
                    width = (2.2f + activeEnergy * 1.8f).dp,
                    color = accentTint,
                    shape = CircleShape
                )
        ) {
            if (avatarBmp != null) {
                Image(
                    bitmap = avatarBmp.asImageBitmap(),
                    contentDescription = callerName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF1F2D45), Color(0xFF0E1624))
                            )
                        )
                ) {
                    Text(
                        "В",
                        color = accentTint,
                        fontSize = if (isActive) 30.sp else 48.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // Cyber visor shimmer + periodic micro-blink + scanline + reactive lower mouth-bar overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val scanY = size.height * scanProgress
                drawLine(
                    color = accentTint.copy(alpha = 0.22f),
                    start = Offset(0f, scanY),
                    end = Offset(size.width, scanY),
                    strokeWidth = 1.4f * density
                )

                // Soft cyber specular highlight at top-left edge for 2.5D glass depth
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.28f, size.height * 0.24f),
                        radius = size.width * 0.45f
                    )
                )

                if (blinkCycle) {
                    val eyeY = size.height * 0.41f
                    drawLine(
                        color = accentTint.copy(alpha = 0.55f),
                        start = Offset(size.width * 0.24f, eyeY),
                        end = Offset(size.width * 0.76f, eyeY),
                        strokeWidth = 2.0f * density,
                        cap = StrokeCap.Round
                    )
                }

                // Bottom lip-sync / voice energy equalizer inside frame
                if (isSpeaking || isListening || isThinking) {
                    val bars = 7
                    val pillW = size.width * 0.52f
                    val pillH = size.height * 0.14f
                    val pillX = (size.width - pillW) / 2f
                    val pillY = size.height * 0.77f
                    drawRoundRect(
                        color = Color(0xAA070B12),
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(pillH / 2f, pillH / 2f)
                    )
                    val barStep = pillW / (bars + 1)
                    val barW = (barStep * 0.52f).coerceAtLeast(2.2f * density)
                    for (b in 0 until bars) {
                        val centerWeight = 1f - kotlin.math.abs(b - (bars - 1) / 2f) / 3.5f
                        val harmonic = 0.55f + 0.45f * sin(swayPhase * 4f + b * 0.9f)
                        val amp = (0.18f + activeEnergy * centerWeight * harmonic).coerceIn(0.15f, 0.95f)
                        val bh = (pillH * 0.72f) * amp
                        val bx = pillX + barStep * (b + 1) - barW / 2f
                        val by = pillY + (pillH - bh) / 2f
                        drawRoundRect(
                            color = accentTint,
                            topLeft = Offset(bx, by),
                            size = Size(barW, bh),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }
            }
        }
    }
}

