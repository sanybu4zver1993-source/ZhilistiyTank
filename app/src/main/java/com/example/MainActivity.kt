package com.example

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class MainActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var bridgeRef: WebAppInterface? = null
    private lateinit var vaultManager: VaultManager
    private var emergencyFallbackActive = false

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPhotoCallbackName: String? = null
    private var pendingPhotoSessionGen: Long = -1L
    private var pendingPhotoMaxDim: Int = 1024
    private var pendingGallerySaveId: String? = null
    private var pendingCameraFile: File? = null
    private var pendingVoiceCallbackName: String? = null
    private var pendingVoiceSessionGen: Long = -1L
    private var pendingTankgalCallbackName: String? = null
    private var pendingTankgalSessionGen: Long = -1L
    private var pendingTankgalPass: String? = null
    private var pendingTankgalMetaJson: String? = null
    private var pendingMonolithCallbackName: String? = null
    private var pendingMonolithSessionGen: Long = -1L
    private var pendingMonolithPass: String? = null
    private var pendingVikaAudioCallbackName: String? = null
    private var pendingVikaAudioCategory: String = "general"
    private var pendingVikaAudioSessionGen: Long = -1L
    private var pendingVikaFolderCallbackName: String? = null
    private var pendingVikaFolderCategory: String = "auto"
    private var pendingVikaFolderSessionGen: Long = -1L
    private var pendingVikaVideoCallbackName: String? = null
    private var pendingVikaVideoSlot: String = VikaCallManager.SLOT_VIDEO_LOOP
    private var pendingVikaVideoSessionGen: Long = -1L
    private var pendingExMediaId: String = ""
    private var pendingExMediaSessionGen: Long = -1L
    private var pendingRewardVideoId: String = ""
    private var activeRewardVideoDialog: android.app.Dialog? = null
    private var pendingMicCallbackName: String? = null
    private var pendingPvtCallbackName: String? = null
    private var pendingPvtSessionGen: Long = -1L

    private var awaitingSystemResult = false
    private var systemResultDeadlineMs = 0L

    @Volatile
    private var flagSecureEnabled = true
    @Volatile
    private var backgroundAutoLockSec = 180L
    private var backgroundedAtElapsedMs = 0L
    @Volatile
    private var pendingOpenModule: String = ""
    @Volatile
    private var pendingOpenRewardId: String = ""
    @Volatile
    private var lastSensitiveClipHash: String = ""

    private fun deepLinkPrefs() = getSharedPreferences("tank_pending_deeplink", Context.MODE_PRIVATE)

    private fun savePendingDeepLink(mod: String? = null, rewardId: String? = null) {
        val now = System.currentTimeMillis()
        val ed = deepLinkPrefs().edit()
        if (mod != null) {
            pendingOpenModule = mod
            if (mod.isNotBlank()) ed.putString("mod", mod).putLong("mod_ts", now)
            else ed.remove("mod").remove("mod_ts")
        }
        if (rewardId != null) {
            pendingOpenRewardId = rewardId
            if (rewardId.isNotBlank()) ed.putString("rw", rewardId).putLong("rw_ts", now)
            else ed.remove("rw").remove("rw_ts")
        }
        ed.apply()
    }

    internal fun clearPendingDeepLinks(clearModule: Boolean = true, clearReward: Boolean = true) {
        savePendingDeepLink(
            mod = if (clearModule) "" else null,
            rewardId = if (clearReward) "" else null
        )
    }

    private fun restorePendingDeepLinks(savedInstanceState: Bundle?) {
        val ttlMs = 10L * 60L * 1000L
        val now = System.currentTimeMillis()
        val prefs = deepLinkPrefs()
        if (pendingOpenModule.isBlank()) {
            val fromBundle = savedInstanceState?.getString("pending_open_module")?.trim().orEmpty()
            val modTs = prefs.getLong("mod_ts", 0L)
            val fromPrefs = if (modTs > 0L && (now - modTs) <= ttlMs) prefs.getString("mod", "").orEmpty().trim() else ""
            val picked = fromBundle.ifBlank { fromPrefs }
            if (picked.isNotBlank()) pendingOpenModule = picked
            else if (modTs > 0L && (now - modTs) > ttlMs) prefs.edit().remove("mod").remove("mod_ts").apply()
        }
        if (pendingOpenRewardId.isBlank()) {
            val fromBundle = savedInstanceState?.getString("pending_open_reward_id")?.trim().orEmpty()
            val rwTs = prefs.getLong("rw_ts", 0L)
            val fromPrefs = if (rwTs > 0L && (now - rwTs) <= ttlMs) prefs.getString("rw", "").orEmpty().trim() else ""
            val picked = fromBundle.ifBlank { fromPrefs }
            if (picked.isNotBlank()) pendingOpenRewardId = picked
            else if (rwTs > 0L && (now - rwTs) > ttlMs) prefs.edit().remove("rw").remove("rw_ts").apply()
        }
    }

    internal fun clearPendingDeepLinksAfterUnlockJson(resJson: String) {
        val obj = runCatching { JSONObject(resJson) }.getOrNull() ?: return
        val status = obj.optString("status", "")
        if (status == "WIPED") {
            clearPendingDeepLinks(clearModule = true, clearReward = true)
            return
        }
        if (status == "OK" && obj.optInt("slot", -1) != 0) {
            clearPendingDeepLinks(clearModule = false, clearReward = true)
        }
    }

    private lateinit var filePickerLauncher: ActivityResultLauncher<String>
    private lateinit var foodPhotoPickerLauncher: ActivityResultLauncher<PickVisualMediaRequest>
    private lateinit var foodCameraLauncher: ActivityResultLauncher<Uri>
    private lateinit var voiceFoodLauncher: ActivityResultLauncher<Intent>
    private lateinit var tankgalExportLauncher: ActivityResultLauncher<String>
    private lateinit var tankgalImportLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var monolithExportLauncher: ActivityResultLauncher<Intent>
    private lateinit var monolithImportLauncher: ActivityResultLauncher<Intent>
    private lateinit var monolithShareLauncher: ActivityResultLauncher<Intent>
    private lateinit var vikaAudioImportLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var vikaFolderImportLauncher: ActivityResultLauncher<Uri?>
    private lateinit var vikaVideoLoopPickerLauncher: ActivityResultLauncher<PickVisualMediaRequest>
    private lateinit var exMediaPickerLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var nativePvtLauncher: ActivityResultLauncher<Intent>
    private lateinit var notifPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var micPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var automationPermLauncher: ActivityResultLauncher<Array<String>>
    private var blackoutReceiverRegistered = false

    private val blackoutUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            mainHandler.post {
                if (action == CoachScheduler.ACTION_COACH_PUSH_POSTED) {
                    webViewRef?.evaluateJavascript(
                        "window.drainNativeCoachMessages && window.drainNativeCoachMessages(true);",
                        null
                    )
                } else {
                    webViewRef?.evaluateJavascript(
                        "window.onNativeBlackoutUpdated && window.onNativeBlackoutUpdated();",
                        null
                    )
                }
            }
        }
    }

    private val imageExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun launchExternalSystemFlow(ttlMs: Long = 90_000L, block: () -> Unit) {
        awaitingSystemResult = true
        systemResultDeadlineMs = SystemClock.elapsedRealtime() + ttlMs
        try {
            block()
        } catch (e: Exception) {
            awaitingSystemResult = false
            systemResultDeadlineMs = 0L
            throw e
        }
    }

    private fun clearExternalFlowGrace() {
        awaitingSystemResult = false
        systemResultDeadlineMs = 0L
    }

    internal fun wipePendingCameraFileOnLock() {
        val f = pendingCameraFile
        pendingCameraFile = null
        f?.let { runCatching { it.delete() } }
        runCatching {
            val camDir = File(cacheDir, "camera_temp")
            if (camDir.exists() && camDir.isDirectory) {
                camDir.listFiles()?.forEach { runCatching { it.delete() } }
            }
        }
    }

    private fun isCameraGraceActiveNow(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        awaitingSystemResult && systemResultDeadlineMs > 0L && nowElapsedMs <= systemResultDeadlineMs

    private fun invokeJsCallback(callbackName: String, argJsonLiteral: String) {
        val safeName = callbackName.replace(Regex("[^a-zA-Z0-9_$.]"), "")
        if (safeName.isBlank()) return
        val quoted = JSONObject.quote(argJsonLiteral)
        mainHandler.post {
            webViewRef?.evaluateJavascript("window['$safeName'] && window['$safeName']($quoted);", null)
        }
    }

    override fun attachBaseContext(newBase: Context?) {
        super.attachBaseContext(newBase)
        if (newBase != null) {
            runCatching {
                TankCrashLogger.installGlobalHandler(newBase.applicationContext ?: newBase)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            )
        }

        runCatching { TankCrashLogger.installGlobalHandler(applicationContext) }
        if (maybeShowRecentFatalCrashFallback()) {
            return
        }
        runCatching { ResilientNetwork.init(applicationContext) }
            .onFailure { TankCrashLogger.recordNonFatal(applicationContext, "MainActivity.onCreate:ResilientNetwork", it) }
        vaultManager = try {
            VaultManager(applicationContext)
        } catch (t: Throwable) {
            TankCrashLogger.recordCrash(applicationContext, "MainActivity.onCreate:VaultManager", t)
            showEmergencyStartupFallback("Ошибка инициализации хранилища (VaultManager).", t)
            return
        }
        runCatching { vaultManager.completePendingWipeIfAny() }
            .onFailure { TankCrashLogger.recordNonFatal(applicationContext, "MainActivity.onCreate:completePendingWipe", it) }
        runCatching { VaultProcessBridge.ensureBoundAsync(applicationContext) }
            .onFailure { TankCrashLogger.recordNonFatal(applicationContext, "MainActivity.onCreate:VaultProcessBridge", it) }
        if (savedInstanceState == null) {
            runCatching { wipePendingCameraFileOnLock() }
            runCatching { VaultGalleryManager.wipeRewardPlayCache(applicationContext) }
                .onFailure { TankCrashLogger.recordNonFatal(applicationContext, "MainActivity.onCreate:wipeRewardPlayCache", it) }
            runCatching { cleanupBackupShareDir(applicationContext, deleteAll = false) }
        }
        runCatching { restorePendingDeepLinks(savedInstanceState) }
        runCatching { setFlagSecureInternal(false) }
        runCatching { updateStealthTaskDescription(VaultManager.hasActiveSession()) }

        try {
            filePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            clearExternalFlowGrace()
            val cb = filePathCallback
            filePathCallback = null
            if (cb != null) {
                cb.onReceiveValue(if (uri != null) arrayOf(uri) else null)
            }
        }

        foodPhotoPickerLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            clearExternalFlowGrace()
            val cbName = pendingPhotoCallbackName
            val capturedGen = pendingPhotoSessionGen
            val targetMaxDim = pendingPhotoMaxDim.coerceIn(128, 1280)
            val galleryId = pendingGallerySaveId
            pendingPhotoCallbackName = null
            pendingPhotoSessionGen = -1L
            pendingPhotoMaxDim = 1024
            pendingGallerySaveId = null
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }

            if (uri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else if (galleryId != null) {
                        if (VaultManager.getActiveSlot() != 0) {
                            JSONObject().put("ok", false).put("error", "Галерея доступна только в основном контуре").toString()
                        } else {
                            val saveObj = VaultGalleryManager.saveEncryptedPhotoFromUri(applicationContext, galleryId, uri, targetMaxDim)
                            if (saveObj.optBoolean("ok", false)) {
                                val thumbObj = VaultGalleryManager.loadDecryptedPhotoBase64(applicationContext, galleryId, true)
                                saveObj.put("thumbBase64", thumbObj.optString("base64", ""))
                            }
                            saveObj.toString()
                        }
                    } else {
                        val b64 = decodeAndCompressUriToBase64(applicationContext, uri, targetMaxDim)
                        if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                            JSONObject().put("ok", false).put("locked", true).toString()
                        } else if (b64 != null) {
                            JSONObject().put("ok", true).put("base64", b64).put("mimeType", "image/jpeg").toString()
                        } else {
                            JSONObject().put("ok", false).put("error", "Не удалось декодировать фото").toString()
                        }
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка сжатия фото").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        foodCameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            clearExternalFlowGrace()
            val cbName = pendingPhotoCallbackName
            val capturedGen = pendingPhotoSessionGen
            val targetMaxDim = pendingPhotoMaxDim.coerceIn(128, 1280)
            val galleryId = pendingGallerySaveId
            val tempFile = pendingCameraFile
            pendingPhotoCallbackName = null
            pendingPhotoSessionGen = -1L
            pendingPhotoMaxDim = 1024
            pendingGallerySaveId = null
            pendingCameraFile = null
            if (cbName == null) {
                tempFile?.delete()
                return@registerForActivityResult
            }

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                tempFile?.delete()
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }

            if (!success || tempFile == null || !tempFile.exists() || tempFile.length() == 0L) {
                tempFile?.delete()
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else if (galleryId != null) {
                        if (VaultManager.getActiveSlot() != 0) {
                            JSONObject().put("ok", false).put("error", "Галерея доступна только в основном контуре").toString()
                        } else {
                            val saveObj = VaultGalleryManager.saveEncryptedPhotoFromUri(applicationContext, galleryId, Uri.fromFile(tempFile), targetMaxDim)
                            if (saveObj.optBoolean("ok", false)) {
                                val thumbObj = VaultGalleryManager.loadDecryptedPhotoBase64(applicationContext, galleryId, true)
                                saveObj.put("thumbBase64", thumbObj.optString("base64", ""))
                            }
                            saveObj.toString()
                        }
                    } else {
                        val b64 = decodeAndCompressUriToBase64(applicationContext, Uri.fromFile(tempFile), targetMaxDim)
                        if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                            JSONObject().put("ok", false).put("locked", true).toString()
                        } else if (b64 != null) {
                            JSONObject().put("ok", true).put("base64", b64).put("mimeType", "image/jpeg").toString()
                        } else {
                            JSONObject().put("ok", false).put("error", "Не удалось декодировать снимок").toString()
                        }
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка сжатия снимка").toString()
                } finally {
                    tempFile.delete()
                }
                invokeJsCallback(cbName, res)
            }
        }

        voiceFoodLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            clearExternalFlowGrace()
            val cbName = pendingVoiceCallbackName
            val capturedGen = pendingVoiceSessionGen
            pendingVoiceCallbackName = null
            pendingVoiceSessionGen = -1L
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }

            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull()?.trim() ?: ""
            val payload = if (result.resultCode == RESULT_OK && text.isNotEmpty()) {
                JSONObject().put("ok", true).put("text", text).toString()
            } else {
                JSONObject()
                    .put("ok", false)
                    .put("cancelled", result.resultCode == RESULT_CANCELED)
                    .toString()
            }
            invokeJsCallback(cbName, payload)
        }

        tankgalExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            clearExternalFlowGrace()
            val cbName = pendingTankgalCallbackName
            val capturedGen = pendingTankgalSessionGen
            val pass = pendingTankgalPass ?: ""
            val metaJson = pendingTankgalMetaJson ?: "[]"
            clearPendingTankgalState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            if (uri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else {
                        contentResolver.openOutputStream(uri, "w")?.use { outStream ->
                            VaultGalleryManager.exportEncryptedGalleryArchive(applicationContext, metaJson, pass, outStream).toString()
                        } ?: JSONObject().put("ok", false).put("error", "Не удалось открыть файл для записи").toString()
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка экспорта .tankgal").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        tankgalImportLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            clearExternalFlowGrace()
            val cbName = pendingTankgalCallbackName
            val capturedGen = pendingTankgalSessionGen
            val pass = pendingTankgalPass ?: ""
            clearPendingTankgalState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            if (uri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else {
                        contentResolver.openInputStream(uri)?.use { inStream ->
                            VaultGalleryManager.importEncryptedGalleryArchive(applicationContext, pass, inStream).toString()
                        } ?: JSONObject().put("ok", false).put("error", "Не удалось открыть файл .tankgal").toString()
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка импорта .tankgal").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        monolithExportLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            clearExternalFlowGrace()
            val cbName = pendingMonolithCallbackName
            val capturedGen = pendingMonolithSessionGen
            val pass = pendingMonolithPass ?: ""
            clearPendingMonolithState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
            if (uri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                var rawVaultBytes: ByteArray? = null
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else {
                        bridgeRef?.awaitPendingVaultWrites()
                        rawVaultBytes = vaultManager.exportActiveSlotRawJsonWithKeyRing()
                        val payloadBytes = rawVaultBytes
                        if (payloadBytes == null) {
                            JSONObject().put("ok", false).put("error", "Не удалось прочитать зашифрованный сейф для монолит-бэкапа").toString()
                        } else {
                            contentResolver.openOutputStream(uri, "w")?.use { outStream ->
                                MonolithBackupManager.exportMonolithArchive(applicationContext, pass, payloadBytes, outStream).toString()
                            } ?: JSONObject().put("ok", false).put("error", "Не удалось открыть файл .tankmon для записи").toString()
                        }
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка экспорта .tankmon").toString()
                } finally {
                    rawVaultBytes?.fill(0)
                }
                invokeJsCallback(cbName, res)
            }
        }

        monolithImportLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            clearExternalFlowGrace()
            val cbName = pendingMonolithCallbackName
            val capturedGen = pendingMonolithSessionGen
            val pass = pendingMonolithPass ?: ""
            clearPendingMonolithState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
            if (uri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else {
                        contentResolver.openInputStream(uri)?.use { inStream ->
                            MonolithBackupManager.importMonolithArchive(applicationContext, pass, inStream) { rawVaultBytes ->
                                vaultManager.importActiveSlotFromMonolith(rawVaultBytes)
                            }.toString()
                        } ?: JSONObject().put("ok", false).put("error", "Не удалось открыть файл .tankmon").toString()
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка импорта .tankmon").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        monolithShareLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            clearExternalFlowGrace()
        }

        vikaAudioImportLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            clearExternalFlowGrace()
            val cbName = pendingVikaAudioCallbackName
            val category = pendingVikaAudioCategory
            val capturedGen = pendingVikaAudioSessionGen
            clearPendingVikaAudioState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            if (uris.isNullOrEmpty()) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else {
                        VikaCallManager.importClipsFromUris(applicationContext, uris, category).toString()
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка импорта аудио").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        vikaFolderImportLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
            clearExternalFlowGrace()
            val cbName = pendingVikaFolderCallbackName
            val category = pendingVikaFolderCategory
            val capturedGen = pendingVikaFolderSessionGen
            clearPendingVikaAudioState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            if (treeUri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else {
                        VikaCallManager.importClipsFromTreeUri(applicationContext, treeUri, category).toString()
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка импорта папки").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        vikaVideoLoopPickerLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            clearExternalFlowGrace()
            val cbName = pendingVikaVideoCallbackName
            val targetSlot = pendingVikaVideoSlot
            val targetRewardId = pendingRewardVideoId
            val capturedGen = pendingVikaVideoSessionGen
            clearPendingVikaAudioState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            if (uri == null) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("cancelled", true).toString())
                return@registerForActivityResult
            }

            imageExecutor.execute {
                val res = try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        JSONObject().put("ok", false).put("locked", true).toString()
                    } else if (targetSlot == "reward_video") {
                        VaultGalleryManager.saveEncryptedVideoFromUri(applicationContext, targetRewardId, uri).toString()
                    } else if (targetSlot == VikaCallManager.SLOT_VIDEO_GREETING) {
                        VikaCallManager.importVideoGreetingFromUri(applicationContext, uri).toString()
                    } else {
                        VikaCallManager.importVideoLoopFromUri(applicationContext, uri).toString()
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "Ошибка импорта видео").toString()
                }
                invokeJsCallback(cbName, res)
            }
        }

        exMediaPickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            clearExternalFlowGrace()
            val exId = pendingExMediaId
            val expectedGen = pendingExMediaSessionGen
            pendingExMediaId = ""
            pendingExMediaSessionGen = -1L
            if (uri == null || exId.isBlank() || expectedGen != VaultManager.getSessionGeneration()) return@registerForActivityResult
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) return@registerForActivityResult
            val safeId = exId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(48)
            if (safeId.isBlank()) return@registerForActivityResult
            imageExecutor.execute {
                var tmpFile: File? = null
                var errorMessage: String? = null
                val ok = runCatching {
                    val dir = File(noBackupFilesDir, "ex_media").apply { mkdirs() }
                    val temp = File(dir, "$safeId.tmp")
                    tmpFile = temp
                    val maxBytes = MAX_EXERCISE_MEDIA_BYTES
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(temp).use { output ->
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                total += r
                                if (total > maxBytes) {
                                    errorMessage = "Файл больше 100 МБ — обрежь или сожми ролик"
                                    throw IllegalStateException(errorMessage)
                                }
                                output.write(buf, 0, r)
                            }
                            output.fd.sync()
                        }
                    } ?: run {
                        errorMessage = "Не удалось прочитать выбранный файл"
                        return@runCatching false
                    }

                    val header = ByteArray(64)
                    val headerLen = temp.inputStream().use { it.read(header) }
                    if (headerLen < 8) {
                        errorMessage = "Файл повреждён или слишком маленький"
                        return@runCatching false
                    }
                    val headAscii = String(header, 0, headerLen, Charsets.ISO_8859_1).trimStart().lowercase()
                    if (headAscii.startsWith("<svg") || headAscii.startsWith("<?xml") ||
                        headAscii.startsWith("<!doctype") || headAscii.startsWith("<html") ||
                        headAscii.contains("<svg")
                    ) {
                        errorMessage = "Формат не поддерживается (нужно MP4/WebM видео или GIF/PNG/JPG/WebP)"
                        return@runCatching false
                    }

                    val ext = detectSafeExerciseMediaExt(header, headerLen)
                    if (ext == null) {
                        errorMessage = "Неподдерживаемый формат: используй MP4, WebM, MOV, GIF, WebP, PNG или JPG"
                        return@runCatching false
                    }
                    if (ext == "webp" || ext == "gif" || ext == "png" || ext == "jpg") {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(temp.absolutePath, opts)
                        if (opts.outWidth <= 0 || opts.outHeight <= 0 || opts.outWidth > 4096 || opts.outHeight > 4096) {
                            errorMessage = "Картинка повреждена или больше 4096×4096"
                            return@runCatching false
                        }
                    } else if (ext == "mp4" || ext == "webm") {
                        val durationMs = extractExerciseVideoDurationMs(temp)
                        if (durationMs > MAX_EXERCISE_VIDEO_DURATION_MS) {
                            val sec = durationMs / 1000L
                            errorMessage = "Видео ${sec} сек длиннее 65 сек — обрежь ролик до 60 сек"
                            return@runCatching false
                        }
                    }

                    dir.listFiles()?.filter { it.isFile && it.name.startsWith("${safeId}.") && it != temp }?.forEach { it.delete() }
                    val dest = File(dir, "$safeId.$ext")
                    temp.renameTo(dest)
                }.getOrElse { err ->
                    if (errorMessage == null) errorMessage = err.message ?: "Не удалось сохранить файл"
                    false
                }
                if (!ok) {
                    runCatching { tmpFile?.delete() }
                    val quotedErr = JSONObject.quote(errorMessage ?: "Не удалось прикрепить видео/картинку")
                    mainHandler.post {
                        webViewRef?.evaluateJavascript(
                            "window.onExerciseMediaError && window.onExerciseMediaError($quotedErr);",
                            null
                        )
                    }
                } else {
                    val quoted = JSONObject.quote(safeId)
                    mainHandler.post {
                        webViewRef?.evaluateJavascript(
                            "window.onExerciseMediaUpdated && window.onExerciseMediaUpdated($quoted);",
                            null
                        )
                    }
                }
            }
        }

        notifPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            clearExternalFlowGrace()
        }

        micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            clearExternalFlowGrace()
            val cbName = pendingMicCallbackName
            pendingMicCallbackName = null
            if (!cbName.isNullOrBlank()) {
                invokeJsCallback(cbName, JSONObject().put("ok", true).put("granted", granted).toString())
            }
        }

        automationPermLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            clearExternalFlowGrace()
            mainHandler.post {
                webViewRef?.evaluateJavascript(
                    "window.refreshAutomationStatusUI && window.refreshAutomationStatusUI();",
                    null
                )
            }
        }

        nativePvtLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            clearExternalFlowGrace()
            val cbName = pendingPvtCallbackName
            val capturedGen = pendingPvtSessionGen
            clearPendingPvtState()
            if (cbName == null) return@registerForActivityResult

            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen) {
                invokeJsCallback(cbName, JSONObject().put("ok", false).put("locked", true).toString())
                return@registerForActivityResult
            }
            val rawJson = result.data?.getStringExtra(NativePvtActivity.EXTRA_PVT_RESULT_JSON)
            val payload = if (result.resultCode == RESULT_OK && !rawJson.isNullOrBlank()) {
                rawJson
            } else {
                JSONObject()
                    .put("ok", false)
                    .put("cancelled", result.resultCode == RESULT_CANCELED || rawJson.isNullOrBlank())
                    .toString()
            }
            invokeJsCallback(cbName, payload)
        }
        } catch (t: Throwable) {
            TankCrashLogger.recordCrash(applicationContext, "MainActivity.onCreate:registerLaunchers", t)
            showEmergencyStartupFallback("Ошибка регистрации системных экранов (ActivityResult).", t)
            return
        }

        runCatching {
            val filter = IntentFilter().apply {
                addAction(BlackoutManager.ACTION_BLACKOUT_UPDATED)
                addAction(CoachScheduler.ACTION_COACH_PUSH_POSTED)
            }
            ContextCompat.registerReceiver(
                this,
                blackoutUpdateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            blackoutReceiverRegistered = true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                runCatching {
                    launchExternalSystemFlow {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }.onFailure {
                    TankCrashLogger.recordNonFatal(applicationContext, "MainActivity.onCreate:notifPerm", it)
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = webViewRef
                if (wv == null) {
                    moveTaskToBack(true)
                    return
                }
                wv.evaluateJavascript("window.handleHardwareBack ? window.handleHardwareBack() : 'MINIMIZE';") { raw ->
                    val action = raw?.trim('"') ?: "MINIMIZE"
                    if (action == "MINIMIZE") {
                        moveTaskToBack(true)
                    }
                }
            }
        })

        runCatching {
            setContent {
                MyApplicationTheme {
                    AndroidView(
                        factory = { ctx ->
                            try {
                                val exMediaDir = File(ctx.noBackupFilesDir, "ex_media").apply { mkdirs() }
                                val assetLoader = WebViewAssetLoader.Builder()
                                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                                    .addPathHandler("/exmedia/", WebViewAssetLoader.InternalStoragePathHandler(ctx, exMediaDir))
                                    .build()

                                WebView(ctx).apply {
                            webViewRef = this
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(AndroidColor.parseColor("#0D1117"))
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
                            }
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                                mediaPlaybackRequiresUserGesture = false
                                allowFileAccess = false
                                allowContentAccess = false
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                saveFormData = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    safeBrowsingEnabled = false
                                }
                            }

                            VaultManager.webViewWipeHook = {
                                webViewRef?.clearCache(true)
                                webViewRef?.clearHistory()
                                webViewRef?.clearFormData()
                            }
                            VaultManager.panicStopActiveMediaHook = {
                                bridgeRef?.cancelPendingUnlock()
                                mainHandler.post {
                                    wipePendingCameraFileOnLock()
                                    dismissAndWipeRewardVideoDialog()
                                    runCatching {
                                        startService(Intent(this@MainActivity, VikaCallService::class.java).apply {
                                            action = VikaCallService.ACTION_HANGUP
                                        })
                                    }
                                    runCatching { VikaBriefingManager.shutdown() }
                                }
                            }

                            val bridge = WebAppInterface(this@MainActivity, this, vaultManager)
                            bridgeRef = bridge
                            addJavascriptInterface(bridge, "AndroidBridge")

                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): WebResourceResponse? {
                                    val url = request.url ?: return WebResourceResponse(
                                        "text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))
                                    )
                                    val scheme = url.scheme.orEmpty().lowercase()
                                    if (scheme == "data" || scheme == "blob") {
                                        return null
                                    }
                                    if (scheme == "https" && url.host == "appassets.androidplatform.net") {
                                        if (url.path?.startsWith("/exmedia/") == true) {
                                            return serveExerciseMediaRequest(ctx, url, request.requestHeaders)
                                        }
                                        return assetLoader.shouldInterceptRequest(url)
                                    }
                                    return WebResourceResponse(
                                        "text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))
                                    )
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): Boolean {
                                    val url = request.url ?: return true
                                    return !(url.scheme == "https" && url.host == "appassets.androidplatform.net")
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    val didCrash = detail?.didCrash() == true
                                    Log.w("UiHost", "WebView renderer gone (didCrash=$didCrash)")
                                    TankCrashLogger.recordNonFatal(
                                        applicationContext,
                                        "WebView.onRenderProcessGone",
                                        null,
                                        "didCrash=$didCrash"
                                    )
                                    val p = getSharedPreferences("diag_event_state", Context.MODE_PRIVATE)
                                    val now = System.currentTimeMillis()
                                    val lastTs = p.getLong("last_wv_gone_ts", 0L)
                                    p.edit().putLong("last_wv_gone_ts", now).apply()
                                    if (lastTs > 0L && (now - lastTs) < 15_000L) {
                                        mainHandler.post {
                                            showEmergencyStartupFallback(
                                                "WebView crashed twice in a row (didCrash=$didCrash).\nПопробуй обновить Android System WebView или очистить кэш приложения.",
                                                null
                                            )
                                        }
                                    } else {
                                        mainHandler.post { recreate() }
                                    }
                                    return true
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    if (consoleMessage != null) {
                                        val lvl = consoleMessage.messageLevel()
                                        if (lvl == ConsoleMessage.MessageLevel.ERROR) {
                                            Log.e("UiHost", "[ERROR] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                                        } else if (lvl == ConsoleMessage.MessageLevel.WARNING) {
                                            Log.w("UiHost", "[WARNING] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                                        }
                                    }
                                    return super.onConsoleMessage(consoleMessage)
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    filePathCallback: ValueCallback<Array<Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                                    this@MainActivity.filePathCallback = filePathCallback
                                    val rawTypes = fileChooserParams?.acceptTypes.orEmpty()
                                        .flatMap { it.split(",") }
                                        .map { it.trim() }
                                        .filter { it.isNotBlank() }
                                    val mime = if (rawTypes.size == 1 &&
                                        !rawTypes[0].startsWith(".") &&
                                        rawTypes[0].contains("/") &&
                                        rawTypes[0] != "application/octet-stream"
                                    ) {
                                        rawTypes[0]
                                    } else {
                                        "*/*"
                                    }
                                    return try {
                                        launchExternalSystemFlow {
                                            filePickerLauncher.launch(mime)
                                        }
                                        true
                                    } catch (_: Exception) {
                                        clearExternalFlowGrace()
                                        this@MainActivity.filePathCallback?.onReceiveValue(null)
                                        this@MainActivity.filePathCallback = null
                                        false
                                    }
                                }
                            }

                            loadUrl("https://appassets.androidplatform.net/assets/index.html")
                                }
                            } catch (t: Throwable) {
                                TankCrashLogger.recordCrash(applicationContext, "MainActivity.WebViewFactory", t)
                                mainHandler.post {
                                    showEmergencyStartupFallback("Не удалось инициализировать WebView при запуске.", t)
                                }
                                View(ctx)
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0D1117))
                            .systemBarsPadding()
                            .imePadding()
                    )
                }
            }
        }.onFailure { t ->
            TankCrashLogger.recordCrash(applicationContext, "MainActivity.setContent", t)
            showEmergencyStartupFallback("Ошибка построения экрана (setContent).", t)
        }
        // Check if previous launch already recorded a fatal crash outside the WebView
        runCatching {
            val prevErr = handleIncomingIntentSafely(intent)
            if (prevErr != null) {
                TankCrashLogger.recordNonFatal(applicationContext, "MainActivity.onCreate:handleIntent", prevErr)
            }
        }
    }

    private fun handleIncomingIntentSafely(incoming: Intent?): Throwable? {
        return try {
            handleIncomingIntent(incoming)
            null
        } catch (t: Throwable) {
            t
        }
    }

    private fun maybeShowRecentFatalCrashFallback(): Boolean {
        return runCatching {
            val report = TankCrashLogger.getReportJson(applicationContext)
            val entries = report.optJSONArray("entries") ?: return false
            var latestFatalTs = 0L
            var latestSource = ""
            var latestMsg = ""
            var latestStack = ""
            for (i in 0 until entries.length()) {
                val o = entries.optJSONObject(i) ?: continue
                if (o.optString("kind") == "FATAL") {
                    latestFatalTs = o.optLong("ts", 0L)
                    latestSource = o.optString("source")
                    latestMsg = o.optString("message")
                    latestStack = o.optString("stack")
                    break
                }
            }
            if (latestFatalTs <= 0L) return false
            val now = System.currentTimeMillis()
            if (now - latestFatalTs !in 0L..90_000L) return false
            val p = getSharedPreferences("diag_event_state", Context.MODE_PRIVATE)
            if (p.getLong("last_shown_fatal_ts", 0L) == latestFatalTs) return false
            p.edit().putLong("last_shown_fatal_ts", latestFatalTs).commit()
            val text = buildString {
                append("На прошлом запуске приложение аварийно упало ($latestSource):\n")
                append(latestMsg)
                if (latestStack.isNotBlank()) append("\n\n").append(latestStack)
            }
            showEmergencyStartupFallback(text, null)
            true
        }.getOrDefault(false)
    }

    private fun showEmergencyStartupFallback(title: String, throwable: Throwable?) {
        emergencyFallbackActive = true
        val stack = if (throwable != null) {
            val sw = java.io.StringWriter()
            throwable.printStackTrace(java.io.PrintWriter(sw))
            TankCrashLogger.sanitize(sw.toString()).take(2400)
        } else {
            runCatching { TankCrashLogger.getReportJson(applicationContext).optString("formattedText", "") }.getOrDefault("").take(2400)
        }
        val report = buildString {
            append(title)
            if (throwable != null) append("\n").append(throwable::class.java.simpleName).append(": ").append(throwable.message ?: "")
            if (stack.isNotBlank()) append("\n\n").append(stack)
        }
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(AndroidColor.parseColor("#0D1117"))
            setPadding(48, 96, 48, 64)
        }
        val hdr = android.widget.TextView(this).apply {
            text = "⚠️ Сбой запуска «Дневника»"
            setTextColor(AndroidColor.parseColor("#F87171"))
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val body = android.widget.TextView(this).apply {
            text = report
            setTextColor(AndroidColor.parseColor("#E6EDF3"))
            textSize = 12f
            setPadding(0, 24, 0, 24)
            setTextIsSelectable(true)
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(body)
        }
        val copyBtn = android.widget.Button(this).apply {
            text = "📋 Скопировать ошибку"
            setOnClickListener {
                runCatching {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("tank_crash", report))
                    android.widget.Toast.makeText(this@MainActivity, "Лог скопирован", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        val retryBtn = android.widget.Button(this).apply {
            text = "🔄 Перезапустить"
            setOnClickListener {
                runCatching {
                    getSharedPreferences("diag_event_state", Context.MODE_PRIVATE)
                        .edit().remove("last_wv_gone_ts").commit()
                }
                recreate()
            }
        }
        root.addView(hdr)
        root.addView(retryBtn)
        root.addView(copyBtn)
        root.addView(scroll, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (pendingOpenModule.isNotBlank()) outState.putString("pending_open_module", pendingOpenModule)
        if (pendingOpenRewardId.isNotBlank()) outState.putString("pending_open_reward_id", pendingOpenRewardId)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        val deepMod = incoming.getStringExtra("open_module")?.trim().orEmpty()
        var deepReward = incoming.getStringExtra("open_reward_id")?.trim().orEmpty()
        if (deepReward.isBlank() && incoming.data?.scheme == "veinytank" && incoming.data?.host == "reward") {
            deepReward = incoming.data?.lastPathSegment?.trim().orEmpty()
        }
        if (deepReward.isNotBlank()) {
            savePendingDeepLink(rewardId = deepReward)
            incoming.removeExtra("open_reward_id")
            val quotedRw = JSONObject.quote(deepReward)
            mainHandler.post {
                webViewRef?.evaluateJavascript(
                    "window.onNativeOpenReward && window.onNativeOpenReward($quotedRw);",
                    null
                )
            }
        }
        if (deepMod.isNotBlank()) {
            savePendingDeepLink(mod = deepMod)
            incoming.removeExtra("open_module")
            val quoted = JSONObject.quote(deepMod)
            mainHandler.post {
                webViewRef?.evaluateJavascript(
                    "window.onNativeDeepLinkModule && window.onNativeDeepLinkModule($quoted);",
                    null
                )
            }
        }
        if (incoming.action == Intent.ACTION_SEND && incoming.type == "text/plain") {
            val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (sharedText.isNotEmpty()) {
                val res = BlackoutManager.ingestRawText(applicationContext, sharedText, "share")
                BlackoutManager.recordMacroTrigger(applicationContext, "📤 Поделились текстом (${res.optInt("parsedCount", 0)} интерв.)")
                val badge = res.optString("badgeText", "")
                val toastMsg = if (badge.isNotBlank()) {
                    "⚡ Дневник: $badge"
                } else {
                    "⚡ Текст графика сохранён (${res.optInt("parsedCount", 0)} интерв.)"
                }
                mainHandler.post {
                    android.widget.Toast.makeText(applicationContext, toastMsg, android.widget.Toast.LENGTH_LONG).show()
                    webViewRef?.evaluateJavascript(
                        "window.onNativeBlackoutUpdated && window.onNativeBlackoutUpdated();",
                        null
                    )
                }
            }
            incoming.action = null
        }
    }

    fun consumePendingOpenModuleInternal(): String {
        restorePendingDeepLinks(null)
        val mod = pendingOpenModule
        savePendingDeepLink(mod = "")
        return mod
    }

    fun consumePendingOpenRewardIdInternal(): String {
        restorePendingDeepLinks(null)
        val rw = pendingOpenRewardId
        savePendingDeepLink(rewardId = "")
        return rw
    }

    private fun hashClipText(raw: String): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            digest.joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    fun scheduleSensitiveClipClear(rawText: String, autoClearSec: Int) {
        val expectedHash = hashClipText(rawText)
        if (expectedHash.isEmpty()) return
        lastSensitiveClipHash = expectedHash
        val delayMs = (autoClearSec.coerceIn(10, 300) * 1000L)
        mainHandler.postDelayed({
            if (lastSensitiveClipHash == expectedHash && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val curText = cm.primaryClip?.getItemAt(0)?.text?.toString()
                    if (curText != null && hashClipText(curText) == expectedHash) {
                        cm.clearPrimaryClip()
                    }
                }
                lastSensitiveClipHash = ""
            }
        }, delayMs)
    }

    fun requestAutomationPermissionsInternal() {
        mainHandler.post {
            val permsToAsk = mutableListOf<String>()
            if (BlackoutManager.isPackageInstalled(this, BlackoutManager.PKG_TERMUX) &&
                ContextCompat.checkSelfPermission(this, BlackoutManager.PERM_TERMUX_RUN) != PackageManager.PERMISSION_GRANTED
            ) {
                permsToAsk.add(BlackoutManager.PERM_TERMUX_RUN)
            }
            if (BlackoutManager.isPackageInstalled(this, BlackoutManager.PKG_SHIZUKU) &&
                ContextCompat.checkSelfPermission(this, BlackoutManager.PERM_SHIZUKU) != PackageManager.PERMISSION_GRANTED
            ) {
                permsToAsk.add(BlackoutManager.PERM_SHIZUKU)
            }
            if (permsToAsk.isNotEmpty()) {
                try {
                    launchExternalSystemFlow {
                        automationPermLauncher.launch(permsToAsk.toTypedArray())
                    }
                } catch (_: Exception) {
                    clearExternalFlowGrace()
                }
            } else {
                webViewRef?.evaluateJavascript(
                    "window.refreshAutomationStatusUI && window.refreshAutomationStatusUI();",
                    null
                )
            }
        }
    }

    fun launchFoodPhotoPicker(callbackName: String, maxDim: Int = 1024, galleryPhotoId: String? = null) {
        mainHandler.post {
            pendingPhotoCallbackName = callbackName
            pendingPhotoSessionGen = VaultManager.getSessionGeneration()
            pendingPhotoMaxDim = maxDim
            pendingGallerySaveId = galleryPhotoId
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    foodPhotoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            } catch (e: Exception) {
                pendingPhotoCallbackName = null
                pendingPhotoSessionGen = -1L
                pendingPhotoMaxDim = 1024
                pendingGallerySaveId = null
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "Галерея недоступна").toString())
            }
        }
    }

    fun launchFoodCameraCapture(callbackName: String, maxDim: Int = 1024, galleryPhotoId: String? = null) {
        mainHandler.post {
            var tempFile: File? = null
            try {
                val dir = File(cacheDir, "camera_temp").apply { mkdirs() }
                tempFile = File(dir, "food_capture_${System.currentTimeMillis()}.jpg")
                val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", tempFile)
                pendingCameraFile?.delete()
                pendingCameraFile = tempFile
                pendingPhotoCallbackName = callbackName
                pendingPhotoSessionGen = VaultManager.getSessionGeneration()
                pendingPhotoMaxDim = maxDim
                pendingGallerySaveId = galleryPhotoId
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    foodCameraLauncher.launch(uri)
                }
            } catch (e: Exception) {
                tempFile?.delete()
                pendingCameraFile = null
                pendingPhotoCallbackName = null
                pendingPhotoSessionGen = -1L
                pendingPhotoMaxDim = 1024
                pendingGallerySaveId = null
                Log.e("NetSyncClient", "Camera launch failed: ${e.message}")
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Камера недоступна: ${e.message}").toString())
            }
        }
    }

    fun getSavedSpeechLocale(): String {
        val raw = SystemPrefsMigrator.prefs(this, "ui_locale_state", "TankUiLocale")
            .getString("speech_locale", "")?.trim().orEmpty()
        if (raw.isNotBlank()) return raw
        val lang = CoachScheduler.loadConfig(this).langCode
        return when {
            lang.startsWith("uk") -> "uk-UA"
            lang.startsWith("be") -> "be-BY"
            lang.startsWith("en-GB") -> "en-GB"
            lang.startsWith("en-AU") -> "en-AU"
            lang.startsWith("en") -> "en-US"
            lang.startsWith("pl") -> "pl-PL"
            lang.startsWith("de") -> "de-DE"
            lang.startsWith("fr") -> "fr-FR"
            lang.startsWith("es") -> "es-ES"
            lang.startsWith("it") -> "it-IT"
            lang.startsWith("tr") -> "tr-TR"
            else -> "ru-RU"
        }
    }

    fun saveSpeechLocale(speechLocale: String) {
        val clean = speechLocale.trim().take(24)
        if (clean.matches(Regex("^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})?$"))) {
            SystemPrefsMigrator.prefs(this, "ui_locale_state", "TankUiLocale")
                .edit()
                .putString("speech_locale", clean)
                .apply()
        }
    }

    fun launchVoiceFoodRecognizer(callbackName: String, prompt: String = "Назови еду и вес...", speechLocaleOverride: String? = null) {
        mainHandler.post {
            pendingVoiceCallbackName = callbackName
            pendingVoiceSessionGen = VaultManager.getSessionGeneration()
            val localeTag = speechLocaleOverride?.takeIf { it.isNotBlank() } ?: getSavedSpeechLocale()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PROMPT, prompt.ifBlank { "Говори..." })
            }
            try {
                launchExternalSystemFlow {
                    voiceFoodLauncher.launch(intent)
                }
            } catch (e: Exception) {
                pendingVoiceCallbackName = null
                pendingVoiceSessionGen = -1L
                invokeJsCallback(
                    callbackName,
                    JSONObject()
                        .put("ok", false)
                        .put("error", "Голосовой ввод недоступен на устройстве (${e.message ?: "нет сервиса речи"})")
                        .toString()
                )
            }
        }
    }

    fun clearPendingTankgalState() {
        pendingTankgalCallbackName = null
        pendingTankgalSessionGen = -1L
        pendingTankgalPass = null
        pendingTankgalMetaJson = null
    }

    fun clearPendingMonolithState() {
        pendingMonolithCallbackName = null
        pendingMonolithSessionGen = -1L
        pendingMonolithPass = null
    }

    fun clearPendingVikaAudioState() {
        pendingVikaAudioCallbackName = null
        pendingVikaAudioCategory = "general"
        pendingVikaAudioSessionGen = -1L
        pendingVikaFolderCallbackName = null
        pendingVikaFolderCategory = "auto"
        pendingVikaFolderSessionGen = -1L
        pendingVikaVideoCallbackName = null
        pendingVikaVideoSlot = VikaCallManager.SLOT_VIDEO_LOOP
        pendingVikaVideoSessionGen = -1L
        pendingRewardVideoId = ""
    }

    fun clearPendingPvtState() {
        pendingPvtCallbackName = null
        pendingPvtSessionGen = -1L
    }

    fun launchNativePvtScreen(callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession()) {
                clearPendingPvtState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingPvtCallbackName = callbackName
            pendingPvtSessionGen = VaultManager.getSessionGeneration()
            try {
                val intent = Intent(this, NativePvtActivity::class.java).apply {
                    putExtra(NativePvtActivity.EXTRA_FLAG_SECURE, flagSecureEnabled)
                }
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    nativePvtLauncher.launch(intent)
                }
            } catch (e: Exception) {
                clearExternalFlowGrace()
                clearPendingPvtState()
                invokeJsCallback(
                    callbackName,
                    JSONObject().put("ok", false).put("error", e.message ?: "Не удалось открыть нативный PVT").toString()
                )
            }
        }
    }

    fun launchVikaAudioImportPicker(category: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingVikaAudioCallbackName = callbackName
            pendingVikaAudioCategory = category.trim().ifBlank { "general" }
            pendingVikaAudioSessionGen = VaultManager.getSessionGeneration()
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    vikaAudioImportLauncher.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream"))
                }
            } catch (e: Exception) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "SAF недоступен").toString())
            }
        }
    }

    fun launchVikaFolderImportPicker(category: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingVikaFolderCallbackName = callbackName
            pendingVikaFolderCategory = category.trim().ifBlank { "auto" }
            pendingVikaFolderSessionGen = VaultManager.getSessionGeneration()
            val initialUri = runCatching {
                Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2FVika_Golos")
            }.getOrNull()
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    vikaFolderImportLauncher.launch(initialUri)
                }
            } catch (e: Exception) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "Выбор папки недоступен").toString())
            }
        }
    }

    fun launchVikaVideoLoopPicker(callbackName: String) {
        launchVikaVideoSlotPicker(VikaCallManager.SLOT_VIDEO_LOOP, callbackName)
    }

    fun launchVikaGreetingVideoPicker(callbackName: String) {
        launchVikaVideoSlotPicker(VikaCallManager.SLOT_VIDEO_GREETING, callbackName)
    }

    internal fun detectSafeExerciseMediaExt(header: ByteArray, len: Int): String? {
        if (len >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) return "webp"
        if (len >= 6 &&
            header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() && (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()
        ) return "gif"
        if (len >= 8 &&
            header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() && header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte()
        ) return "png"
        if (len >= 3 &&
            header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        ) return "jpg"
        if (len >= 12 &&
            header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
        ) return "mp4"
        if (len >= 4 &&
            header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) return "webm"
        return null
    }

    fun launchExerciseMediaPicker(exId: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) return@post
            pendingExMediaId = exId
            pendingExMediaSessionGen = VaultManager.getSessionGeneration()
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    exMediaPickerLauncher.launch(arrayOf("image/*", "video/*"))
                }
            } catch (_: Exception) {
                pendingExMediaId = ""
                pendingExMediaSessionGen = -1L
            }
        }
    }

    private fun launchVikaVideoSlotPicker(slot: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingVikaVideoCallbackName = callbackName
            pendingVikaVideoSlot = slot
            pendingVikaVideoSessionGen = VaultManager.getSessionGeneration()
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    vikaVideoLoopPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                }
            } catch (e: Exception) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "Photo Picker недоступен").toString())
            }
        }
    }

    fun launchRewardVideoPicker(mediaId: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingVikaVideoCallbackName = callbackName
            pendingVikaVideoSlot = "reward_video"
            pendingRewardVideoId = mediaId.trim()
            pendingVikaVideoSessionGen = VaultManager.getSessionGeneration()
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    vikaVideoLoopPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                }
            } catch (e: Exception) {
                clearPendingVikaAudioState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "Выбор видео недоступен").toString())
            }
        }
    }

    fun dismissAndWipeRewardVideoDialog() {
        mainHandler.post {
            runCatching { activeRewardVideoDialog?.dismiss() }
            activeRewardVideoDialog = null
        }
        runCatching { VaultGalleryManager.wipeRewardPlayCache(applicationContext) }
    }

    fun showRewardVideoDialog(mediaId: String, titleText: String, captionText: String) {
        if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) return
        val capturedGen = VaultManager.getSessionGeneration()
        var loadingToast: android.widget.Toast? = null
        mainHandler.post {
            loadingToast = android.widget.Toast.makeText(this, "⏳ Расшифровываю видео из Слот 0...", android.widget.Toast.LENGTH_SHORT).also { it.show() }
        }
        imageExecutor.execute {
            val tmpFile = VaultGalleryManager.decryptVideoToTempCacheFile(applicationContext, mediaId)
            if (tmpFile == null) {
                mainHandler.post {
                    runCatching { loadingToast?.cancel() }
                    android.widget.Toast.makeText(this, "❌ Не удалось расшифровать видео", android.widget.Toast.LENGTH_LONG).show()
                }
                return@execute
            }
            if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                mainHandler.post { runCatching { loadingToast?.cancel() } }
                runCatching { VaultGalleryManager.shredTempFile(tmpFile) }
                return@execute
            }
            mainHandler.post {
                runCatching { loadingToast?.cancel() }
                if (isFinishing || isDestroyed) {
                    runCatching { VaultGalleryManager.shredTempFile(tmpFile) }
                    return@post
                }
                runCatching { activeRewardVideoDialog?.dismiss() }
                val dlg = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
                if (flagSecureEnabled) {
                    dlg.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
                val root = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setBackgroundColor(android.graphics.Color.rgb(9, 13, 18))
                    setPadding(24, 48, 24, 36)
                }
                val head = android.widget.TextView(this).apply {
                    text = titleText.ifBlank { "🎬 Видео-бонус от Вики" }
                    setTextColor(android.graphics.Color.rgb(244, 114, 182))
                    textSize = 18f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(0, 0, 0, 12)
                }
                root.addView(head)
                if (captionText.isNotBlank()) {
                    val cap = android.widget.TextView(this).apply {
                        text = captionText
                        setTextColor(android.graphics.Color.rgb(210, 218, 228))
                        textSize = 13f
                        setPadding(0, 0, 0, 16)
                    }
                    root.addView(cap)
                }
                val frame = android.widget.FrameLayout(this).apply {
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1f
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
                val vv = android.widget.VideoView(this).apply {
                    layoutParams = android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.view.Gravity.CENTER
                    )
                }
                val mc = android.widget.MediaController(this)
                mc.setAnchorView(vv)
                vv.setMediaController(mc)
                vv.setVideoPath(tmpFile.absolutePath)
                vv.setOnPreparedListener { mp ->
                    mp.isLooping = true
                    vv.start()
                }
                vv.setOnErrorListener { _, _, _ ->
                    android.widget.Toast.makeText(this, "⚠️ Кодек не поддерживается на этом устройстве", android.widget.Toast.LENGTH_LONG).show()
                    true
                }
                frame.addView(vv)
                root.addView(frame)
                val closeBtn = android.widget.Button(this).apply {
                    text = "✕ Закрыть и стереть кэш"
                    minimumHeight = (48 * resources.displayMetrics.density).toInt()
                    setOnClickListener { dlg.dismiss() }
                }
                root.addView(
                    closeBtn,
                    android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 20 }
                )
                dlg.setContentView(root)
                dlg.setOnDismissListener {
                    runCatching { vv.stopPlayback() }
                    runCatching {
                        VaultGalleryManager.shredTempFile(tmpFile)
                        VaultGalleryManager.wipeRewardPlayCache(applicationContext)
                    }
                    if (activeRewardVideoDialog === dlg) activeRewardVideoDialog = null
                }
                activeRewardVideoDialog = dlg
                dlg.show()
            }
        }
    }

    fun launchMicPermissionRequest(callbackName: String) {
        mainHandler.post {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                invokeJsCallback(callbackName, JSONObject().put("ok", true).put("granted", true).toString())
                return@post
            }
            pendingMicCallbackName = callbackName
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            } catch (e: Exception) {
                pendingMicCallbackName = null
                invokeJsCallback(
                    callbackName,
                    JSONObject().put("ok", false).put("granted", false).put("error", e.message ?: "Ошибка запроса микрофона").toString()
                )
            }
        }
    }

    fun launchTankgalExportPicker(password: String, galleryMetaJson: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingTankgalState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingTankgalCallbackName = callbackName
            pendingTankgalSessionGen = VaultManager.getSessionGeneration()
            pendingTankgalPass = password
            pendingTankgalMetaJson = galleryMetaJson
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    tankgalExportLauncher.launch("calc_gallery_$stamp.bak")
                }
            } catch (e: Exception) {
                clearPendingTankgalState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "SAF недоступен").toString())
            }
        }
    }

    fun launchTankgalImportPicker(password: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingTankgalState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingTankgalCallbackName = callbackName
            pendingTankgalSessionGen = VaultManager.getSessionGeneration()
            pendingTankgalPass = password
            pendingTankgalMetaJson = null
            try {
                launchExternalSystemFlow(ttlMs = 120_000L) {
                    tankgalImportLauncher.launch(arrayOf("*/*"))
                }
            } catch (e: Exception) {
                clearPendingTankgalState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "SAF недоступен").toString())
            }
        }
    }

    private fun buildMonolithInitialUri(): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.provider.DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Download/Raschet"
            )
        } else null
    }.getOrNull()

    fun launchMonolithExportPicker(password: String, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingMonolithState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingMonolithCallbackName = callbackName
            pendingMonolithSessionGen = VaultManager.getSessionGeneration()
            pendingMonolithPass = password
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, "calc_backup_$stamp.bak")
                buildMonolithInitialUri()?.let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, it)
                    }
                }
            }
            try {
                launchExternalSystemFlow(ttlMs = 180_000L) {
                    monolithExportLauncher.launch(intent)
                }
            } catch (e: Exception) {
                clearPendingMonolithState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "SAF недоступен").toString())
            }
        }
    }

    fun launchMonolithShareFlow(password: String, preferProton: Boolean, callbackName: String) {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            val capturedGen = VaultManager.getSessionGeneration()
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            val fileName = "calc_backup_$stamp.bak"

            imageExecutor.execute {
                var rawVaultBytes: ByteArray? = null
                var shareFile: File? = null
                try {
                    if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                        invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                        return@execute
                    }
                    cleanupBackupShareDir(applicationContext, deleteAll = true)
                    val dir = File(cacheDir, BACKUP_SHARE_DIR_NAME).apply { mkdirs() }
                    val targetFile = File(dir, fileName)
                    shareFile = targetFile

                    bridgeRef?.awaitPendingVaultWrites()
                    rawVaultBytes = vaultManager.exportActiveSlotRawJsonWithKeyRing()
                    val payloadBytes = rawVaultBytes
                    if (payloadBytes == null) {
                        runCatching { targetFile.delete() }
                        invokeJsCallback(
                            callbackName,
                            JSONObject().put("ok", false).put("error", "Не удалось прочитать зашифрованный сейф для бэкапа").toString()
                        )
                        return@execute
                    }

                    val expObj = FileOutputStream(targetFile).use { outStream ->
                        MonolithBackupManager.exportMonolithArchive(applicationContext, password, payloadBytes, outStream)
                    }
                    if (!expObj.optBoolean("ok", false)) {
                        runCatching { targetFile.delete() }
                        invokeJsCallback(callbackName, expObj.toString())
                        return@execute
                    }

                    mainHandler.post {
                        if (!VaultManager.hasActiveSession() || VaultManager.getSessionGeneration() != capturedGen || VaultManager.getActiveSlot() != 0) {
                            runCatching { targetFile.delete() }
                            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                            return@post
                        }
                        try {
                            val fileUri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", targetFile)
                            val (launchIntent, usedProton) = buildMonolithShareIntentWithFlag(
                                context = applicationContext,
                                fileUri = fileUri,
                                fileName = fileName,
                                preferProton = preferProton
                            )
                            launchExternalSystemFlow(ttlMs = 180_000L) {
                                try {
                                    monolithShareLauncher.launch(launchIntent)
                                } catch (_: Exception) {
                                    val fallback = buildMonolithShareIntent(
                                        context = applicationContext,
                                        fileUri = fileUri,
                                        fileName = fileName,
                                        preferProton = false
                                    )
                                    monolithShareLauncher.launch(fallback)
                                }
                            }
                            expObj.put("launched", true)
                            expObj.put("target", if (usedProton) "proton" else "chooser")
                            expObj.put("fileName", fileName)
                            invokeJsCallback(callbackName, expObj.toString())
                        } catch (e: Exception) {
                            runCatching { targetFile.delete() }
                            invokeJsCallback(
                                callbackName,
                                JSONObject().put("ok", false).put("error", e.message ?: "Не удалось открыть меню отправки").toString()
                            )
                        }
                    }
                } catch (t: Throwable) {
                    runCatching { shareFile?.delete() }
                    invokeJsCallback(
                        callbackName,
                        JSONObject().put("ok", false).put("error", t.message ?: "Ошибка подготовки бэкапа к отправке").toString()
                    )
                } finally {
                    rawVaultBytes?.fill(0)
                }
            }
        }
    }

    fun launchMonolithImportPicker(password: String, callbackName: String, mode: String = "saf") {
        mainHandler.post {
            if (!VaultManager.hasActiveSession() || VaultManager.getActiveSlot() != 0) {
                clearPendingMonolithState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@post
            }
            pendingMonolithCallbackName = callbackName
            pendingMonolithSessionGen = VaultManager.getSessionGeneration()
            pendingMonolithPass = password
            val intent = buildMonolithImportIntent(mode, buildMonolithInitialUri())
            try {
                launchExternalSystemFlow(ttlMs = 180_000L) {
                    monolithImportLauncher.launch(intent)
                }
            } catch (e: Exception) {
                clearPendingMonolithState()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", e.message ?: "SAF недоступен").toString())
            }
        }
    }

    private fun decodeAndCompressUriToBase64(context: Context, uri: Uri, maxSide: Int): String? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while (boundsOpts.outWidth / (sampleSize * 2) >= maxSide ||
            boundsOpts.outHeight / (sampleSize * 2) >= maxSide
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val subsampled = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val rotation = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (_: Exception) {
            0f
        }

        val maxDim = maxOf(subsampled.width, subsampled.height).toFloat()
        val scale = if (maxDim > maxSide) maxSide / maxDim else 1f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            if (rotation != 0f) postRotate(rotation)
        }

        val finalBitmap = Bitmap.createBitmap(subsampled, 0, 0, subsampled.width, subsampled.height, matrix, true)
        if (finalBitmap !== subsampled) subsampled.recycle()

        val baos = ByteArrayOutputStream(163840)
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 80, baos)
        finalBitmap.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    fun setKeepScreenOnInternal(enabled: Boolean) {
        mainHandler.post {
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun setFlagSecureInternal(enabled: Boolean) {
        mainHandler.post {
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    @Suppress("DEPRECATION")
    fun updateStealthTaskDescription(unlocked: Boolean) {
        mainHandler.post {
            runCatching {
                val label = if (unlocked) {
                    getString(R.string.app_name)
                } else {
                    getString(R.string.stealth_calc_recents_label)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setTaskDescription(
                        ActivityManager.TaskDescription.Builder()
                            .setLabel(label)
                            .build()
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    setTaskDescription(ActivityManager.TaskDescription(label))
                } else {
                    setTaskDescription(ActivityManager.TaskDescription(label))
                }
            }
        }
    }

    fun syncWindowPrivacyForSession() {
        val unlocked = VaultManager.hasActiveSession()
        val effectiveFlagSecure = if (unlocked && VaultManager.getActiveSlot() == 1) true else flagSecureEnabled
        setFlagSecureInternal(shouldEnableFlagSecure(unlocked, effectiveFlagSecure))
        updateStealthTaskDescription(unlocked)
    }

    fun applyPrivacySecurityPolicy(flagSecure: Boolean, autoLockSec: Long) {
        if (VaultManager.hasActiveSession() && VaultManager.getActiveSlot() != 0) {
            // Decoy Slot 1 must never weaken FLAG_SECURE or background auto-lock timers
            syncWindowPrivacyForSession()
            return
        }
        flagSecureEnabled = flagSecure
        backgroundAutoLockSec = autoLockSec.coerceIn(0L, 3600L)
        syncWindowPrivacyForSession()
    }

    override fun onPause() {
        super.onPause()
        setKeepScreenOnInternal(false)
        backgroundedAtElapsedMs = if (VaultManager.hasActiveSession()) {
            SystemClock.elapsedRealtime()
        } else {
            0L
        }
        // Flush encrypted Vault state to disk when switching windows, WITHOUT locking immediately.
        webViewRef?.evaluateJavascript(
            "window.flushVaultNow && window.flushVaultNow();",
            null
        )
    }

    override fun onStop() {
        super.onStop()
        if (backgroundedAtElapsedMs <= 0L && VaultManager.hasActiveSession()) {
            backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
        }
        if (!isCameraGraceActiveNow()) {
            val staleFile = pendingCameraFile
            pendingCameraFile = null
            staleFile?.let { runCatching { it.delete() } }
            // Reduce WebView LOS/cache footprint on 4 GB HyperOS devices when going to background
            webViewRef?.clearCache(false)
        }
    }

    override fun onResume() {
        super.onResume()
        if (emergencyFallbackActive) return
        try {
            val nowElapsed = SystemClock.elapsedRealtime()
            val wasAwaitingSystem = awaitingSystemResult
            val graceDeadlineMs = systemResultDeadlineMs
            if (awaitingSystemResult) {
                if (graceDeadlineMs <= 0L || nowElapsed > graceDeadlineMs) {
                    wipePendingCameraFileOnLock()
                }
                clearExternalFlowGrace()
            }
            val bgAt = backgroundedAtElapsedMs
            backgroundedAtElapsedMs = 0L
            if (shouldAutoLockOnResume(
                    hasActiveSession = VaultManager.hasActiveSession(),
                    wasAwaitingSystemResult = wasAwaitingSystem,
                    autoLockSec = backgroundAutoLockSec,
                    backgroundedAtMs = bgAt,
                    nowElapsedMs = nowElapsed,
                    systemResultDeadlineMs = graceDeadlineMs
                )
            ) {
                setFlagSecureInternal(false)
                updateStealthTaskDescription(false)
                bridgeRef?.lockVaultSessionNow() ?: run {
                    wipePendingCameraFileOnLock()
                    VaultManager.clearSessionInRam()
                }
                webViewRef?.evaluateJavascript(
                    "if (window.lockToStealth) { window.lockToStealth(true); } if (window.showToast) { window.showToast('🔒 Сейф заблокирован по таймеру'); }",
                    null
                )
                return
            }
            syncWindowPrivacyForSession()
            webViewRef?.evaluateJavascript(
                "window.syncWaterFromNative && window.syncWaterFromNative(); window.onWorkoutResumedFromNative && window.onWorkoutResumedFromNative();",
                null
            )
        } catch (t: Throwable) {
            TankCrashLogger.recordCrash(applicationContext, "MainActivity.onResume", t)
            showEmergencyStartupFallback("Ошибка при открытии экрана (onResume).", t)
        }
    }

    companion object {
        fun shouldEnableFlagSecure(
            hasActiveSession: Boolean,
            userPrefFlagSecure: Boolean
        ): Boolean = hasActiveSession && userPrefFlagSecure

        fun shouldAutoLockOnResume(
            hasActiveSession: Boolean,
            wasAwaitingSystemResult: Boolean,
            autoLockSec: Long,
            backgroundedAtMs: Long,
            nowElapsedMs: Long,
            systemResultDeadlineMs: Long = Long.MAX_VALUE
        ): Boolean {
            if (!hasActiveSession || autoLockSec <= 0L || backgroundedAtMs <= 0L) {
                return false
            }
            val graceActive = wasAwaitingSystemResult &&
                systemResultDeadlineMs > 0L &&
                nowElapsedMs <= systemResultDeadlineMs
            if (graceActive) {
                return false
            }
            return (nowElapsedMs - backgroundedAtMs) >= autoLockSec * 1000L
        }

        internal const val MAX_EXERCISE_MEDIA_BYTES = 100L * 1024L * 1024L
        internal const val MAX_EXERCISE_VIDEO_DURATION_MS = 65_000L

        internal fun extractExerciseVideoDurationMs(file: File): Long {
            return runCatching {
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(file.absolutePath)
                    mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrDefault(0L)
        }

        internal const val BACKUP_SHARE_DIR_NAME = "backup_share"
        internal const val BACKUP_SHARE_MAX_AGE_MS = 30 * 60_000L

        internal fun cleanupBackupShareDir(
            context: Context,
            maxAgeMs: Long = BACKUP_SHARE_MAX_AGE_MS,
            deleteAll: Boolean = false,
            nowMs: Long = System.currentTimeMillis()
        ) {
            runCatching {
                val dir = File(context.cacheDir, BACKUP_SHARE_DIR_NAME)
                if (!dir.exists() || !dir.isDirectory) return
                dir.listFiles()?.forEach { f ->
                    val expired = deleteAll || (nowMs - f.lastModified()) > maxAgeMs
                    if (expired) {
                        runCatching { f.delete() }
                    }
                }
            }
        }

        internal fun findProtonDriveSendComponent(context: Context, baseSendIntent: Intent): ComponentName? {
            val pm = context.packageManager
            val resolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(
                        baseSendIntent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(baseSendIntent, PackageManager.MATCH_DEFAULT_ONLY)
                }
            }.getOrDefault(emptyList())

            val match = resolved.firstOrNull { info ->
                val pkg = info.activityInfo?.packageName?.lowercase().orEmpty()
                val label = runCatching { info.loadLabel(pm).toString().lowercase() }.getOrDefault("")
                pkg.contains("proton") && (pkg.contains("drive") || label.contains("proton drive"))
            } ?: return null

            return ComponentName(match.activityInfo.packageName, match.activityInfo.name)
        }

        internal fun buildMonolithShareIntentWithFlag(
            context: Context,
            fileUri: Uri,
            fileName: String,
            preferProton: Boolean
        ): Pair<Intent, Boolean> {
            val baseIntent = Intent(Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_STREAM, fileUri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                putExtra(Intent.EXTRA_TITLE, fileName)
                clipData = ClipData.newRawUri(fileName, fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (preferProton) {
                val protonComponent = findProtonDriveSendComponent(context, baseIntent)
                if (protonComponent != null) {
                    val directIntent = Intent(baseIntent).apply {
                        component = protonComponent
                    }
                    return directIntent to true
                }
            }
            val chooserTitle = if (preferProton) {
                "Отправить бэкап в Proton Drive"
            } else {
                "Куда сохранить бэкап (Proton, MEGA, Проводник, Хромбук...)"
            }
            return Intent.createChooser(baseIntent, chooserTitle) to false
        }

        fun buildMonolithShareIntent(
            context: Context,
            fileUri: Uri,
            fileName: String,
            preferProton: Boolean = false
        ): Intent = buildMonolithShareIntentWithFlag(context, fileUri, fileName, preferProton).first

        fun buildMonolithImportIntent(mode: String, initialUri: Uri? = null): Intent {
            return if (mode == "content") {
                val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                Intent.createChooser(getContent, "Выбрать бэкап (Proton, MEGA, Проводник...)")
            } else {
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    initialUri?.let {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, it)
                        }
                    }
                }
            }
        }

        internal fun serveExerciseMediaRequest(
            context: Context,
            url: Uri,
            requestHeaders: Map<String, String>?
        ): WebResourceResponse {
            val rawRel = url.path?.removePrefix("/exmedia/")?.trimStart('/') ?: ""
            if (rawRel.isBlank() || rawRel.contains("..") || rawRel.contains('/') || rawRel.contains('\\')) {
                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            val exMediaDir = File(context.noBackupFilesDir, "ex_media").apply { mkdirs() }
            val targetFile = File(exMediaDir, rawRel)
            val rootCanon = runCatching { exMediaDir.canonicalPath }.getOrNull().orEmpty()
            val fileCanon = runCatching { targetFile.canonicalPath }.getOrNull().orEmpty()
            if (rootCanon.isBlank() || !fileCanon.startsWith(rootCanon + File.separator)) {
                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            if (!targetFile.isFile || !targetFile.canRead()) {
                return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }

            val totalLen = targetFile.length()
            val ext = targetFile.extension.lowercase()
            val mimeType = when (ext) {
                "mp4", "m4v" -> "video/mp4"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "application/octet-stream"
            }

            val rangeHeader = requestHeaders?.entries
                ?.firstOrNull { it.key.equals("Range", ignoreCase = true) }
                ?.value
                ?.trim()

            if (!rangeHeader.isNullOrBlank() && totalLen > 0L) {
                val match = Regex("^bytes=(\\d*)-(\\d*)$", RegexOption.IGNORE_CASE).matchEntire(rangeHeader)
                if (match == null) {
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 416, "Range Not Satisfiable",
                        mapOf("Content-Range" to "bytes */$totalLen", "Accept-Ranges" to "bytes"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                val startRaw = match.groupValues[1]
                val endRaw = match.groupValues[2]
                var start: Long
                var end: Long
                if (startRaw.isEmpty() && endRaw.isNotEmpty()) {
                    val suffix = endRaw.toLongOrNull() ?: 0L
                    if (suffix <= 0L) {
                        return WebResourceResponse(
                            "text/plain", "UTF-8", 416, "Range Not Satisfiable",
                            mapOf("Content-Range" to "bytes */$totalLen", "Accept-Ranges" to "bytes"),
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    start = maxOf(0L, totalLen - suffix)
                    end = totalLen - 1L
                } else {
                    start = startRaw.toLongOrNull() ?: 0L
                    end = if (endRaw.isEmpty()) (totalLen - 1L) else minOf(totalLen - 1L, endRaw.toLongOrNull() ?: (totalLen - 1L))
                }
                if (start < 0L || start >= totalLen || start > end) {
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 416, "Range Not Satisfiable",
                        mapOf("Content-Range" to "bytes */$totalLen", "Accept-Ranges" to "bytes"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                val contentLen = end - start + 1L
                val headers = mapOf(
                    "Accept-Ranges" to "bytes",
                    "Content-Range" to "bytes $start-$end/$totalLen",
                    "Content-Length" to contentLen.toString(),
                    "Cache-Control" to "no-store"
                )
                val rangedStream = createRangedFileStream(targetFile, start, contentLen)
                return WebResourceResponse(mimeType, null, 206, "Partial Content", headers, rangedStream)
            }

            val headers = mapOf(
                "Accept-Ranges" to "bytes",
                "Content-Length" to totalLen.toString(),
                "Cache-Control" to "no-store"
            )
            return WebResourceResponse(mimeType, null, 200, "OK", headers, java.io.FileInputStream(targetFile))
        }

        private fun createRangedFileStream(file: File, offset: Long, length: Long): java.io.InputStream {
            val fis = java.io.FileInputStream(file)
            var toSkip = offset
            while (toSkip > 0L) {
                val skipped = fis.skip(toSkip)
                if (skipped > 0L) {
                    toSkip -= skipped
                } else {
                    if (fis.read() == -1) break
                    toSkip -= 1L
                }
            }
            return object : java.io.InputStream() {
                private var remaining = length
                override fun read(): Int {
                    if (remaining <= 0L) return -1
                    val b = fis.read()
                    if (b >= 0) remaining--
                    return b
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining <= 0L) return -1
                    val maxRead = minOf(len.toLong(), remaining).toInt()
                    val count = fis.read(b, off, maxRead)
                    if (count > 0) remaining -= count
                    return count
                }
                override fun close() {
                    fis.close()
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        RamAuditManager.handleSystemTrimLevel(applicationContext, level) {
            imageExecutor.execute {
                VaultProcessBridge.trimVaultProcess(applicationContext, unbindAfter = false)
            }
            mainHandler.post {
                webViewRef?.clearCache(false)
                webViewRef?.evaluateJavascript(
                    "window.onNativeLowMemoryTrim && window.onNativeLowMemoryTrim($level);",
                    null
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        RamAuditManager.handleSystemTrimLevel(applicationContext, ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            imageExecutor.execute {
                VaultProcessBridge.trimVaultProcess(applicationContext, unbindAfter = false)
            }
            mainHandler.post {
                webViewRef?.clearCache(false)
                webViewRef?.evaluateJavascript(
                    "window.onNativeLowMemoryTrim && window.onNativeLowMemoryTrim(${ComponentCallbacks2.TRIM_MEMORY_COMPLETE});",
                    null
                )
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (blackoutReceiverRegistered) {
            runCatching { unregisterReceiver(blackoutUpdateReceiver) }
            blackoutReceiverRegistered = false
        }
        WaterSyncBus.activeListener = null
        VaultManager.webViewWipeHook = null
        VaultManager.panicStopActiveMediaHook = null
        val clearSessionOnDestroy = !isChangingConfigurations
        if (clearSessionOnDestroy && !isCameraGraceActiveNow()) {
            wipePendingCameraFileOnLock()
        }
        if (clearSessionOnDestroy) {
            dismissAndWipeRewardVideoDialog()
        }
        webViewRef?.apply {
            stopLoading()
            if (clearSessionOnDestroy) {
                clearHistory()
                clearFormData()
                clearCache(true)
            }
            destroy()
        }
        webViewRef = null
        if (clearSessionOnDestroy) {
            runCatching { CookieManager.getInstance().removeAllCookies(null) }
        }
        if (bridgeRef != null) {
            bridgeRef?.shutdown(clearSessionOnDestroy)
        } else if (clearSessionOnDestroy) {
            VaultManager.clearSessionInRam()
        }
        VaultProcessBridge.unbindQuietly(applicationContext)
        bridgeRef = null
        VikaBriefingManager.shutdown()
        imageExecutor.shutdownNow()
        super.onDestroy()
    }
}

class WebAppInterface(
    private val activity: MainActivity,
    private val webView: WebView,
    private val vaultManager: VaultManager
) {
    private val context = activity.applicationContext
    private val cryptoExecutor = Executors.newSingleThreadExecutor()
    private val networkExecutor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeUnlockSeq = AtomicLong(0L)

    fun cancelPendingUnlock() {
        activeUnlockSeq.incrementAndGet()
    }

    internal fun awaitPendingVaultWrites(timeoutMs: Long = 3_000L) {
        runCatching {
            cryptoExecutor.submit {}.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    init {
        WaterSyncBus.activeListener = {
            mainHandler.post {
                webView.evaluateJavascript(
                    "window.syncWaterFromNative && window.syncWaterFromNative();",
                    null
                )
            }
        }
    }

    private val aqEndpointCache = ConcurrentHashMap<String, String>()

    private fun requireActiveSession(): Boolean = VaultManager.hasActiveSession()

    private fun isSameSession(capturedGen: Long): Boolean =
        VaultManager.hasActiveSession() && VaultManager.getSessionGeneration() == capturedGen

    private fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun resolveGeminiSecret(keyOrRole: String): String =
        VaultManager.resolveSecretRole(keyOrRole)

    private fun invokeJsCallback(callbackName: String, argJsonLiteral: String) {
        val safeName = callbackName.replace(Regex("[^a-zA-Z0-9_$.]"), "")
        if (safeName.isBlank()) return
        val quoted = JSONObject.quote(argJsonLiteral)
        mainHandler.post {
            webView.evaluateJavascript("window['$safeName'] && window['$safeName']($quoted);", null)
        }
    }

    // --- Screen Keep-On, Screen Privacy (FLAG_SECURE) & Emergency Dialer ---
    @JavascriptInterface
    fun setKeepScreenOn(enabled: Boolean) {
        activity.setKeepScreenOnInternal(enabled)
    }

    // --- Active Workout Foreground Timer Service + WakeLock + Timestamp Persistence ---
    @JavascriptInterface
    fun startWorkoutTimerService(stateJson: String) {
        if (!requireActiveSession()) return
        WorkoutTimerService.startOrUpdate(context, stateJson)
    }

    @JavascriptInterface
    fun updateWorkoutTimerState(stateJson: String) {
        if (!requireActiveSession()) return
        val snap = WorkoutTimerService.parseSnapshot(stateJson)
        if (snap == null || !snap.active) {
            WorkoutTimerService.stopServiceAndClear(context)
        } else {
            WorkoutTimerService.startOrUpdate(context, stateJson)
        }
    }

    @JavascriptInterface
    fun stopWorkoutTimerService() {
        WorkoutTimerService.stopServiceAndClear(context)
    }

    @JavascriptInterface
    fun getActiveWorkoutTimerStateJson(): String {
        if (!requireActiveSession()) return ""
        return WorkoutTimerService.loadStateJson(context)
    }

    @JavascriptInterface
    fun setPrivacySecurityPolicy(flagSecure: Boolean, autoLockSec: Long) {
        if (!requireActiveSession()) {
            activity.setFlagSecureInternal(false)
            activity.updateStealthTaskDescription(false)
            return
        }
        if (VaultManager.getActiveSlot() != 0) {
            activity.syncWindowPrivacyForSession()
            return
        }
        activity.applyPrivacySecurityPolicy(flagSecure, autoLockSec)
    }

    @JavascriptInterface
    fun evaluateCalculatorExpression(expr: String): String =
        StealthCalculatorEngine.evaluate(expr)

    @JavascriptInterface
    fun isStealthFacadeDefault(): Boolean = BuildConfig.STEALTH_FACADE_DEFAULT

    @JavascriptInterface
    fun getAppFlavorMode(): String = BuildConfig.APP_FLAVOR_MODE

    @JavascriptInterface
    fun getKeyRingSummaryJson(): String = VaultManager.getKeyRingSummaryJson().toString()

    @JavascriptInterface
    fun openEmergencyDialer(number: String) {
        val safe = number.trim()
        if (safe !in setOf("103", "112")) return
        mainHandler.post {
            try {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$safe"))
                activity.launchExternalSystemFlow(ttlMs = 30_000L) {
                    activity.startActivity(intent)
                }
            } catch (e: Exception) {
                Log.w("QuickDialHelper", "Emergency dialer failed: ${e.message}")
            }
        }
    }

    // --- Vault (RAM-only key, 1-PIN onboarding, slot-neutral PIN change) ---
    @JavascriptInterface
    fun isVaultInitialized(): Boolean = vaultManager.isInitialized()

    @JavascriptInterface
    fun hasActiveVaultSession(): Boolean = VaultManager.hasActiveSession()

    @JavascriptInterface
    fun getVaultSessionGen(): Long = VaultManager.getSessionGeneration()

    @JavascriptInterface
    fun getVaultUsageStatus(): String = VaultManager.getVaultUsageJson().toString()

    @JavascriptInterface
    fun getSecretsStatus(): String {
        if (!requireActiveSession()) return "{}"
        return VaultManager.getSecretsStatusJson().toString()
    }

    @JavascriptInterface
    fun updateNativeSecret(field: String, value: String): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val ok = VaultManager.setNativeSecret(field, value)
        return VaultManager.getSecretsStatusJson().put("ok", ok).toString()
    }

    @JavascriptInterface
    fun getNativeBackupSecrets(): String {
        if (!requireActiveSession()) return "{}"
        return VaultManager.exportNativeSecretsJson().toString()
    }

    @JavascriptInterface
    fun restoreNativeBackupSecrets(secretsJson: String): Boolean {
        if (!requireActiveSession()) return false
        return try {
            val obj = JSONObject(secretsJson)
            VaultManager.restoreNativeSecretsFromJson(obj)
            true
        } catch (_: Exception) {
            false
        }
    }

    @Volatile
    private var previewPlayer: android.media.MediaPlayer? = null
    private val previewPlayerGen = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var previewTts: android.speech.tts.TextToSpeech? = null
    @Volatile
    private var previewTtsReady = false

    @JavascriptInterface
    fun lockVaultSessionNow() {
        cancelPendingUnlock()
        activity.setKeepScreenOnInternal(false)
        activity.setFlagSecureInternal(false)
        activity.updateStealthTaskDescription(false)
        activity.wipePendingCameraFileOnLock()
        activity.clearPendingTankgalState()
        activity.clearPendingVikaAudioState()
        activity.clearPendingPvtState()
        aqEndpointCache.clear()
        previewPlayerGen.incrementAndGet()
        runCatching { previewPlayer?.stop() }
        runCatching { previewPlayer?.release() }
        previewPlayer = null
        mainHandler.post {
            runCatching {
                webView.clearHistory()
                webView.clearFormData()
                webView.clearCache(true)
                CookieManager.getInstance().removeAllCookies(null)
            }
        }
        try {
            cryptoExecutor.execute {
                VaultManager.clearSessionInRam()
                VaultProcessBridge.trimVaultProcess(context, unbindAfter = true)
            }
        } catch (_: Exception) {
            VaultManager.clearSessionInRam()
            VaultProcessBridge.unbindQuietly(context)
        }
    }

    fun shutdown(clearVaultSession: Boolean = true) {
        cancelPendingUnlock()
        mainHandler.removeCallbacksAndMessages(null)
        aqEndpointCache.clear()
        previewPlayerGen.incrementAndGet()
        runCatching { previewPlayer?.stop() }
        runCatching { previewPlayer?.release() }
        previewPlayer = null
        runCatching { previewTts?.stop() }
        runCatching { previewTts?.shutdown() }
        previewTts = null
        previewTtsReady = false
        if (clearVaultSession) {
            runCatching {
                cryptoExecutor.execute { VaultManager.clearSessionInRam() }
            }.onFailure {
                VaultManager.clearSessionInRam()
            }
        }
        cryptoExecutor.shutdown()
        networkExecutor.shutdownNow()
    }

    @JavascriptInterface
    fun setupVaultSinglePinAsync(realPin: String, initialJson: String, callbackName: String) {
        val reqSeq = activeUnlockSeq.incrementAndGet()
        cryptoExecutor.execute {
            if (activeUnlockSeq.get() != reqSeq) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("stale", true).toString())
                return@execute
            }
            val ok = try {
                vaultManager.setupVaultSinglePin(realPin, initialJson)
            } catch (_: Exception) {
                false
            }
            if (activeUnlockSeq.get() != reqSeq) {
                VaultManager.clearSessionInRam()
                activity.syncWindowPrivacyForSession()
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("stale", true).toString())
                return@execute
            }
            activity.syncWindowPrivacyForSession()
            invokeJsCallback(
                callbackName,
                JSONObject()
                    .put("ok", ok)
                    .put("sessionGen", VaultManager.getSessionGeneration())
                    .toString()
            )
        }
    }

    @JavascriptInterface
    fun isKeystoreRecoveryNeeded(): Boolean = vaultManager.isKeystoreRecoveryNeeded()

    @JavascriptInterface
    fun unlockVaultAsync(pin: String, callbackName: String) {
        val reqSeq = activeUnlockSeq.incrementAndGet()
        cryptoExecutor.execute {
            if (activeUnlockSeq.get() != reqSeq) {
                invokeJsCallback(callbackName, JSONObject().put("status", "DENIED").put("stale", true).toString())
                return@execute
            }
            val res = try {
                vaultManager.unlockOrWipe(pin)
            } catch (e: Exception) {
                JSONObject().put("status", "ERROR").put("message", e.message ?: "Crypto error").toString()
            }
            if (activeUnlockSeq.get() != reqSeq) {
                VaultManager.clearSessionInRam()
                activity.syncWindowPrivacyForSession()
                invokeJsCallback(callbackName, JSONObject().put("status", "DENIED").put("stale", true).toString())
                return@execute
            }
            activity.clearPendingDeepLinksAfterUnlockJson(res)
            activity.syncWindowPrivacyForSession()
            invokeJsCallback(callbackName, res)
        }
    }

    @JavascriptInterface
    fun unlockVaultCandidatesAsync(candidatesJson: String, callbackName: String) {
        val reqSeq = activeUnlockSeq.incrementAndGet()
        cryptoExecutor.execute {
            if (activeUnlockSeq.get() != reqSeq) {
                invokeJsCallback(callbackName, JSONObject().put("status", "DENIED").put("stale", true).toString())
                return@execute
            }
            val candidates = mutableListOf<String>()
            val arr = runCatching { JSONArray(candidatesJson.ifBlank { "[]" }) }.getOrNull()
            if (arr != null) {
                for (i in 0 until minOf(arr.length(), 48)) {
                    val item = arr.optString(i, "")
                    if (item.isNotBlank()) candidates.add(item)
                }
            }
            val res = try {
                vaultManager.unlockOrWipeCandidates(candidates)
            } catch (e: Exception) {
                JSONObject().put("status", "ERROR").put("message", e.message ?: "Crypto error").toString()
            }
            if (activeUnlockSeq.get() != reqSeq) {
                VaultManager.clearSessionInRam()
                activity.syncWindowPrivacyForSession()
                invokeJsCallback(callbackName, JSONObject().put("status", "DENIED").put("stale", true).toString())
                return@execute
            }
            activity.clearPendingDeepLinksAfterUnlockJson(res)
            activity.syncWindowPrivacyForSession()
            invokeJsCallback(callbackName, res)
        }
    }

    @JavascriptInterface
    fun saveVaultStateAsync(jsonPayload: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("status", "LOCKED").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("status", "LOCKED").toString())
                return@execute
            }
            val resultObj = try {
                vaultManager.saveActiveSlot(jsonPayload.toByteArray(Charsets.UTF_8))
                    .put("sessionGen", VaultManager.getSessionGeneration())
            } catch (_: Exception) {
                JSONObject().put("status", "ERROR")
            }
            invokeJsCallback(callbackName, resultObj.toString())
        }
    }

    @JavascriptInterface
    fun changeCurrentSlotPinAsync(oldPin: String, newPin: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("status", "LOCKED").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("status", "LOCKED").toString())
                return@execute
            }
            val status = try {
                vaultManager.changeCurrentSlotPin(oldPin, newPin)
            } catch (_: Exception) {
                "ERROR"
            }
            invokeJsCallback(callbackName, JSONObject().put("status", status).toString())
        }
    }

    @JavascriptInterface
    fun configureHiddenCodesAsync(realPin: String, decoyPin: String, panicPin: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("status", "LOCKED").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("status", "LOCKED").toString())
                return@execute
            }
            val status = try {
                vaultManager.configureHiddenCodes(realPin, decoyPin, panicPin)
            } catch (_: Exception) {
                "ERROR"
            }
            invokeJsCallback(callbackName, JSONObject().put("status", status).toString())
        }
    }

    @JavascriptInterface
    fun configureSecurityCodesAsync(
        realPin: String,
        decoyPin: String,
        panicPin: String,
        sosPin: String,
        clearDecoy: Boolean,
        clearPanic: Boolean,
        clearSos: Boolean,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("status", "LOCKED").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("status", "LOCKED").toString())
                return@execute
            }
            val resJson = try {
                vaultManager.configureSecurityCodes(
                    realPin = realPin,
                    decoyPin = decoyPin,
                    panicPin = panicPin,
                    sosPin = sosPin,
                    clearDecoy = clearDecoy,
                    clearPanic = clearPanic,
                    clearSos = clearSos
                )
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("status", "ERROR").put("error", e.message ?: "Error").toString()
            }
            invokeJsCallback(callbackName, resJson)
        }
    }

    @JavascriptInterface
    fun getSecurityCodesStatusJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("slot", -1).put("allowed", false).toString()
        }
        return runCatching { vaultManager.getSecurityCodesStatusJson() }
            .getOrDefault("{\"slot\":-1,\"allowed\":false}")
    }

    @JavascriptInterface
    fun testSecurityCodeMatch(candidate: String): String {
        if (!requireActiveSession()) {
            return "{\"matched\":false,\"role\":\"none\"}"
        }
        return runCatching { vaultManager.testSecurityCodeMatch(candidate) }
            .getOrDefault("{\"matched\":false,\"role\":\"none\"}")
    }

    // --- Water & Alarms ---
    @JavascriptInterface
    fun peekWaterQueue(): String {
        val slot = VaultManager.getActiveSlot()
        if (!requireActiveSession() || slot != 0) return "[]"
        return WaterSyncBus.peekPendingJson(context, slot)
    }

    @JavascriptInterface
    fun ackWaterQueue(ackIdsJson: String, authoritativeTodayMl: Int) {
        val slot = VaultManager.getActiveSlot()
        if (!requireActiveSession() || slot != 0) return
        WaterSyncBus.ackEventsAndSyncDisplay(context, ackIdsJson, authoritativeTodayMl, slot)
    }

    @JavascriptInterface
    fun peekVoiceLogQueue(): String {
        val slot = VaultManager.getActiveSlot()
        if (!requireActiveSession() || slot != 0) return "[]"
        return VoiceCallActionLogger.peekPendingJson(context)
    }

    @JavascriptInterface
    fun ackVoiceLogQueue(ackIdsJson: String) {
        val slot = VaultManager.getActiveSlot()
        if (!requireActiveSession() || slot != 0) return
        VoiceCallActionLogger.ackPendingIds(context, ackIdsJson)
    }

    @JavascriptInterface
    fun scheduleWaterAlarm(delaySeconds: Long): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        return WaterSyncBus.scheduleWaterReminderWithQuietHours(context, delaySeconds)
    }

    @JavascriptInterface
    fun configureWaterHydration(weightKg: Double, goal: String, normMl: Int, intervalMin: Int, enabled: Boolean): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        WaterSyncBus.updateHydrationProfile(context, weightKg, goal, normMl, intervalMin, enabled)
        return JSONObject(WaterSyncBus.getHydrationStatusJson(context)).put("ok", true).toString()
    }

    @JavascriptInterface
    fun getWaterHydrationStatus(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return "{}"
        return WaterSyncBus.getHydrationStatusJson(context)
    }

    @JavascriptInterface
    fun testWaterSipNotification(): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        return WaterSyncBus.dispatchWaterSipNotification(context, isTest = true)
    }

    @JavascriptInterface
    fun setActiveSpeechLocale(speechLocale: String) {
        activity.saveSpeechLocale(speechLocale)
    }

    @JavascriptInterface
    fun canScheduleExactAlarms(): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    @JavascriptInterface
    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            try {
                activity.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    @JavascriptInterface
    fun isIgnoringBatteryOptimizations(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } else {
            true
        }
    }

    @JavascriptInterface
    fun openBatteryOptimizationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }
        try {
            activity.startActivity(intent)
        } catch (_: Exception) {
            try {
                activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            } catch (_: Exception) {
            }
        }
    }

    @JavascriptInterface
    fun openHyperOsAutoStartSettings() {
        val miuiIntent = Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        }
        try {
            activity.startActivity(miuiIntent)
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    @JavascriptInterface
    fun openAppDetailsSettings() {
        try {
            activity.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        } catch (_: Exception) {
        }
    }

    @JavascriptInterface
    fun openCoachChannelSettings() {
        mainHandler.post {
            CoachScheduler.ensureCoachChannel(context)
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, CoachScheduler.CHANNEL_ID)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            }
            try {
                activity.startActivity(intent)
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    @JavascriptInterface
    fun showNotification(title: String, message: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "system_alerts"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { nm.deleteNotificationChannel("tank_alerts") }
            val notifSound = runCatching {
                android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            }.getOrNull()
            val attrs = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val ch = NotificationChannel(channelId, "Уведомления и таймеры", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Системные уведомления и таймеры"
                if (notifSound != null) setSound(notifSound, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 90L, 70L, 120L)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            nm.createNotificationChannel(ch)
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(contentPi)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }

    @JavascriptInterface
    fun syncCoachPushConfig(configJson: String): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("slotAllowed", false).toString()
        }
        return try {
            val req = JSONObject(configJson)
            val enabled = req.optBoolean("enabled", false)
            val rawMode = req.optString("scheduleMode", "full_day").ifBlank { "full_day" }
            val mode = if (rawMode == "sparse_3h") "sparse_3h" else "full_day"
            val cfg = CoachScheduler.PushConfig(
                enabled = enabled,
                aiEnabled = req.optBoolean("aiEnabled", true),
                style = req.optString("style", "cheeky_wife").ifBlank { "cheeky_wife" },
                scheduleMode = mode,
                lockscreenVisible = req.optBoolean("lockscreenVisible", false),
                trainerKey = VaultManager.getNativeSecret("trainerKey"),
                trainerBackupKey = VaultManager.getNativeSecret("trainerBackupKey"),
                trainerCustomUrl = req.optString("trainerCustomUrl", "").trim().take(320),
                trainerCustomKey = VaultManager.getNativeSecret("trainerCustomKey"),
                trainerCustomModel = req.optString("trainerCustomModel", "").trim().take(120),
                visionKey = VaultManager.getNativeSecret("visionKey"),
                visionBackupKey = VaultManager.getNativeSecret("visionBackupKey"),
                visionCustomUrl = req.optString("visionCustomUrl", "").trim().take(320),
                visionCustomKey = VaultManager.getNativeSecret("visionCustomKey"),
                nextDnsHost = req.optString("nextDnsHost", ResilientNetwork.DEFAULT_NEXTDNS_HOST).trim(),
                dossierSummary = req.optString("dossierSummary", "").take(1200),
                workoutPlanSummary = req.optString("workoutPlanSummary", "").take(1800),
                suppsSummary = req.optString("suppsSummary", "").take(400),
                liveStateDay = req.optString("liveStateDay", "").take(20),
                liveStateSummary = req.optString("liveStateSummary", "").take(1300),
                langCode = req.optString("langCode", "ru").trim().take(16).ifBlank { "ru" },
                customExercisesSummary = req.optString("customExercisesSummary", "").take(900),
                localFullDossier = req.optString("localFullDossier", "").take(2600),
                dailyCommentDay = req.optString("dailyCommentDay", "").take(20),
                dailyCommentText = req.optString("dailyCommentText", "").take(1500),
                dailyCommentTags = req.optString("dailyCommentTags", "").take(250),
                skipCompletedCheckpoints = req.optBoolean("skipCompletedCheckpoints", true),
                aiPoolJson = VaultManager.getRawAiPoolJson(),
                rewardSendCaptionToAi = req.optBoolean("rewardSendCaptionToAi", true)
            )
            CoachScheduler.saveConfig(context, cfg)
            if (req.has("rewardPhotosMeta")) {
                CoachScheduler.saveRewardCatalog(context, req.optJSONArray("rewardPhotosMeta"))
            }
            if (!enabled) {
                CoachScheduler.cancelAllAlarms(context)
                return JSONObject()
                    .put("ok", true)
                    .put("enabled", false)
                    .put("exact", false)
                    .put("scheduleMode", mode)
                    .toString()
            }
            val exactOk = CoachScheduler.scheduleAllCheckpoints(context, mode)
            JSONObject()
                .put("ok", true)
                .put("enabled", true)
                .put("exact", exactOk)
                .put("scheduleMode", mode)
                .toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Ошибка планировщика").toString()
        }
    }

    @JavascriptInterface
    fun notifyTrainerLimitOfflineFallback(reason: String, customHint: String, force: Boolean): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return try {
            CoachScheduler.dispatchLimitFallbackNotification(
                ctx = context,
                reason = reason.take(120),
                customHint = customHint.take(180),
                force = force
            ).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "Ошибка уведомления").toString()
        }
    }

    @JavascriptInterface
    fun popPendingCoachChatMessagesJson(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return "[]"
        }
        return runCatching {
            CoachScheduler.popPendingChatMessages(context).toString()
        }.getOrDefault("[]")
    }

    @JavascriptInterface
    fun previewCoachSound(isBlackout: Boolean): Boolean {
        return try {
            val resId = if (isBlackout) R.raw.tank_blackout_alert else R.raw.tank_chime
            val mp = android.media.MediaPlayer.create(context, resId) ?: return false
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
            }
            mp.setOnErrorListener { player, _, _ ->
                runCatching { player.release() }
                true
            }
            mp.start()
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun testCoachNotificationNowAsync(checkpointIdx: Int, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val resObj = try {
                val modelUsed = CoachScheduler.generateAndDispatchCoachPush(
                    context,
                    checkpointIdx.coerceIn(0, CoachScheduler.DAILY_CHECKPOINTS.lastIndex),
                    isTestNow = true
                )
                JSONObject().put("ok", true).put("model", modelUsed)
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "Push failed")
            }
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            resObj.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, resObj.toString())
        }
    }

    @JavascriptInterface
    fun scheduleCoachRewardNotification(contextHint: String, delaySeconds: Int): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return try {
            val res = CoachScheduler.scheduleDelayedRewardPhotoDetailed(
                ctx = context,
                contextHint = contextHint.take(200),
                delaySeconds = delaySeconds
            )
            JSONObject()
                .put("ok", res.scheduled)
                .put("exact", res.exact)
                .put("delaySeconds", delaySeconds.coerceIn(5, 3600))
                .toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("exact", false).put("error", e.message ?: "Ошибка таймера награды").toString()
        }
    }

    @JavascriptInterface
    fun testRewardNotificationNowAsync(photoId: String, contextHint: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val resObj = try {
                CoachScheduler.dispatchRewardPhotoNotification(
                    ctx = context,
                    contextHint = contextHint.take(200),
                    explicitPhotoId = photoId.trim()
                )
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "Ошибка награды")
            }
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            resObj.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, resObj.toString())
        }
    }

    @JavascriptInterface
    fun markRewardPhotoShownFromJs(photoId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        val cleanId = photoId.trim().take(64)
        if (cleanId.isBlank()) return false
        CoachScheduler.markRewardPhotoShown(context, cleanId)
        return true
    }

    @JavascriptInterface
    fun resetRewardCycleFromJs(): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        CoachScheduler.resetRewardCycle(context)
        return true
    }

    @JavascriptInterface
    fun consumePendingOpenModule(): String = activity.consumePendingOpenModuleInternal()

    @JavascriptInterface
    fun consumePendingOpenRewardId(): String = activity.consumePendingOpenRewardIdInternal()

    @JavascriptInterface
    fun hasEncryptedVideo(mediaId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        val clean = mediaId.trim()
        if (clean.isEmpty()) return false
        return VaultGalleryManager.hasEncryptedVideo(context, clean)
    }

    @JavascriptInterface
    fun pickRewardVideoAndStoreAsync(mediaId: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchRewardVideoPicker(mediaId, callbackName)
    }

    @JavascriptInterface
    fun playRewardVideoNative(mediaId: String, title: String, caption: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        activity.showRewardVideoDialog(mediaId, title, caption)
        return true
    }

    @JavascriptInterface
    fun notifyTrainerReplyReady(title: String, previewText: String, forceWhenForeground: Boolean): Boolean {
        if (!requireActiveSession()) return false
        val safeBody = previewText.replace(Regex("""\s+"""), " ").trim().take(310)
        if (safeBody.isBlank()) return false
        val safeTitle = CoachScheduler.compactNotificationTitle(title.trim().ifBlank { "💬 Новое сообщение" }, 30)
        return try {
            val enabled = runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(true)
            if (!enabled) return false
            val cfg = CoachScheduler.loadConfig(context)
            CoachScheduler.postCoachNotification(
                ctx = context,
                notifId = 4909,
                title = safeTitle,
                body = safeBody,
                lockscreenVisible = cfg.lockscreenVisible,
                useBlackoutSound = false,
                inboxSender = "Вика · Тренер",
                inboxBadge = "💬 Ответ",
                openModule = "chat",
                recordToInbox = false
            )
            true
        } catch (e: Exception) {
            Log.w("SystemNotif", "notifyTrainerReplyReady failed: ${e.message}")
            false
        }
    }

    @JavascriptInterface
    fun copyTextToClipboard(text: String): Boolean {
        return copySensitiveTextToClipboard(text, 60)
    }

    @JavascriptInterface
    fun copySensitiveTextToClipboard(text: String, autoClearSec: Int = 60): Boolean {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Расчёт", text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            cm.setPrimaryClip(clip)
            if (autoClearSec > 0) {
                activity.scheduleSensitiveClipClear(text, autoClearSec)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun readTextFromClipboard(): String {
        if (!requireActiveSession()) return ""
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return ""
            if (clip.itemCount <= 0) return ""
            clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    // --- Native Food Photo Compression & Optional Voice Input ---
    @JavascriptInterface
    fun pickAndCompressFoodPhotoAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchFoodPhotoPicker(callbackName, 1024)
    }

    @JavascriptInterface
    fun pickAvatarPhotoAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchFoodPhotoPicker(callbackName, 256, null)
    }

    @JavascriptInterface
    fun takeAvatarPhotoAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchFoodCameraCapture(callbackName, 256, null)
    }

    @JavascriptInterface
    fun syncCoachNotificationAvatar(base64OrEmpty: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        return VaultGalleryManager.saveCoachAvatar(context, base64OrEmpty)
    }

    @JavascriptInterface
    fun takeFoodPhotoAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchFoodCameraCapture(callbackName, 1024, null)
    }

    // --- Encrypted Dossier Gallery (Slot 0 only, outside 2MB Vault slot) ---
    @JavascriptInterface
    fun pickGalleryPhotoAndStoreAsync(photoId: String, maxSide: Int, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchFoodPhotoPicker(callbackName, maxSide.coerceIn(256, 1280), photoId)
    }

    @JavascriptInterface
    fun takeGalleryPhotoAndStoreAsync(photoId: String, maxSide: Int, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchFoodCameraCapture(callbackName, maxSide.coerceIn(256, 1280), photoId)
    }

    @JavascriptInterface
    fun saveGalleryPhotoBase64Async(photoId: String, base64Data: String, maxSide: Int, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            val out = if (!isSameSession(capturedGen) || VaultManager.getActiveSlot() != 0) {
                JSONObject().put("ok", false).put("locked", true)
            } else {
                runCatching {
                    val saved = VaultGalleryManager.saveEncryptedPhotoFromBase64(context, photoId, base64Data, maxSide.coerceIn(256, 1280))
                    if (saved.optBoolean("ok", false)) {
                        val thumb = VaultGalleryManager.loadDecryptedPhotoBase64(context, photoId, true)
                        saved.put("thumbBase64", thumb.optString("base64", ""))
                    }
                    saved
                }.getOrElse { e ->
                    JSONObject().put("ok", false).put("error", e.message ?: "Ошибка шифрования фото")
                }
            }
            invokeJsCallback(callbackName, out.toString())
        }
    }

    @JavascriptInterface
    fun loadGalleryPhotoAsync(photoId: String, thumbOnly: Boolean, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            val out = if (!isSameSession(capturedGen) || VaultManager.getActiveSlot() != 0) {
                JSONObject().put("ok", false).put("locked", true)
            } else {
                runCatching {
                    VaultGalleryManager.loadDecryptedPhotoBase64(context, photoId, thumbOnly)
                }.getOrElse { e ->
                    JSONObject().put("ok", false).put("error", e.message ?: "Ошибка расшифровки")
                }
            }
            invokeJsCallback(callbackName, out.toString())
        }
    }

    @JavascriptInterface
    fun deleteGalleryPhoto(photoId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        return runCatching { VaultGalleryManager.deletePhoto(context, photoId) }.getOrDefault(false)
    }

    @JavascriptInterface
    fun pruneGalleryOrphans(keepIdsJson: String): Int {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return 0
        return runCatching {
            val arr = JSONArray(keepIdsJson)
            val ids = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optString(i, "").trim()
                if (id.isNotEmpty()) ids.add(id)
            }
            VaultGalleryManager.pruneOrphans(context, ids)
        }.getOrDefault(0)
    }

    @JavascriptInterface
    fun verifyGalleryIntegrityAsync(idsJson: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            val out = if (!isSameSession(capturedGen) || VaultManager.getActiveSlot() != 0) {
                JSONObject().put("ok", false).put("locked", true)
            } else {
                runCatching {
                    val arr = JSONArray(idsJson)
                    val ids = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val id = arr.optString(i, "").trim()
                        if (id.isNotEmpty()) ids.add(id)
                    }
                    VaultGalleryManager.verifyAllIntegrity(context, ids)
                }.getOrElse { e ->
                    JSONObject().put("ok", false).put("error", e.message ?: "Ошибка проверки")
                }
            }
            invokeJsCallback(callbackName, out.toString())
        }
    }

    @JavascriptInterface
    fun buildGalleryCollageBase64Async(itemsJson: String, maxPanelSide: Int, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            val out = if (!isSameSession(capturedGen) || VaultManager.getActiveSlot() != 0) {
                JSONObject().put("ok", false).put("locked", true)
            } else {
                PoseAndCollageHelper.buildCollageBase64FromGalleryIds(
                    ctx = context,
                    itemsJson = itemsJson,
                    panelMaxSidePx = maxPanelSide.coerceIn(256, 768)
                )
            }
            invokeJsCallback(callbackName, out.toString())
        }
    }

    @JavascriptInterface
    fun analyzeGalleryPoseOfflineAsync(photoId: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        cryptoExecutor.execute {
            val out = if (!isSameSession(capturedGen) || VaultManager.getActiveSlot() != 0) {
                JSONObject().put("ok", false).put("locked", true)
            } else {
                PoseAndCollageHelper.analyzeGalleryPoseOffline(context, photoId)
            }
            invokeJsCallback(callbackName, out.toString())
        }
    }

    @JavascriptInterface
    fun preAnalyzeFoodImageAsync(base64Data: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val res = try {
                FoodPreAnalyzer.analyzeBase64(base64Data)
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "ML pre-analysis failed")
            }
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            invokeJsCallback(callbackName, res.toString())
        }
    }

    @JavascriptInterface
    fun setNextDnsProfile(hostOrId: String) {
        ResilientNetwork.setNextDnsProfile(hostOrId)
    }

    @JavascriptInterface
    fun setOrbotSocksEnabled(enabled: Boolean): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        ResilientNetwork.setOrbotSocksEnabled(context, enabled)
        return JSONObject()
            .put("ok", true)
            .put("orbotSocksEnabled", ResilientNetwork.isOrbotSocksEnabled(context))
            .put("orbotSocksReachable", ResilientNetwork.isOrbotSocksReachable())
            .toString()
    }

    @JavascriptInterface
    fun getOrbotSocksEnabled(): Boolean = ResilientNetwork.isOrbotSocksEnabled(context)

    @JavascriptInterface
    fun canUseVoiceInput(): Boolean {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        return context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
    }

    @JavascriptInterface
    fun startVoiceFoodAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchVoiceFoodRecognizer(callbackName, "Назови еду и вес...")
    }

    @JavascriptInterface
    fun startVoiceInputAsync(prompt: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchVoiceFoodRecognizer(callbackName, prompt)
    }

    // --- File Export ---
    @JavascriptInterface
    fun saveExportFileBase64(filename: String, mimeType: String, base64Data: String): Boolean {
        if (!requireActiveSession()) return false
        return try {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            val cleanName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Raschet")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Raschet"
                )
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, cleanName)).use { it.write(bytes) }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    // --- Native Gemini Proxy (x-goog-api-key header + AQ. Express routing + LogFox safe diagnostics) ---
    private fun keyPrefixTag(key: String): String {
        val prefix = when {
            key.startsWith("AIza") -> "AIza"
            key.startsWith("AQ.") -> "AQ"
            else -> "custom"
        }
        return "$prefix(len=${key.length})"
    }

    private fun extractGeminiErrorMsg(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return try {
            val obj = JSONObject(rawBody)
            obj.optJSONObject("error")?.optString("message", "")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message", "")
        } catch (_: Exception) {
            rawBody.take(200)
        }
    }

    @JavascriptInterface
    fun fetchGeminiModelsAsync(apiKey: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).put("error", "Сейф заблокирован").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val cleanKey = resolveGeminiSecret(apiKey)
            if (cleanKey.isEmpty()) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Пустой ключ").toString())
                return@execute
            }

            val fallbackList = JSONArray(AiModelPolicy.getCascadeForProvider("google", AiModelPolicy.ROLE_CHAT))

            var apiErrorNote = ""
            try {
                Log.d("NetSyncClient", "fetchGeminiModels key=${keyPrefixTag(cleanKey)}")
                val resp = ResilientNetwork.get(
                    urlString = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100",
                    headers = mapOf("x-goog-api-key" to cleanKey),
                    connectTimeoutMs = 12_000,
                    readTimeoutMs = 15_000
                )
                Log.d("NetSyncClient", "fetchGeminiModels status=${resp.status} via=${resp.resolvedVia} bodyLen=${resp.body.length}")
                if (!isSameSession(capturedGen)) {
                    invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                    return@execute
                }
                if (resp.ok) {
                    val json = JSONObject(resp.body)
                    val arr = json.optJSONArray("models") ?: JSONArray()
                    val rawNames = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val m = arr.getJSONObject(i)
                        val name = m.optString("name", "").removePrefix("models/")
                        val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                        if (name.isNotBlank() &&
                            methods.contains("generateContent") &&
                            !AiModelPolicy.isBlacklistedModelForRole(name, AiModelPolicy.ROLE_CHAT, "google")
                        ) {
                            rawNames.add(name)
                        }
                    }
                    fun modelPriorityScore(id: String): Int {
                        val l = id.lowercase()
                        return when {
                            l == "gemini-4-hydrogen" -> 0
                            l == "gemini-3.8-flash" -> 1
                            l == "gemini-3.7-flash" -> 2
                            l == "gemini-3.6-flash" -> 3
                            l == "gemini-3.5-flash" -> 4
                            l == "gemini-3-flash-preview" -> 5
                            l == "gemini-2.5-flash" -> 6
                            l == "gemini-3.5-flash-lite" -> 7
                            l == "gemini-3.1-flash-lite-preview" || l == "gemini-3.1-flash-lite" -> 8
                            l == "gemini-flash-lite-latest" -> 9
                            l == "gemini-4-helium" || l == "gemini-helium" -> 10
                            l == "gemini-2.5-flash-lite" -> 11
                            l == "gemma-4-26b-a4b-it" -> 12
                            l.contains("hydrogen") || l.contains("gemini-4") -> 13
                            l.contains("helium") -> 14
                            l.contains("gemini-3.8") || l.contains("gemini-3.7") -> 15
                            l.contains("gemini-3.6") -> 16
                            l.contains("gemini-3.5") -> 17
                            l.contains("gemini-3") -> 18
                            l.contains("gemini-2.5") -> 19
                            l.contains("gemma-4") -> 20
                            l.contains("flash") -> 21
                            l.contains("pro") -> 22
                            else -> 25
                        }
                    }
                    val sortedNames = rawNames.distinct().sortedWith(compareBy({ modelPriorityScore(it) }, { it }))
                    val filtered = JSONArray(sortedNames)
                    if (filtered.length() > 0) {
                        invokeJsCallback(
                            callbackName,
                            JSONObject()
                                .put("ok", true)
                                .put("fallback", false)
                                .put("resolvedVia", resp.resolvedVia)
                                .put("keyTag", keyPrefixTag(cleanKey))
                                .put("models", filtered)
                                .put("sessionGen", capturedGen)
                                .toString()
                        )
                        return@execute
                    }
                    apiErrorNote = "API вернул 0 подходящих моделей"
                } else {
                    val errDetail = extractGeminiErrorMsg(resp.body).ifBlank { resp.error }
                    apiErrorNote = "HTTP ${resp.status}${if (errDetail.isNotBlank()) ": $errDetail" else ""}"
                    Log.w("NetSyncClient", "fetchGeminiModels rejected: $apiErrorNote")
                }
            } catch (t: Throwable) {
                apiErrorNote = "${t.javaClass.simpleName}: ${t.message ?: "network error"}"
                Log.e("NetSyncClient", "fetchGeminiModels exception: $apiErrorNote")
            }

            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }

            // Vertex Express AQ. keys often cannot query models.list; provide curated fallback list cleanly
            val msg = if (cleanKey.startsWith("AQ.")) {
                "AQ-ключ ($apiErrorNote): загружен базовый список моделей"
            } else {
                "Не удалось получить список с API ($apiErrorNote) — показан базовый набор"
            }
            invokeJsCallback(
                callbackName,
                JSONObject()
                    .put("ok", true)
                    .put("fallback", true)
                    .put("note", msg)
                    .put("models", fallbackList)
                    .put("sessionGen", capturedGen)
                    .toString()
            )
        }
    }

    @JavascriptInterface
    fun callGeminiAsync(
        apiKey: String,
        modelId: String,
        payloadJson: String,
        deadlineMs: Long,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false).put("status", 0).put("locked", true).put("error", "Сейф заблокирован").toString()
            )
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val resultJson = try {
                val cleanKey = resolveGeminiSecret(apiKey)
                val cleanModel = modelId.trim().removePrefix("models/")
                if (cleanKey.isEmpty() || cleanModel.isEmpty()) {
                    JSONObject().put("ok", false).put("status", 0).put("error", "Не указан ключ или модель")
                } else {
                    val startedAt = SystemClock.elapsedRealtime()
                    Log.d("NetSyncClient", "callGemini start model=$cleanModel key=${keyPrefixTag(cleanKey)} payloadLen=${payloadJson.length} deadline=${deadlineMs}ms")
                    val result = callGeminiWithFallback(cleanKey, cleanModel, payloadJson, deadlineMs = deadlineMs)
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    result.put("elapsedMs", elapsed)
                    Log.d(
                        "NetSyncClient",
                        "callGemini done model=$cleanModel ok=${result.optBoolean("ok")} status=${result.optInt("status")} endpoint=${result.optString("endpoint")} via=${result.optString("resolvedVia")} elapsed=${elapsed}ms"
                    )
                    result
                }
            } catch (t: Throwable) {
                Log.e("NetSyncClient", "callGemini fatal: ${t.javaClass.simpleName}: ${t.message}")
                JSONObject().put("ok", false).put("status", 0).put("error", "${t.javaClass.simpleName}: ${t.message ?: "Unknown error"}")
            }

            if (!isSameSession(capturedGen)) {
                invokeJsCallback(
                    callbackName,
                    JSONObject()
                        .put("ok", false)
                        .put("status", 0)
                        .put("locked", true)
                        .put("sessionGen", VaultManager.getSessionGeneration())
                        .put("error", "Сессия завершена")
                        .toString()
                )
                return@execute
            }
            resultJson.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, resultJson.toString())
        }
    }

    @JavascriptInterface
    fun checkCustomAiEndpointUrl(endpointUrl: String): String {
        val err = ResilientNetwork.checkCustomAiEndpoint(endpointUrl)
        return JSONObject()
            .put("ok", err == null)
            .put("error", err ?: "")
            .toString()
    }

    @JavascriptInterface
    fun callOpenAiCompatAsync(
        endpointUrl: String,
        keyOrRole: String,
        payloadJson: String,
        deadlineMs: Long,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false).put("status", 0).put("locked", true).put("error", "Сейф заблокирован").toString()
            )
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val resultJson = try {
                val cleanKey = resolveGeminiSecret(keyOrRole)
                val cleanUrl = endpointUrl.trim()
                val isLoop = cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                    cleanUrl.startsWith("https://127.0.0.1", ignoreCase = true)
                val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(cleanUrl)
                val startedAt = SystemClock.elapsedRealtime()
                val maxCap = if (resolvedProv == "nvidia") 8_000L else 60_000L
                val budget = deadlineMs.coerceIn(4_000L, maxCap).toInt()
                val resp = ResilientNetwork.postOpenAiCompatJson(
                    endpointUrl = cleanUrl,
                    bearerKey = cleanKey,
                    jsonBody = payloadJson,
                    connectTimeoutMs = if (isLoop) 3_000 else minOf(10_000, budget - 500).coerceAtLeast(1_500),
                    readTimeoutMs = budget,
                    callTimeoutMs = budget,
                    allowLoopback = isLoop,
                    expectedProvider = resolvedProv
                )
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                if (resp.ok) {
                    JSONObject()
                        .put("ok", true)
                        .put("status", resp.status)
                        .put("body", resp.body)
                        .put("endpoint", "custom-openai")
                        .put("resolvedVia", resp.resolvedVia)
                        .put("elapsedMs", elapsed)
                } else {
                    val errDetail = extractGeminiErrorMsg(resp.body).ifBlank { resp.error }.ifBlank { "HTTP ${resp.status}" }
                    JSONObject()
                        .put("ok", false)
                        .put("status", resp.status)
                        .put("body", resp.body)
                        .put("endpoint", "custom-openai")
                        .put("resolvedVia", resp.resolvedVia)
                        .put("error", errDetail)
                        .put("elapsedMs", elapsed)
                }
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("status", 0).put("error", t.message ?: "Ошибка OpenAI-совместимого провайдера")
            }

            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("status", 0).put("locked", true).toString())
                return@execute
            }
            resultJson.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, resultJson.toString())
        }
    }

    @JavascriptInterface
    fun testOpenAiCompatAsync(
        endpointUrl: String,
        keyOrRole: String,
        modelId: String,
        callbackName: String
    ) {
        val cleanModel = modelId.trim()
        if (cleanModel.isEmpty()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Укажи ID модели").toString())
            return
        }
        val probeBody = JSONObject()
            .put("model", cleanModel)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Ответь словом: ОК")))
            .put("max_tokens", 16)
            .put("temperature", 0)
            .toString()
        callOpenAiCompatAsync(endpointUrl, keyOrRole, probeBody, 15_000L, callbackName)
    }

    private fun resolveSecretOrPoolProfile(keyOrToken: String): String {
        val raw = keyOrToken.trim()
        if (raw.startsWith("__POOL_PROFILE__:")) {
            val profId = raw.removePrefix("__POOL_PROFILE__:").trim()
            if (profId.isNotEmpty() && VaultManager.hasActiveSession()) {
                return VaultManager.getAiPoolProfileById(profId)?.apiKey.orEmpty().trim()
            }
            return ""
        }
        return resolveGeminiSecret(raw)
    }

    private fun extractGeminiReplyPreview(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return runCatching {
            val root = JSONObject(rawBody)
            val parts = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.optBoolean("thought", false)) continue
                    val t = p.optString("text", "")
                    if (t.isNotBlank()) sb.append(t)
                }
            }
            AiModelPolicy.stripThinkingBlocks(sb.toString())
        }.getOrDefault("")
    }

    private fun defaultChatEndpointForProvider(providerTag: String): String = when (providerTag.trim().lowercase()) {
        "groq" -> "https://api.groq.com/openai/v1/chat/completions"
        "openrouter" -> "https://openrouter.ai/api/v1/chat/completions"
        "nvidia" -> "https://integrate.api.nvidia.com/v1/chat/completions"
        "mistral" -> "https://api.mistral.ai/v1/chat/completions"
        "github" -> "https://models.github.ai/inference/chat/completions"
        "requesty" -> "https://router.requesty.ai/v1/chat/completions"
        "zai" -> "https://api.z.ai/api/paas/v4/chat/completions"
        "cohere" -> "https://api.cohere.ai/compatibility/v1/chat/completions"
        "ovhcloud" -> "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
        "termux_local" -> "http://127.0.0.1:11434/v1/chat/completions"
        "grok" -> "https://api.x.ai/v1/chat/completions"
        else -> ""
    }

    @JavascriptInterface
    fun fetchProviderModelsAsync(
        providerTag: String,
        endpointUrl: String,
        keyOrToken: String,
        role: String,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).put("error", "Сейф заблокирован").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val prov = AiModelPolicy.resolveProviderFromUrlOrTag(endpointUrl, providerTag)
            val cleanUrl = endpointUrl.trim().ifBlank { defaultChatEndpointForProvider(prov) }
            val cleanKey = resolveSecretOrPoolProfile(keyOrToken)
            val normRole = role.trim().lowercase().ifEmpty { AiModelPolicy.ROLE_CHAT }
            val isLoop = prov == "termux_local" ||
                cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                cleanUrl.startsWith("https://127.0.0.1", ignoreCase = true)
            val isKeyless = isLoop || prov == "ovhcloud"

            val fallbackList = AiModelPolicy.getCascadeForProvider(prov, normRole)
            val fallbackDetails = JSONArray().apply {
                fallbackList.forEach { mId ->
                    val (tier, pLabel) = AiModelPolicy.inferModelPricing(prov, mId, null, cleanUrl)
                    put(
                        AiModelPolicy.DiscoveredModelInfo(
                            id = mId,
                            displayName = mId,
                            pricingTier = tier,
                            pricingLabel = pLabel,
                            supportsVision = normRole == AiModelPolicy.ROLE_VISION,
                            contextLength = 0
                        ).toJson()
                    )
                }
            }

            if (!isKeyless && cleanKey.isBlank()) {
                invokeJsCallback(
                    callbackName,
                    JSONObject()
                        .put("ok", false)
                        .put("provider", prov)
                        .put("error", "Сначала вставь API ключ для ${prov.uppercase()}")
                        .put("fallbackModels", JSONArray(fallbackList))
                        .put("fallbackDetails", fallbackDetails)
                        .put("sessionGen", capturedGen)
                        .toString()
                )
                return@execute
            }

            val modelsUrl = AiModelPolicy.resolveModelsListUrl(prov, cleanUrl)
            if (modelsUrl.isBlank()) {
                val msg = if (prov == "cloudflare") {
                    "Укажи Cloudflare Account ID для загрузки каталога"
                } else {
                    "Укажи Endpoint URL для загрузки моделей"
                }
                invokeJsCallback(
                    callbackName,
                    JSONObject()
                        .put("ok", false)
                        .put("fallback", true)
                        .put("provider", prov)
                        .put("error", msg)
                        .put("fallbackModels", JSONArray(fallbackList))
                        .put("fallbackDetails", fallbackDetails)
                        .put("sessionGen", capturedGen)
                        .toString()
                )
                return@execute
            }

            if (isLoop && !ResilientNetwork.isLoopbackEndpointReachable(cleanUrl, 250)) {
                invokeJsCallback(
                    callbackName,
                    JSONObject()
                        .put("ok", false)
                        .put("fallback", true)
                        .put("provider", prov)
                        .put("error", "Локальный сервер Termux 127.0.0.1 не отвечает")
                        .put("fallbackModels", JSONArray(fallbackList))
                        .put("fallbackDetails", fallbackDetails)
                        .put("sessionGen", capturedGen)
                        .toString()
                )
                return@execute
            }

            val headers = when {
                prov == "google" -> mapOf("x-goog-api-key" to cleanKey)
                cleanKey.isNotBlank() -> mapOf("Authorization" to "Bearer $cleanKey")
                else -> emptyMap()
            }

            val tStart = SystemClock.elapsedRealtime()
            var resp = ResilientNetwork.get(
                urlString = modelsUrl,
                headers = headers,
                connectTimeoutMs = if (isLoop) 3_000 else 12_000,
                readTimeoutMs = if (isLoop) 6_000 else 18_000,
                allowLoopback = isLoop
            )
            if (!resp.ok && prov == "github" && resp.status == 404) {
                resp = ResilientNetwork.get(
                    urlString = "https://models.github.ai/models",
                    headers = headers,
                    connectTimeoutMs = 12_000,
                    readTimeoutMs = 18_000,
                    allowLoopback = false
                )
            }
            val ms = SystemClock.elapsedRealtime() - tStart

            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }

            if (resp.ok) {
                val parsed = AiModelPolicy.parseProviderModelsCatalog(prov, cleanUrl, normRole, resp.body)
                if (parsed.isNotEmpty()) {
                    val idsArr = JSONArray()
                    val detailsArr = JSONArray()
                    parsed.forEach { info ->
                        idsArr.put(info.id)
                        detailsArr.put(info.toJson())
                    }
                    invokeJsCallback(
                        callbackName,
                        JSONObject()
                            .put("ok", true)
                            .put("fallback", false)
                            .put("provider", prov)
                            .put("status", resp.status)
                            .put("ms", ms)
                            .put("via", resp.resolvedVia)
                            .put("keyTag", if (cleanKey.isNotEmpty()) VaultManager.maskSecret(cleanKey) else "без ключа")
                            .put("models", idsArr)
                            .put("modelDetails", detailsArr)
                            .put("sessionGen", capturedGen)
                            .toString()
                    )
                    return@execute
                }
            }

            val errDetail = extractGeminiErrorMsg(resp.body).ifBlank { resp.error }.ifBlank { "HTTP ${resp.status}" }
            val authFailed = resp.status == 401 || resp.status == 403
            invokeJsCallback(
                callbackName,
                JSONObject()
                    .put("ok", false)
                    .put("fallback", !authFailed)
                    .put("authFailed", authFailed)
                    .put("provider", prov)
                    .put("status", resp.status)
                    .put("ms", ms)
                    .put("via", resp.resolvedVia)
                    .put("error", if (authFailed) "HTTP ${resp.status}: ключ отклонён ($errDetail)" else errDetail)
                    .put("note", if (authFailed) "" else "Показан базовый набор ($errDetail)")
                    .put("fallbackModels", JSONArray(fallbackList))
                    .put("fallbackDetails", fallbackDetails)
                    .put("sessionGen", capturedGen)
                    .toString()
            )
        }
    }

    @JavascriptInterface
    fun testSingleModelProbeAsync(
        providerTag: String,
        endpointUrl: String,
        keyOrToken: String,
        modelId: String,
        thinkingDisabled: Boolean,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).put("error", "Сейф заблокирован").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val prov = AiModelPolicy.resolveProviderFromUrlOrTag(endpointUrl, providerTag)
            val cleanModel = modelId.trim()
            val cleanUrl = endpointUrl.trim().ifBlank { defaultChatEndpointForProvider(prov) }
            val cleanKey = resolveSecretOrPoolProfile(keyOrToken)
            val isLoop = prov == "termux_local" ||
                cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
                cleanUrl.startsWith("https://127.0.0.1", ignoreCase = true)
            val isAnonymousOvh = prov == "ovhcloud" || cleanUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)

            if (cleanModel.isEmpty()) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Выбери модель из списка").toString())
                return@execute
            }
            if (!isLoop && !isAnonymousOvh && cleanKey.isBlank()) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Сначала вставь API ключ").toString())
                return@execute
            }

            val (pricingTier, pricingLabel) = AiModelPolicy.inferModelPricing(prov, cleanModel, null, cleanUrl)
            val tStart = SystemClock.elapsedRealtime()
            val out = if (prov == "google") {
                val res = probeGeminiKey(cleanKey, cleanModel.removePrefix("models/"))
                val ms = SystemClock.elapsedRealtime() - tStart
                val ok = res.optBoolean("ok", false)
                val status = res.optInt("status", 0)
                val (speedTier, speedLabel) = AiModelPolicy.classifyLatencyVerdict(ms, ok, status)
                val reply = if (ok) extractGeminiReplyPreview(res.optString("body", "")) else ""
                JSONObject()
                    .put("ok", ok)
                    .put("status", status)
                    .put("ms", ms)
                    .put("speedTier", speedTier)
                    .put("speedLabel", speedLabel)
                    .put("pricingTier", pricingTier)
                    .put("pricingLabel", pricingLabel)
                    .put("via", res.optString("resolvedVia", ""))
                    .put("endpoint", res.optString("endpoint", "google"))
                    .put("provider", prov)
                    .put("model", cleanModel)
                    .put("reply", reply.take(80))
                    .put("error", res.optString("error", ""))
            } else {
                if (cleanUrl.isBlank()) {
                    JSONObject()
                        .put("ok", false)
                        .put("status", 0)
                        .put("ms", 0)
                        .put("speedTier", "error")
                        .put("speedLabel", "❌ Нет Endpoint URL")
                        .put("pricingTier", pricingTier)
                        .put("pricingLabel", pricingLabel)
                        .put("error", "Укажи Endpoint URL")
                } else if (isLoop && !ResilientNetwork.isLoopbackEndpointReachable(cleanUrl, 250)) {
                    val ms = SystemClock.elapsedRealtime() - tStart
                    JSONObject()
                        .put("ok", false)
                        .put("status", 0)
                        .put("ms", ms)
                        .put("speedTier", "net_error")
                        .put("speedLabel", "📡 Сервер 127.0.0.1 выключен")
                        .put("pricingTier", pricingTier)
                        .put("pricingLabel", pricingLabel)
                        .put("via", "loopback_preflight")
                        .put("provider", prov)
                        .put("model", cleanModel)
                        .put("error", "Локальный сервер Termux 127.0.0.1 не отвечает")
                } else {
                    val isZai = prov == "zai"
                    val isNim = prov == "nvidia"
                    val probe = JSONObject()
                        .put("model", cleanModel)
                        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Ответь словом: ОК")))
                        .put("max_tokens", if (isZai && !thinkingDisabled) 2400 else 16)
                        .put("temperature", 0)
                    if (thinkingDisabled) {
                        probe.put("thinking", JSONObject().put("type", "disabled"))
                    }
                    val resp = ResilientNetwork.postOpenAiCompatJson(
                        endpointUrl = cleanUrl,
                        bearerKey = cleanKey,
                        jsonBody = probe.toString(),
                        connectTimeoutMs = if (isLoop) 2_500 else 6_000,
                        readTimeoutMs = if (isLoop || isNim) 10_000 else 16_000,
                        callTimeoutMs = if (isLoop) 11_000 else if (isNim) 11_000 else 17_000,
                        allowLoopback = isLoop,
                        expectedProvider = prov
                    )
                    val ms = SystemClock.elapsedRealtime() - tStart
                    val (speedTier, speedLabel) = AiModelPolicy.classifyLatencyVerdict(ms, resp.ok, resp.status)
                    val reply = if (resp.ok) AiModelPolicy.extractCleanOpenAiContent(resp.body) else ""
                    val err = if (resp.ok) "" else (extractGeminiErrorMsg(resp.body).ifBlank { resp.error }.ifBlank { "HTTP ${resp.status}" })
                    val finalPricingTier = if (resp.status == 402) "paid" else pricingTier
                    val finalPricingLabel = if (resp.status == 402) "💳 Платная модель (HTTP 402)" else pricingLabel
                    JSONObject()
                        .put("ok", resp.ok)
                        .put("status", resp.status)
                        .put("ms", ms)
                        .put("speedTier", speedTier)
                        .put("speedLabel", speedLabel)
                        .put("pricingTier", finalPricingTier)
                        .put("pricingLabel", finalPricingLabel)
                        .put("via", resp.resolvedVia)
                        .put("provider", prov)
                        .put("model", cleanModel)
                        .put("reply", reply.take(80))
                        .put("error", err)
                }
            }

            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            out.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, out.toString())
        }
    }

    @JavascriptInterface
    fun getAiPoolJson(): String {
        if (!requireActiveSession()) return "[]"
        return VaultManager.getAiPoolSanitizedJson()
    }

    @JavascriptInterface
    fun upsertAiPoolProfile(profileJson: String): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val ok = VaultManager.upsertAiPoolProfile(profileJson)
        val arr = runCatching { JSONArray(VaultManager.getAiPoolSanitizedJson()) }.getOrDefault(JSONArray())
        return JSONObject().put("ok", ok).put("pool", arr).toString()
    }

    @JavascriptInterface
    fun deleteAiPoolProfile(profileId: String): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val ok = VaultManager.deleteAiPoolProfile(profileId)
        val arr = runCatching { JSONArray(VaultManager.getAiPoolSanitizedJson()) }.getOrDefault(JSONArray())
        return JSONObject().put("ok", ok).put("pool", arr).toString()
    }

    @JavascriptInterface
    fun callAiPoolProfileAsync(
        profileId: String,
        payloadJson: String,
        deadlineMs: Long,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false).put("status", 0).put("locked", true).put("error", "Сейф заблокирован").toString()
            )
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val resultJson = try {
                val entry = VaultManager.getAiPoolProfileById(profileId)
                if (entry == null) {
                    JSONObject().put("ok", false).put("status", 0).put("error", "Профиль пула не найден")
                } else if (entry.provider == "google") {
                    if (entry.apiKey.isBlank() || entry.modelId.isBlank()) {
                        JSONObject().put("ok", false).put("status", 0).put("error", "У Google-профиля не указан ключ или модель")
                    } else {
                        val startedAt = SystemClock.elapsedRealtime()
                        val res = callGeminiWithFallback(entry.apiKey, entry.modelId.removePrefix("models/"), payloadJson, deadlineMs = deadlineMs)
                        res.put("elapsedMs", SystemClock.elapsedRealtime() - startedAt)
                        res.put("provider", "google")
                        res
                    }
                } else {
                    val isLoop = entry.allowLoopback && entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true)
                    val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(entry.endpointUrl, entry.provider)
                    val maxCap = if (resolvedProv == "nvidia") 8_000L else 65_000L
                    val budget = deadlineMs.coerceIn(4_000L, maxCap).toInt()
                    val startedAt = SystemClock.elapsedRealtime()
                    val resp = ResilientNetwork.postOpenAiCompatJson(
                        endpointUrl = entry.endpointUrl,
                        bearerKey = entry.apiKey,
                        jsonBody = payloadJson,
                        connectTimeoutMs = if (isLoop) 3_000 else minOf(10_000, budget - 500).coerceAtLeast(1_500),
                        readTimeoutMs = budget,
                        callTimeoutMs = budget,
                        allowLoopback = isLoop,
                        expectedProvider = resolvedProv
                    )
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    if (resp.ok) {
                        JSONObject()
                            .put("ok", true)
                            .put("status", resp.status)
                            .put("body", resp.body)
                            .put("provider", entry.provider)
                            .put("endpoint", if (isLoop) "termux-loopback" else "ai-pool-openai")
                            .put("resolvedVia", resp.resolvedVia)
                            .put("elapsedMs", elapsed)
                    } else {
                        val errDetail = extractGeminiErrorMsg(resp.body).ifBlank { resp.error }.ifBlank { "HTTP ${resp.status}" }
                        JSONObject()
                            .put("ok", false)
                            .put("status", resp.status)
                            .put("body", resp.body)
                            .put("provider", entry.provider)
                            .put("endpoint", if (isLoop) "termux-loopback" else "ai-pool-openai")
                            .put("resolvedVia", resp.resolvedVia)
                            .put("error", errDetail)
                            .put("elapsedMs", elapsed)
                    }
                }
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("status", 0).put("error", t.message ?: "Ошибка профиля AI Pool")
            }

            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("status", 0).put("locked", true).toString())
                return@execute
            }
            resultJson.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, resultJson.toString())
        }
    }

    @JavascriptInterface
    fun testAiPoolProfileAsync(profileId: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val out = try {
                val entry = VaultManager.getAiPoolProfileById(profileId)
                if (entry == null) {
                    JSONObject().put("ok", false).put("error", "Профиль не найден")
                } else {
                    probeSinglePoolProfile(entry)
                }
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "Ошибка проверки профиля")
            }
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            out.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, out.toString())
        }
    }

    private fun probeSinglePoolProfile(entry: VaultManager.Companion.AiPoolProfile): JSONObject {
        val tStart = SystemClock.elapsedRealtime()
        val isLoop = entry.allowLoopback && entry.endpointUrl.startsWith("http://127.0.0.1", ignoreCase = true)
        val out = JSONObject()
            .put("id", entry.id)
            .put("label", entry.label)
            .put("provider", entry.provider)
            .put("endpointUrl", entry.endpointUrl)
            .put("model", entry.modelId)
            .put("apiKeyMasked", VaultManager.maskSecret(entry.apiKey))
            .put("hasKey", entry.apiKey.isNotEmpty())
            .put("enabled", entry.enabled)
            .put("allowLoopback", isLoop)

        if (entry.provider == "google") {
            if (entry.apiKey.isBlank()) {
                return out.put("ok", false).put("status", 0).put("error", "Пустой ключ Google")
            }
            val model = entry.modelId.removePrefix("models/").ifBlank { "gemini-3.5-flash-lite" }
            val res = probeGeminiKey(entry.apiKey, model)
            out.put("ok", res.optBoolean("ok", false))
                .put("status", res.optInt("status", 0))
                .put("via", res.optString("resolvedVia", ""))
                .put("ms", SystemClock.elapsedRealtime() - tStart)
                .put("error", res.optString("error", ""))
            return out
        }

        if (entry.endpointUrl.isBlank() || entry.modelId.isBlank()) {
            return out.put("ok", false).put("status", 0).put("error", "Не указан URL или Model ID")
        }
        val isAnonymousOvh = entry.endpointUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
        if (!isLoop && !isAnonymousOvh && entry.apiKey.isBlank()) {
            return out.put("ok", false).put("status", 0).put("error", "Пустой API ключ")
        }

        val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(entry.endpointUrl, entry.provider)
        val isNim = resolvedProv == "nvidia"
        val isZai = resolvedProv == "zai"
        val probe = JSONObject()
            .put("model", entry.modelId)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Ответь словом: ОК")))
            .put("max_tokens", if (isZai && !entry.thinkingDisabled) 2400 else 16)
            .put("temperature", 0)
        if (entry.thinkingDisabled) {
            probe.put("thinking", JSONObject().put("type", "disabled"))
        }
        if (isLoop && !ResilientNetwork.isLoopbackEndpointReachable(entry.endpointUrl, 250)) {
            return out
                .put("ok", false)
                .put("status", 0)
                .put("via", "loopback_preflight")
                .put("ms", SystemClock.elapsedRealtime() - tStart)
                .put("error", "Локальный сервер Termux 127.0.0.1 не отвечает (быстрый preflight)")
        }
        val resp = ResilientNetwork.postOpenAiCompatJson(
            endpointUrl = entry.endpointUrl,
            bearerKey = entry.apiKey,
            jsonBody = probe.toString(),
            connectTimeoutMs = if (isLoop) 2_500 else 6_000,
            readTimeoutMs = if (isLoop || isNim) 8_000 else 14_000,
            callTimeoutMs = if (isLoop) 9_000 else if (isNim) 8_000 else 15_000,
            allowLoopback = isLoop,
            expectedProvider = resolvedProv
        )
        val ms = SystemClock.elapsedRealtime() - tStart
        val err = if (resp.ok) "" else (extractGeminiErrorMsg(resp.body).ifBlank { resp.error }.ifBlank { "HTTP ${resp.status}" })
        return out
            .put("ok", resp.ok)
            .put("status", resp.status)
            .put("via", resp.resolvedVia)
            .put("ms", ms)
            .put("error", err)
    }

    private fun callGeminiWithFallback(
        cleanKey: String,
        cleanModel: String,
        payloadJson: String,
        isDiagnosticProbe: Boolean = false,
        deadlineMs: Long = 38_000L
    ): JSONObject {
        val encodedModel = URLEncoder.encode(cleanModel, "UTF-8").replace("+", "%20")
        val isAqKey = cleanKey.startsWith("AQ.")
        val effectiveBudget = if (isDiagnosticProbe) minOf(deadlineMs, 18_000L) else deadlineMs
        val hardDeadlineElapsed = SystemClock.elapsedRealtime() + effectiveBudget.coerceIn(5_000L, 65_000L)
        val keyDigest = if (isAqKey) sha256Hex(cleanKey) else ""

        val aiStudioUrl = "https://generativelanguage.googleapis.com/v1beta/models/$encodedModel:generateContent"
        val expressV1Url = "https://aiplatform.googleapis.com/v1/publishers/google/models/$encodedModel:generateContent"
        val expressV1BetaUrl = "https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$encodedModel:generateContent"

        val cachedEndpoint = if (isAqKey) aqEndpointCache[keyDigest] else null

        if (isAqKey && cachedEndpoint == "aiplatform-v1") {
            val v1Res = postGeminiJsonWithRetry(expressV1Url, cleanKey, payloadJson, "aiplatform-v1", hardDeadlineElapsed)
            if (v1Res.optBoolean("ok", false)) return v1Res
            if (v1Res.optInt("status", 0) == 404 && hardDeadlineElapsed - SystemClock.elapsedRealtime() > 2_000L) {
                val betaRes = postGeminiJsonWithRetry(expressV1BetaUrl, cleanKey, payloadJson, "aiplatform-v1beta1", hardDeadlineElapsed)
                if (betaRes.optBoolean("ok", false)) {
                    aqEndpointCache[keyDigest] = "aiplatform-v1beta1"
                    return betaRes
                }
                return betaRes
            }
            return v1Res
        }

        if (isAqKey && cachedEndpoint == "aiplatform-v1beta1") {
            val betaRes = postGeminiJsonWithRetry(expressV1BetaUrl, cleanKey, payloadJson, "aiplatform-v1beta1", hardDeadlineElapsed)
            if (betaRes.optBoolean("ok", false)) return betaRes
            if (betaRes.optInt("status", 0) == 404 && hardDeadlineElapsed - SystemClock.elapsedRealtime() > 2_000L) {
                val v1Res = postGeminiJsonWithRetry(expressV1Url, cleanKey, payloadJson, "aiplatform-v1", hardDeadlineElapsed)
                if (v1Res.optBoolean("ok", false)) {
                    aqEndpointCache[keyDigest] = "aiplatform-v1"
                    return v1Res
                }
                return v1Res
            }
            return betaRes
        }

        // AI Studio now issues AQ.* keys as well, and generativelanguage works on both AIza* and AI Studio AQ.*.
        val studioRes = postGeminiJsonWithRetry(aiStudioUrl, cleanKey, payloadJson, "generativelanguage", hardDeadlineElapsed)
        val studioStatus = studioRes.optInt("status", 0)
        if (studioRes.optBoolean("ok", false)) {
            if (isAqKey) aqEndpointCache[keyDigest] = "generativelanguage"
            return studioRes
        }
        // Only try Vertex Express for AQ.* keys when AI Studio explicitly rejected the key/route (401/403/404), NOT on timeouts (0) or 429/5xx.
        if (!isAqKey || studioStatus !in listOf(401, 403, 404) || (hardDeadlineElapsed - SystemClock.elapsedRealtime()) < 2_000L) {
            return studioRes
        }

        // For Vertex Express AQ.* keys, pass x-goog-api-key header instead of query string to avoid URL/log leakage.
        var vertexRes = postGeminiJsonWithRetry(expressV1Url, cleanKey, payloadJson, "aiplatform-v1", hardDeadlineElapsed)
        if (vertexRes.optBoolean("ok", false)) {
            aqEndpointCache[keyDigest] = "aiplatform-v1"
            return vertexRes
        }
        if (vertexRes.optInt("status", 0) == 404 && (hardDeadlineElapsed - SystemClock.elapsedRealtime()) >= 2_000L) {
            val betaRes = postGeminiJsonWithRetry(expressV1BetaUrl, cleanKey, payloadJson, "aiplatform-v1beta1", hardDeadlineElapsed)
            if (betaRes.optBoolean("ok", false)) {
                aqEndpointCache[keyDigest] = "aiplatform-v1beta1"
                return betaRes
            }
            vertexRes = betaRes
        }

        val vertexStatus = vertexRes.optInt("status", 0)
        val studioErr = studioRes.optString("error", "ошибка")
        val vertexErr = vertexRes.optString("error", "ошибка")
        val combinedErr = "AI Studio (generativelanguage, HTTP $studioStatus): $studioErr\nVertex Express (aiplatform, HTTP $vertexStatus): $vertexErr"
        val preferred = if (studioStatus != 0) studioRes else vertexRes
        return JSONObject()
            .put("ok", false)
            .put("status", preferred.optInt("status", 0))
            .put("body", preferred.optString("body", ""))
            .put("endpoint", "generativelanguage + aiplatform")
            .put("resolvedVia", "${studioRes.optString("resolvedVia")} / ${vertexRes.optString("resolvedVia")}")
            .put("error", combinedErr)
    }

    private fun postGeminiJsonWithRetry(
        urlString: String,
        apiKey: String,
        payloadJson: String,
        hostLabel: String,
        hardDeadlineElapsed: Long
    ): JSONObject {
        val rem0 = hardDeadlineElapsed - SystemClock.elapsedRealtime()
        if (rem0 < 1_500L) {
            return JSONObject()
                .put("ok", false)
                .put("status", 0)
                .put("endpoint", hostLabel)
                .put("error", "Превышен общий таймаут запроса")
        }
        var res = postGeminiJson(urlString, apiKey, payloadJson, hostLabel, rem0)
        if (res.optBoolean("ok", false)) return res

        // Zero retries on HTTP 429 (fail fast to cascade next model) and non-503 statuses.
        // Allow at most 1 brief retry on transient HTTP 503 if enough deadline budget remains.
        val status = res.optInt("status", 0)
        val remAfter = hardDeadlineElapsed - SystemClock.elapsedRealtime()
        if (status == 503 && remAfter > 8_000L) {
            try {
                Thread.sleep(450L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return res
            }
            val remRetry = hardDeadlineElapsed - SystemClock.elapsedRealtime()
            if (remRetry >= 2_500L) {
                res = postGeminiJson(urlString, apiKey, payloadJson, hostLabel, remRetry)
            }
        }
        return res
    }

    private fun postGeminiJson(
        urlString: String,
        apiKey: String,
        payloadJson: String,
        hostLabel: String,
        remainingMs: Long
    ): JSONObject {
        val callTimeout = remainingMs.coerceIn(2_000L, 60_000L).toInt()
        val connectTimeout = minOf(10_000, callTimeout - 500).coerceAtLeast(1_500)
        val readTimeout = minOf(28_000, callTimeout).coerceAtLeast(2_000)

        val headers = mapOf("x-goog-api-key" to apiKey)
        val resp = ResilientNetwork.postJson(
            urlString = urlString,
            jsonBody = payloadJson,
            headers = headers,
            connectTimeoutMs = connectTimeout,
            readTimeoutMs = readTimeout,
            callTimeoutMs = callTimeout,
            expectedProvider = "google"
        )
        return if (resp.ok) {
            JSONObject()
                .put("ok", true)
                .put("status", resp.status)
                .put("body", resp.body)
                .put("endpoint", hostLabel)
                .put("resolvedVia", resp.resolvedVia)
        } else {
            val errMsg = extractGeminiErrorMsg(resp.body).ifBlank { resp.error }
            Log.w("NetSyncClient", "Failed on $hostLabel status=${resp.status} via=${resp.resolvedVia}: ${errMsg.take(500)}")
            JSONObject()
                .put("ok", false)
                .put("status", resp.status)
                .put("body", resp.body)
                .put("endpoint", hostLabel)
                .put("resolvedVia", resp.resolvedVia)
                .put("error", errMsg.ifBlank { "HTTP ${resp.status} ($hostLabel)" })
        }
    }

    private fun buildProbePayload(modelId: String, includeThinking: Boolean = true): String {
        val genCfg = JSONObject()
            .put("temperature", 0)
            .put("maxOutputTokens", 256)
        if (includeThinking) {
            val lower = modelId.lowercase()
            when {
                lower.contains("gemini-3") || lower.contains("gemini-4") ||
                    lower.contains("hydrogen") || lower.contains("helium") ||
                    lower.contains("carbon") || lower.contains("argon") -> {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingLevel", "MEDIUM"))
                }
                lower.contains("gemini-2.5-pro") -> {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 2048))
                }
                lower.contains("gemini-2.5") -> {
                    genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 2048))
                }
            }
        }
        val part = JSONObject().put("text", "Ответь словом: ОК")
        val content = JSONObject().put("role", "user").put("parts", JSONArray().put(part))
        return JSONObject()
            .put("contents", JSONArray().put(content))
            .put("generationConfig", genCfg)
            .toString()
    }

    private fun probeGeminiKeyWithLiteFallback(apiKey: String): JSONObject {
        val primary = "gemini-3.5-flash-lite"
        val res = probeGeminiKey(apiKey, primary)
        res.put("model", primary)
        if (res.optBoolean("ok", false)) return res
        val st = res.optInt("status", 0)
        if (st == 429 || st == 503) {
            val secondary = "gemini-3.1-flash-lite-preview"
            val res2 = probeGeminiKey(apiKey, secondary)
            res2.put("model", secondary)
            if (res2.optBoolean("ok", false)) return res2
        }
        return res
    }

    private fun probeGeminiKey(apiKey: String, modelId: String): JSONObject {
        var res = callGeminiWithFallback(
            cleanKey = apiKey,
            cleanModel = modelId,
            payloadJson = buildProbePayload(modelId, includeThinking = true),
            isDiagnosticProbe = true,
            deadlineMs = 15_000L
        )
        if (!res.optBoolean("ok", false) && res.optInt("status", 0) == 400) {
            res = callGeminiWithFallback(
                cleanKey = apiKey,
                cleanModel = modelId,
                payloadJson = buildProbePayload(modelId, includeThinking = false),
                isDiagnosticProbe = true,
                deadlineMs = 15_000L
            )
        }
        return res
    }

    private fun probeCustomOpenAiReserve(
        roleLabel: String,
        endpointUrl: String,
        apiKey: String,
        modelId: String
    ): JSONObject {
        val cleanUrl = endpointUrl.trim()
        val cleanModel = modelId.trim()
        val isLoop = cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true) ||
            cleanUrl.startsWith("https://127.0.0.1", ignoreCase = true)
        val isAnonymousOvh = cleanUrl.contains("kepler.ai.cloud.ovh.net", ignoreCase = true)
        if (cleanUrl.isEmpty() || cleanModel.isEmpty() || (!isLoop && !isAnonymousOvh && apiKey.isEmpty())) {
            return JSONObject().put("configured", false)
        }
        val tStart = SystemClock.elapsedRealtime()
        val out = JSONObject()
            .put("configured", true)
            .put("label", roleLabel)
            .put("url", cleanUrl)
            .put("endpointUrl", cleanUrl)
            .put("model", cleanModel)
            .put("keyTag", if (apiKey.isNotEmpty()) VaultManager.maskSecret(apiKey) else if (isLoop) "127.0.0.1" else "без ключа")
        val secErr = ResilientNetwork.checkCustomAiEndpoint(cleanUrl, allowLoopback = isLoop)
        if (secErr != null) {
            return out.put("ok", false).put("status", 0).put("ms", 0).put("error", secErr)
        }
        val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(cleanUrl)
        val isZai = resolvedProv == "zai"
        val isNim = resolvedProv == "nvidia"
        val probe = JSONObject()
            .put("model", cleanModel)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Ответь словом: ОК")))
            .put("max_tokens", if (isZai) 2400 else 16)
            .put("temperature", 0)
        if (isLoop && !ResilientNetwork.isLoopbackEndpointReachable(cleanUrl, 250)) {
            return out
                .put("ok", false)
                .put("status", 0)
                .put("via", "loopback_preflight")
                .put("ms", SystemClock.elapsedRealtime() - tStart)
                .put("error", "Локальный сервер Termux 127.0.0.1 не отвечает (быстрый preflight)")
        }
        val resp = ResilientNetwork.postOpenAiCompatJson(
            endpointUrl = cleanUrl,
            bearerKey = apiKey,
            jsonBody = probe.toString(),
            connectTimeoutMs = if (isLoop) 2_500 else 6_000,
            readTimeoutMs = if (isNim) 8_000 else 10_000,
            callTimeoutMs = if (isNim) 8_000 else 11_000,
            allowLoopback = isLoop,
            expectedProvider = resolvedProv
        )
        val ms = SystemClock.elapsedRealtime() - tStart
        val err = if (resp.ok) {
            ""
        } else {
            val baseErr = extractGeminiErrorMsg(resp.body).ifBlank { resp.error }.ifBlank { "HTTP ${resp.status}" }
            if (resp.status == 400 || resp.status == 404) "$baseErr [$cleanUrl | $cleanModel]" else baseErr
        }
        return out
            .put("ok", resp.ok)
            .put("status", resp.status)
            .put("via", resp.resolvedVia)
            .put("ms", ms)
            .put("error", err)
    }

    @JavascriptInterface
    fun runGlobalNetworkDiagnosticsAsync(
        trainerKey: String,
        visionKey: String,
        trainerModelId: String,
        visionModelId: String,
        callbackName: String
    ) {
        val cfg = CoachScheduler.loadConfig(context)
        runGlobalNetworkDiagnosticsWithCustomAsync(
            trainerKey = trainerKey,
            visionKey = visionKey,
            trainerModelId = trainerModelId,
            visionModelId = visionModelId,
            trainerCustomUrl = cfg.trainerCustomUrl,
            trainerCustomModel = cfg.trainerCustomModel,
            visionCustomUrl = "",
            visionCustomModel = "",
            callbackName = callbackName
        )
    }

    @JavascriptInterface
    fun runGlobalNetworkDiagnosticsWithCustomAsync(
        trainerKey: String,
        visionKey: String,
        trainerModelId: String,
        visionModelId: String,
        trainerCustomUrl: String,
        trainerCustomModel: String,
        visionCustomUrl: String,
        visionCustomModel: String,
        callbackName: String
    ) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).put("error", "Сейф заблокирован").toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val out = JSONObject()
            try {
                ResilientNetwork.clearDnsCache()

                // 1. Device Network / VPN / Private DNS state
                out.put("network", ResilientNetwork.inspectDeviceNetworkState(context))

                // 2. Fresh System DNS vs DoH resolution probes (Dec 2026 provider coverage)
                val hosts = listOf(
                    "generativelanguage.googleapis.com",
                    "aiplatform.googleapis.com",
                    "integrate.api.nvidia.com",
                    "api.cloudflare.com",
                    "api.z.ai",
                    "openrouter.ai",
                    "api.groq.com",
                    "api.mistral.ai",
                    "models.github.ai",
                    "router.requesty.ai",
                    "api.cohere.ai",
                    "siren.pp.ua",
                    "api.open-meteo.com",
                    "air-quality-api.open-meteo.com",
                    "services.swpc.noaa.gov"
                )
                val dnsArray = JSONArray()
                for (h in hosts) {
                    dnsArray.put(ResilientNetwork.probeHostResolution(h))
                }
                out.put("dns", dnsArray)

                // 3. Background services HTTP checks
                val services = JSONObject()
                val sirenResp = ResilientNetwork.get("https://siren.pp.ua/api/v3/alerts", connectTimeoutMs = 8_000, readTimeoutMs = 10_000)
                services.put(
                    "siren",
                    JSONObject()
                        .put("ok", sirenResp.ok && AirAlertHelper.isValidSirenAlertsPayload(sirenResp.body))
                        .put("status", sirenResp.status)
                        .put("via", sirenResp.resolvedVia)
                        .put("ms", sirenResp.elapsedMs)
                        .put("error", sirenResp.error)
                )

                val weatherResp = ResilientNetwork.get(
                    "https://api.open-meteo.com/v1/forecast?latitude=51.5190&longitude=31.3195&current=temperature_2m,pressure_msl,wind_speed_10m,uv_index",
                    connectTimeoutMs = 8_000,
                    readTimeoutMs = 10_000
                )
                services.put(
                    "weather",
                    JSONObject()
                        .put("ok", weatherResp.ok && weatherResp.body.contains("current"))
                        .put("status", weatherResp.status)
                        .put("via", weatherResp.resolvedVia)
                        .put("ms", weatherResp.elapsedMs)
                        .put("error", weatherResp.error)
                )
                services.put("noaa", SpaceWeatherHelper.probeNoaaDiagnostic())
                out.put("services", services)

                // 4. Live Gemini Key probes (lightweight Flash Lite model avoids burning primary 20/day free quota)
                val cleanTrainerModel = trainerModelId.trim().ifEmpty { "gemini-3.5-flash-lite" }.removePrefix("models/")
                val cleanVisionModel = visionModelId.trim().ifEmpty { cleanTrainerModel }.removePrefix("models/")
                val cleanTrainer = trainerKey.trim().let {
                    if (it == "__NATIVE_TRAINER__" || it.isEmpty()) VaultManager.getNativeSecret("trainerKey") else it
                }
                val cleanVision = visionKey.trim().let {
                    if (it == "__NATIVE_VISION__" || it.isEmpty()) VaultManager.getNativeSecret("visionKey") else it
                }

                if (cleanTrainer.isNotEmpty()) {
                    val tStart = SystemClock.elapsedRealtime()
                    val tRes = probeGeminiKeyWithLiteFallback(cleanTrainer)
                    tRes.put("configured", true)
                    tRes.put("selectedModel", cleanTrainerModel)
                    tRes.put("keyTag", keyPrefixTag(cleanTrainer))
                    tRes.put("ms", SystemClock.elapsedRealtime() - tStart)
                    tRes.remove("body")
                    out.put("trainerKeyTest", tRes)
                } else {
                    out.put("trainerKeyTest", JSONObject().put("configured", false))
                }

                if (cleanVision.isNotEmpty() && cleanVision != cleanTrainer) {
                    val vStart = SystemClock.elapsedRealtime()
                    val vRes = probeGeminiKeyWithLiteFallback(cleanVision)
                    vRes.put("configured", true)
                    vRes.put("selectedModel", cleanVisionModel)
                    vRes.put("keyTag", keyPrefixTag(cleanVision))
                    vRes.put("ms", SystemClock.elapsedRealtime() - vStart)
                    vRes.remove("body")
                    out.put("visionKeyTest", vRes)
                } else {
                    out.put("visionKeyTest", JSONObject().put("sameAsTrainer", true))
                }

                val cleanTrainerBackup = VaultManager.getNativeSecret("trainerBackupKey")
                if (cleanTrainerBackup.isNotEmpty() && cleanTrainerBackup != cleanTrainer) {
                    val tbStart = SystemClock.elapsedRealtime()
                    val tbRes = probeGeminiKeyWithLiteFallback(cleanTrainerBackup)
                    tbRes.put("configured", true)
                    tbRes.put("keyTag", keyPrefixTag(cleanTrainerBackup))
                    tbRes.put("ms", SystemClock.elapsedRealtime() - tbStart)
                    tbRes.remove("body")
                    out.put("trainerBackupKeyTest", tbRes)
                } else {
                    out.put("trainerBackupKeyTest", JSONObject().put("configured", false))
                }

                val cleanVisionBackup = VaultManager.getNativeSecret("visionBackupKey")
                if (cleanVisionBackup.isNotEmpty() && cleanVisionBackup != cleanVision) {
                    val vbStart = SystemClock.elapsedRealtime()
                    val vbRes = probeGeminiKeyWithLiteFallback(cleanVisionBackup)
                    vbRes.put("configured", true)
                    vbRes.put("keyTag", keyPrefixTag(cleanVisionBackup))
                    vbRes.put("ms", SystemClock.elapsedRealtime() - vbStart)
                    vbRes.remove("body")
                    out.put("visionBackupKeyTest", vbRes)
                } else {
                    out.put("visionBackupKeyTest", JSONObject().put("configured", false))
                }

                // 4b. OpenAI-Compatible Custom Reserves (Trainer & Vision)
                val cleanTrainerCustomKey = VaultManager.getNativeSecret("trainerCustomKey")
                val cleanVisionCustomKey = VaultManager.getNativeSecret("visionCustomKey")
                out.put(
                    "trainerCustomTest",
                    probeCustomOpenAiReserve("OpenAI Резерв Тренера", trainerCustomUrl, cleanTrainerCustomKey, trainerCustomModel)
                )
                out.put(
                    "visionCustomTest",
                    probeCustomOpenAiReserve("OpenAI Резерв Vision", visionCustomUrl, cleanVisionCustomKey, visionCustomModel)
                )

                // 5. Dynamic AI Pool profiles (Groq, OpenRouter, Z.AI, Termux 127.0.0.1, extra Google keys)
                val poolTests = JSONArray()
                VaultManager.getRawAiPoolList().take(12).forEach { entry ->
                    if (entry.enabled) {
                        poolTests.put(probeSinglePoolProfile(entry))
                    } else {
                        poolTests.put(
                            JSONObject()
                                .put("id", entry.id)
                                .put("label", entry.label)
                                .put("provider", entry.provider)
                                .put("endpointUrl", entry.endpointUrl)
                                .put("model", entry.modelId)
                                .put("apiKeyMasked", VaultManager.maskSecret(entry.apiKey))
                                .put("hasKey", entry.apiKey.isNotEmpty())
                                .put("enabled", false)
                                .put("ok", false)
                                .put("status", 0)
                                .put("error", "Профиль отключён")
                        )
                    }
                }
                out.put("aiPoolTests", poolTests)

                out.put("ok", true)
            } catch (t: Throwable) {
                out.put("ok", false).put("error", "${t.javaClass.simpleName}: ${t.message ?: "Diagnostic error"}")
            }
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            out.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, out.toString())
        }
    }

    // --- Air Raid Alerts & Weather ---
    @JavascriptInterface
    fun fetchAirAlertsAsync(alertsInUaToken: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        val resolvedToken = alertsInUaToken.trim().let {
            if (it == "__NATIVE_ALERTS_TOKEN__" || it.isEmpty()) VaultManager.getNativeSecret("alertsInUaToken") else it
        }
        networkExecutor.execute {
            val resultStr = AirAlertHelper.fetchAlertsWithFallback(resolvedToken, context)
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            val stamped = try {
                JSONObject(resultStr).put("sessionGen", capturedGen).toString()
            } catch (_: Exception) {
                resultStr
            }
            invokeJsCallback(callbackName, stamped)
        }
    }

    @JavascriptInterface
    fun exportEncryptedGalleryBackupAsync(password: String, galleryMetaJson: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanPass = password.trim()
        if (cleanPass.length < 4) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Пароль .tankgal минимум 4 символа").toString())
            return
        }
        activity.launchTankgalExportPicker(cleanPass, galleryMetaJson, callbackName)
    }

    @JavascriptInterface
    fun importEncryptedGalleryBackupAsync(password: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanPass = password.trim()
        if (cleanPass.length < 4) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Введи пароль .tankgal (мин. 4 символа)").toString())
            return
        }
        activity.launchTankgalImportPicker(cleanPass, callbackName)
    }

    @JavascriptInterface
    fun exportMonolithBackupAsync(password: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanPass = password.trim()
        if (cleanPass.length < MonolithBackupManager.MIN_PASSPHRASE_LENGTH) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false)
                    .put("error", "Пароль .tankmon минимум ${MonolithBackupManager.MIN_PASSPHRASE_LENGTH} символов (внутри все API-ключи!)")
                    .toString()
            )
            return
        }
        activity.launchMonolithExportPicker(cleanPass, callbackName)
    }

    @JavascriptInterface
    fun importMonolithBackupAsync(password: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanPass = password.trim()
        if (cleanPass.length < MonolithBackupManager.MIN_PASSPHRASE_LENGTH) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false)
                    .put("error", "Введи пароль .tankmon (мин. ${MonolithBackupManager.MIN_PASSPHRASE_LENGTH} символов)")
                    .toString()
            )
            return
        }
        activity.launchMonolithImportPicker(cleanPass, callbackName, "saf")
    }

    @JavascriptInterface
    fun importMonolithBackupFromAppAsync(password: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanPass = password.trim()
        if (cleanPass.length < MonolithBackupManager.MIN_PASSPHRASE_LENGTH) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false)
                    .put("error", "Введи пароль .tankmon (мин. ${MonolithBackupManager.MIN_PASSPHRASE_LENGTH} символов)")
                    .toString()
            )
            return
        }
        activity.launchMonolithImportPicker(cleanPass, callbackName, "content")
    }

    @JavascriptInterface
    fun shareMonolithBackupAsync(password: String, preferProton: Boolean, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanPass = password.trim()
        if (cleanPass.length < MonolithBackupManager.MIN_PASSPHRASE_LENGTH) {
            invokeJsCallback(
                callbackName,
                JSONObject().put("ok", false)
                    .put("error", "Пароль бэкапа минимум ${MonolithBackupManager.MIN_PASSPHRASE_LENGTH} символов (внутри все API-ключи!)")
                    .toString()
            )
            return
        }
        activity.launchMonolithShareFlow(cleanPass, preferProton, callbackName)
    }

    @JavascriptInterface
    fun searchGlobalCitiesAsync(query: String, lang: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val q = query.trim().take(80)
        if (q.length < 2) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("error", "Минимум 2 символа").toString())
            return
        }
        val cleanLang = lang.trim().substringBefore('-').ifBlank { "en" }.take(6)
        val encQ = URLEncoder.encode(q, "UTF-8")
        val encL = URLEncoder.encode(cleanLang, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encQ&count=12&language=$encL&format=json"
        fetchHttpGetAsync(url, null, callbackName)
    }

    @JavascriptInterface
    fun fetchWeatherAsync(lat: Double, lon: Double, callbackName: String) {
        fetchWeatherAsyncWithTz(lat, lon, "Europe/Kyiv", callbackName)
    }

    @JavascriptInterface
    fun fetchWeatherAsyncWithTz(lat: Double, lon: Double, timezone: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanTz = timezone.trim().take(64).ifBlank { "auto" }
        val encTz = URLEncoder.encode(cleanTz, "UTF-8")
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,dew_point_2m,relative_humidity_2m,pressure_msl,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m,weather_code,cloud_cover,uv_index,is_day" +
            "&hourly=pressure_msl,uv_index,shortwave_radiation,direct_radiation,cloud_cover" +
            "&daily=uv_index_max,shortwave_radiation_sum" +
            "&forecast_days=1&wind_speed_unit=ms&timezone=$encTz"
        fetchHttpGetAsync(url, null, callbackName)
    }

    @JavascriptInterface
    fun fetchAirQualityAsyncWithTz(lat: Double, lon: Double, timezone: String, callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val cleanTz = timezone.trim().take(64).ifBlank { "auto" }
        val encTz = URLEncoder.encode(cleanTz, "UTF-8")
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
            "&current=european_aqi,pm2_5,pm10,carbon_monoxide,nitrogen_dioxide,ozone,dust,ammonia" +
            "&timezone=$encTz"
        fetchHttpGetAsync(url, null, callbackName)
    }

    @JavascriptInterface
    fun fetchGeomagneticAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val resultObj = SpaceWeatherHelper.fetchKpForecastWithFallback()
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            resultObj.put("sessionGen", capturedGen)
            invokeJsCallback(callbackName, resultObj.toString())
        }
    }

    private fun fetchHttpGetAsync(urlString: String, bearerToken: String?, callbackName: String) {
        val capturedGen = VaultManager.getSessionGeneration()
        networkExecutor.execute {
            val headers = if (!bearerToken.isNullOrBlank()) {
                mapOf("Authorization" to "Bearer $bearerToken")
            } else {
                emptyMap()
            }
            val resp = ResilientNetwork.get(
                urlString = urlString,
                headers = headers,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 12_000
            )
            if (!isSameSession(capturedGen)) {
                invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
                return@execute
            }
            val result = if (resp.ok) {
                JSONObject().put("ok", true).put("body", resp.body).put("resolvedVia", resp.resolvedVia).put("sessionGen", capturedGen).toString()
            } else {
                JSONObject().put("ok", false).put("status", resp.status).put("error", resp.error).put("sessionGen", capturedGen).toString()
            }
            invokeJsCallback(callbackName, result)
        }
    }

    // --- Blackout Schedule & Local Automation Bridge (Shizuku / Termux / MacroDroid) ---
    @JavascriptInterface
    fun getBlackoutStateJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return BlackoutManager.getStatusJson(context).toString()
    }

    @JavascriptInterface
    fun ingestBlackoutText(rawText: String, source: String): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return BlackoutManager.ingestRawText(context, rawText, source.ifBlank { "manual" }).toString()
    }

    @JavascriptInterface
    fun clearBlackoutSchedule(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        BlackoutManager.clearSchedule(context)
        return BlackoutManager.getStatusJson(context).toString()
    }

    @JavascriptInterface
    fun markBlackoutRestoredEarly(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return BlackoutManager.markPowerRestoredEarly(context).toString()
    }

    @JavascriptInterface
    fun getDeviceBatteryJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val bat = CoachScheduler.readDeviceBattery(context)
        val bo = BlackoutManager.getStatusJson(context)
        val boStatus = bo.optString("status", "")
        val economy = CoachScheduler.isBlackoutEconomyMode(boStatus, bat.levelPct, bat.isCharging)
        return JSONObject()
            .put("ok", true)
            .put("levelPct", bat.levelPct)
            .put("isCharging", bat.isCharging)
            .put("blackoutStatus", boStatus)
            .put("blackoutEconomy", economy)
            .toString()
    }

    @JavascriptInterface
    fun markBlackoutAiWindowSynced(): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        BlackoutManager.markAiWindowSynced(context)
        return true
    }

    @JavascriptInterface
    fun getAutomationStatusJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val caps = BlackoutManager.inspectAutomationCapabilities(context)
        if (VaultManager.getActiveSlot() != 0) {
            caps.put("automationToken", "")
        }
        caps.put("ok", true)
        caps.put("autoNotifCatchEnabled", BlackoutManager.isAutoNotifCatchEnabled(context))
        return caps.toString()
    }

    @JavascriptInterface
    fun rotateAutomationToken(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val fresh = BlackoutManager.rotateAutomationToken(context)
        return JSONObject().put("ok", true).put("automationToken", fresh).toString()
    }

    @JavascriptInterface
    fun setAutoBlackoutNotifCatch(enabled: Boolean): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        BlackoutManager.setAutoNotifCatchEnabled(context, enabled)
        return enabled
    }

    @JavascriptInterface
    fun requestAutomationPermissions() {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return
        activity.requestAutomationPermissionsInternal()
    }

    @JavascriptInterface
    fun openNotificationListenerSettings() {
        mainHandler.post {
            try {
                activity.launchExternalSystemFlow {
                    activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    @JavascriptInterface
    fun openAccessibilitySettings() {
        mainHandler.post {
            try {
                activity.launchExternalSystemFlow {
                    TankAccessibilityService.openAccessibilitySettingsWithGuidance(activity)
                }
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    @JavascriptInterface
    fun openRestrictedAppSettings() {
        mainHandler.post {
            try {
                activity.launchExternalSystemFlow {
                    TankAccessibilityService.openRestrictedSettingsAppInfoWithGuidance(activity)
                }
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    @JavascriptInterface
    fun openFullScreenIntentSettings() {
        mainHandler.post {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    activity.launchExternalSystemFlow {
                        activity.startActivity(intent)
                    }
                    return@post
                } catch (_: Throwable) {
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    activity.launchExternalSystemFlow {
                        activity.startActivity(intent)
                    }
                    return@post
                } catch (_: Throwable) {
                }
            }
            openAppDetailsSettings()
        }
    }

    @JavascriptInterface
    fun getApkIntegrityReportJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return ApkIntegrityGuard.getIntegrityReportJson(context).toString()
    }

    @JavascriptInterface
    fun pinApkSignatureBaseline(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return ApkIntegrityGuard.pinCurrentSignatureBaseline(context).toString()
    }

    @JavascriptInterface
    fun getCrashLogReportJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return TankCrashLogger.getReportJson(context).toString()
    }

    @JavascriptInterface
    fun clearCrashLogs(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return TankCrashLogger.clear(context).toString()
    }

    // --- Offline Vika Call, Local .ogg Clips & Device TTS ---
    @JavascriptInterface
    fun getVikaCallConfigJson(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return VikaCallManager.getConfigWithStatusJson(context).put("ok", true).toString()
    }

    @JavascriptInterface
    fun saveVikaCallConfig(configJson: String): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return try {
            val obj = JSONObject(configJson)
            val cfg = VikaCallManager.CallConfig.fromJson(obj)
            VikaCallManager.saveConfig(context, cfg)
            val exactOk = if (cfg.enabled) {
                VikaCallManager.scheduleAutoCallSlots(context)
            } else {
                VikaCallManager.cancelAutoCallSlots(context)
                false
            }
            VikaCallManager.getConfigWithStatusJson(context)
                .put("ok", true)
                .put("exact", exactOk)
                .toString()
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "Ошибка сохранения настроек звонка").toString()
        }
    }

    @JavascriptInterface
    fun shiftVikaWorkoutCyclePlusOne(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        VikaCallManager.shiftWorkoutCyclePlusOne(context)
        return VikaCallManager.getConfigWithStatusJson(context).put("ok", true).toString()
    }

    private fun resolveExMediaFile(exId: String): File? {
        val safeId = exId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(48)
        if (safeId.isBlank()) return null
        val dir = File(context.noBackupFilesDir, "ex_media")
        if (!dir.exists()) return null
        return dir.listFiles()?.firstOrNull {
            it.isFile && it.name.startsWith("$safeId.") && !it.name.endsWith(".tmp")
        }
    }

    @JavascriptInterface
    fun hasExerciseMedia(exId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        return resolveExMediaFile(exId) != null
    }

    @JavascriptInterface
    fun getExerciseMediaUrl(exId: String): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return ""
        val f = resolveExMediaFile(exId) ?: return ""
        return "https://appassets.androidplatform.net/exmedia/${f.name}?v=${f.lastModified()}"
    }

    @JavascriptInterface
    fun pickExerciseMedia(exId: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return
        val safeId = exId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(48)
        if (safeId.isBlank()) return
        activity.launchExerciseMediaPicker(safeId)
    }

    @JavascriptInterface
    fun clearExerciseMedia(exId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        val safeId = exId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(48)
        if (safeId.isBlank()) return false
        val dir = File(context.noBackupFilesDir, "ex_media")
        if (!dir.exists()) return false
        val matches = dir.listFiles()?.filter { it.isFile && it.name.startsWith("$safeId.") } ?: return false
        if (matches.isEmpty()) return false
        var deletedAny = false
        matches.forEach { if (it.delete()) deletedAny = true }
        return deletedAny
    }

    @JavascriptInterface
    fun listVikaVoiceClipsJson(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return "[]"
        return VikaCallManager.listClipsJson(context).toString()
    }

    @JavascriptInterface
    fun importVikaVoiceClipsAsync(category: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchVikaAudioImportPicker(category, callbackName)
    }

    @JavascriptInterface
    fun importVikaFolderClipsAsync(category: String, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchVikaFolderImportPicker(category, callbackName)
    }

    @JavascriptInterface
    fun importVikaVideoLoopAsync(callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchVikaVideoLoopPicker(callbackName)
    }

    @JavascriptInterface
    fun clearVikaVideoLoop(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        VikaCallManager.clearVideoLoop(context)
        return JSONObject()
            .put("ok", true)
            .put("videoLoop", VikaCallManager.getVideoLoopStatusJson(context))
            .toString()
    }

    @JavascriptInterface
    fun getVikaVideoLoopStatusJson(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return VikaCallManager.getVideoLoopStatusJson(context).put("ok", true).toString()
    }

    @JavascriptInterface
    fun importVikaGreetingVideoAsync(callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchVikaGreetingVideoPicker(callbackName)
    }

    @JavascriptInterface
    fun clearVikaGreetingVideo(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        VikaCallManager.clearVideoGreeting(context)
        return JSONObject()
            .put("ok", true)
            .put("videoGreeting", VikaCallManager.getVideoGreetingStatusJson(context))
            .toString()
    }

    @JavascriptInterface
    fun getVikaGreetingVideoStatusJson(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return VikaCallManager.getVideoGreetingStatusJson(context).put("ok", true).toString()
    }

    @JavascriptInterface
    fun deleteVikaVoiceClip(clipId: String): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        val ok = VikaCallManager.deleteClip(context, clipId)
        return JSONObject()
            .put("ok", ok)
            .put("clips", VikaCallManager.listClipsJson(context))
            .toString()
    }

    @JavascriptInterface
    fun previewVikaVoiceClip(clipId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        val file = VikaCallManager.resolveClipFile(context, clipId) ?: return false
        val myGen = previewPlayerGen.incrementAndGet()
        var createdPlayer: android.media.MediaPlayer? = null
        return try {
            runCatching { previewPlayer?.stop() }
            runCatching { previewPlayer?.release() }
            previewPlayer = null
            val mp = android.media.MediaPlayer()
            createdPlayer = mp
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { player ->
                if (previewPlayerGen.get() == myGen && previewPlayer === player) {
                    runCatching { player.start() }.onFailure {
                        runCatching { player.release() }
                        if (previewPlayer === player) previewPlayer = null
                    }
                } else {
                    runCatching { player.release() }
                    if (previewPlayer === player) previewPlayer = null
                }
            }
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
                if (previewPlayer === player) previewPlayer = null
            }
            mp.setOnErrorListener { player, _, _ ->
                runCatching { player.release() }
                if (previewPlayer === player) previewPlayer = null
                true
            }
            previewPlayer = mp
            mp.prepareAsync()
            true
        } catch (_: Throwable) {
            runCatching { createdPlayer?.release() }
            if (previewPlayer === createdPlayer) previewPlayer = null
            false
        }
    }

    @JavascriptInterface
    fun testVikaTtsNow(phrase: String, scenario: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        val cfg = VikaCallManager.loadConfig(context)
        val rawText = phrase.trim().ifBlank { VikaCallManager.buildOfflinePhrase(context, scenario, forceNext = true) }
        val text = VikaCallManager.cleanSpeechTextForVoice(rawText).ifBlank { rawText }
        mainHandler.post {
            val existing = previewTts
            if (existing != null && previewTtsReady) {
                existing.setSpeechRate(cfg.ttsRate)
                existing.setPitch(cfg.ttsPitch)
                existing.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "vt_tts_preview")
                return@post
            }
            previewTtsReady = false
            runCatching { previewTts?.shutdown() }
            var engine: android.speech.tts.TextToSpeech? = null
            engine = android.speech.tts.TextToSpeech(context) { status ->
                val e = engine ?: return@TextToSpeech
                if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                    previewTtsReady = true
                    runCatching { e.language = java.util.Locale.forLanguageTag("ru-RU") }
                    e.setSpeechRate(cfg.ttsRate)
                    e.setPitch(cfg.ttsPitch)
                    e.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "vt_tts_preview")
                }
            }
            previewTts = engine
        }
        return true
    }

    @JavascriptInterface
    fun triggerVikaCallNow(scenario: String, phrase: String, clipId: String): Boolean {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) return false
        mainHandler.post {
            VikaCallManager.triggerIncomingCall(
                ctx = context,
                scenario = scenario.ifBlank { "tease" },
                explicitPhrase = phrase,
                explicitClipId = clipId,
                isRedial = false
            )
        }
        return true
    }

    @JavascriptInterface
    fun resetVikaGeminiTtsCooldown(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        VikaCallManager.resetGeminiTtsCooldown(context)
        return VikaCallManager.getConfigWithStatusJson(context).put("ok", true).toString()
    }

    @JavascriptInterface
    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    @JavascriptInterface
    fun requestMicPermissionAsync(callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchMicPermissionRequest(callbackName)
    }

    @JavascriptInterface
    fun cancelVikaRedial(): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        VikaCallManager.cancelRedial(context)
        return VikaCallManager.getConfigWithStatusJson(context).put("ok", true).toString()
    }

    @JavascriptInterface
    fun openExternalApp(packageName: String): Boolean {
        if (!requireActiveSession()) return false
        val allowed = setOf(
            BlackoutManager.PKG_SHIZUKU,
            BlackoutManager.PKG_TERMUX,
            BlackoutManager.PKG_MACRODROID
        )
        val cleanPkg = packageName.trim()
        if (cleanPkg !in allowed) return false
        val launchIntent = context.packageManager.getLaunchIntentForPackage(cleanPkg) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            activity.launchExternalSystemFlow {
                activity.startActivity(launchIntent)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun runTermuxScript(scriptPath: String, argsText: String, background: Boolean): String {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            return JSONObject().put("ok", false).put("error", "Доступно только в основном контуре").toString()
        }
        if (!BlackoutManager.isPackageInstalled(context, BlackoutManager.PKG_TERMUX)) {
            return JSONObject().put("ok", false).put("error", "Termux не установлен").toString()
        }
        if (ContextCompat.checkSelfPermission(context, BlackoutManager.PERM_TERMUX_RUN) != PackageManager.PERMISSION_GRANTED) {
            return JSONObject().put("ok", false).put("error", "Нет разрешения Termux RUN_COMMAND").toString()
        }
        val cleanPath = scriptPath.trim()
        val allowedPrefix = "/data/data/com.termux/files/"
        if (!cleanPath.startsWith(allowedPrefix) ||
            cleanPath.contains("..") ||
            Regex("""[;&|`$\r\n]""").containsMatchIn(cleanPath)
        ) {
            return JSONObject().put("ok", false).put("error", "Путь должен быть внутри $allowedPrefix без спецсимволов").toString()
        }
        val cleanArgs = argsText.trim()
        val argList = if (cleanArgs.isNotEmpty()) {
            cleanArgs.split(Regex("""\s+""")).filter { it.isNotEmpty() }.toTypedArray()
        } else {
            emptyArray()
        }

        return try {
            val cmdIntent = Intent("com.termux.RUN_COMMAND").apply {
                component = ComponentName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", cleanPath)
                if (argList.isNotEmpty()) {
                    putExtra("com.termux.RUN_COMMAND_ARGUMENTS", argList)
                }
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", background)
                putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            }
            try {
                context.startService(cmdIntent)
            } catch (_: IllegalStateException) {
                ContextCompat.startForegroundService(context, cmdIntent)
            }
            BlackoutManager.recordMacroTrigger(context, "▶ Termux: ${cleanPath.substringAfterLast('/')}")
            JSONObject().put("ok", true).put("path", cleanPath).toString()
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "Ошибка запуска Termux").toString()
        }
    }

    @JavascriptInterface
    fun getRamAuditJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        VaultProcessBridge.ensureBoundAsync(context)
        return RamAuditManager.collectAuditJson(context, VaultProcessBridge.lastVaultTelemetry).toString()
    }

    @JavascriptInterface
    fun runRamCleanupNow(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        if (VaultProcessBridge.isBound()) {
            runCatching {
                cryptoExecutor.execute { VaultProcessBridge.trimVaultProcess(context, unbindAfter = false) }
            }
        }
        return RamAuditManager.runCleanupNowJson(context, VaultProcessBridge.lastVaultTelemetry) {
            mainHandler.post {
                webView.clearCache(false)
            }
        }.toString()
    }

    @JavascriptInterface
    fun launchNativePvtAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        activity.launchNativePvtScreen(callbackName)
    }

    @JavascriptInterface
    fun getVaultProcessStatusAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        cryptoExecutor.execute {
            val res = try {
                val tel = VaultProcessBridge.pingTelemetryBlocking(context, 1200L)
                RamAuditManager.collectAuditJson(context, tel).toString()
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "Ошибка IPC :vault").toString()
            }
            invokeJsCallback(callbackName, res)
        }
    }

    @JavascriptInterface
    fun run4GbStressTestAsync(callbackName: String) {
        if (!requireActiveSession()) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        cryptoExecutor.execute {
            val res = try {
                val stress = VaultProcessBridge.run4GbStressTestBlocking(context, 2500L)
                val audit = RamAuditManager.collectAuditJson(context, stress)
                stress
                    .put("mainPssMb", audit.optInt("totalPssMb", 0))
                    .put("vaultPssMb", audit.optInt("vaultPssMb", 0))
                    .put("combinedPssMb", audit.optInt("combinedPssMb", 0))
                    .put("availMemMb", audit.optLong("availMemMb", 0L))
                    .put("pressure", audit.optString("pressure", "OK"))
                    .toString()
            } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "Ошибка стресс-теста 4 ГБ").toString()
            }
            invokeJsCallback(callbackName, res)
        }
    }

    @JavascriptInterface
    fun speakVikaTextCascadeAsync(text: String, preferLocalOnly: Boolean, callbackName: String) {
        if (!requireActiveSession() || VaultManager.getActiveSlot() != 0) {
            invokeJsCallback(callbackName, JSONObject().put("ok", false).put("locked", true).toString())
            return
        }
        VikaBriefingManager.speakViaCascade(
            ctx = context,
            rawText = text,
            preferLocalOnly = preferLocalOnly,
            onStateChanged = { stateObj ->
                val quoted = JSONObject.quote(stateObj.toString())
                mainHandler.post {
                    webView.evaluateJavascript(
                        "window.onVikaSpeechStateChanged && window.onVikaSpeechStateChanged($quoted);",
                        null
                    )
                }
            },
            onComplete = { doneObj ->
                invokeJsCallback(callbackName, doneObj.toString())
            }
        )
    }

    @JavascriptInterface
    fun stopVikaSpeechNow(): Boolean {
        if (!requireActiveSession()) return false
        return VikaBriefingManager.stopSpeech()
    }

    @JavascriptInterface
    fun getVikaSpeechStateJson(): String {
        if (!requireActiveSession()) {
            return JSONObject().put("ok", false).put("locked", true).toString()
        }
        return VikaBriefingManager.getStateJson().toString()
    }
}
