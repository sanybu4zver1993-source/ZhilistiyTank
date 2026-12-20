package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object VaultGalleryManager {
    private const val DIR_NAME = "vault_gallery"
    private const val STAGING_DIR_NAME = "vault_gallery_staging"
    private const val KEYSTORE_ALIAS = "veiny_tank_gallery_aes_v1"
    private const val COACH_AVATAR_ID = "__coach_avatar__"
    private const val COACH_AVATAR_FILE = "coach_avatar.enc"
    private const val TEST_PREFS = "TankGalleryTestKeyPrefs"
    private const val TEST_KEY_PREF = "robolectric_aes_key"
    private val TANKGAL_MAGIC_V1 = "VTGAL1".toByteArray(Charsets.US_ASCII)
    private val TANKGAL_MAGIC_V2 = "VTGAL2".toByteArray(Charsets.US_ASCII)
    private const val TANKGAL_KDF_ITER_V1 = 150_000
    private const val TANKGAL_KDF_ITER_V2 = 600_000
    private const val TANKGAL_CHUNK_BYTES = 65_536
    const val MAX_REWARD_VIDEO_BYTES = 64L * 1024L * 1024L
    private const val PLAY_CACHE_DIR_NAME = "reward_play"

    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{3,64}$")

    private fun isRobolectricRuntime(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private fun galleryDir(ctx: Context): File {
        val dir = File(ctx.noBackupFilesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
        return dir
    }

    private fun createStagingDir(ctx: Context): File {
        val root = File(ctx.noBackupFilesDir, STAGING_DIR_NAME)
        if (!root.exists()) root.mkdirs()
        val sub = File(root, UUID.randomUUID().toString())
        sub.mkdirs()
        return sub
    }

    private fun hasEnoughFreeSpace(ctx: Context, requiredBytes: Long): Boolean {
        if (requiredBytes <= 0L) return true
        return runCatching {
            val stat = StatFs(ctx.noBackupFilesDir.absolutePath)
            val avail = stat.availableBytes
            if (avail <= 0L && isRobolectricRuntime()) true else avail >= requiredBytes
        }.getOrDefault(true)
    }

    private fun validateId(photoId: String): String {
        val clean = photoId.trim()
        require(SAFE_ID_REGEX.matches(clean)) { "Invalid gallery photo id" }
        return clean
    }

    private fun getOrCreateKey(ctx: Context): SecretKey {
        if (!isRobolectricRuntime()) {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            kg.init(spec)
            return kg.generateKey()
        }

        // Robolectric JVM fallback: random 256-bit AES key persisted in app-private prefs for unit test execution
        val sp = ctx.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE)
        val existingB64 = sp.getString(TEST_KEY_PREF, null)
        val keyBytes = if (!existingB64.isNullOrBlank()) {
            Base64.decode(existingB64, Base64.NO_WRAP)
        } else {
            ByteArray(32).also { SecureRandom().nextBytes(it) }.also {
                sp.edit().putString(TEST_KEY_PREF, Base64.encodeToString(it, Base64.NO_WRAP)).commit()
            }
        }
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun sha256Raw(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    /**
     * Re-encodes image through Bitmap to completely strip EXIF, GPS, camera model and timestamps,
     * applying orientation and scaling to [maxSide]. Returns Pair(cleanJpegBytes, sha256Raw).
     */
    fun stripExifAndEncodeJpeg(rawImageBytes: ByteArray, maxSide: Int, quality: Int = 82): Pair<ByteArray, ByteArray>? {
        if (rawImageBytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= maxSide ||
            bounds.outHeight / (sampleSize * 2) >= maxSide
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val subsampled = BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size, decodeOpts)
            ?: return null

        val rotation = runCatching {
            val exif = ExifInterface(ByteArrayInputStream(rawImageBytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        val maxDim = maxOf(subsampled.width, subsampled.height).coerceAtLeast(1).toFloat()
        val scale = if (maxDim > maxSide) maxSide / maxDim else 1f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            if (rotation != 0f) postRotate(rotation)
        }
        val cleanBmp = Bitmap.createBitmap(subsampled, 0, 0, subsampled.width, subsampled.height, matrix, true)
        if (cleanBmp !== subsampled) subsampled.recycle()

        val baos = ByteArrayOutputStream(maxOf(32768, rawImageBytes.size / 2))
        cleanBmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(55, 95), baos)
        cleanBmp.recycle()

        val cleanBytes = baos.toByteArray()
        return cleanBytes to sha256Raw(cleanBytes)
    }

    private fun writeEncryptedRecord(ctx: Context, target: File, aadId: String, plainJpegBytes: ByteArray): String {
        val digest = sha256Raw(plainJpegBytes)
        val combined = ByteArray(32 + plainJpegBytes.size)
        System.arraycopy(digest, 0, combined, 0, 32)
        System.arraycopy(plainJpegBytes, 0, combined, 32, plainJpegBytes.size)

        val key = getOrCreateKey(ctx)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD("VTGalleryV1|$aadId".toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(combined)
        combined.fill(0)

        val iv = cipher.iv
        val tmp = File(target.parentFile, target.name + ".tmp")
        RandomAccessFile(tmp, "rw").use { raf ->
            raf.setLength(0)
            raf.write(iv)
            raf.write(ciphertext)
            raf.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(iv + ciphertext)
            tmp.delete()
        }
        return toHex(digest)
    }

    private fun readAndVerifyEncryptedRecord(ctx: Context, source: File, aadId: String): Pair<ByteArray, String>? {
        if (!source.exists() || source.length() < 12L + 32L + 16L) return null
        val all = source.readBytes()
        if (all.size < 12 + 32 + 16) return null
        val iv = all.copyOfRange(0, 12)
        val ciphertext = all.copyOfRange(12, all.size)

        val key = getOrCreateKey(ctx)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD("VTGalleryV1|$aadId".toByteArray(Charsets.UTF_8))
        val plain = cipher.doFinal(ciphertext)
        if (plain.size < 32) {
            plain.fill(0)
            return null
        }

        val expectedSha = plain.copyOfRange(0, 32)
        val payload = plain.copyOfRange(32, plain.size)
        plain.fill(0)

        val actualSha = sha256Raw(payload)
        if (!MessageDigest.isEqual(expectedSha, actualSha)) {
            payload.fill(0)
            throw SecurityException("SHA-256 integrity mismatch for $aadId")
        }
        return payload to toHex(actualSha)
    }

    private fun saveEncryptedPhotoFromRawBytesToDir(
        ctx: Context,
        dir: File,
        photoId: String,
        rawImageBytes: ByteArray,
        maxSide: Int = 1024
    ): JSONObject {
        val safeId = validateId(photoId)
        val fullPair = stripExifAndEncodeJpeg(rawImageBytes, maxSide.coerceIn(256, 1280), 82)
            ?: return JSONObject().put("ok", false).put("error", "Не удалось декодировать изображение")
        val thumbPair = stripExifAndEncodeJpeg(fullPair.first, 220, 74)
            ?: (fullPair.first to fullPair.second)

        val fullFile = File(dir, "$safeId.full.enc")
        val thumbFile = File(dir, "$safeId.thumb.enc")

        val fullShaHex = writeEncryptedRecord(ctx, fullFile, "$safeId|full", fullPair.first)
        writeEncryptedRecord(ctx, thumbFile, "$safeId|thumb", thumbPair.first)
        fullPair.first.fill(0)
        thumbPair.first.fill(0)

        return JSONObject()
            .put("ok", true)
            .put("id", safeId)
            .put("sha256", fullShaHex)
            .put("bytes", fullFile.length().toInt())
            .put("thumbBytes", thumbFile.length().toInt())
    }

    @Synchronized
    fun saveEncryptedPhotoFromRawBytes(
        ctx: Context,
        photoId: String,
        rawImageBytes: ByteArray,
        maxSide: Int = 1024
    ): JSONObject {
        return saveEncryptedPhotoFromRawBytesToDir(ctx, galleryDir(ctx), photoId, rawImageBytes, maxSide)
    }

    @Synchronized
    fun saveEncryptedPhotoFromUri(ctx: Context, photoId: String, uri: Uri, maxSide: Int = 1024): JSONObject {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return JSONObject().put("ok", false).put("error", "Не удалось прочитать файл")
        return saveEncryptedPhotoFromRawBytes(ctx, photoId, raw, maxSide)
    }

    @Synchronized
    fun saveEncryptedPhotoFromBase64(ctx: Context, photoId: String, base64Data: String, maxSide: Int = 640): JSONObject {
        val cleanB64 = base64Data.substringAfter(",", base64Data).trim()
        if (cleanB64.isEmpty()) return JSONObject().put("ok", false).put("error", "Пустые данные фото")
        val raw = Base64.decode(cleanB64, Base64.DEFAULT)
        return saveEncryptedPhotoFromRawBytes(ctx, photoId, raw, maxSide)
    }

    @Synchronized
    fun loadDecryptedPhotoBase64(ctx: Context, photoId: String, thumbOnly: Boolean): JSONObject {
        val safeId = validateId(photoId)
        val dir = galleryDir(ctx)
        val file = File(dir, if (thumbOnly) "$safeId.thumb.enc" else "$safeId.full.enc")
        val aad = if (thumbOnly) "$safeId|thumb" else "$safeId|full"
        if (!file.exists()) {
            return JSONObject().put("ok", false).put("id", safeId).put("error", "Файл не найден")
        }
        return try {
            val res = readAndVerifyEncryptedRecord(ctx, file, aad)
                ?: return JSONObject().put("ok", false).put("id", safeId).put("error", "Повреждённый контейнер")
            val b64 = Base64.encodeToString(res.first, Base64.NO_WRAP)
            val byteLen = res.first.size
            res.first.fill(0)
            JSONObject()
                .put("ok", true)
                .put("id", safeId)
                .put("mimeType", "image/jpeg")
                .put("base64", b64)
                .put("sha256", res.second)
                .put("verified", true)
                .put("bytes", byteLen)
        } catch (t: Throwable) {
            JSONObject()
                .put("ok", false)
                .put("id", safeId)
                .put("verified", false)
                .put("error", t.message ?: "Ошибка расшифровки")
        }
    }

    @Synchronized
    fun loadDecryptedPhotoBitmap(ctx: Context, photoId: String, thumbOnly: Boolean = false): Bitmap? {
        val safeId = runCatching { validateId(photoId) }.getOrNull() ?: return null
        val dir = galleryDir(ctx)
        val primary = File(dir, if (thumbOnly) "$safeId.thumb.enc" else "$safeId.full.enc")
        val fallback = File(dir, "$safeId.thumb.enc")
        val (file, aad) = when {
            primary.exists() -> primary to (if (thumbOnly) "$safeId|thumb" else "$safeId|full")
            fallback.exists() -> fallback to "$safeId|thumb"
            else -> return null
        }
        return runCatching {
            val res = readAndVerifyEncryptedRecord(ctx, file, aad) ?: return null
            val bmp = BitmapFactory.decodeByteArray(res.first, 0, res.first.size)
            res.first.fill(0)
            bmp
        }.getOrNull()
    }

    private fun buildFallbackVideoPosterBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(13, 17, 23))
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 244, 114, 182)
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        c.drawCircle(320f, 180f, 52f, ring)
        val tri = Path().apply {
            moveTo(304f, 152f)
            lineTo(350f, 180f)
            lineTo(304f, 208f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 244, 114, 182)
            style = Paint.Style.FILL
        }
        c.drawPath(tri, fill)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun encryptFileStreamGcm(ctx: Context, plainSrc: File, encDst: File, aadId: String) {
        val key = getOrCreateKey(ctx)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD("VTGalleryVidV1|$aadId".toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val tmp = File(encDst.parentFile, encDst.name + ".tmp")
        val buf = ByteArray(TANKGAL_CHUNK_BYTES)
        try {
            FileInputStream(plainSrc).use { fis ->
                FileOutputStream(tmp).use { fos ->
                    fos.write(iv)
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        val out = cipher.update(buf, 0, n)
                        if (out != null && out.isNotEmpty()) fos.write(out)
                    }
                    val fin = cipher.doFinal()
                    if (fin != null && fin.isNotEmpty()) fos.write(fin)
                    fos.fd.sync()
                }
            }
            if (!tmp.renameTo(encDst)) {
                encDst.delete()
                tmp.copyTo(encDst, overwrite = true)
                shredFile(tmp)
            }
        } catch (t: Throwable) {
            if (tmp.exists()) shredFile(tmp)
            throw t
        } finally {
            buf.fill(0)
        }
    }

    private fun decryptFileStreamGcm(ctx: Context, encSrc: File, plainDst: File, aadId: String): Boolean {
        if (!encSrc.isFile || encSrc.length() < 12L + 16L) return false
        val key = getOrCreateKey(ctx)
        val buf = ByteArray(TANKGAL_CHUNK_BYTES)
        try {
            FileInputStream(encSrc).use { fis ->
                val iv = ByteArray(12)
                var ivRead = 0
                while (ivRead < 12) {
                    val r = fis.read(iv, ivRead, 12 - ivRead)
                    if (r <= 0) return false
                    ivRead += r
                }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                cipher.updateAAD("VTGalleryVidV1|$aadId".toByteArray(Charsets.UTF_8))
                FileOutputStream(plainDst).use { fos ->
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        val out = cipher.update(buf, 0, n)
                        if (out != null && out.isNotEmpty()) fos.write(out)
                    }
                    val fin = cipher.doFinal()
                    if (fin != null && fin.isNotEmpty()) fos.write(fin)
                    fos.fd.sync()
                }
            }
            return plainDst.isFile && plainDst.length() > 0L
        } catch (_: Throwable) {
            if (plainDst.exists()) shredFile(plainDst)
            return false
        } finally {
            buf.fill(0)
        }
    }

    @Synchronized
    fun saveEncryptedVideoFromUri(ctx: Context, mediaId: String, uri: Uri): JSONObject {
        val safeId = validateId(mediaId)
        val staging = createStagingDir(ctx)
        val tempVid = File(staging, "src.mp4")
        val buf = ByteArray(TANKGAL_CHUNK_BYTES)
        return try {
            var copied = 0L
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tempVid).use { fos ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        copied += n
                        if (copied > MAX_REWARD_VIDEO_BYTES) {
                            return JSONObject().put("ok", false).put("error", "Видео больше 64 МБ — выбери ролик покороче для 4 ГБ ОЗУ")
                        }
                        fos.write(buf, 0, n)
                    }
                    fos.fd.sync()
                }
            } ?: return JSONObject().put("ok", false).put("error", "Не удалось открыть видео")
            if (copied <= 0L) return JSONObject().put("ok", false).put("error", "Пустой видеофайл")
            if (!hasEnoughFreeSpace(ctx, copied + 4L * 1024L * 1024L)) {
                return JSONObject().put("ok", false).put("error", "Недостаточно памяти для шифрования видео")
            }
            importPlainVideoFile(ctx, safeId, tempVid)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "Ошибка шифрования видео")
        } finally {
            buf.fill(0)
            if (tempVid.exists()) shredFile(tempVid)
            staging.deleteRecursively()
        }
    }

    @Synchronized
    internal fun importPlainVideoFile(ctx: Context, mediaId: String, plainVideoFile: File, generatePosterIfMissing: Boolean = true): JSONObject {
        val safeId = validateId(mediaId)
        if (!plainVideoFile.isFile || plainVideoFile.length() <= 0L) {
            return JSONObject().put("ok", false).put("error", "Пустой видеофайл")
        }
        val dir = galleryDir(ctx)
        var durationMs = 0L
        var posterJpeg: ByteArray? = null
        if (generatePosterIfMissing || !File(dir, "$safeId.full.enc").exists()) {
            runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(plainVideoFile.absolutePath)
                    durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val frame = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) {
                        val baos = ByteArrayOutputStream()
                        frame.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                        frame.recycle()
                        posterJpeg = baos.toByteArray()
                    }
                } finally {
                    runCatching { mmr.release() }
                }
            }
            val rawPoster = posterJpeg ?: buildFallbackVideoPosterBytes()
            saveEncryptedPhotoFromRawBytesToDir(ctx, dir, safeId, rawPoster, maxSide = 1024)
            rawPoster.fill(0)
        }
        val vidEnc = File(dir, "$safeId.vid.enc")
        encryptFileStreamGcm(ctx, plainVideoFile, vidEnc, safeId)
        val thumbB64 = runCatching {
            loadDecryptedPhotoBase64(ctx, safeId, true).optString("base64", "")
        }.getOrDefault("")
        return JSONObject()
            .put("ok", true)
            .put("id", safeId)
            .put("mediaType", "video")
            .put("durationMs", durationMs)
            .put("bytes", vidEnc.length().toLong())
            .put("thumbBase64", thumbB64)
    }

    @Synchronized
    fun hasEncryptedVideo(ctx: Context, mediaId: String): Boolean {
        val safeId = runCatching { validateId(mediaId) }.getOrNull() ?: return false
        return File(galleryDir(ctx), "$safeId.vid.enc").isFile
    }

    @Synchronized
    fun decryptVideoToTempCacheFile(ctx: Context, mediaId: String): File? {
        val safeId = runCatching { validateId(mediaId) }.getOrNull() ?: return null
        val enc = File(galleryDir(ctx), "$safeId.vid.enc")
        if (!enc.isFile) return null
        val cacheDir = File(ctx.cacheDir, PLAY_CACHE_DIR_NAME).apply { if (!exists()) mkdirs() }
        val tmpOut = File(cacheDir, "${UUID.randomUUID()}.mp4")
        return if (decryptFileStreamGcm(ctx, enc, tmpOut, safeId)) tmpOut else null
    }

    @Synchronized
    internal fun listEncryptedVideoIds(ctx: Context): List<String> {
        val dir = galleryDir(ctx)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".vid.enc") }
            ?.mapNotNull { runCatching { validateId(it.name.removeSuffix(".vid.enc")) }.getOrNull() }
            ?.sorted()
            ?: emptyList()
    }

    @Synchronized
    internal fun decryptVideoToTempFileForBackup(ctx: Context, mediaId: String, dstFile: File): Boolean {
        val safeId = runCatching { validateId(mediaId) }.getOrNull() ?: return false
        val enc = File(galleryDir(ctx), "$safeId.vid.enc")
        if (!enc.isFile) return false
        return decryptFileStreamGcm(ctx, enc, dstFile, safeId)
    }

    @Synchronized
    fun wipeRewardPlayCache(ctx: Context) {
        val cacheDir = File(ctx.cacheDir, PLAY_CACHE_DIR_NAME)
        if (cacheDir.exists()) {
            cacheDir.listFiles()?.forEach { shredFile(it) }
            cacheDir.deleteRecursively()
        }
    }

    internal fun shredTempFile(file: File) {
        if (file.exists()) shredFile(file)
    }

    @Synchronized
    fun deletePhoto(ctx: Context, photoId: String): Boolean {
        val safeId = validateId(photoId)
        val dir = galleryDir(ctx)
        val f1 = File(dir, "$safeId.full.enc")
        val f2 = File(dir, "$safeId.thumb.enc")
        val f3 = File(dir, "$safeId.vid.enc")
        var deletedAny = false
        listOf(f1, f2, f3).forEach { f ->
            if (f.exists()) {
                shredFile(f)
                deletedAny = true
            }
        }
        return deletedAny
    }

    @Synchronized
    fun pruneOrphans(ctx: Context, keepIds: Set<String>): Int {
        val dir = galleryDir(ctx)
        val files = dir.listFiles() ?: return 0
        var removed = 0
        for (f in files) {
            if (f.name == ".nomedia" || f.name == COACH_AVATAR_FILE) continue
            val baseId = f.name
                .removeSuffix(".full.enc")
                .removeSuffix(".thumb.enc")
                .removeSuffix(".vid.enc")
            if (baseId !in keepIds) {
                shredFile(f)
                removed++
            }
        }
        return removed
    }

    @Synchronized
    fun verifyAllIntegrity(ctx: Context, ids: List<String>): JSONObject {
        val dir = galleryDir(ctx)
        var verifiedCount = 0
        var corruptCount = 0
        var totalBytes = 0L
        for (rawId in ids) {
            val safeId = runCatching { validateId(rawId) }.getOrNull() ?: continue
            val f = File(dir, "$safeId.full.enc")
            if (!f.exists()) {
                corruptCount++
                continue
            }
            val ok = runCatching {
                val res = readAndVerifyEncryptedRecord(ctx, f, "$safeId|full")
                if (res != null) {
                    totalBytes += res.first.size
                    res.first.fill(0)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (ok) verifiedCount++ else corruptCount++
        }
        return JSONObject()
            .put("ok", corruptCount == 0)
            .put("verifiedCount", verifiedCount)
            .put("corruptCount", corruptCount)
            .put("totalKb", (totalBytes / 1024L).toInt())
    }

    @Synchronized
    fun saveCoachAvatar(ctx: Context, base64OrEmpty: String): Boolean {
        val dir = galleryDir(ctx)
        val target = File(dir, COACH_AVATAR_FILE)
        val clean = base64OrEmpty.substringAfter(",", base64OrEmpty).trim()
        if (clean.isEmpty()) {
            if (target.exists()) shredFile(target)
            return true
        }
        return runCatching {
            val raw = Base64.decode(clean, Base64.DEFAULT)
            val pair = stripExifAndEncodeJpeg(raw, 256, 84) ?: return false
            writeEncryptedRecord(ctx, target, COACH_AVATAR_ID, pair.first)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun loadCoachAvatarBitmap(ctx: Context): Bitmap? {
        val dir = galleryDir(ctx)
        val source = File(dir, COACH_AVATAR_FILE)
        if (!source.exists()) return null
        return runCatching {
            val res = readAndVerifyEncryptedRecord(ctx, source, COACH_AVATAR_ID) ?: return null
            val raw = res.first
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                var sample = 1
                val maxSide = 384
                if (bounds.outWidth > maxSide || bounds.outHeight > maxSide) {
                    var halfW = bounds.outWidth / 2
                    var halfH = bounds.outHeight / 2
                    while ((halfW / sample) >= maxSide && (halfH / sample) >= maxSide) {
                        sample *= 2
                    }
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts)
            } finally {
                raw.fill(0)
            }
        }.getOrNull()
    }

    private fun deriveTankgalKey(password: String, salt: ByteArray, iterations: Int): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val raw = factory.generateSecret(spec).encoded
        spec.clearPassword()
        val key = SecretKeySpec(raw, "AES")
        raw.fill(0)
        return key
    }

    private class ChunkedGcmOutputStream(
        private val sink: OutputStream,
        private val key: SecretKey,
        private val aadPrefix: String
    ) : OutputStream() {
        private val dos = DataOutputStream(sink)
        private val buf = ByteArray(TANKGAL_CHUNK_BYTES)
        private var pos = 0
        private var chunkIdx = 0L
        private var closed = false
        private val sr = SecureRandom()

        override fun write(b: Int) {
            if (closed) throw IOException("Stream closed")
            buf[pos++] = b.toByte()
            if (pos >= buf.size) flushChunk(isFinal = false)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed) throw IOException("Stream closed")
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val space = buf.size - pos
                val take = minOf(space, remaining)
                System.arraycopy(b, offset, buf, pos, take)
                pos += take
                offset += take
                remaining -= take
                if (pos >= buf.size) flushChunk(isFinal = false)
            }
        }

        private fun flushChunk(isFinal: Boolean) {
            val iv = ByteArray(12)
            sr.nextBytes(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val aad = "$aadPrefix|$chunkIdx|${if (isFinal) 1 else 0}".toByteArray(Charsets.US_ASCII)
            cipher.updateAAD(aad)
            val ct = cipher.doFinal(buf, 0, pos)
            dos.write(iv)
            dos.writeByte(if (isFinal) 1 else 0)
            dos.writeInt(ct.size)
            dos.write(ct)
            chunkIdx++
            pos = 0
        }

        override fun flush() {
            dos.flush()
        }

        override fun close() {
            if (closed) return
            closed = true
            try {
                flushChunk(isFinal = true)
                dos.flush()
            } finally {
                buf.fill(0)
            }
        }
    }

    private class ChunkedGcmInputStream(
        source: InputStream,
        private val key: SecretKey,
        private val aadPrefix: String
    ) : InputStream() {
        private val dis = DataInputStream(source)
        private var currentPlain = ByteArray(0)
        private var pos = 0
        private var chunkIdx = 0L
        private var seenFinal = false

        private fun loadNextChunk(): Boolean {
            if (seenFinal) return false
            val iv = ByteArray(12)
            try {
                dis.readFully(iv)
            } catch (eof: EOFException) {
                throw SecurityException("Архив .tankgal обрезан (нет финального блока)")
            }
            val finalByte = dis.readUnsignedByte()
            val isFinal = finalByte == 1
            if (finalByte != 0 && finalByte != 1) {
                throw SecurityException("Некорректный маркер блока .tankgal")
            }
            val ctLen = dis.readInt()
            if (ctLen < 16 || ctLen > TANKGAL_CHUNK_BYTES + 1024) {
                throw SecurityException("Некорректный размер блока .tankgal")
            }
            val ct = ByteArray(ctLen)
            dis.readFully(ct)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val aad = "$aadPrefix|$chunkIdx|${if (isFinal) 1 else 0}".toByteArray(Charsets.US_ASCII)
            cipher.updateAAD(aad)
            val plain = try {
                cipher.doFinal(ct)
            } catch (t: Throwable) {
                throw SecurityException("Неверный пароль или файл .tankgal повреждён", t)
            }
            currentPlain.fill(0)
            currentPlain = plain
            pos = 0
            chunkIdx++
            if (isFinal) seenFinal = true
            return true
        }

        override fun read(): Int {
            while (pos >= currentPlain.size) {
                if (!loadNextChunk()) return -1
            }
            return currentPlain[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= currentPlain.size) {
                if (!loadNextChunk()) return -1
            }
            val avail = currentPlain.size - pos
            val take = minOf(len, avail)
            System.arraycopy(currentPlain, pos, b, off, take)
            pos += take
            return take
        }

        fun verifyRemainingAndFinal() {
            pos = currentPlain.size
            while (!seenFinal) {
                loadNextChunk()
                pos = currentPlain.size
            }
            if (dis.read() != -1) {
                throw SecurityException("Обнаружены лишние данные после финала .tankgal")
            }
        }

        override fun close() {
            currentPlain.fill(0)
            dis.close()
        }
    }

    @Synchronized
    fun exportEncryptedGalleryArchive(
        ctx: Context,
        galleryMetaJson: String,
        password: String,
        outStream: OutputStream
    ): JSONObject {
        val cleanPass = password.trim()
        if (cleanPass.length < 4) {
            return JSONObject().put("ok", false).put("error", "Пароль .tankgal минимум 4 символа")
        }
        val dir = galleryDir(ctx)
        val rawArr = runCatching { JSONArray(galleryMetaJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
        val metaById = LinkedHashMap<String, JSONObject>()
        for (i in 0 until rawArr.length()) {
            val item = rawArr.optJSONObject(i) ?: continue
            val safeId = runCatching { validateId(item.optString("id", "")) }.getOrNull() ?: continue
            metaById[safeId] = item
        }
        // Include any encrypted full photos on disk that may not be listed yet
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".full.enc")) {
                val id = f.name.removeSuffix(".full.enc")
                val safeId = runCatching { validateId(id) }.getOrNull()
                if (safeId != null && !metaById.containsKey(safeId)) {
                    val inferredKind = when {
                        safeId.startsWith("rw_") -> "reward"
                        safeId.startsWith("gu_") -> "personal"
                        safeId.startsWith("gm_") -> "meal"
                        else -> "physique"
                    }
                    val inferredObj = JSONObject()
                        .put("id", safeId)
                        .put("kind", inferredKind)
                    if (safeId.startsWith("rw_")) {
                        inferredObj.put("bucket", "reward")
                    }
                    metaById[safeId] = inferredObj
                }
            }
        }

        // Pass 1: verify integrity & build manifest WITHOUT holding all decrypted bitmaps in RAM
        val manifestItems = JSONArray()
        val readyIds = mutableListOf<String>()
        var skippedCount = 0
        var totalPhotoBytes = 0L

        for ((safeId, itemObj) in metaById) {
            val fullFile = File(dir, "$safeId.full.enc")
            if (!fullFile.exists()) {
                skippedCount++
                continue
            }
            val dec = runCatching { readAndVerifyEncryptedRecord(ctx, fullFile, "$safeId|full") }.getOrNull()
            if (dec == null) {
                skippedCount++
                continue
            }
            val byteLen = dec.first.size
            dec.first.fill(0)
            manifestItems.put(JSONObject(itemObj.toString()).put("id", safeId).put("sha256", dec.second))
            totalPhotoBytes += byteLen
            readyIds.add(safeId)
        }

        val requiredFree = ((totalPhotoBytes + 65_536L) * 13L) / 10L
        if (!hasEnoughFreeSpace(ctx, requiredFree)) {
            return JSONObject().put("ok", false).put("error", "Недостаточно памяти для безопасного экспорта .tankgal")
        }

        val sr = SecureRandom()
        val salt = ByteArray(16).also { sr.nextBytes(it) }
        val archiveId = ByteArray(16).also { sr.nextBytes(it) }
        val exportKey = deriveTankgalKey(cleanPass, salt, TANKGAL_KDF_ITER_V2)

        val headerBaos = ByteArrayOutputStream(42)
        DataOutputStream(headerBaos).use { hdos ->
            hdos.write(TANKGAL_MAGIC_V2)
            hdos.write(salt)
            hdos.writeInt(TANKGAL_KDF_ITER_V2)
            hdos.write(archiveId)
        }
        val headerBytes = headerBaos.toByteArray()
        val headerHashHex = toHex(sha256Raw(headerBytes))

        val dos = DataOutputStream(outStream)
        dos.write(headerBytes)
        dos.flush()

        val manifestBytes = JSONObject()
            .put("format", "vtgal-2")
            .put("archiveId", toHex(archiveId))
            .put("createdAt", System.currentTimeMillis())
            .put("count", readyIds.size)
            .put("items", manifestItems)
            .toString()
            .toByteArray(Charsets.UTF_8)

        // Pass 2: stream each photo 1-by-1 directly into encrypted ZIP stream and zero immediately
        ChunkedGcmOutputStream(outStream, exportKey, "VTGAL2|$headerHashHex").use { gcmOut ->
            ZipOutputStream(BufferedOutputStream(gcmOut)).use { zos ->
                zos.setLevel(Deflater.NO_COMPRESSION)
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestBytes)
                zos.closeEntry()
                manifestBytes.fill(0)

                for (safeId in readyIds) {
                    val fullFile = File(dir, "$safeId.full.enc")
                    val dec = readAndVerifyEncryptedRecord(ctx, fullFile, "$safeId|full") ?: continue
                    try {
                        zos.putNextEntry(ZipEntry("photos/$safeId.jpg"))
                        zos.write(dec.first)
                        zos.closeEntry()
                    } finally {
                        dec.first.fill(0)
                    }
                }
            }
        }

        return JSONObject()
            .put("ok", true)
            .put("format", "vtgal-2")
            .put("exportedCount", readyIds.size)
            .put("skippedCount", skippedCount)
            .put("totalKb", (totalPhotoBytes / 1024L).toInt())
    }

    @Synchronized
    fun importEncryptedGalleryArchive(
        ctx: Context,
        password: String,
        inStream: InputStream
    ): JSONObject {
        val cleanPass = password.trim()
        if (cleanPass.length < 4) {
            return JSONObject().put("ok", false).put("error", "Введи пароль .tankgal (мин. 4 символа)")
        }
        val dis = DataInputStream(inStream)
        val magic = ByteArray(TANKGAL_MAGIC_V2.size)
        runCatching { dis.readFully(magic) }.onFailure {
            return JSONObject().put("ok", false).put("error", "Файл не является архивом .tankgal")
        }

        val isV2 = magic.contentEquals(TANKGAL_MAGIC_V2)
        val isV1 = magic.contentEquals(TANKGAL_MAGIC_V1)
        if (!isV1 && !isV2) {
            return JSONObject().put("ok", false).put("error", "Неверный формат .tankgal (ожидался VTGAL2 или VTGAL1)")
        }

        val salt = ByteArray(16)
        dis.readFully(salt)
        val iterations = dis.readInt()
        if (iterations !in 10_000..1_000_000) {
            return JSONObject().put("ok", false).put("error", "Некорректные параметры KDF в .tankgal")
        }

        val aadPrefix = if (isV2) {
            val archiveId = ByteArray(16)
            dis.readFully(archiveId)
            val headerBaos = ByteArrayOutputStream(42)
            DataOutputStream(headerBaos).use { hdos ->
                hdos.write(magic)
                hdos.write(salt)
                hdos.writeInt(iterations)
                hdos.write(archiveId)
            }
            "VTGAL2|${toHex(sha256Raw(headerBaos.toByteArray()))}"
        } else {
            "VTGAL1"
        }

        if (!hasEnoughFreeSpace(ctx, 2L * 1024L * 1024L)) {
            return JSONObject().put("ok", false).put("error", "Недостаточно памяти для импорта .tankgal")
        }

        val importKey = deriveTankgalKey(cleanPass, salt, iterations)
        val manifestMetaById = LinkedHashMap<String, JSONObject>()
        val importedItems = JSONArray()
        var importedCount = 0
        var skippedCount = 0
        val stagingDir = createStagingDir(ctx)
        val stagedIds = mutableListOf<String>()
        val liveDir = galleryDir(ctx)

        try {
            ChunkedGcmInputStream(dis, importKey, aadPrefix).use { gcmIn ->
                ZipInputStream(gcmIn).use { zis ->
                    var entriesProcessed = 0
                    val copyBuf = ByteArray(8192)
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        entriesProcessed++
                        if (entriesProcessed > 1000) {
                            throw SecurityException("Слишком много файлов в архиве .tankgal")
                        }
                        val name = entry.name.replace('\\', '/')
                        if (!entry.isDirectory && !name.contains("..")) {
                            if (name == "manifest.json") {
                                val baos = ByteArrayOutputStream()
                                var readTotal = 0
                                while (true) {
                                    val n = zis.read(copyBuf)
                                    if (n <= 0) break
                                    readTotal += n
                                    if (readTotal > 2 * 1024 * 1024) throw SecurityException("manifest.json слишком велик")
                                    baos.write(copyBuf, 0, n)
                                }
                                val mObj = runCatching { JSONObject(baos.toString("UTF-8")) }.getOrNull()
                                val arr = mObj?.optJSONArray("items")
                                if (arr != null) {
                                    for (i in 0 until arr.length()) {
                                        val item = arr.optJSONObject(i) ?: continue
                                        val sid = runCatching { validateId(item.optString("id", "")) }.getOrNull() ?: continue
                                        manifestMetaById[sid] = item
                                    }
                                }
                            } else if (name.startsWith("photos/") && name.endsWith(".jpg")) {
                                val rawId = name.removePrefix("photos/").removeSuffix(".jpg")
                                val safeId = runCatching { validateId(rawId) }.getOrNull()
                                if (safeId == null) {
                                    skippedCount++
                                } else {
                                    val baos = ByteArrayOutputStream()
                                    var readTotal = 0
                                    while (true) {
                                        val n = zis.read(copyBuf)
                                        if (n <= 0) break
                                        readTotal += n
                                        if (readTotal > 10 * 1024 * 1024) throw SecurityException("Фото $safeId превышает 10 МБ")
                                        baos.write(copyBuf, 0, n)
                                    }
                                    val jpgBytes = baos.toByteArray()
                                    try {
                                        val saved = saveEncryptedPhotoFromRawBytesToDir(ctx, stagingDir, safeId, jpgBytes, 1280)
                                        if (saved.optBoolean("ok", false)) {
                                            stagedIds.add(safeId)
                                            importedCount++
                                            val merged = manifestMetaById[safeId]?.let { JSONObject(it.toString()) } ?: JSONObject()
                                            merged.put("id", safeId)
                                            merged.put("sha256", saved.optString("sha256", ""))
                                            merged.put("bytes", saved.optInt("bytes", 0))
                                            if (!merged.has("kind") || merged.optString("kind").isBlank()) {
                                                val inferredKind = when {
                                                    safeId.startsWith("rw_") -> "reward"
                                                    safeId.startsWith("gu_") -> "personal"
                                                    safeId.startsWith("gm_") -> "meal"
                                                    else -> "physique"
                                                }
                                                merged.put("kind", inferredKind)
                                            }
                                            if (safeId.startsWith("rw_") && !merged.has("bucket")) {
                                                merged.put("bucket", "reward")
                                            }
                                            importedItems.put(merged)
                                        } else {
                                            skippedCount++
                                        }
                                    } finally {
                                        jpgBytes.fill(0)
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                    }
                    // Crucial: verify all remaining GCM chunks & EOF BEFORE committing staging files
                    gcmIn.verifyRemainingAndFinal()
                }
            }

            // Commit staged files atomically after full cryptographic verification succeeds
            for (safeId in stagedIds) {
                listOf("$safeId.full.enc", "$safeId.thumb.enc").forEach { fname ->
                    val src = File(stagingDir, fname)
                    val dst = File(liveDir, fname)
                    if (src.exists()) {
                        if (dst.exists()) dst.delete()
                        if (!src.renameTo(dst)) {
                            src.copyTo(dst, overwrite = true)
                            shredFile(src)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            return JSONObject()
                .put("ok", false)
                .put("error", t.message ?: "Ошибка расшифровки .tankgal")
        } finally {
            runCatching {
                stagingDir.listFiles()?.forEach { shredFile(it) }
                stagingDir.deleteRecursively()
            }
        }

        // Backfill manifest fields if manifest came after photos
        val enriched = JSONArray()
        for (i in 0 until importedItems.length()) {
            val it = importedItems.getJSONObject(i)
            val id = it.optString("id", "")
            val fromManifest = manifestMetaById[id]
            if (fromManifest != null) {
                val combined = JSONObject(fromManifest.toString())
                combined.put("id", id)
                combined.put("sha256", it.optString("sha256", combined.optString("sha256", "")))
                combined.put("bytes", it.optInt("bytes", combined.optInt("bytes", 0)))
                if (!combined.has("kind") || combined.optString("kind").isBlank()) {
                    combined.put("kind", when {
                        id.startsWith("rw_") -> "reward"
                        id.startsWith("gu_") -> "personal"
                        id.startsWith("gm_") -> "meal"
                        else -> "physique"
                    })
                }
                if (id.startsWith("rw_") && !combined.has("bucket")) {
                    combined.put("bucket", "reward")
                }
                enriched.put(combined)
            } else {
                enriched.put(it)
            }
        }

        return JSONObject()
            .put("ok", true)
            .put("format", if (isV2) "vtgal-2" else "vtgal-1")
            .put("importedCount", importedCount)
            .put("skippedCount", skippedCount)
            .put("items", enriched)
    }

    @Synchronized
    fun wipeSlot0KeepingIds(ctx: Context, decoyIds: Set<String>): Int {
        val dir = galleryDir(ctx)
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (f.name == ".nomedia") return@forEach
            if (f.name == COACH_AVATAR_FILE) {
                shredFile(f)
                removed++
                return@forEach
            }
            val baseId = f.name
                .removeSuffix(".full.enc")
                .removeSuffix(".thumb.enc")
                .removeSuffix(".tmp")
            if (baseId !in decoyIds) {
                shredFile(f)
                removed++
            }
        }
        val stagingRoot = File(ctx.noBackupFilesDir, STAGING_DIR_NAME)
        if (stagingRoot.exists()) {
            stagingRoot.walkBottomUp().forEach { if (it.isFile) shredFile(it) }
            stagingRoot.deleteRecursively()
        }
        return removed
    }

    internal fun listEncryptedFullPhotoIds(ctx: Context): List<String> {
        val dir = galleryDir(ctx)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".full.enc") }
            ?.mapNotNull { runCatching { validateId(it.name.removeSuffix(".full.enc")) }.getOrNull() }
            ?.sorted()
            ?: emptyList()
    }

    internal fun readVerifiedPlainPhoto(ctx: Context, photoId: String): Pair<ByteArray, String>? {
        val safeId = runCatching { validateId(photoId) }.getOrNull() ?: return null
        val fullFile = File(galleryDir(ctx), "$safeId.full.enc")
        if (!fullFile.exists()) return null
        return runCatching { readAndVerifyEncryptedRecord(ctx, fullFile, "$safeId|full") }.getOrNull()
    }

    internal fun importPlainPhotoFile(ctx: Context, photoId: String, plainJpegFile: File): JSONObject {
        val safeId = runCatching { validateId(photoId) }.getOrNull()
            ?: return JSONObject().put("ok", false).put("error", "Invalid photo id")
        if (!plainJpegFile.isFile || plainJpegFile.length() <= 0L) {
            return JSONObject().put("ok", false).put("error", "Empty photo file")
        }
        val raw = plainJpegFile.readBytes()
        return try {
            val cleanFull = stripExifAndEncodeJpeg(raw, maxSide = 1600, quality = 85)
            val cleanThumb = stripExifAndEncodeJpeg(raw, maxSide = 320, quality = 74)
            val fullBytes = cleanFull?.first ?: raw
            val thumbBytes = cleanThumb?.first ?: fullBytes
            val dir = galleryDir(ctx)
            val fullSha = writeEncryptedRecord(ctx, File(dir, "$safeId.full.enc"), "$safeId|full", fullBytes)
            writeEncryptedRecord(ctx, File(dir, "$safeId.thumb.enc"), "$safeId|thumb", thumbBytes)
            if (cleanFull != null && fullBytes !== raw) fullBytes.fill(0)
            if (cleanThumb != null && thumbBytes !== raw && thumbBytes !== fullBytes) thumbBytes.fill(0)
            JSONObject().put("ok", true).put("id", safeId).put("sha256", fullSha)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "Photo re-encrypt error")
        } finally {
            raw.fill(0)
        }
    }

    @Synchronized
    fun wipeAll(ctx: Context) {
        val dir = File(ctx.noBackupFilesDir, DIR_NAME)
        if (dir.exists()) {
            dir.listFiles()?.forEach { shredFile(it) }
            dir.deleteRecursively()
        }
        val stagingRoot = File(ctx.noBackupFilesDir, STAGING_DIR_NAME)
        if (stagingRoot.exists()) {
            stagingRoot.walkBottomUp().forEach { if (it.isFile) shredFile(it) }
            stagingRoot.deleteRecursively()
        }
        wipeRewardPlayCache(ctx)
        if (!isRobolectricRuntime()) {
            runCatching {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (ks.containsAlias(KEYSTORE_ALIAS)) ks.deleteEntry(KEYSTORE_ALIAS)
            }
        } else {
            ctx.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun shredFile(file: File) {
        runCatching {
            if (file.isFile && file.length() > 0L) {
                val len = file.length().toInt().coerceAtMost(2 * 1024 * 1024)
                val noise = ByteArray(minOf(len, 16384))
                val sr = SecureRandom()
                RandomAccessFile(file, "rw").use { raf ->
                    var written = 0
                    raf.seek(0)
                    while (written < len) {
                        sr.nextBytes(noise)
                        val chunk = minOf(noise.size, len - written)
                        raf.write(noise, 0, chunk)
                        written += chunk
                    }
                    raf.fd.sync()
                }
            }
        }
        file.delete()
    }
}
