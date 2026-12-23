package id.impura.inkora

import id.impura.inkora.editor.BubbleArea
import id.impura.inkora.editor.LineMetrics
import id.impura.inkora.editor.RasterPatchStorage
import id.impura.inkora.editor.RoiPatch
import id.impura.inkora.editor.TextFlow
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.editor.TextMeasurer
import id.impura.inkora.editor.TypesetEngine
import id.impura.inkora.editor.UndoManager
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.RoiRectDto
import id.impura.inkora.ui.editor.argbToHex
import id.impura.inkora.ui.editor.isQuadConvexValid
import id.impura.inkora.ui.editor.parseHexToArgb
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Unit test JVM murni Fase 3A:
 * 1. Paritas 8 pola baris `TypesetEngine` mengacu `reference/Inkora-editor-main/tests/flow-v5.cjs`.
 * 2. `UndoManager` (patch ROI lossless byte-exact, clamp ROI, coalescing 700 ms, pruning > 40 + cleanup).
 * 3. Validasi quad perspektif & konversi HEX.
 */
class Phase3aTest {

    /** Pengukur lebar karakter deterministik (tanpa dependensi Android Canvas/Typeface). */
    private val deterministicMeasurer = object : TextMeasurer {
        override fun measure(
            text: String,
            sizePx: Double,
            fontFamily: String,
            bold: Boolean,
            italic: Boolean,
            tracking: Int
        ): LineMetrics {
            val factor = if (bold) 0.62 else 0.57
            val trackExtra = (tracking / 100.0) * sizePx
            var w = 0.0
            for (ch in text) {
                val cw = when (ch) {
                    ' ' -> sizePx * 0.30
                    'I', 'l', '!', '.', ',' -> sizePx * 0.32
                    'M', 'W' -> sizePx * 0.78
                    else -> sizePx * factor
                }
                w += cw + trackExtra
            }
            return LineMetrics(
                width = w.coerceAtLeast(0.0),
                dx = 0.0,
                up = sizePx * 0.78,
                down = sizePx * 0.22
            )
        }
    }

    @Test
    fun typeset_eightFlowPatterns_matchFlowV5Contract() {
        val text =
            "JANGAN SAMPAI MEREKA MENGETAHUI RENCANA KITA MALAM INI KARENA KITA HARUS PERGI SEKARANG JUGA"
        val box = BubbleArea(x = 250.0, y = 190.0, w = 500.0, h = 380.0, shape = BubbleShape.RECT)
        val patterns = HashSet<String>()

        for (flow in TextFlow.entries) {
            val input = TextLayer(
                text = if (flow == TextFlow.MANUAL) "JANGAN\nSAMPAI MEREKA\nTAHU" else text,
                x = box.x,
                y = box.y,
                flow = flow,
                rowCount = 5
            )
            val fitted = TypesetEngine.fitText(input, box, deterministicMeasurer)
            assertNotNull("fitText gagal pada pola $flow", fitted)
            val layout = TypesetEngine.layout(fitted!!, deterministicMeasurer)
            if (flow == TextFlow.MANUAL) {
                assertEquals("JANGAN\nSAMPAI MEREKA\nTAHU", layout.lines.joinToString("\n"))
            } else {
                assertEquals("Jumlah baris pola $flow harus 5", 5, layout.lines.size)
                assertEquals("Semua kata harus utuh pada pola $flow", text, layout.lines.joinToString(" "))
                patterns.add(layout.lines.joinToString("/"))
            }
        }
        assertTrue(
            "Minimal 5 pola pemenggalan berbeda harus dihasilkan (dapat ${patterns.size})",
            patterns.size >= 5
        )
    }

    @Test
    fun typeset_unbrokenLongWord_fallsBackWithoutLosingCharacters() {
        val longWord = "TEKS".repeat(24)
        val box = BubbleArea(x = 160.0, y = 120.0, w = 260.0, h = 200.0, shape = BubbleShape.OVAL)
        val fitted = TypesetEngine.fitText(
            TextLayer(text = longWord, x = box.x, y = box.y),
            box,
            deterministicMeasurer
        )
        assertNotNull(fitted)
        val lines = TypesetEngine.layout(fitted!!, deterministicMeasurer).lines
        assertEquals(longWord, lines.joinToString(""))
    }

    private class FakeRasterImage(val w: Int, val h: Int, val rgba: ByteArray = ByteArray(w * h * 4))

    private val fakeStorage = object : RasterPatchStorage<FakeRasterImage> {
        override fun widthOf(image: FakeRasterImage): Int = image.w
        override fun heightOf(image: FakeRasterImage): Int = image.h

        override fun saveRoiPatch(image: FakeRasterImage, roi: RoiPatch, file: File) {
            val out = ByteArray(roi.width * roi.height * 4)
            for (ry in 0 until roi.height) {
                val srcOff = ((roi.roiY + ry) * image.w + roi.roiX) * 4
                val dstOff = ry * roi.width * 4
                System.arraycopy(image.rgba, srcOff, out, dstOff, roi.width * 4)
            }
            file.writeBytes(out)
        }

        override fun applyRoiPatch(image: FakeRasterImage, roi: RoiPatch, file: File) {
            val data = file.readBytes()
            for (ry in 0 until roi.height) {
                val srcOff = ry * roi.width * 4
                val dstOff = ((roi.roiY + ry) * image.w + roi.roiX) * 4
                System.arraycopy(data, srcOff, image.rgba, dstOff, roi.width * 4)
            }
        }
    }

    @Test
    fun undoManager_losslessRoiPatch_undoRedoByteExact_andSafeClamp() {
        val dir = Files.createTempDirectory("inkora_undo_test").toFile()
        try {
            val img = FakeRasterImage(32, 32)
            for (i in img.rgba.indices) img.rgba[i] = (i % 251).toByte()
            val original = img.rgba.copyOf()

            val mgr = UndoManager(cacheDir = dir, storage = fakeStorage)

            // ROI sedikit melampaui tepi gambar -> wajib di-clamp aman
            val captured = mgr.captureBeforeRaster(img, RoiRectDto(-4, 24, 16, 20))
            assertNotNull(captured)
            assertEquals(RoiPatch(0, 24, 12, 8), captured!!.first)

            // Mutasi piksel di dalam ROI saja
            for (y in 24 until 32) {
                for (x in 0 until 12) {
                    val idx = (y * 32 + x) * 4
                    img.rgba[idx] = 255.toByte()
                    img.rgba[idx + 1] = 255.toByte()
                    img.rgba[idx + 2] = 255.toByte()
                    img.rgba[idx + 3] = 255.toByte()
                }
            }
            val mutated = img.rgba.copyOf()

            val layerAfter = listOf(TextLayer(text = "Halo", x = 6.0, y = 28.0))
            mgr.commitRasterChange(img, captured, emptyList(), null, layerAfter, layerAfter[0].id)

            // Undo -> harus identik byte-per-byte dengan original
            val undoRes = mgr.undo(img)
            assertNotNull(undoRes)
            assertTrue(undoRes!!.rasterChanged)
            assertTrue(undoRes.layers.isEmpty())
            assertArrayEquals(original, img.rgba)

            // Redo -> harus identik byte-per-byte dengan mutated
            val redoRes = mgr.redo(img)
            assertNotNull(redoRes)
            assertTrue(redoRes!!.rasterChanged)
            assertEquals("Halo", redoRes.layers.single().text)
            assertArrayEquals(mutated, img.rgba)

            mgr.clear()
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun undoManager_coalescing700ms_andPruningOver40StepsCleansFiles() {
        val dir = Files.createTempDirectory("inkora_undo_prune").toFile()
        try {
            var now = 1_000L
            val mgr = UndoManager(
                cacheDir = dir,
                storage = fakeStorage,
                maxSteps = 40,
                coalesceWindowMs = 700L,
                clockMs = { now }
            )
            val img = FakeRasterImage(8, 8)
            val l0 = TextLayer(id = "L1", text = "A", x = 10.0, y = 10.0)
            val l1 = l0.copy(x = 20.0)
            val l2 = l0.copy(x = 30.0)
            val l3 = l0.copy(x = 40.0)

            // Dua edit dalam 500 ms dengan coalesceKey sama -> tergabung jadi 1 langkah
            mgr.recordLayerChange(listOf(l0), l0.id, listOf(l1), l1.id, coalesceKey = "drag_L1")
            now += 500L
            mgr.recordLayerChange(listOf(l1), l1.id, listOf(l2), l2.id, coalesceKey = "drag_L1")
            assertEquals(1, mgr.undoCount)

            // Edit setelah +800 ms (> 700 ms) -> jadi langkah baru
            now += 800L
            mgr.recordLayerChange(listOf(l2), l2.id, listOf(l3), l3.id, coalesceKey = "drag_L1")
            assertEquals(2, mgr.undoCount)

            // Undo sekali -> balik ke x=30, undo lagi -> langsung ke x=10
            assertEquals(30.0, mgr.undo(img)!!.layers.single().x, 1e-6)
            assertEquals(10.0, mgr.undo(img)!!.layers.single().x, 1e-6)

            // Uji pruning > 40 langkah raster membersihkan file lama di cacheDir
            mgr.clear()
            for (step in 0 until 45) {
                val cap = mgr.captureBeforeRaster(img, RoiRectDto(0, 0, 4, 4))!!
                img.rgba[0] = step.toByte()
                mgr.commitRasterChange(img, cap, emptyList(), null, emptyList(), null)
            }
            assertEquals(40, mgr.undoCount)
            // Tiap entri raster menyimpan 2 file (before + after) -> maks 80 file
            assertEquals(80, dir.listFiles()?.size ?: -1)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun quadConvexityAndHexHelpers_workCorrectly() {
        assertTrue(isQuadConvexValid(TextLayer.defaultQuad()))
        assertFalse(isQuadConvexValid(doubleArrayOf(0.0, 0.0, 1.0, 1.0, 1.0, 0.0, 0.0, 1.0)))
        assertEquals(0xFF305FF1.toInt(), parseHexToArgb("#305FF1"))
        assertEquals("#305FF1", argbToHex(0xFF305FF1.toInt()))
    }
}
