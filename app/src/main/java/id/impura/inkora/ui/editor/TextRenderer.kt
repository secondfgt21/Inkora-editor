package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextPaint
import id.impura.inkora.editor.AndroidTextMeasurer
import id.impura.inkora.editor.InkoraFontManager
import id.impura.inkora.editor.OpticalLayoutResult
import id.impura.inkora.editor.TextAlignMode
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.editor.TypesetEngine
import id.impura.inkora.engine.ImageEngine
import id.impura.inkora.engine.PremultipliedRgbaBuffer
import id.impura.inkora.nativebridge.EngineResult
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Hasil render satu [TextLayer] dalam koordinat lokal terhadap titik tengah `(layer.x, layer.y)`.
 */
data class RenderedTextBitmap(
    val bitmap: Bitmap,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val contentHeight: Double
)

/**
 * Merender [TextLayer] ke `Bitmap` (`ARGB_8888` premultiplied) lengkap dengan gradasi, stroke + gradasi,
 * bayangan, serta memanggil `ImageEngine.planWarp` & `warpPremultiplied` ketika lengkung atau
 * perspektif 4 sudut aktif.
 */
class TextRenderer(
    private val fontManager: InkoraFontManager,
    private val engine: ImageEngine
) {
    private val measurer = AndroidTextMeasurer(fontManager)

    private fun applyCaps(layer: TextLayer): TextLayer =
        if (layer.allCaps) {
            layer.copy(
                text = layer.text.uppercase(),
                rows = layer.rows?.map { it.uppercase() }
            )
        } else {
            layer
        }

    fun measureLayout(layer: TextLayer): OpticalLayoutResult = TypesetEngine.layout(applyCaps(layer), measurer)

    /** Hitung kotak `Warp.box(l, h)` dan 4 titik sudut lokal `Warp.corners(l, h)`. */
    fun warpBoxSize(layer: TextLayer, contentHeight: Double): Pair<Double, Double> {
        val stroke = if (layer.stroke) layer.strokeSize.toDouble() else 0.0
        val pad = 3.0 + stroke + layer.size * 0.12
        val fctr = TypesetEngine.warpFactor(layer.warp, layer.bend)
        return (layer.w + pad * 2.0) to ((contentHeight + pad * 2.0) * fctr)
    }

    fun warpCornersLocal(layer: TextLayer, contentHeight: Double): List<Pair<Float, Float>> {
        val (bw, bh) = warpBoxSize(layer, contentHeight)
        val q = layer.quad ?: TextLayer.defaultQuad()
        return (0 until 4).map { i ->
            (q[i * 2] * bw).toFloat() to (q[i * 2 + 1] * bh).toFloat()
        }
    }

    /** Merender [layer] (termasuk `Warp` Rust bila aktif) di luar main thread. */
    suspend fun renderLayer(layer: TextLayer): RenderedTextBitmap? {
        if (!layer.visible || layer.text.isEmpty()) return null
        val effective = applyCaps(layer)
        val opt = TypesetEngine.layout(effective, measurer)
        val strokePx = if (effective.stroke) effective.strokeSize.toDouble() else 0.0

        if (layer.hasWarpOrQuad) {
            val planRes = engine.planWarp(
                width = layer.w,
                contentHeight = opt.height,
                size = layer.size.toDouble(),
                strokeSize = strokePx,
                kind = layer.warp,
                bend = layer.bend.toDouble(),
                quad = layer.quad
            )
            if (planRes is EngineResult.Success) {
                val plan = planRes.data
                val srcBmp = Bitmap.createBitmap(plan.srcW, plan.srcH, Bitmap.Config.ARGB_8888)
                try {
                    val c = Canvas(srcBmp)
                    c.translate(plan.srcW / 2f, plan.srcH / 2f)
                    c.scale(
                        (plan.srcW / plan.boxW).toFloat(),
                        (plan.srcH / plan.boxH).toFloat()
                    )
                    drawPlainTextCentered(c, layer, opt, includeShadow = false)

                    val premulSrc = PremultipliedRgbaBuffer.fromBitmapDirect(srcBmp)
                    val warpRes = engine.warpPremultiplied(
                        source = premulSrc,
                        plan = plan,
                        width = layer.w,
                        contentHeight = opt.height,
                        size = layer.size.toDouble(),
                        strokeSize = strokePx,
                        kind = layer.warp,
                        bend = layer.bend.toDouble(),
                        quad = layer.quad
                    )
                    if (warpRes is EngineResult.Success) {
                        val out = warpRes.data
                        return RenderedTextBitmap(
                            bitmap = out.buffer.toBitmap(),
                            left = out.meta.left.toFloat(),
                            top = out.meta.top.toFloat(),
                            width = out.meta.width.toFloat(),
                            height = out.meta.height.toFloat(),
                            contentHeight = opt.height
                        )
                    }
                } finally {
                    srcBmp.recycle()
                }
            }
        }

        // Render non-warp langsung ke Bitmap premultiplied
        val shadowPad = if (layer.shadow) {
            ceil(layer.shadowBlur + max(abs(layer.shadowX), abs(layer.shadowY)) + 4f).toDouble()
        } else {
            0.0
        }
        val pad = 4.0 + strokePx + layer.size * 0.14 + shadowPad
        val w = max(2, ceil(layer.w + pad * 2.0).toInt()).coerceAtMost(4096)
        val h = max(2, ceil(opt.height + pad * 2.0).toInt()).coerceAtMost(4096)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(w / 2f, h / 2f)
        drawPlainTextCentered(c, layer, opt, includeShadow = layer.shadow)
        return RenderedTextBitmap(
            bitmap = bmp,
            left = -w / 2f,
            top = -h / 2f,
            width = w.toFloat(),
            height = h.toFloat(),
            contentHeight = opt.height
        )
    }

    private fun drawPlainTextCentered(
        canvas: Canvas,
        layer: TextLayer,
        opt: OpticalLayoutResult,
        includeShadow: Boolean
    ) {
        val tf = fontManager.resolveTypeface(layer.fontFamily, layer.bold, layer.italic)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = tf
            textSize = layer.size.toFloat().coerceAtLeast(1f)
            letterSpacing = if (layer.tracking == 0) 0f else layer.tracking / 100f
            isUnderlineText = layer.underline
            textAlign = when (layer.align) {
                TextAlignMode.LEFT -> Paint.Align.LEFT
                TextAlignMode.CENTER -> Paint.Align.CENTER
                TextAlignMode.RIGHT -> Paint.Align.RIGHT
            }
        }

        val startY = (-opt.height / 2.0 + opt.asc).toFloat()
        val anchorX = when (layer.align) {
            TextAlignMode.LEFT -> (-layer.w / 2.0).toFloat()
            TextAlignMode.CENTER -> 0f
            TextAlignMode.RIGHT -> (layer.w / 2.0).toFloat()
        }

        fun makeRamp(fromArgb: Int, toArgb: Int, deg: Float): Shader {
            val rad = Math.toRadians(deg.toDouble())
            val cosA = cos(rad)
            val sinA = sin(rad)
            val halfSpan = ((layer.w * abs(cosA) + opt.height * abs(sinA)) * 0.5).toFloat().coerceAtLeast(1f)
            return LinearGradient(
                (-halfSpan * cosA).toFloat(),
                (-halfSpan * sinA).toFloat(),
                (halfSpan * cosA).toFloat(),
                (halfSpan * sinA).toFloat(),
                fromArgb,
                toArgb,
                Shader.TileMode.CLAMP
            )
        }

        // 1. Stroke di bawah fill (dengan bayangan bila stroke aktif)
        if (layer.stroke && layer.strokeSize > 0) {
            val strokePaint = TextPaint(paint).apply {
                style = Paint.Style.STROKE
                strokeWidth = layer.strokeSize * 2f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                if (layer.strokeGradient) {
                    shader = makeRamp(layer.strokeColorArgb, layer.strokeGradientToArgb, layer.strokeGradientAngle)
                } else {
                    color = layer.strokeColorArgb
                }
                if (includeShadow) {
                    setShadowLayer(layer.shadowBlur, layer.shadowX, layer.shadowY, layer.shadowColorArgb)
                }
            }
            opt.lines.forEachIndexed { idx, line ->
                if (line.isNotEmpty()) {
                    val y = startY + (idx * opt.step).toFloat()
                    canvas.drawText(line, anchorX, y, strokePaint)
                }
            }
        }

        // 2. Fill utama
        val fillPaint = TextPaint(paint).apply {
            style = Paint.Style.FILL
            if (layer.gradient) {
                shader = makeRamp(layer.colorArgb, layer.gradientToArgb, layer.gradientAngle)
            } else {
                color = layer.colorArgb
            }
            if (includeShadow && (!layer.stroke || layer.strokeSize <= 0)) {
                setShadowLayer(layer.shadowBlur, layer.shadowX, layer.shadowY, layer.shadowColorArgb)
            }
        }
        opt.lines.forEachIndexed { idx, line ->
            if (line.isNotEmpty()) {
                val y = startY + (idx * opt.step).toFloat()
                canvas.drawText(line, anchorX, y, fillPaint)
            }
        }
    }
}
