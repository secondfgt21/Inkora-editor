package id.impura.inkora

import id.impura.inkora.editor.CloneStampMath
import id.impura.inkora.editor.HarvestBox
import id.impura.inkora.editor.HarvestRoiResult
import id.impura.inkora.editor.LoupeSampler
import id.impura.inkora.editor.RepairMaskHelper
import id.impura.inkora.nativebridge.RoiRectDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit test JVM murni Fase 3B:
 * 1. Kalkulasi `harvest` Smart Repair (margin 100 px, clamp tepi gambar, batas 1,9 MP).
 * 2. Offset & clamp batas gambar *Clone Stamp*.
 * 3. Ekstraksi grid warna 11×11 (*Loupe Pipet*) di sudut & tepi gambar tanpa IndexOutOfBounds.
 */
class Phase3bTest {

    @Test
    fun harvestRoi_applies100pxMargin_clampsEdges_andEnforces1_9MpLimit() {
        // 1) Di tengah gambar 1000x1380 -> margin tepat 100 px di keempat sisi
        val center = RepairMaskHelper.computeHarvestRoi(
            box = HarvestBox(300.0, 400.0, 420.0, 480.0),
            pageW = 1000,
            pageH = 1380
        )
        assertTrue(center is HarvestRoiResult.Valid)
        assertEquals(RoiRectDto(200, 300, 320, 280), (center as HarvestRoiResult.Valid).roi)

        // 2) Dekat sudut kiri-atas & kanan-bawah -> di-clamp aman ke 0..w, 0..h
        val edge = RepairMaskHelper.computeHarvestRoi(
            box = HarvestBox(15.0, 20.0, 60.0, 70.0),
            pageW = 120,
            pageH = 120
        )
        assertTrue(edge is HarvestRoiResult.Valid)
        assertEquals(RoiRectDto(0, 0, 120, 120), (edge as HarvestRoiResult.Valid).roi)

        // 3) Melampaui 1.900.000 px (mis. 1600 x 1400 = 2.240.000 px) -> TooLarge
        val oversize = RepairMaskHelper.computeHarvestRoi(
            box = HarvestBox(100.0, 100.0, 1500.0, 1300.0),
            pageW = 2000,
            pageH = 2000
        )
        assertTrue(oversize is HarvestRoiResult.TooLarge)
        assertTrue((oversize as HarvestRoiResult.TooLarge).pixels > 1_900_000L)

        // 4) Kotak kosong -> Empty
        assertTrue(
            RepairMaskHelper.computeHarvestRoi(HarvestBox(50.0, 50.0, 50.0, 50.0), 500, 500) is HarvestRoiResult.Empty
        )
    }

    @Test
    fun cloneStampMath_mapsOffsetAndClampsSafelyAtImageBounds() {
        // Pergeseran normal (+40, -20) dari sumber (100, 100) -> (140, 80)
        val normal = CloneStampMath.mapSourcePoint(
            targetX = 240f,
            targetY = 280f,
            dstOriginX = 200f,
            dstOriginY = 300f,
            srcOriginX = 100f,
            srcOriginY = 100f,
            imgW = 500,
            imgH = 500,
            clampToBounds = true
        )
        assertEquals(140f to 80f, normal)

        // Melampaui tepi kiri/atas dengan clamp=true -> di-clamp ke (0, 0)
        val clamped = CloneStampMath.mapSourcePoint(
            targetX = 10f,
            targetY = 10f,
            dstOriginX = 200f,
            dstOriginY = 200f,
            srcOriginX = 30f,
            srcOriginY = 30f,
            imgW = 500,
            imgH = 500,
            clampToBounds = true
        )
        assertEquals(0f to 0f, clamped)

        // Melampaui tepi dengan clamp=false (dipakai stempel agar tidak menyalin piksel tepi berulang) -> null
        val outOfBounds = CloneStampMath.mapSourcePoint(
            targetX = 10f,
            targetY = 10f,
            dstOriginX = 200f,
            dstOriginY = 200f,
            srcOriginX = 30f,
            srcOriginY = 30f,
            imgW = 500,
            imgH = 500,
            clampToBounds = false
        )
        assertNull(outOfBounds)

        // Dirty ROI sapuan dekat tepi di-clamp aman ke ukuran gambar
        val dirty = RepairMaskHelper.strokeDirtyRoi(
            points = listOf(5f to 5f, 20f to 15f),
            radiusPx = 15f,
            extraPadPx = 5,
            pageW = 100,
            pageH = 100
        )
        assertEquals(RoiRectDto(0, 0, 40, 35), dirty)
    }

    @Test
    fun loupeSampler11x11_handlesCornersAndEdgesWithoutOutOfBounds() {
        val w = 20
        val h = 15
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            (0xFF shl 24) or ((x * 10) shl 16) or ((y * 15) shl 8) or 0x80
        }

        // Sudut kiri-atas (0, 0): 5 baris atas & 5 kolom kiri berada di luar gambar -> 0 (transparan)
        val topLeft = LoupeSampler.sample11x11(w, h, 0, 0) { x, y -> pixels[y * w + x] }
        assertNotNull(topLeft)
        assertEquals(121, topLeft!!.gridArgb.size)
        assertEquals(0, topLeft.gridArgb[0]) // (-5, -5) di luar gambar
        assertEquals(pixels[0], topLeft.gridArgb[60]) // tengah (5, 5) = (0, 0)
        assertEquals("#000080", topLeft.hex)

        // Sudut kanan-bawah (w-1, h-1) -> tidak IndexOutOfBounds, kanan-bawah grid = 0
        val botRight = LoupeSampler.sample11x11(w, h, w - 1, h - 1) { x, y -> pixels[y * w + x] }
        assertNotNull(botRight)
        assertEquals(121, botRight!!.gridArgb.size)
        assertEquals(0, botRight.gridArgb[120]) // (+5, +5) di luar gambar
        assertEquals(pixels[(h - 1) * w + (w - 1)], botRight.gridArgb[60])
    }
}
