package com.example

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CoachQuickReplyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        renderFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderFromIntent(intent)
    }

    private fun renderFromIntent(src: Intent) {
        val notifId = src.getIntExtra(CoachScheduler.EXTRA_NOTIF_ID, CoachScheduler.BASE_ALARM_ID)
        val title = src.getStringExtra(CoachScheduler.EXTRA_ORIG_TITLE).orEmpty().ifBlank { "Вика · Тренер" }
        val body = src.getStringExtra(CoachScheduler.EXTRA_ORIG_BODY).orEmpty()
        val sender = src.getStringExtra(CoachScheduler.EXTRA_ORIG_SENDER).orEmpty().ifBlank { "Вика · Тренер" }
        val rewardId = src.getStringExtra(CoachScheduler.EXTRA_ORIG_REWARD_ID).orEmpty()
        val isVideo = src.getBooleanExtra(CoachScheduler.EXTRA_ORIG_IS_VIDEO, false)
        val lockscreenVisible = src.getBooleanExtra(CoachScheduler.EXTRA_LOCKSCREEN_VISIBLE, false)

        val colors = darkColorScheme(
            primary = Color(0xFF03DAC6),
            secondary = Color(0xFFF472B6),
            background = Color(0xFF0D1117),
            surface = Color(0xFF161B22),
            onPrimary = Color(0xFF05070B),
            onSurface = Color(0xFFE6EDF3)
        )

        setContent {
            MaterialTheme(colorScheme = colors) {
                QuickReplyOverlayScreen(
                    notifId = notifId,
                    title = title,
                    body = body,
                    sender = sender,
                    rewardId = rewardId,
                    isVideo = isVideo,
                    lockscreenVisible = lockscreenVisible,
                    onDismiss = { finish() },
                    onOpenChat = {
                        val open = Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            putExtra("open_module", "chat")
                        }
                        startActivity(open)
                        finish()
                    },
                    onOpenReward = {
                        if (rewardId.isNotBlank()) {
                            val viewer = Intent(this, RewardViewerActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                data = Uri.parse("veinytank://reward/$rewardId")
                                putExtra(RewardViewerActivity.EXTRA_REWARD_ID, rewardId)
                                putExtra(RewardViewerActivity.EXTRA_REWARD_TITLE, title)
                                putExtra(RewardViewerActivity.EXTRA_REWARD_BODY, body)
                                putExtra(RewardViewerActivity.EXTRA_REWARD_IS_VIDEO, isVideo)
                                putExtra(RewardViewerActivity.EXTRA_FLAG_SECURE, CoachScheduler.loadConfig(this@CoachQuickReplyActivity).flagSecureEnabled)
                            }
                            startActivity(viewer)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun QuickReplyOverlayScreen(
    notifId: Int,
    title: String,
    body: String,
    sender: String,
    rewardId: String,
    isVideo: Boolean,
    lockscreenVisible: Boolean,
    onDismiss: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenReward: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }

    var draft by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var avatarBmp by remember { mutableStateOf<Bitmap?>(null) }
    var photoBmp by remember { mutableStateOf<Bitmap?>(null) }

    val turns = remember(notifId, body) {
        mutableStateListOf<CoachScheduler.QuickReplyTurn>().apply {
            val saved = CoachScheduler.getQuickReplyThread(notifId)
            if (saved.isNotEmpty()) {
                addAll(saved)
            } else if (body.isNotBlank()) {
                add(CoachScheduler.QuickReplyTurn(sender = sender, text = body, isUser = false))
            }
        }
    }

    LaunchedEffect(rewardId) {
        withContext(Dispatchers.IO) {
            avatarBmp = CoachScheduler.loadCircularCoachAvatar(ctx.applicationContext)
            if (rewardId.isNotBlank()) {
                photoBmp = runCatching {
                    VaultGalleryManager.loadDecryptedPhotoBitmap(ctx.applicationContext, rewardId, thumbOnly = false)
                }.getOrNull()
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(turns.size, isSending) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    fun sendNow() {
        val clean = draft.trim()
        if (clean.isEmpty() || isSending) return
        draft = ""
        isSending = true
        turns.add(CoachScheduler.QuickReplyTurn(sender = "Ты", text = clean, isUser = true))
        scope.launch {
            val (replyText, _) = withContext(Dispatchers.IO) {
                CoachScheduler.handleUserQuickReply(
                    ctx = ctx.applicationContext,
                    notifId = notifId,
                    userReplyRaw = clean,
                    origTitle = title,
                    origBody = body,
                    origSender = sender,
                    openRewardId = rewardId,
                    isVideo = isVideo,
                    lockscreenVisible = lockscreenVisible
                )
            }
            if (replyText.isNotBlank()) {
                turns.add(CoachScheduler.QuickReplyTurn(sender = sender, text = replyText, isUser = false))
            }
            isSending = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss
            )
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {}
                )
                .border(1.dp, Color(0x6603DAC6), RoundedCornerShape(22.dp)),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF141923),
            tonalElevation = 10.dp,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (avatarBmp != null) {
                        Image(
                            bitmap = avatarBmp!!.asImageBitmap(),
                            contentDescription = "Аватар Вики",
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF2B1C2E)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("В", color = Color(0xFFF472B6), fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sender,
                            color = Color(0xFFF472B6),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = title,
                            color = Color(0xFF9FB0C4),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = onOpenChat,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_reply_open_chat_btn")
                    ) {
                        Text("В чат", color = Color(0xFF03DAC6), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("quick_reply_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Закрыть окно ответа",
                            tint = Color(0xFFB8C4D4)
                        )
                    }
                }

                // Scrollable photo + message thread (shrinks automatically above IME!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (photoBmp != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF070A0F))
                                .clickable(onClick = onOpenReward)
                                .testTag("quick_reply_photo_preview"),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = photoBmp!!.asImageBitmap(),
                                contentDescription = if (isVideo) "Кадр видео от Вики" else "Фото от Вики",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 96.dp, max = 210.dp)
                            )
                            if (isVideo) {
                                Surface(
                                    color = Color(0xBB0D1117),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "▶ Видео",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    turns.forEach { turn ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (turn.isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 14.dp,
                                    topEnd = 14.dp,
                                    bottomStart = if (turn.isUser) 14.dp else 4.dp,
                                    bottomEnd = if (turn.isUser) 4.dp else 14.dp
                                ),
                                color = if (turn.isUser) Color(0xFF123C3B) else Color(0xFF1E2634),
                                modifier = Modifier.widthIn(max = 360.dp)
                            ) {
                                Text(
                                    text = turn.text,
                                    color = if (turn.isUser) Color(0xFFE6FFFA) else Color(0xFFE6EDF3),
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    if (isSending) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFFF472B6)
                            )
                            Text("Вика печатает...", color = Color(0xFF9FB0C4), fontSize = 12.sp)
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Pinned bottom composer ALWAYS above keyboard
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 800) draft = it },
                        placeholder = {
                            Text("Напиши ответ Вике...", color = Color(0xFF7D8FA4), fontSize = 14.sp)
                        },
                        minLines = 1,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(onSend = { sendNow() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF03DAC6),
                            unfocusedBorderColor = Color(0xFF314054),
                            focusedTextColor = Color(0xFFE6EDF3),
                            unfocusedTextColor = Color(0xFFE6EDF3),
                            focusedContainerColor = Color(0xFF0D1117),
                            unfocusedContainerColor = Color(0xFF0D1117),
                            cursorColor = Color(0xFF03DAC6)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .testTag("quick_reply_input")
                    )

                    Surface(
                        shape = CircleShape,
                        color = if (draft.trim().isNotEmpty() && !isSending) Color(0xFF03DAC6) else Color(0xFF283242),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = draft.trim().isNotEmpty() && !isSending, onClick = { sendNow() })
                            .testTag("quick_reply_send_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Отправить ответ",
                                tint = if (draft.trim().isNotEmpty() && !isSending) Color(0xFF05070B) else Color(0xFF7D8FA4),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
