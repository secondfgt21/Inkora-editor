package id.impura.inkora.engine

import android.graphics.Bitmap
import id.impura.inkora.nativebridge.EngineResult

/**
 * Buffer piksel `Straight RGBA8` (`[R, G, B, A]` tak-terpremultiplikasi, 4 byte per piksel).
 *
 * Selaras 1:1 dengan `ImageData.data` pada HTML5 Canvas di Inkora Web V5.
 */
class RgbaBuffer(
    val width: Int,
    val height: Int,
    val bytes: ByteArray
) {
    init {
        require(width > 0 && height > 0) { "Dimensi buffer harus positif ($width x $height)" }
        val expected = width.toLong() * height.toLong() * 4L
        require(bytes.size.toLong() == expected) {
            "Panjang byte RGBA (${bytes.size}) tidak cocok dengan $width x $height x 4 ($expected)"
        }
    }

    companion object {
        /**
         * Konversi `IntArray` piksel sRGB non-premultiplied (`0xAARRGGBB` dari `Bitmap.getPixels`)
         * menjadi `ByteArray` `Straight RGBA8` (`[R, G, B, A]`).
         */
        fun argbIntsToStraightRgba(argb: IntArray): ByteArray {
            val out = ByteArray(argb.size * 4)
            var offset = 0
            for (color in argb) {
                out[offset] = ((color ushr 16) and 0xFF).toByte()     // R
                out[offset + 1] = ((color ushr 8) and 0xFF).toByte()  // G
                out[offset + 2] = (color and 0xFF).toByte()           // B
                out[offset + 3] = ((color ushr 24) and 0xFF).toByte() // A
                offset += 4
            }
            return out
        }

        /**
         * Konversi `ByteArray` `Straight RGBA8` kembali ke `IntArray` (`0xAARRGGBB`)
         * untuk ditulis ke `Bitmap.setPixels`.
         */
        fun straightRgbaToArgbInts(rgba: ByteArray): IntArray {
            require(rgba.size % 4 == 0) { "Panjang array RGBA harus kelipatan 4" }
            val pixelCount = rgba.size / 4
            val out = IntArray(pixelCount)
            var offset = 0
            for (i in 0 until pixelCount) {
                val r = rgba[offset].toInt() and 0xFF
                val g = rgba[offset + 1].toInt() and 0xFF
                val b = rgba[offset + 2].toInt() and 0xFF
                val a = rgba[offset + 3].toInt() and 0xFF
                out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                offset += 4
            }
            return out
        }

        fun fromBitmap(bitmap: Bitmap): RgbaBuffer {
            val w = bitmap.width
            val h = bitmap.height
            val argb = IntArray(w * h)
            // Bitmap.getPixels menjamin nilai ARGB non-premultiplied (straight alpha) di Android.
            bitmap.getPixels(argb, 0, w, 0, 0, w, h)
            return RgbaBuffer(w, h, argbIntsToStraightRgba(argb))
        }
    }

    fun toBitmap(): Bitmap {
        val argb = straightRgbaToArgbInts(bytes)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(argb, 0, width, 0, 0, width, height)
        return bmp
    }
}

/**
 * Kontrak abstraksi mesin pemroses gambar Inkora Mobile.
 * Seluruh implementasi wajib berjalan di luar main/UI thread (`Dispatchers.Default`).
 */
interface ImageEngine {
    suspend fun getEngineVersion(): EngineResult<String>
    suspend fun invertRgbaBuffer(buffer: RgbaBuffer): EngineResult<RgbaBuffer>
    suspend fun invertPreviewBitmap(source: Bitmap): EngineResult<Bitmap>
}
