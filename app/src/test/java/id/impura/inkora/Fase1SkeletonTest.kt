package id.impura.inkora

import id.impura.inkora.editor.ArchitectureContracts
import id.impura.inkora.editor.BundledFont
import id.impura.inkora.engine.RgbaBuffer
import id.impura.inkora.nativebridge.NativeStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Fase1SkeletonTest {

    @Test
    fun rgbaBuffer_roundTripArgbToStraightRgbaPreservesChannelsAndAlpha() {
        val samplePixels = intArrayOf(
            0xFF305FF1.toInt(), // Biru Inkora opaque
            0x80FFFFFF.toInt(), // Putih semi-transparan (alpha = 128)
            0x00000000,         // Transparan penuh
            0xC81B2336.toInt()  // Teks gelap alpha 200
        )

        val rgba = RgbaBuffer.argbIntsToStraightRgba(samplePixels)
        assertEquals(16, rgba.size)

        // Piksel pertama: R=0x30, G=0x5F, B=0xF1, A=0xFF
        assertEquals(0x30, rgba[0].toInt() and 0xFF)
        assertEquals(0x5F, rgba[1].toInt() and 0xFF)
        assertEquals(0xF1, rgba[2].toInt() and 0xFF)
        assertEquals(0xFF, rgba[3].toInt() and 0xFF)

        // Piksel kedua: alpha wajib tetap 0x80 tanpa premultiply
        assertEquals(0xFF, rgba[4].toInt() and 0xFF)
        assertEquals(0x80, rgba[7].toInt() and 0xFF)

        val restored = RgbaBuffer.straightRgbaToArgbInts(rgba)
        assertArrayEquals(samplePixels, restored)
    }

    @Test
    fun bundledFonts_allSevenTtfFilesExistInAssetsDirectory() {
        assertEquals(7, BundledFont.entries.size)

        // Saat dijalankan dari modul :app, user.dir menunjuk ke folder app/
        val userDir = File(System.getProperty("user.dir") ?: ".")
        val assetsRoot = if (File(userDir, "src/main/assets").isDirectory) {
            File(userDir, "src/main/assets")
        } else {
            File(userDir, "app/src/main/assets")
        }

        for (font in BundledFont.entries) {
            val file = File(assetsRoot, font.assetPath)
            assertTrue("Font wajib tersedia: ${file.path}", file.isFile && file.length() > 1000L)
        }

        // Pastikan aset berat senja.png tidak pernah ikut masuk ke dalam assets APK
        assertTrue(
            "senja.png tidak boleh berada di dalam assets APK",
            !File(assetsRoot, "senja.png").exists()
        )
    }

    @Test
    fun desktopWebFontPresets_mapToValidAndroidSystemFallbacks() {
        assertNotNull(BundledFont.resolveWebSystemFallback("Arial"))
        assertNotNull(BundledFont.resolveWebSystemFallback("Georgia"))
        assertNotNull(BundledFont.resolveWebSystemFallback("Times New Roman"))
        assertNotNull(BundledFont.resolveWebSystemFallback("Courier New"))
        assertNotNull(BundledFont.resolveWebSystemFallback("Verdana"))
    }

    @Test
    fun nativeStatus_providesFriendlyIndonesianMessages() {
        assertTrue(NativeStatus.toIndonesianMessage(NativeStatus.ERR_PANIC).contains("catch_unwind"))
        assertTrue(NativeStatus.toIndonesianMessage(NativeStatus.ERR_INVALID_DIMENSIONS).isNotBlank())
        assertTrue(ArchitectureContracts.MAX_RAYON_BATCH_THREADS in 2..4)
    }
}
