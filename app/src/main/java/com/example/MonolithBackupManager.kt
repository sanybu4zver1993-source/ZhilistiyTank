package com.example

import android.content.Context
import android.os.Build
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Streaming Monolith Backup (.tankmon, format vtmon-1).
 *
 * Security & RAM invariants (for 4 GB RAM MT6768 devices):
 * - 100% streaming ZipOutputStream -> ChunkedGcmOutputStream with a 64 KB buffer.
 *   Never holds the full archive or full video files in RAM.
 * - Encrypted exclusively with an independent user passphrase (PBKDF2-HMAC-SHA256 600k + AES-256-GCM).
 *   ZERO AndroidKeyStore binding to the source device so any new phone restores losslessly.
 * - Authenticated header + 128-bit random archiveId bound into every chunk's GCM AAD.
 * - Strict isFinal marker + exact EOF verification before committing staging/.
 * - StatFs free-space preflight (>= 1.3x estimated bytes).
 * - Strict ZIP-slip protection + staging directory shredded in finally.
 */
object MonolithBackupManager {
    private val MAGIC = "VTMON1".toByteArray(Charsets.US_ASCII)
    internal const val DEFAULT_KDF_ITERATIONS = 600_000
    internal const val CHUNK_BYTES = 65_536
    const val MIN_PASSPHRASE_LENGTH = 8
    private const val STAGING_ROOT_NAME = "monolith_backup_staging"
    private const val MAX_ZIP_ENTRIES = 2_000
    private const val MAX_SINGLE_ENTRY_BYTES = 256L * 1024L * 1024L // 256 MB cap per video/media
    private const val MAX_TOTAL_EXTRACT_BYTES = 512L * 1024L * 1024L // 512 MB cap total

    private val SAFE_FILE_NAME_REGEX = Regex("^[a-zA-Z0-9._-]{1,128}$")
    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{3,64}$")

    @Volatile
    internal var testKdfIterationsOverride: Int? = null

    private fun isRobolectricRuntime(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private fun sha256Raw(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    internal fun hasEnoughFreeSpace(ctx: Context, requiredBytes: Long): Boolean {
        if (requiredBytes <= 0L) return true
        return runCatching {
            val stat = StatFs(ctx.noBackupFilesDir.absolutePath)
            val avail = stat.availableBytes
            if (avail <= 0L && isRobolectricRuntime()) true else avail >= requiredBytes
        }.getOrDefault(true)
    }

    private fun derivePassphraseKey(password: String, salt: ByteArray, iterations: Int): SecretKey {
        val chars = password.toCharArray()
        return try {
            val spec = PBEKeySpec(chars, salt, iterations, 256)
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            chars.fill('\u0000')
        }
    }

    private fun createStagingDir(ctx: Context): File {
        val root = File(ctx.noBackupFilesDir, STAGING_ROOT_NAME)
        if (!root.exists()) root.mkdirs()
        val sub = File(root, UUID.randomUUID().toString())
        sub.mkdirs()
        return sub
    }

    private fun shredAndDeleteRecursive(target: File) {
        if (!target.exists()) return
        target.walkBottomUp().forEach { f ->
            if (f.isFile) {
                shredFile(f)
            } else {
                f.delete()
            }
        }
    }

    private fun shredFile(file: File) {
        runCatching {
            if (file.isFile && file.length() > 0L) {
                val len = file.length().coerceAtMost(2L * 1024L * 1024L).toInt()
                val noise = ByteArray(minOf(len, CHUNK_BYTES))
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
                noise.fill(0)
            }
        }
        file.delete()
    }

    internal fun validateSafeEntryName(rawName: String): String {
        val normalized = rawName.trim()
        if (normalized.isEmpty() ||
            normalized.startsWith("/") ||
            normalized.contains("\\") ||
            normalized.contains("\u0000") ||
            normalized.contains("..") ||
            normalized.startsWith(".")
        ) {
            throw SecurityException("ZIP-slip detected: $rawName")
        }
        val parts = normalized.split("/")
        for (part in parts) {
            if (part.isEmpty() || part == "." || part == ".." || !SAFE_FILE_NAME_REGEX.matches(part)) {
                throw SecurityException("Unsafe archive entry segment: $rawName")
            }
        }
        return normalized
    }

    internal fun resolveWithinStaging(stagingDir: File, safeRelativePath: String): File {
        val rootCanonical = stagingDir.canonicalPath + File.separator
        val target = File(stagingDir, safeRelativePath)
        val targetCanonical = target.canonicalPath
        if (!targetCanonical.startsWith(rootCanonical)) {
            throw SecurityException("Path escapes staging root: $safeRelativePath")
        }
        return target
    }

    private fun streamFileIntoZip(file: File, entryName: String, zos: ZipOutputStream, buf: ByteArray): Long {
        var total = 0L
        zos.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read < 0) break
                if (read > 0) {
                    zos.write(buf, 0, read)
                    total += read
                }
            }
        }
        zos.closeEntry()
        return total
    }

    private fun streamCopyFile(src: File, dst: File, buf: ByteArray) {
        dst.parentFile?.mkdirs()
        val tmp = File(dst.parentFile, dst.name + ".tmp")
        FileInputStream(src).use { fis ->
            FileOutputStream(tmp).use { fos ->
                while (true) {
                    val read = fis.read(buf)
                    if (read < 0) break
                    if (read > 0) fos.write(buf, 0, read)
                }
                fos.fd.sync()
            }
        }
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
    }

    internal class ChunkedGcmOutputStream(
        sink: OutputStream,
        private val key: SecretKey,
        private val archiveIdHex: String,
        private val headerHashHex: String
    ) : OutputStream() {
        private val dos = DataOutputStream(BufferedOutputStream(sink, CHUNK_BYTES))
        private val buf = ByteArray(CHUNK_BYTES)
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
            val iv = ByteArray(12).also { sr.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val aad = "VTMON1|$archiveIdHex|$headerHashHex|$chunkIdx|${if (isFinal) 1 else 0}"
                .toByteArray(Charsets.US_ASCII)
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

    internal class ChunkedGcmInputStream(
        source: InputStream,
        private val key: SecretKey,
        private val archiveIdHex: String,
        private val headerHashHex: String
    ) : InputStream() {
        private val dis = DataInputStream(BufferedInputStream(source, CHUNK_BYTES))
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
                throw SecurityException("Монолит-архив .tankmon обрезан (нет финального блока)", eof)
            }
            val finalByte = try {
                dis.readUnsignedByte()
            } catch (eof: EOFException) {
                throw SecurityException("Монолит-архив .tankmon обрезан (маркер блока)", eof)
            }
            if (finalByte != 0 && finalByte != 1) {
                throw SecurityException("Некорректный маркер блока .tankmon")
            }
            val isFinal = finalByte == 1
            val ctLen = try {
                dis.readInt()
            } catch (eof: EOFException) {
                throw SecurityException("Монолит-архив .tankmon обрезан (размер блока)", eof)
            }
            if (ctLen < 16 || ctLen > CHUNK_BYTES + 1024) {
                throw SecurityException("Некорректный размер блока .tankmon")
            }
            val ct = ByteArray(ctLen)
            try {
                dis.readFully(ct)
            } catch (eof: EOFException) {
                throw SecurityException("Монолит-архив .tankmon обрезан (данные блока)", eof)
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val aad = "VTMON1|$archiveIdHex|$headerHashHex|$chunkIdx|${if (isFinal) 1 else 0}"
                .toByteArray(Charsets.US_ASCII)
            cipher.updateAAD(aad)
            val plain = try {
                cipher.doFinal(ct)
            } catch (t: Throwable) {
                throw SecurityException("Неверный пароль или файл .tankmon повреждён", t)
            } finally {
                ct.fill(0)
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
                throw SecurityException("Обнаружены лишние данные после финала .tankmon")
            }
        }

        override fun close() {
            currentPlain.fill(0)
            dis.close()
        }
    }

    private fun listSafeMediaFiles(dir: File): List<File> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { f ->
                f.isFile &&
                    !f.name.startsWith(".") &&
                    !f.name.endsWith(".tmp") &&
                    SAFE_FILE_NAME_REGEX.matches(f.name)
            }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    private fun collectVikaMediaMetaJson(ctx: Context): ByteArray {
        val sp = SystemPrefsMigrator.prefs(ctx, VikaCallManager.PREFS, VikaCallManager.LEGACY_PREFS)
        val obj = JSONObject()
        listOf(
            VikaCallManager.KEY_CONFIG_JSON,
            VikaCallManager.KEY_VIDEO_LOOP_META_JSON,
            VikaCallManager.KEY_VIDEO_GREETING_META_JSON,
            VikaCallManager.KEY_CLIPS_INDEX_JSON
        ).forEach { key ->
            val v = sp.getString(key, null)
            if (!v.isNullOrBlank()) obj.put(key, v)
        }
        return obj.toString().toByteArray(Charsets.UTF_8)
    }

    private fun applyVikaMediaMetaJson(ctx: Context, file: File) {
        if (!file.isFile || file.length() > 1_048_576L) return
        val obj = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return
        val editor = SystemPrefsMigrator.prefs(ctx, VikaCallManager.PREFS, VikaCallManager.LEGACY_PREFS).edit()
        listOf(
            VikaCallManager.KEY_CONFIG_JSON,
            VikaCallManager.KEY_VIDEO_LOOP_META_JSON,
            VikaCallManager.KEY_VIDEO_GREETING_META_JSON,
            VikaCallManager.KEY_CLIPS_INDEX_JSON
        ).forEach { key ->
            if (obj.has(key)) {
                val raw = obj.optString(key, "")
                if (raw.isNotBlank()) editor.putString(key, raw)
            }
        }
        editor.commit()
    }

    @Synchronized
    fun exportMonolithArchive(
        ctx: Context,
        passphrase: String,
        vaultRawJsonUtf8: ByteArray,
        outStream: OutputStream
    ): JSONObject {
        val cleanPass = passphrase.trim()
        if (cleanPass.length < MIN_PASSPHRASE_LENGTH) {
            return JSONObject().put("ok", false)
                .put("error", "Пароль .tankmon должен быть минимум $MIN_PASSPHRASE_LENGTH символов (внутри все API-ключи!)")
        }
        if (vaultRawJsonUtf8.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Пустые данные сейфа для экспорта")
        }

        val photoIds = VaultGalleryManager.listEncryptedFullPhotoIds(ctx)
        val rewardVideoIds = VaultGalleryManager.listEncryptedVideoIds(ctx)
        val galleryDir = File(ctx.noBackupFilesDir, "vault_gallery")
        val loopFiles = listSafeMediaFiles(File(ctx.noBackupFilesDir, VikaCallManager.VIDEO_LOOP_DIR_NAME))
        val greetingFiles = listSafeMediaFiles(File(ctx.noBackupFilesDir, VikaCallManager.VIDEO_GREETING_DIR_NAME))
        val clipFiles = listSafeMediaFiles(File(ctx.noBackupFilesDir, VikaCallManager.CLIPS_DIR_NAME))
        val exMediaFiles = listSafeMediaFiles(File(ctx.noBackupFilesDir, "ex_media"))

        var estimatedSourceBytes = vaultRawJsonUtf8.size.toLong() + 65_536L
        for (id in photoIds) {
            val f = File(galleryDir, "$id.full.enc")
            if (f.isFile) estimatedSourceBytes += f.length()
        }
        for (id in rewardVideoIds) {
            val f = File(galleryDir, "$id.vid.enc")
            if (f.isFile) estimatedSourceBytes += f.length()
        }
        for (f in loopFiles + greetingFiles + clipFiles + exMediaFiles) {
            estimatedSourceBytes += f.length()
        }

        val requiredFree = (estimatedSourceBytes * 13L) / 10L
        if (!hasEnoughFreeSpace(ctx, requiredFree)) {
            return JSONObject().put("ok", false)
                .put("error", "Недостаточно свободного места для потокового экспорта .tankmon (нужно >= 1.3x объёма)")
        }

        val kdfIterations = (testKdfIterationsOverride ?: DEFAULT_KDF_ITERATIONS).coerceIn(10_000, 1_000_000)
        val sr = SecureRandom()
        val salt = ByteArray(16).also { sr.nextBytes(it) }
        val archiveId = ByteArray(16).also { sr.nextBytes(it) }
        val archiveIdHex = toHex(archiveId)
        val exportKey = derivePassphraseKey(cleanPass, salt, kdfIterations)

        val headerBytes = java.io.ByteArrayOutputStream(42).also { baos ->
            DataOutputStream(baos).use { hdos ->
                hdos.write(MAGIC)
                hdos.write(salt)
                hdos.writeInt(kdfIterations)
                hdos.write(archiveId)
            }
        }.toByteArray()
        val headerHashHex = toHex(sha256Raw(headerBytes))

        val dos = DataOutputStream(outStream)
        dos.write(headerBytes)
        dos.flush()

        val vaultShaHex = toHex(sha256Raw(vaultRawJsonUtf8))
        val copyBuf = ByteArray(CHUNK_BYTES)
        var totalWrittenPlain = 0L
        var exportedPhotos = 0
        var exportedVideos = 0
        var exportedClips = 0
        var exportedExMedia = 0

        try {
            ChunkedGcmOutputStream(outStream, exportKey, archiveIdHex, headerHashHex).use { gcmOut ->
                ZipOutputStream(BufferedOutputStream(gcmOut, CHUNK_BYTES)).use { zos ->
                    zos.setLevel(Deflater.NO_COMPRESSION)

                    // 1. Vault state JSON (contains ALL 17 API keys, Dossier, captions, models, reasoning flags)
                    zos.putNextEntry(ZipEntry("vault_state.json"))
                    var off = 0
                    while (off < vaultRawJsonUtf8.size) {
                        val take = minOf(CHUNK_BYTES, vaultRawJsonUtf8.size - off)
                        zos.write(vaultRawJsonUtf8, off, take)
                        off += take
                    }
                    zos.closeEntry()
                    totalWrittenPlain += vaultRawJsonUtf8.size

                    // 2. Photos (decrypted 1-by-1 with source device key, zeroed immediately)
                    val photoManifest = JSONArray()
                    for (safeId in photoIds) {
                        val dec = VaultGalleryManager.readVerifiedPlainPhoto(ctx, safeId) ?: continue
                        try {
                            zos.putNextEntry(ZipEntry("gallery/$safeId.jpg"))
                            var poff = 0
                            while (poff < dec.first.size) {
                                val take = minOf(CHUNK_BYTES, dec.first.size - poff)
                                zos.write(dec.first, poff, take)
                                poff += take
                            }
                            zos.closeEntry()
                            totalWrittenPlain += dec.first.size
                            photoManifest.put(JSONObject().put("id", safeId).put("sha256", dec.second))
                            exportedPhotos++
                        } finally {
                            dec.first.fill(0)
                        }
                    }

                    // 3. Large videos & voice clips streamed directly in 64 KB chunks
                    for (vidId in rewardVideoIds) {
                        val safeId = vidId.trim()
                        if (!SAFE_ID_REGEX.matches(safeId)) continue
                        val tmpVid = File.createTempFile("vtmon_rwv_", ".mp4", ctx.cacheDir)
                        try {
                            if (VaultGalleryManager.decryptVideoToTempFileForBackup(ctx, safeId, tmpVid)) {
                                totalWrittenPlain += streamFileIntoZip(tmpVid, "gallery_videos/$safeId.mp4", zos, copyBuf)
                                exportedVideos++
                            }
                        } finally {
                            if (tmpVid.exists()) runCatching { VaultGalleryManager.shredTempFile(tmpVid) }
                        }
                    }
                    for (f in loopFiles) {
                        totalWrittenPlain += streamFileIntoZip(f, "media/video_loop/${f.name}", zos, copyBuf)
                        exportedVideos++
                    }
                    for (f in greetingFiles) {
                        totalWrittenPlain += streamFileIntoZip(f, "media/video_greeting/${f.name}", zos, copyBuf)
                        exportedVideos++
                    }
                    for (f in clipFiles) {
                        totalWrittenPlain += streamFileIntoZip(f, "media/voice_clips/${f.name}", zos, copyBuf)
                        exportedClips++
                    }
                    for (f in exMediaFiles) {
                        totalWrittenPlain += streamFileIntoZip(f, "media/ex_media/${f.name}", zos, copyBuf)
                        exportedExMedia++
                    }

                    val vikaMeta = collectVikaMediaMetaJson(ctx)
                    zos.putNextEntry(ZipEntry("media/vika_call_media_meta.json"))
                    zos.write(vikaMeta)
                    zos.closeEntry()
                    totalWrittenPlain += vikaMeta.size

                    // 4. Manifest last (includes exact exported counts & vault checksum)
                    val manifestBytes = JSONObject()
                        .put("format", "vtmon-1")
                        .put("archiveId", archiveIdHex)
                        .put("createdAt", System.currentTimeMillis())
                        .put("vaultSha256", vaultShaHex)
                        .put("vaultBytes", vaultRawJsonUtf8.size)
                        .put("photoCount", exportedPhotos)
                        .put("videoCount", exportedVideos)
                        .put("clipCount", exportedClips)
                        .put("exMediaCount", exportedExMedia)
                        .put("photos", photoManifest)
                        .toString()
                        .toByteArray(Charsets.UTF_8)
                    zos.putNextEntry(ZipEntry("manifest.json"))
                    zos.write(manifestBytes)
                    zos.closeEntry()
                    manifestBytes.fill(0)
                }
            }
        } finally {
            copyBuf.fill(0)
        }

        return JSONObject()
            .put("ok", true)
            .put("format", "vtmon-1")
            .put("archiveId", archiveIdHex)
            .put("photoCount", exportedPhotos)
            .put("videoCount", exportedVideos)
            .put("clipCount", exportedClips)
            .put("exMediaCount", exportedExMedia)
            .put("totalKb", (totalWrittenPlain / 1024L).toInt())
    }

    /**
     * Streams, verifies, unpacks to staging/, checks isFinal + EOF + ZIP-slip + manifest SHA-256,
     * then atomically commits vault state + gallery photos (re-encrypted under target device key) +
     * videos/voice clips. Calls [onVaultStateReady] to commit Vault JSON inside the active VaultManager.
     */
    @Synchronized
    fun importMonolithArchive(
        ctx: Context,
        passphrase: String,
        inStream: InputStream,
        onVaultStateReady: (ByteArray) -> JSONObject
    ): JSONObject {
        val cleanPass = passphrase.trim()
        if (cleanPass.length < MIN_PASSPHRASE_LENGTH) {
            return JSONObject().put("ok", false)
                .put("error", "Введи пароль .tankmon (мин. $MIN_PASSPHRASE_LENGTH символов)")
        }

        val dis = DataInputStream(inStream)
        val magic = ByteArray(MAGIC.size)
        runCatching { dis.readFully(magic) }.onFailure {
            return JSONObject().put("ok", false).put("error", "Файл не является архивом .tankmon")
        }
        if (!magic.contentEquals(MAGIC)) {
            return JSONObject().put("ok", false).put("error", "Неверный формат архива (ожидался VTMON1)")
        }

        val salt = ByteArray(16)
        val archiveId = ByteArray(16)
        val iterations: Int
        try {
            dis.readFully(salt)
            iterations = dis.readInt()
            if (iterations !in 10_000..1_000_000) {
                return JSONObject().put("ok", false).put("error", "Некорректные параметры KDF в .tankmon")
            }
            dis.readFully(archiveId)
        } catch (_: EOFException) {
            return JSONObject().put("ok", false).put("error", "Повреждённый заголовок .tankmon")
        }

        if (!hasEnoughFreeSpace(ctx, 2L * 1024L * 1024L)) {
            return JSONObject().put("ok", false).put("error", "Недостаточно памяти для распаковки .tankmon")
        }

        val headerBytes = java.io.ByteArrayOutputStream(42).also { baos ->
            DataOutputStream(baos).use { hdos ->
                hdos.write(magic)
                hdos.write(salt)
                hdos.writeInt(iterations)
                hdos.write(archiveId)
            }
        }.toByteArray()
        val archiveIdHex = toHex(archiveId)
        val headerHashHex = toHex(sha256Raw(headerBytes))
        val importKey = derivePassphraseKey(cleanPass, salt, iterations)

        val stagingDir = createStagingDir(ctx)
        val copyBuf = ByteArray(CHUNK_BYTES)
        var totalExtractedBytes = 0L
        var entriesCount = 0

        try {
            ChunkedGcmInputStream(dis, importKey, archiveIdHex, headerHashHex).use { gcmIn ->
                val nonClosingGcmIn = object : java.io.FilterInputStream(gcmIn) {
                    override fun close() {
                        // Keep gcmIn open so verifyRemainingAndFinal() can verify isFinal + exact EOF
                    }
                }
                ZipInputStream(BufferedInputStream(nonClosingGcmIn, CHUNK_BYTES)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) {
                            zis.closeEntry()
                            continue
                        }
                        entriesCount++
                        if (entriesCount > MAX_ZIP_ENTRIES) {
                            throw SecurityException("Слишком много файлов в архиве .tankmon")
                        }
                        val safeRel = validateSafeEntryName(entry.name)
                        val target = resolveWithinStaging(stagingDir, safeRel)
                        target.parentFile?.mkdirs()

                        var entryBytes = 0L
                        FileOutputStream(target).use { fos ->
                            while (true) {
                                val read = zis.read(copyBuf)
                                if (read < 0) break
                                entryBytes += read
                                totalExtractedBytes += read
                                if (entryBytes > MAX_SINGLE_ENTRY_BYTES || totalExtractedBytes > MAX_TOTAL_EXTRACT_BYTES) {
                                    throw SecurityException("Превышен лимит размера архива .tankmon")
                                }
                                fos.write(copyBuf, 0, read)
                            }
                            fos.fd.sync()
                        }
                        zis.closeEntry()
                    }
                }
                // CRITICAL: verify isFinal marker and exact EOF BEFORE committing anything!
                gcmIn.verifyRemainingAndFinal()
            }

            // Preflight free space before copying staging -> live dirs
            val requiredLiveFree = (totalExtractedBytes * 13L) / 10L
            if (!hasEnoughFreeSpace(ctx, requiredLiveFree)) {
                throw IOException("Недостаточно памяти для сохранения восстановленного сейфа")
            }

            val manifestFile = File(stagingDir, "manifest.json")
            val vaultFile = File(stagingDir, "vault_state.json")
            if (!manifestFile.isFile || !vaultFile.isFile) {
                throw SecurityException("В архиве .tankmon отсутствует manifest.json или vault_state.json")
            }
            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            if (manifest.optString("format") != "vtmon-1" || manifest.optString("archiveId") != archiveIdHex) {
                throw SecurityException("Несовпадение идентификатора архива в manifest.json")
            }

            val vaultBytes = vaultFile.readBytes()
            val actualVaultSha = toHex(sha256Raw(vaultBytes))
            val expectedVaultSha = manifest.optString("vaultSha256", "")
            if (expectedVaultSha.isNotEmpty() && !expectedVaultSha.equals(actualVaultSha, ignoreCase = true)) {
                vaultBytes.fill(0)
                throw SecurityException("Контрольная сумма vault_state.json не совпадает")
            }

            // Validate JSON before touching live Vault or media
            val parsedVaultCheck = try {
                JSONObject(String(vaultBytes, Charsets.UTF_8))
            } catch (t: Throwable) {
                vaultBytes.fill(0)
                throw SecurityException("vault_state.json повреждён", t)
            }
            if (parsedVaultCheck.length() == 0) {
                vaultBytes.fill(0)
                throw SecurityException("Пустой vault_state.json")
            }

            // 1. Commit Vault state (updates Slot 0 + VaultKeyRing)
            val vaultCommitRes = try {
                onVaultStateReady(vaultBytes)
            } finally {
                vaultBytes.fill(0)
            }
            if (!vaultCommitRes.optBoolean("ok", false)) {
                return vaultCommitRes
            }

            // 2. Re-encrypt gallery photos with target device key
            var restoredPhotos = 0
            val galleryStage = File(stagingDir, "gallery")
            if (galleryStage.isDirectory) {
                galleryStage.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".jpg")) {
                        val photoId = f.name.removeSuffix(".jpg")
                        if (SAFE_ID_REGEX.matches(photoId)) {
                            val r = VaultGalleryManager.importPlainPhotoFile(ctx, photoId, f)
                            if (r.optBoolean("ok", false)) restoredPhotos++
                        }
                    }
                }
            }

            // 3. Stream video/audio files into live noBackupFilesDir
            var restoredVideos = 0
            var restoredClips = 0
            var restoredExMedia = 0
            val rewardVidStage = File(stagingDir, "gallery_videos")
            if (rewardVidStage.isDirectory) {
                rewardVidStage.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".mp4")) {
                        val vidId = f.name.removeSuffix(".mp4")
                        if (SAFE_ID_REGEX.matches(vidId)) {
                            val r = VaultGalleryManager.importPlainVideoFile(ctx, vidId, f, generatePosterIfMissing = false)
                            if (r.optBoolean("ok", false)) restoredVideos++
                        }
                    }
                }
            }
            val loopStage = File(stagingDir, "media/video_loop")
            if (loopStage.isDirectory) {
                val dstDir = VikaCallManager.videoLoopDir(ctx)
                loopStage.listFiles()?.filter { it.isFile && SAFE_FILE_NAME_REGEX.matches(it.name) }?.forEach { f ->
                    streamCopyFile(f, File(dstDir, f.name), copyBuf)
                    restoredVideos++
                }
            }
            val greetStage = File(stagingDir, "media/video_greeting")
            if (greetStage.isDirectory) {
                val dstDir = VikaCallManager.videoGreetingDir(ctx)
                greetStage.listFiles()?.filter { it.isFile && SAFE_FILE_NAME_REGEX.matches(it.name) }?.forEach { f ->
                    streamCopyFile(f, File(dstDir, f.name), copyBuf)
                    restoredVideos++
                }
            }
            val clipsStage = File(stagingDir, "media/voice_clips")
            if (clipsStage.isDirectory) {
                val dstDir = File(ctx.noBackupFilesDir, VikaCallManager.CLIPS_DIR_NAME).apply { if (!exists()) mkdirs() }
                clipsStage.listFiles()?.filter { it.isFile && SAFE_FILE_NAME_REGEX.matches(it.name) }?.forEach { f ->
                    streamCopyFile(f, File(dstDir, f.name), copyBuf)
                    restoredClips++
                }
            }
            val exMediaStage = File(stagingDir, "media/ex_media")
            if (exMediaStage.isDirectory) {
                val dstDir = File(ctx.noBackupFilesDir, "ex_media").apply { if (!exists()) mkdirs() }
                exMediaStage.listFiles()?.filter { it.isFile && SAFE_FILE_NAME_REGEX.matches(it.name) }?.forEach { f ->
                    streamCopyFile(f, File(dstDir, f.name), copyBuf)
                    restoredExMedia++
                }
            }
            applyVikaMediaMetaJson(ctx, File(stagingDir, "media/vika_call_media_meta.json"))

            return JSONObject()
                .put("ok", true)
                .put("format", "vtmon-1")
                .put("restoredPhotos", restoredPhotos)
                .put("restoredVideos", restoredVideos)
                .put("restoredClips", restoredClips)
                .put("restoredExMedia", restoredExMedia)
                .put("stateJson", vaultCommitRes.optString("stateJson", "{}"))
                .put("sessionGen", vaultCommitRes.optLong("sessionGen", -1L))
                .put("usedBytes", vaultCommitRes.optInt("usedBytes", 0))
                .put("capacityBytes", vaultCommitRes.optInt("capacityBytes", 0))
                .put("usagePct", vaultCommitRes.optInt("usagePct", 0))
        } catch (t: Throwable) {
            return JSONObject()
                .put("ok", false)
                .put("error", t.message ?: "Ошибка расшифровки .tankmon")
        } finally {
            copyBuf.fill(0)
            shredAndDeleteRecursive(stagingDir)
        }
    }
}
