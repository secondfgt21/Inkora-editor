package id.impura.inkora.editor

import id.impura.inkora.nativebridge.BatchCleanJob
import id.impura.inkora.nativebridge.BatchCleanResult
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.BubbleMetadataDto
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.RoiRectDto
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Satu region balon/area manual dalam antrean **Multi balon** (`multi.js`).
 */
data class QueuedRegion(
    val id: String = UUID.randomUUID().toString(),
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
    val kind: BubbleKind = BubbleKind.DIALOG,
    val shape: BubbleShape = BubbleShape.OVAL,
    val manual: Boolean = false,
    val seedX: Double = x,
    val seedY: Double = y,
    val bgR: Int = 255,
    val bgG: Int = 255,
    val bgB: Int = 255,
    val profile: IntArray? = null,
    val outline: FloatArray? = null
) {
    val backgroundLuminance: Double
        get() = bgR * 0.3 + bgG * 0.59 + bgB * 0.11

    val prefersLightText: Boolean
        get() = backgroundLuminance < 88.0

    fun toBubbleArea(): BubbleArea = BubbleArea(
        x = x,
        y = y,
        w = w,
        h = h,
        kind = kind,
        shape = shape,
        profile = profile?.takeIf { it.size == 41 }?.copyOf(),
        manual = manual
    )

    fun toBatchJob(tolerance: Int): BatchCleanJob = if (manual) {
        BatchCleanJob.ManualRect(x = x, y = y, w = w, h = h)
    } else {
        BatchCleanJob.Seed(x = seedX, y = seedY, tolerance = tolerance, seal = 0)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QueuedRegion) return false
        return id == other.id &&
            x == other.x &&
            y == other.y &&
            w == other.w &&
            h == other.h &&
            kind == other.kind &&
            shape == other.shape &&
            manual == other.manual &&
            seedX == other.seedX &&
            seedY == other.seedY &&
            bgR == other.bgR &&
            bgG == other.bgG &&
            bgB == other.bgB &&
            (profile?.contentEquals(other.profile) ?: (other.profile == null)) &&
            (outline?.contentEquals(other.outline) ?: (other.outline == null))
    }

    override fun hashCode(): Int {
        var r = id.hashCode()
        r = 31 * r + x.hashCode()
        r = 31 * r + y.hashCode()
        r = 31 * r + w.hashCode()
        r = 31 * r + h.hashCode()
        r = 31 * r + kind.hashCode()
        r = 31 * r + manual.hashCode()
        return r
    }

    companion object {
        fun fromMetadata(meta: BubbleMetadataDto, seedX: Double = meta.x, seedY: Double = meta.y): QueuedRegion =
            QueuedRegion(
                x = meta.x,
                y = meta.y,
                w = meta.w,
                h = meta.h,
                kind = meta.kind,
                shape = meta.shape,
                manual = false,
                seedX = seedX,
                seedY = seedY,
                bgR = meta.bgR,
                bgG = meta.bgG,
                bgB = meta.bgB,
                profile = meta.profile?.takeIf { it.size == 41 }?.copyOf(),
                outline = meta.outline?.copyOf()
            )
    }
}

sealed interface BatchProcessOutcome {
    data class Success(
        val nextLayers: List<TextLayer>,
        val nextSelectedId: String?,
        val consumedScriptLines: Int,
        val cleanedCount: Int,
        val dirtyRoi: RoiRectDto?,
        val manualPending: List<ManualPendingScript> = emptyList()
    ) : BatchProcessOutcome

    data class Failure(
        val message: String,
        val rolledBack: Boolean
    ) : BatchProcessOutcome
}

/** Pasangan satu entri naskah bersih ke satu region hasil deteksi pada **Auto Isi** / **Isi Naskah**. */
data class AutoFillAssignment(
    val entryIndex: Int,
    val entry: ScriptEntry,
    val region: QueuedRegion,
    val sizeScale: Double = 1.0
)

/** Entri naskah yang perlu dipasang manual oleh pengguna (`<` luar balon atau `**` teks kecil). */
data class ManualPendingScript(
    val id: String = UUID.randomUUID().toString(),
    val entry: ScriptEntry
)

/** Rencana pencocokan deterministik **Auto Isi** / **Isi Naskah** antara region halaman dan antrean naskah. */
data class AutoFillPlan(
    val assignments: List<AutoFillAssignment>,
    val manualPending: List<ManualPendingScript>,
    val consumedEntryCount: Int
)

/**
 * Pengelola antrean Multi-balon (`multi.js` & `editor.js` `processMulti()`):
 * - Pengurutan arah baca `ltr` / `rtl` (`0.42 * min(h)` per baris)
 * - Pencocokan deterministik **Auto Isi** / **Isi Naskah** berbasis penandaan naskah (`-`, `[`, `<`, `**`, `//`)
 * - Validasi & *rollback* atomis saat batch dibatalkan/gagal
 * - Pembangunan layer teks dengan **Gaya Utama** per jenis balon (`BubbleStyleStore`)
 * - *Rapikan balon satu halaman* (`arrangePage` di `typeset.js`).
 */
object MultiRegionManager {

    const val MAX_MANUAL_AREA_PIXELS: Double = 1_800_000.0
    const val SMALL_TEXT_SCALE: Double = 0.78

    /**
     * Pencocokan deterministik antara region halaman dan entri naskah bertanda:
     * - `BALLOON` (`-`) + lanjutan `//` → region `DIALOG`, `THOUGHT`, `JOINED` (prioritaskan `JOINED` untuk rangkaian `//`).
     * - `BOX` (`[`) + lanjutan `//` → region `NARRATION`, `SYSTEM` (serta `JOINED` bila melanjutkan kotak).
     * - `OUTSIDE` (`<`) → tidak pernah memakan slot balon/kotak; masuk daftar [AutoFillPlan.manualPending].
     * - `SMALL` (`**`) → tidak menggeser urutan `-`; masuk `manualPending` atau dicocokkan ke balon tersisa bila [matchSmallToRemainingBalloons] aktif.
     */
    fun planAutoFill(
        regions: List<QueuedRegion>,
        entries: List<ScriptEntry>,
        rtl: Boolean,
        matchSmallToRemainingBalloons: Boolean = false,
        preserveRegionOrder: Boolean = false
    ): AutoFillPlan {
        if (entries.isEmpty()) return AutoFillPlan(emptyList(), emptyList(), 0)
        val ordered = if (preserveRegionOrder) regions else sortReadingOrder(regions, rtl)
        val used = BooleanArray(ordered.size)
        val assignments = ArrayList<AutoFillAssignment>()
        val manualPending = ArrayList<ManualPendingScript>()
        val deferredSmall = ArrayList<Pair<Int, ScriptEntry>>()

        fun isBalloonKind(k: BubbleKind): Boolean =
            k == BubbleKind.DIALOG || k == BubbleKind.THOUGHT || k == BubbleKind.JOINED

        fun isBoxKind(k: BubbleKind): Boolean =
            k == BubbleKind.NARRATION || k == BubbleKind.SYSTEM

        fun pickConsecutiveJoined(count: Int, allowBoxFallback: Boolean): List<Int>? {
            if (count < 2) return null
            // Cari rangkaian `count` region JOINED yang belum dipakai secara berurutan
            val joinedIndices = ordered.indices.filter { !used[it] && ordered[it].kind == BubbleKind.JOINED }
            if (joinedIndices.size >= count) {
                for (start in 0..(joinedIndices.size - count)) {
                    val slice = joinedIndices.subList(start, start + count)
                    // Pastikan saling dekat (bertetangga)
                    var adjacent = true
                    for (k in 0 until slice.lastIndex) {
                        val a = ordered[slice[k]]
                        val b = ordered[slice[k + 1]]
                        val maxDist = (a.w + b.w + a.h + b.h) * 0.85
                        if (hypot(a.x - b.x, a.y - b.y) > maxDist) {
                            adjacent = false
                            break
                        }
                    }
                    if (adjacent) return slice
                }
            }
            if (allowBoxFallback) {
                val boxOrJoined = ordered.indices.filter {
                    !used[it] && (isBoxKind(ordered[it].kind) || ordered[it].kind == BubbleKind.JOINED)
                }
                if (boxOrJoined.size >= count) return boxOrJoined.take(count)
            }
            return null
        }

        var lastConsumedIdx = -1
        var i = 0
        while (i < entries.size) {
            val e = entries[i]
            when (e.kind) {
                ScriptEntryKind.OUTSIDE -> {
                    manualPending.add(ManualPendingScript(entry = e))
                    lastConsumedIdx = i
                    i++
                }
                ScriptEntryKind.SMALL -> {
                    deferredSmall.add(i to e)
                    lastConsumedIdx = i
                    i++
                }
                ScriptEntryKind.BALLOON, ScriptEntryKind.BOX -> {
                    // Kumpulkan seluruh rantai `//` yang menempel pada entri ini
                    val chain = ArrayList<Pair<Int, ScriptEntry>>()
                    chain.add(i to e)
                    var j = i + 1
                    while (j < entries.size && entries[j].isContinuation && entries[j].kind == e.kind) {
                        chain.add(j to entries[j])
                        j++
                    }

                    val isBox = e.kind == ScriptEntryKind.BOX
                    val matchedIndices: List<Int> = if (chain.size >= 2) {
                        val joinedRun = pickConsecutiveJoined(chain.size, allowBoxFallback = isBox)
                        if (joinedRun != null) {
                            joinedRun
                        } else {
                            ordered.indices.filter { idx ->
                                !used[idx] && if (isBox) (isBoxKind(ordered[idx].kind) || ordered[idx].kind == BubbleKind.JOINED) else isBalloonKind(ordered[idx].kind)
                            }.take(chain.size)
                        }
                    } else {
                        val nextIdx = ordered.indices.firstOrNull { idx ->
                            !used[idx] && if (isBox) isBoxKind(ordered[idx].kind) else isBalloonKind(ordered[idx].kind)
                        }
                        if (nextIdx != null) listOf(nextIdx) else emptyList()
                    }

                    if (matchedIndices.size == chain.size) {
                        for (k in chain.indices) {
                            val regIdx = matchedIndices[k]
                            used[regIdx] = true
                            val (entryIdx, entryObj) = chain[k]
                            assignments.add(AutoFillAssignment(entryIdx, entryObj, ordered[regIdx], sizeScale = 1.0))
                            lastConsumedIdx = entryIdx
                        }
                    } else if (matchedIndices.isNotEmpty()) {
                        for (k in matchedIndices.indices) {
                            val regIdx = matchedIndices[k]
                            used[regIdx] = true
                            val (entryIdx, entryObj) = chain[k]
                            assignments.add(AutoFillAssignment(entryIdx, entryObj, ordered[regIdx], sizeScale = 1.0))
                            lastConsumedIdx = entryIdx
                        }
                    } else {
                        // Tidak ada lagi region yang cocok untuk jenis ini -> hentikan agar entri sisa tidak hangus
                        break
                    }
                    i = j
                }
            }
        }

        // Proses `SMALL` (`**`) setelah balon utama selesai agar tidak pernah menggeser urutan `-`
        if (deferredSmall.isNotEmpty()) {
            val remainingSmallBalloons = if (matchSmallToRemainingBalloons) {
                ordered.indices
                    .filter { !used[it] && isBalloonKind(ordered[it].kind) }
                    .sortedBy { ordered[it].w * ordered[it].h }
                    .toMutableList()
            } else {
                mutableListOf()
            }
            for ((entryIdx, smallEntry) in deferredSmall) {
                val targetIdx = remainingSmallBalloons.removeFirstOrNull()
                if (targetIdx != null) {
                    used[targetIdx] = true
                    assignments.add(AutoFillAssignment(entryIdx, smallEntry, ordered[targetIdx], sizeScale = SMALL_TEXT_SCALE))
                } else {
                    manualPending.add(ManualPendingScript(entry = smallEntry))
                }
            }
        }

        val consumedCount = if (lastConsumedIdx >= 0) (lastConsumedIdx + 1) else 0
        return AutoFillPlan(
            assignments = assignments.sortedBy { it.entryIndex },
            manualPending = manualPending,
            consumedEntryCount = consumedCount
        )
    }

    /** Port pengurutan arah baca `ltr`/`rtl` (`multi.js` `finishBox`). */
    fun sortReadingOrder(regions: List<QueuedRegion>, rtl: Boolean): List<QueuedRegion> {
        val remaining = regions.toMutableList()
        val ordered = ArrayList<QueuedRegion>(regions.size)
        while (remaining.isNotEmpty()) {
            remaining.sortBy { it.y }
            val first = remaining[0]
            val line = remaining.filter { b ->
                b === first || (b.y - first.y) < min(b.h, first.h) * 0.42
            }.sortedWith(
                if (rtl) compareByDescending<QueuedRegion> { it.x } else compareBy { it.x }
            )
            ordered.addAll(line)
            remaining.removeAll(line.toSet())
        }
        return ordered
    }

    fun isDuplicate(candidate: QueuedRegion, existing: List<QueuedRegion>): Boolean =
        existing.any { m -> hypot(candidate.x - m.x, candidate.y - m.y) < min(candidate.w, candidate.h) * 0.2 }

    /**
     * Validasi pra-eksekusi batch (selaras `editor.js` baris 519–525).
     * Mengembalikan pesan error Bahasa Indonesia atau `null` jika valid.
     */
    fun validateBatch(
        regions: List<QueuedRegion>,
        pageW: Int,
        pageH: Int,
        withText: Boolean,
        remainingScriptLines: Int,
        autoClean: Boolean
    ): String? {
        if (regions.isEmpty()) return "Belum ada balon yang dipilih."
        if (!withText || autoClean) {
            if (regions.any { it.manual && it.w >= pageW && it.h >= pageH }) {
                return "Sisakan latar di luar kotak manual untuk memulihkan warna."
            }
            if (regions.any { it.manual && it.w * it.h > MAX_MANUAL_AREA_PIXELS }) {
                return "Kotak manual terlalu besar (> 1,8 MP). Perkecil kotak di sekitar tulisan."
            }
        }
        if (withText && remainingScriptLines <= 0) {
            return "Belum ada baris naskah tersisa untuk diisi."
        }
        return null
    }

    /**
     * Membangun [TextLayer] baru untuk satu region (dipakai oleh `Multi` & `Auto Isi`).
     * Menerapkan pengaman penghapus simbol penanda (`-`, `[`, `<`, `**`, `//`),
     * **Gaya Utama** dari [styleStore] bila `autoStyles` aktif, serta aturan kontras panel `system`/gelap.
     */
    fun buildLayerForRegion(
        region: QueuedRegion,
        text: String,
        styleStore: BubbleStyleStore?,
        autoStyles: Boolean,
        autoFit: Boolean,
        measurer: TextMeasurer,
        sizeScale: Double = 1.0
    ): TextLayer {
        val cleanText = ScriptParser.stripSingleLineMarkers(text)
        val area = region.toBubbleArea()
        val primaryStyle = if (autoStyles) styleStore?.primaryStyleFor(region.kind)?.style else null
        val isSystem = region.kind == BubbleKind.SYSTEM

        var layer = TextLayer(
            text = cleanText,
            x = region.x,
            y = region.y,
            w = region.w * 0.76,
            kind = region.kind,
            bubble = area
        )

        if (primaryStyle != null) {
            layer = primaryStyle.applyToLayer(layer, region.kind)
        } else {
            val defaultColor = when {
                isSystem -> 0xFFFFFFFF.toInt()
                region.prefersLightText -> 0xFFFFFFFF.toInt()
                else -> 0xFF1B2336.toInt()
            }
            layer = layer.copy(
                colorArgb = defaultColor,
                stroke = isSystem,
                strokeColorArgb = if (isSystem) 0xFF121429.toInt() else 0xFFFFFFFF.toInt(),
                strokeSize = if (isSystem) (layer.size * 0.1).roundToInt().coerceAtLeast(2) else 3,
                gradient = false,
                strokeGradient = false
            )
        }

        if (autoFit) {
            val fitted = TypesetEngine.fitText(layer, area, measurer)
            if (fitted != null) {
                layer = fitted
                if (sizeScale != 1.0) {
                    val scaledPx = (layer.size * sizeScale).roundToInt().coerceAtLeast(8)
                    layer = layer.copy(size = scaledPx, rows = null)
                }
                if (primaryStyle == null && isSystem) {
                    layer = layer.copy(strokeSize = (layer.size * 0.1).roundToInt().coerceAtLeast(2))
                }
            }
        } else {
            val scaledPx = (layer.size * sizeScale).roundToInt().coerceAtLeast(8)
            layer = layer.copy(size = scaledPx, w = region.w * (layer.coverage / 100.0))
        }
        return layer
    }

    /**
     * Eksekusi batch Multi-balon yang atomis & mendukung *rollback* bersih saat gagal/dibatalkan.
     *
     * Memakai satu sumber kebenaran [ScriptParser.parseLineEntries] + [planAutoFill] agar
     * simbol penanda (`-`, `[`, `<`, `**`, `//`) selalu terhapus dan `<`/`**` tidak menggeser urutan dialog.
     */
    suspend fun executeBatchWithRollback(
        regions: List<QueuedRegion>,
        pageW: Int,
        pageH: Int,
        beforeLayers: List<TextLayer>,
        scriptRemaining: List<String>,
        withText: Boolean,
        settings: MultiSettings,
        styleStore: BubbleStyleStore?,
        measurer: TextMeasurer,
        runNativeBatchClean: suspend (List<BatchCleanJob>) -> EngineResult<BatchCleanResult>,
        onRollback: () -> Unit = {},
        matchSmallToRemainingBalloons: Boolean = false
    ): BatchProcessOutcome {
        val parsedEntries = if (withText) ScriptParser.parseLineEntries(scriptRemaining) else emptyList()
        val validationErr = validateBatch(
            regions = regions,
            pageW = pageW,
            pageH = pageH,
            withText = withText,
            remainingScriptLines = parsedEntries.size,
            autoClean = settings.autoClean
        )
        if (validationErr != null) {
            return BatchProcessOutcome.Failure(validationErr, rolledBack = false)
        }

        val plan = if (withText) {
            planAutoFill(
                regions = regions,
                entries = parsedEntries,
                rtl = settings.rtl,
                matchSmallToRemainingBalloons = matchSmallToRemainingBalloons,
                preserveRegionOrder = true
            )
        } else {
            null
        }
        if (withText && plan != null && plan.assignments.isEmpty() && plan.manualPending.isEmpty()) {
            return BatchProcessOutcome.Failure("Tidak ada region yang cocok untuk baris naskah tersisa.", rolledBack = false)
        }

        val shouldClean = !withText || settings.autoClean
        val regionsToClean = if (withText && plan != null) plan.assignments.map { it.region } else regions
        var dirtyRoi: RoiRectDto? = null
        var cleanedCount = regionsToClean.size

        if (shouldClean && regionsToClean.isNotEmpty()) {
            val jobs = regionsToClean.map { it.toBatchJob(settings.tolerance) }
            when (val res = runNativeBatchClean(jobs)) {
                is EngineResult.Failure -> {
                    onRollback()
                    return BatchProcessOutcome.Failure(res.message, rolledBack = true)
                }
                is EngineResult.Success -> {
                    dirtyRoi = res.data.dirtyRoi
                    cleanedCount = res.data.cleanedCount
                }
            }
        }

        val areas = regionsToClean.map { it.toBubbleArea() }
        val keptOld = if (shouldClean) {
            beforeLayers.filterNot { layer -> areas.any { area -> area.containsApprox(layer.x, layer.y) } }
        } else {
            beforeLayers
        }

        if (!withText || plan == null) {
            return BatchProcessOutcome.Success(
                nextLayers = keptOld,
                nextSelectedId = null,
                consumedScriptLines = 0,
                cleanedCount = cleanedCount,
                dirtyRoi = dirtyRoi
            )
        }

        val inserted = plan.assignments.map { assign ->
            buildLayerForRegion(
                region = assign.region,
                text = assign.entry.text,
                styleStore = styleStore,
                autoStyles = settings.autoStyles,
                autoFit = settings.autoFit,
                measurer = measurer,
                sizeScale = assign.sizeScale
            )
        }
        val nextLayers = keptOld + inserted
        return BatchProcessOutcome.Success(
            nextLayers = nextLayers,
            nextSelectedId = inserted.lastOrNull()?.id,
            consumedScriptLines = plan.consumedEntryCount,
            cleanedCount = cleanedCount,
            dirtyRoi = dirtyRoi,
            manualPending = plan.manualPending
        )
    }

    /**
     * Port `arrangePage()` (`typeset.js` baris 167–175):
     * jalankan ulang `TypesetEngine.fitText` pada semua [TextLayer] tampak yang terikat pada balon.
     * Mengembalikan `(daftarLayerBaru, jumlahLayerYangDirapikan)`.
     */
    fun reflowPageBalloons(
        layers: List<TextLayer>,
        measurer: TextMeasurer
    ): Pair<List<TextLayer>, Int> {
        var count = 0
        val updated = layers.map { layer ->
            val area = layer.bubble
            if (layer.visible && area != null) {
                val fitted = TypesetEngine.fitText(layer.copy(rows = null), area, measurer)
                if (fitted != null) {
                    count++
                    fitted.copy(x = area.x, y = area.y)
                } else {
                    layer
                }
            } else {
                layer
            }
        }
        return updated to count
    }
}
