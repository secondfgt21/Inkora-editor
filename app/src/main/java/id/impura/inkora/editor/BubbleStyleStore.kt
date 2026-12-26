package id.impura.inkora.editor

import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.NativeJsonParser
import id.impura.inkora.nativebridge.WarpKind
import id.impura.inkora.ui.editor.argbToHex
import id.impura.inkora.ui.editor.parseHexToArgb
import java.io.File

/**
 * Data tipografi murni untuk 1 preset gaya balon (`styles.js`).
 * Tidak pernah menyimpan isi teks, posisi `(x, y)`, rotasi, maupun `quad` perspektif.
 */
data class BubbleStyleData(
    val fontFamily: String = BundledFont.INKORA_COMIC.familyName,
    val size: Int = 28,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val allCaps: Boolean = false,
    val leading: Int = 116,
    val tracking: Int = 0,
    val align: TextAlignMode = TextAlignMode.CENTER,
    val opacity: Int = 100,
    val colorHex: String = "#1B2336",
    val gradient: Boolean = false,
    val gradientMidEnabled: Boolean = false,
    val gradientMidHex: String = "#12A8CB",
    val gradientToHex: String = "#305FF1",
    val gradientAngle: Float = 90f,
    val stroke: Boolean = false,
    val strokeSize: Int = 3,
    val strokeColorHex: String = "#FFFFFF",
    val strokeGradient: Boolean = false,
    val strokeGradientToHex: String = "#121429",
    val strokeGradientAngle: Float = 90f,
    val stroke2: Boolean = false,
    val stroke2Size: Int = 4,
    val stroke2ColorHex: String = "#000000",
    val glow: Boolean = false,
    val glowColorHex: String = "#00E5FF",
    val glowRadius: Float = 10f,
    val glowOpacity: Int = 85,
    val extrudeSteps: Int = 0,
    val extrudeOffsetX: Float = 1.5f,
    val extrudeOffsetY: Float = 1.5f,
    val extrudeColorHex: String = "#121429",
    val shadow: Boolean = false,
    val shadowColorHex: String = "#000000",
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
    val bend: Int = 50
) {
    fun applyToLayer(layer: TextLayer, targetKind: BubbleKind): TextLayer {
        val fillArgb = parseHexToArgb(colorHex) ?: layer.colorArgb
        val gradMid = parseHexToArgb(gradientMidHex) ?: layer.gradientMidArgb
        val gradTo = parseHexToArgb(gradientToHex) ?: layer.gradientToArgb
        val strokeArgb = parseHexToArgb(strokeColorHex) ?: layer.strokeColorArgb
        val strokeGradTo = parseHexToArgb(strokeGradientToHex) ?: layer.strokeGradientToArgb
        val stroke2Argb = parseHexToArgb(stroke2ColorHex) ?: layer.stroke2ColorArgb
        val glowArgb = parseHexToArgb(glowColorHex) ?: layer.glowColorArgb
        val extrudeArgb = parseHexToArgb(extrudeColorHex) ?: layer.extrudeColorArgb
        val shadowBase = parseHexToArgb(shadowColorHex) ?: 0xFF000000.toInt()
        val shadowArgb = (0x99 shl 24) or (shadowBase and 0x00FFFFFF)
        return layer.copy(
            fontFamily = fontFamily,
            size = size,
            preferredSize = size,
            bold = bold,
            italic = italic,
            underline = underline,
            allCaps = allCaps,
            leading = leading,
            tracking = tracking,
            align = align,
            opacity = TextEffectLimits.clampOpacity(opacity),
            colorArgb = fillArgb,
            gradient = gradient,
            gradientMidEnabled = gradientMidEnabled,
            gradientMidArgb = gradMid,
            gradientToArgb = gradTo,
            gradientAngle = gradientAngle,
            stroke = stroke,
            strokeSize = strokeSize,
            strokeColorArgb = strokeArgb,
            strokeGradient = strokeGradient,
            strokeGradientToArgb = strokeGradTo,
            strokeGradientAngle = strokeGradientAngle,
            stroke2 = stroke2,
            stroke2Size = TextEffectLimits.clampStroke2Size(stroke2Size),
            stroke2ColorArgb = stroke2Argb,
            glow = glow,
            glowColorArgb = glowArgb,
            glowRadius = TextEffectLimits.clampGlowRadius(glowRadius),
            glowOpacity = TextEffectLimits.clampOpacity(glowOpacity),
            extrudeSteps = TextEffectLimits.clampExtrudeSteps(extrudeSteps),
            extrudeOffsetX = TextEffectLimits.clampExtrudeOffset(extrudeOffsetX),
            extrudeOffsetY = TextEffectLimits.clampExtrudeOffset(extrudeOffsetY),
            extrudeColorArgb = extrudeArgb,
            shadow = shadow,
            shadowColorArgb = shadowArgb,
            shadowBlur = shadowBlur,
            shadowX = shadowX,
            shadowY = shadowY,
            blendMode = blendMode,
            horizontalScale = TextEffectLimits.clampScale(horizontalScale),
            verticalScale = TextEffectLimits.clampScale(verticalScale),
            skewX = TextEffectLimits.clampSkewX(skewX),
            flow = flow,
            rowCount = rowCount,
            coverage = coverage,
            warp = warp,
            bend = bend,
            kind = targetKind,
            bubble = layer.bubble?.copy(kind = targetKind),
            rows = null
        )
    }

    companion object {
        fun fromLayer(l: TextLayer): BubbleStyleData = BubbleStyleData(
            fontFamily = l.fontFamily,
            size = l.size.coerceIn(4, 1500),
            bold = l.bold,
            italic = l.italic,
            underline = l.underline,
            allCaps = l.allCaps,
            leading = l.leading.coerceIn(50, 350),
            tracking = l.tracking.coerceIn(-30, 150),
            align = l.align,
            opacity = TextEffectLimits.clampOpacity(l.opacity),
            colorHex = argbToHex(l.colorArgb),
            gradient = l.gradient,
            gradientMidEnabled = l.gradientMidEnabled,
            gradientMidHex = argbToHex(l.gradientMidArgb),
            gradientToHex = argbToHex(l.gradientToArgb),
            gradientAngle = l.gradientAngle,
            stroke = l.stroke,
            strokeSize = l.strokeSize.coerceIn(0, 100),
            strokeColorHex = argbToHex(l.strokeColorArgb),
            strokeGradient = l.strokeGradient,
            strokeGradientToHex = argbToHex(l.strokeGradientToArgb),
            strokeGradientAngle = l.strokeGradientAngle,
            stroke2 = l.stroke2,
            stroke2Size = TextEffectLimits.clampStroke2Size(l.stroke2Size),
            stroke2ColorHex = argbToHex(l.stroke2ColorArgb),
            glow = l.glow,
            glowColorHex = argbToHex(l.glowColorArgb),
            glowRadius = TextEffectLimits.clampGlowRadius(l.glowRadius),
            glowOpacity = TextEffectLimits.clampOpacity(l.glowOpacity),
            extrudeSteps = TextEffectLimits.clampExtrudeSteps(l.extrudeSteps),
            extrudeOffsetX = TextEffectLimits.clampExtrudeOffset(l.extrudeOffsetX),
            extrudeOffsetY = TextEffectLimits.clampExtrudeOffset(l.extrudeOffsetY),
            extrudeColorHex = argbToHex(l.extrudeColorArgb),
            shadow = l.shadow,
            shadowColorHex = argbToHex(l.shadowColorArgb),
            shadowBlur = l.shadowBlur.coerceIn(0f, 150f),
            shadowX = l.shadowX.coerceIn(-150f, 150f),
            shadowY = l.shadowY.coerceIn(-150f, 150f),
            blendMode = l.blendMode,
            horizontalScale = TextEffectLimits.clampScale(l.horizontalScale),
            verticalScale = TextEffectLimits.clampScale(l.verticalScale),
            skewX = TextEffectLimits.clampSkewX(l.skewX),
            flow = l.flow,
            rowCount = l.rowCount.coerceIn(0, 16),
            coverage = l.coverage.coerceIn(55, 94),
            warp = l.warp,
            bend = l.bend.coerceIn(-100, 100)
        )
    }
}

data class BubbleStyleEntry(
    val name: String,
    val style: BubbleStyleData
)

/**
 * Pengelola koleksi gaya balon (`styles.js`):
 * - Format ekspor/impor `{"inkoraStyles": 1, "book": { ... }}` (`Inkora-Gaya.json`).
 * - Maksimum [MAX_PRESETS_PER_KIND] (`60`) preset per jenis balon (`BubbleKind`).
 * - Indeks `0` di tiap jenis adalah **Gaya Utama** yang dipakai otomatis untuk balon baru.
 * - Persistensi otomatis sebagai JSON lokal di `filesDir`.
 */
class BubbleStyleStore(
    private val storageFile: File? = null
) {
    companion object {
        const val FORMAT_VERSION: Int = 1
        const val MAX_PRESETS_PER_KIND: Int = 60
        const val MAX_IMPORT_BYTES: Int = 1_000_000

        private val hexRegex = Regex("""^#[0-9a-fA-F]{6}$""")
        private val fontRegex = Regex("""^[\p{L}\p{N} ._'-]{1,120}$""")

        fun kindLabelIndonesian(kind: BubbleKind): String = when (kind) {
            BubbleKind.DIALOG -> "Dialog"
            BubbleKind.NARRATION -> "Narasi kotak"
            BubbleKind.JOINED -> "Balon menyatu"
            BubbleKind.THOUGHT -> "Pikiran / sinar"
            BubbleKind.SYSTEM -> "Panel sistem"
            BubbleKind.SFX -> "Efek suara"
        }
    }

    private val book: MutableMap<BubbleKind, MutableList<BubbleStyleEntry>> = LinkedHashMap()

    init {
        loadFromDisk()
    }

    fun listFor(kind: BubbleKind): List<BubbleStyleEntry> = book[kind]?.toList().orEmpty()

    /** Mengembalikan Gaya Utama (indeks 0) untuk [kind], atau `null` bila belum ada. */
    fun primaryStyleFor(kind: BubbleKind): BubbleStyleEntry? = book[kind]?.firstOrNull()

    fun hasAnyStyles(): Boolean = book.values.any { it.isNotEmpty() }

    /**
     * Menyimpan preset baru (atau memperbarui preset bernama sama) sekaligus menjadikannya
     * **Gaya Utama** (indeks 0) untuk [kind]. Mengembalikan `false` jika batas 60 preset tercapai.
     */
    fun saveStyle(kind: BubbleKind, rawName: String, style: BubbleStyleData): Boolean {
        val name = rawName.trim().take(48)
        if (name.isEmpty()) return false
        val list = book.getOrPut(kind) { ArrayList() }
        val exists = list.any { it.name == name }
        if (!exists && list.size >= MAX_PRESETS_PER_KIND) return false
        list.removeAll { it.name == name }
        list.add(0, BubbleStyleEntry(name, style))
        persistToDisk()
        return true
    }

    fun setAsPrimary(kind: BubbleKind, index: Int): Boolean {
        val list = book[kind] ?: return false
        if (index !in list.indices) return false
        if (index == 0) return true
        val item = list.removeAt(index)
        list.add(0, item)
        persistToDisk()
        return true
    }

    fun deleteStyle(kind: BubbleKind, index: Int): Boolean {
        val list = book[kind] ?: return false
        if (index !in list.indices) return false
        list.removeAt(index)
        persistToDisk()
        return true
    }

    /** Mengekspor seluruh koleksi ke JSON kompatibel Inkora Web V5 (`inkoraStyles: 1`). */
    fun exportJson(): String {
        val sb = StringBuilder(512)
        sb.append("{\"inkoraStyles\":").append(FORMAT_VERSION).append(",\"book\":{")
        var firstKind = true
        for (kind in BubbleKind.entries) {
            val entries = book[kind].orEmpty()
            if (entries.isEmpty()) continue
            if (!firstKind) sb.append(',')
            firstKind = false
            sb.append('"').append(kind.jsName).append("\":[")
            entries.forEachIndexed { idx, entry ->
                if (idx > 0) sb.append(',')
                sb.append("{\"name\":\"").append(escapeJson(entry.name)).append("\",\"style\":")
                appendStyleJson(sb, entry.style)
                sb.append('}')
            }
            sb.append(']')
        }
        sb.append("}}")
        return sb.toString()
    }

    /**
     * Memvalidasi & menggabungkan berkas JSON `Inkora-Gaya.json` (`inkoraStyles: 1`).
     * Gaya dengan nama sama diperbarui dan gaya utama dari berkas menjadi utama untuk jenis terkait.
     */
    fun importJson(rawJson: String): Result<Int> = runCatching {
        if (rawJson.length > MAX_IMPORT_BYTES) {
            error("Ukuran berkas gaya terlalu besar (maks 1 MB).")
        }
        val root = NativeJsonParser.parseObject(rawJson)
        val version = (root["inkoraStyles"] as? Number)?.toInt()
        if (version != FORMAT_VERSION) {
            error("Format berkas bukan Inkora-Gaya.json (inkoraStyles: 1).")
        }
        @Suppress("UNCHECKED_CAST")
        val rawBook = root["book"] as? Map<String, Any?>
            ?: error("Struktur book tidak ditemukan.")
        val incoming = parseBookMap(rawBook)
        val totalImported = incoming.values.sumOf { it.size }
        if (totalImported == 0) {
            error("Tidak ada gaya valid di dalam berkas.")
        }
        // Cek batas 60 preset sebelum memutasi koleksi lokal
        val merged = LinkedHashMap<BubbleKind, MutableList<BubbleStyleEntry>>()
        for (kind in BubbleKind.entries) {
            val existing = book[kind].orEmpty()
            val inc = incoming[kind].orEmpty()
            val incNames = inc.map { it.name }.toHashSet()
            val combined = (inc + existing.filterNot { it.name in incNames }).toMutableList()
            if (combined.size > MAX_PRESETS_PER_KIND) {
                error("Batas $MAX_PRESETS_PER_KIND gaya untuk ${kindLabelIndonesian(kind)} terlampaui.")
            }
            if (combined.isNotEmpty()) merged[kind] = combined
        }
        book.clear()
        book.putAll(merged)
        persistToDisk()
        totalImported
    }

    /**
     * Menggabungkan paket preset bawaan (mis. `ainz-styles.json`) secara **aman & idempoten**:
     * - Tidak menimpa atau menghapus preset pribadi pengguna.
     * - Tidak menggeser Gaya Utama (indeks 0) yang sudah dimiliki pengguna pada suatu [BubbleKind].
     * - Hanya menambahkan preset yang namanya belum ada; mengembalikan jumlah preset baru yang ditambahkan.
     */
    fun mergePresetPack(rawJson: String): Result<Int> = runCatching {
        if (rawJson.length > MAX_IMPORT_BYTES) {
            error("Ukuran berkas preset terlalu besar (maks 1 MB).")
        }
        val root = NativeJsonParser.parseObject(rawJson)
        val version = (root["inkoraStyles"] as? Number)?.toInt()
        if (version != FORMAT_VERSION) {
            error("Format paket preset bukan inkoraStyles: 1.")
        }
        @Suppress("UNCHECKED_CAST")
        val rawBook = root["book"] as? Map<String, Any?>
            ?: error("Struktur book tidak ditemukan.")
        val incoming = parseBookMap(rawBook)
        var addedCount = 0
        for (kind in BubbleKind.entries) {
            val inc = incoming[kind].orEmpty()
            if (inc.isEmpty()) continue
            val list = book.getOrPut(kind) { ArrayList() }
            val existingNames = list.map { it.name }.toHashSet()
            for (entry in inc) {
                if (entry.name !in existingNames && list.size < MAX_PRESETS_PER_KIND) {
                    list.add(entry)
                    existingNames.add(entry.name)
                    addedCount++
                }
            }
        }
        if (addedCount > 0) {
            persistToDisk()
        }
        addedCount
    }

    private fun loadFromDisk() {
        val file = storageFile ?: return
        if (!file.isFile) return
        runCatching {
            val text = file.readText()
            val root = NativeJsonParser.parseObject(text)
            @Suppress("UNCHECKED_CAST")
            val rawBook = (root["book"] as? Map<String, Any?>) ?: root
            val parsed = parseBookMap(rawBook)
            book.clear()
            parsed.forEach { (k, v) -> book[k] = v.toMutableList() }
        }
    }

    private fun persistToDisk() {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(exportJson())
        }
    }

    private fun parseBookMap(rawBook: Map<String, Any?>): Map<BubbleKind, List<BubbleStyleEntry>> {
        val out = LinkedHashMap<BubbleKind, List<BubbleStyleEntry>>()
        for (kind in BubbleKind.entries) {
            val rawList = rawBook[kind.jsName] as? List<*> ?: continue
            val parsedList = ArrayList<BubbleStyleEntry>()
            for (item in rawList.take(MAX_PRESETS_PER_KIND)) {
                @Suppress("UNCHECKED_CAST")
                val entryMap = item as? Map<String, Any?> ?: throw IllegalArgumentException("Entri gaya rusak")
                val name = (entryMap["name"] as? String)?.trim()?.take(48)
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Nama gaya kosong")
                @Suppress("UNCHECKED_CAST")
                val styleMap = entryMap["style"] as? Map<String, Any?>
                    ?: throw IllegalArgumentException("Objek style tidak valid")
                parsedList.add(BubbleStyleEntry(name, parseStyleMap(styleMap)))
            }
            if (parsedList.isNotEmpty()) out[kind] = parsedList
        }
        return out
    }

    private fun parseStyleMap(m: Map<String, Any?>): BubbleStyleData {
        val font = ((m["font"] ?: m["fontFamily"]) as? String)?.trim()
            ?.takeIf { fontRegex.matches(it) }
            ?: throw IllegalArgumentException("Nama font tidak valid")
        val alignStr = (m["align"] as? String)?.lowercase() ?: "center"
        val align = when (alignStr) {
            "left" -> TextAlignMode.LEFT
            "center" -> TextAlignMode.CENTER
            "right" -> TextAlignMode.RIGHT
            else -> throw IllegalArgumentException("Perataan tidak valid: $alignStr")
        }
        fun hex(key: String, fallback: String): String {
            val v = m[key] as? String ?: return fallback
            if (!hexRegex.matches(v)) throw IllegalArgumentException("Warna HEX tidak valid: $v")
            return v.uppercase()
        }
        fun num(key: String, fallback: Double): Double {
            val v = (m[key] as? Number)?.toDouble() ?: return fallback
            if (!v.isFinite() || kotlin.math.abs(v) > 1500.0) throw IllegalArgumentException("Angka di luar batas: $key")
            return v
        }
        fun bool(key: String, fallback: Boolean): Boolean = (m[key] as? Boolean) ?: fallback

        val flowStr = (m["flow"] as? String) ?: "auto"
        val warpStr = (m["warp"] as? String) ?: "none"
        val warp = WarpKind.entries.firstOrNull { it.jsName.equals(warpStr, ignoreCase = true) } ?: WarpKind.NONE
        val blendStr = (m["blendMode"] as? String) ?: "normal"

        return BubbleStyleData(
            fontFamily = font,
            size = num("size", 28.0).toInt().coerceIn(4, 1500),
            bold = bool("bold", false),
            italic = bool("italic", false),
            underline = bool("underline", false),
            allCaps = bool("allCaps", false),
            leading = num("leading", 116.0).toInt().coerceIn(50, 350),
            tracking = num("tracking", 0.0).toInt().coerceIn(-30, 150),
            align = align,
            opacity = TextEffectLimits.clampOpacity(num("opacity", 100.0).toInt()),
            colorHex = hex("color", "#1B2336"),
            gradient = bool("gradient", false),
            gradientMidEnabled = bool("gradientMidEnabled", false),
            gradientMidHex = hex("gradientMid", "#12A8CB"),
            gradientToHex = hex("gradientTo", "#305FF1"),
            gradientAngle = num("gradientAngle", 90.0).toFloat(),
            stroke = bool("stroke", false),
            strokeSize = num("strokeSize", 3.0).toInt().coerceIn(0, 100),
            strokeColorHex = hex("strokeColor", "#FFFFFF"),
            strokeGradient = bool("strokeGradient", false),
            strokeGradientToHex = hex("strokeGradientTo", "#121429"),
            strokeGradientAngle = num("strokeGradientAngle", 90.0).toFloat(),
            stroke2 = bool("stroke2", false),
            stroke2Size = TextEffectLimits.clampStroke2Size(num("stroke2Size", 4.0).toInt()),
            stroke2ColorHex = hex("stroke2Color", "#000000"),
            glow = bool("glow", false),
            glowColorHex = hex("glowColor", "#00E5FF"),
            glowRadius = TextEffectLimits.clampGlowRadius(num("glowRadius", 10.0).toFloat()),
            glowOpacity = TextEffectLimits.clampOpacity(num("glowOpacity", 85.0).toInt()),
            extrudeSteps = TextEffectLimits.clampExtrudeSteps(num("extrudeSteps", 0.0).toInt()),
            extrudeOffsetX = TextEffectLimits.clampExtrudeOffset(num("extrudeOffsetX", 1.5).toFloat()),
            extrudeOffsetY = TextEffectLimits.clampExtrudeOffset(num("extrudeOffsetY", 1.5).toFloat()),
            extrudeColorHex = hex("extrudeColor", "#121429"),
            shadow = bool("shadow", false),
            shadowColorHex = hex("shadowColor", "#000000"),
            shadowBlur = num("blur", 4.0).toFloat().coerceIn(0f, 150f),
            shadowX = num("offset", 2.0).toFloat().coerceIn(-150f, 150f),
            shadowY = num("shadowY", num("offset", 2.0)).toFloat().coerceIn(-150f, 150f),
            blendMode = LayerBlendMode.fromJsName(blendStr),
            horizontalScale = TextEffectLimits.clampScale(num("horizontalScale", 1.0).toFloat()),
            verticalScale = TextEffectLimits.clampScale(num("verticalScale", 1.0).toFloat()),
            skewX = TextEffectLimits.clampSkewX(num("skewX", 0.0).toFloat()),
            flow = TextFlow.fromJsName(flowStr),
            rowCount = num("rowCount", 0.0).toInt().coerceIn(0, 16),
            coverage = num("coverage", 76.0).toInt().coerceIn(55, 94),
            warp = warp,
            bend = num("bend", 50.0).toInt().coerceIn(-100, 100)
        )
    }

    private fun appendStyleJson(sb: StringBuilder, s: BubbleStyleData) {
        val alignStr = when (s.align) {
            TextAlignMode.LEFT -> "left"
            TextAlignMode.CENTER -> "center"
            TextAlignMode.RIGHT -> "right"
        }
        sb.append('{')
            .append("\"font\":\"").append(escapeJson(s.fontFamily)).append("\",")
            .append("\"size\":").append(s.size).append(',')
            .append("\"bold\":").append(s.bold).append(',')
            .append("\"italic\":").append(s.italic).append(',')
            .append("\"underline\":").append(s.underline).append(',')
            .append("\"allCaps\":").append(s.allCaps).append(',')
            .append("\"leading\":").append(s.leading).append(',')
            .append("\"tracking\":").append(s.tracking).append(',')
            .append("\"align\":\"").append(alignStr).append("\",")
            .append("\"opacity\":").append(s.opacity).append(',')
            .append("\"color\":\"").append(s.colorHex).append("\",")
            .append("\"gradient\":").append(s.gradient).append(',')
            .append("\"gradientMidEnabled\":").append(s.gradientMidEnabled).append(',')
            .append("\"gradientMid\":\"").append(s.gradientMidHex).append("\",")
            .append("\"gradientTo\":\"").append(s.gradientToHex).append("\",")
            .append("\"gradientAngle\":").append(s.gradientAngle).append(',')
            .append("\"stroke\":").append(s.stroke).append(',')
            .append("\"strokeSize\":").append(s.strokeSize).append(',')
            .append("\"strokeColor\":\"").append(s.strokeColorHex).append("\",")
            .append("\"strokeGradient\":").append(s.strokeGradient).append(',')
            .append("\"strokeGradientTo\":\"").append(s.strokeGradientToHex).append("\",")
            .append("\"strokeGradientAngle\":").append(s.strokeGradientAngle).append(',')
            .append("\"stroke2\":").append(s.stroke2).append(',')
            .append("\"stroke2Size\":").append(s.stroke2Size).append(',')
            .append("\"stroke2Color\":\"").append(s.stroke2ColorHex).append("\",")
            .append("\"glow\":").append(s.glow).append(',')
            .append("\"glowColor\":\"").append(s.glowColorHex).append("\",")
            .append("\"glowRadius\":").append(s.glowRadius).append(',')
            .append("\"glowOpacity\":").append(s.glowOpacity).append(',')
            .append("\"extrudeSteps\":").append(s.extrudeSteps).append(',')
            .append("\"extrudeOffsetX\":").append(s.extrudeOffsetX).append(',')
            .append("\"extrudeOffsetY\":").append(s.extrudeOffsetY).append(',')
            .append("\"extrudeColor\":\"").append(s.extrudeColorHex).append("\",")
            .append("\"shadow\":").append(s.shadow).append(',')
            .append("\"shadowColor\":\"").append(s.shadowColorHex).append("\",")
            .append("\"blur\":").append(s.shadowBlur).append(',')
            .append("\"offset\":").append(s.shadowX).append(',')
            .append("\"shadowY\":").append(s.shadowY).append(',')
            .append("\"blendMode\":\"").append(s.blendMode.jsName).append("\",")
            .append("\"horizontalScale\":").append(s.horizontalScale).append(',')
            .append("\"verticalScale\":").append(s.verticalScale).append(',')
            .append("\"skewX\":").append(s.skewX).append(',')
            .append("\"flow\":\"").append(s.flow.jsName).append("\",")
            .append("\"rowCount\":").append(s.rowCount).append(',')
            .append("\"coverage\":").append(s.coverage).append(',')
            .append("\"warp\":\"").append(s.warp.jsName).append("\",")
            .append("\"bend\":").append(s.bend)
            .append('}')
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "")
}
