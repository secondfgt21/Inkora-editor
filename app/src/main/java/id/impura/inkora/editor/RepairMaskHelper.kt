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
 * Helper matematika *Clone Stamp* (offset sumber -> tujuan & clamp aman terhadap tepi gambar).
 */
object CloneStampMath {
    /**
     * Menghitung koordinat sumber untuk titik sapuan `(targetX, targetY)` berdasarkan titik sumber
     * awal `(srcOriginX, srcOriginY)` dan titik sentuh awal sapuan `(dstOriginX, dstOriginY)`.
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
        clampToBounds: Boolean = true
    ): Pair<Float, Float>? {
        if (imgW <= 0 || imgH <= 0) return null
        val sx = srcOriginX + (targetX - dstOriginX)
        val sy = srcOriginY + (targetY - dstOriginY)
        if (!clampToBounds) {
            if (sx < 0f || sy < 0f || sx >= imgW.toFloat() || sy >= imgH.toFloat()) return null
            return sx to sy
        }
        return sx.coerceIn(0f, (imgW - 1).toFloat()) to sy.coerceIn(0f, (imgH - 1).toFloat())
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
        val w = roi.w.coerceAtMost(maskBitmap.width - roi.x)
        val h = roi.h.coerceAtMost(maskBitmap.height - roi.y)
        if (w <= 0 || h <= 0) return
        val existing = IntArray(w * h)
        maskBitmap.getPixels(existing, 0, w, roi.x, roi.y, w, h)
        val count = min(w * h, maskRgba.size / 4)
        for (i in 0 until count) {
            val alpha = maskRgba[i * 4 + 3].toInt() and 0xFF
            if (alpha > 60) {
                existing[i] = RepairMaskHelper.MASK_COLOR_ARGB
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
     * Menerapkan sapuan **Clone Stamp** dari `sourceSnapshot` ke `baseBitmap` sepanjang `points`.
     * Menggunakan stempel lingkaran ber-alpha dengan jarak langkah `max(2f, radius * 0.3f)`.
     */
    fun paintCloneStroke(
        baseBitmap: Bitmap,
        sourceSnapshot: Bitmap,
        points: List<Pair<Float, Float>>,
        srcOriginX: Float,
        srcOriginY: Float,
        settings: BrushSettings
    ) {
        if (points.isEmpty()) return
        val radius = (settings.size / 2f).coerceAtLeast(1.5f)
        val step = max(2f, radius * 0.3f)
        val dstOrigin = points.first()
        val canvas = Canvas(baseBitmap)
        val alpha = ((settings.opacity.coerceIn(1, 100) * 255) / 100).coerceIn(1, 255)
        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.alpha = alpha
        }
        val clipPath = Path()
        val srcRect = Rect()
        val dstRect = RectF()

        fun stampAt(tx: Float, ty: Float) {
            val mapped = CloneStampMath.mapSourcePoint(
                targetX = tx,
                targetY = ty,
                dstOriginX = dstOrigin.first,
                dstOriginY = dstOrigin.second,
                srcOriginX = srcOriginX,
                srcOriginY = srcOriginY,
                imgW = sourceSnapshot.width,
                imgH = sourceSnapshot.height,
                clampToBounds = false
            ) ?: return
            val sx = mapped.first
            val sy = mapped.second
            val rInt = ceil(radius).toInt()
            val sLeft = (sx.roundToInt() - rInt).coerceIn(0, sourceSnapshot.width - 1)
            val sTop = (sy.roundToInt() - rInt).coerceIn(0, sourceSnapshot.height - 1)
            val sRight = (sx.roundToInt() + rInt).coerceIn(sLeft + 1, sourceSnapshot.width)
            val sBottom = (sy.roundToInt() + rInt).coerceIn(sTop + 1, sourceSnapshot.height)
            val dxOff = sLeft - sx
            val dyOff = sTop - sy
            srcRect.set(sLeft, sTop, sRight, sBottom)
            dstRect.set(
                tx + dxOff,
                ty + dyOff,
                tx + dxOff + (sRight - sLeft),
                ty + dyOff + (sBottom - sTop)
            )
            canvas.save()
            clipPath.reset()
            clipPath.addCircle(tx, ty, radius, Path.Direction.CW)
            canvas.clipPath(clipPath)
            canvas.drawBitmap(sourceSnapshot, srcRect, dstRect, stampPaint)
            canvas.restore()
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
