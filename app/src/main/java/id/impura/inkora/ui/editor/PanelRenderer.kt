package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import id.impura.inkora.editor.PanelCornerStyle
import id.impura.inkora.editor.PanelLayer
import id.impura.inkora.editor.TextEffectLimits
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Hasil render offscreen satu [PanelLayer] berpusat di `(panel.x, panel.y)`.
 * Dirender ke software `Bitmap` (`ARGB_8888`) agar `BlurMaskFilter` Outer Glow identik 100%
 * antara `EditorCanvas` (GPU Compose), Pratinjau Layar Penuh, dan `ExportManager` pada API 26–35.
 */
data class RenderedPanelBitmap(
    val bitmap: Bitmap,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

object PanelRenderer {

    /**
     * Merender [panel] ke [RenderedPanelBitmap] (atau `null` bila `!panel.visible`).
     */
    fun renderPanel(panel: PanelLayer): RenderedPanelBitmap? {
        if (!panel.visible) return null
        val pw = panel.w.coerceIn(16.0, 4096.0).toFloat()
        val ph = panel.h.coerceIn(16.0, 4096.0).toFloat()
        val glowR = TextEffectLimits.clampGlowRadius(panel.glowRadius)
        val borderW = panel.borderWidth.coerceIn(0f, 40f)
        val pad = ceil(max(glowR * 2.2f, 4f) + borderW + 6f)
        val bmpW = max(4, ceil(pw + pad * 2f).toInt()).coerceAtMost(4096)
        val bmpH = max(4, ceil(ph + pad * 2f).toInt()).coerceAtMost(4096)

        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.translate(bmpW / 2f, bmpH / 2f)
        drawPanelCentered(canvas, panel, pw, ph)
        return RenderedPanelBitmap(
            bitmap = bmp,
            left = -bmpW / 2f,
            top = -bmpH / 2f,
            width = bmpW.toFloat(),
            height = bmpH.toFloat()
        )
    }

    /**
     * Menggambar vektor panel sistem transparan berpusat di `(0, 0)` dengan ukuran `(pw, ph)`:
     * 1. Neon Outer Glow (`BlurMaskFilter`)
     * 2. Kaca gradasi 2 warna (`LinearGradient` + `glassOpacity`)
     * 3. Garis horizontal Scanline halus yang ter-clip di dalam bentuk panel
     * 4. Garis tepi (frame) tajam (`RECT`, `ROUNDED`, atau `BEVEL_45` oktagonal)
     */
    fun drawPanelCentered(canvas: Canvas, panel: PanelLayer, pw: Float, ph: Float) {
        val halfW = pw * 0.5f
        val halfH = ph * 0.5f
        val path = buildPanelPath(halfW, halfH, panel.cornerStyle, panel.cornerRadius)

        // 1. Outer Glow di bawah kaca & border
        val glowR = TextEffectLimits.clampGlowRadius(panel.glowRadius)
        val glowOp = TextEffectLimits.clampOpacity(panel.glowOpacity)
        if (glowR >= 0.6f && glowOp > 0) {
            val glowAlpha = ((glowOp * 255) / 100).coerceIn(1, 255)
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(3f, panel.borderWidth.coerceAtLeast(1.5f) * 2.2f)
                strokeJoin = Paint.Join.ROUND
                color = (glowAlpha shl 24) or (panel.glowColorArgb and 0x00FFFFFF)
                maskFilter = BlurMaskFilter(glowR, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawPath(path, glowPaint)
        }

        // 2. Isi kaca bergradasi 2 warna
        val glassOp = TextEffectLimits.clampOpacity(panel.glassOpacity)
        if (glassOp > 0) {
            val glassAlpha = ((glassOp * 255) / 100).coerceIn(1, 255)
            val cTop = (glassAlpha shl 24) or (panel.colorTopArgb and 0x00FFFFFF)
            val cBot = (glassAlpha shl 24) or (panel.colorBottomArgb and 0x00FFFFFF)
            val rad = Math.toRadians(panel.gradientAngle.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val halfSpan = max(1f, (pw * abs(cosA) + ph * abs(sinA)) * 0.5f)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    -halfSpan * cosA,
                    -halfSpan * sinA,
                    halfSpan * cosA,
                    halfSpan * sinA,
                    cTop,
                    cBot,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(path, fillPaint)
        }

        // 3. Scanline horizontal halus di dalam panel
        val scanOp = TextEffectLimits.clampOpacity(panel.scanlineOpacity)
        if (panel.scanlineEnabled && scanOp > 0) {
            val spacing = panel.scanlineSpacing.coerceIn(2, 40).toFloat()
            val scanAlpha = ((scanOp * 255) / 100).coerceIn(1, 255)
            val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = (scanAlpha shl 24) or (panel.borderColorArgb and 0x00FFFFFF)
            }
            canvas.save()
            canvas.clipPath(path)
            var y = -halfH + spacing * 0.5f
            while (y < halfH) {
                canvas.drawLine(-halfW, y, halfW, y, scanPaint)
                y += spacing
            }
            canvas.restore()
        }

        // 4. Garis bingkai (border) tajam
        val borderW = panel.borderWidth.coerceIn(0f, 40f)
        if (borderW > 0.1f) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = borderW
                strokeJoin = if (panel.cornerStyle == PanelCornerStyle.ROUNDED) Paint.Join.ROUND else Paint.Join.MITER
                color = (0xFF shl 24) or (panel.borderColorArgb and 0x00FFFFFF)
            }
            canvas.drawPath(path, borderPaint)
        }
    }

    private fun buildPanelPath(
        halfW: Float,
        halfH: Float,
        style: PanelCornerStyle,
        rawRadius: Float
    ): Path {
        val maxCut = min(halfW, halfH) * 0.7f
        val r = rawRadius.coerceIn(0f, maxCut)
        val path = Path()
        when (style) {
            PanelCornerStyle.RECT -> {
                path.addRect(-halfW, -halfH, halfW, halfH, Path.Direction.CW)
            }
            PanelCornerStyle.ROUNDED -> {
                path.addRoundRect(RectF(-halfW, -halfH, halfW, halfH), r, r, Path.Direction.CW)
            }
            PanelCornerStyle.BEVEL_45 -> {
                val c = r.coerceAtMost(min(halfW, halfH) * 0.45f)
                path.moveTo(-halfW + c, -halfH)
                path.lineTo(halfW - c, -halfH)
                path.lineTo(halfW, -halfH + c)
                path.lineTo(halfW, halfH - c)
                path.lineTo(halfW - c, halfH)
                path.lineTo(-halfW + c, halfH)
                path.lineTo(-halfW, halfH - c)
                path.lineTo(-halfW, -halfH + c)
                path.close()
            }
        }
        return path
    }

    /**
     * Mengambil sampel warna atas & bawah dari area `(cx, cy, w, h)` di `baseBitmap`
     * sebagai warna gradasi awal saat pengguna membuat `+ Panel`.
     */
    fun sampleBackdropGradient(
        bitmap: Bitmap,
        cx: Double,
        cy: Double,
        w: Double,
        h: Double
    ): Pair<Int, Int> {
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            return 0xFF133B70.toInt() to 0xFF091B3A.toInt()
        }
        val left = (cx - w * 0.36).roundToInt().coerceIn(0, bitmap.width - 1)
        val midX = cx.roundToInt().coerceIn(0, bitmap.width - 1)
        val right = (cx + w * 0.36).roundToInt().coerceIn(0, bitmap.width - 1)
        val topY = (cy - h * 0.34).roundToInt().coerceIn(0, bitmap.height - 1)
        val botY = (cy + h * 0.34).roundToInt().coerceIn(0, bitmap.height - 1)

        fun avg3(x0: Int, x1: Int, x2: Int, y: Int): Int {
            val p0 = bitmap.getPixel(x0, y)
            val p1 = bitmap.getPixel(x1, y)
            val p2 = bitmap.getPixel(x2, y)
            val r = (((p0 ushr 16) and 0xFF) + ((p1 ushr 16) and 0xFF) + ((p2 ushr 16) and 0xFF)) / 3
            val g = (((p0 ushr 8) and 0xFF) + ((p1 ushr 8) and 0xFF) + ((p2 ushr 8) and 0xFF)) / 3
            val b = ((p0 and 0xFF) + (p1 and 0xFF) + (p2 and 0xFF)) / 3
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        return avg3(left, midX, right, topY) to avg3(left, midX, right, botY)
    }
}
