package id.impura.inkora.editor

import android.content.Context
import android.graphics.Typeface
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.BubbleMetadataDto
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.WarpKind
import java.io.File
import java.util.UUID

/**
 * 8 pola pemenggalan baris dari `typeset.js` (`flowNames`).
 */
enum class TextFlow(val jsName: String, val labelId: String) {
    AUTO("auto", "Otomatis"),
    OVAL("oval", "Oval"),
    BOX("box", "Kotak"),
    DIAMOND("diamond", "Berlian"),
    PYRAMID("pyramid", "Piramida"),
    REVERSE("reverse", "Terbalik"),
    HOURGLASS("hourglass", "Jam pasir"),
    MANUAL("manual", "Manual");

    companion object {
        fun fromJsName(name: String): TextFlow =
            entries.firstOrNull { it.jsName.equals(name, ignoreCase = true) } ?: AUTO
    }
}

enum class TextAlignMode(val labelId: String) {
    LEFT("Kiri"),
    CENTER("Tengah"),
    RIGHT("Kanan")
}

enum class EditorTool(val labelId: String) {
    SELECT("Pilih"),
    CLEAN("Bersih"),
    REPAIR("Pulihkan"),
    BRUSH("Kuas"),
    MULTI("Multi"),
    TEXT("Teks"),
    EYEDROPPER("Pipet")
}

enum class MultiPickMode(val labelId: String) {
    TAP("Ketuk"),
    AREA("Area"),
    SCAN("Pindai")
}

data class MultiSettings(
    val pickMode: MultiPickMode = MultiPickMode.SCAN,
    val rtl: Boolean = false,
    val areaKind: BubbleKind = BubbleKind.DIALOG,
    val tolerance: Int = 32,
    val autoClean: Boolean = true,
    val autoFit: Boolean = true,
    val autoStyles: Boolean = true
)

enum class RepairSelectionShape(val labelId: String) {
    BRUSH("Kuas"),
    RECT("Kotak")
}

data class RepairSettings(
    val shape: RepairSelectionShape = RepairSelectionShape.BRUSH,
    val brushSize: Int = 36,
    val combineStrokes: Boolean = true,
    val mode: id.impura.inkora.nativebridge.RepairTargetMode = id.impura.inkora.nativebridge.RepairTargetMode.ALL,
    val method: id.impura.inkora.nativebridge.RepairMethod = id.impura.inkora.nativebridge.RepairMethod.AUTO,
    val threshold: Float = 42f,
    val seal: Int = 5,
    val spread: Int = 0
)

enum class BrushMode(val labelId: String) {
    PAINT("Cat"),
    CLONE("Kloning")
}

data class BrushSettings(
    val mode: BrushMode = BrushMode.PAINT,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val size: Int = 28,
    val opacity: Int = 100,
    val softness: Int = 20
)

/**
 * Metadata area balon yang terikat pada sebuah [TextLayer] (koordinat gambar asli).
 */
data class BubbleArea(
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    val kind: BubbleKind = BubbleKind.DIALOG,
    val shape: BubbleShape = BubbleShape.OVAL,
    val profile: IntArray? = null,
    val manual: Boolean = false,
    val limitPx: Int = 1500
) {
    fun containsApprox(px: Double, py: Double): Boolean {
        return kotlin.math.abs(px - x) <= w * 0.5 && kotlin.math.abs(py - y) <= h * 0.5
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BubbleArea) return false
        return x == other.x &&
            y == other.y &&
            w == other.w &&
            h == other.h &&
            kind == other.kind &&
            shape == other.shape &&
            manual == other.manual &&
            limitPx == other.limitPx &&
            (profile?.contentEquals(other.profile) ?: (other.profile == null))
    }

    override fun hashCode(): Int {
        var r = x.hashCode()
        r = 31 * r + y.hashCode()
        r = 31 * r + w.hashCode()
        r = 31 * r + h.hashCode()
        r = 31 * r + kind.hashCode()
        r = 31 * r + shape.hashCode()
        r = 31 * r + manual.hashCode()
        r = 31 * r + limitPx
        r = 31 * r + (profile?.contentHashCode() ?: 0)
        return r
    }

    companion object {
        fun fromMetadata(meta: BubbleMetadataDto): BubbleArea = BubbleArea(
            x = meta.x,
            y = meta.y,
            w = meta.w,
            h = meta.h,
            kind = meta.kind,
            shape = meta.shape,
            profile = meta.profile?.takeIf { it.size == 41 }?.copyOf(),
            manual = false
        )
    }
}

/**
 * Satu layer teks di halaman editor.
 *
 * Seluruh koordinat `(x, y, w)` berada dalam **resolusi piksel gambar asli** (`(x, y)` = titik tengah).
 * `quad` adalah 8 nilai `Double` (4 titik `[x0, y0, x1, y1, x2, y2, x3, y3]` relatif `[-0.5..0.5]`).
 */
data class TextLayer(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "Teks baru",
    val x: Double,
    val y: Double,
    val w: Double = 220.0,
    val fontFamily: String = BundledFont.INKORA_COMIC.familyName,
    val size: Int = 28,
    val preferredSize: Int = 28,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val leading: Int = 116,
    val tracking: Int = 0,
    val align: TextAlignMode = TextAlignMode.CENTER,
    val opacity: Int = 100,
    val colorArgb: Int = 0xFF1B2336.toInt(),
    val gradient: Boolean = false,
    val gradientToArgb: Int = 0xFF305FF1.toInt(),
    val gradientAngle: Float = 90f,
    val stroke: Boolean = false,
    val strokeSize: Int = 3,
    val strokeColorArgb: Int = 0xFFFFFFFF.toInt(),
    val strokeGradient: Boolean = false,
    val strokeGradientToArgb: Int = 0xFF121429.toInt(),
    val strokeGradientAngle: Float = 90f,
    val shadow: Boolean = false,
    val shadowColorArgb: Int = 0x99000000.toInt(),
    val shadowBlur: Float = 4f,
    val shadowX: Float = 2f,
    val shadowY: Float = 2f,
    val flow: TextFlow = TextFlow.AUTO,
    val rowCount: Int = 0,
    val coverage: Int = 76,
    val warp: WarpKind = WarpKind.NONE,
    val bend: Int = 50,
    val quad: DoubleArray? = null,
    val angle: Float = 0f,
    val visible: Boolean = true,
    val kind: BubbleKind = BubbleKind.DIALOG,
    val bubble: BubbleArea? = null,
    val rows: List<String>? = null
) {
    val hasWarpOrQuad: Boolean
        get() = (warp != WarpKind.NONE && bend != 0) || quad != null

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TextLayer) return false
        return id == other.id &&
            text == other.text &&
            x == other.x &&
            y == other.y &&
            w == other.w &&
            fontFamily == other.fontFamily &&
            size == other.size &&
            preferredSize == other.preferredSize &&
            bold == other.bold &&
            italic == other.italic &&
            underline == other.underline &&
            leading == other.leading &&
            tracking == other.tracking &&
            align == other.align &&
            opacity == other.opacity &&
            colorArgb == other.colorArgb &&
            gradient == other.gradient &&
            gradientToArgb == other.gradientToArgb &&
            gradientAngle == other.gradientAngle &&
            stroke == other.stroke &&
            strokeSize == other.strokeSize &&
            strokeColorArgb == other.strokeColorArgb &&
            strokeGradient == other.strokeGradient &&
            strokeGradientToArgb == other.strokeGradientToArgb &&
            strokeGradientAngle == other.strokeGradientAngle &&
            shadow == other.shadow &&
            shadowColorArgb == other.shadowColorArgb &&
            shadowBlur == other.shadowBlur &&
            shadowX == other.shadowX &&
            shadowY == other.shadowY &&
            flow == other.flow &&
            rowCount == other.rowCount &&
            coverage == other.coverage &&
            warp == other.warp &&
            bend == other.bend &&
            (quad?.contentEquals(other.quad) ?: (other.quad == null)) &&
            angle == other.angle &&
            visible == other.visible &&
            kind == other.kind &&
            bubble == other.bubble &&
            rows == other.rows
    }

    override fun hashCode(): Int {
        var r = id.hashCode()
        r = 31 * r + text.hashCode()
        r = 31 * r + x.hashCode()
        r = 31 * r + y.hashCode()
        r = 31 * r + w.hashCode()
        r = 31 * r + fontFamily.hashCode()
        r = 31 * r + size
        r = 31 * r + colorArgb
        r = 31 * r + flow.hashCode()
        r = 31 * r + rowCount
        r = 31 * r + warp.hashCode()
        r = 31 * r + bend
        r = 31 * r + (quad?.contentHashCode() ?: 0)
        r = 31 * r + angle.hashCode()
        r = 31 * r + (rows?.hashCode() ?: 0)
        return r
    }

    companion object {
        fun defaultQuad(): DoubleArray = doubleArrayOf(
            -0.5, -0.5,
            0.5, -0.5,
            0.5, 0.5,
            -0.5, 0.5
        )
    }
}

/** 14 swatch warna resmi palet Inkora (`colors.js`). */
val INKORA_PALETTE_ARGB: List<Int> = listOf(
    0xFF1B2336.toInt(),
    0xFF000000.toInt(),
    0xFFFFFFFF.toInt(),
    0xFF305FF1.toInt(),
    0xFF12A8CB.toInt(),
    0xFF1E8E5A.toInt(),
    0xFFE5A100.toInt(),
    0xFFF06422.toInt(),
    0xFFC5354E.toInt(),
    0xFF8B3DFF.toInt(),
    0xFFEC4899.toInt(),
    0xFF626E82.toInt(),
    0xFF121429.toInt(),
    0xFFFFF1E5.toInt()
)

fun warpLabelIndonesian(kind: WarpKind): String = when (kind) {
    WarpKind.NONE -> "Normal"
    WarpKind.ARC -> "Busur"
    WarpKind.WAVE -> "Gelombang"
    WarpKind.BULGE -> "Cembung"
    WarpKind.FLAG -> "Bendera"
    WarpKind.RISE -> "Miring"
    WarpKind.FAN -> "Kipas"
    WarpKind.PINCH -> "Cekung"
}

/**
 * Pengelola 7 font lokal di `assets/fonts/` + font pengguna (`.ttf`/`.otf`) di `filesDir/fonts/`
 * + fallback nama font desktop web dari [BundledFont.resolveWebSystemFallback].
 */
class InkoraFontManager(private val context: Context) {
    private val cache = HashMap<String, Typeface>()
    private val userFontsDir: File = File(context.filesDir, "fonts").apply { mkdirs() }

    /** Daftar nama keluarga font yang tersedia untuk picker UI. */
    fun availableFamilies(): List<String> {
        val bundled = listOf(
            BundledFont.INKORA_COMIC.familyName,
            BundledFont.DM_SANS_REGULAR.familyName,
            BundledFont.BEBAS_NEUE.familyName,
            BundledFont.CAVEAT.familyName,
            BundledFont.BARLOW_CONDENSED.familyName,
            BundledFont.LORA.familyName
        )
        val user = userFontsDir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".ttf", true) || it.name.endsWith(".otf", true)) }
            ?.map { it.nameWithoutExtension }
            ?.sorted()
            .orEmpty()
        return (bundled + user).distinct()
    }

    /** Menyimpan font `.ttf`/`.otf` pilihan pengguna ke `filesDir/fonts/` dan mengembalikan nama keluarganya. */
    fun importFont(displayName: String, bytes: ByteArray): Result<String> = runCatching {
        val cleanName = displayName.replace(Regex("[^a-zA-Z0-9._ -]"), "_").ifBlank { "CustomFont.ttf" }
        val ext = if (cleanName.endsWith(".otf", true)) ".otf" else ".ttf"
        val base = cleanName.substringBeforeLast('.').ifBlank { "CustomFont" }
        val target = File(userFontsDir, "$base$ext")
        target.writeBytes(bytes)
        // Verifikasi bahwa file benar-benar valid sebagai Typeface Android
        val tf = Typeface.createFromFile(target)
        cache["$base:0"] = tf
        base
    }

    /** Memuat [Typeface] dengan dukungan bold/italic, font lokal, font impor, dan fallback preset web. */
    fun resolveTypeface(familyName: String, bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val key = "${familyName.trim().lowercase()}:$style"
        cache[key]?.let { return it }

        val base = loadBaseTypeface(familyName, bold)
        val styled = if (style == Typeface.NORMAL) base else Typeface.create(base, style)
        cache[key] = styled
        return styled
    }

    private fun loadBaseTypeface(familyName: String, preferBold: Boolean): Typeface {
        val normalized = familyName.trim()

        // 1) Cocokkan 7 font bawaan di assets/fonts/
        val matchingBundled = BundledFont.entries.filter {
            it.familyName.equals(normalized, ignoreCase = true)
        }
        if (matchingBundled.isNotEmpty()) {
            val chosen = if (preferBold) {
                matchingBundled.firstOrNull { it.isBoldVariant } ?: matchingBundled.first()
            } else {
                matchingBundled.firstOrNull { !it.isBoldVariant } ?: matchingBundled.first()
            }
            return runCatching {
                Typeface.createFromAsset(context.assets, chosen.assetPath)
            }.getOrDefault(Typeface.SANS_SERIF)
        }

        // 2) Cocokkan font pengguna di filesDir/fonts/
        val userFile = userFontsDir.listFiles()?.firstOrNull {
            it.isFile && it.nameWithoutExtension.equals(normalized, ignoreCase = true)
        }
        if (userFile != null) {
            return runCatching { Typeface.createFromFile(userFile) }.getOrDefault(Typeface.SANS_SERIF)
        }

        // 3) Fallback preset font desktop web (Arial, Georgia, Verdana, Times New Roman, Courier New)
        return when (BundledFont.resolveWebSystemFallback(normalized)) {
            BundledFont.Companion.SystemFallbackKind.SANS_SERIF -> Typeface.SANS_SERIF
            BundledFont.Companion.SystemFallbackKind.SERIF -> Typeface.SERIF
            BundledFont.Companion.SystemFallbackKind.MONOSPACE -> Typeface.MONOSPACE
            null -> Typeface.SANS_SERIF
        }
    }
}
