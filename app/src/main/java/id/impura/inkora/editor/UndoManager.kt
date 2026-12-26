package id.impura.inkora.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import id.impura.inkora.nativebridge.RoiRectDto
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Antarmuka serialisasi patch ROI raster secara lossless ke berkas sementara di `cacheDir`.
 * Dipisahkan agar unit test JVM murni dapat memverifikasi lossless byte-exact tanpa emulator Android.
 */
interface RasterPatchStorage<T> {
    fun widthOf(image: T): Int
    fun heightOf(image: T): Int
    fun saveRoiPatch(image: T, roi: RoiPatch, file: File)
    fun applyRoiPatch(image: T, roi: RoiPatch, file: File)
}

/** Implementasi Android: simpan potongan ROI `Bitmap` sebagai PNG lossless di `cacheDir`. */
object BitmapPngPatchStorage : RasterPatchStorage<Bitmap> {
    override fun widthOf(image: Bitmap): Int = image.width
    override fun heightOf(image: Bitmap): Int = image.height

    override fun saveRoiPatch(image: Bitmap, roi: RoiPatch, file: File) {
        val crop = Bitmap.createBitmap(image, roi.roiX, roi.roiY, roi.width, roi.height)
        try {
            FileOutputStream(file).use { out ->
                crop.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            crop.recycle()
        }
    }

    override fun applyRoiPatch(image: Bitmap, roi: RoiPatch, file: File) {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val patch = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return
        try {
            val w = patch.width.coerceAtMost(image.width - roi.roiX)
            val h = patch.height.coerceAtMost(image.height - roi.roiY)
            if (w <= 0 || h <= 0) return
            val pixels = IntArray(w * h)
            patch.getPixels(pixels, 0, w, 0, 0, w, h)
            image.setPixels(pixels, 0, w, roi.roiX, roi.roiY, w, h)
        } finally {
            patch.recycle()
        }
    }
}

/**
 * Satu entri riwayat Undo/Redo per halaman.
 *
 * Jika operasi mengubah piksel latar (`roi != null`), berkas `beforePatchFile` dan `afterPatchFile`
 * menyimpan potongan ROI lossless sebelum & sesudah operasi di `cacheDir` (hemat RAM & bebas OOM).
 */
data class UndoEntry(
    val id: String = UUID.randomUUID().toString(),
    val coalesceKey: String?,
    val timestampMs: Long,
    val beforeLayers: List<TextLayer>,
    val beforeSelectedId: String?,
    val afterLayers: List<TextLayer>,
    val afterSelectedId: String?,
    val roi: RoiPatch?,
    val beforePatchFile: File?,
    val afterPatchFile: File?,
    val beforePanels: List<PanelLayer> = emptyList(),
    val beforeSelectedPanelId: String? = null,
    val afterPanels: List<PanelLayer> = emptyList(),
    val afterSelectedPanelId: String? = null
) {
    fun deleteTempFiles() {
        beforePatchFile?.let { runCatching { if (it.exists()) it.delete() } }
        afterPatchFile?.let { runCatching { if (it.exists()) it.delete() } }
    }
}

data class UndoApplyResult(
    val layers: List<TextLayer>,
    val selectedLayerId: String?,
    val rasterChanged: Boolean,
    val panels: List<PanelLayer> = emptyList(),
    val selectedPanelId: String? = null
)

/**
 * Pengelola Undo/Redo per halaman:
 * - Maksimum [maxSteps] langkah (default 40, selaras `ArchitectureContracts.MAX_UNDO_STEPS`).
 * - *Coalescing* dalam jendela [coalesceWindowMs] (`700 ms`) untuk drag/slider beruntun.
 * - Patch ROI di-clamp aman ke `0..width`, `0..height` dan berkas sementara dibersihkan saat dipangkas.
 */
class UndoManager<T>(
    private val cacheDir: File,
    private val storage: RasterPatchStorage<T>,
    private val maxSteps: Int = ArchitectureContracts.MAX_UNDO_STEPS,
    private val coalesceWindowMs: Long = 700L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val undoStack = ArrayDeque<UndoEntry>()
    private val redoStack = ArrayDeque<UndoEntry>()

    init {
        cacheDir.mkdirs()
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    /** Menjamin koordinat ROI berada dalam batas gambar `[0..imgW, 0..imgH]`. */
    fun clampRoi(roi: RoiRectDto, imgW: Int, imgH: Int): RoiPatch? {
        if (imgW <= 0 || imgH <= 0) return null
        val x0 = roi.x.coerceIn(0, imgW)
        val y0 = roi.y.coerceIn(0, imgH)
        val x1 = (roi.x + roi.w).coerceIn(x0, imgW)
        val y1 = (roi.y + roi.h).coerceIn(y0, imgH)
        val w = x1 - x0
        val h = y1 - y0
        return if (w > 0 && h > 0) RoiPatch(x0, y0, w, h) else null
    }

    /**
     * Mencatat perubahan layer saja (tanpa mutasi piksel latar) dengan dukungan coalescing `700 ms`.
     */
    fun recordLayerChange(
        beforeLayers: List<TextLayer>,
        beforeSelectedId: String?,
        afterLayers: List<TextLayer>,
        afterSelectedId: String?,
        coalesceKey: String? = null,
        beforePanels: List<PanelLayer> = emptyList(),
        beforeSelectedPanelId: String? = null,
        afterPanels: List<PanelLayer> = beforePanels,
        afterSelectedPanelId: String? = beforeSelectedPanelId
    ) {
        val now = clockMs()
        clearRedo()
        val last = undoStack.lastOrNull()
        if (coalesceKey != null &&
            last != null &&
            last.roi == null &&
            last.coalesceKey == coalesceKey &&
            (now - last.timestampMs) <= coalesceWindowMs
        ) {
            undoStack.removeLast()
            undoStack.addLast(
                last.copy(
                    timestampMs = now,
                    afterLayers = afterLayers,
                    afterSelectedId = afterSelectedId,
                    afterPanels = afterPanels,
                    afterSelectedPanelId = afterSelectedPanelId
                )
            )
            return
        }
        undoStack.addLast(
            UndoEntry(
                coalesceKey = coalesceKey,
                timestampMs = now,
                beforeLayers = beforeLayers,
                beforeSelectedId = beforeSelectedId,
                afterLayers = afterLayers,
                afterSelectedId = afterSelectedId,
                roi = null,
                beforePatchFile = null,
                afterPatchFile = null,
                beforePanels = beforePanels,
                beforeSelectedPanelId = beforeSelectedPanelId,
                afterPanels = afterPanels,
                afterSelectedPanelId = afterSelectedPanelId
            )
        )
        pruneIfNeeded()
    }

    /**
     * Menyimpan snapshot ROI sebelum mutasi raster ke file sementara di `cacheDir`.
     * Panggil [commitRasterChange] tepat sesudah mutasi selesai.
     */
    fun captureBeforeRaster(image: T, rawRoi: RoiRectDto): Pair<RoiPatch, File>? {
        val clamped = clampRoi(rawRoi, storage.widthOf(image), storage.heightOf(image)) ?: return null
        val beforeFile = File(cacheDir, "undo_b_${UUID.randomUUID()}.patch")
        storage.saveRoiPatch(image, clamped, beforeFile)
        return clamped to beforeFile
    }

    /** Menyelesaikan pencatatan operasi yang memutasi raster + opsional layer teks/panel. */
    fun commitRasterChange(
        imageAfter: T,
        capturedBefore: Pair<RoiPatch, File>,
        beforeLayers: List<TextLayer>,
        beforeSelectedId: String?,
        afterLayers: List<TextLayer>,
        afterSelectedId: String?,
        beforePanels: List<PanelLayer> = emptyList(),
        beforeSelectedPanelId: String? = null,
        afterPanels: List<PanelLayer> = beforePanels,
        afterSelectedPanelId: String? = beforeSelectedPanelId
    ) {
        val (roi, beforeFile) = capturedBefore
        val afterFile = File(cacheDir, "undo_a_${UUID.randomUUID()}.patch")
        storage.saveRoiPatch(imageAfter, roi, afterFile)
        clearRedo()
        undoStack.addLast(
            UndoEntry(
                coalesceKey = null,
                timestampMs = clockMs(),
                beforeLayers = beforeLayers,
                beforeSelectedId = beforeSelectedId,
                afterLayers = afterLayers,
                afterSelectedId = afterSelectedId,
                roi = roi,
                beforePatchFile = beforeFile,
                afterPatchFile = afterFile,
                beforePanels = beforePanels,
                beforeSelectedPanelId = beforeSelectedPanelId,
                afterPanels = afterPanels,
                afterSelectedPanelId = afterSelectedPanelId
            )
        )
        pruneIfNeeded()
    }

    fun undo(image: T): UndoApplyResult? {
        val entry = undoStack.removeLastOrNull() ?: return null
        val rasterChanged = entry.roi != null && entry.beforePatchFile != null
        if (rasterChanged) {
            storage.applyRoiPatch(image, entry.roi!!, entry.beforePatchFile!!)
        }
        redoStack.addLast(entry)
        return UndoApplyResult(
            layers = entry.beforeLayers,
            selectedLayerId = entry.beforeSelectedId,
            rasterChanged = rasterChanged,
            panels = entry.beforePanels,
            selectedPanelId = entry.beforeSelectedPanelId
        )
    }

    fun redo(image: T): UndoApplyResult? {
        val entry = redoStack.removeLastOrNull() ?: return null
        val rasterChanged = entry.roi != null && entry.afterPatchFile != null
        if (rasterChanged) {
            storage.applyRoiPatch(image, entry.roi!!, entry.afterPatchFile!!)
        }
        undoStack.addLast(entry)
        return UndoApplyResult(
            layers = entry.afterLayers,
            selectedLayerId = entry.afterSelectedId,
            rasterChanged = rasterChanged,
            panels = entry.afterPanels,
            selectedPanelId = entry.afterSelectedPanelId
        )
    }

    fun clear() {
        while (undoStack.isNotEmpty()) undoStack.removeFirst().deleteTempFiles()
        clearRedo()
    }

    private fun clearRedo() {
        while (redoStack.isNotEmpty()) redoStack.removeFirst().deleteTempFiles()
    }

    private fun pruneIfNeeded() {
        while (undoStack.size > maxSteps) {
            undoStack.removeFirst().deleteTempFiles()
        }
    }
}
