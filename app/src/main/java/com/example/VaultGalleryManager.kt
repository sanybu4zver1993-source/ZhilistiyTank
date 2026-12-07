package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object VaultGalleryManager {
    private const val DIR_NAME = "vault_gallery"
    private const val KEYSTORE_ALIAS = "veiny_tank_gallery_aes_v1"
    private const val COACH_AVATAR_ID = "__coach_avatar__"
    private const val COACH_AVATAR_FILE = "coach_avatar.enc"
    private const val TEST_PREFS = "TankGalleryTestKeyPrefs"
    private const val TEST_KEY_PREF = "robolectric_aes_key"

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

    @Synchronized
    fun saveEncryptedPhotoFromRawBytes(
        ctx: Context,
        photoId: String,
        rawImageBytes: ByteArray,
        maxSide: Int = 1024
    ): JSONObject {
        val safeId = validateId(photoId)
        val dir = galleryDir(ctx)
        val fullPair = stripExifAndEncodeJpeg(rawImageBytes, maxSide.coerceIn(256, 1280), 82)
            ?: return JSONObject().put("ok", false).put("error", "Не удалось декодировать изображение")
        val thumbPair = stripExifAndEncodeJpeg(fullPair.first, 220, 74)
            ?: (fullPair.first to fullPair.second)

        val fullFile = File(dir, "$safeId.full.enc")
        val thumbFile = File(dir, "$safeId.thumb.enc")

        val fullShaHex = writeEncryptedRecord(ctx, fullFile, "$safeId|full", fullPair.first)
        writeEncryptedRecord(ctx, thumbFile, "$safeId|thumb", thumbPair.first)

        return JSONObject()
            .put("ok", true)
            .put("id", safeId)
            .put("sha256", fullShaHex)
            .put("bytes", fullPair.first.size)
            .put("thumbBytes", thumbPair.first.size)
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
    fun deletePhoto(ctx: Context, photoId: String): Boolean {
        val safeId = validateId(photoId)
        val dir = galleryDir(ctx)
        val f1 = File(dir, "$safeId.full.enc")
        val f2 = File(dir, "$safeId.thumb.enc")
        var deletedAny = false
        listOf(f1, f2).forEach { f ->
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
            val bmp = BitmapFactory.decodeByteArray(res.first, 0, res.first.size)
            res.first.fill(0)
            bmp
        }.getOrNull()
    }

    @Synchronized
    fun wipeAll(ctx: Context) {
        val dir = File(ctx.noBackupFilesDir, DIR_NAME)
        if (dir.exists()) {
            dir.listFiles()?.forEach { shredFile(it) }
            dir.deleteRecursively()
        }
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
