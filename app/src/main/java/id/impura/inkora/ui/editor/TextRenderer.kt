package id.impura.inkora.ui.editor

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextPaint
import androidx.compose.ui.graphics.BlendMode
import id.impura.inkora.editor.AndroidTextMeasurer
import id.impura.inkora.editor.InkoraFontManager
import id.impura.inkora.editor.LayerBlendMode
import id.impura.inkora.editor.OpticalLayoutResult
import id.impura.inkora.editor.TextAlignMode
import id.impura.inkora.editor.TextEffectLimits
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

fun LayerBlendMode.toComposeBlendMode(): BlendMode = when (this) {
    LayerBlendMode.NORMAL -> BlendMode.SrcOver
    LayerBlendMode.SCREEN -> BlendMode.Screen
    LayerBlendMode.ADD -> BlendMode.Plus
    LayerBlendMode.MULTIPLY -> BlendMode.Multiply
    LayerBlendMode.OVERLAY -> BlendMode.Overlay
}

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
 * Merender [TextLayer] ke `Bitmap` (`ARGB_8888` premultiplied) lengkap dengan:
 * - Gradasi 2–3 warna, Dual Stroke (`stroke2` luar -> `stroke` dalam),
 * - Outer Glow (`BlurMaskFilter`), 3D Extrude / Long Shadow, Bayangan jatuh,
 * - Skala Horizontal / Vertikal & Skew miring,
 * - Serta `ImageEngine.planWarp` & `warpPremultiplied` ketika lengkung atau perspektif 4 sudut aktif.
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

    private fun totalOuterStrokePx(layer: TextLayer): Double {
        val s1 = if (layer.stroke && layer.strokeSize > 0) layer.strokeSize.toDouble() else 0.0
        val s2 = if (layer.stroke2 && layer.stroke2Size > 0) layer.stroke2Size.toDouble() else 0.0
        return s1 + s2
    }

    private fun extraEffectsPad(layer: TextLayer): Pair<Double, Double> {
        val glowPad = if (layer.glow && layer.glowRadius > 0.5f && layer.glowOpacity > 0) {
            ceil(TextEffectLimits.clampGlowRadius(layer.glowRadius) * 2.2f + 4f).toDouble()
        } else {
            0.0
        }
        val steps = TextEffectLimits.clampExtrudeSteps(layer.extrudeSteps)
        val extX = if (steps > 0) ceil(abs(TextEffectLimits.clampExtrudeOffset(layer.extrudeOffsetX)) * steps + 2f).toDouble() else 0.0
        val extY = if (steps > 0) ceil(abs(TextEffectLimits.clampExtrudeOffset(layer.extrudeOffsetY)) * steps + 2f).toDouble() else 0.0
        return (glowPad + extX) to (glowPad + extY)
    }

    fun measureLayout(layer: TextLayer): OpticalLayoutResult = TypesetEngine.layout(applyCaps(layer), measurer)

    /** Hitung kotak `Warp.box(l, h)` dan 4 titik sudut lokal `Warp.corners(l, h)`. */
    fun warpBoxSize(layer: TextLayer, contentHeight: Double): Pair<Double, Double> {
        val stroke = totalOuterStrokePx(layer)
        val (fxX, fxY) = extraEffectsPad(layer)
        val hScale = TextEffectLimits.clampScale(layer.horizontalScale).toDouble()
        val vScale = TextEffectLimits.clampScale(layer.verticalScale).toDouble()
        val skew = abs(TextEffectLimits.clampSkewX(layer.skewX)).toDouble()
        val effW = layer.w * hScale + contentHeight * vScale * skew
        val effH = contentHeight * vScale
        val padX = 3.0 + stroke + layer.size * 0.12 + fxX
        val padY = 3.0 + stroke + layer.size * 0.12 + fxY
        val fctr = TypesetEngine.warpFactor(layer.warp, layer.bend)
        return (effW + padX * 2.0) to ((effH + padY * 2.0) * fctr)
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
        val strokePx = totalOuterStrokePx(effective)
        val (fxPadX, fxPadY) = extraEffectsPad(effective)
        val hScale = TextEffectLimits.clampScale(effective.horizontalScale).toDouble()
        val vScale = TextEffectLimits.clampScale(effective.verticalScale).toDouble()
        val skew = abs(TextEffectLimits.clampSkewX(effective.skewX)).toDouble()
        val scaledW = effective.w * hScale + opt.height * vScale * skew + fxPadX * 2.0
        val scaledH = opt.height * vScale + fxPadY * 2.0

        if (effective.hasWarpOrQuad) {
            val planRes = engine.planWarp(
                width = scaledW,
                contentHeight = scaledH,
                size = effective.size.toDouble(),
                strokeSize = strokePx,
                kind = effective.warp,
                bend = effective.bend.toDouble(),
                quad = effective.quad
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
                    drawPlainTextCentered(c, effective, opt, includeShadow = false)

                    val premulSrc = PremultipliedRgbaBuffer.fromBitmapDirect(srcBmp)
                    val warpRes = engine.warpPremultiplied(
                        source = premulSrc,
                        plan = plan,
                        width = scaledW,
                        contentHeight = scaledH,
                        size = effective.size.toDouble(),
                        strokeSize = strokePx,
                        kind = effective.warp,
                        bend = effective.bend.toDouble(),
                        quad = effective.quad
                    )
                    if (warpRes is EngineResult.Success) {
                        val out = warpRes.data
                        return RenderedTextBitmap(
                            bitmap = out.buffer.toBitmap(),
                            left = out.meta.left.toFloat(),
                            top = out.meta.top.toFloat(),
                            width = out.meta.width.toFloat(),
                            height = out.meta.height.toFloat(),
                            contentHeight = opt.height * vScale
                        )
                    }
                } finally {
                    srcBmp.recycle()
                }
            }
        }

        // Render non-warp langsung ke Bitmap premultiplied
        val shadowPad = if (effective.shadow) {
            ceil(effective.shadowBlur + max(abs(effective.shadowX), abs(effective.shadowY)) + 4f).toDouble()
        } else {
            0.0
        }
        val basePad = 4.0 + strokePx + effective.size * 0.14 + shadowPad
        val w = max(2, ceil(scaledW + basePad * 2.0).toInt()).coerceAtMost(4096)
        val h = max(2, ceil(scaledH + basePad * 2.0).toInt()).coerceAtMost(4096)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(w / 2f, h / 2f)
        drawPlainTextCentered(c, effective, opt, includeShadow = effective.shadow)
        return RenderedTextBitmap(
            bitmap = bmp,
            left = -w / 2f,
            top = -h / 2f,
            width = w.toFloat(),
            height = h.toFloat(),
            contentHeight = opt.height * vScale
        )
    }

    private fun drawPlainTextCentered(
        canvas: Canvas,
        layer: TextLayer,
        opt: OpticalLayoutResult,
        includeShadow: Boolean
    ) {
        val hScale = TextEffectLimits.clampScale(layer.horizontalScale)
        val vScale = TextEffectLimits.clampScale(layer.verticalScale)
        val skewX = TextEffectLimits.clampSkewX(layer.skewX)

        canvas.save()
        if (hScale != 1f || vScale != 1f) {
            canvas.scale(hScale, vScale)
        }
        if (skewX != 0f) {
            canvas.skew(skewX, 0f)
        }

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

        fun makeRamp2(fromArgb: Int, toArgb: Int, deg: Float): Shader {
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

        fun makeFillShader(): Shader {
            if (!layer.gradientMidEnabled) {
                return makeRamp2(layer.colorArgb, layer.gradientToArgb, layer.gradientAngle)
            }
            val rad = Math.toRadians(layer.gradientAngle.toDouble())
            val cosA = cos(rad)
            val sinA = sin(rad)
            val halfSpan = ((layer.w * abs(cosA) + opt.height * abs(sinA)) * 0.5).toFloat().coerceAtLeast(1f)
            return LinearGradient(
                (-halfSpan * cosA).toFloat(),
                (-halfSpan * sinA).toFloat(),
                (halfSpan * cosA).toFloat(),
                (halfSpan * sinA).toFloat(),
                intArrayOf(layer.colorArgb, layer.gradientMidArgb, layer.gradientToArgb),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        val hasInnerStroke = layer.stroke && layer.strokeSize > 0
        val hasOuterStroke2 = layer.stroke2 && layer.stroke2Size > 0
        val innerStrokePx = if (hasInnerStroke) layer.strokeSize else 0
        val outerTotalPx = innerStrokePx + (if (hasOuterStroke2) layer.stroke2Size else 0)

        fun drawAllLines(p: TextPaint, dx: Float = 0f, dy: Float = 0f) {
            opt.lines.forEachIndexed { idx, line ->
                if (line.isNotEmpty()) {
                    val y = startY + (idx * opt.step).toFloat() + dy
                    canvas.drawText(line, anchorX + dx, y, p)
                }
            }
        }

        // 0. Outer Glow (paling bawah) via BlurMaskFilter pada software Bitmap Canvas
        val glowR = TextEffectLimits.clampGlowRadius(layer.glowRadius)
        val glowOp = TextEffectLimits.clampOpacity(layer.glowOpacity)
        if (layer.glow && glowR >= 0.6f && glowOp > 0) {
            val glowAlpha = ((glowOp * 255) / 100).coerceIn(1, 255)
            val glowPaint = TextPaint(paint).apply {
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = max(2f, outerTotalPx * 2f)
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = (glowAlpha shl 24) or (layer.glowColorArgb and 0x00FFFFFF)
                maskFilter = BlurMaskFilter(glowR, BlurMaskFilter.Blur.NORMAL)
            }
            drawAllLines(glowPaint)
        }

        // 1. 3D Extrude / Long Shadow (dari langkah terjauh menuju 1)
        val extSteps = TextEffectLimits.clampExtrudeSteps(layer.extrudeSteps)
        if (extSteps > 0) {
            val ox = TextEffectLimits.clampExtrudeOffset(layer.extrudeOffsetX)
            val oy = TextEffectLimits.clampExtrudeOffset(layer.extrudeOffsetY)
            if (abs(ox) > 0.01f || abs(oy) > 0.01f) {
                val extPaint = TextPaint(paint).apply {
                    if (outerTotalPx > 0) {
                        style = Paint.Style.FILL_AND_STROKE
                        strokeWidth = outerTotalPx * 2f
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                    } else {
                        style = Paint.Style.FILL
                    }
                    color = (0xFF shl 24) or (layer.extrudeColorArgb and 0x00FFFFFF)
                }
                for (step in extSteps downTo 1) {
                    drawAllLines(extPaint, dx = ox * step, dy = oy * step)
                }
            }
        }

        // 2. Dual Stroke terluar (stroke2)
        if (hasOuterStroke2) {
            val stroke2Paint = TextPaint(paint).apply {
                style = Paint.Style.STROKE
                strokeWidth = outerTotalPx * 2f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = layer.stroke2ColorArgb
                if (includeShadow) {
                    setShadowLayer(layer.shadowBlur, layer.shadowX, layer.shadowY, layer.shadowColorArgb)
                }
            }
            drawAllLines(stroke2Paint)
        }

        // 3. Stroke dalam (stroke 1)
        if (hasInnerStroke) {
            val strokePaint = TextPaint(paint).apply {
                style = Paint.Style.STROKE
                strokeWidth = layer.strokeSize * 2f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                if (layer.strokeGradient) {
                    shader = makeRamp2(layer.strokeColorArgb, layer.strokeGradientToArgb, layer.strokeGradientAngle)
                } else {
                    color = layer.strokeColorArgb
                }
                if (includeShadow && !hasOuterStroke2) {
                    setShadowLayer(layer.shadowBlur, layer.shadowX, layer.shadowY, layer.shadowColorArgb)
                }
            }
            drawAllLines(strokePaint)
        }

        // 4. Fill utama (solid atau gradasi 2–3 warna)
        val fillPaint = TextPaint(paint).apply {
            style = Paint.Style.FILL
            if (layer.gradient) {
                shader = makeFillShader()
            } else {
                color = layer.colorArgb
            }
            if (includeShadow && !hasInnerStroke && !hasOuterStroke2) {
                setShadowLayer(layer.shadowBlur, layer.shadowX, layer.shadowY, layer.shadowColorArgb)
            }
        }
        drawAllLines(fillPaint)

        canvas.restore()
    }
}
