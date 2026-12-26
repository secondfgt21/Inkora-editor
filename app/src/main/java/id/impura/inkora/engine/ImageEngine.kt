package id.impura.inkora.engine

import android.graphics.Bitmap
import id.impura.inkora.editor.AlphaFormat
import id.impura.inkora.nativebridge.AutoInkResult
import id.impura.inkora.nativebridge.BatchCleanJob
import id.impura.inkora.nativebridge.BatchCleanResult
import id.impura.inkora.nativebridge.BubbleCleanMode
import id.impura.inkora.nativebridge.DetectAndCleanResult
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.RepairMethod
import id.impura.inkora.nativebridge.RepairRoiResult
import id.impura.inkora.nativebridge.RepairTargetMode
import id.impura.inkora.nativebridge.ScanBalloonsResult
import id.impura.inkora.nativebridge.WarpKind
import id.impura.inkora.nativebridge.WarpOutputMeta
import id.impura.inkora.nativebridge.WarpPlanDto
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Buffer piksel **`Straight RGBA8`** (`[R, G, B, A]` tak-terpremultiplikasi, 4 byte per piksel).
 *
 * Selaras 1:1 dengan `ImageData.data` pada HTML5 Canvas di Inkora Web V5.
 * Dipakai oleh modul `cleaner`, `repair`, `bubbles`, dan `batch`.
 */
class RgbaBuffer(
    val width: Int,
    val height: Int,
    val bytes: ByteArray
) {
    val alphaFormat: AlphaFormat = AlphaFormat.STRAIGHT_RGBA8

    init {
        require(width > 0 && height > 0) { "Dimensi buffer harus positif ($width x $height)" }
        val expected = width.toLong() * height.toLong() * 4L
        require(bytes.size.toLong() == expected) {
            "Panjang byte RGBA (${bytes.size}) tidak cocok dengan $width x $height x 4 ($expected)"
        }
    }

    /** Membungkus isi buffer ke `DirectByteBuffer` agar transfer JNI bebas salinan ganda. */
    fun toDirectByteBuffer(): ByteBuffer {
        val direct = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        direct.put(bytes)
        direct.rewind()
        return direct
    }

    /** Menyalin hasil mutasi `DirectByteBuffer` kembali ke [bytes]. */
    fun copyFromDirectByteBuffer(direct: ByteBuffer) {
        require(direct.capacity() >= bytes.size) { "Kapasitas direct buffer terlalu kecil" }
        direct.rewind()
        direct.get(bytes, 0, bytes.size)
        direct.rewind()
    }

    companion object {
        /**
         * Konversi `IntArray` piksel sRGB non-premultiplied (`0xAARRGGBB` dari `Bitmap.getPixels`)
         * menjadi `ByteArray` `Straight RGBA8` (`[R, G, B, A]`).
         */
        fun argbIntsToStraightRgba(argb: IntArray): ByteArray {
            val out = ByteArray(argb.size * 4)
            var offset = 0
            for (color in argb) {
                out[offset] = ((color ushr 16) and 0xFF).toByte()     // R
                out[offset + 1] = ((color ushr 8) and 0xFF).toByte()  // G
                out[offset + 2] = (color and 0xFF).toByte()           // B
                out[offset + 3] = ((color ushr 24) and 0xFF).toByte() // A
                offset += 4
            }
            return out
        }

        /**
         * Konversi `ByteArray` `Straight RGBA8` kembali ke `IntArray` (`0xAARRGGBB`)
         * untuk ditulis ke `Bitmap.setPixels`.
         */
        fun straightRgbaToArgbInts(rgba: ByteArray): IntArray {
            require(rgba.size % 4 == 0) { "Panjang array RGBA harus kelipatan 4" }
            val pixelCount = rgba.size / 4
            val out = IntArray(pixelCount)
            var offset = 0
            for (i in 0 until pixelCount) {
                val r = rgba[offset].toInt() and 0xFF
                val g = rgba[offset + 1].toInt() and 0xFF
                val b = rgba[offset + 2].toInt() and 0xFF
                val a = rgba[offset + 3].toInt() and 0xFF
                out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                offset += 4
            }
            return out
        }

        fun fromBitmap(bitmap: Bitmap): RgbaBuffer {
            val w = bitmap.width
            val h = bitmap.height
            val argb = IntArray(w * h)
            // Bitmap.getPixels menjamin nilai ARGB non-premultiplied (straight alpha) di Android.
            bitmap.getPixels(argb, 0, w, 0, 0, w, h)
            return RgbaBuffer(w, h, argbIntsToStraightRgba(argb))
        }
    }

    fun toBitmap(): Bitmap {
        val argb = straightRgbaToArgbInts(bytes)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(argb, 0, width, 0, 0, width, height)
        return bmp
    }
}

/**
 * Buffer piksel **`Premultiplied RGBA8`** (`[R, G, B, A]` terpremultiplikasi, `R, G, B <= A`).
 *
 * ## Kontrak Byte Order Android (`Bitmap.Config.ARGB_8888`)
 * Pada Android little-endian (`arm64-v8a`), `Bitmap.copyPixelsToBuffer(direct)` menulis piksel
 * langsung dalam urutan byte `[R, G, B, A]` dengan kanal RGB sudah terpremultiplikasi oleh Alpha.
 * Modul `effects` (`Warp`) membaca & menulis format ini secara langsung sehingga **tidak perlu**
 * konversi straight <-> premultiplied, dan tepi stroke atau gradasi semi-transparan tidak menghitam.
 */
class PremultipliedRgbaBuffer(
    val width: Int,
    val height: Int,
    val directBuffer: ByteBuffer
) {
    val alphaFormat: AlphaFormat = AlphaFormat.PREMULTIPLIED_RGBA8

    init {
        require(width > 0 && height > 0) { "Dimensi buffer harus positif ($width x $height)" }
        require(directBuffer.isDirect) { "PremultipliedRgbaBuffer wajib menggunakan direct ByteBuffer" }
        val expected = width.toLong() * height.toLong() * 4L
        require(directBuffer.capacity().toLong() >= expected) {
            "Kapasitas buffer (${directBuffer.capacity()}) lebih kecil dari $width x $height x 4 ($expected)"
        }
    }

    fun toBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        directBuffer.rewind()
        bmp.copyPixelsFromBuffer(directBuffer)
        directBuffer.rewind()
        return bmp
    }

    companion object {
        /** Alokasi buffer direct kosong siap menerima hasil Warp dari Rust. */
        fun allocate(width: Int, height: Int): PremultipliedRgbaBuffer {
            val size = Math.multiplyExact(Math.multiplyExact(width, height), 4)
            val buf = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
            return PremultipliedRgbaBuffer(width, height, buf)
        }

        /**
         * Menyalin langsung dari `Bitmap` `ARGB_8888` tanpa unpremultiply (zero conversion).
         * Urutan byte memori yang dihasilkan adalah `[R, G, B, A]` premultiplied.
         */
        fun fromBitmapDirect(bitmap: Bitmap): PremultipliedRgbaBuffer {
            val src = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            val holder = allocate(src.width, src.height)
            src.copyPixelsToBuffer(holder.directBuffer)
            holder.directBuffer.rewind()
            if (src !== bitmap) src.recycle()
            return holder
        }

        /**
         * Helper konversi `Straight RGBA8` -> `Premultiplied RGBA8` (`[R, G, B, A]`) untuk
         * uji kontrak JVM dan integrasi lintas format.
         */
        fun premultiplyStraightBytes(straightRgba: ByteArray): ByteArray {
            require(straightRgba.size % 4 == 0) { "Panjang array RGBA harus kelipatan 4" }
            val out = ByteArray(straightRgba.size)
            var i = 0
            while (i < straightRgba.size) {
                val r = straightRgba[i].toInt() and 0xFF
                val g = straightRgba[i + 1].toInt() and 0xFF
                val b = straightRgba[i + 2].toInt() and 0xFF
                val a = straightRgba[i + 3].toInt() and 0xFF
                out[i] = ((r * a + 127) / 255).toByte()
                out[i + 1] = ((g * a + 127) / 255).toByte()
                out[i + 2] = ((b * a + 127) / 255).toByte()
                out[i + 3] = a.toByte()
                i += 4
            }
            return out
        }
    }
}

data class WarpRenderResult(
    val buffer: PremultipliedRgbaBuffer,
    val meta: WarpOutputMeta
)

data class AutoInkMaskOutput(
    val info: AutoInkResult,
    val maskRgbaDirect: ByteBuffer?
)

/**
 * Kontrak abstraksi mesin pemroses gambar Inkora Mobile.
 * Seluruh implementasi wajib berjalan di luar main/UI thread (`Dispatchers.Default`).
 */
interface ImageEngine {
    // Fase 1
    suspend fun getEngineVersion(): EngineResult<String>
    suspend fun invertRgbaBuffer(buffer: RgbaBuffer): EngineResult<RgbaBuffer>
    suspend fun invertPreviewBitmap(source: Bitmap): EngineResult<Bitmap>

    // Fase 2B — Balon, Smart Repair, Auto-Ink, Scan, Warp, Batch Clean
    suspend fun detectAndCleanBubble(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int = 32,
        seal: Int = 0,
        cleanMode: BubbleCleanMode = BubbleCleanMode.STANDARD,
        repairMethod: RepairMethod = RepairMethod.AUTO
    ): EngineResult<DetectAndCleanResult>

    suspend fun repairRoi(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        mode: RepairTargetMode = RepairTargetMode.ALL,
        method: RepairMethod = RepairMethod.AUTO,
        threshold: Float = 42f,
        spread: Int = 0,
        seal: Int = 5,
        refCanvasW: Int = 0
    ): EngineResult<RepairRoiResult>

    suspend fun extractAutoInk(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int = 32,
        seal: Int = 0,
        margin: Int = 100
    ): EngineResult<AutoInkMaskOutput>

    suspend fun scanBalloons(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        boxX: Double,
        boxY: Double,
        boxW: Double,
        boxH: Double,
        tolerance: Int = 32,
        rtl: Boolean = false
    ): EngineResult<ScanBalloonsResult>

    suspend fun planWarp(
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kind: WarpKind,
        bend: Double,
        quad: DoubleArray? = null
    ): EngineResult<WarpPlanDto>

    suspend fun warpPremultiplied(
        source: PremultipliedRgbaBuffer,
        plan: WarpPlanDto,
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kind: WarpKind,
        bend: Double,
        quad: DoubleArray? = null
    ): EngineResult<WarpRenderResult>

    suspend fun batchClean(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        jobs: List<BatchCleanJob>
    ): EngineResult<BatchCleanResult>

    // Engine V2 — Panel Gradasi 2D, Smart+ Multi-Skala/Arah, Auto-Ink Lokal, Color-Key, Morfologi Masker
    suspend fun cleanGradientPanel(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        protectFrame: Boolean = true,
        maxIters: Int = 110
    ): EngineResult<RepairRoiResult>

    suspend fun smartRepairAdvanced(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        mode: RepairTargetMode = RepairTargetMode.ALL,
        threshold: Float = 42f,
        spread: Int = 0,
        seal: Int = 5,
        searchRadius: Int = 48,
        directionAngleDeg: Float? = null,
        featherPx: Int = 3,
        protectFrame: Boolean = false,
        refCanvasW: Int = 0
    ): EngineResult<RepairRoiResult>

    suspend fun extractAutoInkAdaptive(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer? = null,
        roiW: Int,
        roiH: Int,
        windowRadius: Int = 12,
        contrastThreshold: Float = 34f,
        protectFrame: Boolean = true,
        outMaskDirect: ByteBuffer
    ): EngineResult<id.impura.inkora.nativebridge.MaskSelectionResult>

    suspend fun extractColorKeyMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer? = null,
        roiW: Int,
        roiH: Int,
        seedR: Int,
        seedG: Int,
        seedB: Int,
        tolerance: Float = 0.18f,
        edgeFeather: Int = 1,
        expandAa: Boolean = true,
        protectFrame: Boolean = true,
        outMaskDirect: ByteBuffer
    ): EngineResult<id.impura.inkora.nativebridge.MaskSelectionResult>

    suspend fun morphMaskRgba(
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        deltaPx: Int
    ): EngineResult<id.impura.inkora.nativebridge.MaskMorphResult>

    suspend fun extractOutlinedTextMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer? = null,
        roiW: Int,
        roiH: Int,
        brightThresh: Int = 185,
        darkThresh: Int = 85,
        expandPx: Int = 1,
        protectFrame: Boolean = true,
        outMaskDirect: ByteBuffer
    ): EngineResult<id.impura.inkora.nativebridge.MaskSelectionResult>
}
