package id.impura.inkora.editor

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import id.impura.inkora.nativebridge.RoiRectDto
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Kotak batas coretan mentah pada koordinat gambar asli (sebelum margin 100 px). */
data class HarvestBox(
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double
) {
    fun merge(other: HarvestBox): HarvestBox = HarvestBox(
        minX = min(minX, other.minX),
        minY = min(minY, other.minY),
        maxX = max(maxX, other.maxX),
        maxY = max(maxY, other.maxY)
    )
}

sealed interface HarvestRoiResult {
    data class Valid(val roi: RoiRectDto) : HarvestRoiResult
    data object Empty : HarvestRoiResult
    data class TooLarge(val pixels: Long, val maxPixels: Int) : HarvestRoiResult
}

/**
 * Helper murni Kotlin (dapat diuji di JVM tanpa Android) untuk:
 * 1. Kalkulasi ROI `harvest()` Smart Repair (`margin = 100 px`, batas `1.900.000 px`).
 * 2. Offset & clamp *Clone Stamp*.
 * 3. Ekstraksi grid warna 11×11 untuk *Pipet* (*Loupe*).
 */
object RepairMaskHelper {
    const val MASK_COLOR_ARGB: Int = 0xAAFF345E.toInt()
    const val DEFAULT_HARVEST_MARGIN_PX: Int = ArchitectureContracts.REPAIR_CONTEXT_MARGIN_PX // 100
    const val DEFAULT_MAX_HARVEST_PIXELS: Int = ArchitectureContracts.MAX_REPAIR_ROI_PIXELS // 1_900_000
    const val LOUPE_GRID_SIZE: Int = 11
    const val LOUPE_HALF: Int = 5

    /**
     * Port `harvest()` dari `repair-ui.js` baris 53–56:
     * perluas bounding box dengan `margin` (100 px), clamp ke `0..pageW`, `0..pageH`,
     * lalu tolak jika luas melebihi `1.900.000 px` (1,9 MP).
     */
    fun computeHarvestRoi(
        box: HarvestBox?,
        pageW: Int,
        pageH: Int,
        margin: Int = DEFAULT_HARVEST_MARGIN_PX,
        maxPixels: Int = DEFAULT_MAX_HARVEST_PIXELS
    ): HarvestRoiResult {
        if (box == null || pageW <= 0 || pageH <= 0) return HarvestRoiResult.Empty
        if (box.maxX <= box.minX || box.maxY <= box.minY) return HarvestRoiResult.Empty

        val x = max(0, floor(box.minX - margin).toInt()).coerceAtMost(pageW)
        val y = max(0, floor(box.minY - margin).toInt()).coerceAtMost(pageH)
        val right = min(pageW, ceil(box.maxX + margin).toInt()).coerceAtLeast(x)
        val bottom = min(pageH, ceil(box.maxY + margin).toInt()).coerceAtLeast(y)
        val w = right - x
        val h = bottom - y
        if (w < 1 || h < 1) return HarvestRoiResult.Empty

        val pixels = w.toLong() * h.toLong()
        if (pixels > maxPixels.toLong()) {
            return HarvestRoiResult.TooLarge(pixels, maxPixels)
        }
        return HarvestRoiResult.Valid(RoiRectDto(x, y, w, h))
    }

    /** Menghitung kotak batas sapuan poliline + radius kuas, di-clamp ke `0..pageW`, `0..pageH`. */
    fun strokeBoundingBox(
        points: List<Pair<Float, Float>>,
        radiusPx: Float,
        pageW: Int,
        pageH: Int
    ): HarvestBox? {
        if (points.isEmpty() || pageW <= 0 || pageH <= 0) return null
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for ((px, py) in points) {
            minX = min(minX, px.toDouble() - radiusPx)
            minY = min(minY, py.toDouble() - radiusPx)
            maxX = max(maxX, px.toDouble() + radiusPx)
            maxY = max(maxY, py.toDouble() + radiusPx)
        }
        val cMinX = minX.coerceIn(0.0, pageW.toDouble())
        val cMinY = minY.coerceIn(0.0, pageH.toDouble())
        val cMaxX = maxX.coerceIn(cMinX, pageW.toDouble())
        val cMaxY = maxY.coerceIn(cMinY, pageH.toDouble())
        if (cMaxX <= cMinX || cMaxY <= cMinY) return null
        return HarvestBox(cMinX, cMinY, cMaxX, cMaxY)
    }

    /** Menghitung `RoiRectDto` kotor dari sapuan kuas manual (termasuk padding kelembutan/blur). */
    fun strokeDirtyRoi(
        points: List<Pair<Float, Float>>,
        radiusPx: Float,
        extraPadPx: Int,
        pageW: Int,
        pageH: Int
    ): RoiRectDto? {
        val box = strokeBoundingBox(points, radiusPx + extraPadPx, pageW, pageH) ?: return null
        val x0 = floor(box.minX).toInt().coerceIn(0, pageW)
        val y0 = floor(box.minY).toInt().coerceIn(0, pageH)
        val x1 = ceil(box.maxX).toInt().coerceIn(x0, pageW)
        val y1 = ceil(box.maxY).toInt().coerceIn(y0, pageH)
        val w = x1 - x0
        val h = y1 - y0
        return if (w > 0 && h > 0) RoiRectDto(x0, y0, w, h) else null
    }
}

/**
 * Helper matematika *Clone Stamp* (offset sumber -> tujuan, mode `Aligned`/`Fixed`,
 * transformasi `Flip H`, `Flip V`, `Rotate 0°/90°/180°/270°`, & clamp aman terhadap tepi gambar).
 */
object CloneStampMath {

    /**
     * Menentukan titik jangkar tujuan (`anchorDst`) untuk sapuan baru:
     * - **Aligned (`aligned = true`)**: mempertahankan jangkar sapuan pertama (`existingAnchor ?: strokeStart`)
     *   sehingga offset sumber ↔ tujuan tetap terkunci lintas beberapa sapuan.
     * - **Fixed (`aligned = false`)**: setiap sapuan baru me-reset jangkar ke `strokeStart` sehingga
     *   awal tiap sapuan selalu mulai menyalin dari `srcOrigin` yang sama.
     */
    fun resolveAnchorDst(
        aligned: Boolean,
        existingAnchor: Pair<Float, Float>?,
        strokeStart: Pair<Float, Float>
    ): Pair<Float, Float> = if (aligned && existingAnchor != null) existingAnchor else strokeStart

    /**
     * Menghitung koordinat sumber `(sx, sy)` untuk titik tujuan `(targetX, targetY)` berdasarkan
     * titik sumber awal `(srcOriginX, srcOriginY)`, titik jangkar tujuan `(dstOriginX, dstOriginY)`,
     * serta transformasi sumber (`flipH`, `flipV`, `rotationDeg` searah jarum jam `0/90/180/270`).
     * Nilai dikembalikan dalam batas aman `[0..imgW-1, 0..imgH-1]`, atau `null` bila di luar gambar.
     */
    fun mapSourcePoint(
        targetX: Float,
        targetY: Float,
        dstOriginX: Float,
        dstOriginY: Float,
        srcOriginX: Float,
        srcOriginY: Float,
        imgW: Int,
        imgH: Int,
        clampToBounds: Boolean = true,
        flipH: Boolean = false,
        flipV: Boolean = false,
        rotationDeg: Int = 0
    ): Pair<Float, Float>? {
        if (imgW <= 0 || imgH <= 0) return null
        val dx = targetX - dstOriginX
        val dy = targetY - dstOriginY

        // Inversi rotasi searah jarum jam pada koordinat gambar (+X kanan, +Y bawah)
        val rot = TextEffectLimits.normalizeRotation90(rotationDeg)
        val (u1, v1) = when (rot) {
            90 -> dy to -dx
            180 -> -dx to -dy
            270 -> -dy to dx
            else -> dx to dy
        }
        val u = if (flipH) -u1 else u1
        val v = if (flipV) -v1 else v1

        val sx = srcOriginX + u
        val sy = srcOriginY + v
        if (!clampToBounds) {
            if (sx < 0f || sy < 0f || sx >= imgW.toFloat() || sy >= imgH.toFloat()) return null
            return sx to sy
        }
        return sx.coerceIn(0f, (imgW - 1).toFloat()) to sy.coerceIn(0f, (imgH - 1).toFloat())
    }

    /** Faktor alpha radial (`0f..1f`) untuk tepi kuas kloning ber-feather (`0..100%`). */
    fun radialFeatherAlpha(dist: Float, radius: Float, featherPct: Int): Float {
        if (radius <= 0f || dist >= radius) return 0f
        val f = TextEffectLimits.clampFeatherPct(featherPct) / 100f
        if (f <= 0.001f) return 1f
        val innerR = radius * (1f - f * 0.88f)
        if (dist <= innerR) return 1f
        val t = ((radius - dist) / (radius - innerR).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/** Hasil sampel loupe 11×11 piksel (`colors.js` `sampleCanvas`). */
data class LoupeSample(
    val centerX: Int,
    val centerY: Int,
    val centerArgb: Int,
    val hex: String,
    /** 121 warna ARGB (`11 × 11`, baris demi baris). Piksel di luar gambar bernilai `0` (transparan). */
    val gridArgb: IntArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LoupeSample) return false
        return centerX == other.centerX &&
            centerY == other.centerY &&
            centerArgb == other.centerArgb &&
            hex == other.hex &&
            gridArgb.contentEquals(other.gridArgb)
    }

    override fun hashCode(): Int {
        var r = centerX
        r = 31 * r + centerY
        r = 31 * r + centerArgb
        r = 31 * r + hex.hashCode()
        r = 31 * r + gridArgb.contentHashCode()
        return r
    }
}

object LoupeSampler {
    /**
     * Mengekstrak grid warna 11×11 di sekitar `(centerX, centerY)` secara aman di dekat tepi gambar
     * tanpa pernah melempar `IndexOutOfBoundsException`.
     */
    fun sample11x11(
        width: Int,
        height: Int,
        centerX: Int,
        centerY: Int,
        pixelAt: (Int, Int) -> Int
    ): LoupeSample? {
        if (width <= 0 || height <= 0) return null
        val cx = centerX.coerceIn(0, width - 1)
        val cy = centerY.coerceIn(0, height - 1)
        val grid = IntArray(RepairMaskHelper.LOUPE_GRID_SIZE * RepairMaskHelper.LOUPE_GRID_SIZE)
        var idx = 0
        for (dy in -RepairMaskHelper.LOUPE_HALF..RepairMaskHelper.LOUPE_HALF) {
            val py = cy + dy
            for (dx in -RepairMaskHelper.LOUPE_HALF..RepairMaskHelper.LOUPE_HALF) {
                val px = cx + dx
                grid[idx++] = if (px in 0 until width && py in 0 until height) {
                    pixelAt(px, py)
                } else {
                    0
                }
            }
        }
        val centerArgb = grid[60] // indeks (5 * 11 + 5) = 60
        val hex = String.format("#%06X", centerArgb and 0x00FFFFFF)
        return LoupeSample(cx, cy, centerArgb, hex, grid)
    }

    fun sampleBitmap11x11(bitmap: Bitmap, centerX: Int, centerY: Int): LoupeSample? =
        sample11x11(bitmap.width, bitmap.height, centerX, centerY) { x, y ->
            bitmap.getPixel(x, y)
        }
}

/**
 * Snapshot ROI sebelum-repair untuk fitur instan **Tahan untuk lihat awal** (*hold-to-peek*).
 */
data class LastRepairSnapshot(
    val roi: RoiRectDto,
    val beforeBitmap: Bitmap
) {
    fun recycle() {
        if (!beforeBitmap.isRecycled) beforeBitmap.recycle()
    }
}

/**
 * Pengelola buffer mask coretan (`#FF345E`) pada resolusi gambar asli + operasi cat/kloning ke `baseBitmap`.
 */
object CanvasPaintOps {

    /** Menggambar satu sapuan poliline ke `maskBitmap` memakai warna `#FF345E` semi-transparan. */
    fun drawMaskStroke(maskBitmap: Bitmap, points: List<Pair<Float, Float>>, brushSizePx: Float) {
        if (points.isEmpty()) return
        val canvas = Canvas(maskBitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = RepairMaskHelper.MASK_COLOR_ARGB
            style = Paint.Style.STROKE
            strokeWidth = brushSizePx.coerceAtLeast(2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            // SRC memastikan warna mask tidak menumpuk terlalu pekat saat sapuan saling menindih
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
        }
        if (points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(points[0].first, points[0].second, (brushSizePx / 2f).coerceAtLeast(1f), paint)
        } else {
            val path = Path().apply {
                moveTo(points[0].first, points[0].second)
                for (i in 1 until points.size) lineTo(points[i].first, points[i].second)
            }
            canvas.drawPath(path, paint)
        }
    }

    /** Menggambar kotak seleksi ke `maskBitmap`. */
    fun drawMaskRect(maskBitmap: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float) {
        val left = min(x0, x1).coerceIn(0f, maskBitmap.width.toFloat())
        val top = min(y0, y1).coerceIn(0f, maskBitmap.height.toFloat())
        val right = max(x0, x1).coerceIn(left, maskBitmap.width.toFloat())
        val bottom = max(y0, y1).coerceIn(top, maskBitmap.height.toFloat())
        if (right <= left || bottom <= top) return
        val canvas = Canvas(maskBitmap)
        val paint = Paint().apply {
            color = RepairMaskHelper.MASK_COLOR_ARGB
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
        }
        canvas.drawRect(left, top, right, bottom, paint)
    }

    /** Menyalin hasil `extractAutoInk` (`Straight RGBA8` pada `roi`) ke `maskBitmap` warna `#FF345E`. */
    fun overlayAutoInkMask(maskBitmap: Bitmap, roi: RoiRectDto, maskRgba: ByteArray) {
        applyRoiMaskRgba(maskBitmap, roi, maskRgba, replaceExistingInRoi = false)
    }

    /**
     * Menerapkan buffer masker `Straight RGBA8` (dari `Auto Ink`, `Kunci Warna`, atau morfologi `-1/+1/+2`)
     * ke `maskBitmap` pada `roi`. Bila [replaceExistingInRoi] = `true`, piksel `alpha == 0` ikut
     * dihapus di dalam `roi` sehingga operasi `erode` (`-1`) benar-benar mengecilkan masker.
     */
    fun applyRoiMaskRgba(
        maskBitmap: Bitmap,
        roi: RoiRectDto,
        maskRgba: ByteArray,
        replaceExistingInRoi: Boolean
    ) {
        val w = roi.w.coerceAtMost(maskBitmap.width - roi.x)
        val h = roi.h.coerceAtMost(maskBitmap.height - roi.y)
        if (w <= 0 || h <= 0) return
        val existing = IntArray(w * h)
        if (!replaceExistingInRoi) {
            maskBitmap.getPixels(existing, 0, w, roi.x, roi.y, w, h)
        }
        val baseMaskAlpha = (RepairMaskHelper.MASK_COLOR_ARGB ushr 24) and 0xFF
        val maskRgb = RepairMaskHelper.MASK_COLOR_ARGB and 0x00FFFFFF
        val count = min(w * h, maskRgba.size / 4)
        for (i in 0 until count) {
            val alpha = maskRgba[i * 4 + 3].toInt() and 0xFF
            if (replaceExistingInRoi) {
                if (alpha > 8) {
                    val outA = ((alpha * baseMaskAlpha) / 255).coerceIn(24, baseMaskAlpha)
                    existing[i] = (outA shl 24) or maskRgb
                } else {
                    existing[i] = 0
                }
            } else if (alpha > 24) {
                val outA = ((alpha * baseMaskAlpha) / 255).coerceIn(32, baseMaskAlpha)
                val prevA = (existing[i] ushr 24) and 0xFF
                existing[i] = (max(prevA, outA) shl 24) or maskRgb
            }
        }
        maskBitmap.setPixels(existing, 0, w, roi.x, roi.y, w, h)
    }

    /** Menggambar sapuan kuas cat solid dengan ukuran, opasitas, dan kelembutan ke `baseBitmap`. */
    fun paintSolidStroke(
        baseBitmap: Bitmap,
        points: List<Pair<Float, Float>>,
        settings: BrushSettings
    ) {
        if (points.isEmpty()) return
        val canvas = Canvas(baseBitmap)
        val alpha = ((settings.opacity.coerceIn(1, 100) * 255) / 100).coerceIn(1, 255)
        val baseRgb = settings.colorArgb and 0x00FFFFFF
        val blurRadius = (settings.size * (settings.softness.coerceIn(0, 100) / 100f) * 0.35f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (alpha shl 24) or baseRgb
            style = Paint.Style.STROKE
            strokeWidth = settings.size.toFloat().coerceAtLeast(2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            if (blurRadius >= 0.8f) {
                maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
            }
        }
        if (points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(points[0].first, points[0].second, (settings.size / 2f).coerceAtLeast(1f), paint)
        } else {
            val path = Path().apply {
                moveTo(points[0].first, points[0].second)
                for (i in 1 until points.size) lineTo(points[i].first, points[i].second)
            }
            canvas.drawPath(path, paint)
        }
    }

    /**
     * Menerapkan sapuan **Clone Stamp** dari `sourceSnapshot` ke `baseBitmap` sepanjang `points`
     * lengkap dengan radial **Feather (`0..100%`)**, mode **`Aligned | Fixed`** (`anchorDst`),
     * serta transformasi sumber (**Flip H**, **Flip V**, **Putar `0°/90°/180°/270°`**) bebas jahitan (*seam-free*).
     */
    fun paintCloneStroke(
        baseBitmap: Bitmap,
        sourceSnapshot: Bitmap,
        points: List<Pair<Float, Float>>,
        srcOriginX: Float,
        srcOriginY: Float,
        settings: BrushSettings,
        anchorDst: Pair<Float, Float>? = null
    ) {
        if (points.isEmpty()) return
        val radius = (settings.size / 2f).coerceAtLeast(1.5f)
        val step = max(1.5f, radius * 0.28f)
        val dstOrigin = anchorDst ?: points.first()
        val strokeAlpha = (settings.opacity.coerceIn(1, 100) / 100f)
        val featherPct = settings.feather
        val flipH = settings.cloneFlipH
        val flipV = settings.cloneFlipV
        val rotDeg = settings.cloneRotationDeg
        val imgW = baseBitmap.width
        val imgH = baseBitmap.height
        val srcW = sourceSnapshot.width
        val srcH = sourceSnapshot.height
        if (imgW <= 0 || imgH <= 0 || srcW <= 0 || srcH <= 0) return

        fun sampleBilinearArgb(sx: Float, sy: Float): Int {
            val x0 = floor(sx).toInt().coerceIn(0, srcW - 1)
            val y0 = floor(sy).toInt().coerceIn(0, srcH - 1)
            val x1 = (x0 + 1).coerceAtMost(srcW - 1)
            val y1 = (y0 + 1).coerceAtMost(srcH - 1)
            val fx = (sx - x0).coerceIn(0f, 1f)
            val fy = (sy - y0).coerceIn(0f, 1f)

            val c00 = sourceSnapshot.getPixel(x0, y0)
            val c10 = sourceSnapshot.getPixel(x1, y0)
            val c01 = sourceSnapshot.getPixel(x0, y1)
            val c11 = sourceSnapshot.getPixel(x1, y1)

            val w00 = (1f - fx) * (1f - fy)
            val w10 = fx * (1f - fy)
            val w01 = (1f - fx) * fy
            val w11 = fx * fy

            val r = (((c00 ushr 16) and 0xFF) * w00 + ((c10 ushr 16) and 0xFF) * w10 +
                ((c01 ushr 16) and 0xFF) * w01 + ((c11 ushr 16) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
            val g = (((c00 ushr 8) and 0xFF) * w00 + ((c10 ushr 8) and 0xFF) * w10 +
                ((c01 ushr 8) and 0xFF) * w01 + ((c11 ushr 8) and 0xFF) * w11).roundToInt().coerceIn(0, 255)
            val b = ((c00 and 0xFF) * w00 + (c10 and 0xFF) * w10 +
                (c01 and 0xFF) * w01 + (c11 and 0xFF) * w11).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        fun stampAt(tx: Float, ty: Float) {
            val rCeil = ceil(radius).toInt()
            val xStart = (tx.roundToInt() - rCeil).coerceAtLeast(0)
            val yStart = (ty.roundToInt() - rCeil).coerceAtLeast(0)
            val xEnd = (tx.roundToInt() + rCeil).coerceAtMost(imgW - 1)
            val yEnd = (ty.roundToInt() + rCeil).coerceAtMost(imgH - 1)
            if (xStart > xEnd || yStart > yEnd) return

            val pw = xEnd - xStart + 1
            val ph = yEnd - yStart + 1
            val patch = IntArray(pw * ph)
            baseBitmap.getPixels(patch, 0, pw, xStart, yStart, pw, ph)

            for (py in yStart..yEnd) {
                val rowOff = (py - yStart) * pw
                val dy = py + 0.5f - ty
                for (px in xStart..xEnd) {
                    val dx = px + 0.5f - tx
                    val dist = hypot(dx, dy)
                    if (dist >= radius) continue
                    val featherA = CloneStampMath.radialFeatherAlpha(dist, radius, featherPct) * strokeAlpha
                    if (featherA <= 0.004f) continue

                    val mapped = CloneStampMath.mapSourcePoint(
                        targetX = px + 0.5f,
                        targetY = py + 0.5f,
                        dstOriginX = dstOrigin.first,
                        dstOriginY = dstOrigin.second,
                        srcOriginX = srcOriginX,
                        srcOriginY = srcOriginY,
                        imgW = srcW,
                        imgH = srcH,
                        clampToBounds = false,
                        flipH = flipH,
                        flipV = flipV,
                        rotationDeg = rotDeg
                    ) ?: continue

                    val srcArgb = sampleBilinearArgb(mapped.first, mapped.second)
                    val dstArgb = patch[rowOff + (px - xStart)]
                    val invA = 1f - featherA
                    val outR = (((srcArgb ushr 16) and 0xFF) * featherA + ((dstArgb ushr 16) and 0xFF) * invA).roundToInt().coerceIn(0, 255)
                    val outG = (((srcArgb ushr 8) and 0xFF) * featherA + ((dstArgb ushr 8) and 0xFF) * invA).roundToInt().coerceIn(0, 255)
                    val outB = ((srcArgb and 0xFF) * featherA + (dstArgb and 0xFF) * invA).roundToInt().coerceIn(0, 255)
                    patch[rowOff + (px - xStart)] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }
            baseBitmap.setPixels(patch, 0, pw, xStart, yStart, pw, ph)
        }

        stampAt(points[0].first, points[0].second)
        for (i in 1 until points.size) {
            val (x0, y0) = points[i - 1]
            val (x1, y1) = points[i]
            val dist = hypot(x1 - x0, y1 - y0)
            val steps = max(1, ceil(dist / step).toInt())
            for (s in 1..steps) {
                val t = s.toFloat() / steps.toFloat()
                stampAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)
            }
        }
    }

    /**
     * Membuat `Bitmap` lingkaran semi-transparan (**Ghost Preview**) dari sampel sumber pada `(cursorX, cursorY)`
     * lengkap dengan transformasi Flip/Putar & Feather agar pengguna melihat tepat piksel yang akan ditempel.
     */
    fun buildCloneGhostBitmap(
        sourceBitmap: Bitmap,
        cursorX: Float,
        cursorY: Float,
        dstOriginX: Float,
        dstOriginY: Float,
        srcOriginX: Float,
        srcOriginY: Float,
        settings: BrushSettings
    ): Bitmap? {
        val diam = settings.size.coerceIn(4, 220)
        val radius = diam / 2f
        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height
        if (srcW <= 0 || srcH <= 0) return null
        val out = IntArray(diam * diam)
        val previewBaseAlpha = (settings.opacity.coerceIn(20, 100) / 100f) * 0.78f
        for (ly in 0 until diam) {
            val dy = ly + 0.5f - radius
            for (lx in 0 until diam) {
                val dx = lx + 0.5f - radius
                val dist = hypot(dx, dy)
                if (dist >= radius) continue
                val a = (CloneStampMath.radialFeatherAlpha(dist, radius, settings.feather) * previewBaseAlpha * 255f)
                    .roundToInt().coerceIn(0, 235)
                if (a <= 2) continue
                val mapped = CloneStampMath.mapSourcePoint(
                    targetX = cursorX + dx,
                    targetY = cursorY + dy,
                    dstOriginX = dstOriginX,
                    dstOriginY = dstOriginY,
                    srcOriginX = srcOriginX,
                    srcOriginY = srcOriginY,
                    imgW = srcW,
                    imgH = srcH,
                    clampToBounds = false,
                    flipH = settings.cloneFlipH,
                    flipV = settings.cloneFlipV,
                    rotationDeg = settings.cloneRotationDeg
                ) ?: continue
                val sx = mapped.first.roundToInt().coerceIn(0, srcW - 1)
                val sy = mapped.second.roundToInt().coerceIn(0, srcH - 1)
                val c = sourceBitmap.getPixel(sx, sy)
                out[ly * diam + lx] = (a shl 24) or (c and 0x00FFFFFF)
            }
        }
        return Bitmap.createBitmap(out, diam, diam, Bitmap.Config.ARGB_8888)
    }

    /** Membuat potongan `Bitmap` bersih dari `roi` pada `source` (untuk *hold-to-peek*). */
    fun copyRoiBitmap(source: Bitmap, roi: RoiRectDto): Bitmap {
        val x = roi.x.coerceIn(0, source.width - 1)
        val y = roi.y.coerceIn(0, source.height - 1)
        val w = roi.w.coerceIn(1, source.width - x)
        val h = roi.h.coerceIn(1, source.height - y)
        return Bitmap.createBitmap(source, x, y, w, h)
    }

    /** Menghapus seluruh piksel `maskBitmap` menjadi transparan. */
    fun clearMask(maskBitmap: Bitmap) {
        maskBitmap.eraseColor(Color.TRANSPARENT)
    }
}
