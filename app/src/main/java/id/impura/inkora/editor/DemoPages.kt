package id.impura.inkora.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generator halaman latihan prosedural **Latihan Multi V5** (`1000 × 1380`, 0 KB aset tambahan).
 * Port langsung dari `demoMulti()` di `reference/Inkora-editor-main/multi.js` baris 84–128.
 */
object DemoPages {

    const val DEMO_WIDTH = 1000
    const val DEMO_HEIGHT = 1380

    fun createPracticePage(fontManager: InkoraFontManager): Bitmap {
        val bmp = Bitmap.createBitmap(DEMO_WIDTH, DEMO_HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val outlineColor = Color.parseColor("#191C33")

        // 1. Gradien latar diagonal (#fff1e5 -> #dedff9 -> #252653)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 750f, 1380f,
                intArrayOf(
                    Color.parseColor("#FFF1E5"),
                    Color.parseColor("#DEDFF9"),
                    Color.parseColor("#252653")
                ),
                floatArrayOf(0f, 0.53f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, DEMO_WIDTH.toFloat(), DEMO_HEIGHT.toFloat(), bgPaint)

        // Garis diagonal tipis semi-transparan
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x85FFFFFF.toInt()
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        for (i in 0 until 26) {
            c.drawLine(i * 46f - 180f, 0f, i * 46f + 100f, 1380f, linePaint)
        }

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = outlineColor
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeJoin = Paint.Join.ROUND
        }
        val fillWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        val comicTf = fontManager.resolveTypeface(BundledFont.INKORA_COMIC.familyName, false, false)
        val dmBoldTf = fontManager.resolveTypeface(BundledFont.DM_SANS_BOLD.familyName, true, false)

        fun caption(lines: List<String>, cx: Float, cy: Float, size: Float = 33f) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = comicTf
                textSize = size
                color = outlineColor
                textAlign = Paint.Align.CENTER
            }
            val fm = tp.fontMetrics
            val baselineOffset = -(fm.ascent + fm.descent) / 2f
            lines.forEachIndexed { idx, line ->
                val y = cy + (idx - (lines.size - 1) / 2f) * size * 1.16f + baselineOffset
                c.drawText(line, cx, y, tp)
            }
        }

        // 2. Dua kotak narasi menyatu
        val narrationPath = Path().apply {
            addRect(82f, 74f, 82f + 456f, 74f + 182f, Path.Direction.CW)
            addRect(464f, 213f, 464f + 454f, 213f + 167f, Path.Direction.CW)
        }
        c.drawPath(narrationPath, strokePaint)
        c.drawPath(narrationPath, fillWhite)
        caption(listOf("Three nights", "later..."), 310f, 163f, 33f)
        caption(listOf("At the observatory."), 691f, 296f, 29f)

        // 3. Dua elips dialog menyatu (kembar)
        val joinedPath = Path().apply {
            addOval(RectF(349f - 191f, 644f - 170f, 349f + 191f, 644f + 170f), Path.Direction.CW)
            addOval(RectF(645f - 177f, 607f - 181f, 645f + 177f, 607f + 181f), Path.Direction.CW)
        }
        c.drawPath(joinedPath, strokePaint)
        c.drawPath(joinedPath, fillWhite)
        caption(listOf("Did you", "see that?"), 330f, 644f, 35f)
        caption(listOf("A shooting", "star!"), 660f, 607f, 35f)

        // 4. Balon pikir bergerigi (148 duri + elips putih)
        val spikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = outlineColor
            style = Paint.Style.FILL
        }
        c.save()
        c.translate(260f, 1080f)
        val spikePath = Path()
        for (i in 0 until 148) {
            val t = i * Math.PI / 74.0
            val d = 1.19 + 0.055 * cos(i * 2.8)
            spikePath.reset()
            spikePath.moveTo((153.0 * cos(t - 0.024)).toFloat(), (196.0 * sin(t - 0.024)).toFloat())
            spikePath.lineTo((153.0 * d * cos(t)).toFloat(), (196.0 * d * sin(t)).toFloat())
            spikePath.lineTo((153.0 * cos(t + 0.024)).toFloat(), (196.0 * sin(t + 0.024)).toFloat())
            spikePath.close()
            c.drawPath(spikePath, spikePaint)
        }
        c.drawOval(RectF(-154f, -197f, 154f, 197f), fillWhite)
        c.restore()
        caption(listOf("Make", "a wish."), 260f, 1080f, 38f)

        // 5. Panel sistem biru-sian gradien vertikal + bingkai + teks bertepi gelap
        val sysFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 942f, 0f, 1218f,
                intArrayOf(
                    Color.parseColor("#0F5799"),
                    Color.parseColor("#12A8CB"),
                    Color.parseColor("#95FAFA")
                ),
                floatArrayOf(0f, 0.57f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val sysBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#47E6F5")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val sysRect = RectF(510f, 942f, 510f + 430f, 942f + 276f)
        c.drawRect(sysRect, sysFill)
        c.drawRect(sysRect, sysBorder)

        val sysTextStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = dmBoldTf
            textSize = 38f
            color = outlineColor
            style = Paint.Style.STROKE
            strokeWidth = 8f
            strokeJoin = Paint.Join.ROUND
            textAlign = Paint.Align.CENTER
        }
        val sysTextFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = dmBoldTf
            textSize = 38f
            color = Color.WHITE
            style = Paint.Style.FILL
            textAlign = Paint.Align.CENTER
        }
        val fm = sysTextFill.fontMetrics
        val sysY = 1080f - (fm.ascent + fm.descent) / 2f
        c.drawText("WISH SENT", 725f, sysY, sysTextStroke)
        c.drawText("WISH SENT", 725f, sysY, sysTextFill)

        return bmp
    }
}
