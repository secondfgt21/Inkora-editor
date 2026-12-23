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
        val dirtyRoi: RoiRectDto?
    ) : BatchProcessOutcome

    data class Failure(
        val message: String,
        val rolledBack: Boolean
    ) : BatchProcessOutcome
}

/**
 * Pengelola antrean Multi-balon (`multi.js` & `editor.js` `processMulti()`):
 * - Pengurutan arah baca `ltr` / `rtl` (`0.42 * min(h)` per baris)
 * - Validasi & *rollback* atomis saat batch dibatalkan/gagal
 * - Pembangunan layer teks dengan **Gaya Utama** per jenis balon (`BubbleStyleStore`)
 * - *Rapikan balon satu halaman* (`arrangePage` di `typeset.js`).
 */
object MultiRegionManager {

    const val MAX_MANUAL_AREA_PIXELS: Double = 1_800_000.0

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
        if (withText && remainingScriptLines < regions.size) {
            return "Jumlah baris naskah tersisa ($remainingScriptLines) kurang dari jumlah balon (${regions.size})."
        }
        return null
    }

    /**
     * Membangun [TextLayer] baru untuk satu region (dipakai oleh `Bersih` maupun `Multi`).
     * Menerapkan **Gaya Utama** dari [styleStore] bila `autoStyles` aktif; jika belum ada gaya
     * tersimpan, menghormati warna kontras panel `system` (`#FFFFFF` + stroke `#121429`) dan latar gelap.
     */
    fun buildLayerForRegion(
        region: QueuedRegion,
        text: String,
        styleStore: BubbleStyleStore?,
        autoStyles: Boolean,
        autoFit: Boolean,
        measurer: TextMeasurer
    ): TextLayer {
        val area = region.toBubbleArea()
        val primaryStyle = if (autoStyles) styleStore?.primaryStyleFor(region.kind)?.style else null
        val isSystem = region.kind == BubbleKind.SYSTEM

        var layer = TextLayer(
            text = text,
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
                if (primaryStyle == null && isSystem) {
                    layer = layer.copy(strokeSize = (layer.size * 0.1).roundToInt().coerceAtLeast(2))
                }
            }
        } else {
            layer = layer.copy(w = region.w * (layer.coverage / 100.0))
        }
        return layer
    }

    /**
     * Eksekusi batch Multi-balon yang atomis & mendukung *rollback* bersih saat gagal/dibatalkan.
     *
     * Hanya menghapus layer lama dari [beforeLayers] yang pusatnya di dalam balon bila [shouldClean]
     * aktif — tidak pernah menghapus layer baru yang disisipkan pada batch yang sama.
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
        onRollback: () -> Unit = {}
    ): BatchProcessOutcome {
        val validationErr = validateBatch(
            regions = regions,
            pageW = pageW,
            pageH = pageH,
            withText = withText,
            remainingScriptLines = scriptRemaining.size,
            autoClean = settings.autoClean
        )
        if (validationErr != null) {
            return BatchProcessOutcome.Failure(validationErr, rolledBack = false)
        }

        val shouldClean = !withText || settings.autoClean
        var dirtyRoi: RoiRectDto? = null
        var cleanedCount = regions.size

        if (shouldClean) {
            val jobs = regions.map { it.toBatchJob(settings.tolerance) }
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

        val areas = regions.map { it.toBubbleArea() }
        val keptOld = if (shouldClean) {
            beforeLayers.filterNot { layer -> areas.any { area -> area.containsApprox(layer.x, layer.y) } }
        } else {
            beforeLayers
        }

        if (!withText) {
            return BatchProcessOutcome.Success(
                nextLayers = keptOld,
                nextSelectedId = null,
                consumedScriptLines = 0,
                cleanedCount = cleanedCount,
                dirtyRoi = dirtyRoi
            )
        }

        val inserted = ArrayList<TextLayer>(regions.size)
        regions.forEachIndexed { idx, reg ->
            val line = scriptRemaining[idx]
            inserted.add(
                buildLayerForRegion(
                    region = reg,
                    text = line,
                    styleStore = styleStore,
                    autoStyles = settings.autoStyles,
                    autoFit = settings.autoFit,
                    measurer = measurer
                )
            )
        }
        val nextLayers = keptOld + inserted
        return BatchProcessOutcome.Success(
            nextLayers = nextLayers,
            nextSelectedId = inserted.lastOrNull()?.id,
            consumedScriptLines = inserted.size,
            cleanedCount = cleanedCount,
            dirtyRoi = dirtyRoi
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
