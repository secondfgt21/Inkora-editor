package id.impura.inkora.ai

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

enum class LamaModelStatus {
    NOT_INSTALLED,
    DOWNLOADING,
    READY
}

data class LamaModelInfo(
    val status: LamaModelStatus,
    val modelName: String,
    val sourceLabel: String,
    val fileSizeBytes: Long,
    val filePath: String
)

/**
 * Pengelola model AI Inpainting offline (**LaMa ONNX**).
 *
 * - Menyimpan file permanen di `filesDir/models/lama_inpaint.onnx` (tidak di `cacheDir`).
 * - Mendukung unduh streaming (`HttpURLConnection` + redirect HTTPS + buffer 32 KB + batal coroutine),
 *   verifikasi SHA-256, validasi header protobuf ONNX minimal, impor `.onnx` lokal (SAF), dan hapus model.
 */
object LamaModelManager {

    const val MODEL_DIR_NAME: String = "models"
    const val MODEL_FILE_NAME: String = "lama_inpaint.onnx"
    private const val MODEL_TMP_NAME: String = "lama_inpaint.onnx.tmp"

    /**
     * Model publik Apache-2.0 terverifikasi dari OpenCV Model Zoo di Hugging Face:
     * `opencv/inpainting_lama` (`inpainting_lama_2025jan.onnx`, ~88.30 MB, kontrak `[1,3,512,512]` + `[1,1,512,512]`).
     */
    const val DEFAULT_MODEL_NAME: String = "LaMa Inpainting (OpenCV 2025)"
    const val DEFAULT_MODEL_SOURCE: String = "Hugging Face • opencv/inpainting_lama (Apache-2.0)"
    const val DEFAULT_MODEL_URL: String =
        "https://huggingface.co/opencv/inpainting_lama/resolve/main/inpainting_lama_2025jan.onnx"
    const val DEFAULT_MODEL_SIZE_BYTES: Long = 92_591_623L
    const val DEFAULT_MODEL_SHA256: String =
        "7df918ac3921d3daf0aae1d219776cf0dc4e4935f035af81841b40adcf74fdf2"

    private const val PREFS_NAME = "inkora_lama_model_prefs"
    private const val KEY_MODEL_NAME = "model_name"
    private const val KEY_MODEL_SOURCE = "model_source"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 6
    private const val BUFFER_BYTES = 32 * 1024
    private const val MIN_VALID_ONNX_BYTES = 1024L

    private val sha256Regex = Regex("""^[0-9a-fA-F]{64}$""")

    fun getModelFile(context: Context): File =
        File(File(context.filesDir, MODEL_DIR_NAME), MODEL_FILE_NAME)

    fun evaluateModelStatus(file: File, isDownloading: Boolean): LamaModelStatus {
        if (isDownloading) return LamaModelStatus.DOWNLOADING
        return if (file.isFile && file.length() >= MIN_VALID_ONNX_BYTES) {
            LamaModelStatus.READY
        } else {
            LamaModelStatus.NOT_INSTALLED
        }
    }

    fun getModelInfo(context: Context, isDownloading: Boolean = false): LamaModelInfo {
        val file = getModelFile(context)
        val status = evaluateModelStatus(file, isDownloading)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_MODEL_NAME, DEFAULT_MODEL_NAME) ?: DEFAULT_MODEL_NAME
        val source = prefs.getString(KEY_MODEL_SOURCE, DEFAULT_MODEL_SOURCE) ?: DEFAULT_MODEL_SOURCE
        return LamaModelInfo(
            status = status,
            modelName = name,
            sourceLabel = source,
            fileSizeBytes = if (status == LamaModelStatus.READY) file.length() else 0L,
            filePath = file.absolutePath
        )
    }

    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return "-"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        }
    }

    /** Menghitung SHA-256 (hex lowercase) secara streaming agar hemat RAM untuk file ~88 MB. */
    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file), BUFFER_BYTES).use { input ->
            val buf = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyFileSha256(file: File, expectedHex: String?): Boolean {
        if (!file.isFile) return false
        val expected = expectedHex?.trim().orEmpty()
        if (expected.isEmpty()) return true
        if (!sha256Regex.matches(expected)) return false
        return computeFileSha256(file).equals(expected, ignoreCase = true)
    }

    /**
     * Pemeriksaan cepat struktur protobuf `onnx.ModelProto` minimal:
     * menolak halaman HTML error / JSON / ZIP kosong yang tidak sengaja terunduh.
     */
    fun isLikelyOnnxHeader(header: ByteArray): Boolean {
        if (header.size < 16) return false
        val prefix = String(header, 0, minOf(header.size, 32), Charsets.US_ASCII).trimStart()
        if (prefix.startsWith("<!DOCTYPE", ignoreCase = true) ||
            prefix.startsWith("<html", ignoreCase = true) ||
            prefix.startsWith("{") ||
            prefix.startsWith("version https://git-lfs.github.com")
        ) {
            return false
        }
        // Field pertama ModelProto biasanya ir_version (tag 0x08 varint) atau producer_name (0x12) atau graph (0x3A)
        val firstTag = header[0].toInt() and 0xFF
        val wireType = firstTag and 0x07
        val fieldNumber = firstTag ushr 3
        return fieldNumber in 1..20 && (wireType == 0 || wireType == 2)
    }

    fun hasValidOnnxHeader(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_VALID_ONNX_BYTES) return false
        return runCatching {
            val head = ByteArray(64)
            FileInputStream(file).use { input ->
                val read = input.read(head)
                if (read < 16) return@runCatching false
                isLikelyOnnxHeader(head.copyOf(read))
            }
        }.getOrDefault(false)
    }

    /**
     * Mengunduh model LaMa ONNX secara streaming ke `filesDir/models/lama_inpaint.onnx.tmp`,
     * memverifikasi SHA-256 & header ONNX, lalu melakukan rename atomik.
     */
    suspend fun downloadModel(
        context: Context,
        url: String = DEFAULT_MODEL_URL,
        expectedSha256: String? = DEFAULT_MODEL_SHA256,
        expectedSizeBytes: Long = DEFAULT_MODEL_SIZE_BYTES,
        modelName: String = DEFAULT_MODEL_NAME,
        sourceLabel: String = DEFAULT_MODEL_SOURCE,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, MODEL_DIR_NAME).apply { mkdirs() }
        val target = File(dir, MODEL_FILE_NAME)
        val tmp = File(dir, MODEL_TMP_NAME)
        if (tmp.exists()) tmp.delete()

        runCatching {
            val conn = openFollowingRedirects(url)
            try {
                if (conn.responseCode !in 200..299) {
                    error("Server mengembalikan HTTP ${conn.responseCode}.")
                }
                val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: expectedSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastPct = -1

                BufferedInputStream(conn.inputStream, BUFFER_BYTES).use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(BUFFER_BYTES)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            downloaded += read
                            val pct = if (contentLength > 0L) {
                                ((downloaded * 100L) / contentLength).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct, downloaded, contentLength)
                            }
                        }
                        output.flush()
                    }
                }

                coroutineContext.ensureActive()
                if (tmp.length() < MIN_VALID_ONNX_BYTES || !hasValidOnnxHeader(tmp)) {
                    error("Berkas yang diunduh bukan model ONNX yang valid.")
                }

                val expected = expectedSha256?.trim().orEmpty()
                if (expected.isNotEmpty()) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expected, ignoreCase = true)) {
                        error("Verifikasi SHA-256 gagal. Berkas model rusak atau tidak sesuai.")
                    }
                }

                // Tutup sesi lama bila sedang aktif sebelum mengganti file
                LamaInpaintEngine.release()
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }

                saveModelMetadata(context, modelName, sourceLabel)
                onProgress(100, target.length(), target.length())
                target
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            if (tmp.exists()) tmp.delete()
        }
    }

    /**
     * Mengimpor berkas `.onnx` lokal melalui SAF (`Uri`), menyalinnya ke `filesDir/models/`,
     * dan melakukan uji muat singkat dengan `LamaInpaintEngine.validateModelFile`.
     */
    suspend fun importLocalModel(
        context: Context,
        uri: Uri,
        displayName: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, MODEL_DIR_NAME).apply { mkdirs() }
        val target = File(dir, MODEL_FILE_NAME)
        val tmp = File(dir, MODEL_TMP_NAME)
        if (tmp.exists()) tmp.delete()

        runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Gagal membuka berkas model lokal.")
            input.use { stream ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = stream.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            }

            if (tmp.length() < MIN_VALID_ONNX_BYTES || !hasValidOnnxHeader(tmp)) {
                error("Berkas lokal bukan format model .onnx yang valid.")
            }

            // Uji muat singkat ONNX Runtime untuk memastikan tensor image/mask cocok
            LamaInpaintEngine.validateModelFile(tmp).getOrThrow()

            LamaInpaintEngine.release()
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }

            val cleanName = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: "Model LaMa Lokal"
            saveModelMetadata(context, cleanName, "Impor lokal (.onnx)")
            target
        }.onFailure {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** Menghapus model AI offline dan membebaskan sesi ONNX Runtime dari RAM. */
    fun deleteModel(context: Context): Boolean {
        LamaInpaintEngine.release()
        val file = getModelFile(context)
        val tmp = File(File(context.filesDir, MODEL_DIR_NAME), MODEL_TMP_NAME)
        if (tmp.exists()) tmp.delete()
        val deleted = !file.exists() || file.delete()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_MODEL_NAME)
            .remove(KEY_MODEL_SOURCE)
            .apply()
        return deleted
    }

    private fun saveModelMetadata(context: Context, name: String, source: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODEL_NAME, name)
            .putString(KEY_MODEL_SOURCE, source)
            .apply()
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(MAX_REDIRECTS) {
            val url = URL(currentUrl)
            require(url.protocol.equals("https", ignoreCase = true)) {
                "Unduhan model hanya mengizinkan HTTPS."
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Inkora-Mobile-Updater")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Redirect tanpa header Location.")
                currentUrl = URL(url, loc).toString()
            } else {
                return conn
            }
        }
        error("Terlalu banyak redirect saat mengunduh model.")
    }
}
