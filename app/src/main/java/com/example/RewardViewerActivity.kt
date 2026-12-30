package com.example

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.util.concurrent.Executors

/**
 * Direct full-screen viewer for bonus photo/video notifications.
 * Decrypts media from local Android Keystore storage so tapping a bonus push
 * opens the photo or plays the video immediately without requiring the calculator PIN gate.
 */
class RewardViewerActivity : Activity() {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var videoView: VideoView? = null
    private var tempVideoFile: File? = null
    private var rewardId: String = ""
    private var rewardIsVideo: Boolean = false
    private var firstFrameRendered: Boolean = false
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var stallFallbackRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val useFlagSecure = intent?.getBooleanExtra(EXTRA_FLAG_SECURE, true) ?: true
        if (useFlagSecure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        rewardId = intent?.getStringExtra(EXTRA_REWARD_ID)?.trim().orEmpty()
        val titleText = intent?.getStringExtra(EXTRA_REWARD_TITLE)?.trim().orEmpty()
        val bodyText = intent?.getStringExtra(EXTRA_REWARD_BODY)?.trim().orEmpty()
        rewardIsVideo = intent?.getBooleanExtra(EXTRA_REWARD_IS_VIDEO, false) == true ||
            (rewardId.isNotBlank() && VaultGalleryManager.hasEncryptedVideo(applicationContext, rewardId))

        val density = resources.displayMetrics.density
        val padH = (16 * density).toInt()
        val basePadTop = (12 * density).toInt()
        val basePadBot = (12 * density).toInt()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val mediaFrame = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }

        val spinner = ProgressBar(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        val imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            visibility = View.GONE
            contentDescription = "Бонус-фото от Вики"
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        val vv = VideoView(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        videoView = vv
        mediaFrame.addView(imageView)
        mediaFrame.addView(vv)
        mediaFrame.addView(spinner)
        root.addView(mediaFrame)

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(175, 9, 13, 18))
            setPadding(padH, basePadTop, padH, (10 * density).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }
        val titleView = TextView(this).apply {
            text = titleText.ifBlank {
                if (rewardIsVideo) "🎬 Видео-бонус от Вики" else "🎁 Бонус от Вики"
            }
            setTextColor(Color.rgb(244, 114, 182))
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleView)
        root.addView(headerRow)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(175, 9, 13, 18))
            setPadding(padH, (8 * density).toInt(), padH, basePadBot)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        if (bodyText.isNotBlank()) {
            val captionView = TextView(this).apply {
                text = bodyText
                setTextColor(Color.rgb(220, 226, 235))
                textSize = 13f
                maxLines = 4
                setPadding(0, 0, 0, (8 * density).toInt())
            }
            bottomBar.addView(captionView)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val minBtnH = (48 * density).toInt()
        val openAppBtn = Button(this).apply {
            text = "💬 В чат"
            minimumHeight = minBtnH
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (8 * density).toInt()
            }
            setOnClickListener {
                cleanupVideoCache()
                val chatIntent = Intent(this@RewardViewerActivity, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("open_module", "chat")
                }
                startActivity(chatIntent)
                finish()
            }
        }
        val closeBtn = Button(this).apply {
            text = "✕ Закрыть"
            minimumHeight = minBtnH
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                cleanupVideoCache()
                finish()
            }
        }
        btnRow.addView(openAppBtn)
        btnRow.addView(closeBtn)
        bottomBar.addView(btnRow)
        root.addView(bottomBar)

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            headerRow.setPadding(padH, bars.top + basePadTop, padH, (10 * density).toInt())
            bottomBar.setPadding(padH, (8 * density).toInt(), padH, bars.bottom + basePadBot)
            insets
        }

        // Tap anywhere on the photo to hide/show top & bottom overlays for 100% pure full-screen view
        var chromeVisible = true
        imageView.setOnClickListener {
            chromeVisible = !chromeVisible
            val vis = if (chromeVisible) View.VISIBLE else View.GONE
            headerRow.visibility = vis
            bottomBar.visibility = vis
        }

        setContentView(root)

        if (rewardId.isBlank()) {
            spinner.visibility = View.GONE
            Toast.makeText(this, "⚠️ Бонус-кадр не найден", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        ioExecutor.execute {
            if (rewardIsVideo) {
                // Pre-load poster bitmap immediately so user never stares at a blank black surface while decoding video
                val posterBmp = runCatching {
                    VaultGalleryManager.loadDecryptedPhotoBitmap(applicationContext, rewardId, thumbOnly = false)
                }.getOrNull()
                if (posterBmp != null) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed && !firstFrameRendered) {
                            imageView.setImageBitmap(posterBmp)
                            imageView.visibility = View.VISIBLE
                        }
                    }
                }
                val tmp = runCatching {
                    VaultGalleryManager.decryptVideoToTempCacheFile(applicationContext, rewardId)
                }.getOrNull()
                if (tmp == null || !tmp.exists()) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        spinner.visibility = View.GONE
                        if (posterBmp != null) {
                            imageView.setImageBitmap(posterBmp)
                            imageView.visibility = View.VISIBLE
                            Toast.makeText(this, "⚠️ Показана обложка — видео-файл не найден", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "❌ Не удалось открыть бонус", Toast.LENGTH_LONG).show()
                            finish()
                        }
                    }
                    return@execute
                }
                tempVideoFile = tmp
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        cleanupVideoCache()
                        return@runOnUiThread
                    }
                    firstFrameRendered = false
                    // Keep spinner visible over poster until actual video frames start rendering
                    spinner.visibility = View.VISIBLE
                    vv.visibility = View.VISIBLE
                    vv.setZOrderMediaOverlay(false)
                    runCatching {
                        val mc = MediaController(this)
                        mc.setAnchorView(vv)
                        vv.setMediaController(mc)
                    }
                    val fallback = Runnable {
                        if (!isFinishing && !isDestroyed && !firstFrameRendered) {
                            spinner.visibility = View.GONE
                            if (posterBmp != null) {
                                imageView.setImageBitmap(posterBmp)
                                imageView.visibility = View.VISIBLE
                                Toast.makeText(this, "⏳ Видео долго готовится — показана обложка", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    stallFallbackRunnable = fallback
                    uiHandler.postDelayed(fallback, 5500L)

                    vv.setOnInfoListener { _, what, _ ->
                        if (what == android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                            firstFrameRendered = true
                            stallFallbackRunnable?.let { uiHandler.removeCallbacks(it) }
                            spinner.visibility = View.GONE
                            imageView.visibility = View.GONE
                        }
                        false
                    }
                    vv.setOnPreparedListener { mp ->
                        mp.isLooping = true
                        runCatching { vv.start() }
                        // Fallback if device decoder doesn't emit MEDIA_INFO_VIDEO_RENDERING_START
                        uiHandler.postDelayed({
                            if (!isFinishing && !isDestroyed && vv.isPlaying) {
                                firstFrameRendered = true
                                stallFallbackRunnable?.let { uiHandler.removeCallbacks(it) }
                                spinner.visibility = View.GONE
                                imageView.visibility = View.GONE
                            }
                        }, 350L)
                    }
                    vv.setOnErrorListener { _, _, _ ->
                        stallFallbackRunnable?.let { uiHandler.removeCallbacks(it) }
                        spinner.visibility = View.GONE
                        vv.visibility = View.GONE
                        if (posterBmp != null) {
                            imageView.setImageBitmap(posterBmp)
                            imageView.visibility = View.VISIBLE
                            Toast.makeText(this, "⚠️ Кодек видео не поддерживается — показана обложка", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(this, "⚠️ Кодек видео не поддерживается", Toast.LENGTH_LONG).show()
                        }
                        true
                    }
                    vv.setVideoPath(tmp.absolutePath)
                }
            } else {
                val bmp = runCatching {
                    VaultGalleryManager.loadDecryptedPhotoBitmap(applicationContext, rewardId, thumbOnly = false)
                }.getOrNull()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    spinner.visibility = View.GONE
                    if (bmp != null) {
                        imageView.setImageBitmap(bmp)
                        imageView.visibility = View.VISIBLE
                    } else {
                        Toast.makeText(this, "❌ Не удалось расшифровать фото", Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            }
        }
    }

    private fun cleanupVideoCache() {
        stallFallbackRunnable?.let { uiHandler.removeCallbacks(it) }
        stallFallbackRunnable = null
        runCatching { videoView?.stopPlayback() }
        tempVideoFile?.let { f ->
            tempVideoFile = null
            runCatching { VaultGalleryManager.shredTempFile(f) }
        }
        runCatching { VaultGalleryManager.wipeRewardPlayCache(applicationContext) }
    }

    override fun onPause() {
        super.onPause()
        runCatching { videoView?.pause() }
    }

    override fun onResume() {
        super.onResume()
        val f = tempVideoFile
        if (rewardIsVideo && f != null && f.exists()) {
            runCatching {
                videoView?.let { vv ->
                    if (!vv.isPlaying && firstFrameRendered) vv.start()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Shred only when actually finishing (not on transient shade pulls / screen lock flicker)
        if (isFinishing && !isChangingConfigurations) {
            cleanupVideoCache()
        }
    }

    override fun onDestroy() {
        cleanupVideoCache()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_REWARD_ID = "reward_id"
        const val EXTRA_REWARD_TITLE = "reward_title"
        const val EXTRA_REWARD_BODY = "reward_body"
        const val EXTRA_REWARD_IS_VIDEO = "reward_is_video"
        const val EXTRA_FLAG_SECURE = "flag_secure"
    }
}
