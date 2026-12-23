package id.impura.inkora

import id.impura.inkora.editor.BatchProcessOutcome
import id.impura.inkora.editor.BubbleStyleData
import id.impura.inkora.editor.BubbleStyleStore
import id.impura.inkora.editor.LineMetrics
import id.impura.inkora.editor.MultiRegionManager
import id.impura.inkora.editor.MultiSettings
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.ScriptFormat
import id.impura.inkora.editor.ScriptParser
import id.impura.inkora.editor.ScriptQueueState
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.editor.TextMeasurer
import id.impura.inkora.nativebridge.BatchCleanResult
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.NativeStatus
import id.impura.inkora.nativebridge.RoiRectDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Unit test JVM murni Fase 3C:
 * 1. `ScriptParser` untuk `.txt`, `.tsv` (kolom terakhir), dan `.srt` (multi-line, strip timestamp & nomor).
 * 2. `BubbleStyleStore` (batas maks 60 preset, gaya utama per kind, validasi JSON `inkoraStyles: 1`).
 * 3. Pengurutan `ltr`/`rtl` daftar region dan rollback simulasi batch Multi.
 */
class Phase3cTest {

    private val measurer = object : TextMeasurer {
        override fun measure(
            text: String,
            sizePx: Double,
            fontFamily: String,
            bold: Boolean,
            italic: Boolean,
            tracking: Int
        ): LineMetrics = LineMetrics(
            width = text.length * sizePx * 0.56,
            dx = 0.0,
            up = sizePx * 0.78,
            down = sizePx * 0.22
        )
    }

    @Test
    fun scriptParser_parsesTxtTsvAndSrtAccurately() {
        val txt = "\n  Halo dunia!  \n\nIni baris kedua.\n   \n"
        assertEquals(listOf("Halo dunia!", "Ini baris kedua."), ScriptParser.parse(txt, ScriptFormat.TXT))

        val tsv = """
            Panel	Karakter	Dialog
            1	A	Selamat pagi!
            2	B	Apakah kamu siap?
            3		Ayo berangkat!
        """.trimIndent()
        assertEquals(
            listOf("Selamat pagi!", "Apakah kamu siap?", "Ayo berangkat!"),
            ScriptParser.parse(tsv, ScriptFormat.TSV)
        )

        val srt = """
            1
            00:00:01,000 --> 00:00:03,500
            Tiga malam
            kemudian...

            2
            00:00:04,000 --> 00:00:06,200
            <i>Di observatorium.</i>
        """.trimIndent()
        assertEquals(
            listOf("Tiga malam kemudian...", "Di observatorium."),
            ScriptParser.parse(srt, ScriptFormat.SRT)
        )

        // Uji operasi antrean (geser, hapus, reset)
        var q = ScriptQueueState(lines = listOf("A", "B", "C"), activeIndex = 1)
        assertEquals(2, q.remainingCount)
        q = q.moveLine(2, 0)
        assertEquals(listOf("C", "A", "B"), q.lines)
        q = q.removeAt(0)
        assertEquals(listOf("A", "B"), q.lines)
        assertEquals(0, q.activeIndex)
        assertEquals(0, q.advanceBy(2).resetPointer().activeIndex)
    }

    @Test
    fun bubbleStyleStore_enforcesMax60_primaryPerKind_andJsonValidation() {
        val tmpFile = Files.createTempFile("inkora_styles_test", ".json").toFile()
        try {
            val store = BubbleStyleStore(tmpFile)
            val baseStyle = BubbleStyleData(fontFamily = "Inkora Comic", size = 30, colorHex = "#305FF1")

            // Isi sampai batas 60 preset untuk DIALOG
            for (i in 1..60) {
                assertTrue("Simpan ke-$i harus berhasil", store.saveStyle(BubbleKind.DIALOG, "Gaya $i", baseStyle))
            }
            // Ke-61 (nama baru) wajib ditolak
            assertFalse(store.saveStyle(BubbleKind.DIALOG, "Gaya 61", baseStyle))
            // Memperbarui nama yang sudah ada tetap diizinkan
            assertTrue(store.saveStyle(BubbleKind.DIALOG, "Gaya 1", baseStyle.copy(size = 42)))
            assertEquals("Gaya 1", store.primaryStyleFor(BubbleKind.DIALOG)?.name)
            assertEquals(42, store.primaryStyleFor(BubbleKind.DIALOG)?.style?.size)

            // Simpan gaya khusus untuk SYSTEM dan verifikasi isolasi per kind
            assertTrue(store.saveStyle(BubbleKind.SYSTEM, "Biru Neon", baseStyle.copy(colorHex = "#FFFFFF", stroke = true)))
            assertEquals("Biru Neon", store.primaryStyleFor(BubbleKind.SYSTEM)?.name)

            // Ekspor & muat ulang ke instance baru (inkoraStyles: 1)
            val exported = store.exportJson()
            assertTrue(exported.contains("\"inkoraStyles\":1"))
            val reloaded = BubbleStyleStore()
            val importedCount = reloaded.importJson(exported).getOrThrow()
            assertEquals(61, importedCount)
            assertEquals("Gaya 1", reloaded.primaryStyleFor(BubbleKind.DIALOG)?.name)
            assertEquals("Biru Neon", reloaded.primaryStyleFor(BubbleKind.SYSTEM)?.name)

            // Validasi input rusak / versi salah / HEX tidak valid -> gagal aman
            assertTrue(reloaded.importJson("""{"inkoraStyles":2,"book":{}}""").isFailure)
            assertTrue(reloaded.importJson("""{"inkoraStyles":1,"book":{"dialog":[{"name":"X","style":{"font":"Inkora Comic","color":"bukan-hex"}}]}}""").isFailure)
            assertTrue(reloaded.importJson("{{{rusak").isFailure)
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun multiRegionManager_readingOrderLtrRtl_andBatchRollback() = runBlocking {
        val rTopLeft = QueuedRegion(id = "TL", x = 200.0, y = 100.0, w = 180.0, h = 100.0)
        val rTopRight = QueuedRegion(id = "TR", x = 600.0, y = 115.0, w = 180.0, h = 100.0)
        val rBotLeft = QueuedRegion(id = "BL", x = 220.0, y = 400.0, w = 180.0, h = 100.0)
        val rBotRight = QueuedRegion(id = "BR", x = 640.0, y = 390.0, w = 180.0, h = 100.0)
        val input = listOf(rBotRight, rTopRight, rBotLeft, rTopLeft)

        assertEquals(
            listOf("TL", "TR", "BL", "BR"),
            MultiRegionManager.sortReadingOrder(input, rtl = false).map { it.id }
        )
        assertEquals(
            listOf("TR", "TL", "BR", "BL"),
            MultiRegionManager.sortReadingOrder(input, rtl = true).map { it.id }
        )

        val oldInside = TextLayer(id = "old_in", text = "Lama", x = 205.0, y = 102.0)
        val oldOutside = TextLayer(id = "old_out", text = "Tetap", x = 900.0, y = 900.0)
        val beforeLayers = listOf(oldInside, oldOutside)

        // 1) Simulasi batal/gagal di native batchClean -> wajib rollback & layer tidak berubah
        var rollbackCalled = false
        val failed = MultiRegionManager.executeBatchWithRollback(
            regions = listOf(rTopLeft, rTopRight),
            pageW = 1000,
            pageH = 1200,
            beforeLayers = beforeLayers,
            scriptRemaining = listOf("Dialog 1", "Dialog 2"),
            withText = true,
            settings = MultiSettings(autoClean = true, autoFit = true, autoStyles = true),
            styleStore = null,
            measurer = measurer,
            runNativeBatchClean = {
                EngineResult.Failure(NativeStatus.ERR_CANCELLED, "Proses dibatalkan.")
            },
            onRollback = { rollbackCalled = true }
        )
        assertTrue(failed is BatchProcessOutcome.Failure)
        assertTrue((failed as BatchProcessOutcome.Failure).rolledBack)
        assertTrue(rollbackCalled)

        // 2) Simulasi sukses batchClean -> hapus oldInside, pertahankan oldOutside, sisipkan 2 layer baru
        val styleStore = BubbleStyleStore().apply {
            saveStyle(BubbleKind.DIALOG, "Utama", BubbleStyleData(colorHex = "#305FF1", size = 32))
        }
        val ok = MultiRegionManager.executeBatchWithRollback(
            regions = listOf(rTopLeft, rTopRight),
            pageW = 1000,
            pageH = 1200,
            beforeLayers = beforeLayers,
            scriptRemaining = listOf("Dialog 1", "Dialog 2"),
            withText = true,
            settings = MultiSettings(autoClean = true, autoFit = true, autoStyles = true),
            styleStore = styleStore,
            measurer = measurer,
            runNativeBatchClean = {
                EngineResult.Success(BatchCleanResult(cleanedCount = 2, patchCount = 2, dirtyRoi = RoiRectDto(100, 40, 620, 140)))
            }
        )
        assertTrue(ok is BatchProcessOutcome.Success)
        val success = ok as BatchProcessOutcome.Success
        assertEquals(2, success.consumedScriptLines)
        assertEquals(3, success.nextLayers.size) // oldOutside + 2 baru (oldInside terhapus)
        assertTrue(success.nextLayers.none { it.id == "old_in" })
        assertTrue(success.nextLayers.any { it.id == "old_out" })
        assertNotNull(success.dirtyRoi)
        // Gaya utama (#305FF1) otomatis diterapkan ke layer dialog baru
        val inserted = success.nextLayers.filter { it.id != "old_out" }
        assertTrue(inserted.all { it.colorArgb == 0xFF305FF1.toInt() })
    }
}
