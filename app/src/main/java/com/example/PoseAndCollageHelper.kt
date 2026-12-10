package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Base64
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Offline pose analyzer (ML Kit Pose Detection, 0 AI tokens) and
 * EXIF-stripped 512px dark side-by-side collage builder for encrypted vault photos.
 */
object PoseAndCollageHelper {

    data class CollagePanelInput(
        val bitmap: Bitmap,
        val dateLabel: String = "",
        val weightKg: Double? = null,
        val kind: String = "",
        val postureScore: Int? = null
    )

    data class PostureMetrics(
        val shoulderTiltDeg: Float,
        val hipTiltDeg: Float,
        val forwardHeadPct: Float,
        val torsoLeanDeg: Float,
        val postureScore: Int,
        val findings: List<String>,
        val summary: String
    )

    fun computePostureMetrics(
        leftShoulder: Pair<Float, Float>?,
        rightShoulder: Pair<Float, Float>?,
        leftHip: Pair<Float, Float>?,
        rightHip: Pair<Float, Float>?,
        leftEar: Pair<Float, Float>?,
        rightEar: Pair<Float, Float>?
    ): PostureMetrics {
        val shoulderTiltDeg = if (leftShoulder != null && rightShoulder != null) {
            horizontalTiltDegrees(leftShoulder, rightShoulder)
        } else 0f

        val hipTiltDeg = if (leftHip != null && rightHip != null) {
            horizontalTiltDegrees(leftHip, rightHip)
        } else 0f

        val shoulderMid = midpoint(leftShoulder, rightShoulder)
        val hipMid = midpoint(leftHip, rightHip)
        val torsoLeanDeg = if (shoulderMid != null && hipMid != null) {
            val dx = abs(shoulderMid.first - hipMid.first)
            val dy = max(1f, abs(hipMid.second - shoulderMid.second))
            ((atan2(dx.toDouble(), dy.toDouble()) * 180.0 / PI).toFloat()).coerceIn(0f, 45f)
        } else 0f

        val earMid = midpoint(leftEar, rightEar)
        val shoulderSpan = if (leftShoulder != null && rightShoulder != null) {
            max(10f, abs(leftShoulder.first - rightShoulder.first))
        } else 0f

        val forwardHeadPct = if (earMid != null && shoulderMid != null && shoulderSpan > 10f) {
            ((abs(earMid.first - shoulderMid.first) / shoulderSpan) * 100f).coerceIn(0f, 100f)
        } else 0f

        var penalty = 0f
        if (shoulderTiltDeg > 2.0f) penalty += (shoulderTiltDeg - 2.0f) * 3.8f
        if (hipTiltDeg > 2.0f) penalty += (hipTiltDeg - 2.0f) * 3.8f
        if (torsoLeanDeg > 2.5f) penalty += (torsoLeanDeg - 2.5f) * 3.2f
        if (forwardHeadPct > 15.0f) penalty += (forwardHeadPct - 15.0f) * 0.55f

        val postureScore = (100f - penalty).roundToInt().coerceIn(10, 100)

        val findings = mutableListOf<String>()
        if (leftShoulder != null && rightShoulder != null) {
            when {
                shoulderTiltDeg >= 4.0f -> findings += String.format(
                    Locale.US,
                    "Перекос линии плеч ~%.1f° (обрати внимание при разминке от сколиоза)",
                    shoulderTiltDeg
                )
                shoulderTiltDeg >= 2.2f -> findings += String.format(
                    Locale.US,
                    "Небольшая асимметрия плеч ~%.1f°",
                    shoulderTiltDeg
                )
            }
        }
        if (leftHip != null && rightHip != null && hipTiltDeg >= 2.5f) {
            findings += String.format(Locale.US, "Перекос таза ~%.1f°", hipTiltDeg)
        }
        if (torsoLeanDeg >= 3.5f) {
            findings += String.format(Locale.US, "Отклонение оси корпуса ~%.1f°", torsoLeanDeg)
        }
        if (forwardHeadPct >= 18.0f) {
            findings += String.format(Locale.US, "Смещение головы от оси плеч ~%.0f%%", forwardHeadPct)
        }
        if (findings.isEmpty()) {
            findings += "Ось плеч и таза ровная, выраженных перекосов не видно"
        }

        val verdict = when {
            postureScore >= 88 -> "отличная осанка"
            postureScore >= 72 -> "рабочая норма"
            postureScore >= 55 -> "есть асимметрия"
            else -> "заметный перекос — акцент на ЛФК"
        }
        val summary = "Осанка: $postureScore/100 ($verdict). " + findings.joinToString("; ")

        return PostureMetrics(
            shoulderTiltDeg = round1(shoulderTiltDeg),
            hipTiltDeg = round1(hipTiltDeg),
            forwardHeadPct = round1(forwardHeadPct),
            torsoLeanDeg = round1(torsoLeanDeg),
            postureScore = postureScore,
            findings = findings,
            summary = summary
        )
    }

    private fun horizontalTiltDegrees(a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = max(1f, abs(a.first - b.first))
        val dy = abs(a.second - b.second)
        return ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()).coerceIn(0f, 45f)
    }

    private fun midpoint(
        a: Pair<Float, Float>?,
        b: Pair<Float, Float>?
    ): Pair<Float, Float>? {
        return when {
            a != null && b != null -> ((a.first + b.first) * 0.5f) to ((a.second + b.second) * 0.5f)
            a != null -> a
            b != null -> b
            else -> null
        }
    }

    private fun round1(v: Float): Float = (v * 10f).roundToInt() / 10f

    private fun kindLabelRu(kind: String): String = when (kind.lowercase(Locale.ROOT)) {
        "physique" -> "Физика"
        "personal" -> "Личное"
        "meal" -> "Еда"
        else -> "Фото"
    }

    fun createCollageBitmap(
        panels: List<CollagePanelInput>,
        panelMaxSidePx: Int = 512
    ): Bitmap? {
        val selected = panels.take(3)
        if (selected.size < 2) return null

        val targetHeight = panelMaxSidePx.coerceIn(256, 768)
        val outerPad = 8
        val gap = 6
        val headerBarH = 26
        val footerBarH = 44
        val imageH = (targetHeight - outerPad * 2 - headerBarH - footerBarH).coerceAtLeast(160)

        val maxSinglePanelWidth = when (selected.size) {
            2 -> (targetHeight * 0.86f).roundToInt()
            else -> (targetHeight * 0.68f).roundToInt()
        }.coerceIn(180, targetHeight)

        val slotWidths = selected.map { p ->
            val srcW = max(1, p.bitmap.width)
            val srcH = max(1, p.bitmap.height)
            val scaledW = ((srcW.toFloat() / srcH.toFloat()) * imageH).roundToInt()
            scaledW.coerceIn(180, maxSinglePanelWidth)
        }

        val totalWidth = outerPad * 2 + slotWidths.sum() + gap * (selected.size - 1)
        val out = Bitmap.createBitmap(totalWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.parseColor("#0D1117"))

        val panelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#253042")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#162235")
            style = Paint.Style.FILL
        }
        val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val mainCaptionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subCaptionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 14f
        }
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        var xCursor = outerPad
        selected.forEachIndexed { idx, panel ->
            val slotW = slotWidths[idx]
            val slotTop = outerPad
            val slotBottom = targetHeight - outerPad
            val slotRect = RectF(xCursor.toFloat(), slotTop.toFloat(), (xCursor + slotW).toFloat(), slotBottom.toFloat())
            canvas.drawRoundRect(slotRect, 10f, 10f, panelBgPaint)

            // Header bar with sequence tag
            val headerRect = RectF(
                xCursor.toFloat(),
                slotTop.toFloat(),
                (xCursor + slotW).toFloat(),
                (slotTop + headerBarH).toFloat()
            )
            canvas.drawRoundRect(headerRect, 8f, 8f, badgePaint)
            val stageTag = when {
                idx == 0 -> "#1 ДО"
                idx == selected.lastIndex -> "#${idx + 1} СЕЙЧАС"
                else -> "#${idx + 1} СРЕЗ"
            }
            val tagX = xCursor + 10f
            val tagY = slotTop + headerBarH - 7f
            canvas.drawText(stageTag, tagX, tagY, tagTextPaint)

            // Image fit inside (xCursor, slotTop + headerBarH, slotW, imageH)
            val imgTop = slotTop + headerBarH
            val srcW = max(1, panel.bitmap.width)
            val srcH = max(1, panel.bitmap.height)
            val scale = min(slotW.toFloat() / srcW.toFloat(), imageH.toFloat() / srcH.toFloat())
            val drawW = srcW * scale
            val drawH = srcH * scale
            val drawLeft = xCursor + (slotW - drawW) * 0.5f
            val drawTop = imgTop + (imageH - drawH) * 0.5f
            val dstRect = RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH)
            val srcRect = Rect(0, 0, srcW, srcH)
            canvas.drawBitmap(panel.bitmap, srcRect, dstRect, imgPaint)

            // Footer metadata
            val dateText = panel.dateLabel.trim().ifBlank { "Фото ${idx + 1}" }
            val metaParts = mutableListOf<String>()
            metaParts += kindLabelRu(panel.kind)
            panel.weightKg?.takeIf { it > 0.0 }?.let {
                metaParts += String.format(Locale.US, "%.1f кг", it)
            }
            panel.postureScore?.let {
                metaParts += "Осанка $it"
            }
            val line1 = ellipsizeText(dateText, mainCaptionPaint, slotW - 16f)
            val line2 = ellipsizeText(metaParts.joinToString(" · "), subCaptionPaint, slotW - 16f)

            val footerTop = imgTop + imageH
            canvas.drawText(line1, xCursor + 8f, footerTop + 17f, mainCaptionPaint)
            canvas.drawText(line2, xCursor + 8f, footerTop + 36f, subCaptionPaint)

            canvas.drawRoundRect(slotRect, 10f, 10f, borderPaint)
            xCursor += slotW + gap
        }

        return out
    }

    private fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var trimmed = text
        while (trimmed.length > 2 && paint.measureText("$trimmed…") > maxWidth) {
            trimmed = trimmed.dropLast(1)
        }
        return "$trimmed…"
    }

    fun buildCollageBase64FromGalleryIds(
        ctx: Context,
        itemsJson: String,
        panelMaxSidePx: Int = 512
    ): JSONObject {
        val loadedBitmaps = mutableListOf<Bitmap>()
        var collage: Bitmap? = null
        return try {
            val arr = runCatching { JSONArray(itemsJson) }.getOrNull()
                ?: return JSONObject().put("ok", false).put("error", "Некорректный список фото")

            val panels = mutableListOf<CollagePanelInput>()
            for (i in 0 until arr.length()) {
                if (panels.size >= 3) break
                val entry = arr.opt(i)
                val photoId: String
                val dateLabel: String
                val weightKg: Double?
                val kind: String
                val postureScore: Int?
                if (entry is JSONObject) {
                    photoId = entry.optString("id", "").trim()
                    dateLabel = entry.optString("dateLabel", "").trim()
                    weightKg = if (entry.has("weightKg") && !entry.isNull("weightKg")) {
                        entry.optDouble("weightKg", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                    } else null
                    kind = entry.optString("kind", "").trim()
                    postureScore = if (entry.has("postureScore") && !entry.isNull("postureScore")) {
                        entry.optInt("postureScore", -1).takeIf { it in 1..100 }
                    } else null
                } else {
                    photoId = entry?.toString()?.trim().orEmpty()
                    dateLabel = ""
                    weightKg = null
                    kind = ""
                    postureScore = null
                }
                if (photoId.isBlank()) continue
                val bmp = VaultGalleryManager.loadDecryptedPhotoBitmap(ctx, photoId, thumbOnly = false)
                    ?: continue
                loadedBitmaps += bmp
                panels += CollagePanelInput(
                    bitmap = bmp,
                    dateLabel = dateLabel,
                    weightKg = weightKg,
                    kind = kind,
                    postureScore = postureScore
                )
            }

            if (panels.size < 2) {
                return JSONObject()
                    .put("ok", false)
                    .put("error", "Выбери хотя бы 2 расшифрованных фото для склейки")
            }

            collage = createCollageBitmap(panels, panelMaxSidePx)
                ?: return JSONObject().put("ok", false).put("error", "Не удалось собрать склейку")

            val baos = ByteArrayOutputStream()
            // Fresh canvas draw + compress strips any original EXIF metadata automatically
            val compressed = collage.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            if (!compressed) {
                return JSONObject().put("ok", false).put("error", "Ошибка сжатия склейки JPEG")
            }
            val jpegBytes = baos.toByteArray()
            val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)

            JSONObject()
                .put("ok", true)
                .put("base64", b64)
                .put("mimeType", "image/jpeg")
                .put("width", collage.width)
                .put("height", collage.height)
                .put("bytes", jpegBytes.size)
                .put("count", panels.size)
        } catch (t: Throwable) {
            JSONObject()
                .put("ok", false)
                .put("error", t.message ?: "Ошибка генерации склейки")
        } finally {
            runCatching { collage?.recycle() }
            loadedBitmaps.forEach { bmp -> runCatching { bmp.recycle() } }
        }
    }

    fun analyzeGalleryPoseOffline(ctx: Context, photoId: String): JSONObject {
        val safeId = photoId.trim()
        if (safeId.isBlank()) {
            return JSONObject().put("ok", false).put("error", "Пустой ID фото")
        }
        val bmp = VaultGalleryManager.loadDecryptedPhotoBitmap(ctx, safeId, thumbOnly = false)
            ?: return JSONObject().put("ok", false).put("error", "Фото не найдено или сейф заблокирован")

        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
            .build()
        val detector = PoseDetection.getClient(options)

        return try {
            val image = InputImage.fromBitmap(bmp, 0)
            val pose = Tasks.await(detector.process(image), 12, TimeUnit.SECONDS)

            fun pointOf(type: Int): Pair<Float, Float>? {
                val lm = pose.getPoseLandmark(type) ?: return null
                if (lm.inFrameLikelihood < 0.45f) return null
                return lm.position.x to lm.position.y
            }

            val ls = pointOf(PoseLandmark.LEFT_SHOULDER)
            val rs = pointOf(PoseLandmark.RIGHT_SHOULDER)
            val lh = pointOf(PoseLandmark.LEFT_HIP)
            val rh = pointOf(PoseLandmark.RIGHT_HIP)
            val le = pointOf(PoseLandmark.LEFT_EAR)
            val re = pointOf(PoseLandmark.RIGHT_EAR)

            val visibleCoreCount = listOf(ls, rs, lh, rh).count { it != null }
            if (visibleCoreCount < 2 || (ls == null && rs == null)) {
                return JSONObject()
                    .put("ok", true)
                    .put("poseDetected", false)
                    .put("photoId", safeId)
                    .put(
                        "summary",
                        "Силуэт не распознан чётко — встань целиком (плечи + таз) при ровном свете."
                    )
                    .put("findings", JSONArray().put("Недостаточно ключевых точек (нужны плечи и таз)"))
            }

            val metrics = computePostureMetrics(ls, rs, lh, rh, le, re)
            val findingsArr = JSONArray().apply { metrics.findings.forEach { put(it) } }
            JSONObject()
                .put("ok", true)
                .put("poseDetected", true)
                .put("photoId", safeId)
                .put("postureScore", metrics.postureScore)
                .put("shoulderTiltDeg", metrics.shoulderTiltDeg.toDouble())
                .put("hipTiltDeg", metrics.hipTiltDeg.toDouble())
                .put("torsoLeanDeg", metrics.torsoLeanDeg.toDouble())
                .put("forwardHeadPct", metrics.forwardHeadPct.toDouble())
                .put("findings", findingsArr)
                .put("summary", metrics.summary)
        } catch (t: Throwable) {
            JSONObject()
                .put("ok", false)
                .put("photoId", safeId)
                .put("error", t.message ?: "Ошибка ML Kit Pose Detection")
        } finally {
            runCatching { detector.close() }
            runCatching { bmp.recycle() }
        }
    }
}
