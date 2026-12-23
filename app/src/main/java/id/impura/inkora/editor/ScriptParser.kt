package id.impura.inkora.editor

/**
 * Format naskah yang didukung Inkora Mobile:
 * - `.txt`: satu baris dialog per entri (baris kosong diabaikan).
 * - `.tsv`: mengambil kolom terakhir tiap baris (mengabaikan baris kosong & header umum).
 * - `.srt`: membuang nomor urut dan baris timestamp `-->`, lalu menggabung baris subtitle per blok.
 */
enum class ScriptFormat(val extension: String) {
    TXT("txt"),
    TSV("tsv"),
    SRT("srt")
}

/**
 * Jenis penandaan naskah komik/webtoon Inkora:
 * - `-` → [BALLOON] (dialog / pikiran di dalam balon)
 * - `[` → [BOX] (kotak narasi / panel sistem)
 * - `<` → [OUTSIDE] (teks di luar balon: layar HP, kertas, buku, dll.)
 * - `**` → [SMALL] (teks kecil ~0.78x)
 * - `//` → lanjutan balon/kotak menempel (`isContinuation = true`, mewarisi jenis baris sebelumnya)
 */
enum class ScriptEntryKind(val badgeLabel: String) {
    BALLOON("Balon"),
    BOX("Kotak"),
    OUTSIDE("Luar"),
    SMALL("Kecil")
}

data class ScriptEntry(
    val text: String,
    val kind: ScriptEntryKind = ScriptEntryKind.BALLOON,
    val isContinuation: Boolean = false
) {
    val displayBadge: String
        get() = if (isContinuation) "Sambung" else kind.badgeLabel

    /** Kembalikan format baris bertanda kanonik (1 baris = 1 entri) agar tetap kompatibel dengan `.inkora`. */
    fun toCanonicalMarkedLine(): String = when {
        isContinuation -> "// $text"
        kind == ScriptEntryKind.BOX -> "[$text"
        kind == ScriptEntryKind.OUTSIDE -> "<$text"
        kind == ScriptEntryKind.SMALL -> "**$text"
        else -> "- $text"
    }
}

object ScriptParser {

    private val srtIndexRegex = Regex("""^\d+$""")
    private val srtHtmlTagRegex = Regex("""</?(i|b|u|font|span|s)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val tsvHeaderTokens = setOf("dialog", "dialogue", "text", "teks", "line", "translation", "terjemahan")

    fun detectFormat(fileName: String?, content: String): ScriptFormat {
        val lower = fileName?.trim()?.lowercase().orEmpty()
        return when {
            lower.endsWith(".srt") -> ScriptFormat.SRT
            lower.endsWith(".tsv") -> ScriptFormat.TSV
            lower.endsWith(".txt") -> ScriptFormat.TXT
            content.contains("-->") -> ScriptFormat.SRT
            content.contains('\t') -> ScriptFormat.TSV
            else -> ScriptFormat.TXT
        }
    }

    /** Parser baris mentah (tetap dipertahankan untuk kompatibilitas mundur `.txt`/`.tsv`/`.srt`). */
    fun parse(content: String, format: ScriptFormat): List<String> {
        val normalized = content.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
        return when (format) {
            ScriptFormat.TXT -> parseTxt(normalized)
            ScriptFormat.TSV -> parseTsv(normalized)
            ScriptFormat.SRT -> parseSrt(normalized)
        }
    }

    fun parseAuto(content: String, fileName: String? = null): List<String> =
        parse(content, detectFormat(fileName, content))

    /**
     * Mem-parsing naskah beserta 5 penanda (`-`, `[`, `<`, `**`, `//` awal baris & inline)
     * dan menghapus seluruh simbol penanda dari [ScriptEntry.text].
     */
    fun parseEntries(content: String, format: ScriptFormat): List<ScriptEntry> =
        parseLineEntries(parse(content, format))

    fun parseEntriesAuto(content: String, fileName: String? = null): List<ScriptEntry> =
        parseEntries(content, detectFormat(fileName, content))

    /**
     * Mem-parsing daftar baris mentah ke daftar [ScriptEntry] bersih:
     * - Baris `// ...` mewarisi jenis grup (`BALLOON` / `BOX`) baris sebelumnya dengan `isContinuation = true`.
     * - Inline `A // B // C` dipecah menjadi entri berurutan di mana `B` dan `C` mewarisi jenis `A`.
     */
    fun parseLineEntries(rawLines: List<String>): List<ScriptEntry> {
        val result = ArrayList<ScriptEntry>(rawLines.size)
        var lastGroupKind = ScriptEntryKind.BALLOON

        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue

            if (trimmed.startsWith("//")) {
                val inheritedKind = lastGroupKind
                val segments = trimmed.removePrefix("//").split("//")
                for (seg in segments) {
                    val clean = stripTrailingMarker(seg.trim(), inheritedKind)
                    if (clean.isNotEmpty()) {
                        result.add(ScriptEntry(text = clean, kind = inheritedKind, isContinuation = true))
                    }
                }
                continue
            }

            val segments = trimmed.split("//")
            val firstRaw = segments[0].trim()
            val (kind, cleanFirst) = parseLeadingMarker(firstRaw)
            if (kind == ScriptEntryKind.BALLOON || kind == ScriptEntryKind.BOX) {
                lastGroupKind = kind
            }
            if (cleanFirst.isNotEmpty()) {
                result.add(ScriptEntry(text = cleanFirst, kind = kind, isContinuation = false))
            }
            for (i in 1 until segments.size) {
                val segClean = stripTrailingMarker(segments[i].trim(), kind)
                if (segClean.isNotEmpty()) {
                    result.add(ScriptEntry(text = segClean, kind = kind, isContinuation = true))
                }
            }
        }
        return result
    }

    /**
     * Memecah naskah (termasuk inline `//`) menjadi daftar baris bertanda kanonik (1 baris = 1 entri)
     * agar indeks antrean, urutan pindah/hapus, dan penyimpanan `.inkora` selalu sinkron 1-ke-1.
     */
    fun parseToCanonicalLines(content: String, format: ScriptFormat): List<String> =
        parseEntries(content, format).map { it.toCanonicalMarkedLine() }

    /**
     * Pengaman defensif untuk menghapus simbol penanda (`-`, `[`+`]`, `<`+`>`, `**`+`**`, `//`)
     * bila sebuah string mentah langsung dikirim ke layer teks.
     */
    fun stripSingleLineMarkers(raw: String): String {
        val entries = parseLineEntries(listOf(raw))
        return if (entries.isEmpty()) raw.trim() else entries.joinToString(" ") { it.text }
    }

    private fun parseLeadingMarker(raw: String): Pair<ScriptEntryKind, String> {
        return when {
            raw.startsWith("**") -> {
                val body = raw.removePrefix("**").trim().removeSuffix("**").trim()
                ScriptEntryKind.SMALL to body
            }
            raw.startsWith("[") -> {
                val body = raw.removePrefix("[").trim().removeSuffix("]").trim()
                ScriptEntryKind.BOX to body
            }
            raw.startsWith("<") -> {
                val body = raw.removePrefix("<").trim().removeSuffix(">").trim()
                ScriptEntryKind.OUTSIDE to body
            }
            raw.startsWith("-") -> {
                val body = raw.removePrefix("-").trim()
                ScriptEntryKind.BALLOON to body
            }
            else -> ScriptEntryKind.BALLOON to raw
        }
    }

    private fun stripTrailingMarker(raw: String, kind: ScriptEntryKind): String = when (kind) {
        ScriptEntryKind.BOX -> raw.removeSuffix("]").trim()
        ScriptEntryKind.OUTSIDE -> raw.removeSuffix(">").trim()
        ScriptEntryKind.SMALL -> raw.removeSuffix("**").trim()
        ScriptEntryKind.BALLOON -> raw
    }

    private fun parseTxt(text: String): List<String> =
        text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    private fun parseTsv(text: String): List<String> {
        val rawLines = text.split('\n').filter { it.isNotBlank() }
        val result = ArrayList<String>(rawLines.size)
        rawLines.forEachIndexed { idx, line ->
            val cols = line.split('\t').map { it.trim() }
            val lastNonEmpty = cols.lastOrNull { it.isNotEmpty() } ?: return@forEachIndexed
            // Lewati baris pertama jika terlihat seperti header kolom TSV
            if (idx == 0 && cols.size >= 2 && lastNonEmpty.lowercase() in tsvHeaderTokens) {
                return@forEachIndexed
            }
            result.add(lastNonEmpty)
        }
        return result
    }

    private fun parseSrt(text: String): List<String> {
        val blocks = text.split(Regex("""\n\s*\n"""))
        val result = ArrayList<String>(blocks.size)
        for (block in blocks) {
            val lines = block.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val speech = ArrayList<String>()
            for (line in lines) {
                if (speech.isEmpty() && srtIndexRegex.matches(line)) continue
                if (line.contains("-->")) continue
                val clean = line.replace(srtHtmlTagRegex, "").trim()
                if (clean.isNotEmpty()) speech.add(clean)
            }
            if (speech.isNotEmpty()) {
                result.add(speech.joinToString(" "))
            }
        }
        return result
    }
}

/**
 * State antrean baris naskah beserta indeks baris aktif.
 * [lines] menyimpan baris kanonik (1 baris = 1 [ScriptEntry]) agar kompatibel dengan `.inkora`.
 */
data class ScriptQueueState(
    val lines: List<String> = emptyList(),
    val activeIndex: Int = 0
) {
    val entries: List<ScriptEntry> get() = ScriptParser.parseLineEntries(lines)
    val safeIndex: Int get() = activeIndex.coerceIn(0, lines.size)
    val remainingLines: List<String> get() = if (safeIndex < lines.size) lines.subList(safeIndex, lines.size) else emptyList()
    val remainingEntries: List<ScriptEntry>
        get() = entries.let { all ->
            val idx = safeIndex.coerceIn(0, all.size)
            if (idx < all.size) all.subList(idx, all.size) else emptyList()
        }
    val remainingCount: Int get() = remainingLines.size

    fun advanceBy(count: Int): ScriptQueueState =
        copy(activeIndex = (safeIndex + count).coerceIn(0, lines.size))

    fun resetPointer(): ScriptQueueState = copy(activeIndex = 0)

    fun moveLine(from: Int, to: Int): ScriptQueueState {
        if (from !in lines.indices || to !in lines.indices || from == to) return this
        val next = lines.toMutableList()
        val item = next.removeAt(from)
        next.add(to, item)
        return copy(lines = next)
    }

    fun removeAt(index: Int): ScriptQueueState {
        if (index !in lines.indices) return this
        val next = lines.toMutableList().apply { removeAt(index) }
        val nextIdx = when {
            index < safeIndex -> (safeIndex - 1).coerceAtLeast(0)
            else -> safeIndex.coerceAtMost(next.size)
        }
        return ScriptQueueState(next, nextIdx)
    }
}
