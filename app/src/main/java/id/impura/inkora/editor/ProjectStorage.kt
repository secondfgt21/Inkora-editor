package id.impura.inkora.editor

import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.WarpKind
import id.impura.inkora.ui.editor.argbToHex
import id.impura.inkora.ui.editor.parseHexToArgb
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Reader
import java.io.Writer
import java.nio.charset.StandardCharsets
import java.util.UUID

/** Satu halaman yang siap ditulis secara streaming ke berkas `.inkora`. */
data class ProjectPageSnapshot(
    val title: String,
    val width: Int,
    val height: Int,
    /** Berkas gambar PNG/JPG di disk yang akan di-encode Base64 secara streaming (tanpa muat RAM). */
    val imageFile: File,
    val layers: List<TextLayer>,
    val multiQueue: List<QueuedRegion> = emptyList(),
    val panels: List<PanelLayer> = emptyList()
)

data class ProjectSnapshot(
    val title: String,
    val activePageIndex: Int,
    val scriptQueue: ScriptQueueState,
    val pages: List<ProjectPageSnapshot>
)

/** Satu halaman hasil pembacaan streaming `.inkora` (gambar sudah didekode ke file di `cacheDir`). */
data class LoadedPageData(
    val title: String,
    val width: Int,
    val height: Int,
    val imageFile: File,
    val layers: List<TextLayer>,
    val multiQueue: List<QueuedRegion>,
    val panels: List<PanelLayer> = emptyList()
)

data class LoadedProjectData(
    val title: String,
    val activePageIndex: Int,
    val scriptQueue: ScriptQueueState,
    val pages: List<LoadedPageData>
)

/**
 * Penyimpanan & pembacaan berkas proyek `.inkora` secara **streaming murni** (bebas OOM).
 *
 * - Kompatibel dua arah dengan berkas `.inkora` dari Inkora Web V5 (`title`, `at`, `script`,
 *   `line`, `pages[].{name, w, h, src, layers[]}`) sekaligus menyimpan `multi[]` & `panels[]` mobile.
 * - Data URL Base64 gambar (`src`) di-encode & di-decode langsung antara berkas sementara di
 *   `cacheDir` dan stream I/O — **tidak pernah memuat seluruh Base64 gambar ke satu `String` di RAM**.
 * - Field `thumb` dari versi web dilewati karakter-demi-karakter (`skipValue`) tanpa alokasi heap.
 */
object ProjectStorage {

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private val b64DecodeTable = IntArray(128) { -1 }.apply {
        for (i in B64_ALPHABET.indices) this[B64_ALPHABET[i].code] = i
    }

    /** Menulis proyek `.inkora` secara streaming ke [outputStream]. */
    fun writeProjectStreaming(project: ProjectSnapshot, outputStream: OutputStream): Result<Unit> =
        runCatching {
            val writer = BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8), 32 * 1024)
            writer.write("{\"inkoraMobile\":1,\"title\":")
            writeJsonString(writer, project.title)
            writer.write(",\"at\":${project.activePageIndex}")
            writer.write(",\"script\":")
            writeJsonString(writer, project.scriptQueue.lines.joinToString("\n"))
            writer.write(",\"line\":${project.scriptQueue.safeIndex}")
            writer.write(",\"pages\":[")

            project.pages.forEachIndexed { idx, page ->
                if (idx > 0) writer.write(",")
                writer.write("{\"name\":")
                writeJsonString(writer, page.title)
                writer.write(",\"w\":${page.width},\"h\":${page.height},\"src\":\"data:image/png;base64,")
                streamFileAsBase64(page.imageFile, writer)
                writer.write("\",\"layers\":[")
                page.layers.forEachIndexed { li, layer ->
                    if (li > 0) writer.write(",")
                    writeLayerJson(writer, layer)
                }
                writer.write("],\"panels\":[")
                page.panels.forEachIndexed { pi, panel ->
                    if (pi > 0) writer.write(",")
                    writePanelJson(writer, panel)
                }
                writer.write("],\"multi\":[")
                page.multiQueue.forEachIndexed { mi, reg ->
                    if (mi > 0) writer.write(",")
                    writeQueuedRegionJson(writer, reg)
                }
                writer.write("]}")
            }
            writer.write("]}")
            writer.flush()
        }

    /**
     * Membaca berkas `.inkora` (baik buatan Inkora Mobile maupun Inkora Web V5) secara streaming.
     * Gambar Base64 tiap halaman langsung didekode ke berkas sementara di [tempDir].
     */
    fun readProjectStreaming(inputStream: InputStream, tempDir: File): Result<LoadedProjectData> {
        tempDir.mkdirs()
        val createdTempFiles = ArrayList<File>()
        return runCatching {
            val reader = StreamingJsonReader(
                BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8), 32 * 1024)
            )
            reader.expectChar('{')
            var title = "Proyek Inkora"
            var activeIndex = 0
            var scriptText = ""
            var scriptLine = 0
            val pages = ArrayList<LoadedPageData>()

            if (reader.peekNonWs() != '}') {
                while (true) {
                    val key = reader.readString()
                    reader.expectChar(':')
                    when (key) {
                        "title" -> title = reader.readNullableString() ?: title
                        "at" -> activeIndex = reader.readNumber().toInt().coerceAtLeast(0)
                        "script" -> scriptText = reader.readNullableString().orEmpty()
                        "line" -> scriptLine = reader.readNumber().toInt().coerceAtLeast(0)
                        "pages" -> {
                            reader.expectChar('[')
                            if (reader.peekNonWs() != ']') {
                                while (true) {
                                    pages.add(readPageObject(reader, tempDir, createdTempFiles))
                                    val next = reader.peekNonWs()
                                    if (next == ',') {
                                        reader.readChar()
                                    } else {
                                        break
                                    }
                                }
                            }
                            reader.expectChar(']')
                        }
                        else -> reader.skipValue()
                    }
                    val sep = reader.peekNonWs()
                    if (sep == ',') {
                        reader.readChar()
                    } else {
                        break
                    }
                }
            }
            reader.expectChar('}')

            if (pages.isEmpty()) {
                error("Berkas .inkora tidak memiliki halaman yang valid.")
            }
            val parsedScript = ScriptParser.parse(scriptText, ScriptFormat.TXT)
            val safeScriptIdx = scriptLine.coerceIn(0, parsedScript.size)
            LoadedProjectData(
                title = title.ifBlank { "Proyek Inkora" },
                activePageIndex = activeIndex.coerceIn(0, pages.lastIndex),
                scriptQueue = ScriptQueueState(parsedScript, safeScriptIdx),
                pages = pages
            )
        }.onFailure {
            createdTempFiles.forEach { f -> runCatching { if (f.exists()) f.delete() } }
        }
    }

    private fun readPageObject(
        reader: StreamingJsonReader,
        tempDir: File,
        createdFiles: MutableList<File>
    ): LoadedPageData {
        reader.expectChar('{')
        var name = "Halaman"
        var w = 0
        var h = 0
        var imageFile: File? = null
        val layers = ArrayList<TextLayer>()
        val panels = ArrayList<PanelLayer>()
        val multi = ArrayList<QueuedRegion>()

        if (reader.peekNonWs() != '}') {
            while (true) {
                val key = reader.readString()
                reader.expectChar(':')
                when (key) {
                    "name" -> name = reader.readNullableString() ?: name
                    "w" -> w = reader.readNumber().toInt()
                    "h" -> h = reader.readNumber().toInt()
                    "src" -> {
                        val outFile = File(tempDir, "proj_img_${UUID.randomUUID()}.bin")
                        createdFiles.add(outFile)
                        reader.streamBase64StringToFile(outFile)
                        imageFile = outFile
                    }
                    "layers" -> {
                        reader.expectChar('[')
                        if (reader.peekNonWs() != ']') {
                            while (true) {
                                readLayerObject(reader)?.let { layers.add(it) }
                                if (reader.peekNonWs() == ',') reader.readChar() else break
                            }
                        }
                        reader.expectChar(']')
                    }
                    "panels" -> {
                        reader.expectChar('[')
                        if (reader.peekNonWs() != ']') {
                            while (true) {
                                readPanelObject(reader)?.let { panels.add(it) }
                                if (reader.peekNonWs() == ',') reader.readChar() else break
                            }
                        }
                        reader.expectChar(']')
                    }
                    "multi" -> {
                        reader.expectChar('[')
                        if (reader.peekNonWs() != ']') {
                            while (true) {
                                readQueuedRegionObject(reader)?.let { multi.add(it) }
                                if (reader.peekNonWs() == ',') reader.readChar() else break
                            }
                        }
                        reader.expectChar(']')
                    }
                    else -> reader.skipValue() // Termasuk `thumb` versi web -> 0 alokasi RAM
                }
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar('}')

        val img = imageFile ?: error("Halaman \"$name\" tidak memiliki data gambar (src).")
        if (img.length() <= 0L) error("Data gambar halaman \"$name\" kosong atau rusak.")
        if (w > ArchitectureContracts.MAX_PAGE_DIMENSION || h > ArchitectureContracts.MAX_PAGE_DIMENSION ||
            (w.toLong() * h.toLong()) > ArchitectureContracts.MAX_PAGE_PIXELS
        ) {
            error("Dimensi halaman \"$name\" ($w×$h) melampaui batas aman 43 MP / 32.767 px.")
        }
        return LoadedPageData(name, w, h, img, layers, multi, panels)
    }

    private fun readLayerObject(reader: StreamingJsonReader): TextLayer? {
        if (reader.peekNonWs() != '{') {
            reader.skipValue()
            return null
        }
        reader.readChar()
        var id = UUID.randomUUID().toString()
        var text = ""
        var x = 100.0
        var y = 100.0
        var w = 220.0
        var fontFamily = BundledFont.INKORA_COMIC.familyName
        var size = 28
        var preferredSize = 28
        var bold = false
        var italic = false
        var underline = false
        var allCaps = false
        var leading = 116
        var tracking = 0
        var align = TextAlignMode.CENTER
        var opacity = 100
        var colorArgb = 0xFF1B2336.toInt()
        var gradient = false
        var gradientMidEnabled = false
        var gradientMidArgb = 0xFF12A8CB.toInt()
        var gradientToArgb = 0xFF305FF1.toInt()
        var gradientAngle = 90f
        var stroke = false
        var strokeSize = 3
        var strokeColorArgb = 0xFFFFFFFF.toInt()
        var strokeGradient = false
        var strokeGradientToArgb = 0xFF121429.toInt()
        var strokeGradientAngle = 90f
        var stroke2 = false
        var stroke2Size = 4
        var stroke2ColorArgb = 0xFF000000.toInt()
        var glow = false
        var glowColorArgb = 0xFF00E5FF.toInt()
        var glowRadius = 10f
        var glowOpacity = 85
        var extrudeSteps = 0
        var extrudeOffsetX = 1.5f
        var extrudeOffsetY = 1.5f
        var extrudeColorArgb = 0xFF121429.toInt()
        var shadow = false
        var shadowColorArgb = 0x99000000.toInt()
        var shadowBlur = 4f
        var shadowX = 2f
        var shadowY = 2f
        var blendMode = LayerBlendMode.NORMAL
        var horizontalScale = 1f
        var verticalScale = 1f
        var skewX = 0f
        var flow = TextFlow.AUTO
        var rowCount = 0
        var coverage = 76
        var warp = WarpKind.NONE
        var bend = 50
        var quad: DoubleArray? = null
        var angle = 0f
        var visible = true
        var kind = BubbleKind.DIALOG
        var bubble: BubbleArea? = null

        if (reader.peekNonWs() != '}') {
            while (true) {
                val key = reader.readString()
                reader.expectChar(':')
                when (key) {
                    "id" -> id = reader.readNullableString() ?: id
                    "text" -> text = reader.readNullableString().orEmpty()
                    "x" -> x = reader.readNumber()
                    "y" -> y = reader.readNumber()
                    "w" -> w = reader.readNumber().coerceAtLeast(10.0)
                    "font", "fontFamily" -> fontFamily = reader.readNullableString()?.takeIf { it.isNotBlank() } ?: fontFamily
                    "size" -> size = reader.readNumber().toInt().coerceIn(4, 1500)
                    "preferredSize" -> preferredSize = reader.readNumber().toInt().coerceIn(4, 1500)
                    "bold" -> bold = reader.readBoolean()
                    "italic" -> italic = reader.readBoolean()
                    "underline" -> underline = reader.readBoolean()
                    "allCaps" -> allCaps = reader.readBoolean()
                    "leading" -> leading = reader.readNumber().toInt().coerceIn(50, 350)
                    "tracking" -> tracking = reader.readNumber().toInt().coerceIn(-30, 150)
                    "align" -> align = when (reader.readNullableString()?.lowercase()) {
                        "left" -> TextAlignMode.LEFT
                        "right" -> TextAlignMode.RIGHT
                        else -> TextAlignMode.CENTER
                    }
                    "opacity" -> opacity = TextEffectLimits.clampOpacity(reader.readNumber().toInt())
                    "color" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> colorArgb = c } }
                    "gradient" -> gradient = reader.readBoolean()
                    "gradientMidEnabled" -> gradientMidEnabled = reader.readBoolean()
                    "gradientMid" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> gradientMidArgb = c } }
                    "gradientTo" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> gradientToArgb = c } }
                    "gradientAngle" -> gradientAngle = reader.readNumber().toFloat()
                    "stroke" -> stroke = reader.readBoolean()
                    "strokeSize" -> strokeSize = reader.readNumber().toInt().coerceIn(0, 100)
                    "strokeColor" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> strokeColorArgb = c } }
                    "strokeGradient" -> strokeGradient = reader.readBoolean()
                    "strokeGradientTo" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> strokeGradientToArgb = c } }
                    "strokeGradientAngle" -> strokeGradientAngle = reader.readNumber().toFloat()
                    "stroke2" -> stroke2 = reader.readBoolean()
                    "stroke2Size" -> stroke2Size = TextEffectLimits.clampStroke2Size(reader.readNumber().toInt())
                    "stroke2Color" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> stroke2ColorArgb = c } }
                    "glow" -> glow = reader.readBoolean()
                    "glowColor" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> glowColorArgb = c } }
                    "glowRadius" -> glowRadius = TextEffectLimits.clampGlowRadius(reader.readNumber().toFloat())
                    "glowOpacity" -> glowOpacity = TextEffectLimits.clampOpacity(reader.readNumber().toInt())
                    "extrudeSteps" -> extrudeSteps = TextEffectLimits.clampExtrudeSteps(reader.readNumber().toInt())
                    "extrudeOffsetX" -> extrudeOffsetX = TextEffectLimits.clampExtrudeOffset(reader.readNumber().toFloat())
                    "extrudeOffsetY" -> extrudeOffsetY = TextEffectLimits.clampExtrudeOffset(reader.readNumber().toFloat())
                    "extrudeColor" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> extrudeColorArgb = c } }
                    "shadow" -> shadow = reader.readBoolean()
                    "shadowColor" -> reader.readNullableString()?.let {
                        parseHexToArgb(it)?.let { c -> shadowColorArgb = (0x99 shl 24) or (c and 0x00FFFFFF) }
                    }
                    "blur" -> shadowBlur = reader.readNumber().toFloat().coerceIn(0f, 150f)
                    "offset" -> {
                        val v = reader.readNumber().toFloat().coerceIn(-150f, 150f)
                        shadowX = v
                        shadowY = v
                    }
                    "shadowY" -> shadowY = reader.readNumber().toFloat().coerceIn(-150f, 150f)
                    "blendMode" -> blendMode = LayerBlendMode.fromJsName(reader.readNullableString().orEmpty())
                    "horizontalScale" -> horizontalScale = TextEffectLimits.clampScale(reader.readNumber().toFloat())
                    "verticalScale" -> verticalScale = TextEffectLimits.clampScale(reader.readNumber().toFloat())
                    "skewX" -> skewX = TextEffectLimits.clampSkewX(reader.readNumber().toFloat())
                    "flow" -> flow = TextFlow.fromJsName(reader.readNullableString().orEmpty())
                    "rowCount" -> rowCount = reader.readNumber().toInt().coerceIn(0, 16)
                    "coverage" -> coverage = reader.readNumber().toInt().coerceIn(55, 94)
                    "warp" -> {
                        val wn = reader.readNullableString().orEmpty()
                        warp = WarpKind.entries.firstOrNull { it.jsName.equals(wn, ignoreCase = true) } ?: WarpKind.NONE
                    }
                    "bend" -> bend = reader.readNumber().toInt().coerceIn(-100, 100)
                    "quad" -> quad = readQuadValue(reader)
                    "angle" -> angle = reader.readNumber().toFloat()
                    "visible" -> visible = reader.readBoolean()
                    "kind" -> {
                        val kn = reader.readNullableString().orEmpty()
                        kind = BubbleKind.entries.firstOrNull { it.jsName.equals(kn, ignoreCase = true) } ?: BubbleKind.DIALOG
                    }
                    "bubble" -> bubble = readBubbleAreaObject(reader)
                    else -> reader.skipValue()
                }
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar('}')

        return TextLayer(
            id = id,
            text = text,
            x = x,
            y = y,
            w = w,
            fontFamily = fontFamily,
            size = size,
            preferredSize = preferredSize,
            bold = bold,
            italic = italic,
            underline = underline,
            allCaps = allCaps,
            leading = leading,
            tracking = tracking,
            align = align,
            opacity = opacity,
            colorArgb = colorArgb,
            gradient = gradient,
            gradientMidEnabled = gradientMidEnabled,
            gradientMidArgb = gradientMidArgb,
            gradientToArgb = gradientToArgb,
            gradientAngle = gradientAngle,
            stroke = stroke,
            strokeSize = strokeSize,
            strokeColorArgb = strokeColorArgb,
            strokeGradient = strokeGradient,
            strokeGradientToArgb = strokeGradientToArgb,
            strokeGradientAngle = strokeGradientAngle,
            stroke2 = stroke2,
            stroke2Size = stroke2Size,
            stroke2ColorArgb = stroke2ColorArgb,
            glow = glow,
            glowColorArgb = glowColorArgb,
            glowRadius = glowRadius,
            glowOpacity = glowOpacity,
            extrudeSteps = extrudeSteps,
            extrudeOffsetX = extrudeOffsetX,
            extrudeOffsetY = extrudeOffsetY,
            extrudeColorArgb = extrudeColorArgb,
            shadow = shadow,
            shadowColorArgb = shadowColorArgb,
            shadowBlur = shadowBlur,
            shadowX = shadowX,
            shadowY = shadowY,
            blendMode = blendMode,
            horizontalScale = horizontalScale,
            verticalScale = verticalScale,
            skewX = skewX,
            flow = flow,
            rowCount = rowCount,
            coverage = coverage,
            warp = warp,
            bend = bend,
            quad = quad,
            angle = angle,
            visible = visible,
            kind = kind,
            bubble = bubble
        )
    }

    /** Mendukung format quad web `[[x0,y0],...]` maupun flat `[x0,y0,...]`. */
    private fun readQuadValue(reader: StreamingJsonReader): DoubleArray? {
        if (reader.peekNonWs() == 'n') {
            reader.skipValue()
            return null
        }
        if (reader.peekNonWs() != '[') {
            reader.skipValue()
            return null
        }
        reader.readChar()
        val vals = ArrayList<Double>(8)
        if (reader.peekNonWs() != ']') {
            while (true) {
                if (reader.peekNonWs() == '[') {
                    reader.readChar()
                    if (reader.peekNonWs() != ']') {
                        while (true) {
                            vals.add(reader.readNumber())
                            if (reader.peekNonWs() == ',') reader.readChar() else break
                        }
                    }
                    reader.expectChar(']')
                } else {
                    vals.add(reader.readNumber())
                }
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar(']')
        return if (vals.size == 8) DoubleArray(8) { vals[it] } else null
    }

    private fun readBubbleAreaObject(reader: StreamingJsonReader): BubbleArea? {
        if (reader.peekNonWs() != '{') {
            reader.skipValue()
            return null
        }
        reader.readChar()
        var x = 0.0
        var y = 0.0
        var w = 0.0
        var h = 0.0
        var kind = BubbleKind.DIALOG
        var shape = BubbleShape.OVAL
        var manual = false
        var profile: IntArray? = null

        if (reader.peekNonWs() != '}') {
            while (true) {
                val key = reader.readString()
                reader.expectChar(':')
                when (key) {
                    "x" -> x = reader.readNumber()
                    "y" -> y = reader.readNumber()
                    "w" -> w = reader.readNumber()
                    "h" -> h = reader.readNumber()
                    "kind" -> {
                        val kn = reader.readNullableString().orEmpty()
                        kind = BubbleKind.entries.firstOrNull { it.jsName.equals(kn, ignoreCase = true) } ?: BubbleKind.DIALOG
                    }
                    "shape" -> shape = if (reader.readNullableString()?.equals("rect", true) == true) BubbleShape.RECT else BubbleShape.OVAL
                    "manual" -> manual = reader.readBoolean()
                    "profile" -> profile = readIntArrayOrNull(reader)?.takeIf { it.size == 41 }
                    else -> reader.skipValue()
                }
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar('}')
        return if (w > 0.0 && h > 0.0) BubbleArea(x, y, w, h, kind, shape, profile, manual) else null
    }

    private fun readQueuedRegionObject(reader: StreamingJsonReader): QueuedRegion? {
        if (reader.peekNonWs() != '{') {
            reader.skipValue()
            return null
        }
        reader.readChar()
        var x = 0.0
        var y = 0.0
        var w = 0.0
        var h = 0.0
        var kind = BubbleKind.DIALOG
        var shape = BubbleShape.OVAL
        var manual = false
        var seedX = 0.0
        var seedY = 0.0
        var profile: IntArray? = null

        if (reader.peekNonWs() != '}') {
            while (true) {
                val key = reader.readString()
                reader.expectChar(':')
                when (key) {
                    "x" -> x = reader.readNumber()
                    "y" -> y = reader.readNumber()
                    "w" -> w = reader.readNumber()
                    "h" -> h = reader.readNumber()
                    "seedX" -> seedX = reader.readNumber()
                    "seedY" -> seedY = reader.readNumber()
                    "kind" -> {
                        val kn = reader.readNullableString().orEmpty()
                        kind = BubbleKind.entries.firstOrNull { it.jsName.equals(kn, ignoreCase = true) } ?: BubbleKind.DIALOG
                    }
                    "shape" -> shape = if (reader.readNullableString()?.equals("rect", true) == true) BubbleShape.RECT else BubbleShape.OVAL
                    "manual" -> manual = reader.readBoolean()
                    "profile" -> profile = readIntArrayOrNull(reader)?.takeIf { it.size == 41 }
                    else -> reader.skipValue()
                }
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar('}')
        return if (w > 0.0 && h > 0.0) {
            QueuedRegion(
                x = x,
                y = y,
                w = w,
                h = h,
                kind = kind,
                shape = shape,
                manual = manual,
                seedX = if (seedX == 0.0) x else seedX,
                seedY = if (seedY == 0.0) y else seedY,
                profile = profile
            )
        } else {
            null
        }
    }

    private fun readIntArrayOrNull(reader: StreamingJsonReader): IntArray? {
        if (reader.peekNonWs() != '[') {
            reader.skipValue()
            return null
        }
        reader.readChar()
        val list = ArrayList<Int>(41)
        if (reader.peekNonWs() != ']') {
            while (true) {
                list.add(reader.readNumber().toInt())
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar(']')
        return IntArray(list.size) { list[it] }
    }

    // --- Streaming Base64 encoder (File -> JSON Writer tanpa buffer besar di RAM) ---

    private fun streamFileAsBase64(file: File, writer: Writer) {
        BufferedInputStream(FileInputStream(file), 16 * 1024).use { input ->
            val buf = ByteArray(3 * 4096)
            val outChars = CharArray(4 * 4096)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                var i = 0
                var o = 0
                while (i + 3 <= read) {
                    val v = ((buf[i].toInt() and 0xFF) shl 16) or
                        ((buf[i + 1].toInt() and 0xFF) shl 8) or
                        (buf[i + 2].toInt() and 0xFF)
                    outChars[o++] = B64_ALPHABET[(v ushr 18) and 0x3F]
                    outChars[o++] = B64_ALPHABET[(v ushr 12) and 0x3F]
                    outChars[o++] = B64_ALPHABET[(v ushr 6) and 0x3F]
                    outChars[o++] = B64_ALPHABET[v and 0x3F]
                    i += 3
                }
                val rem = read - i
                if (rem == 1) {
                    val v = (buf[i].toInt() and 0xFF) shl 16
                    outChars[o++] = B64_ALPHABET[(v ushr 18) and 0x3F]
                    outChars[o++] = B64_ALPHABET[(v ushr 12) and 0x3F]
                    outChars[o++] = '='
                    outChars[o++] = '='
                } else if (rem == 2) {
                    val v = ((buf[i].toInt() and 0xFF) shl 16) or ((buf[i + 1].toInt() and 0xFF) shl 8)
                    outChars[o++] = B64_ALPHABET[(v ushr 18) and 0x3F]
                    outChars[o++] = B64_ALPHABET[(v ushr 12) and 0x3F]
                    outChars[o++] = B64_ALPHABET[(v ushr 6) and 0x3F]
                    outChars[o++] = '='
                }
                writer.write(outChars, 0, o)
            }
        }
    }

    private fun writeLayerJson(w: Writer, l: TextLayer) {
        val alignStr = when (l.align) {
            TextAlignMode.LEFT -> "left"
            TextAlignMode.CENTER -> "center"
            TextAlignMode.RIGHT -> "right"
        }
        w.write("{\"id\":")
        writeJsonString(w, l.id)
        w.write(",\"text\":")
        writeJsonString(w, l.text)
        w.write(",\"x\":${l.x},\"y\":${l.y},\"w\":${l.w},\"font\":")
        writeJsonString(w, l.fontFamily)
        w.write(",\"size\":${l.size},\"preferredSize\":${l.preferredSize}")
        w.write(",\"bold\":${l.bold},\"italic\":${l.italic},\"underline\":${l.underline},\"allCaps\":${l.allCaps}")
        w.write(",\"leading\":${l.leading},\"tracking\":${l.tracking},\"align\":\"$alignStr\"")
        w.write(",\"opacity\":${l.opacity},\"color\":\"${argbToHex(l.colorArgb)}\"")
        w.write(",\"gradient\":${l.gradient},\"gradientMidEnabled\":${l.gradientMidEnabled},\"gradientMid\":\"${argbToHex(l.gradientMidArgb)}\",\"gradientTo\":\"${argbToHex(l.gradientToArgb)}\",\"gradientAngle\":${l.gradientAngle}")
        w.write(",\"stroke\":${l.stroke},\"strokeSize\":${l.strokeSize},\"strokeColor\":\"${argbToHex(l.strokeColorArgb)}\"")
        w.write(",\"strokeGradient\":${l.strokeGradient},\"strokeGradientTo\":\"${argbToHex(l.strokeGradientToArgb)}\",\"strokeGradientAngle\":${l.strokeGradientAngle}")
        w.write(",\"stroke2\":${l.stroke2},\"stroke2Size\":${l.stroke2Size},\"stroke2Color\":\"${argbToHex(l.stroke2ColorArgb)}\"")
        w.write(",\"glow\":${l.glow},\"glowColor\":\"${argbToHex(l.glowColorArgb)}\",\"glowRadius\":${l.glowRadius},\"glowOpacity\":${l.glowOpacity}")
        w.write(",\"extrudeSteps\":${l.extrudeSteps},\"extrudeOffsetX\":${l.extrudeOffsetX},\"extrudeOffsetY\":${l.extrudeOffsetY},\"extrudeColor\":\"${argbToHex(l.extrudeColorArgb)}\"")
        w.write(",\"shadow\":${l.shadow},\"shadowColor\":\"${argbToHex(l.shadowColorArgb)}\",\"blur\":${l.shadowBlur},\"offset\":${l.shadowX},\"shadowY\":${l.shadowY}")
        w.write(",\"blendMode\":\"${l.blendMode.jsName}\",\"horizontalScale\":${l.horizontalScale},\"verticalScale\":${l.verticalScale},\"skewX\":${l.skewX}")
        w.write(",\"flow\":\"${l.flow.jsName}\",\"rowCount\":${l.rowCount},\"coverage\":${l.coverage}")
        w.write(",\"warp\":\"${l.warp.jsName}\",\"bend\":${l.bend},\"angle\":${l.angle},\"visible\":${l.visible}")
        w.write(",\"kind\":\"${l.kind.jsName}\",\"quad\":")
        val q = l.quad
        if (q == null || q.size != 8) {
            w.write("null")
        } else {
            w.write("[[${q[0]},${q[1]}],[${q[2]},${q[3]}],[${q[4]},${q[5]}],[${q[6]},${q[7]}]]")
        }
        w.write(",\"bubble\":")
        val b = l.bubble
        if (b == null) {
            w.write("null")
        } else {
            w.write("{\"x\":${b.x},\"y\":${b.y},\"w\":${b.w},\"h\":${b.h},\"kind\":\"${b.kind.jsName}\",\"shape\":\"${if (b.shape == BubbleShape.RECT) "rect" else "oval"}\",\"manual\":${b.manual},\"profile\":")
            writeIntArrayOrNull(w, b.profile)
            w.write("}")
        }
        w.write("}")
    }

    private fun writePanelJson(w: Writer, p: PanelLayer) {
        w.write("{\"id\":")
        writeJsonString(w, p.id)
        w.write(",\"x\":${p.x},\"y\":${p.y},\"w\":${p.w},\"h\":${p.h}")
        w.write(",\"cornerStyle\":\"${p.cornerStyle.jsName}\",\"cornerRadius\":${p.cornerRadius}")
        w.write(",\"colorTop\":\"${argbToHex(p.colorTopArgb)}\",\"colorBottom\":\"${argbToHex(p.colorBottomArgb)}\",\"gradientAngle\":${p.gradientAngle}")
        w.write(",\"glassOpacity\":${p.glassOpacity}")
        w.write(",\"borderWidth\":${p.borderWidth},\"borderColor\":\"${argbToHex(p.borderColorArgb)}\"")
        w.write(",\"glowRadius\":${p.glowRadius},\"glowColor\":\"${argbToHex(p.glowColorArgb)}\",\"glowOpacity\":${p.glowOpacity}")
        w.write(",\"scanlineEnabled\":${p.scanlineEnabled},\"scanlineSpacing\":${p.scanlineSpacing},\"scanlineOpacity\":${p.scanlineOpacity}")
        w.write(",\"visible\":${p.visible}}")
    }

    private fun readPanelObject(reader: StreamingJsonReader): PanelLayer? {
        if (reader.peekNonWs() != '{') {
            reader.skipValue()
            return null
        }
        reader.readChar()
        var id = UUID.randomUUID().toString()
        var x = 180.0
        var y = 180.0
        var w = 360.0
        var h = 200.0
        var cornerStyle = PanelCornerStyle.BEVEL_45
        var cornerRadius = 18f
        var colorTopArgb = 0xFF133B70.toInt()
        var colorBottomArgb = 0xFF091B3A.toInt()
        var gradientAngle = 90f
        var glassOpacity = 82
        var borderWidth = 2.5f
        var borderColorArgb = 0xFF38BDF8.toInt()
        var glowRadius = 12f
        var glowColorArgb = 0xFF0EA5E9.toInt()
        var glowOpacity = 65
        var scanlineEnabled = true
        var scanlineSpacing = 6
        var scanlineOpacity = 16
        var visible = true

        if (reader.peekNonWs() != '}') {
            while (true) {
                val key = reader.readString()
                reader.expectChar(':')
                when (key) {
                    "id" -> id = reader.readNullableString()?.takeIf { it.isNotBlank() } ?: id
                    "x" -> x = reader.readNumber()
                    "y" -> y = reader.readNumber()
                    "w" -> w = reader.readNumber().coerceAtLeast(16.0)
                    "h" -> h = reader.readNumber().coerceAtLeast(16.0)
                    "cornerStyle" -> cornerStyle = PanelCornerStyle.fromJsName(reader.readNullableString().orEmpty())
                    "cornerRadius" -> cornerRadius = reader.readNumber().toFloat().coerceIn(0f, 300f)
                    "colorTop" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> colorTopArgb = c } }
                    "colorBottom" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> colorBottomArgb = c } }
                    "gradientAngle" -> gradientAngle = reader.readNumber().toFloat()
                    "glassOpacity" -> glassOpacity = TextEffectLimits.clampOpacity(reader.readNumber().toInt())
                    "borderWidth" -> borderWidth = reader.readNumber().toFloat().coerceIn(0f, 40f)
                    "borderColor" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> borderColorArgb = c } }
                    "glowRadius" -> glowRadius = TextEffectLimits.clampGlowRadius(reader.readNumber().toFloat())
                    "glowColor" -> reader.readNullableString()?.let { parseHexToArgb(it)?.let { c -> glowColorArgb = c } }
                    "glowOpacity" -> glowOpacity = TextEffectLimits.clampOpacity(reader.readNumber().toInt())
                    "scanlineEnabled" -> scanlineEnabled = reader.readBoolean()
                    "scanlineSpacing" -> scanlineSpacing = reader.readNumber().toInt().coerceIn(2, 40)
                    "scanlineOpacity" -> scanlineOpacity = TextEffectLimits.clampOpacity(reader.readNumber().toInt())
                    "visible" -> visible = reader.readBoolean()
                    else -> reader.skipValue()
                }
                if (reader.peekNonWs() == ',') reader.readChar() else break
            }
        }
        reader.expectChar('}')
        return PanelLayer(
            id = id,
            x = x,
            y = y,
            w = w,
            h = h,
            cornerStyle = cornerStyle,
            cornerRadius = cornerRadius,
            colorTopArgb = colorTopArgb,
            colorBottomArgb = colorBottomArgb,
            gradientAngle = gradientAngle,
            glassOpacity = glassOpacity,
            borderWidth = borderWidth,
            borderColorArgb = borderColorArgb,
            glowRadius = glowRadius,
            glowColorArgb = glowColorArgb,
            glowOpacity = glowOpacity,
            scanlineEnabled = scanlineEnabled,
            scanlineSpacing = scanlineSpacing,
            scanlineOpacity = scanlineOpacity,
            visible = visible
        )
    }

    private fun writeQueuedRegionJson(w: Writer, r: QueuedRegion) {
        w.write("{\"x\":${r.x},\"y\":${r.y},\"w\":${r.w},\"h\":${r.h},\"seedX\":${r.seedX},\"seedY\":${r.seedY},\"kind\":\"${r.kind.jsName}\",\"shape\":\"${if (r.shape == BubbleShape.RECT) "rect" else "oval"}\",\"manual\":${r.manual},\"profile\":")
        writeIntArrayOrNull(w, r.profile)
        w.write("}")
    }

    private fun writeIntArrayOrNull(w: Writer, arr: IntArray?) {
        if (arr == null) {
            w.write("null")
            return
        }
        w.write("[")
        for (i in arr.indices) {
            if (i > 0) w.write(",")
            w.write(arr[i].toString())
        }
        w.write("]")
    }

    private fun writeJsonString(w: Writer, s: String) {
        w.write("\"")
        for (ch in s) {
            when (ch) {
                '"' -> w.write("\\\"")
                '\\' -> w.write("\\\\")
                '\n' -> w.write("\\n")
                '\r' -> w.write("\\r")
                '\t' -> w.write("\\t")
                else -> if (ch.code < 0x20) w.write(String.format("\\u%04x", ch.code)) else w.write(ch.code)
            }
        }
        w.write("\"")
    }

    /**
     * Pembaca JSON streaming Kotlin murni di atas [Reader].
     * Mampu mendekode string Base64 raksasa langsung ke [File] dan melewati field besar tanpa RAM.
     */
    private class StreamingJsonReader(private val reader: Reader) {
        private var pushed: Int = -2

        private fun nextChar(): Int {
            if (pushed != -2) {
                val c = pushed
                pushed = -2
                return c
            }
            return reader.read()
        }

        private fun unread(c: Int) {
            pushed = c
        }

        fun peekNonWs(): Char {
            while (true) {
                val c = nextChar()
                if (c == -1) throw IllegalArgumentException("JSON terpotong sebelum selesai.")
                val ch = c.toChar()
                if (!ch.isWhitespace()) {
                    unread(c)
                    return ch
                }
            }
        }

        fun readChar(): Char {
            val c = nextChar()
            if (c == -1) throw IllegalArgumentException("JSON terpotong.")
            return c.toChar()
        }

        fun expectChar(expected: Char) {
            val actual = peekNonWs()
            if (actual != expected) {
                throw IllegalArgumentException("Format .inkora tidak valid: harap '$expected', dapat '$actual'.")
            }
            readChar()
        }

        fun readNullableString(): String? {
            if (peekNonWs() == 'n') {
                expectLiteral("null")
                return null
            }
            return readString()
        }

        fun readString(): String {
            expectChar('"')
            val sb = StringBuilder()
            while (true) {
                val c = nextChar()
                if (c == -1) throw IllegalArgumentException("String JSON tidak ditutup.")
                val ch = c.toChar()
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    val esc = readChar()
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            val hex = CharArray(4) { readChar() }
                            sb.append(String(hex).toInt(16).toChar())
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
        }

        /**
         * Streaming Base64 langsung dari nilai string JSON `"data:image/...;base64,..."` ke [outFile]
         * tanpa pernah menampung seluruh string di heap JVM.
         */
        fun streamBase64StringToFile(outFile: File) {
            expectChar('"')
            // Lewati prefix data URL sampai koma (jika diawali "data:")
            val probe = StringBuilder(64)
            var foundComma = false
            var ended = false
            while (probe.length < 64) {
                val c = nextChar()
                if (c == -1) throw IllegalArgumentException("Data gambar Base64 terpotong.")
                val ch = c.toChar()
                if (ch == '"') {
                    ended = true
                    break
                }
                if (ch == ',') {
                    foundComma = true
                    break
                }
                probe.append(ch)
            }

            BufferedOutputStream(FileOutputStream(outFile), 16 * 1024).use { out ->
                val quad = IntArray(4)
                var qIdx = 0
                var padCount = 0

                fun feedChar(ch: Char) {
                    if (ch == '=') {
                        quad[qIdx++] = 0
                        padCount++
                    } else {
                        val code = ch.code
                        if (code < 128) {
                            val v = b64DecodeTable[code]
                            if (v >= 0) quad[qIdx++] = v
                        }
                    }
                    if (qIdx == 4) {
                        val triple = (quad[0] shl 18) or (quad[1] shl 12) or (quad[2] shl 6) or quad[3]
                        out.write((triple ushr 16) and 0xFF)
                        if (padCount < 2) out.write((triple ushr 8) and 0xFF)
                        if (padCount < 1) out.write(triple and 0xFF)
                        qIdx = 0
                        padCount = 0
                    }
                }

                // Jika bukan data URL (tidak ada koma di 64 char awal), umpankan char probe sebagai Base64
                if (!foundComma) {
                    for (i in 0 until probe.length) feedChar(probe[i])
                }
                if (!ended) {
                    while (true) {
                        val c = nextChar()
                        if (c == -1) throw IllegalArgumentException("Data gambar Base64 terpotong.")
                        val ch = c.toChar()
                        if (ch == '"') break
                        if (ch == '\\') {
                            val esc = readChar()
                            if (esc == '/') feedChar('/')
                        } else {
                            feedChar(ch)
                        }
                    }
                }
                out.flush()
            }
        }

        fun readNumber(): Double {
            peekNonWs()
            val sb = StringBuilder()
            while (true) {
                val c = nextChar()
                if (c == -1) break
                val ch = c.toChar()
                if (ch in "-+0123456789.eE") {
                    sb.append(ch)
                } else {
                    unread(c)
                    break
                }
            }
            return sb.toString().toDoubleOrNull()
                ?: throw IllegalArgumentException("Angka JSON tidak valid: $sb")
        }

        fun readBoolean(): Boolean {
            return when (peekNonWs()) {
                't' -> {
                    expectLiteral("true")
                    true
                }
                'f' -> {
                    expectLiteral("false")
                    false
                }
                else -> throw IllegalArgumentException("Harap boolean JSON.")
            }
        }

        fun skipValue() {
            when (peekNonWs()) {
                '"' -> {
                    readChar()
                    while (true) {
                        val c = nextChar()
                        if (c == -1) throw IllegalArgumentException("String JSON terpotong.")
                        val ch = c.toChar()
                        if (ch == '"') break
                        if (ch == '\\') readChar()
                    }
                }
                '{' -> {
                    readChar()
                    if (peekNonWs() != '}') {
                        while (true) {
                            readString()
                            expectChar(':')
                            skipValue()
                            if (peekNonWs() == ',') readChar() else break
                        }
                    }
                    expectChar('}')
                }
                '[' -> {
                    readChar()
                    if (peekNonWs() != ']') {
                        while (true) {
                            skipValue()
                            if (peekNonWs() == ',') readChar() else break
                        }
                    }
                    expectChar(']')
                }
                't' -> expectLiteral("true")
                'f' -> expectLiteral("false")
                'n' -> expectLiteral("null")
                else -> readNumber()
            }
        }

        private fun expectLiteral(lit: String) {
            peekNonWs()
            for (expected in lit) {
                val actual = readChar()
                if (actual != expected) {
                    throw IllegalArgumentException("Token JSON tidak valid (harap '$lit').")
                }
            }
        }
    }
}
