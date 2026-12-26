package id.impura.inkora

import id.impura.inkora.ai.LamaInpaintMath
import id.impura.inkora.ai.LamaModelManager
import id.impura.inkora.ai.LamaModelStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LamaInpaintTest {

    @Test
    fun `computeContextCrop menangani strip webtoon tinggi, pojok kiri-atas, dan masker kecil vs besar`() {
        // 1. Strip webtoon tinggi (800 x 12000), masker kecil di tengah (x=350..420, y=5400..5440)
        val stripCrop = LamaInpaintMath.computeContextCrop(
            maskMinX = 350,
            maskMinY = 5400,
            maskMaxX = 420,
            maskMaxY = 5440,
            imgW = 800,
            imgH = 12000
        )
        assertNotNull(stripCrop)
        stripCrop!!
        assertTrue(stripCrop.x in 0..350)
        assertTrue(stripCrop.y in 0..5400)
        assertTrue(stripCrop.x + stripCrop.w in 421..800)
        assertTrue(stripCrop.y + stripCrop.h in 5441..12000)
        // Harus berbentuk kotak proporsional dengan padding konteks minimal 64 px
        assertEquals(stripCrop.w, stripCrop.h)
        assertTrue(stripCrop.w >= 71 + 128)

        // 2. Pojok kiri-atas (0..20, 0..15) pada gambar 600 x 900 -> tidak negatif / OOB
        val cornerCrop = LamaInpaintMath.computeContextCrop(
            maskMinX = 0,
            maskMinY = 0,
            maskMaxX = 20,
            maskMaxY = 15,
            imgW = 600,
            imgH = 900
        )!!
        assertEquals(0, cornerCrop.x)
        assertEquals(0, cornerCrop.y)
        assertTrue(cornerCrop.x + cornerCrop.w <= 600)
        assertTrue(cornerCrop.y + cornerCrop.h <= 900)

        // 3. Masker besar melebihi lebar gambar (760 x 500 pada 800 x 12000) -> di-clamp ke 800
        val largeCrop = LamaInpaintMath.computeContextCrop(
            maskMinX = 20,
            maskMinY = 2000,
            maskMaxX = 779,
            maskMaxY = 2499,
            imgW = 800,
            imgH = 12000
        )!!
        assertEquals(0, largeCrop.x)
        assertEquals(800, largeCrop.w)
        assertTrue(largeCrop.y >= 0 && largeCrop.y + largeCrop.h <= 12000)
        assertTrue(largeCrop.y <= 2000 && largeCrop.y + largeCrop.h >= 2500)
    }

    @Test
    fun `detectOutputMultiplier membedakan rentang 0-1 dan 0-255 secara adaptif`() {
        val unitRange = floatArrayOf(0.0f, 0.25f, 0.78f, 1.0f)
        assertEquals(255f, LamaInpaintMath.detectOutputMultiplier(unitRange), 0.001f)
        assertEquals(128, LamaInpaintMath.toByteChannel(0.502f, 255f))

        val byteRange = floatArrayOf(0.0f, 45.2f, 198.7f, 254.9f)
        assertEquals(1f, LamaInpaintMath.detectOutputMultiplier(byteRange), 0.001f)
        assertEquals(199, LamaInpaintMath.toByteChannel(198.7f, 1f))
        assertEquals(255, LamaInpaintMath.toByteChannel(310.0f, 1f))
        assertEquals(0, LamaInpaintMath.toByteChannel(-12.0f, 1f))
    }

    @Test
    fun `compositeMaskOnlyArgb menjaga 100 persen piksel di luar masker tidak berubah`() {
        val w = 24
        val h = 24
        val n = w * h
        val base = IntArray(n) { i ->
            val r = (i * 7) and 0xFF
            val g = (i * 13) and 0xFF
            val b = (i * 19) and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val inpainted = IntArray(n) { 0xFF10E050.toInt() }
        val maskAlpha = IntArray(n)
        // Tandai kotak tengah 10x10 (x=7..16, y=7..16)
        for (y in 7..16) {
            for (x in 7..16) {
                maskAlpha[y * w + x] = 255
            }
        }

        val out = LamaInpaintMath.compositeMaskOnlyArgb(
            baseCropArgb = base,
            inpaintedCropArgb = inpainted,
            maskCropAlpha = maskAlpha,
            cropW = w,
            cropH = h,
            featherPx = 2
        )

        for (i in 0 until n) {
            if (maskAlpha[i] == 0) {
                assertEquals("Piksel luar masker #$i wajib identik bit-per-bit", base[i], out[i])
            }
        }
        // Inti masker (11, 11) berjarak > 2 px dari tepi -> 100% mengikuti inpainted
        assertEquals(inpainted[11 * w + 11], out[11 * w + 11])
        // Tepi dalam masker (7, 11) berjarak 1 px -> ter-feather (campuran base & inpainted)
        assertNotEquals(base[11 * w + 7], out[11 * w + 7])
        assertNotEquals(inpainted[11 * w + 7], out[11 * w + 7])
    }

    @Test
    fun `status LamaModelManager, validasi header ONNX, dan verifikasi SHA-256`() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "inkora_lama_test_${System.nanoTime()}")
        tmpDir.mkdirs()
        try {
            val missing = File(tmpDir, "missing.onnx")
            assertEquals(LamaModelStatus.NOT_INSTALLED, LamaModelManager.evaluateModelStatus(missing, false))
            assertEquals(LamaModelStatus.DOWNLOADING, LamaModelManager.evaluateModelStatus(missing, true))

            // Buat file dummy >= 1024 byte dengan header mirip protobuf ONNX (ir_version tag 0x08)
            val modelFile = File(tmpDir, "dummy.onnx")
            val payload = ByteArray(2048) { idx -> if (idx == 0) 0x08 else ((idx * 31) and 0xFF).toByte() }
            modelFile.writeBytes(payload)

            assertEquals(LamaModelStatus.READY, LamaModelManager.evaluateModelStatus(modelFile, false))
            assertTrue(LamaModelManager.hasValidOnnxHeader(modelFile))
            assertFalse(LamaModelManager.isLikelyOnnxHeader("<!DOCTYPE html><html>404</html>".toByteArray()))
            assertFalse(LamaModelManager.isLikelyOnnxHeader("version https://git-lfs.github.com/spec/v1".toByteArray()))

            val actualSha = LamaModelManager.computeFileSha256(modelFile)
            assertEquals(64, actualSha.length)
            assertTrue(LamaModelManager.verifyFileSha256(modelFile, actualSha))
            assertTrue(LamaModelManager.verifyFileSha256(modelFile, actualSha.uppercase()))
            assertFalse(LamaModelManager.verifyFileSha256(modelFile, "0".repeat(64)))
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
