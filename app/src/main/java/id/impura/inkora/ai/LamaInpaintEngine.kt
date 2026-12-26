package id.impura.inkora.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import id.impura.inkora.nativebridge.RoiRectDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LamaCropRect(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

data class LamaInpaintResult(
    val bitmap: Bitmap,
    val dirtyRoi: RoiRectDto,
    val cropRect: LamaCropRect,
    val maskedPixels: Int
)

/**
 * Matematika pure-JVM untuk cropping ROI cerdas, normalisasi adaptif output LaMa, dan komposit
 * *mask-only* dengan feather tepi halus. Dipisahkan agar dapat diuji penuh lewat JUnit lokal.
 */
object LamaInpaintMath {

    const val DEFAULT_MODEL_SIZE: Int = 512
    const val MIN_CONTEXT_PADDING_PX: Int = 64
    const val CONTEXT_PADDING_RATIO: Float = 0.45f
    const val DEFAULT_FEATHER_PX: Int = 3
    const val MASK_ALPHA_THRESHOLD: Int = 40

    /**
     * Menghitung kotak crop ber-konteks untuk LaMa dari bounding box masker.
     *
     * - Menambahkan padding konteks `max(64, 0.45 * max(maskW, maskH))`.
     * - Berusaha membentuk kotak proporsional agar rasio aspek garis panel/sinar tetap natural
     *   saat di-resize ke `512×512`, sambil di-clamp aman ke batas `(0..imgW, 0..imgH)` termasuk
     *   pada strip webtoon tinggi (`800×12000`) maupun pojok gambar.
     */
    fun computeContextCrop(
        maskMinX: Int,
        maskMinY: Int,
        maskMaxX: Int,
        maskMaxY: Int,
        imgW: Int,
        imgH: Int
    ): LamaCropRect? {
        if (imgW <= 0 || imgH <= 0) return null
        val x0 = maskMinX.coerceIn(0, imgW - 1)
        val y0 = maskMinY.coerceIn(0, imgH - 1)
        val x1 = maskMaxX.coerceIn(0, imgW - 1)
        val y1 = maskMaxY.coerceIn(0, imgH - 1)
        if (x1 < x0 || y1 < y0) return null

        val maskW = x1 - x0 + 1
        val maskH = y1 - y0 + 1
        val maxDim = max(maskW, maskH)
        val pad = max(MIN_CONTEXT_PADDING_PX, (CONTEXT_PADDING_RATIO * maxDim).roundToInt())

        val desiredSide = max(maskW + pad * 2, maskH + pad * 2)
        val cropW = desiredSide.coerceIn(maskW, imgW)
        val cropH = desiredSide.coerceIn(maskH, imgH)

        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        var cx0 = cx - cropW / 2
        var cy0 = cy - cropH / 2

        // Pastikan seluruh masker tetap berada di dalam crop, lalu clamp ke batas gambar
        if (cx0 > x0) cx0 = x0
        if (cx0 + cropW - 1 < x1) cx0 = x1 - cropW + 1
        if (cy0 > y0) cy0 = y0
        if (cy0 + cropH - 1 < y1) cy0 = y1 - cropH + 1

        cx0 = cx0.coerceIn(0, imgW - cropW)
        cy0 = cy0.coerceIn(0, imgH - cropH)

        return LamaCropRect(x = cx0, y = cy0, w = cropW, h = cropH)
    }

    /**
     * Mendeteksi skala normalisasi output LaMa secara adaptif:
     * beberapa ekspor ONNX mengeluarkan `[0..1]` (`maxVal <= 1.5f`), sementara ekspor lain
     * (seperti `opencv/inpainting_lama`) mengeluarkan langsung `[0..255]`.
     */
    fun detectOutputMultiplier(rawOutput: FloatArray): Float {
        if (rawOutput.isEmpty()) return 1f
        var maxVal = Float.NEGATIVE_INFINITY
        val step = max(1, rawOutput.size / 4096)
        var i = 0
        while (i < rawOutput.size) {
            val v = rawOutput[i]
            if (v.isFinite() && v > maxVal) maxVal = v
            i += step
        }
        return if (maxVal <= 1.5f) 255f else 1f
    }

    /** Mengonversi nilai kanal float output menjadi byte `[0..255]` ter-clamp aman. */
    fun toByteChannel(rawValue: Float, multiplier: Float): Int {
        if (!rawValue.isFinite()) return 0
        return (rawValue * multiplier).roundToInt().coerceIn(0, 255)
    }

    /**
     * Menempelkan hasil inpainting HANYA pada piksel masker (`maskAlpha > MASK_ALPHA_THRESHOLD`)
     * dengan feather halus `featherPx` (2–3 px) ke dalam tepi masker.
     *
     * **Jaminan ketajaman:** setiap piksel di luar masker (`maskAlpha <= MASK_ALPHA_THRESHOLD`)
     * 100% identik dengan `baseCropArgb` (0 perubahan bit).
     */
    fun compositeMaskOnlyArgb(
        baseCropArgb: IntArray,
        inpaintedCropArgb: IntArray,
        maskCropAlpha: IntArray,
        cropW: Int,
        cropH: Int,
        featherPx: Int = DEFAULT_FEATHER_PX
    ): IntArray {
        val n = cropW * cropH
        require(baseCropArgb.size == n && inpaintedCropArgb.size == n && maskCropAlpha.size == n) {
            "Ukuran array komposit tidak cocok."
        }
        val out = baseCropArgb.copyOf()
        val f = featherPx.coerceIn(0, 8)

        // Hitung jarak ke piksel non-masker terdekat (0 di luar masker, 1..f di tepi dalam masker)
        val dist = IntArray(n)
        if (f > 0) {
            val maxDist = f + 1
            for (i in 0 until n) {
                dist[i] = if (maskCropAlpha[i] > MASK_ALPHA_THRESHOLD) maxDist else 0
            }
            // Forward pass (chamfer 4-tetangga sangat cepat O(W*H))
            for (y in 0 until cropH) {
                val row = y * cropW
                for (x in 0 until cropW) {
                    val idx = row + x
                    var d = dist[idx]
                    if (d == 0) continue
                    if (x > 0) d = min(d, dist[idx - 1] + 1)
                    if (y > 0) d = min(d, dist[idx - cropW] + 1)
                    dist[idx] = d
                }
            }
            // Backward pass
            for (y in cropH - 1 downTo 0) {
                val row = y * cropW
                for (x in cropW - 1 downTo 0) {
                    val idx = row + x
                    var d = dist[idx]
                    if (d == 0) continue
                    if (x + 1 < cropW) d = min(d, dist[idx + 1] + 1)
                    if (y + 1 < cropH) d = min(d, dist[idx + cropW] + 1)
                    dist[idx] = d
                }
            }
        }

        for (i in 0 until n) {
            if (maskCropAlpha[i] <= MASK_ALPHA_THRESHOLD) continue
            val weight = if (f <= 0 || dist[i] > f) {
                1f
            } else {
                (dist[i].toFloat() / (f + 1).toFloat()).coerceIn(0f, 1f)
            }
            if (weight >= 0.999f) {
                val baseA = baseCropArgb[i] and 0xFF000000.toInt()
                out[i] = baseA or (inpaintedCropArgb[i] and 0x00FFFFFF)
            } else if (weight > 0f) {
                val src = baseCropArgb[i]
                val dst = inpaintedCropArgb[i]
                val inv = 1f - weight
                val a = (src ushr 24) and 0xFF
                val r = (((src ushr 16) and 0xFF) * inv + ((dst ushr 16) and 0xFF) * weight).roundToInt().coerceIn(0, 255)
                val g = (((src ushr 8) and 0xFF) * inv + ((dst ushr 8) and 0xFF) * weight).roundToInt().coerceIn(0, 255)
                val b = ((src and 0xFF) * inv + (dst and 0xFF) * weight).roundToInt().coerceIn(0, 255)
                out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }
}

private data class LamaSessionContract(
    val imageInputName: String,
    val maskInputName: String,
    val outputName: String,
    val targetW: Int,
    val targetH: Int
)

/**
 * Mesin inferensi **On-Device AI Inpainting (LaMa ONNX)** memakai ONNX Runtime Android.
 *
 * - Memuat `OrtSession` secara *lazy* dan menyimpannya di cache hingga `release()` dipanggil.
 * - Mendeteksi nama & dimensi tensor input/output secara otomatis dari metadata ONNX.
 * - Menjalankan crop ROI ber-konteks `512×512` + komposit *mask-only* ber-feather 3 px di `Dispatchers.Default`.
 */
object LamaInpaintEngine {

    private val sessionLock = Any()
    private var cachedSession: OrtSession? = null
    private var cachedContract: LamaSessionContract? = null
    private var cachedPath: String? = null
    private var cachedLastModified: Long = -1L

    /** Membebaskan sesi ONNX Runtime dari memori (mis. saat model dihapus atau RAM menipis). */
    fun release() {
        synchronized(sessionLock) {
            runCatching { cachedSession?.close() }
            cachedSession = null
            cachedContract = null
            cachedPath = null
            cachedLastModified = -1L
        }
    }

    /** Memvalidasi berkas `.onnx` secara singkat (uji muat + kecocokan kontrak input image/mask). */
    fun validateModelFile(modelFile: File): Result<Unit> = runCatching {
        val env = OrtEnvironment.getEnvironment()
        val opts = buildSessionOptions()
        opts.use { sessionOpts ->
            env.createSession(modelFile.absolutePath, sessionOpts).use { session ->
                inspectContract(session)
            }
        }
    }

    /**
     * Menjalankan inpainting LaMa pada area bermasker di `baseBitmap`.
     * Mengembalikan salinan bitmap baru + `dirtyRoi` untuk disimpan ke `UndoManager`.
     */
    suspend fun inpaintMaskedRegion(
        baseBitmap: Bitmap,
        maskBitmap: Bitmap,
        modelFile: File,
        onStage: (String) -> Unit = {}
    ): Result<LamaInpaintResult> = withContext(Dispatchers.Default) {
        if (!modelFile.isFile) {
            return@withContext Result.failure(IllegalStateException("Model AI LaMa belum tersedia."))
        }
        if (baseBitmap.width != maskBitmap.width || baseBitmap.height != maskBitmap.height) {
            return@withContext Result.failure(IllegalArgumentException("Dimensi masker tidak cocok dengan gambar."))
        }

        try {
            coroutineContext.ensureActive()
            onStage("Menyiapkan area AI LaMa...")

            val imgW = baseBitmap.width
            val imgH = baseBitmap.height
            val bounds = findMaskBounds(maskBitmap)
                ?: return@withContext Result.failure(IllegalStateException("Belum ada area masker yang ditandai."))

            val crop = LamaInpaintMath.computeContextCrop(
                maskMinX = bounds.minX,
                maskMinY = bounds.minY,
                maskMaxX = bounds.maxX,
                maskMaxY = bounds.maxY,
                imgW = imgW,
                imgH = imgH
            ) ?: return@withContext Result.failure(IllegalStateException("Area crop masker tidak valid."))

            coroutineContext.ensureActive()
            onStage("Memuat model AI LaMa...")
            val (session, contract) = getOrCreateSession(modelFile)

            coroutineContext.ensureActive()
            onStage("Memproses AI LaMa (${contract.targetW}×${contract.targetH})...")

            val cropBase = Bitmap.createBitmap(baseBitmap, crop.x, crop.y, crop.w, crop.h)
            val cropMask = Bitmap.createBitmap(maskBitmap, crop.x, crop.y, crop.w, crop.h)
            val scaledBase = Bitmap.createScaledBitmap(cropBase, contract.targetW, contract.targetH, true)
            val scaledMask = Bitmap.createScaledBitmap(cropMask, contract.targetW, contract.targetH, false)

            val outputScaledBitmap: Bitmap = try {
                runOnnxSession(session, contract, scaledBase, scaledMask)
            } finally {
                if (scaledBase !== cropBase) scaledBase.recycle()
                if (scaledMask !== cropMask) scaledMask.recycle()
            }

            coroutineContext.ensureActive()
            onStage("Menggabungkan hasil AI...")

            val resizedOut = if (outputScaledBitmap.width != crop.w || outputScaledBitmap.height != crop.h) {
                Bitmap.createScaledBitmap(outputScaledBitmap, crop.w, crop.h, true).also {
                    outputScaledBitmap.recycle()
                }
            } else {
                outputScaledBitmap
            }

            val n = crop.w * crop.h
            val baseCropPx = IntArray(n)
            val outCropPx = IntArray(n)
            val maskCropPx = IntArray(n)
            cropBase.getPixels(baseCropPx, 0, crop.w, 0, 0, crop.w, crop.h)
            resizedOut.getPixels(outCropPx, 0, crop.w, 0, 0, crop.w, crop.h)
            cropMask.getPixels(maskCropPx, 0, crop.w, 0, 0, crop.w, crop.h)
            cropBase.recycle()
            cropMask.recycle()
            resizedOut.recycle()

            val maskAlphas = IntArray(n) { (maskCropPx[it] ushr 24) and 0xFF }
            val composited = LamaInpaintMath.compositeMaskOnlyArgb(
                baseCropArgb = baseCropPx,
                inpaintedCropArgb = outCropPx,
                maskCropAlpha = maskAlphas,
                cropW = crop.w,
                cropH = crop.h,
                featherPx = LamaInpaintMath.DEFAULT_FEATHER_PX
            )

            val resultBitmap = baseBitmap.copy(Bitmap.Config.ARGB_8888, true)
            resultBitmap.setPixels(composited, 0, crop.w, crop.x, crop.y, crop.w, crop.h)

            Result.success(
                LamaInpaintResult(
                    bitmap = resultBitmap,
                    dirtyRoi = RoiRectDto(crop.x, crop.y, crop.w, crop.h),
                    cropRect = crop,
                    maskedPixels = bounds.count
                )
            )
        } catch (oom: OutOfMemoryError) {
            release()
            Result.failure(
                IllegalStateException("Memori HP tidak cukup untuk menjalankan AI LaMa. Coba area masker lebih kecil atau gunakan Smart+.")
            )
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Result.failure(t)
        }
    }

    private fun buildSessionOptions(): OrtSession.SessionOptions {
        val threads = min(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        return OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
    }

    private fun getOrCreateSession(modelFile: File): Pair<OrtSession, LamaSessionContract> {
        val path = modelFile.absolutePath
        val mtime = modelFile.lastModified()
        synchronized(sessionLock) {
            val existing = cachedSession
            val existingContract = cachedContract
            if (existing != null && existingContract != null &&
                cachedPath == path && cachedLastModified == mtime
            ) {
                return existing to existingContract
            }
            runCatching { cachedSession?.close() }
            cachedSession = null
            cachedContract = null

            val env = OrtEnvironment.getEnvironment()
            val session = buildSessionOptions().use { opts ->
                env.createSession(path, opts)
            }
            val contract = inspectContract(session)
            cachedSession = session
            cachedContract = contract
            cachedPath = path
            cachedLastModified = mtime
            return session to contract
        }
    }

    private fun inspectContract(session: OrtSession): LamaSessionContract {
        val inputs = session.inputInfo
        var imageName: String? = null
        var maskName: String? = null
        var targetH = LamaInpaintMath.DEFAULT_MODEL_SIZE
        var targetW = LamaInpaintMath.DEFAULT_MODEL_SIZE

        for ((name, nodeInfo) in inputs) {
            val info = nodeInfo.info as? TensorInfo
            val shape = info?.shape
            val channels = if (shape != null && shape.size == 4) shape[1] else -1L
            val lower = name.lowercase()
            if (channels == 3L || (imageName == null && (lower.contains("image") || lower.contains("img")))) {
                imageName = name
                if (shape != null && shape.size == 4) {
                    if (shape[2] in 64L..2048L) targetH = shape[2].toInt()
                    if (shape[3] in 64L..2048L) targetW = shape[3].toInt()
                }
            } else if (channels == 1L || (maskName == null && lower.contains("mask"))) {
                maskName = name
            }
        }

        if (imageName == null || maskName == null) {
            val keys = inputs.keys.toList()
            if (keys.size >= 2) {
                if (imageName == null) imageName = keys[0]
                if (maskName == null) maskName = keys.first { it != imageName }
            }
        }
        val finalImage = imageName ?: error("Model ONNX tidak memiliki input tensor gambar (3-channel).")
        val finalMask = maskName ?: error("Model ONNX tidak memiliki input tensor masker (1-channel).")
        val outputName = session.outputInfo.keys.firstOrNull()
            ?: error("Model ONNX tidak memiliki output tensor.")

        return LamaSessionContract(
            imageInputName = finalImage,
            maskInputName = finalMask,
            outputName = outputName,
            targetW = targetW,
            targetH = targetH
        )
    }

    private fun runOnnxSession(
        session: OrtSession,
        contract: LamaSessionContract,
        scaledBase: Bitmap,
        scaledMask: Bitmap
    ): Bitmap {
        val tw = contract.targetW
        val th = contract.targetH
        val planeSize = tw * th
        val basePx = IntArray(planeSize)
        val maskPx = IntArray(planeSize)
        scaledBase.getPixels(basePx, 0, tw, 0, 0, tw, th)
        scaledMask.getPixels(maskPx, 0, tw, 0, 0, tw, th)

        // NCHW float32: image [1, 3, H, W] rentang [0..1], mask [1, 1, H, W] biner 0f/1f
        val imgData = FloatArray(3 * planeSize)
        val maskData = FloatArray(planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = basePx[i]
            imgData[i] = ((c ushr 16) and 0xFF) * inv255
            imgData[planeSize + i] = ((c ushr 8) and 0xFF) * inv255
            imgData[2 * planeSize + i] = (c and 0xFF) * inv255
            val a = (maskPx[i] ushr 24) and 0xFF
            maskData[i] = if (a > LamaInpaintMath.MASK_ALPHA_THRESHOLD) 1f else 0f
        }

        val env = OrtEnvironment.getEnvironment()
        val imgTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(imgData),
            longArrayOf(1L, 3L, th.toLong(), tw.toLong())
        )
        val maskTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(maskData),
            longArrayOf(1L, 1L, th.toLong(), tw.toLong())
        )

        imgTensor.use { imgT ->
            maskTensor.use { maskT ->
                val feeds = mapOf(
                    contract.imageInputName to imgT,
                    contract.maskInputName to maskT
                )
                session.run(feeds).use { results ->
                    val outTensor = (results.get(contract.outputName).orElse(null)
                        ?: results[0]) as? OnnxTensor
                        ?: error("Output tensor LaMa tidak didukung.")
                    val outShape = outTensor.info.shape
                    val fb = outTensor.floatBuffer
                    val raw = FloatArray(fb.remaining())
                    fb.get(raw)

                    val mult = LamaInpaintMath.detectOutputMultiplier(raw)
                    val isNhwc = outShape.size == 4 && outShape[3] == 3L && outShape[1] != 3L
                    val outPixels = IntArray(planeSize)
                    if (isNhwc) {
                        for (i in 0 until planeSize) {
                            val base = i * 3
                            val r = LamaInpaintMath.toByteChannel(raw[base], mult)
                            val g = LamaInpaintMath.toByteChannel(raw[base + 1], mult)
                            val b = LamaInpaintMath.toByteChannel(raw[base + 2], mult)
                            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    } else {
                        for (i in 0 until planeSize) {
                            val r = LamaInpaintMath.toByteChannel(raw[i], mult)
                            val g = LamaInpaintMath.toByteChannel(raw[planeSize + i], mult)
                            val b = LamaInpaintMath.toByteChannel(raw[2 * planeSize + i], mult)
                            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                    return Bitmap.createBitmap(outPixels, tw, th, Bitmap.Config.ARGB_8888)
                }
            }
        }
    }

    private data class MaskBounds(
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val count: Int
    )

    private fun findMaskBounds(maskBitmap: Bitmap): MaskBounds? {
        val w = maskBitmap.width
        val h = maskBitmap.height
        val row = IntArray(w)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var count = 0
        for (y in 0 until h) {
            maskBitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val a = (row[x] ushr 24) and 0xFF
                if (a > LamaInpaintMath.MASK_ALPHA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    count++
                }
            }
        }
        return if (count > 0) MaskBounds(minX, minY, maxX, maxY, count) else null
    }
}
