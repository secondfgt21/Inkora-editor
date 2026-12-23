package id.impura.inkora.editor

import android.graphics.Paint
import android.graphics.Rect
import android.text.TextPaint
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.WarpKind
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Metrik satu baris teks (port `alphabet()` di `typeset.js`). */
data class LineMetrics(
    val width: Double,
    val dx: Double,
    val up: Double,
    val down: Double
)

/** Hasil pengukuran tata letak optik (`opticalLayout()` di `typeset.js`). */
data class OpticalLayoutResult(
    val lines: List<String>,
    val metrics: List<LineMetrics>,
    val step: Double,
    val height: Double,
    val asc: Double,
    val desc: Double
)

/** Abstraksi pengukur teks agar `TypesetEngine` dapat diuji deterministik di JVM maupun Android. */
interface TextMeasurer {
    fun measure(
        text: String,
        sizePx: Double,
        fontFamily: String,
        bold: Boolean,
        italic: Boolean,
        tracking: Int
    ): LineMetrics

    fun measureSpace(
        sizePx: Double,
        fontFamily: String,
        bold: Boolean,
        italic: Boolean,
        tracking: Int
    ): Double = measure(" ", sizePx, fontFamily, bold, italic, tracking).width
}

/** Implementasi Android berbasis `TextPaint.measureText` + `FontMetrics` + `getTextBounds`. */
class AndroidTextMeasurer(
    private val fontManager: InkoraFontManager
) : TextMeasurer {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val bounds = Rect()

    private fun configure(sizePx: Double, fontFamily: String, bold: Boolean, italic: Boolean, tracking: Int) {
        paint.typeface = fontManager.resolveTypeface(fontFamily, bold, italic)
        paint.textSize = sizePx.toFloat().coerceAtLeast(1f)
        paint.letterSpacing = if (tracking == 0) 0f else tracking / 100f
    }

    override fun measure(
        text: String,
        sizePx: Double,
        fontFamily: String,
        bold: Boolean,
        italic: Boolean,
        tracking: Int
    ): LineMetrics {
        configure(sizePx, fontFamily, bold, italic, tracking)
        val adv = paint.measureText(text).toDouble()
        if (text.isEmpty()) {
            val fm = paint.fontMetrics
            return LineMetrics(0.0, 0.0, (-fm.ascent).toDouble(), fm.descent.toDouble())
        }
        paint.getTextBounds(text, 0, text.length, bounds)
        val bw = bounds.width().toDouble()
        val up = (-bounds.top).coerceAtLeast(0).toDouble()
        val down = bounds.bottom.coerceAtLeast(0).toDouble()
        val width = max(adv, bw)
        val dx = if (bw > 0.0) (adv - bw) * 0.5 - bounds.left else 0.0
        return LineMetrics(width = width, dx = dx, up = up, down = down)
    }

    override fun measureSpace(
        sizePx: Double,
        fontFamily: String,
        bold: Boolean,
        italic: Boolean,
        tracking: Int
    ): Double {
        configure(sizePx, fontFamily, bold, italic, tracking)
        return paint.measureText(" ").toDouble()
    }
}

/**
 * Port lengkap `reference/Inkora-editor-main/typeset.js`:
 * - 8 pola baris (`Otomatis`, `Oval`, `Kotak`, `Berlian`, `Piramida`, `Terbalik`, `Jam pasir`, `Manual`)
 * - DP pemenggalan baris optimal + penalti kata hubung Indonesia/Inggris + bonus tanda baca
 * - Binary search ukuran font `4..maxPx` yang juga memperhitungkan faktor lengkung `Warp`.
 */
object TypesetEngine {

    private val phraseRegex = Regex("""[.!?,…:;]["'”’)]*$""")
    private val connectorRegex = Regex(
        """^(di|ke|dari|dan|yang|atau|untuk|dengan|pada|karena|the|of|to|and|a|an)$""",
        RegexOption.IGNORE_CASE
    )

    fun warpFactor(kind: WarpKind, bend: Int): Double {
        val a = abs(bend / 100.0)
        val w = when (kind) {
            WarpKind.NONE -> 0.0
            WarpKind.ARC -> 0.78
            WarpKind.WAVE -> 0.76
            WarpKind.BULGE -> 0.70
            WarpKind.FLAG -> 0.72
            WarpKind.RISE -> 0.85
            WarpKind.FAN -> 0.68
            WarpKind.PINCH -> 0.64
        }
        return 1.0 + a * w
    }

    /** Lebar chord horizontal tersempit yang dilalui baris pada jarak ternormalisasi `d` (`0..1`). */
    fun chord(area: BubbleArea, d: Double, flow: TextFlow): Double {
        val v = d.coerceIn(0.0, 1.0)
        var room = 1.0
        val profile = area.profile
        if (profile != null && profile.size == 41) {
            val r = ceil(v * 20.0).toInt().coerceIn(0, 20)
            var minVal = 100
            for (idx in (20 - r)..(20 + r)) {
                if (profile[idx] < minVal) minVal = profile[idx]
            }
            room = minVal * 0.01
        } else if (area.shape != BubbleShape.RECT) {
            room = sqrt(max(0.0, 1.0 - v * v))
        }
        val shape = if (flow == TextFlow.AUTO) {
            if (area.shape == BubbleShape.RECT) TextFlow.BOX else TextFlow.OVAL
        } else {
            flow
        }
        if (shape == TextFlow.DIAMOND) room = min(room, 1.0 - 0.68 * v)
        if (shape == TextFlow.OVAL) room = min(room, sqrt(max(0.01, 1.0 - v * v)))
        return room
    }

    /** Bobot lebar target per baris untuk 8 pola baris (`lineWeight()` di `typeset.js`). */
    fun lineWeight(shape: TextFlow, i: Int, rows: Int): Double {
        if (rows < 2) return 1.0
        val u = i.toDouble() / (rows - 1).toDouble()
        val v = abs(2.0 * u - 1.0)
        if (shape == TextFlow.PYRAMID) return 0.43 + 0.57 * u
        if (shape == TextFlow.REVERSE) return 1.0 - 0.57 * u
        if (rows < 3) return 1.0
        if (shape == TextFlow.DIAMOND) return 1.0 - 0.54 * v
        if (shape == TextFlow.HOURGLASS) return 0.48 + 0.52 * v
        if (shape == TextFlow.OVAL) return 1.0 - 0.30 * v * v
        return 1.0
    }

    fun opticalLayout(
        layer: TextLayer,
        lines: List<String>,
        measurer: TextMeasurer
    ): OpticalLayoutResult {
        val safeLines = if (lines.isEmpty()) listOf("") else lines
        val step = layer.size * layer.leading / 100.0
        val metrics = safeLines.map {
            measurer.measure(it, layer.size.toDouble(), layer.fontFamily, layer.bold, layer.italic, layer.tracking)
        }
        val ref = measurer.measure("Hg", layer.size.toDouble(), layer.fontFamily, layer.bold, layer.italic, layer.tracking)
        var top = Double.POSITIVE_INFINITY
        var bottom = Double.NEGATIVE_INFINITY
        for (i in safeLines.indices) {
            val m = metrics[i]
            val blank = safeLines[i].isBlank() || (m.up == 0.0 && m.down == 0.0)
            val a = if (blank) (if (ref.up > 0.0) ref.up else 0.77 * layer.size) else m.up
            val b = if (blank) ref.down else m.down
            top = min(top, i * step - a)
            val underlineBottom = if (layer.underline) i * step + layer.size * 0.16 else Double.NEGATIVE_INFINITY
            bottom = max(bottom, max(i * step + b, underlineBottom))
        }
        return OpticalLayoutResult(
            lines = safeLines,
            metrics = metrics,
            step = step,
            height = max(1.0, bottom - top),
            asc = -top,
            desc = bottom - (safeLines.size - 1) * step
        )
    }

    /** Menghitung baris akhir untuk [layer] (memakai `layer.rows` bila sudah dihitung `fitText`). */
    fun layout(layer: TextLayer, measurer: TextMeasurer): OpticalLayoutResult {
        val precomputed = layer.rows
        if (!precomputed.isNullOrEmpty()) {
            return opticalLayout(layer, precomputed, measurer)
        }
        val lines = ArrayList<String>()
        val maxW = max(1.0, layer.w)
        for (para in layer.text.split('\n')) {
            val words = para.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                lines.add("")
                continue
            }
            var cur = ""
            for (word in words) {
                val cand = if (cur.isEmpty()) word else "$cur $word"
                val cw = measurer.measure(cand, layer.size.toDouble(), layer.fontFamily, layer.bold, layer.italic, layer.tracking).width
                if (cw <= maxW + 0.01) {
                    cur = cand
                } else {
                    if (cur.isNotEmpty()) lines.add(cur)
                    val ww = measurer.measure(word, layer.size.toDouble(), layer.fontFamily, layer.bold, layer.italic, layer.tracking).width
                    if (ww <= maxW + 0.01) {
                        cur = word
                    } else {
                        // Pecah kata super panjang karakter per karakter agar tidak pernah terpotong
                        var chunk = ""
                        for (ch in word) {
                            val next = chunk + ch
                            val nw = measurer.measure(next, layer.size.toDouble(), layer.fontFamily, layer.bold, layer.italic, layer.tracking).width
                            if (chunk.isNotEmpty() && nw > maxW + 0.01) {
                                lines.add(chunk)
                                chunk = ch.toString()
                            } else {
                                chunk = next
                            }
                        }
                        cur = chunk
                    }
                }
            }
            if (cur.isNotEmpty()) lines.add(cur)
        }
        return opticalLayout(layer, lines, measurer)
    }

    private data class DpState(val cost: Double, val lines: List<String>)

    /**
     * Port langsung `fitText(l, b)` dari `typeset.js`.
     * Mengembalikan [TextLayer] baru yang sudah disesuaikan `size`, `w`, dan `rows`, atau `null` jika area tidak valid.
     */
    fun fitText(layer: TextLayer, area: BubbleArea, measurer: TextMeasurer): TextLayer? {
        if (!(area.w > 1.0 && area.h > 1.0)) return null
        val fill = layer.coverage.coerceIn(55, 94) / 100.0
        val flow = layer.flow
        val stroke = if (layer.stroke) layer.strokeSize.toDouble() else 0.0
        val space = max(4.0, area.w * fill - 2.0 * stroke)
        val height = max(4.0, area.h * (fill - 0.055) - 2.0 * stroke)

        val words = ArrayList<String>()
        val stops = ArrayList<Int>()
        for (rawLine in layer.text.split('\n')) {
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty()) {
                words.addAll(trimmed.split(Regex("\\s+")))
            }
            stops.add(words.size)
        }
        val n = words.size
        val hard = stops.toHashSet()
        val factor = warpFactor(layer.warp, layer.bend)
        val shapeScale = if (area.shape == BubbleShape.RECT) 0.32 else 0.244
        val maxPx = min(
            area.limitPx,
            max(4, (min(area.w * 0.3, area.h * shapeScale) * fill / 0.8).roundToInt())
        )
        val baseW = floor(space * 100.0) / 100.0
        if (layer.text.isBlank()) {
            return layer.copy(
                w = baseW,
                size = min(maxPx, if (layer.preferredSize > 0) layer.preferredSize else layer.size),
                rows = null
            )
        }

        fun solve(size: Int, want: Int): List<String>? {
            val sizeD = size.toDouble()
            val step = sizeD * layer.leading / 100.0
            val ref = measurer.measure("Hg", sizeD, layer.fontFamily, layer.bold, layer.italic, layer.tracking)
            val cap = max(sizeD * 0.77, ref.up + ref.down)
            val maxRows = min(n, min(24, 1 + floor((height / factor - cap) / max(1.0, step)).toInt()))
            if (maxRows < stops.size || n > 140) return null

            val widthCache = HashMap<Int, Double>()
            fun spanWidth(i: Int, j: Int): Double {
                val key = i * (n + 1) + j
                return widthCache.getOrPut(key) {
                    val joined = words.subList(i, j).joinToString(" ")
                    measurer.measure(joined, sizeD, layer.fontFamily, layer.bold, layer.italic, layer.tracking).width
                }
            }

            var total = 0.0
            for (i in 0 until n) {
                val u = spanWidth(i, i + 1)
                if (u > space) return null
                total += u
            }

            val startRows = max(1, max(stops.size, ceil(total / space).toInt()))
            if (want > 0 && (want < startRows || want > maxRows)) return null

            val spaceW = measurer.measureSpace(sizeD, layer.fontFamily, layer.bold, layer.italic, layer.tracking)
            val rowMin = if (want > 0) want else startRows
            val rowMax = if (want > 0) want else maxRows
            val effectiveShape = if (flow == TextFlow.AUTO) {
                if (area.shape == BubbleShape.RECT) TextFlow.BOX else TextFlow.OVAL
            } else {
                flow
            }

            var best: DpState? = null
            for (rows in rowMin..rowMax) {
                val caps = DoubleArray(rows)
                val targets = DoubleArray(rows)
                var targetSum = 0.0
                for (i in 0 until rows) {
                    val d = (abs(i * 2 - rows + 1) * step + cap) * factor / area.h
                    val frac = chord(area, d, flow)
                    var capRow = max(0.0, min(space, area.w * frac - area.w * (1.0 - fill) * 0.79 - 2.0 * stroke))
                    val t = lineWeight(effectiveShape, i, rows)
                    targets[i] = t
                    targetSum += t
                    if (flow != TextFlow.AUTO && flow != TextFlow.MANUAL) {
                        capRow = min(capRow, space * (0.25 + 0.75 * t))
                    }
                    caps[i] = capRow
                }
                val targetBase = (total + (n - rows) * spaceW) / max(1e-6, targetSum)
                var states: Map<Int, DpState> = mapOf(0 to DpState(0.0, emptyList()))

                for (line in 0 until rows) {
                    if (states.isEmpty()) break
                    val next = HashMap<Int, DpState>()
                    val end = n - (rows - line - 1)
                    for ((start, state) in states) {
                        for (j in (start + 1)..end) {
                            val actual = spanWidth(start, j)
                            if (actual > caps[line] + 0.01) break
                            val gap = (actual - targetBase * targets[line]) / space
                            val orphan = flow != TextFlow.REVERSE &&
                                flow != TextFlow.DIAMOND &&
                                j == n &&
                                n > rows + 1 &&
                                j == start + 1 &&
                                actual < targetBase * 0.55
                            val soft = j < n && !hard.contains(j)
                            val phrase = if (soft && phraseRegex.containsMatchIn(words[j - 1])) -0.021 else 0.0
                            val connector = if (soft && connectorRegex.matches(words[j - 1])) 0.041 else 0.0
                            val cost = state.cost + gap * gap + (if (orphan) 0.19 else 0.0) + phrase + connector
                            val existing = next[j]
                            if (existing == null || cost < existing.cost) {
                                next[j] = DpState(cost, state.lines + words.subList(start, j).joinToString(" "))
                            }
                            if (hard.contains(j)) break
                        }
                    }
                    states = next
                }

                val finished = states[n] ?: continue
                val totalCost = finished.cost + rows * 0.04
                if (best == null || totalCost < best.cost) {
                    best = finished.copy(cost = totalCost)
                }
                if (best != null && rows >= best.lines.size + 1) break
            }
            return best?.lines
        }

        val requested = if (flow == TextFlow.MANUAL) stops.size else layer.rowCount.coerceIn(0, 16)
        val attempts = if (requested > 0) listOf(requested, 0) else listOf(0)

        var win = 0
        var winLines: List<String>? = null
        for (want in attempts) {
            var lo = 4
            var hi = maxPx
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val got = solve(mid, want)
                if (got != null) {
                    win = mid
                    winLines = got
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            if (win > 0) break
        }

        if (win > 0 && winLines != null) {
            val finalW = if (layer.align != TextAlignMode.CENTER) {
                val maxLineW = winLines.maxOf {
                    measurer.measure(it, win.toDouble(), layer.fontFamily, layer.bold, layer.italic, layer.tracking).width
                }
                min(space, maxLineW + 1.0)
            } else {
                baseW
            }
            return layer.copy(size = win, w = finalW, rows = winLines)
        }

        // Fallback kata super panjang atau paragraf melebihi batas DP
        val fallbackW = space * (if (area.shape == BubbleShape.RECT) 1.0 else 0.87)
        var lo = 4
        var hi = maxPx
        var fbWin = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val trial = layer.copy(size = mid, w = fallbackW, rows = null)
            val res = layout(trial, measurer)
            if (res.height * factor <= height && res.metrics.all { it.width <= fallbackW + 0.01 }) {
                fbWin = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return layer.copy(size = if (fbWin > 0) fbWin else 4, w = fallbackW, rows = null)
    }

    /** Port `reflow(l)` dari `typeset.js`. */
    fun reflow(layer: TextLayer, measurer: TextMeasurer): TextLayer {
        val b = layer.bubble
        if (b != null) {
            return fitText(layer, b, measurer) ?: layer
        }
        val wordsCount = layer.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size.coerceIn(1, 24)
        val freeBox = BubbleArea(
            x = layer.x,
            y = layer.y,
            w = layer.w / 0.76,
            h = max(6.0 * layer.size, wordsCount * layer.size * layer.leading / 60.0),
            shape = BubbleShape.RECT,
            limitPx = layer.size
        )
        return (fitText(layer, freeBox, measurer) ?: layer).copy(w = layer.w)
    }

    /**
     * Auto-typeset instan untuk `TextLayer` yang terikat pada profil/batas balon (`layer.bubble != null`).
     * Dipanggil seketika saat isi teks, font, pola baris, target baris, bold/italic, leading, atau tracking diubah
     * agar kalimat tidak meluber keluar balon.
     */
    fun autoRefitIfBound(layer: TextLayer, measurer: TextMeasurer): TextLayer {
        val b = layer.bubble ?: return layer
        if (layer.text.isBlank()) return layer.copy(rows = null)
        return fitText(layer.copy(rows = null), b, measurer) ?: layer
    }
}
