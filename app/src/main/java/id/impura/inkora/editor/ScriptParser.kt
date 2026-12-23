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

object ScriptParser {

    private val srtIndexRegex = Regex("""^\d+$""")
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
                val clean = line.replace(Regex("""<[^>]+>"""), "").trim()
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
 */
data class ScriptQueueState(
    val lines: List<String> = emptyList(),
    val activeIndex: Int = 0
) {
    val safeIndex: Int get() = activeIndex.coerceIn(0, lines.size)
    val remainingLines: List<String> get() = if (safeIndex < lines.size) lines.subList(safeIndex, lines.size) else emptyList()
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
