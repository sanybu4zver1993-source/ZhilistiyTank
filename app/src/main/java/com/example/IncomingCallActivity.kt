package com.example

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MyApplicationTheme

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
            animation = tween(durationMillis = 1150),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_scale"
    )

    val neonCyan = Color(0xFF00F0FF)
    val neonMagenta = Color(0xFFFF2A85)
    val obsidianTop = Color(0xFF070B12)
    val obsidianMid = Color(0xFF101827)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(obsidianTop, obsidianMid, Color(0xFF0A0D16))
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        (if (state.phase == VikaCallService.CallPhase.ACTIVE) neonCyan else neonMagenta).copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.28f),
                    radius = size.minDimension * 0.65f
                )
            )
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF182235),
                    tonalElevation = 4.dp
                ) {
                    Text(
                        text = when {
                            state.phase == VikaCallService.CallPhase.ACTIVE -> {
                                val mm = state.elapsedSec / 60
                                val ss = state.elapsedSec % 60
                                "🔊 НА СВЯЗИ · %02d:%02d".format(mm, ss)
                            }
                            state.isRedial -> "🔁 ПОВТОРНЫЙ ВЫЗОВ"
                            else -> "📞 ВХОДЯЩИЙ ЗВОНОК"
                        },
                        color = if (state.phase == VikaCallService.CallPhase.ACTIVE) neonCyan else neonMagenta,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = state.scenarioLabel,
                    color = Color(0xFF9FB3C8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Center Avatar & Caption Card
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(180.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val baseR = size.minDimension * 0.38f
                        val pulseR = baseR * (if (state.phase == VikaCallService.CallPhase.RINGING || state.isSpeakingOrPlaying) ringScale else 1.06f)
                        drawCircle(
                            color = (if (state.phase == VikaCallService.CallPhase.ACTIVE) neonCyan else neonMagenta).copy(alpha = 0.26f),
                            radius = pulseR
                        )
                        drawCircle(
                            color = neonCyan.copy(alpha = 0.16f),
                            radius = pulseR * 1.12f
                        )
                    }

                    if (avatarBmp != null) {
                        Image(
                            bitmap = avatarBmp.asImageBitmap(),
                            contentDescription = state.callerName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(132.dp)
                                .clip(CircleShape)
                                .border(2.5.dp, if (state.phase == VikaCallService.CallPhase.ACTIVE) neonCyan else neonMagenta, CircleShape)
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(132.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1A2538))
                                .border(2.5.dp, neonCyan, CircleShape)
                        ) {
                            Text("В", color = neonCyan, fontSize = 46.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = state.callerName,
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                val statusSubtitle = when (state.phase) {
                    VikaCallService.CallPhase.RINGING ->
                        if (state.redialNoticeMin > 0) "Сброс = перезвон через ${state.redialNoticeMin} мин 😈" else "Жилистый Танк · Оффлайн линия"
                    VikaCallService.CallPhase.ACTIVE -> when {
                        state.playbackMode == "CLIP" && state.clipTitle.isNotBlank() ->
                            "🎧 ${state.clipTitle}" + if (state.isSpeakingOrPlaying) " · играет" else " · завершён"
                        state.isSpeakingOrPlaying -> "🎙️ Вика говорит (оффлайн TTS)..."
                        else -> "✅ Фраза сказана"
                    }
                    else -> "Звонок завершён"
                }

                Text(
                    text = statusSubtitle,
                    color = Color(0xFFAEC2D6),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )

                if (state.phase == VikaCallService.CallPhase.ACTIVE && state.phraseText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF131C2B),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF25354D)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.phraseText,
                            color = Color(0xFFE6EDF3),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Bottom Action Controls
            when (state.phase) {
                VikaCallService.CallPhase.RINGING -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 18.dp),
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

                        Spacer(modifier = Modifier.width(18.dp))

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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onToggleSpeaker,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_speaker_button")
                            ) {
                                Text(if (state.isSpeakerOn) "🔊 Динамик" else "📱 Ухо", fontSize = 13.sp)
                            }
                            FilledTonalButton(
                                onClick = onToggleMute,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_mute_button")
                            ) {
                                Text(if (state.isMuted) "🔇 Без звука" else "🔈 Звук вкл", fontSize = 13.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onReplay,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_replay_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Повтор", modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Повтор", fontSize = 13.sp)
                            }
                            FilledTonalButton(
                                onClick = onNextPhrase,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_next_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Дальше", modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("След. клип", fontSize = 13.sp)
                            }
                            FilledTonalButton(
                                onClick = onForceTts,
                                modifier = Modifier
                                    .weight(0.9f)
                                    .height(48.dp)
                                    .testTag("call_tts_button")
                            ) {
                                Text("🗣️ TTS", fontSize = 13.sp)
                            }
                        }

                        Button(
                            onClick = onHangup,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("call_hangup_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Завершить")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Положить трубку", fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
