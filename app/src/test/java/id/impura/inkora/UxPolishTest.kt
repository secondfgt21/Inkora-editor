package id.impura.inkora

import id.impura.inkora.editor.BubbleArea
import id.impura.inkora.editor.LineMetrics
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.editor.TextMeasurer
import id.impura.inkora.editor.TypesetEngine
import id.impura.inkora.editor.UndoManager
import id.impura.inkora.nativebridge.BubbleShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.math.sqrt

class UxPolishTest {

    private val deterministicMeasurer = object : TextMeasurer {
        override fun measure(
            text: String,
            sizePx: Double,
            fontFamily: String,
            bold: Boolean,
            italic: Boolean,
            tracking: Int
        ): LineMetrics {
            val factor = if (bold) 0.62 else 0.56
            val extraTrack = if (text.length > 1) (text.length - 1) * (tracking / 100.0) * sizePx else 0.0
            val w = text.length * sizePx * factor + extraTrack
            return LineMetrics(width = w, dx = 0.0, up = sizePx * 0.8, down = sizePx * 0.2)
        }
    }

    private fun ovalProfile41(): IntArray = IntArray(41) { i ->
        val t = (i / 20.0) - 1.0
        (sqrt((1.0 - t * t).coerceAtLeast(0.0)) * 100.0).toInt().coerceIn(10, 100)
    }

    @Test
    fun autoRefitIfBound_shrinksAndWrapsImmediately_whenTextGrowsFromShortToLong() {
        val bubble = BubbleArea(
            x = 200.0,
            y = 200.0,
            w = 180.0,
            h = 150.0,
            shape = BubbleShape.OVAL,
            profile = ovalProfile41(),
            limitPx = 72
        )
        val initial = TypesetEngine.autoRefitIfBound(
            TextLayer(text = "Teks", x = 200.0, y = 200.0, w = 150.0, size = 48, bubble = bubble),
            deterministicMeasurer
        )
        val longText = "SATU BANDING TIGA? RASIO ITU MASIH TERLALU RENDAH."
        val refitted = TypesetEngine.autoRefitIfBound(
            initial.copy(text = longText, rows = null),
            deterministicMeasurer
        )

        assertTrue(
            "Ukuran font wajib mengecil otomatis saat kalimat diperpanjang (${initial.size} -> ${refitted.size})",
            refitted.size < initial.size
        )
        assertNotNull("Pemenggalan baris otomatis wajib terisi", refitted.rows)
        assertTrue("Kalimat panjang wajib terpecah menjadi beberapa baris", (refitted.rows?.size ?: 0) >= 3)

        val layout = TypesetEngine.layout(refitted, deterministicMeasurer)
        assertTrue("Tinggi hasil auto-refit tidak boleh meluber keluar tinggi balon", layout.height <= bubble.h)
        assertTrue(
            "Lebar tiap baris tidak boleh meluber keluar lebar balon",
            layout.metrics.all { it.width <= bubble.w }
        )
    }

    @Test
    fun autoRefitIfBound_withUndoCoalescing_preservesLatestFittedResult() {
        val tmpDir = Files.createTempDirectory("inkora_undo_refit").toFile()
        try {
            var now = 10_000L
            val undo = UndoManager<Unit>(
                cacheDir = tmpDir,
                storage = object : id.impura.inkora.editor.RasterPatchStorage<Unit> {
                    override fun widthOf(image: Unit): Int = 400
                    override fun heightOf(image: Unit): Int = 400
                    override fun saveRoiPatch(image: Unit, roi: id.impura.inkora.editor.RoiPatch, file: java.io.File) = Unit
                    override fun applyRoiPatch(image: Unit, roi: id.impura.inkora.editor.RoiPatch, file: java.io.File) = Unit
                },
                clockMs = { now }
            )
            val bubble = BubbleArea(x = 200.0, y = 200.0, w = 180.0, h = 150.0, shape = BubbleShape.OVAL, profile = ovalProfile41())
            val start = TypesetEngine.autoRefitIfBound(
                TextLayer(id = "L1", text = "Halo", x = 200.0, y = 200.0, bubble = bubble),
                deterministicMeasurer
            )
            val mid = TypesetEngine.autoRefitIfBound(start.copy(text = "SATU BANDING TIGA?"), deterministicMeasurer)
            val finalLayer = TypesetEngine.autoRefitIfBound(
                mid.copy(text = "SATU BANDING TIGA? RASIO ITU MASIH TERLALU RENDAH."),
                deterministicMeasurer
            )

            // Simulasi ketikan cepat dalam jendela coalescing 700ms
            undo.recordLayerChange(listOf(start), "L1", listOf(mid), "L1", coalesceKey = "text_L1")
            now += 200L
            undo.recordLayerChange(listOf(mid), "L1", listOf(finalLayer), "L1", coalesceKey = "text_L1")

            assertEquals("Ketikan beruntun < 700ms harus ter-coalesce jadi 1 langkah undo", 1, undo.undoCount)
            val undone = undo.undo(Unit)
            assertEquals("Undo kembali ke teks awal", "Halo", undone?.layers?.first()?.text)
            val redone = undo.redo(Unit)
            assertEquals(
                "Redo menyimpan hasil auto-refit terakhir secara utuh",
                finalLayer.size,
                redone?.layers?.first()?.size
            )
            assertEquals(finalLayer.text, redone?.layers?.first()?.text)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
