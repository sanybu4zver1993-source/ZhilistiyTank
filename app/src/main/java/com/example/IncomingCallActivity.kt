package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class IncomingCallActivity : ComponentActivity() {

    internal data class MouthOvalGeometry(
        val cx: Float,
        val cy: Float,
        val width: Float,
        val height: Float
    )

    internal data class ProjectedMouthPoint(
        val x: Float,
        val y: Float,
        val perspectiveScale: Float
    )

    companion object {
        internal fun computeFittedMouthOvalGeometry(
            boxWidth: Float,
            boxHeight: Float,
            imageWidth: Float,
            imageHeight: Float,
            mouthX: Float,
            mouthY: Float,
            density: Float,
            activeEnergy: Float
        ): MouthOvalGeometry {
            val safeBoxW = boxWidth.coerceAtLeast(1f)
            val safeBoxH = boxHeight.coerceAtLeast(1f)
            val imgW = imageWidth.coerceAtLeast(1f)
            val imgH = imageHeight.coerceAtLeast(1f)
            val imgRatio = imgW / imgH
            val boxRatio = safeBoxW / safeBoxH
            val (drawW, drawH) = if (imgRatio > boxRatio) {
                safeBoxW to (safeBoxW / imgRatio)
            } else {
                (safeBoxH * imgRatio) to safeBoxH
            }
            val offX = (safeBoxW - drawW) / 2f
            val offY = (safeBoxH - drawH) / 2f
            val cx = offX + drawW * mouthX.coerceIn(0.10f, 0.90f)
            val cy = offY + drawH * mouthY.coerceIn(0.08f, 0.85f)
            val clampedEnergy = activeEnergy.coerceIn(0f, 1f)
            val mouthW = (drawW * 0.145f).coerceIn(16f * density, 46f * density) * (0.90f + clampedEnergy * 0.24f)
            val mouthH = (3.6f + clampedEnergy * 10.5f) * density
            return MouthOvalGeometry(cx = cx, cy = cy, width = mouthW, height = mouthH)
        }

        /**
         * Projects a point inside the avatar box through the exact same 2.5D transform matrix
         * used by Compose graphicsLayer (center pivot, scaleX/Y, rotationX/Y, cameraDistance).
         */
        internal fun project25DMouthPoint(
            localX: Float,
            localY: Float,
            boxWidth: Float,
            boxHeight: Float,
            rotXDeg: Float,
            rotYDeg: Float,
            scaleX: Float,
            scaleY: Float,
            cameraDistancePx: Float
        ): ProjectedMouthPoint {
            val pivotX = boxWidth / 2f
            val pivotY = boxHeight / 2f
            val dx = (localX - pivotX) * scaleX
            val dy = (localY - pivotY) * scaleY

            val rx = rotXDeg * (PI.toFloat() / 180f)
            val ry = rotYDeg * (PI.toFloat() / 180f)
            val cosX = cos(rx)
            val sinX = sin(rx)
            val cosY = cos(ry)
            val sinY = sin(ry)

            // Match Compose GraphicsLayer order: rotate around X then Y around center pivot
            val y1 = dy * cosX
            val z1 = dy * sinX
            val x2 = dx * cosY + z1 * sinY
            val z2 = -dx * sinY + z1 * cosY

            val cam = cameraDistancePx.coerceAtLeast(1f)
            val w = (1f - z2 / cam).coerceAtLeast(0.1f)
            val invW = 1f / w
            return ProjectedMouthPoint(
                x = pivotX + x2 * invW,
                y = pivotY + y1 * invW,
                perspectiveScale = invW
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TankCrashLogger.installGlobalHandler(applicationContext)
        configureLockscreenFlags()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.importantForContentCapture = android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingIntentAction(intent)

        setContent {
            MyApplicationTheme {
                val callState by VikaCallService.uiState.collectAsState()
                val lifecycleOwner = LocalLifecycleOwner.current
                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasCameraPermission = ContextCompat.checkSelfPermission(
                                this@IncomingCallActivity,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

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

                val cameraPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasCameraPermission = granted
                    if (granted) {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_ENABLE_SELF_CAM)
                    } else {
                        Toast.makeText(
                            this,
                            "Камера не разрешена — видео-звонок идёт без селфи-окна",
                            Toast.LENGTH_SHORT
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
                    hasCameraPermission = hasCameraPermission,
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
                    onToggleVideoMode = { VikaCallService.dispatchAction(this, VikaCallService.ACTION_TOGGLE_VIDEO_MODE) },
                    onToggleSelfCam = {
                        if (!hasCameraPermission) {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            VikaCallService.dispatchAction(this, VikaCallService.ACTION_TOGGLE_SELF_CAM)
                        }
                    },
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
                    onLogWater250 = {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_LOG_WATER_250)
                    },
                    onCloseFallback = { finish() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        dismissFloatingCallNotificationOverlay()
        VikaCallService.setCallScreenVisible(this, true)
        VikaCallService.refreshAccessibilityStatus(this)
        if (VikaCallService.uiState.value.phase == VikaCallService.CallPhase.RINGING && !VikaCallService.isServiceRunning) {
            VikaCallService.dispatchAction(this, VikaCallService.ACTION_ATTACH_RINGING)
        }
    }

    override fun onResume() {
        super.onResume()
        dismissFloatingCallNotificationOverlay()
        VikaCallService.setCallScreenVisible(this, true)
        VikaCallService.refreshAccessibilityStatus(this)
    }

    private fun dismissFloatingCallNotificationOverlay() {
        runCatching {
            val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
            if (!VikaCallService.isServiceRunning) {
                nm.cancel(VikaCallService.NOTIF_ID)
            }
            nm.cancel(VikaCallService.MISSED_NOTIF_ID)
        }
    }

    override fun onStop() {
        if (!isFinishing && !isChangingConfigurations) {
            VikaCallService.setCallScreenVisible(this, false)
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntentAction(intent)
    }

    private fun handleIncomingIntentAction(incoming: Intent?) {
        val curPhase = VikaCallService.uiState.value.phase
        if (incoming != null && (curPhase == VikaCallService.CallPhase.IDLE || curPhase == VikaCallService.CallPhase.ENDED)) {
            val sc = incoming.getStringExtra(VikaCallService.EXTRA_SCENARIO).orEmpty()
            val phr = incoming.getStringExtra(VikaCallService.EXTRA_PHRASE).orEmpty()
            val clipId = incoming.getStringExtra(VikaCallService.EXTRA_CLIP_ID).orEmpty()
            val isRedial = incoming.getBooleanExtra(VikaCallService.EXTRA_IS_REDIAL, false)
            if (sc.isNotEmpty() || phr.isNotEmpty() || clipId.isNotEmpty()) {
                VikaCallService.prepareIncomingState(this, sc, phr, clipId, isRedial)
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IncomingCallScreen(
    state: VikaCallService.CallUiState,
    hasCameraPermission: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangup: () -> Unit,
    onReplay: () -> Unit,
    onNextPhrase: () -> Unit,
    onForceTts: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAutoListen: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onToggleSelfCam: () -> Unit,
    onMicPressed: () -> Unit,
    onQuickReply: (String) -> Unit,
    onLogWater250: () -> Unit = {},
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
    val obsidianTop = Color(0xFF060A11)
    val obsidianMid = Color(0xFF0E1726)
    val isActive = state.phase == VikaCallService.CallPhase.ACTIVE

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(obsidianTop, obsidianMid, Color(0xFF080C15))
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        val availH = maxHeight
        val availW = maxWidth

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        (if (state.isListening) Color(0xFF10B981) else if (isActive) neonCyan else neonMagenta).copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.22f),
                    radius = size.minDimension * 0.68f
                )
            )
        }

        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .align(Alignment.Center),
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
                        color = Color(0xFF162033),
                        border = BorderStroke(
                            1.dp,
                            (if (isActive) neonCyan else neonMagenta).copy(alpha = 0.4f)
                        ),
                        tonalElevation = 4.dp
                    ) {
                        Text(
                            text = when {
                                isActive && state.isVideoMode -> {
                                    val mm = state.elapsedSec / 60
                                    val ss = state.elapsedSec % 60
                                    "📹 %02d:%02d".format(mm, ss)
                                }
                                isActive -> {
                                    val mm = state.elapsedSec / 60
                                    val ss = state.elapsedSec % 60
                                    "🔊 %02d:%02d".format(mm, ss)
                                }
                                state.isRedial -> "🔁 ПОВТОР"
                                else -> "📞 ВХОДЯЩИЙ"
                            },
                            color = if (isActive) neonCyan else neonMagenta,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFF131C2B),
                        border = BorderStroke(1.dp, Color(0xFF283752))
                    ) {
                        Text(
                            text = state.voiceEngineLabel,
                            color = Color(0xFFC8D7E6),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = state.scenarioLabel,
                    color = Color(0xFF9FB3C8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isActive) {
                    Spacer(modifier = Modifier.height(5.dp))
                    val sttBadge = state.activeSttLabel.ifBlank { "🎤 готов" }
                    val llmBadge = state.activeLlmLabel.ifBlank { "Оффлайн" }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF111A2B),
                        border = BorderStroke(1.dp, Color(0xFF23324D)),
                        modifier = Modifier.testTag("call_pipeline_status_badge")
                    ) {
                        Text(
                            text = "$sttBadge · 🧠 $llmBadge · ${state.voiceEngineLabel}",
                            color = Color(0xFF9DB4CC),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Center Content: Avatar / 2.5D Video Viewport + Live Transcript
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .animateContentSize(),
                verticalArrangement = if (isActive) Arrangement.Top else Arrangement.Center
            ) {
                if (isActive && state.isVideoMode) {
                    val videoW = minOf(availW - 20.dp, 340.dp)
                    val videoH = (availH * 0.38f).coerceIn(196.dp, 286.dp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Vika25DVideoStage(
                        avatarBmp = avatarBmp,
                        callerName = state.callerName,
                        isSpeaking = state.isSpeakingOrPlaying,
                        isListening = state.isListening,
                        isThinking = state.isThinking,
                        speechMouthEnergy = state.speechMouthEnergy,
                        micLevel = state.micLevel,
                        afterGreetingMode = state.afterGreetingMode,
                        mouthX = state.mouthX,
                        mouthY = state.mouthY,
                        hasCameraPermission = hasCameraPermission,
                        isSelfCamEnabled = state.isSelfCamEnabled,
                        onToggleSelfCam = onToggleSelfCam,
                        boxWidth = videoW,
                        boxHeight = videoH,
                        neonCyan = neonCyan,
                        neonMagenta = neonMagenta
                    )
                } else {
                    val compactHeight = availH < 580.dp
                    val ringBoxSize = if (isActive) (if (compactHeight) 62.dp else 98.dp) else 192.dp
                    val avatarSize = if (isActive) (if (compactHeight) 48.dp else 74.dp) else 142.dp
                    Spacer(modifier = Modifier.height(if (isActive) (if (compactHeight) 2.dp else 4.dp) else 0.dp))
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
                }

                Spacer(modifier = Modifier.height(if (isActive) 6.dp else 14.dp))

                Text(
                    text = state.callerName.ifBlank { VikaCallManager.DEFAULT_CALLER_LABEL },
                    color = Color.White,
                    fontSize = if (isActive) 21.sp else 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                val statusSubtitle = when (state.phase) {
                    VikaCallService.CallPhase.RINGING ->
                        if (state.redialNoticeMin > 0) "Сброс = перезвон через ${state.redialNoticeMin} мин 😈" else "Персональный тренер · на связи"
                    VikaCallService.CallPhase.ACTIVE -> when {
                        state.isListening -> "${state.activeSttLabel.ifBlank { "🎙️" }}: слушаю..."
                        state.isThinking -> "🧠 Вика формулирует ответ..."
                        state.isSpeakingOrPlaying -> "🔊 Вика говорит..."
                        state.voiceStatusHint.isNotBlank() && !state.voiceStatusHint.contains(".ogg", ignoreCase = true) -> state.voiceStatusHint
                        else -> "Нажми «🎙️ Сказать Вике» для диалога"
                    }
                    else -> "Звонок завершён"
                }

                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = statusSubtitle,
                    color = if (state.isListening) Color(0xFF34D399) else Color(0xFFAEC2D6),
                    fontSize = 12.sp,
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
                            .fillMaxWidth(0.72f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }

                if (isActive) {
                    Spacer(modifier = Modifier.height(6.dp))
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.transcriptTurns.size, state.partialTranscript) {
                        if (state.transcriptTurns.isNotEmpty()) {
                            listState.animateScrollToItem(state.transcriptTurns.lastIndex)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF0D1422),
                        border = BorderStroke(1.dp, Color(0xFF223149)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .heightIn(min = if (availH < 580.dp) 44.dp else 84.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                items(state.transcriptTurns) { turn ->
                                    val isUser = turn.role == "user"
                                    val cleanBadge = turn.badge.replace(
                                        Regex("""\b\d+_\d+\.(ogg|oga|opus|wav|mp3)\b""", RegexOption.IGNORE_CASE),
                                        "Голосовая запись"
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isUser) Color(0xFF11353D) else Color(0xFF182236),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isUser) Color(0xFF10B981).copy(alpha = 0.52f) else Color(0xFF31425B)
                                            ),
                                            modifier = Modifier.fillMaxWidth(0.88f)
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                                                Text(
                                                    text = (if (isUser) "Ты" else "Вика-тренер") + if (cleanBadge.isNotBlank()) " · $cleanBadge" else "",
                                                    color = if (isUser) Color(0xFF34D399) else neonCyan,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = turn.text,
                                                    color = Color(0xFFE9F0F7),
                                                    fontSize = 13.5.sp,
                                                    lineHeight = 19.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.partialTranscript.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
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
                } else if (state.phraseText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF0E1728).copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, Color(0xFF273854)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = state.phraseText,
                            color = Color(0xFFD6E4F2),
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (availH < 580.dp) 4.dp else 10.dp))

            // Bottom Action Controls
            when (state.phase) {
                VikaCallService.CallPhase.RINGING -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp, top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onDecline,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.2.dp, Color(0xFFFDA4AF).copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(62.dp)
                                .shadow(10.dp, RoundedCornerShape(999.dp))
                                .testTag("call_decline_button")
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Сбросить",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Сбросить",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Button(
                            onClick = onAnswer,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.2.dp, Color(0xFFA7F3D0).copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(62.dp)
                                .shadow(10.dp, RoundedCornerShape(999.dp))
                                .testTag("call_answer_button")
                        ) {
                            Icon(
                                Icons.Filled.Call,
                                contentDescription = "Ответить",
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ответить",
                                color = Color.Black,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                VikaCallService.CallPhase.ACTIVE -> {
                    var fallbackDraft by remember { mutableStateOf("") }
                    var showManualTextInput by remember { mutableStateOf(false) }
                    var showMoreSheet by remember { mutableStateOf(false) }

                    val compactControls = availH < 580.dp
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (compactControls) 5.dp else 8.dp)
                    ) {
                        if (state.micSilencedByOs || state.micFgsBlockedTextFallback) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF231320),
                                border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("call_mic_blocked_banner")
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(if (compactControls) 4.dp else 6.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = if (compactControls) 6.dp else 8.dp)
                                ) {
                                    val accFixHint = when {
                                        state.accessibilityConnected ->
                                            "🔇 HyperOS глушит микрофон — пиши текстом или проверь маршрут"
                                        state.accessibilityListedInSettings ->
                                            "⚠️ Спец. сервис «Дневник: Фоновый сервис» заглушен HyperOS (Сбойные сервисы) — сними ⋮ ограничения и перевключи"
                                        else ->
                                            "🔇 Микрофон заблокирован ОС — включи «Дневник: Фоновый сервис» или пиши текстом"
                                    }
                                    Text(
                                        text = accFixHint,
                                        color = Color(0xFFFDA4AF),
                                        fontSize = if (compactControls) 11.sp else 11.5.sp,
                                        lineHeight = if (compactControls) 14.sp else 15.sp,
                                        maxLines = if (compactControls) 2 else 3,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = { TankAccessibilityService.openAccessibilitySettingsWithGuidance(ctx) },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("call_fix_accessibility_button")
                                        ) {
                                            Text(
                                                "♿ Спец. возможности",
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        FilledTonalButton(
                                            onClick = { TankAccessibilityService.openRestrictedSettingsAppInfoWithGuidance(ctx) },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("call_fix_restricted_button")
                                        ) {
                                            Text(
                                                "🔓 Ограничения (⋮)",
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (state.micFgsBlockedTextFallback || state.micSilencedByOs || showManualTextInput) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = fallbackDraft,
                                    onValueChange = { fallbackDraft = it },
                                    singleLine = true,
                                    placeholder = { Text("Напиши Вике...", fontSize = 12.sp, color = Color(0xFF94A3B8)) },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = neonCyan,
                                        unfocusedBorderColor = Color(0xFF334155),
                                        focusedContainerColor = Color(0xFF0B1220),
                                        unfocusedContainerColor = Color(0xFF0B1220)
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("call_text_fallback_input")
                                )
                                Button(
                                    onClick = {
                                        val msg = fallbackDraft.trim()
                                        if (msg.isNotEmpty()) {
                                            onQuickReply(msg)
                                            fallbackDraft = ""
                                        }
                                    },
                                    enabled = fallbackDraft.isNotBlank() && !state.isThinking,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("call_text_fallback_send")
                                ) {
                                    Text("Отпр.", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        // Primary Row: Big green Speak + Done
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onMicPressed,
                                enabled = !state.isThinking,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isListening) Color(0xFFF59E0B) else Color(0xFF10B981)
                                ),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .weight(1.35f)
                                    .height(if (compactControls) 48.dp else 52.dp)
                                    .testTag("call_mic_button")
                            ) {
                                Text(
                                    text = when {
                                        state.isThinking -> "🧠 Думаю..."
                                        state.isListening -> "⏹ Отправить"
                                        else -> "🎙️ Сказать"
                                    },
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    color = Color.Black,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = { onQuickReply("Сделал") },
                                enabled = !state.isThinking,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF1D3557),
                                    contentColor = Color.White
                                ),
                                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(if (compactControls) 48.dp else 52.dp)
                                    .testTag("call_done_button")
                            ) {
                                Text(
                                    text = "✅ Сделал",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Clean 4-button Utility Row (no clipped chips, no duplicates, >= 48.dp touch target)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallUtilityChip(
                                emoji = "💧",
                                label = "+250",
                                active = false,
                                onClick = onLogWater250,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("call_water_button")
                            )
                            CallUtilityChip(
                                icon = Icons.Filled.Refresh,
                                label = "Повтор",
                                active = false,
                                onClick = onReplay,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("call_replay_button")
                            )
                            CallUtilityChip(
                                emoji = if (state.isSpeakerOn) "🔊" else "📱",
                                label = if (state.isSpeakerOn) "Динамик" else "Ухо",
                                active = state.isSpeakerOn,
                                onClick = onToggleSpeaker,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("call_speaker_button")
                            )
                            CallUtilityChip(
                                emoji = "⚙️",
                                label = "Ещё",
                                active = showMoreSheet,
                                onClick = { showMoreSheet = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("call_more_button")
                            )
                        }

                        // Unmistakable Red Hangup Button pinned at bottom
                        Button(
                            onClick = onHangup,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (compactControls) 48.dp else 54.dp)
                                .shadow(8.dp, RoundedCornerShape(999.dp))
                                .testTag("call_hangup_button")
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Завершить вызов",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Завершить вызов",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.5.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (showMoreSheet) {
                        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        ModalBottomSheet(
                            onDismissRequest = { showMoreSheet = false },
                            sheetState = sheetState,
                            containerColor = Color(0xFF0E1726),
                            contentColor = Color.White,
                            modifier = Modifier.testTag("call_more_sheet")
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 24.dp)
                            ) {
                                Text(
                                    text = "⚙️ Дополнительно и диагностика",
                                    color = neonCyan,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )

                                // Pipeline & Accessibility status panel
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(0xFF131E33),
                                    border = BorderStroke(1.dp, Color(0xFF283A57)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(10.dp)
                                    ) {
                                        val accLine = when {
                                            state.accessibilityConnected -> "✅ Спец. сервис: подключён (live)"
                                            state.accessibilityListedInSettings -> "⚠️ Спец. сервис заглушен HyperOS (Сбойные сервисы)"
                                            else -> "⚪ Спец. сервис выключен"
                                        }
                                        Text(
                                            text = "Слух: ${state.activeSttLabel.ifBlank { "готов" }} · Мозг: ${state.activeLlmLabel.ifBlank { "Оффлайн" }}\nГолос: ${state.voiceEngineLabel}\n$accLine",
                                            color = Color(0xFFD6E4F2),
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilledTonalButton(
                                                onClick = { TankAccessibilityService.openAccessibilitySettingsWithGuidance(ctx) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                            ) {
                                                Text("♿ Спец. возможности", fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                            }
                                            FilledTonalButton(
                                                onClick = { TankAccessibilityService.openRestrictedSettingsAppInfoWithGuidance(ctx) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                            ) {
                                                Text("🔓 Ограничения (⋮)", fontSize = 11.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }

                                // Quick replies
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "👍 Погнали" to "Погнали",
                                        "🕯️ Света нет" to "Света нет",
                                        "😴 Позже" to "Позже"
                                    ).forEach { (label, reply) ->
                                        FilledTonalButton(
                                            onClick = {
                                                onQuickReply(reply)
                                                showMoreSheet = false
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }

                                // Secondary toggles (2 columns, 48.dp min height, full readable labels)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            showManualTextInput = !showManualTextInput
                                            showMoreSheet = false
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("call_toggle_text_input_button")
                                    ) {
                                        Text(
                                            if (showManualTextInput) "⌨️ Скрыть текст" else "⌨️ Текст вручную",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onToggleVideoMode,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("call_video_toggle_button")
                                    ) {
                                        Text(
                                            if (state.isVideoMode) "📹 Аудио-режим" else "📹 Видео-режим",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = onToggleAutoListen,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("call_auto_listen_button")
                                    ) {
                                        Text(
                                            if (state.autoListenEnabled) "🎙️ Авто-слух: ВКЛ" else "⏸ Авто-слух: ВЫКЛ",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onToggleMute,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("call_mute_button")
                                    ) {
                                        Text(
                                            if (state.isMuted) "🔇 Звук: ВЫКЛ" else "🔈 Звук: ВКЛ",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            onNextPhrase()
                                            showMoreSheet = false
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("call_next_button")
                                    ) {
                                        Text("▶ След. фраза", fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            onForceTts()
                                            showMoreSheet = false
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("call_tts_button")
                                    ) {
                                        Text("🗣️ Повтор TTS", fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                if (state.isVideoMode) {
                                    val camOn = hasCameraPermission && state.isSelfCamEnabled
                                    FilledTonalButton(
                                        onClick = onToggleSelfCam,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("call_self_cam_button")
                                    ) {
                                        Text(
                                            if (camOn) "📷 Селфи-камера: ВКЛ" else "🚫 Селфи-камера: ВЫКЛ",
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    Button(
                        onClick = onCloseFallback,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2937)),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("call_close_button")
                    ) {
                        Text("Закрыть", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CallUtilityChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emoji: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (active) Color(0xFF1B2B44) else Color(0xFF131D2E),
        border = BorderStroke(1.dp, if (active) Color(0xFF38BDF8).copy(alpha = 0.55f) else Color(0xFF25344D)),
        modifier = modifier.height(48.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color(0xFFD6E4F2),
                    modifier = Modifier.size(17.dp)
                )
            } else {
                Text(
                    text = emoji.orEmpty(),
                    fontSize = 14.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = label,
                color = Color(0xFFC5D5E6),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun Vika25DVideoStage(
    avatarBmp: android.graphics.Bitmap?,
    callerName: String,
    isSpeaking: Boolean,
    isListening: Boolean,
    isThinking: Boolean,
    speechMouthEnergy: Float,
    micLevel: Float,
    afterGreetingMode: String,
    mouthX: Float,
    mouthY: Float,
    hasCameraPermission: Boolean,
    isSelfCamEnabled: Boolean,
    onToggleSelfCam: () -> Unit,
    boxWidth: Dp,
    boxHeight: Dp,
    neonCyan: Color,
    neonMagenta: Color
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val greetingEntry = remember(ctx) { VikaCallManager.resolveVideoGreetingFile(ctx) }
    val videoLoopEntry = remember(ctx) { VikaCallManager.resolveVideoLoopFile(ctx) }

    var greetingCompleted by remember(greetingEntry?.first?.absolutePath) { mutableStateOf(false) }
    var greetingPlaybackFailed by remember(greetingEntry?.first?.absolutePath) { mutableStateOf(false) }
    var loopPlaybackFailed by remember(videoLoopEntry?.first?.absolutePath) { mutableStateOf(false) }

    val forcePhotoStage = afterGreetingMode == "photo"
    val showGreeting = greetingEntry != null && !greetingCompleted && !greetingPlaybackFailed
    val showLoop = !showGreeting && !forcePhotoStage && videoLoopEntry != null && !loopPlaybackFailed
    val activeEntry = when {
        showGreeting -> greetingEntry
        showLoop -> videoLoopEntry
        else -> null
    }

    // If Slot 1 Greeting is an animated WebP/GIF (not MP4), transition into Slot 2 / 2.5D portrait after ~3.8s
    LaunchedEffect(showGreeting, greetingEntry?.first?.absolutePath, greetingEntry?.second?.isVideo) {
        if (showGreeting && greetingEntry?.second?.isVideo == false) {
            delay(3800L)
            greetingCompleted = true
        }
    }

    val anim = rememberInfiniteTransition(label = "vika_video_25d")
    val swayPhase by anim.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "video_sway"
    )
    val scanProgress by anim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "video_scan"
    )
    val smoothSpeech by animateFloatAsState(
        targetValue = if (isSpeaking) speechMouthEnergy.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "video_speech"
    )
    val smoothMic by animateFloatAsState(
        targetValue = if (isListening) micLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "video_mic"
    )
    val activeEnergy = if (isSpeaking) smoothSpeech else smoothMic
    val accentTint = when {
        showGreeting -> Color(0xFFF472B6)
        isListening -> Color(0xFF10B981)
        isThinking -> Color(0xFFF59E0B)
        isSpeaking -> neonCyan
        else -> neonMagenta
    }
    val zoomPulse = 1.00f + activeEnergy * 0.014f + sin(swayPhase) * 0.006f
    val rotY = sin(swayPhase) * (if (isSpeaking) 4.2f else 2.5f)
    val rotX = sin(swayPhase * 0.8f) * 1.8f + (if (isSpeaking) sin(swayPhase * 3.1f) * smoothSpeech * 1.8f else 0f)
    val selfCamActive = hasCameraPermission && isSelfCamEnabled

    Box(
        modifier = Modifier
            .width(boxWidth)
            .height(boxHeight)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF142033), Color(0xFF0A111D), Color(0xFF060911))
                )
            )
            .border(
                width = (1.6f + activeEnergy * 1.6f).dp,
                brush = Brush.linearGradient(listOf(accentTint, neonMagenta)),
                shape = RoundedCornerShape(22.dp)
            )
            .testTag("vika_25d_avatar")
    ) {
        // Unified 2.5D stage box: portrait + calibrated mouth overlay share the exact same graphicsLayer matrix
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 16f * density
                    rotationY = rotY
                    rotationX = rotX
                    scaleX = zoomPulse
                    scaleY = zoomPulse + smoothSpeech * 0.008f
                }
        ) {
            if (avatarBmp != null) {
                Image(
                    bitmap = avatarBmp.asImageBitmap(),
                    contentDescription = callerName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.radialGradient(listOf(Color(0xFF1F2D45), Color(0xFF0A101B))))
                ) {
                    Text("В", color = accentTint, fontSize = 54.sp, fontWeight = FontWeight.ExtraBold)
                }
            }

            // Holographic reactive lip-aperture anchored inside the same transformed 2.5D coordinate space
            if (activeEntry == null && (isSpeaking || isListening)) {
                Canvas(modifier = Modifier.fillMaxSize().testTag("vika_mouth_canvas")) {
                    val imgW = avatarBmp?.width?.toFloat()?.coerceAtLeast(1f) ?: size.width
                    val imgH = avatarBmp?.height?.toFloat()?.coerceAtLeast(1f) ?: size.height
                    val geom = IncomingCallActivity.computeFittedMouthOvalGeometry(
                        boxWidth = size.width,
                        boxHeight = size.height,
                        imageWidth = imgW,
                        imageHeight = imgH,
                        mouthX = mouthX,
                        mouthY = mouthY,
                        density = density,
                        activeEnergy = activeEnergy
                    )
                    val mx = geom.cx - geom.width / 2f
                    val my = geom.cy - geom.height / 2f
                    drawOval(
                        color = Color(0xCC060A12),
                        topLeft = Offset(mx, my),
                        size = Size(geom.width, geom.height)
                    )
                    drawOval(
                        color = accentTint.copy(alpha = 0.65f + activeEnergy * 0.35f),
                        topLeft = Offset(mx, my),
                        size = Size(geom.width, geom.height),
                        style = Stroke(width = (1.5f + activeEnergy * 1.0f) * density)
                    )
                }
            }
        }

        // Single-decoder video stage: Slot 1 Greeting plays 1x -> releases -> transitions into Slot 2 Loop or Full-Body Photo
        if (activeEntry != null) {
            val (slotFile, slotInfo) = activeEntry
            androidx.compose.runtime.key(slotFile.absolutePath, showGreeting) {
                if (slotInfo.isVideo) {
                    VikaVideoSlotPlayer(
                        file = slotFile,
                        isLooping = !showGreeting,
                        onCompleted = {
                            if (showGreeting) {
                                greetingCompleted = true
                            }
                        },
                        onPlaybackError = {
                            if (showGreeting) {
                                greetingPlaybackFailed = true
                            } else {
                                loopPlaybackFailed = true
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    VikaAnimatedLoopImage(
                        file = slotFile,
                        callerName = callerName,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Bottom vignette + cyber scanline + equalizer bars (untransformed outer HUD layer)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0xBD050910)),
                    startY = size.height * 0.56f,
                    endY = size.height
                )
            )
            val scanY = size.height * scanProgress
            drawLine(
                color = accentTint.copy(alpha = 0.20f),
                start = Offset(0f, scanY),
                end = Offset(size.width, scanY),
                strokeWidth = 1.4f * density
            )

            val bars = 11
            val pillW = size.width * 0.58f
            val pillH = 22f * density
            val pillX = (size.width - pillW) / 2f
            val pillY = size.height - pillH - 10f * density
            drawRoundRect(
                color = Color(0xAA060A11),
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH / 2f, pillH / 2f)
            )
            val step = pillW / (bars + 1)
            val barW = (step * 0.52f).coerceAtLeast(2.2f * density)
            for (b in 0 until bars) {
                val centerWeight = 1f - kotlin.math.abs(b - (bars - 1) / 2f) / 5.5f
                val harmonic = 0.55f + 0.45f * sin(swayPhase * 4.5f + b * 0.85f)
                val amp = (0.14f + activeEnergy * centerWeight * harmonic).coerceIn(0.14f, 0.95f)
                val bh = (pillH * 0.72f) * amp
                val bx = pillX + step * (b + 1) - barW / 2f
                val by = pillY + (pillH - bh) / 2f
                drawRoundRect(
                    color = accentTint,
                    topLeft = Offset(bx, by),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }

        // Top-left encrypted HD badge + live slot status indicator
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xD6070B12),
                border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.55f)),
                modifier = Modifier.testTag("video_hd_aes_badge")
            ) {
                Text(
                    text = "HD • Зашифровано AES-256",
                    color = Color(0xFFE2FDF3),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xC8070B12),
                border = BorderStroke(1.dp, accentTint.copy(alpha = 0.6f))
            ) {
                Text(
                    text = when {
                        showGreeting -> "● ПРИВЕТСТВИЕ"
                        isListening -> "● СЛУШАЮ"
                        isSpeaking -> "● ГОВОРЮ"
                        showLoop -> "● ОЖИДАНИЕ"
                        else -> "● 2.5D ЛИПСИНК"
                    },
                    color = accentTint,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                        .testTag("video_slot_stage_badge")
                )
            }
        }

        // Optional 1-tap replay chip if Greeting slot is configured and finished
        if (greetingEntry != null && greetingCompleted && !greetingPlaybackFailed) {
            Surface(
                onClick = { greetingCompleted = false },
                shape = RoundedCornerShape(999.dp),
                color = Color(0xC8070B12),
                border = BorderStroke(1.dp, Color(0xFFF472B6).copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .size(width = 52.dp, height = 48.dp)
                    .testTag("video_replay_greeting_btn")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "🔁",
                        color = Color(0xFFF9A8D4),
                        fontSize = 14.sp
                    )
                }
            }
        }

        // Top-right 72.dp circular CameraX self-view PiP with 1-tap toggle
        Surface(
            onClick = onToggleSelfCam,
            shape = CircleShape,
            color = Color(0xDC080D18),
            border = BorderStroke(
                width = if (selfCamActive) 2.dp else 1.2.dp,
                color = if (selfCamActive) neonCyan else Color(0xFF475569)
            ),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(72.dp)
                .clip(CircleShape)
                .testTag("video_self_pip_box")
        ) {
            if (selfCamActive) {
                CameraXSelfPipPreview(modifier = Modifier.fillMaxSize())
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Text(
                        text = if (!hasCameraPermission) "📷" else "🚫",
                        fontSize = 18.sp
                    )
                    Text(
                        text = if (!hasCameraPermission) "Селфи" else "Выкл",
                        color = Color(0xFFB6C7D8),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun VikaVideoSlotPlayer(
    file: File,
    isLooping: Boolean,
    onCompleted: () -> Unit,
    onPlaybackError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerGen = remember(file.absolutePath, isLooping) { AtomicInteger(0) }
    var mediaPlayerRef by remember(file.absolutePath, isLooping) { mutableStateOf<MediaPlayer?>(null) }
    var surfaceRef by remember(file.absolutePath, isLooping) { mutableStateOf<Surface?>(null) }

    DisposableEffect(lifecycleOwner, file.absolutePath, isLooping) {
        val observer = LifecycleEventObserver { _, event ->
            val mp = mediaPlayerRef
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { if (mp?.isPlaying == true) mp.pause() }
                Lifecycle.Event.ON_RESUME -> runCatching { mp?.start() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            playerGen.incrementAndGet()
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mediaPlayerRef?.stop() }
            runCatching { mediaPlayerRef?.release() }
            mediaPlayerRef = null
            runCatching { surfaceRef?.release() }
            surfaceRef = null
        }
    }

    AndroidView(
        factory = { viewCtx ->
            TextureView(viewCtx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var videoW = 0
                    private var videoH = 0

                    private fun applyCenterCrop(vw: Int, vh: Int) {
                        if (vw <= 0 || vh <= 0 || videoW <= 0 || videoH <= 0) return
                        val viewRatio = vw.toFloat() / vh.toFloat()
                        val vidRatio = videoW.toFloat() / videoH.toFloat()
                        val sx: Float
                        val sy: Float
                        if (vidRatio > viewRatio) {
                            sx = vidRatio / viewRatio
                            sy = 1f
                        } else {
                            sx = 1f
                            sy = viewRatio / vidRatio
                        }
                        val matrix = Matrix()
                        matrix.setScale(sx, sy, vw / 2f, vh / 2f)
                        setTransform(matrix)
                    }

                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        val myGen = playerGen.incrementAndGet()
                        val s = Surface(st)
                        surfaceRef = s
                        var localPlayer: MediaPlayer? = null
                        runCatching {
                            val mp = MediaPlayer().apply {
                                localPlayer = this
                                setDataSource(file.absolutePath)
                                setSurface(s)
                                this.isLooping = isLooping
                                setVolume(0f, 0f)
                                setOnVideoSizeChangedListener { _, vw, vh ->
                                    if (playerGen.get() != myGen) return@setOnVideoSizeChangedListener
                                    videoW = vw
                                    videoH = vh
                                    post { applyCenterCrop(width, height) }
                                }
                                setOnPreparedListener { player ->
                                    if (playerGen.get() != myGen || mediaPlayerRef !== player) {
                                        runCatching { player.release() }
                                        if (mediaPlayerRef === player) mediaPlayerRef = null
                                        return@setOnPreparedListener
                                    }
                                    videoW = player.videoWidth
                                    videoH = player.videoHeight
                                    player.isLooping = isLooping
                                    player.setVolume(0f, 0f)
                                    post { applyCenterCrop(width, height) }
                                    runCatching { player.start() }.onFailure {
                                        runCatching { player.release() }
                                        if (mediaPlayerRef === player) mediaPlayerRef = null
                                        post { onPlaybackError() }
                                    }
                                }
                                setOnCompletionListener { player ->
                                    if (playerGen.get() != myGen) {
                                        runCatching { player.release() }
                                        return@setOnCompletionListener
                                    }
                                    if (!isLooping) {
                                        runCatching { player.stop() }
                                        runCatching { player.release() }
                                        if (mediaPlayerRef === player) mediaPlayerRef = null
                                        runCatching { surfaceRef?.release() }
                                        surfaceRef = null
                                        post { onCompleted() }
                                    }
                                }
                                setOnErrorListener { player, _, _ ->
                                    runCatching { player.release() }
                                    if (mediaPlayerRef === player) mediaPlayerRef = null
                                    if (playerGen.get() == myGen) {
                                        runCatching { surfaceRef?.release() }
                                        surfaceRef = null
                                        post { onPlaybackError() }
                                    }
                                    true
                                }
                                mediaPlayerRef = this
                                prepareAsync()
                            }
                            localPlayer = mp
                        }.onFailure {
                            runCatching { localPlayer?.release() }
                            if (mediaPlayerRef === localPlayer) mediaPlayerRef = null
                            runCatching { surfaceRef?.release() }
                            surfaceRef = null
                            if (playerGen.get() == myGen) onPlaybackError()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                        applyCenterCrop(w, h)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        playerGen.incrementAndGet()
                        runCatching { mediaPlayerRef?.stop() }
                        runCatching { mediaPlayerRef?.release() }
                        mediaPlayerRef = null
                        runCatching { surfaceRef?.release() }
                        surfaceRef = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        modifier = modifier
    )
}

@Composable
private fun VikaAnimatedLoopImage(
    file: File,
    callerName: String,
    modifier: Modifier = Modifier
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        var animDrawable by remember(file.absolutePath) { mutableStateOf<AnimatedImageDrawable?>(null) }
        DisposableEffect(file.absolutePath) {
            onDispose {
                runCatching { animDrawable?.stop() }
                animDrawable = null
            }
        }
        AndroidView(
            factory = { viewCtx ->
                ImageView(viewCtx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = callerName
                    runCatching {
                        val decoded = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
                        setImageDrawable(decoded)
                        if (decoded is AnimatedImageDrawable) {
                            decoded.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                            decoded.start()
                            animDrawable = decoded
                        }
                    }
                }
            },
            modifier = modifier
        )
    } else {
        val bmp = remember(file.absolutePath) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = callerName,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun CameraXSelfPipPreview(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember(ctx) {
        PreviewView(ctx).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var cameraFailed by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, previewView) {
        var disposed = false
        var boundProvider: ProcessCameraProvider? = null
        var boundPreview: Preview? = null
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            runCatching {
                val provider = future.get()
                if (disposed) {
                    runCatching { provider.unbindAll() }
                    return@addListener
                }
                boundProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                boundPreview = preview
                val selector = if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview)
            }.onFailure {
                if (!disposed) {
                    cameraFailed = true
                }
            }
        }, ContextCompat.getMainExecutor(ctx))

        onDispose {
            disposed = true
            runCatching { boundPreview?.setSurfaceProvider(null) }
            boundPreview = null
            runCatching { boundProvider?.unbindAll() }
            boundProvider = null
        }
    }

    if (cameraFailed) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.background(Color(0xFF0E1726))
        ) {
            Text("📷", fontSize = 18.sp)
        }
    } else {
        AndroidView(
            factory = { previewView },
            modifier = modifier
        )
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

            Canvas(modifier = Modifier.fillMaxSize()) {
                val scanY = size.height * scanProgress
                drawLine(
                    color = accentTint.copy(alpha = 0.22f),
                    start = Offset(0f, scanY),
                    end = Offset(size.width, scanY),
                    strokeWidth = 1.4f * density
                )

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

                if (isSpeaking || isListening || isThinking) {
                    if (isSpeaking && activeEnergy > 0.08f) {
                        val mouthW = (size.width * 0.24f) * (0.88f + activeEnergy * 0.22f)
                        val mouthH = size.height * (0.04f + activeEnergy * 0.09f)
                        val mx = (size.width - mouthW) / 2f
                        val my = size.height * 0.63f - mouthH / 2f
                        drawOval(
                            color = Color(0xBB070B12),
                            topLeft = Offset(mx, my),
                            size = Size(mouthW, mouthH)
                        )
                        drawOval(
                            color = accentTint.copy(alpha = 0.65f + activeEnergy * 0.35f),
                            topLeft = Offset(mx, my),
                            size = Size(mouthW, mouthH),
                            style = Stroke(width = (1.3f + activeEnergy * 0.9f) * density)
                        )
                    }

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
