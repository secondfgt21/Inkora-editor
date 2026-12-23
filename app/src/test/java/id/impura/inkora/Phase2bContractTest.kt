package id.impura.inkora

import id.impura.inkora.editor.AlphaFormat
import id.impura.inkora.engine.PremultipliedRgbaBuffer
import id.impura.inkora.engine.RgbaBuffer
import id.impura.inkora.nativebridge.BubbleKind
import id.impura.inkora.nativebridge.BubbleShape
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.NativeJsonParser
import id.impura.inkora.nativebridge.NativeStatus
import id.impura.inkora.nativebridge.RoiRectDto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * Unit test JVM murni Fase 2B untuk:
 * 1. Pemetaan kode error baru (`-5`, `-6`, `-7`, `-8`, `-9`) & pesan Bahasa Indonesia ramah.
 * 2. Parsing DTO/metadata hasil JNI (`detectAndClean`, `scan`, `warpPlan`, `batchClean`).
 * 3. Kontrak buffer eksplisit `Premultiplied RGBA8` (Warp) vs `Straight RGBA8` (Cleaner/Repair).
 */
class Phase2bContractTest {

    @Test
    fun nativeStatusCodes_matchRustAndHaveFriendlyIndonesianMessages() {
        val codes = listOf(
            NativeStatus.ERR_ROI_OUT_OF_BOUNDS to -5,
            NativeStatus.ERR_ROI_TOO_LARGE to -6,
            NativeStatus.ERR_CANCELLED to -7,
            NativeStatus.ERR_INVALID_PARAMETER to -8,
            NativeStatus.ERR_NOT_FOUND to -9
        )
        for ((actual, expected) in codes) {
            assertEquals(expected, actual)
            val msg = NativeStatus.toIndonesianMessage(actual)
            assertTrue("Pesan untuk kode $actual tidak boleh kosong", msg.isNotBlank())
            assertFalse("Pesan untuk kode $actual tidak boleh fallback generik", msg.startsWith("Kesalahan pemrosesan gambar"))
        }
    }

    @Test
    fun parseDetectAndClean_parsesMetadataProfileOutlineAndDarkRule() {
        val profileStr = (0 until 41).joinToString(",") { if (it == 20) "92" else "70" }
        val json = """
            {
              "status": 0,
              "found": true,
              "kind": 4,
              "shape": 1,
              "x": 725.5,
              "y": 1080.25,
              "w": 420.0,
              "h": 260.0,
              "r": 36,
              "g": 157,
              "b": 198,
              "cleanable": true,
              "fallback": false,
              "profile": [$profileStr],
              "outline": [510.0, 942.0, 940.0, 942.0, 940.0, 1218.0],
              "repairedPixels": 4120,
              "roi": [500, 930, 450, 290]
            }
        """.trimIndent()

        val parsed = NativeJsonParser.parseDetectAndClean(json)
        assertTrue(parsed is EngineResult.Success)
        val data = (parsed as EngineResult.Success).data
        assertTrue(data.found)
        assertEquals(4120, data.repairedPixels)
        assertEquals(RoiRectDto(500, 930, 450, 290), data.dirtyRoi)

        val meta = data.metadata
        assertNotNull(meta)
        assertEquals(BubbleKind.SYSTEM, meta!!.kind)
        assertEquals(BubbleShape.RECT, meta.shape)
        assertEquals(725.5, meta.x, 1e-4)
        assertEquals(1080.25, meta.y, 1e-4)
        assertEquals(41, meta.profile?.size)
        assertEquals(92, meta.profile?.get(20))
        assertEquals(6, meta.outline?.size)
        assertFalse(meta.prefersLightText) // system panel luminance = 36*0.3 + 157*0.59 + 198*0.11 = 125.21

        // Uji aturan luminance gelap (< 88 -> prefersLightText = true)
        val darkJson = """
            {"status":0,"found":true,"kind":0,"shape":0,"x":100.0,"y":100.0,"w":80.0,"h":60.0,
             "r":30,"g":34,"b":46,"cleanable":true,"fallback":true,"profile":null,"outline":null,
             "repairedPixels":0,"roi":null}
        """.trimIndent()
        val darkMeta = (NativeJsonParser.parseDetectAndClean(darkJson) as EngineResult.Success).data.metadata!!
        assertTrue(darkMeta.fallback)
        assertTrue(darkMeta.prefersLightText)
    }

    @Test
    fun parseErrorStatus_mapsCancelledAndRoiErrorsProperly() {
        val cancelled = NativeJsonParser.parseBatchClean("""{"status":-7}""")
        assertTrue(cancelled is EngineResult.Failure)
        assertEquals(NativeStatus.ERR_CANCELLED, (cancelled as EngineResult.Failure).code)

        val roiTooLarge = NativeJsonParser.parseRepairRoi("""{"status":-6}""")
        assertTrue(roiTooLarge is EngineResult.Failure)
        assertEquals(NativeStatus.ERR_ROI_TOO_LARGE, (roiTooLarge as EngineResult.Failure).code)

        val outOfBounds = NativeJsonParser.parseScanBalloons("""{"status":-5}""")
        assertTrue(outOfBounds is EngineResult.Failure)
        assertEquals(NativeStatus.ERR_ROI_OUT_OF_BOUNDS, (outOfBounds as EngineResult.Failure).code)
    }

    @Test
    fun parseWarpPlanAndBatchClean_succeeds() {
        val warpPlanJson = """
            {"status":0,"boxW":160.0,"boxH":60.0,"factor":1.4680,"srcW":320,"srcH":120,
             "left":-80,"top":-44,"width":160,"height":89,"outW":240,"outH":134}
        """.trimIndent()
        val planRes = NativeJsonParser.parseWarpPlan(warpPlanJson) as EngineResult.Success
        assertEquals(320, planRes.data.srcW)
        assertEquals(120, planRes.data.srcH)
        assertEquals(240, planRes.data.outW)
        assertEquals(134, planRes.data.outH)
        assertEquals(-80L, planRes.data.left)

        val batchJson = """{"status":0,"cleanedCount":6,"patchCount":6,"dirtyRoi":[80,70,860,1150]}"""
        val batchRes = NativeJsonParser.parseBatchClean(batchJson) as EngineResult.Success
        assertEquals(6, batchRes.data.cleanedCount)
        assertEquals(RoiRectDto(80, 70, 860, 1150), batchRes.data.dirtyRoi)
    }

    @Test
    fun bufferContracts_distinguishStraightCleanerVsPremultipliedWarpByteOrder() {
        // 1 piksel semi-transparan: R=255, G=200, B=100, A=128 (0x80FFC864)
        val argb = intArrayOf((128 shl 24) or (255 shl 16) or (200 shl 8) or 100)

        // Kontrak Cleaner/Repair/Bubbles: Straight RGBA8 [R, G, B, A]
        val straightBytes = RgbaBuffer.argbIntsToStraightRgba(argb)
        val straightBuf = RgbaBuffer(1, 1, straightBytes)
        assertEquals(AlphaFormat.STRAIGHT_RGBA8, straightBuf.alphaFormat)
        assertArrayEquals(
            byteArrayOf(255.toByte(), 200.toByte(), 100.toByte(), 128.toByte()),
            straightBuf.bytes
        )

        // Direct buffer round-trip tanpa merubah urutan [R, G, B, A]
        val direct = straightBuf.toDirectByteBuffer()
        assertTrue(direct.isDirect)
        assertEquals(4, direct.capacity())
        assertEquals(255, direct.get(0).toInt() and 0xFF)
        assertEquals(200, direct.get(1).toInt() and 0xFF)
        assertEquals(100, direct.get(2).toInt() and 0xFF)
        assertEquals(128, direct.get(3).toInt() and 0xFF)

        // Kontrak Warp: Premultiplied RGBA8 [R*A/255, G*A/255, B*A/255, A]
        val premulBytes = PremultipliedRgbaBuffer.premultiplyStraightBytes(straightBytes)
        val premulDirect = ByteBuffer.allocateDirect(4).apply {
            put(premulBytes)
            rewind()
        }
        val premulBuf = PremultipliedRgbaBuffer(1, 1, premulDirect)
        assertEquals(AlphaFormat.PREMULTIPLIED_RGBA8, premulBuf.alphaFormat)
        val r = premulBytes[0].toInt() and 0xFF
        val g = premulBytes[1].toInt() and 0xFF
        val b = premulBytes[2].toInt() and 0xFF
        val a = premulBytes[3].toInt() and 0xFF
        assertEquals(128, a)
        assertEquals(128, r) // round(255 * 128 / 255)
        assertEquals(100, g) // round(200 * 128 / 255)
        assertEquals(50, b)  // round(100 * 128 / 255)
        assertTrue("Invarian premultiplied: R,G,B <= A", r <= a && g <= a && b <= a)
    }
}
