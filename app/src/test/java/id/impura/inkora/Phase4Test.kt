package id.impura.inkora

import id.impura.inkora.editor.BubbleArea
import id.impura.inkora.editor.BundledFont
import id.impura.inkora.editor.ExportAndDecodeSafety
import id.impura.inkora.editor.ExportMode
import id.impura.inkora.editor.ProjectPageSnapshot
import id.impura.inkora.editor.ProjectSnapshot
import id.impura.inkora.editor.ProjectStorage
import id.impura.inkora.editor.QueuedRegion
import id.impura.inkora.editor.ScriptQueueState
import id.impura.inkora.editor.TextAlignMode
import id.impura.inkora.editor.TextFlow
import id.impura.inkora.editor.TextLayer
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.WarpKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * Unit test JVM murni Fase 4:
 * 1. Round-trip `.inkora` streaming (multi-halaman, Base64 byte-exact, `quad`, `profile[41]`, font desktop web).
 * 2. Penolakan aman berkas `.inkora` rusak/terpotong (tidak crash, bersihkan temp).
 * 3. Pemetaan 5 mode ekspor (ekstensi, MIME, nama berkas) & perhitungan downsample aman gambar super tinggi.
 */
class Phase4Test {

    @Test
    fun projectStorage_roundTripStreaming_preservesMultiPageQuadProfileAndWebFonts() {
        val workDir = Files.createTempDirectory("inkora_proj_rt").toFile()
        try {
            val img1Bytes = ByteArray(1024) { (it * 13 + 7).toByte() }
            val img2Bytes = ByteArray(2051) { (it * 29 + 3).toByte() } // panjang bukan kelipatan 3 (uji padding Base64)
            val img1File = File(workDir, "p1.png").apply { writeBytes(img1Bytes) }
            val img2File = File(workDir, "p2.png").apply { writeBytes(img2Bytes) }

            val profile41 = IntArray(41) { i -> 50 + (i % 40) }
            val quad = doubleArrayOf(-0.5, -0.27, 0.5, -0.65, 0.5, 0.65, -0.5, 0.27)
            val layer1 = TextLayer(
                id = "L1",
                text = "Halo \"Dunia\"\nBaris kedua",
                x = 320.5,
                y = 215.25,
                w = 240.0,
                fontFamily = "Arial", // Font desktop web -> fallback SANS_SERIF di EditorContracts
                size = 34,
                bold = true,
                italic = true,
                align = TextAlignMode.LEFT,
                colorArgb = 0xFF305FF1.toInt(),
                stroke = true,
                strokeSize = 4,
                strokeColorArgb = 0xFF121429.toInt(),
                flow = TextFlow.DIAMOND,
                rowCount = 3,
                warp = WarpKind.ARC,
                bend = -45,
                quad = quad,
                kind = BubbleKind.SYSTEM,
                bubble = BubbleArea(
                    x = 320.5,
                    y = 215.25,
                    w = 300.0,
                    h = 220.0,
                    kind = BubbleKind.SYSTEM,
                    shape = BubbleShape.RECT,
                    profile = profile41
                )
            )
            val layer2 = TextLayer(
                id = "L2",
                text = "Halaman dua",
                x = 150.0,
                y = 400.0,
                fontFamily = "Georgia",
                size = 26
            )

            val snapshot = ProjectSnapshot(
                title = "Bab 01: Senja",
                activePageIndex = 1,
                scriptQueue = ScriptQueueState(listOf("Dialog 1", "Dialog 2", "Dialog 3"), activeIndex = 2),
                pages = listOf(
                    ProjectPageSnapshot(
                        title = "Hal 1",
                        width = 1000,
                        height = 1380,
                        imageFile = img1File,
                        layers = listOf(layer1),
                        multiQueue = listOf(QueuedRegion(x = 120.0, y = 200.0, w = 160.0, h = 90.0, kind = BubbleKind.THOUGHT))
                    ),
                    ProjectPageSnapshot(
                        title = "Hal 2",
                        width = 800,
                        height = 1600,
                        imageFile = img2File,
                        layers = listOf(layer2)
                    )
                )
            )

            val baos = ByteArrayOutputStream()
            ProjectStorage.writeProjectStreaming(snapshot, baos).getOrThrow()

            val readTempDir = File(workDir, "read_tmp")
            val loaded = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream(baos.toByteArray()),
                readTempDir
            ).getOrThrow()

            assertEquals("Bab 01: Senja", loaded.title)
            assertEquals(1, loaded.activePageIndex)
            assertEquals(listOf("Dialog 1", "Dialog 2", "Dialog 3"), loaded.scriptQueue.lines)
            assertEquals(2, loaded.scriptQueue.activeIndex)
            assertEquals(2, loaded.pages.size)

            // Verifikasi data biner gambar didekode streaming secara byte-exact
            assertArrayEquals(img1Bytes, loaded.pages[0].imageFile.readBytes())
            assertArrayEquals(img2Bytes, loaded.pages[1].imageFile.readBytes())

            // Verifikasi metadata TextLayer, quad, profile[41], & kompatibilitas font web
            val outL1 = loaded.pages[0].layers.single()
            assertEquals("Halo \"Dunia\"\nBaris kedua", outL1.text)
            assertEquals("Arial", outL1.fontFamily)
            assertEquals(
                BundledFont.Companion.SystemFallbackKind.SANS_SERIF,
                BundledFont.resolveWebSystemFallback(outL1.fontFamily)
            )
            assertEquals(WarpKind.ARC, outL1.warp)
            assertEquals(-45, outL1.bend)
            assertEquals(TextFlow.DIAMOND, outL1.flow)
            assertNotNull(outL1.quad)
            assertArrayEquals(quad, outL1.quad!!, 1e-6)
            assertNotNull(outL1.bubble?.profile)
            assertArrayEquals(profile41, outL1.bubble!!.profile!!)
            assertEquals(1, loaded.pages[0].multiQueue.size)
            assertEquals(BubbleKind.THOUGHT, loaded.pages[0].multiQueue[0].kind)

            val outL2 = loaded.pages[1].layers.single()
            assertEquals(
                BundledFont.Companion.SystemFallbackKind.SERIF,
                BundledFont.resolveWebSystemFallback(outL2.fontFamily)
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun projectStorage_handlesWebThumbField_andRejectsCorruptOrTruncatedFilesSafely() {
        val workDir = Files.createTempDirectory("inkora_proj_err").toFile()
        try {
            // 1) Proyek format web V5 dengan field `thumb` Base64 -> dilewati bersih tanpa error
            val webJson = """
                {
                  "title": "Dari Web V5",
                  "at": 0,
                  "script": "Satu\nDua",
                  "line": 1,
                  "pages": [
                    {
                      "name": "Halaman Web",
                      "w": 800,
                      "h": 1200,
                      "thumb": "data:image/jpeg;base64,/9j/4AAQSkZJRg==",
                      "src": "data:image/png;base64,iVBORw0KGgo=",
                      "layers": [{"text": "Tes", "x": 100, "y": 100, "w": 150, "font": "Courier New", "size": 24}]
                    }
                  ]
                }
            """.trimIndent()
            val ok = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream(webJson.toByteArray(StandardCharsets.UTF_8)),
                File(workDir, "ok_tmp")
            )
            assertTrue(ok.isSuccess)
            val data = ok.getOrThrow()
            assertEquals("Dari Web V5", data.title)
            assertEquals("Courier New", data.pages[0].layers[0].fontFamily)
            assertEquals(
                BundledFont.Companion.SystemFallbackKind.MONOSPACE,
                BundledFont.resolveWebSystemFallback("Courier New")
            )

            // 2) JSON terpotong di tengah -> gagal aman & membersihkan file temp
            val truncatedDir = File(workDir, "trunc_tmp")
            val truncated = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream("""{"title":"Rusak","pages":[{"name":"P1","w":100,"h":100,"src":"data:image/png;base64,AAAA""".toByteArray()),
                truncatedDir
            )
            assertTrue(truncated.isFailure)
            assertEquals(0, truncatedDir.listFiles()?.size ?: 0)

            // 3) Dimensi melampaui batas keras 43 MP -> ditolak aman
            val oversizeJson = """{"title":"Besar","pages":[{"name":"P1","w":10000,"h":5000,"src":"data:image/png;base64,AAAA","layers":[]}]}"""
            val oversize = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream(oversizeJson.toByteArray()),
                File(workDir, "over_tmp")
            )
            assertTrue(oversize.isFailure)

            // 4) Tanpa halaman -> ditolak aman
            val emptyPages = ProjectStorage.readProjectStreaming(
                ByteArrayInputStream("""{"title":"Kosong","pages":[]}""".toByteArray()),
                File(workDir, "empty_tmp")
            )
            assertTrue(emptyPages.isFailure)
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun exportModesAndSafeDownsample_matchContracts() {
        // 5 mode ekspor lengkap
        assertEquals(5, ExportMode.entries.size)
        assertEquals("image/png", ExportMode.PNG.mimeType)
        assertEquals("image/jpeg", ExportMode.JPEG.mimeType)
        assertEquals("image/webp", ExportMode.WEBP.mimeType)
        assertEquals("image/png", ExportMode.PNG_TEXT_ONLY.mimeType)
        assertEquals("image/png", ExportMode.PNG_BG_ONLY.mimeType)
        assertFalse(ExportMode.PNG.supportsQuality)
        assertTrue(ExportMode.JPEG.supportsQuality)
        assertTrue(ExportMode.WEBP.supportsQuality)

        // Penamaan berkas tunggal & multi-halaman
        assertEquals(
            "Bab-1-teks.png",
            ExportAndDecodeSafety.buildExportFileName("Bab 1", 0, 1, ExportMode.PNG_TEXT_ONLY)
        )
        assertEquals(
            "Bab-1-02-latar.png",
            ExportAndDecodeSafety.buildExportFileName("Bab 1", 1, 3, ExportMode.PNG_BG_ONLY)
        )
        assertEquals(
            "Bab-1-03.webp",
            ExportAndDecodeSafety.buildExportFileName("Bab 1", 2, 3, ExportMode.WEBP)
        )

        // Downsample aman untuk gambar normal vs strip webtoon super tinggi
        assertEquals(1, ExportAndDecodeSafety.computeSafeInSampleSize(1000, 1380))
        assertEquals(1, ExportAndDecodeSafety.computeSafeInSampleSize(1200, 10000)) // 12 MP <= 16 MP
        assertEquals(2, ExportAndDecodeSafety.computeSafeInSampleSize(1200, 25000)) // 30 MP -> 1/4 = 7.5 MP
        assertTrue(ExportAndDecodeSafety.computeSafeInSampleSize(800, 40000) >= 2) // sisi > 32.767 px
    }
}
