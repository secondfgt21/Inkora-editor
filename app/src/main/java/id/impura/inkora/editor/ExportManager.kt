package id.impura.inkora.editor

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import id.impura.inkora.ui.editor.PanelRenderer
import id.impura.inkora.ui.editor.TextRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/**
 * 5 mode ekspor resmi Inkora Mobile (selaras dengan Inkora Web V5).
 */
enum class ExportMode(
    val labelId: String,
    val extension: String,
    val mimeType: String,
    val fileSuffix: String,
    val supportsQuality: Boolean
) {
    PNG("PNG (Latar + Teks)", "png", "image/png", "", false),
    JPEG("JPEG (Latar + Teks)", "jpg", "image/jpeg", "", true),
    WEBP("WebP (Latar + Teks)", "webp", "image/webp", "", true),
    PNG_TEXT_ONLY("PNG Teks Transparan", "png", "image/png", "-teks", false),
    PNG_BG_ONLY("PNG Latar Tanpa Teks", "png", "image/png", "-latar", false)
}

/** Helper murni Kotlin untuk penamaan berkas ekspor & perhitungan `inSampleSize` aman OOM. */
object ExportAndDecodeSafety {

    /** Batas lunak ARGB_8888 di RAM HP (~16 MP = ~64 MB per bitmap aktif) agar bebas OOM. */
    const val SOFT_SAFE_BITMAP_PIXELS: Long = 16_000_000L

    fun sanitizeFileBase(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("""[\\/:*?"<>|]+"""), "_")
            .replace(Regex("""\s+"""), "-")
            .take(64)
        return cleaned.ifBlank { "Inkora" }
    }

    fun buildExportFileName(
        projectTitle: String,
        pageIndex: Int,
        totalPages: Int,
        mode: ExportMode
    ): String {
        val base = sanitizeFileBase(projectTitle)
        val pageTag = if (totalPages > 1) String.format("-%02d", pageIndex + 1) else ""
        return "$base$pageTag${mode.fileSuffix}.${mode.extension}"
    }

    /**
     * Menghitung `inSampleSize` pangkat 2 terkecil agar dimensi hasil decode berada di bawah
     * [maxPixels] (43 MP) & [maxSide] (32.767 px), serta menghormati [targetPixels] (~16 MP)
     * agar gambar strip webtoon super tinggi tidak memicu `OutOfMemoryError`.
     */
    fun computeSafeInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        targetPixels: Long = SOFT_SAFE_BITMAP_PIXELS,
        maxSide: Int = ArchitectureContracts.MAX_PAGE_DIMENSION
    ): Int {
        if (rawWidth <= 0 || rawHeight <= 0) return 1
        var sample = 1
        while (true) {
            val sw = (rawWidth / sample).coerceAtLeast(1)
            val sh = (rawHeight / sample).coerceAtLeast(1)
            val pixels = sw.toLong() * sh.toLong()
            if (pixels <= targetPixels && sw <= maxSide && sh <= maxSide) break
            sample *= 2
            if (sample >= 64) break
        }
        return sample
    }
}

data class SafeDecodeResult(
    val bitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
    val downsampledFactor: Int
)

/**
 * Pengelola ekspor resolusi penuh 5 mode (`MediaStore` API 29+, fallback `CreateDocument` API 26–28),
 * Sharesheet (`FileProvider`), decode gambar aman OOM, dan pembersihan cache yatim.
 */
object ExportManager {

    private const val SHARE_DIR = "inkora_share"
    private const val UPDATE_KEEP_MS = 24L * 60L * 60L * 1000L

    /**
     * Bersihkan seluruh folder sementara di `cacheDir` saat aplikasi mulai (tidak menyentuh `filesDir`).
     * Berkas di `inkora_update/` yang usianya belum 24 jam dipertahankan agar APK yang sedang diunduh/dipasang tidak hilang.
     */
    fun cleanupOrphanCaches(cacheDir: File, nowMs: Long = System.currentTimeMillis()) {
        listOf("inkora_pages", "inkora_undo", SHARE_DIR, "inkora_project_tmp").forEach { sub ->
            runCatching {
                val dir = File(cacheDir, sub)
                if (dir.exists()) dir.deleteRecursively()
            }
        }
        runCatching {
            val updateDir = File(cacheDir, AppUpdater.UPDATE_CACHE_DIR)
            if (updateDir.isDirectory) {
                updateDir.listFiles()?.forEach { file ->
                    if (nowMs - file.lastModified() > UPDATE_KEEP_MS) {
                        file.deleteRecursively()
                    }
                }
            }
        }
    }

    /** Decode `Uri` gambar dengan cek `inJustDecodeBounds`, batas memori aman, dan tangkapan OOM. */
    suspend fun decodeUriSafely(context: Context, uri: Uri): Result<SafeDecodeResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                val rawW = bounds.outWidth
                val rawH = bounds.outHeight
                if (rawW <= 0 || rawH <= 0) error("Berkas bukan gambar yang valid.")

                var sample = ExportAndDecodeSafety.computeSafeInSampleSize(rawW, rawH)
                var decoded: Bitmap? = null
                while (sample <= 64 && decoded == null) {
                    try {
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                            inMutable = true
                        }
                        val raw = context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, opts)
                        } ?: error("Gagal mendekode gambar.")
                        decoded = if (raw.config == Bitmap.Config.ARGB_8888 && raw.isMutable) {
                            raw
                        } else {
                            raw.copy(Bitmap.Config.ARGB_8888, true).also { raw.recycle() }
                        }
                    } catch (_: OutOfMemoryError) {
                        System.gc()
                        sample *= 2
                    }
                }
                val finalBmp = decoded ?: error("Memori tidak cukup untuk membuka gambar sebesar ini.")
                SafeDecodeResult(finalBmp, rawW, rawH, sample)
            }
        }

    /**
     * Komposit 1 halaman pada **resolusi penuh** sesuai [mode] (termasuk [PanelLayer] di bawah [TextLayer]
     * dan `LayerBlendMode` via `PorterDuff.Mode` yang aman pada API 26–35).
     * Mengembalikan `(bitmap, shouldRecycleAfterUse)` — untuk `PNG_BG_ONLY`, langsung memakai
     * `baseBitmap` tanpa salinan tambahan (`shouldRecycleAfterUse = false`).
     */
    suspend fun compositePage(
        baseBitmap: Bitmap,
        layers: List<TextLayer>,
        mode: ExportMode,
        textRenderer: TextRenderer,
        panels: List<PanelLayer> = emptyList()
    ): Pair<Bitmap, Boolean> {
        coroutineContext.ensureActive()
        if (mode == ExportMode.PNG_BG_ONLY) {
            return baseBitmap to false
        }
        val out = Bitmap.createBitmap(baseBitmap.width, baseBitmap.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            if (mode == ExportMode.JPEG) {
                canvas.drawColor(Color.WHITE)
            }
            if (mode != ExportMode.PNG_TEXT_ONLY) {
                canvas.drawBitmap(baseBitmap, 0f, 0f, null)
            }
            val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (panel in panels) {
                coroutineContext.ensureActive()
                if (!panel.visible) continue
                val renderedPanel = withContext(Dispatchers.Default) {
                    PanelRenderer.renderPanel(panel)
                } ?: continue
                try {
                    canvas.save()
                    canvas.translate(panel.x.toFloat(), panel.y.toFloat())
                    val dst = RectF(
                        renderedPanel.left,
                        renderedPanel.top,
                        renderedPanel.left + renderedPanel.width,
                        renderedPanel.top + renderedPanel.height
                    )
                    canvas.drawBitmap(renderedPanel.bitmap, null, dst, panelPaint)
                    canvas.restore()
                } finally {
                    if (!renderedPanel.bitmap.isRecycled) renderedPanel.bitmap.recycle()
                }
            }

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (layer in layers) {
                coroutineContext.ensureActive()
                if (!layer.visible || layer.text.isEmpty()) continue
                val rendered = withContext(Dispatchers.Default) {
                    textRenderer.renderLayer(layer)
                } ?: continue
                try {
                    paint.alpha = ((layer.opacity.coerceIn(0, 100) * 255) / 100).coerceIn(0, 255)
                    paint.xfermode = if (layer.blendMode == LayerBlendMode.NORMAL) {
                        null
                    } else {
                        PorterDuffXfermode(layer.blendMode.toPorterDuffMode())
                    }
                    canvas.save()
                    canvas.translate(layer.x.toFloat(), layer.y.toFloat())
                    if (layer.angle != 0f) canvas.rotate(layer.angle)
                    val dst = RectF(
                        rendered.left,
                        rendered.top,
                        rendered.left + rendered.width,
                        rendered.top + rendered.height
                    )
                    canvas.drawBitmap(rendered.bitmap, null, dst, paint)
                    canvas.restore()
                } finally {
                    paint.xfermode = null
                    if (!rendered.bitmap.isRecycled) rendered.bitmap.recycle()
                }
            }
            return out to true
        } catch (t: Throwable) {
            if (!out.isRecycled) out.recycle()
            throw t
        }
    }

    fun compressBitmap(bitmap: Bitmap, mode: ExportMode, quality: Int, out: OutputStream): Boolean {
        val q = quality.coerceIn(50, 100)
        val format = when (mode) {
            ExportMode.PNG, ExportMode.PNG_TEXT_ONLY, ExportMode.PNG_BG_ONLY -> Bitmap.CompressFormat.PNG
            ExportMode.JPEG -> Bitmap.CompressFormat.JPEG
            ExportMode.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
        }
        return bitmap.compress(format, if (mode.supportsQuality) q else 100, out)
    }

    /** Simpan ke Galeri (`Pictures/Inkora`) via `MediaStore` (API 29+ tanpa izin penyimpanan). */
    suspend fun saveToMediaStore(
        context: Context,
        bitmap: Bitmap,
        fileName: String,
        mode: ExportMode,
        quality: Int
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, mode.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Inkora")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Gagal membuat entri MediaStore di Galeri.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    if (!compressBitmap(bitmap, mode, quality, out)) {
                        error("Gagal mengompresi gambar ($fileName).")
                    }
                } ?: error("Tidak dapat membuka output stream MediaStore.")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        }
    }

    /** Simpan ke `Uri` tujuan (`CreateDocument` — dipakai pada API 26–28 atau pilihan pengguna). */
    suspend fun writeToDocumentUri(
        context: Context,
        uri: Uri,
        bitmap: Bitmap,
        mode: ExportMode,
        quality: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                if (!compressBitmap(bitmap, mode, quality, out)) {
                    error("Gagal menulis gambar ke berkas tujuan.")
                }
            } ?: error("Tidak dapat membuka berkas tujuan.")
        }
    }

    /** Tulis hasil ekspor ke `cacheDir/inkora_share/` dan bangun `Intent` Sharesheet Android. */
    suspend fun createShareIntent(
        context: Context,
        bitmap: Bitmap,
        fileName: String,
        mode: ExportMode,
        quality: Int
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val shareDir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
            val outFile = File(shareDir, fileName)
            FileOutputStream(outFile).use { out ->
                if (!compressBitmap(bitmap, mode, quality, out)) {
                    error("Gagal menyiapkan berkas untuk dibagikan.")
                }
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mode.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(sendIntent, "Bagikan hasil Inkora")
        }
    }
}
