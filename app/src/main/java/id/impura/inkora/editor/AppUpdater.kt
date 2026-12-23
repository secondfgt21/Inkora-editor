package id.impura.inkora.editor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import id.impura.inkora.BuildConfig
import id.impura.inkora.nativebridge.NativeJsonParser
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
import kotlin.coroutines.coroutineContext

data class RemoteVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String,
    val notes: String,
    val updatedAt: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: RemoteVersionInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object Skipped : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Modul **Cek & Update Otomatis** (In-App Updater) dari GitHub Releases (`latest-build`).
 *
 * - Memakai `HttpURLConnection` bawaan Android (tanpa dependensi tambahan) dan `NativeJsonParser`.
 * - Verifikasi integritas **SHA-256** wajib lulus sebelum meluncurkan installer sistem via `FileProvider`.
 * - Editor tetap 100% offline; koneksi internet hanya digunakan saat pengecekan/unduhan update.
 */
object AppUpdater {

    const val VERSION_JSON_URL: String =
        "https://github.com/secondfgt21/Inkora-editor/releases/download/latest-build/version.json"
    const val UPDATE_CACHE_DIR: String = "inkora_update"
    const val UPDATE_APK_FILENAME: String = "inkora-update.apk"

    private const val PREFS_NAME = "inkora_updater_prefs"
    private const val KEY_SKIPPED_CODE = "skipped_version_code"
    private const val CHECK_TIMEOUT_MS = 6_000
    private const val DOWNLOAD_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 5

    private val sha256Regex = Regex("""^[0-9a-fA-F]{64}$""")

    /** Mem-parsing dan memvalidasi isi `version.json` secara ketat. */
    fun parseVersionJson(rawJson: String): Result<RemoteVersionInfo> = runCatching {
        val obj = NativeJsonParser.parseObject(rawJson)
        val versionCode = (obj["versionCode"] as? Number)?.toInt()
            ?: error("versionCode tidak ditemukan.")
        if (versionCode <= 0) error("versionCode tidak valid.")

        val versionName = (obj["versionName"] as? String)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: error("versionName kosong.")

        val apkUrl = (obj["apkUrl"] as? String)?.trim()
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: error("apkUrl wajib menggunakan HTTPS.")

        val apkSize = (obj["apkSize"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L

        val sha256 = (obj["sha256"] as? String)?.trim()?.lowercase()
            ?.takeIf { sha256Regex.matches(it) }
            ?: error("Checksum sha256 tidak valid.")

        val notes = (obj["notes"] as? String)?.trim().orEmpty()
        val updatedAt = (obj["updatedAt"] as? String)?.trim().orEmpty()

        RemoteVersionInfo(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            apkSize = apkSize,
            sha256 = sha256,
            notes = notes,
            updatedAt = updatedAt
        )
    }

    /** Membandingkan versi remote dengan versi terpasang serta status "Lewati versi ini". */
    fun evaluateUpdate(
        remote: RemoteVersionInfo,
        currentVersionCode: Int,
        skippedVersionCode: Int,
        ignoreSkipped: Boolean
    ): UpdateCheckResult {
        if (remote.versionCode <= currentVersionCode) {
            return UpdateCheckResult.UpToDate
        }
        if (!ignoreSkipped && remote.versionCode == skippedVersionCode) {
            return UpdateCheckResult.Skipped
        }
        return UpdateCheckResult.Available(remote)
    }

    /** Menghitung hash SHA-256 (hex huruf kecil) dari berkas secara streaming. */
    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file), 16 * 1024).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyFileSha256(file: File, expectedHex: String): Boolean {
        if (!file.isFile || !sha256Regex.matches(expectedHex.trim())) return false
        return computeFileSha256(file).equals(expectedHex.trim(), ignoreCase = true)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "-"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format("%.2f MB", mb) else "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }

    fun getSkippedVersionCode(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_SKIPPED_CODE, 0)

    fun skipVersion(context: Context, versionCode: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SKIPPED_CODE, versionCode)
            .apply()
    }

    /**
     * Mengecek versi terbaru dari GitHub Releases di `Dispatchers.IO`.
     * Mengikuti redirect HTTPS (GitHub Releases -> CDN) dengan timeout singkat (~6 detik).
     */
    suspend fun checkForUpdate(
        context: Context,
        manual: Boolean
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val raw = runCatching {
            openFollowingRedirects(VERSION_JSON_URL, CHECK_TIMEOUT_MS).useConnection { conn ->
                if (conn.responseCode !in 200..299) {
                    error("HTTP ${conn.responseCode}")
                }
                conn.inputStream.bufferedReader().use { it.readText() }
            }
        }.getOrElse {
            return@withContext UpdateCheckResult.Error("Gagal terhubung ke server update.")
        }

        val info = parseVersionJson(raw).getOrElse {
            return@withContext UpdateCheckResult.Error("Metadata update tidak valid.")
        }
        evaluateUpdate(
            remote = info,
            currentVersionCode = BuildConfig.VERSION_CODE,
            skippedVersionCode = getSkippedVersionCode(context),
            ignoreSkipped = manual
        )
    }

    /**
     * Mengunduh APK ke `cacheDir/inkora_update/inkora-update.apk` dengan progres `0..100%`,
     * mendukung pembatalan coroutine, dan memverifikasi `sha256` sebelum mengembalikan berkas.
     */
    suspend fun downloadAndVerifyApk(
        context: Context,
        info: RemoteVersionInfo,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATE_CACHE_DIR).apply { mkdirs() }
        val partFile = File(dir, "$UPDATE_APK_FILENAME.part")
        val targetFile = File(dir, UPDATE_APK_FILENAME)

        runCatching {
            if (partFile.exists()) partFile.delete()
            openFollowingRedirects(info.apkUrl, DOWNLOAD_TIMEOUT_MS).useConnection { conn ->
                if (conn.responseCode !in 200..299) {
                    error("Gagal mengunduh APK (HTTP ${conn.responseCode}).")
                }
                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSize
                var downloaded = 0L
                var lastPct = -1

                BufferedInputStream(conn.inputStream, 16 * 1024).use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            coroutineContext.ensureActive()
            if (!verifyFileSha256(partFile, info.sha256)) {
                partFile.delete()
                error("Verifikasi keamanan SHA-256 gagal. Berkas unduhan dihapus demi keamanan.")
            }
            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            onProgress(100)
            targetFile
        }.onFailure {
            runCatching { if (partFile.exists()) partFile.delete() }
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun openFollowingRedirects(startUrl: String, timeoutMs: Int): HttpURLConnection {
        var currentUrl = startUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Inkora-Mobile/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Redirect tanpa tujuan.")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        error("Terlalu banyak redirect saat menghubungi server update.")
    }

    private inline fun <T> HttpURLConnection.useConnection(block: (HttpURLConnection) -> T): T {
        return try {
            block(this)
        } finally {
            disconnect()
        }
    }
}
