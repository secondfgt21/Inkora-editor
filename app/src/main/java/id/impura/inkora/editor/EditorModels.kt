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

enum class RepairEngineMode(val labelId: String) {
    STANDARD("Standar"),
    GRADIENT_PANEL("Panel Gradasi"),
    SMART_PLUS("Smart+"),
    AI_LAMA("AI LaMa")
}

data class RepairDirectionLine(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float
) {
    val angleDeg: Float
        get() = RepairDirectionMath.computeAngleDeg(x0, y0, x1, y1)
}

object RepairDirectionMath {
    fun computeAngleDeg(x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = (x1 - x0).toDouble()
        val dy = (y1 - y0).toDouble()
        if (kotlin.math.hypot(dx, dy) < 1e-4) return 0f
        var deg = Math.toDegrees(kotlin.math.atan2(dy, dx)).toFloat()
        if (deg > 180f) deg -= 360f
        if (deg <= -180f) deg += 360f
        return deg
    }
}

data class RepairSettings(
    val engineMode: RepairEngineMode = RepairEngineMode.STANDARD,
    val protectFrame: Boolean = true,
    val adaptiveAutoInk: Boolean = false,
    val outlinedTextMode: Boolean = false,
    val shape: RepairSelectionShape = RepairSelectionShape.BRUSH,
    val brushSize: Int = 36,
    val combineStrokes: Boolean = true,
    val mode: id.impura.inkora.nativebridge.RepairTargetMode = id.impura.inkora.nativebridge.RepairTargetMode.ALL,
    val method: id.impura.inkora.nativebridge.RepairMethod = id.impura.inkora.nativebridge.RepairMethod.AUTO,
    val threshold: Float = 42f,
    val seal: Int = 5,
    val spread: Int = 0,
    val searchRadius: Int = 48,
    val featherPx: Int = 3,
    val directionPickMode: Boolean = false,
    val directionLine: RepairDirectionLine? = null,
    val colorKeyMode: Boolean = false,
    val colorKeyArgb: Int = 0xFFFFD54B.toInt(),
    val colorKeyTolerance: Float = 0.20f,
    val colorKeyFeather: Int = 1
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
    val softness: Int = 20,
    val feather: Int = 35,
    val cloneAligned: Boolean = true,
    val cloneFlipH: Boolean = false,
    val cloneFlipV: Boolean = false,
    val cloneRotationDeg: Int = 0
)

/**
 * Mode blend layer teks kompatibel `minSdk = 26` via [android.graphics.PorterDuff.Mode]
 * (tanpa ketergantungan API 29+ `android.graphics.BlendMode`).
 */
enum class LayerBlendMode(val jsName: String, val labelId: String) {
    NORMAL("normal", "Normal"),
    SCREEN("screen", "Screen"),
    ADD("add", "Add / Glow"),
    MULTIPLY("multiply", "Multiply"),
    OVERLAY("overlay", "Overlay");

    fun toPorterDuffMode(): android.graphics.PorterDuff.Mode = when (this) {
        NORMAL -> android.graphics.PorterDuff.Mode.SRC_OVER
        SCREEN -> android.graphics.PorterDuff.Mode.SCREEN
        ADD -> android.graphics.PorterDuff.Mode.ADD
        MULTIPLY -> android.graphics.PorterDuff.Mode.MULTIPLY
        OVERLAY -> android.graphics.PorterDuff.Mode.OVERLAY
    }

    companion object {
        fun fromJsName(name: String): LayerBlendMode =
            entries.firstOrNull { it.jsName.equals(name, ignoreCase = true) } ?: NORMAL
    }
}

/** Helper murni untuk membatasi parameter efek teks & kuas V2 secara aman. */
object TextEffectLimits {
    fun clampOpacity(value: Int): Int = value.coerceIn(0, 100)
    fun clampFeatherPct(value: Int): Int = value.coerceIn(0, 100)
    fun clampScale(value: Float): Float = if (value.isFinite()) value.coerceIn(0.4f, 2.5f) else 1f
    fun clampSkewX(value: Float): Float = if (value.isFinite()) value.coerceIn(-0.85f, 0.85f) else 0f
    fun clampStroke2Size(value: Int): Int = value.coerceIn(0, 100)
    fun clampGlowRadius(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 120f) else 0f
    fun clampExtrudeSteps(value: Int): Int = value.coerceIn(0, 32)
    fun clampExtrudeOffset(value: Float): Float = if (value.isFinite()) value.coerceIn(-40f, 40f) else 0f
    fun clampSearchRadius(value: Int): Int = value.coerceIn(24, 96)
    fun clampColorKeyTolerance(value: Float): Float = if (value.isFinite()) value.coerceIn(0.03f, 0.75f) else 0.20f
    fun normalizeRotation90(deg: Int): Int {
        val m = ((deg % 360) + 360) % 360
        return when (m) {
            90, 180, 270 -> m
            else -> 0
        }
    }
}

enum class PanelCornerStyle(val jsName: String, val labelId: String) {
    RECT("rect", "Persegi"),
    ROUNDED("rounded", "Rounded"),
    BEVEL_45("bevel45", "Bevel 45°");

    companion object {
        fun fromJsName(name: String): PanelCornerStyle =
            entries.firstOrNull { it.jsName.equals(name, ignoreCase = true) } ?: BEVEL_45
    }
}

/**
 * Layer vektor panel sistem transparan (`Rebuild Panel Sistem`) yang dirender di bawah [TextLayer].
 * Koordinat `(x, y)` adalah titik tengah dan `(w, h)` adalah ukuran dalam piksel gambar asli.
 */
data class PanelLayer(
    val id: String = UUID.randomUUID().toString(),
    val x: Double,
    val y: Double,
    val w: Double = 360.0,
    val h: Double = 200.0,
    val cornerStyle: PanelCornerStyle = PanelCornerStyle.BEVEL_45,
    val cornerRadius: Float = 18f,
    val colorTopArgb: Int = 0xFF133B70.toInt(),
    val colorBottomArgb: Int = 0xFF091B3A.toInt(),
    val gradientAngle: Float = 90f,
    val glassOpacity: Int = 82,
    val borderWidth: Float = 2.5f,
    val borderColorArgb: Int = 0xFF38BDF8.toInt(),
    val glowRadius: Float = 12f,
    val glowColorArgb: Int = 0xFF0EA5E9.toInt(),
    val glowOpacity: Int = 65,
    val scanlineEnabled: Boolean = true,
    val scanlineSpacing: Int = 6,
    val scanlineOpacity: Int = 16,
    val visible: Boolean = true
) {
    fun containsPoint(px: Double, py: Double): Boolean {
        return kotlin.math.abs(px - x) <= w * 0.5 && kotlin.math.abs(py - y) <= h * 0.5
    }
}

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
    val allCaps: Boolean = false,
    val leading: Int = 116,
    val tracking: Int = 0,
    val align: TextAlignMode = TextAlignMode.CENTER,
    val opacity: Int = 100,
    val colorArgb: Int = 0xFF1B2336.toInt(),
    val gradient: Boolean = false,
    val gradientMidEnabled: Boolean = false,
    val gradientMidArgb: Int = 0xFF12A8CB.toInt(),
    val gradientToArgb: Int = 0xFF305FF1.toInt(),
    val gradientAngle: Float = 90f,
    val stroke: Boolean = false,
    val strokeSize: Int = 3,
    val strokeColorArgb: Int = 0xFFFFFFFF.toInt(),
    val strokeGradient: Boolean = false,
    val strokeGradientToArgb: Int = 0xFF121429.toInt(),
    val strokeGradientAngle: Float = 90f,
    val stroke2: Boolean = false,
    val stroke2Size: Int = 4,
    val stroke2ColorArgb: Int = 0xFF000000.toInt(),
    val glow: Boolean = false,
    val glowColorArgb: Int = 0xFF00E5FF.toInt(),
    val glowRadius: Float = 10f,
    val glowOpacity: Int = 85,
    val extrudeSteps: Int = 0,
    val extrudeOffsetX: Float = 1.5f,
    val extrudeOffsetY: Float = 1.5f,
    val extrudeColorArgb: Int = 0xFF121429.toInt(),
    val shadow: Boolean = false,
    val shadowColorArgb: Int = 0x99000000.toInt(),
    val shadowBlur: Float = 4f,
    val shadowX: Float = 2f,
    val shadowY: Float = 2f,
    val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    val horizontalScale: Float = 1f,
    val verticalScale: Float = 1f,
    val skewX: Float = 0f,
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
            allCaps == other.allCaps &&
            leading == other.leading &&
            tracking == other.tracking &&
            align == other.align &&
            opacity == other.opacity &&
            colorArgb == other.colorArgb &&
            gradient == other.gradient &&
            gradientMidEnabled == other.gradientMidEnabled &&
            gradientMidArgb == other.gradientMidArgb &&
            gradientToArgb == other.gradientToArgb &&
            gradientAngle == other.gradientAngle &&
            stroke == other.stroke &&
            strokeSize == other.strokeSize &&
            strokeColorArgb == other.strokeColorArgb &&
            strokeGradient == other.strokeGradient &&
            strokeGradientToArgb == other.strokeGradientToArgb &&
            strokeGradientAngle == other.strokeGradientAngle &&
            stroke2 == other.stroke2 &&
            stroke2Size == other.stroke2Size &&
            stroke2ColorArgb == other.stroke2ColorArgb &&
            glow == other.glow &&
            glowColorArgb == other.glowColorArgb &&
            glowRadius == other.glowRadius &&
            glowOpacity == other.glowOpacity &&
            extrudeSteps == other.extrudeSteps &&
            extrudeOffsetX == other.extrudeOffsetX &&
            extrudeOffsetY == other.extrudeOffsetY &&
            extrudeColorArgb == other.extrudeColorArgb &&
            shadow == other.shadow &&
            shadowColorArgb == other.shadowColorArgb &&
            shadowBlur == other.shadowBlur &&
            shadowX == other.shadowX &&
            shadowY == other.shadowY &&
            blendMode == other.blendMode &&
            horizontalScale == other.horizontalScale &&
            verticalScale == other.verticalScale &&
            skewX == other.skewX &&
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
        r = 31 * r + allCaps.hashCode()
        r = 31 * r + opacity
        r = 31 * r + colorArgb
        r = 31 * r + gradient.hashCode()
        r = 31 * r + gradientMidEnabled.hashCode()
        r = 31 * r + gradientMidArgb
        r = 31 * r + gradientToArgb
        r = 31 * r + stroke2.hashCode()
        r = 31 * r + stroke2Size
        r = 31 * r + stroke2ColorArgb
        r = 31 * r + glow.hashCode()
        r = 31 * r + glowColorArgb
        r = 31 * r + glowRadius.hashCode()
        r = 31 * r + glowOpacity
        r = 31 * r + extrudeSteps
        r = 31 * r + extrudeColorArgb
        r = 31 * r + blendMode.hashCode()
        r = 31 * r + horizontalScale.hashCode()
        r = 31 * r + verticalScale.hashCode()
        r = 31 * r + skewX.hashCode()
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

/** Metadata font bawaan paket Ainz (file asset asli + nama sebutan UI + nama asli + alias TypeR/web). */
data class AinzFontSpec(
    val fileName: String,
    val displayName: String,
    val realName: String,
    val aliases: List<String> = emptyList()
) {
    val assetPath: String get() = "fonts/$fileName"
}

/** Hasil resolusi font Ainz (menyertakan `forceItalic` khusus alias seperti `CCMightyMouth-Italic`). */
data class ResolvedAinzFont(
    val spec: AinzFontSpec,
    val forceItalic: Boolean = false
)

/**
 * Pengelola 11 font Ainz + 7 font lokal Inkora di `assets/fonts/` + font pengguna (`.ttf`/`.otf`) di `filesDir/fonts/`
 * + fallback nama font desktop web dari [BundledFont.resolveWebSystemFallback].
 */
class InkoraFontManager(private val context: Context) {
    private val cache = HashMap<String, Typeface>()
    private val userFontsDir: File = File(context.filesDir, "fonts").apply { mkdirs() }

    /** Daftar key/ID font yang tersedia untuk picker UI (11 font Ainz + 6 keluarga Inkora + font impor). */
    fun availableFamilies(): List<String> {
        val ainz = AINZ_FONTS.map { it.fileName }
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
        return (ainz + bundled + user).distinct()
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

    /** Memuat [Typeface] dengan dukungan bold/italic, 11 font Ainz + alias, 7 font Inkora, font impor, dan fallback web. */
    fun resolveTypeface(familyName: String, bold: Boolean, italic: Boolean): Typeface {
        val ainzResolved = resolveAinzFont(familyName)
        val effectiveItalic = italic || (ainzResolved?.forceItalic == true)
        val style = when {
            bold && effectiveItalic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            effectiveItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val key = "${familyName.trim().lowercase()}:$style"
        cache[key]?.let { return it }

        val base = if (ainzResolved != null) {
            runCatching {
                Typeface.createFromAsset(context.assets, ainzResolved.spec.assetPath)
            }.getOrDefault(Typeface.SANS_SERIF)
        } else {
            loadBaseTypeface(familyName, bold)
        }
        val styled = if (style == Typeface.NORMAL) base else Typeface.create(base, style)
        cache[key] = styled
        return styled
    }

    private fun loadBaseTypeface(familyName: String, preferBold: Boolean): Typeface {
        val normalized = familyName.trim()

        // 1) Cocokkan 7 font bawaan Inkora di assets/fonts/
        val matchingBundled = BundledFont.entries.filter {
            it.familyName.equals(normalized, ignoreCase = true) ||
                it.fileName.equals(normalized, ignoreCase = true)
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
            it.isFile && (
                it.nameWithoutExtension.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
                )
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

    companion object {
        val AINZ_FONTS: List<AinzFontSpec> = listOf(
            AinzFontSpec(
                fileName = "CCMightyMouth Regular.otf",
                displayName = "Biasa",
                realName = "CCMightyMouth Regular",
                aliases = listOf("CCMightyMouth-Regular", "CCMightyMouth", "CCMightymouth Regular")
            ),
            AinzFontSpec(
                fileName = "Sez-You-Regular.otf",
                displayName = "Teriak",
                realName = "CCSezYou",
                aliases = listOf("CCSezYou", "Sez-You-Regular", "SezYouRegular")
            ),
            AinzFontSpec(
                fileName = "SS Rosehip.otf",
                displayName = "Kotak",
                realName = "SS Rosehip",
                aliases = listOf("SSRosehip-Regular", "SSRosehip", "SS Rosehip reg")
            ),
            AinzFontSpec(
                fileName = "Friend Or Foe Tall.otf",
                displayName = "Sistem",
                realName = "FriendorFoeTallBB",
                aliases = listOf("FriendorFoeTallBB", "Friend Or Foe Tall")
            ),
            AinzFontSpec(
                fileName = "orangefizz.ttf",
                displayName = "Narasi",
                realName = "Orange Fizz",
                aliases = listOf("OrangeFizz", "Orange Fizz")
            ),
            AinzFontSpec(
                fileName = "Hand Of Sean Regular.ttf",
                displayName = "ST",
                realName = "Hand Of Sean",
                aliases = listOf("Hand-Of-Sean", "Hand Of Sean", "HandOfSeanRegular", "Beatific Margella", "BeatificMargella")
            ),
            AinzFontSpec(
                fileName = "DK Downward Fall.otf",
                displayName = "Other 2",
                realName = "DK Downward Fall",
                aliases = listOf("DKDownwardFall", "DK Downward Fall")
            ),
            AinzFontSpec(
                fileName = "CCUltimatum Regular Italic.otf",
                displayName = "Audio",
                realName = "CC Ultimatum Italic",
                aliases = listOf("CCUltimatum-Italic", "CC Ultimatum", "CCUltimatumRegularItalic")
            ),
            AinzFontSpec(
                fileName = "CCPascualFerry.otf",
                displayName = "Getar",
                realName = "CCPascualFerry",
                aliases = listOf("CCPascualFerry")
            ),
            AinzFontSpec(
                fileName = "DK Boarding House III.otf",
                displayName = "Ngeri",
                realName = "DK Boarding House III",
                aliases = listOf("DKBoardingHouseIII-Regular", "DKBoardingHouseIII", "DK Boarding House III")
            ),
            AinzFontSpec(
                fileName = "Crudex.ttf",
                displayName = "SFX",
                realName = "Crudex",
                aliases = listOf("Crudex", "Arnold 2.1", "Arnold2.1")
            )
        )

        private val normRegex = Regex("""[\s_-]+""")

        fun normalizeKey(raw: String): String {
            var s = raw.trim().lowercase()
            if (s.endsWith(".otf")) s = s.removeSuffix(".otf")
            else if (s.endsWith(".ttf")) s = s.removeSuffix(".ttf")
            return normRegex.replace(s, "")
        }

        private val lookupByNorm: Map<String, ResolvedAinzFont> = buildMap {
            for (spec in AINZ_FONTS) {
                val resolved = ResolvedAinzFont(spec, forceItalic = false)
                put(normalizeKey(spec.fileName), resolved)
                put(normalizeKey(spec.displayName), resolved)
                put(normalizeKey(spec.realName), resolved)
                for (alias in spec.aliases) {
                    put(normalizeKey(alias), resolved)
                }
            }
            // Alias khusus CCMightyMouth-Italic -> CCMightyMouth Regular.otf dengan italic = true
            val mighty = AINZ_FONTS.first { it.fileName == "CCMightyMouth Regular.otf" }
            put(normalizeKey("CCMightyMouth-Italic"), ResolvedAinzFont(mighty, forceItalic = true))
            put(normalizeKey("CCMightyMouth Italic"), ResolvedAinzFont(mighty, forceItalic = true))
        }

        /** Resolve key/nama file/alias/nama sebutan ke [ResolvedAinzFont], atau `null` bila bukan font Ainz. */
        fun resolveAinzFont(rawKey: String): ResolvedAinzFont? {
            if (rawKey.isBlank()) return null
            return lookupByNorm[normalizeKey(rawKey)]
        }

        /** Mengembalikan nama sebutan singkat (mis. `"Biasa"`, `"Teriak"`, `"Kotak"`) untuk 11 font Ainz, atau nama normalnya. */
        fun displayLabel(fontKey: String): String =
            resolveAinzFont(fontKey)?.spec?.displayName ?: fontKey

        /** Mengembalikan sublabel nama asli (mis. `"CCMightyMouth Regular"`) khusus 11 font Ainz, atau `null` untuk font lain. */
        fun realNameSublabel(fontKey: String): String? =
            resolveAinzFont(fontKey)?.spec?.realName
    }
}
