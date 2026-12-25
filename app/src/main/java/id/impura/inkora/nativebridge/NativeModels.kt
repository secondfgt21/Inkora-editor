package id.impura.inkora.nativebridge

/**
 * Jenis balon hasil deteksi `bubbles.rs` (selaras 1:1 dengan `BubbleKind::code()` di Rust).
 */
enum class BubbleKind(val code: Int, val jsName: String) {
    DIALOG(0, "dialog"),
    NARRATION(1, "narration"),
    JOINED(2, "joined"),
    THOUGHT(3, "thought"),
    SYSTEM(4, "system"),
    SFX(5, "sfx");

    companion object {
        fun fromCode(code: Int): BubbleKind = entries.firstOrNull { it.code == code } ?: DIALOG
    }
}

enum class BubbleShape(val code: Int) {
    OVAL(0),
    RECT(1);

    companion object {
        fun fromCode(code: Int): BubbleShape = if (code == 1) RECT else OVAL
    }
}

enum class BubbleCleanMode(val code: Int) {
    DETECT_ONLY(0),
    STANDARD(1),
    SMART_REPAIR(2)
}

enum class RepairTargetMode(val code: Int) {
    ALL(0),
    OUTLINE_WHITE(1),
    OUTLINE_BLACK(2),
    DARK(3),
    LIGHT(4)
}

enum class RepairMethod(val code: Int) {
    AUTO(0),
    TEXTURE(1),
    LINE(2),
    GRADIENT(3)
}

enum class WarpKind(val code: Int, val jsName: String) {
    NONE(0, "none"),
    ARC(1, "arc"),
    WAVE(2, "wave"),
    BULGE(3, "bulge"),
    FLAG(4, "flag"),
    RISE(5, "rise"),
    FAN(6, "fan"),
    PINCH(7, "pinch");

    companion object {
        fun fromCode(code: Int): WarpKind = entries.firstOrNull { it.code == code } ?: NONE
    }
}

/** Kotak Region of Interest (koordinat piksel halaman asli). */
data class RoiRectDto(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

/** Metadata balon hasil deteksi (`Balloons` atau fallback `Cleaner`), siap untuk `typeset` & UI. */
data class BubbleMetadataDto(
    val kind: BubbleKind,
    val shape: BubbleShape,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    val bgR: Int,
    val bgG: Int,
    val bgB: Int,
    val cleanable: Boolean,
    val fallback: Boolean,
    val profile: IntArray?,
    val outline: FloatArray?
) {
    /** Luminans latar BT.601 (`r*.3 + g*.59 + b*.11`, aturan teks putih bila `< 88`). */
    val backgroundLuminance: Double
        get() = bgR * 0.3 + bgG * 0.59 + bgB * 0.11

    val prefersLightText: Boolean
        get() = backgroundLuminance < 88.0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BubbleMetadataDto) return false
        return kind == other.kind &&
            shape == other.shape &&
            x == other.x &&
            y == other.y &&
            w == other.w &&
            h == other.h &&
            bgR == other.bgR &&
            bgG == other.bgG &&
            bgB == other.bgB &&
            cleanable == other.cleanable &&
            fallback == other.fallback &&
            (profile?.contentEquals(other.profile) ?: (other.profile == null)) &&
            (outline?.contentEquals(other.outline) ?: (other.outline == null))
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + shape.hashCode()
        result = 31 * result + x.hashCode()
        result = 31 * result + y.hashCode()
        result = 31 * result + w.hashCode()
        result = 31 * result + h.hashCode()
        result = 31 * result + bgR
        result = 31 * result + bgG
        result = 31 * result + bgB
        result = 31 * result + cleanable.hashCode()
        result = 31 * result + fallback.hashCode()
        result = 31 * result + (profile?.contentHashCode() ?: 0)
        result = 31 * result + (outline?.contentHashCode() ?: 0)
        return result
    }
}

data class DetectAndCleanResult(
    val found: Boolean,
    val metadata: BubbleMetadataDto?,
    val repairedPixels: Int,
    val dirtyRoi: RoiRectDto?
)

data class RepairRoiResult(
    val repairedPixels: Int
)

data class AutoInkResult(
    val found: Boolean,
    val inkPixels: Int,
    val roi: RoiRectDto?,
    val inkBounds: RoiRectDto?
)

data class ScanBalloonsResult(
    val items: List<BubbleMetadataDto>
)

data class WarpPlanDto(
    val boxW: Double,
    val boxH: Double,
    val factor: Double,
    val srcW: Int,
    val srcH: Int,
    val left: Long,
    val top: Long,
    val width: Int,
    val height: Int,
    val outW: Int,
    val outH: Int
)

data class WarpOutputMeta(
    val outW: Int,
    val outH: Int,
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double
)

sealed interface BatchCleanJob {
    data class Seed(
        val x: Double,
        val y: Double,
        val tolerance: Int = 32,
        val seal: Int = 0
    ) : BatchCleanJob

    data class ManualRect(
        val x: Double,
        val y: Double,
        val w: Double,
        val h: Double
    ) : BatchCleanJob
}

data class BatchCleanResult(
    val cleanedCount: Int,
    val patchCount: Int,
    val dirtyRoi: RoiRectDto?
)

data class MaskSelectionResult(
    val selectedPixels: Int
)

data class MaskMorphResult(
    val activePixels: Int
)

/**
 * Parser JSON ringkas Kotlin murni (tanpa `org.json` Android) agar dapat diuji langsung
 * di unit test JVM lokal tanpa mock dan tetap tahan terhadap obfuskasi R8.
 */
internal object NativeJsonParser {

    fun parseObject(json: String): Map<String, Any?> {
        val cursor = Cursor(json)
        val value = cursor.readValue()
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
            ?: throw IllegalArgumentException("Root JSON bukan objek")
    }

    fun parseStatus(obj: Map<String, Any?>): Int = obj.intVal("status", NativeStatus.ERR_JNI_ACCESS)

    fun parseRoi(value: Any?): RoiRectDto? {
        val list = value as? List<*> ?: return null
        if (list.size != 4) return null
        return RoiRectDto(
            x = list[0].asInt(),
            y = list[1].asInt(),
            w = list[2].asInt(),
            h = list[3].asInt()
        )
    }

    fun parseBubbleMetadata(obj: Map<String, Any?>): BubbleMetadataDto {
        val profileList = obj["profile"] as? List<*>
        val profile = profileList?.let { list -> IntArray(list.size) { i -> list[i].asInt() } }
        val outlineList = obj["outline"] as? List<*>
        val outline = outlineList?.let { list -> FloatArray(list.size) { i -> list[i].asDouble().toFloat() } }
        return BubbleMetadataDto(
            kind = BubbleKind.fromCode(obj.intVal("kind", 0)),
            shape = BubbleShape.fromCode(obj.intVal("shape", 0)),
            x = obj.doubleVal("x", 0.0),
            y = obj.doubleVal("y", 0.0),
            w = obj.doubleVal("w", 0.0),
            h = obj.doubleVal("h", 0.0),
            bgR = obj.intVal("r", 255),
            bgG = obj.intVal("g", 255),
            bgB = obj.intVal("b", 255),
            cleanable = obj.boolVal("cleanable", true),
            fallback = obj.boolVal("fallback", false),
            profile = profile,
            outline = outline
        )
    }

    fun parseDetectAndClean(json: String): EngineResult<DetectAndCleanResult> =
        parseWithStatus(json) { obj ->
            val found = obj.boolVal("found", false)
            if (!found) {
                DetectAndCleanResult(false, null, 0, null)
            } else {
                DetectAndCleanResult(
                    found = true,
                    metadata = parseBubbleMetadata(obj),
                    repairedPixels = obj.intVal("repairedPixels", 0),
                    dirtyRoi = parseRoi(obj["roi"])
                )
            }
        }

    fun parseRepairRoi(json: String): EngineResult<RepairRoiResult> =
        parseWithStatus(json) { obj ->
            RepairRoiResult(repairedPixels = obj.intVal("repairedPixels", 0))
        }

    fun parseAutoInk(json: String): EngineResult<AutoInkResult> =
        parseWithStatus(json) { obj ->
            val found = obj.boolVal("found", false)
            if (!found) {
                AutoInkResult(false, 0, null, null)
            } else {
                AutoInkResult(
                    found = true,
                    inkPixels = obj.intVal("inkPixels", 0),
                    roi = parseRoi(obj["roi"]),
                    inkBounds = parseRoi(obj["inkBounds"])
                )
            }
        }

    fun parseScanBalloons(json: String): EngineResult<ScanBalloonsResult> =
        parseWithStatus(json) { obj ->
            val rawItems = obj["items"] as? List<*> ?: emptyList<Any?>()
            val parsed = rawItems.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                (item as? Map<String, Any?>)?.let { parseBubbleMetadata(it) }
            }
            ScanBalloonsResult(parsed)
        }

    fun parseWarpPlan(json: String): EngineResult<WarpPlanDto> =
        parseWithStatus(json) { obj ->
            WarpPlanDto(
                boxW = obj.doubleVal("boxW", 0.0),
                boxH = obj.doubleVal("boxH", 0.0),
                factor = obj.doubleVal("factor", 1.0),
                srcW = obj.intVal("srcW", 0),
                srcH = obj.intVal("srcH", 0),
                left = obj.longVal("left", 0L),
                top = obj.longVal("top", 0L),
                width = obj.intVal("width", 0),
                height = obj.intVal("height", 0),
                outW = obj.intVal("outW", 0),
                outH = obj.intVal("outH", 0)
            )
        }

    fun parseWarpOutput(json: String): EngineResult<WarpOutputMeta> =
        parseWithStatus(json) { obj ->
            WarpOutputMeta(
                outW = obj.intVal("outW", 0),
                outH = obj.intVal("outH", 0),
                left = obj.doubleVal("left", 0.0),
                top = obj.doubleVal("top", 0.0),
                width = obj.doubleVal("width", 0.0),
                height = obj.doubleVal("height", 0.0)
            )
        }

    fun parseBatchClean(json: String): EngineResult<BatchCleanResult> =
        parseWithStatus(json) { obj ->
            BatchCleanResult(
                cleanedCount = obj.intVal("cleanedCount", 0),
                patchCount = obj.intVal("patchCount", 0),
                dirtyRoi = parseRoi(obj["dirtyRoi"])
            )
        }

    fun parseMaskSelection(json: String): EngineResult<MaskSelectionResult> =
        parseWithStatus(json) { obj ->
            MaskSelectionResult(selectedPixels = obj.intVal("selectedPixels", 0))
        }

    fun parseMaskMorph(json: String): EngineResult<MaskMorphResult> =
        parseWithStatus(json) { obj ->
            MaskMorphResult(activePixels = obj.intVal("activePixels", 0))
        }

    private inline fun <T> parseWithStatus(
        json: String,
        mapper: (Map<String, Any?>) -> T
    ): EngineResult<T> {
        val obj = runCatching { parseObject(json) }.getOrElse {
            return EngineResult.Failure(
                code = NativeStatus.ERR_JNI_ACCESS,
                message = NativeStatus.toIndonesianMessage(NativeStatus.ERR_JNI_ACCESS)
            )
        }
        val status = parseStatus(obj)
        if (status != NativeStatus.OK) {
            return EngineResult.Failure(
                code = status,
                message = NativeStatus.toIndonesianMessage(status)
            )
        }
        return runCatching { EngineResult.Success(mapper(obj)) }.getOrElse {
            EngineResult.Failure(
                code = NativeStatus.ERR_JNI_ACCESS,
                message = NativeStatus.toIndonesianMessage(NativeStatus.ERR_JNI_ACCESS)
            )
        }
    }

    private fun Any?.asDouble(): Double = (this as? Number)?.toDouble() ?: 0.0
    private fun Any?.asInt(): Int = (this as? Number)?.toInt() ?: 0
    private fun Map<String, Any?>.intVal(key: String, fallback: Int): Int =
        (this[key] as? Number)?.toInt() ?: fallback
    private fun Map<String, Any?>.longVal(key: String, fallback: Long): Long =
        (this[key] as? Number)?.toLong() ?: fallback
    private fun Map<String, Any?>.doubleVal(key: String, fallback: Double): Double =
        (this[key] as? Number)?.toDouble() ?: fallback
    private fun Map<String, Any?>.boolVal(key: String, fallback: Boolean): Boolean =
        (this[key] as? Boolean) ?: fallback

    private class Cursor(private val s: String) {
        private var pos = 0

        fun readValue(): Any? {
            skipWs()
            if (pos >= s.length) throw IllegalArgumentException("JSON tidak lengkap")
            return when (s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (pos < s.length) {
                skipWs()
                val key = readString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw IllegalArgumentException("Harap ':'")
                pos++
                val value = readValue()
                map[key] = value
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else if (pos < s.length && s[pos] == '}') {
                    pos++
                    return map
                } else {
                    throw IllegalArgumentException("Objek JSON tidak valid")
                }
            }
            throw IllegalArgumentException("Objek JSON tidak ditutup")
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                list.add(readValue())
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                } else if (pos < s.length && s[pos] == ']') {
                    pos++
                    return list
                } else {
                    throw IllegalArgumentException("Array JSON tidak valid")
                }
            }
            throw IllegalArgumentException("Array JSON tidak ditutup")
        }

        private fun readString(): String {
            if (s[pos] != '"') throw IllegalArgumentException("Harap '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\' && pos < s.length) {
                    val esc = s[pos++]
                    sb.append(
                        when (esc) {
                            '"', '\\', '/' -> esc
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            else -> esc
                        }
                    )
                } else {
                    sb.append(c)
                }
            }
            throw IllegalArgumentException("String JSON tidak ditutup")
        }

        private fun readNumber(): Number {
            val start = pos
            while (pos < s.length && s[pos] in "-+0123456789.eE") pos++
            val token = s.substring(start, pos)
            return if (token.contains('.') || token.contains('e') || token.contains('E')) {
                token.toDouble()
            } else {
                token.toLong()
            }
        }

        private fun <T> expectLiteral(lit: String, value: T): T {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Token tidak dikenal")
            pos += lit.length
            return value
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
