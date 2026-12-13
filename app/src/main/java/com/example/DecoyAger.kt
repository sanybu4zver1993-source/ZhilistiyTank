package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Generates plausible lived-in Slot 1 (Decoy) data and updates skipped days
 * whenever Decoy is opened directly or seamlessly via Panic code.
 */
object DecoyAger {

    private fun dayFormat(): SimpleDateFormat =
        SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun seedInitialDecoyState(ctx: Context): String {
        val nowMs = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val fmt = dayFormat()

        val galleryIds = mutableListOf<String>()
        val galleryMeta = JSONArray()
        val themes = listOf(
            Triple("Утренний свет в комнате", Color.rgb(34, 48, 72), Color.rgb(92, 130, 170)),
            Triple("Прогулка по парку", Color.rgb(28, 66, 52), Color.rgb(84, 148, 118)),
            Triple("Рабочий стол и вода", Color.rgb(44, 42, 68), Color.rgb(112, 98, 152)),
            Triple("Вечерний перекус", Color.rgb(66, 46, 36), Color.rgb(156, 108, 76)),
            Triple("Разминка дома", Color.rgb(30, 56, 70), Color.rgb(74, 136, 162))
        )

        themes.forEachIndexed { idx, (note, c1, c2) ->
            val photoId = "gd_note_${idx + 1}"
            val bmp = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint().apply {
                shader = LinearGradient(0f, 0f, 320f, 240f, c1, c2, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, 320f, 240f, paint)
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            bmp.recycle()
            val jpgBytes = baos.toByteArray()
            val res = VaultGalleryManager.saveEncryptedPhotoFromRawBytes(ctx, photoId, jpgBytes, 480)
            jpgBytes.fill(0)
            if (res.optBoolean("ok", false)) {
                galleryIds.add(photoId)
                val ts = nowMs - ((themes.size - idx).toLong() * 86_400_000L * 2L)
                galleryMeta.put(
                    JSONObject()
                        .put("id", photoId)
                        .put("kind", if (idx == 3) "meal" else "physique")
                        .put("note", note)
                        .put("sha256", res.optString("sha256", ""))
                        .put("ts", ts)
                )
            }
        }

        val dailyHist = JSONObject()
        val histCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, -7)
        }
        for (i in 0 until 7) {
            val dKey = fmt.format(histCal.time)
            val seed = abs(dKey.hashCode())
            dailyHist.put(
                dKey,
                JSONObject()
                    .put("bb", 78 + (seed % 11))
                    .put("water", 1850 + ((seed / 7) % 6) * 100)
                    .put("kcal", 1980 + ((seed / 13) % 7) * 55)
                    .put("b", 122 + (seed % 20))
                    .put("f", 64 + (seed % 14))
                    .put("u", 210 + (seed % 35))
                    .put("suppsCount", 2 + (seed % 3))
                    .put("workout", i % 2 == 0)
            )
            histCal.add(Calendar.DAY_OF_YEAR, 1)
        }

        val todayKey = fmt.format(cal.time)
        val root = JSONObject()
            .put("onboardingDone", true)
            .put("lastResetDate", todayKey)
            .put(
                "dossier",
                JSONObject()
                    .put("goal", "maintenance")
                    .put("height", "178")
                    .put("weight", "75.4")
                    .put("waterNorm", 2500)
            )
            .put("dailyHistory", dailyHist)
            .put("dossierGallery", galleryMeta)
            .put("privacy", JSONObject().put("flagSecureEnabled", true).put("stealthFacadeEnabled", true))

        return ageDecoySlotJson(root.toString(), nowMs)
    }

    fun ageDecoySlotJson(rawJson: String, nowMs: Long = System.currentTimeMillis()): String {
        return try {
            val root = JSONObject(rawJson.ifBlank { "{}" })
            val fmt = dayFormat()
            val todayCal = Calendar.getInstance().apply { timeInMillis = nowMs }
            val todayKey = fmt.format(todayCal.time)
            val hour = todayCal.get(Calendar.HOUR_OF_DAY)

            val hist = root.optJSONObject("dailyHistory") ?: JSONObject().also { root.put("dailyHistory", it) }
            val prevReset = root.optString("lastResetDate", "").trim()
            val earliestCal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, -14)
            }
            val startCal = Calendar.getInstance().apply {
                val parsed = runCatching { if (prevReset.isNotEmpty()) fmt.parse(prevReset) else null }.getOrNull()
                if (parsed != null && parsed.time > earliestCal.timeInMillis) {
                    time = parsed
                } else if (parsed != null) {
                    timeInMillis = earliestCal.timeInMillis
                } else {
                    timeInMillis = nowMs
                    add(Calendar.DAY_OF_YEAR, -5)
                }
            }

            var filledDays = 0
            while (filledDays < 15) {
                val k = fmt.format(startCal.time)
                if (k >= todayKey) break
                if (!hist.has(k)) {
                    val seed = abs(k.hashCode())
                    hist.put(
                        k,
                        JSONObject()
                            .put("bb", 77 + (seed % 12))
                            .put("water", 1800 + ((seed / 5) % 7) * 100)
                            .put("kcal", 1920 + ((seed / 11) % 8) * 50)
                            .put("b", 118 + (seed % 24))
                            .put("f", 62 + (seed % 15))
                            .put("u", 205 + (seed % 40))
                            .put("suppsCount", 2 + (seed % 2))
                            .put("workout", (seed % 3) != 0)
                    )
                }
                startCal.add(Calendar.DAY_OF_YEAR, 1)
                filledDays++
            }

            if (prevReset != todayKey) {
                val waterNow = when {
                    hour < 10 -> 350
                    hour < 14 -> 900
                    hour < 18 -> 1450
                    else -> 1950
                }
                val kcalNow = when {
                    hour < 10 -> 420
                    hour < 14 -> 1080
                    hour < 19 -> 1650
                    else -> 2080
                }
                root.put("lastResetDate", todayKey)
                root.put("water", waterNow)
                root.put("bodyBattery", 81 + (abs(todayKey.hashCode()) % 9))
                root.put(
                    "food",
                    JSONObject()
                        .put("totalB", (kcalNow * 0.25 / 4).toInt())
                        .put("totalF", (kcalNow * 0.28 / 9).toInt())
                        .put("totalU", (kcalNow * 0.47 / 4).toInt())
                        .put("totalKcal", kcalNow)
                )
            }
            root.put("onboardingDone", true)
            root.toString()
        } catch (_: Exception) {
            rawJson
        }
    }

    fun extractPhotoIdsFromDecoyJson(rawJson: String): Set<String> {
        val ids = LinkedHashSet<String>()
        runCatching {
            val root = JSONObject(rawJson)
            listOf("dossierGallery", "coachRewardGallery").forEach { key ->
                val arr = root.optJSONArray(key) ?: return@forEach
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id", "")?.trim().orEmpty()
                    if (id.isNotEmpty()) ids.add(id)
                }
            }
        }
        return ids
    }
}
