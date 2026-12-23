package id.impura.inkora

import id.impura.inkora.editor.BatchProcessOutcome
import id.impura.inkora.editor.LineMetrics
import id.impura.inkora.editor.MultiRegionManager
import id.impura.inkora.editor.MultiSettings
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.ScriptEntryKind
import id.impura.inkora.editor.ScriptFormat
import id.impura.inkora.editor.ScriptParser
import id.impura.inkora.editor.TextMeasurer
import id.impura.inkora.nativebridge.BatchCleanResult
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.RoiRectDto
import id.impura.inkora.ui.editor.CanvasViewportMath
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptMarkersAndAutoCleanTest {

    private val simpleMeasurer = object : TextMeasurer {
        override fun measure(
            text: String,
            sizePx: Double,
            fontFamily: String,
            bold: Boolean,
            italic: Boolean,
            tracking: Int
        ): LineMetrics = LineMetrics(
            width = text.length * sizePx * 0.55,
            dx = 0.0,
            up = sizePx * 0.8,
            down = sizePx * 0.2
        )
    }

    @Test
    fun parseEntries_allFiveMarkers_leadingAndInlineContinuation() {
        val raw = """
            - satu banding tiga?
            [Bab 12]
            [ Sistem aktif
            < Pesan masuk
            ** bisik pelan
            - taruhan ini baru dimulai hari ini...
            // rasio tertinggi untuk keberhasilanmu...
            A // B // C
            [Kotak 1
            // Kotak 2
            Dialog tanpa awalan
        """.trimIndent()

        val entries = ScriptParser.parseEntries(raw, ScriptFormat.TXT)
        assertEquals(13, entries.size)

        assertEquals("satu banding tiga?", entries[0].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[0].kind)
        assertFalse(entries[0].isContinuation)
        assertEquals("Balon", entries[0].displayBadge)

        assertEquals("Bab 12", entries[1].text)
        assertEquals(ScriptEntryKind.BOX, entries[1].kind)
        assertEquals("Kotak", entries[1].displayBadge)

        assertEquals("Sistem aktif", entries[2].text)
        assertEquals(ScriptEntryKind.BOX, entries[2].kind)

        assertEquals("Pesan masuk", entries[3].text)
        assertEquals(ScriptEntryKind.OUTSIDE, entries[3].kind)
        assertEquals("Luar", entries[3].displayBadge)

        assertEquals("bisik pelan", entries[4].text)
        assertEquals(ScriptEntryKind.SMALL, entries[4].kind)
        assertEquals("Kecil", entries[4].displayBadge)

        assertEquals("taruhan ini baru dimulai hari ini...", entries[5].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[5].kind)
        assertFalse(entries[5].isContinuation)

        assertEquals("rasio tertinggi untuk keberhasilanmu...", entries[6].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[6].kind)
        assertTrue(entries[6].isContinuation)
        assertEquals("Sambung", entries[6].displayBadge)

        assertEquals("A", entries[7].text)
        assertFalse(entries[7].isContinuation)
        assertEquals("B", entries[8].text)
        assertTrue(entries[8].isContinuation)
        assertEquals("C", entries[9].text)
        assertTrue(entries[9].isContinuation)

        assertEquals("Kotak 1", entries[10].text)
        assertEquals(ScriptEntryKind.BOX, entries[10].kind)
        assertEquals("Kotak 2", entries[11].text)
        assertEquals(ScriptEntryKind.BOX, entries[11].kind)
        assertTrue(entries[11].isContinuation)

        assertEquals("Dialog tanpa awalan", entries[12].text)
        assertEquals(ScriptEntryKind.BALLOON, entries[12].kind)
        assertFalse(entries[12].isContinuation)
    }

    @Test
    fun executeBatchWithRollback_stripsAllMarkersEvenFromRawStrings_andPreservesJoinedPairing() = runBlocking {
        val rDialog1 = QueuedRegion(id = "D1", x = 150.0, y = 100.0, w = 150.0, h = 100.0, kind = BubbleKind.DIALOG)
        val rJoined1 = QueuedRegion(id = "J1", x = 150.0, y = 260.0, w = 140.0, h = 90.0, kind = BubbleKind.JOINED)
        val rJoined2 = QueuedRegion(id = "J2", x = 180.0, y = 340.0, w = 140.0, h = 90.0, kind = BubbleKind.JOINED)
        val rBox1 = QueuedRegion(id = "B1", x = 150.0, y = 480.0, w = 220.0, h = 80.0, kind = BubbleKind.NARRATION)

        // Simulasikan string mentah bertanda yang masih membawa '-', '//', '[...]', '<', dan '**'
        val rawScript = listOf(
            "- KAPTEN, KITA HARUS BERGERAK!",
            "< Notifikasi HP",
            "** bisik pelan",
            "- TAPI DALANG DI BALIK SEMUA INI...",
            "// ADALAH ORANG YANG SAMA!",
            "[BAB 12: AKHIR]"
        )

        val outcome = MultiRegionManager.executeBatchWithRollback(
            regions = listOf(rDialog1, rJoined1, rJoined2, rBox1),
            pageW = 800,
            pageH = 1200,
            beforeLayers = emptyList(),
            scriptRemaining = rawScript,
            withText = true,
            settings = MultiSettings(autoClean = true, autoFit = true, autoStyles = false),
            styleStore = null,
            measurer = simpleMeasurer,
            runNativeBatchClean = { jobs ->
                EngineResult.Success(BatchCleanResult(cleanedCount = jobs.size, patchCount = jobs.size, dirtyRoi = RoiRectDto(0, 0, 400, 600)))
            }
        )

        assertTrue(outcome is BatchProcessOutcome.Success)
        val ok = outcome as BatchProcessOutcome.Success
        assertEquals(4, ok.nextLayers.size)
        assertEquals("KAPTEN, KITA HARUS BERGERAK!", ok.nextLayers[0].text)
        assertEquals("TAPI DALANG DI BALIK SEMUA INI...", ok.nextLayers[1].text)
        assertEquals("ADALAH ORANG YANG SAMA!", ok.nextLayers[2].text)
        assertEquals("BAB 12: AKHIR", ok.nextLayers[3].text)

        // Pastikan tidak ada satu pun layer yang masih mengandung simbol penanda mentah
        assertTrue(ok.nextLayers.none { it.text.startsWith("-") || it.text.startsWith("//") || it.text.startsWith("[") || it.text.startsWith("<") || it.text.startsWith("**") })

        // `<` dan `**` masuk manualPending tanpa menggeser urutan dialog/balon menempel
        assertEquals(2, ok.manualPending.size)
        assertEquals("Notifikasi HP", ok.manualPending[0].entry.text)
        assertEquals(ScriptEntryKind.OUTSIDE, ok.manualPending[0].entry.kind)
        assertEquals("bisik pelan", ok.manualPending[1].entry.text)
        assertEquals(ScriptEntryKind.SMALL, ok.manualPending[1].entry.kind)

        // Pengaman defensif buildLayerForRegion bila dipanggil langsung dengan string mentah
        val directLayer = MultiRegionManager.buildLayerForRegion(
            region = rDialog1,
            text = "// TEKS LANGSUNG",
            styleStore = null,
            autoStyles = false,
            autoFit = true,
            measurer = simpleMeasurer
        )
        assertEquals("TEKS LANGSUNG", directLayer.text)
    }

    @Test
    fun canvasViewportMath_clampPanAndVerticalScrollbarRoundTrip() {
        val viewportW = 1080f
        val viewportH = 1600f
        val imgW = 800
        val imgH = 4000
        val zoom = 1.2f
        val scaledH = imgH * zoom // 4800f > 1600f

        // Clamp ekstrem atas & bawah
        val (_, topClamped) = CanvasViewportMath.clampPan(0f, 5000f, viewportW, viewportH, imgW, imgH, zoom)
        assertEquals(CanvasViewportMath.EDGE_MARGIN_PX, topClamped, 0.01f)

        val (_, botClamped) = CanvasViewportMath.clampPan(0f, -99999f, viewportW, viewportH, imgW, imgH, zoom)
        assertEquals(viewportH - scaledH - CanvasViewportMath.EDGE_MARGIN_PX, botClamped, 0.01f)

        // Round-trip fraction 0.0, 0.35, 1.0 ↔ panY
        listOf(0f, 0.35f, 0.72f, 1f).forEach { frac ->
            val panY = CanvasViewportMath.panYFromScrollFraction(frac, viewportH, scaledH)
            val recovered = CanvasViewportMath.verticalScrollFraction(panY, viewportH, scaledH)
            assertEquals(frac, recovered, 0.001f)
        }

        // Thumb fraction berada di rentang aman 0.08..1.0
        val tf = CanvasViewportMath.thumbFraction(viewportH, scaledH)
        assertTrue(tf in 0.08f..1.0f)
        assertEquals(viewportH / scaledH, tf, 0.001f)
    }
}
