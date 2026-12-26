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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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

        internal fun computeCroppedMouthOvalGeometry(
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
                (safeBoxH * imgRatio) to safeBoxH
            } else {
                safeBoxW to (safeBoxW / imgRatio)
            }
            val offX = (safeBoxW - drawW) / 2f
            val offY = (safeBoxH - drawH) / 2f
            val cx = offX + drawW * mouthX.coerceIn(0.10f, 0.90f)
            val cy = offY + drawH * mouthY.coerceIn(0.08f, 0.85f)
            val clampedEnergy = activeEnergy.coerceIn(0f, 1f)
            val mouthW = (drawW * 0.135f).coerceIn(18f * density, 54f * density) * (0.90f + clampedEnergy * 0.24f)
            val mouthH = (3.8f + clampedEnergy * 11.5f) * density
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
                    onAnswer = {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_ANSWER)
                        val hasMic = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasMic) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onDecline = {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_DECLINE)
                        finish()
                    },
                    onHangup = {
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_HANGUP)
                        finish()
                    },
                    onToggleSelfCam = {
                        if (!hasCameraPermission) {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            VikaCallService.dispatchAction(this, VikaCallService.ACTION_TOGGLE_SELF_CAM)
                        }
                    },
                    onBargeIn = {
                        val hasMic = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            VikaCallService.dispatchAction(this, VikaCallService.ACTION_BARGE_IN)
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onQuickReply = { txt ->
                        VikaCallService.dispatchAction(this, VikaCallService.ACTION_SEND_QUICK_REPLY, txt)
                    },
                    onOpenWorkout = {
                        VikaCallService.dispatchAction(
                            this,
                            if (callState.phase == VikaCallService.CallPhase.RINGING) VikaCallService.ACTION_DECLINE else VikaCallService.ACTION_HANGUP
                        )
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                putExtra("open_module", "workout")
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                        )
                        finish()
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

@Composable
internal fun IncomingCallScreen(
    state: VikaCallService.CallUiState,
    hasCameraPermission: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangup: () -> Unit,
    onToggleSelfCam: () -> Unit = {},
    onBargeIn: () -> Unit = {},
    onQuickReply: (String) -> Unit,
    onOpenWorkout: () -> Unit = {},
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
    ) {
        val availH = maxHeight
        val availW = maxWidth
        val isRinging = state.phase == VikaCallService.CallPhase.RINGING

        // Layer 0: Full-bleed edge-to-edge stage (Greeting video -> Photo/Loop on full screen!)
        if (isActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onBargeIn() }
                    .testTag("call_avatar_barge_in")
            ) {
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
                    isFullScreen = true,
                    showSelfPip = state.isVideoMode,
                    boxWidth = availW,
                    boxHeight = availH,
                    neonCyan = neonCyan,
                    neonMagenta = neonMagenta
                )
            }
        } else {
            // Soft full-screen portrait backdrop behind incoming/ended screen
            if (avatarBmp != null) {
                Image(
                    bitmap = avatarBmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (isRinging) 0.42f else 0.25f,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xB8060A12),
                            Color(0x700B1324),
                            Color(0xEA050911)
                        )
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            neonMagenta.copy(alpha = 0.20f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.36f),
                        radius = size.minDimension * 0.72f
                    )
                )
            }
        }

        // Layer 1: Clean gradient scrims so floating HUD & Hangup stay crystal readable over full-screen portrait
        if (isActive) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xBB040812), Color(0x45040812), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.25f
                    )
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0x78040812), Color(0xE8040812)),
                        startY = size.height * 0.58f,
                        endY = size.height
                    )
                )
            }
        }

        // Layer 2: Floating HUD inside safe areas (no transcript box blocking Vika!)
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .align(Alignment.Center)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Status Header (translucent glass pills)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isActive) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xAA070B12),
                            border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("video_hd_aes_badge")
                        ) {
                            Text(
                                text = "AES-256",
                                color = Color(0xFFE2FDF3),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xAA0A1220),
                        border = BorderStroke(
                            1.dp,
                            (if (isActive) neonCyan else neonMagenta).copy(alpha = 0.55f)
                        )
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
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xAA0A1220),
                        border = BorderStroke(1.dp, Color(0x66FFFFFF))
                    ) {
                        Text(
                            text = state.voiceEngineLabel,
                            color = Color(0xFFE2EEFA),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isActive) {
                        val stageColor = when {
                            state.isListening -> Color(0xFF10B981)
                            state.isThinking -> Color(0xFFF59E0B)
                            state.isSpeakingOrPlaying -> neonCyan
                            else -> neonMagenta
                        }
                        val stageText = when {
                            state.isListening -> "● СЛУШАЮ"
                            state.isThinking -> "● ДУМАЮ"
                            state.isSpeakingOrPlaying -> "● ГОВОРЮ"
                            else -> "● НА СВЯЗИ"
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x99070B12),
                            border = BorderStroke(1.dp, stageColor.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = stageText,
                                color = stageColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .padding(horizontal = 7.dp, vertical = 1.dp)
                                    .testTag("video_slot_stage_badge")
                            )
                        }
                    }
                    Text(
                        text = state.scenarioLabel,
                        color = Color(0xFFE2EEFA),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val llmBadge = state.activeLlmLabel.ifBlank { "Оффлайн" }
                val llmLower = llmBadge.lowercase()
                val llmBorder = when {
                    llmLower.contains("nvidia") -> Color(0xFF76B900)
                    llmLower.contains("cloudflare") -> Color(0xFFF38020)
                    llmLower.contains("gemini") -> neonCyan
                    llmLower.contains("оффлайн") -> Color(0xFF64748B)
                    else -> Color(0xFF38BDF8)
                }
                val llmTextColor = when {
                    llmLower.contains("nvidia") -> Color(0xFFB5F248)
                    llmLower.contains("cloudflare") -> Color(0xFFFFB266)
                    llmLower.contains("gemini") -> neonCyan
                    llmLower.contains("оффлайн") -> Color(0xFFCBD5E1)
                    else -> Color(0xFFE0F2FE)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x99080F1C),
                    border = BorderStroke(1.dp, llmBorder.copy(alpha = 0.65f)),
                    modifier = Modifier.testTag("call_pipeline_status_badge")
                ) {
                    val sttBadge = state.activeSttLabel.ifBlank { "🎤 готов" }
                    val labelLine = if (isActive) {
                        "🧠 $llmBadge · $sttBadge"
                    } else {
                        "🧠 $llmBadge"
                    }
                    Text(
                        text = labelLine,
                        color = llmTextColor,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                if (isActive && state.lastTurnLatencyHint.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x88060C16),
                        border = BorderStroke(1.dp, neonCyan.copy(alpha = 0.28f)),
                        modifier = Modifier.testTag("call_latency_badge")
                    ) {
                        Text(
                            text = state.lastTurnLatencyHint,
                            color = Color(0xFFD5F7FF),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Center: open full-screen view during ACTIVE call; glowing ring avatar when RINGING
            if (isActive) {
                Spacer(modifier = Modifier.weight(1f))
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .animateContentSize(),
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .testTag("call_avatar_barge_in")
                    ) {
                        Vika25DPortraitAvatar(
                            avatarBmp = avatarBmp,
                            callerName = state.callerName,
                            isActive = false,
                            isRinging = isRinging,
                            isSpeaking = state.isSpeakingOrPlaying,
                            isListening = state.isListening,
                            isThinking = state.isThinking,
                            speechMouthEnergy = state.speechMouthEnergy,
                            micLevel = state.micLevel,
                            ringScale = ringScale,
                            ringBoxSize = 204.dp,
                            avatarSize = 152.dp,
                            neonCyan = neonCyan,
                            neonMagenta = neonMagenta
                        )
                    }
                    if (state.phraseText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color(0xAA0C1524),
                            border = BorderStroke(1.dp, Color(0x44FFFFFF)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = state.phraseText,
                                color = Color(0xFFF1F5F9),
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
            }

            // Caller name + clean 1-line live status (NO bottom subtitle box!)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Text(
                    text = state.callerName.ifBlank { VikaCallManager.DEFAULT_CALLER_LABEL },
                    color = Color.White,
                    fontSize = if (isActive) 25.sp else 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                val statusSubtitle = when (state.phase) {
                    VikaCallService.CallPhase.RINGING ->
                        if (state.redialNoticeMin > 0) "Сброс = перезвон через ${state.redialNoticeMin} мин 😈" else "Персональный тренер · на связи"
                    VikaCallService.CallPhase.ACTIVE -> when {
                        state.isListening -> "🎙️ Слушаю тебя — говори..."
                        state.isThinking -> "🧠 Думаю..."
                        state.isSpeakingOrPlaying -> "🔊 Говорю... (тапни по экрану, чтобы перебить)"
                        state.voiceStatusHint.isNotBlank() && !state.voiceStatusHint.contains(".ogg", ignoreCase = true) -> state.voiceStatusHint
                        else -> "🎙️ Линия открыта — говори"
                    }
                    else -> "Звонок завершён"
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusSubtitle,
                    color = if (state.isListening) Color(0xFF34D399) else if (state.isSpeakingOrPlaying) neonCyan else Color(0xFFD6E4F2),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isActive && state.lastAutoLogBadge.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xCC06281E),
                        border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.7f)),
                        modifier = Modifier.testTag("call_autolog_badge")
                    ) {
                        Text(
                            text = state.lastAutoLogBadge,
                            color = Color(0xFFD1FAE5),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }

                if (isActive && (state.isListening || state.isSpeakingOrPlaying)) {
                    Spacer(modifier = Modifier.height(4.dp))
                    val barEnergy = (if (state.isSpeakingOrPlaying) state.speechMouthEnergy else state.micLevel).coerceIn(0.08f, 1f)
                    val waveColor = if (state.isListening) Color(0xFF10B981) else neonCyan
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(14.dp)
                    ) {
                        val weights = listOf(0.45f, 0.75f, 1.0f, 0.85f, 1.0f, 0.72f, 0.45f)
                        weights.forEachIndexed { idx, w ->
                            val wavePhase = ((state.elapsedSec * 7 + idx * 2) % 6) / 6f
                            val dyn = (0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin((wavePhase + barEnergy) * Math.PI.toFloat())))
                            val barH = (4f + 10f * barEnergy * w * dyn).coerceIn(4f, 14f)
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(barH.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(waveColor)
                            )
                        }
                    }
                }
            }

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
                    if (state.scenario == "workout") {
                        OutlinedButton(
                            onClick = onOpenWorkout,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .padding(bottom = 6.dp)
                                .testTag("call_open_workout_button")
                        ) {
                            Text(
                                text = "🏋️ К тренировке (сразу открыть)",
                                color = Color(0xFF7DD3FC),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                VikaCallService.CallPhase.ACTIVE -> {
                    var fallbackDraft by remember { mutableStateOf("") }
                    val compactControls = availH < 580.dp
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compactControls) 6.dp else 10.dp)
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
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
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
                                        if (!state.accessibilityConnected) {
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

                        // Pure cellular dialer-style red hangup button pinned at bottom
                        Button(
                            onClick = onHangup,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.2.dp, Color(0xFFFDA4AF).copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (compactControls) 52.dp else 58.dp)
                                .shadow(10.dp, RoundedCornerShape(999.dp))
                                .testTag("call_hangup_button")
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Завершить",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Завершить",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (state.scenario == "workout") {
                            OutlinedButton(
                                onClick = onOpenWorkout,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("call_active_open_workout_button")
                            ) {
                                Text(
                                    text = "🏋️ Завершить и открыть тренировку",
                                    color = Color(0xFF7DD3FC),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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
    isFullScreen: Boolean = false,
    showSelfPip: Boolean = true,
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
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "video_sway"
    )
    val driftPhase by anim.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "video_drift"
    )
    val scanProgress by anim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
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
    // Gentle breathing only (no dizzy shaking of close-up face!)
    val baseScale = if (isFullScreen) 1.05f else 1.02f
    val zoomPulse = baseScale + sin(driftPhase) * 0.010f + activeEnergy * 0.008f
    val panX = sin(swayPhase) * (if (isSpeaking) 3.5f else 2.2f) * density
    val panY = cos(driftPhase) * (if (isSpeaking) 2.0f else 1.4f) * density
    val rotY = sin(swayPhase) * (if (isSpeaking) 1.6f else 1.0f)
    val rotX = sin(driftPhase) * 0.7f
    val rotZ = sin(swayPhase * 0.5f + driftPhase * 0.5f) * (if (isSpeaking) 0.5f else 0.3f)
    val selfCamActive = hasCameraPermission && isSelfCamEnabled

    val stageModifier = if (isFullScreen) {
        Modifier
            .fillMaxSize()
            .background(Color(0xFF060A11))
            .testTag("vika_25d_avatar")
    } else {
        Modifier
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
    }

    Box(modifier = stageModifier) {
        // Unified 2.5D stage box: full-screen portrait + calibrated mouth overlay share exact graphicsLayer matrix
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 16f * density
                    translationX = panX
                    translationY = panY
                    rotationY = rotY
                    rotationX = rotX
                    rotationZ = rotZ
                    scaleX = zoomPulse
                    scaleY = zoomPulse
                }
        ) {
            if (avatarBmp != null) {
                Image(
                    bitmap = avatarBmp.asImageBitmap(),
                    contentDescription = callerName,
                    contentScale = if (isFullScreen) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.radialGradient(listOf(Color(0xFF1F2D45), Color(0xFF0A101B))))
                ) {
                    Text("В", color = accentTint, fontSize = 72.sp, fontWeight = FontWeight.ExtraBold)
                }
            }

            // Holographic reactive lip-aperture anchored inside the same transformed 2.5D coordinate space
            if (activeEntry == null && (isSpeaking || isListening)) {
                Canvas(modifier = Modifier.fillMaxSize().testTag("vika_mouth_canvas")) {
                    val imgW = avatarBmp?.width?.toFloat()?.coerceAtLeast(1f) ?: size.width
                    val imgH = avatarBmp?.height?.toFloat()?.coerceAtLeast(1f) ?: size.height
                    val geom = if (isFullScreen) {
                        IncomingCallActivity.computeCroppedMouthOvalGeometry(
                            boxWidth = size.width,
                            boxHeight = size.height,
                            imageWidth = imgW,
                            imageHeight = imgH,
                            mouthX = mouthX,
                            mouthY = mouthY,
                            density = density,
                            activeEnergy = activeEnergy
                        )
                    } else {
                        IncomingCallActivity.computeFittedMouthOvalGeometry(
                            boxWidth = size.width,
                            boxHeight = size.height,
                            imageWidth = imgW,
                            imageHeight = imgH,
                            mouthX = mouthX,
                            mouthY = mouthY,
                            density = density,
                            activeEnergy = activeEnergy
                        )
                    }
                    val mx = geom.cx - geom.width / 2f
                    val my = geom.cy - geom.height / 2f
                    drawOval(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentTint.copy(alpha = 0.20f + activeEnergy * 0.28f),
                                Color(0x44060A12),
                                Color.Transparent
                            ),
                            center = Offset(geom.cx, geom.cy),
                            radius = maxOf(geom.width, geom.height) * 0.65f
                        ),
                        topLeft = Offset(mx, my),
                        size = Size(geom.width, geom.height)
                    )
                    drawOval(
                        color = accentTint.copy(alpha = 0.35f + activeEnergy * 0.45f),
                        topLeft = Offset(mx, my),
                        size = Size(geom.width, geom.height),
                        style = Stroke(width = (1.1f + activeEnergy * 1.1f) * density)
                    )
                }
            }
        }

        // Single-decoder video stage: Slot 1 Greeting plays 1x -> releases -> transitions into Slot 2 Loop or Full-Screen Photo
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

        // Subtle cyber scanline overlay
        if (!isFullScreen) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val scanY = size.height * scanProgress
                drawLine(
                    color = accentTint.copy(alpha = 0.18f),
                    start = Offset(0f, scanY),
                    end = Offset(size.width, scanY),
                    strokeWidth = 1.4f * density
                )
            }
        }

        // Floating HUD corner badges inside safe areas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (!isFullScreen) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x99070B12),
                        border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.5f)),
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
                        color = Color(0x99070B12),
                        border = BorderStroke(1.dp, accentTint.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = when {
                                showGreeting -> "● ПРИВЕТСТВИЕ"
                                isListening -> "● СЛУШАЮ"
                                isSpeaking -> "● ГОВОРЮ"
                                showLoop -> "● ЖИВОЕ"
                                else -> "● 2.5D"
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
                    if (greetingEntry != null && greetingCompleted && !greetingPlaybackFailed) {
                        Surface(
                            onClick = { greetingCompleted = false },
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x99070B12),
                            border = BorderStroke(1.dp, Color(0xFFF472B6).copy(alpha = 0.65f)),
                            modifier = Modifier
                                .size(width = 48.dp, height = 48.dp)
                                .testTag("video_replay_greeting_btn")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = "🔁", color = Color(0xFFF9A8D4), fontSize = 15.sp)
                            }
                        }
                    }
                }
            } else if (greetingEntry != null && greetingCompleted && !greetingPlaybackFailed) {
                Surface(
                    onClick = { greetingCompleted = false },
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x99070B12),
                    border = BorderStroke(1.dp, Color(0xFFF472B6).copy(alpha = 0.65f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 112.dp)
                        .size(width = 48.dp, height = 48.dp)
                        .testTag("video_replay_greeting_btn")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(text = "🔁", color = Color(0xFFF9A8D4), fontSize = 15.sp)
                    }
                }
            }

            // Top-right circular CameraX self-view PiP tucked below top HUD pills so it never overlaps badges
            if (showSelfPip || selfCamActive) {
                Surface(
                    onClick = onToggleSelfCam,
                    shape = CircleShape,
                    color = Color(0xBB080D18),
                    border = BorderStroke(
                        width = if (selfCamActive) 2.dp else 1.2.dp,
                        color = if (selfCamActive) neonCyan else Color(0x88FFFFFF)
                    ),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = if (isFullScreen) 112.dp else 0.dp)
                        .size(if (isFullScreen) 52.dp else 64.dp)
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
                            Text(text = if (!hasCameraPermission) "📷" else "🚫", fontSize = 16.sp)
                            Text(
                                text = if (!hasCameraPermission) "Селфи" else "Выкл",
                                color = Color(0xFFD6E4F2),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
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
