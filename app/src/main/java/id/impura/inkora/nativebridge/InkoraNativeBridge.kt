package id.impura.inkora.nativebridge

import java.nio.ByteBuffer

/**
 * Kode status terstruktur yang selaras 1:1 dengan konstanta di `rust_core/src/lib.rs`.
 */
object NativeStatus {
    const val OK: Int = 0
    const val ERR_INVALID_DIMENSIONS: Int = -1
    const val ERR_BUFFER_LENGTH_MISMATCH: Int = -2
    const val ERR_NULL_INPUT: Int = -3
    const val ERR_JNI_ACCESS: Int = -4
    const val ERR_ROI_OUT_OF_BOUNDS: Int = -5
    const val ERR_ROI_TOO_LARGE: Int = -6
    const val ERR_CANCELLED: Int = -7
    const val ERR_INVALID_PARAMETER: Int = -8
    const val ERR_NOT_FOUND: Int = -9
    const val ERR_PANIC: Int = -99
    const val ERR_LIBRARY_NOT_LOADED: Int = -100

    fun toIndonesianMessage(code: Int): String = when (code) {
        OK -> "Berhasil."
        ERR_INVALID_DIMENSIONS -> "Ukuran gambar tidak valid untuk diproses."
        ERR_BUFFER_LENGTH_MISMATCH -> "Ukuran buffer piksel RGBA tidak sesuai dengan dimensi gambar."
        ERR_NULL_INPUT -> "Data gambar kosong saat dikirim ke mesin pemroses."
        ERR_JNI_ACCESS -> "Gagal membaca atau menulis memori gambar di jembatan JNI."
        ERR_ROI_OUT_OF_BOUNDS -> "Area seleksi (ROI) berada di luar batas gambar."
        ERR_ROI_TOO_LARGE -> "Area yang dipilih terlalu besar. Perkecil area seleksi agar hemat memori."
        ERR_CANCELLED -> "Proses dibatalkan."
        ERR_INVALID_PARAMETER -> "Parameter pemrosesan tidak valid (misalnya bentuk perspektif saling menyilang)."
        ERR_NOT_FOUND -> "Balon atau area target tidak ditemukan di titik tersebut."
        ERR_PANIC -> "Terjadi kesalahan internal pada mesin Rust (tertangkap aman oleh catch_unwind)."
        ERR_LIBRARY_NOT_LOADED -> "Pustaka native libinkora_core.so belum termuat pada perangkat ini."
        else -> "Kesalahan pemrosesan gambar (kode $code)."
    }
}

/**
 * Hasil operasi engine yang aman untuk lapisan UI tanpa melempar exception tak tertangani.
 */
sealed interface EngineResult<out T> {
    data class Success<T>(val data: T) : EngineResult<T>
    data class Failure(val code: Int, val message: String) : EngineResult<Nothing>
}

/**
 * Jembatan JNI tunggal ke `libinkora_core.so`.
 *
 * Pemuatan library dibungkus `runCatching` agar unit test JVM murni tetap dapat berjalan
 * tanpa emulator dan kegagalan load di perangkat tak kompatibel menampilkan pesan ramah.
 */
object InkoraNativeBridge {

    val loadFailureMessage: String?

    val isLibraryLoaded: Boolean

    init {
        val result = runCatching {
            System.loadLibrary("inkora_core")
        }
        isLibraryLoaded = result.isSuccess
        loadFailureMessage = result.exceptionOrNull()?.message
    }

    // -----------------------------------------------------------------------------------------
    // Fase 1 — Tetap utuh untuk layar diagnostik & uji regresi
    // -----------------------------------------------------------------------------------------

    @JvmStatic
    external fun nativeVersion(): String?

    @JvmStatic
    external fun nativeInvertRgba(rgba: ByteArray, width: Int, height: Int): Int

    // -----------------------------------------------------------------------------------------
    // Fase 2B — Token Pembatalan, Deteksi/Clean Balon, Repair, AutoInk, Scan, Warp, BatchClean
    // -----------------------------------------------------------------------------------------

    @JvmStatic
    external fun nativeCreateCancelToken(): Long

    @JvmStatic
    external fun nativeCancel(tokenId: Long)

    @JvmStatic
    external fun nativeReleaseCancelToken(tokenId: Long)

    @JvmStatic
    external fun nativeDetectAndCleanBubble(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int,
        seal: Int,
        cleanMode: Int,
        repairMethod: Int,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeRepairRoi(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        modeCode: Int,
        methodCode: Int,
        threshold: Float,
        spread: Int,
        seal: Int,
        refCanvasW: Int,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeAutoInkBubble(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int,
        seal: Int,
        margin: Int,
        outMaskDirect: ByteBuffer,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeScanBalloons(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        boxX: Double,
        boxY: Double,
        boxW: Double,
        boxH: Double,
        tolerance: Int,
        rtl: Boolean,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeWarpPlan(
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kindCode: Int,
        bend: Double,
        quad: DoubleArray?
    ): String?

    @JvmStatic
    external fun nativeWarpPremultiplied(
        srcDirect: ByteBuffer,
        srcW: Int,
        srcH: Int,
        outDirect: ByteBuffer,
        outW: Int,
        outH: Int,
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kindCode: Int,
        bend: Double,
        quad: DoubleArray?
    ): String?

    @JvmStatic
    external fun nativeBatchClean(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        jobTypes: IntArray,
        jobParams: DoubleArray,
        cancelToken: Long
    ): String?

    // -----------------------------------------------------------------------------------------
    // Engine V2 — Panel Gradasi 2D, Smart+ Multi-Skala/Arah, Auto-Ink Lokal, Color-Key, Morfologi
    // -----------------------------------------------------------------------------------------

    @JvmStatic
    external fun nativeCleanGradientPanel(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        protectFrame: Boolean,
        maxIters: Int,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeSmartRepairAdvanced(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        modeCode: Int,
        threshold: Float,
        spread: Int,
        seal: Int,
        searchRadius: Int,
        hasDirection: Boolean,
        directionAngleDeg: Float,
        featherPx: Int,
        protectFrame: Boolean,
        refCanvasW: Int,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeExtractAutoInkAdaptive(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        windowRadius: Int,
        contrastThreshold: Float,
        protectFrame: Boolean,
        outMaskDirect: ByteBuffer,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeExtractColorKeyMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        seedR: Int,
        seedG: Int,
        seedB: Int,
        tolerance: Float,
        edgeFeather: Int,
        expandAa: Boolean,
        protectFrame: Boolean,
        outMaskDirect: ByteBuffer,
        cancelToken: Long
    ): String?

    @JvmStatic
    external fun nativeMorphMaskRgba(
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        deltaPx: Int
    ): String?

    @JvmStatic
    external fun nativeExtractOutlinedTextMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        brightThresh: Int,
        darkThresh: Int,
        expandPx: Int,
        protectFrame: Boolean,
        outMaskDirect: ByteBuffer,
        cancelToken: Long
    ): String?

    // -----------------------------------------------------------------------------------------
    // Wrapper Kotlin aman
    // -----------------------------------------------------------------------------------------

    fun safeVersion(): EngineResult<String> {
        if (!isLibraryLoaded) {
            return libraryNotLoadedFailure(includeDetail = true)
        }
        val text = runCatching { nativeVersion() }.getOrNull()
        return if (!text.isNullOrBlank()) {
            EngineResult.Success(text)
        } else {
            EngineResult.Failure(
                code = NativeStatus.ERR_PANIC,
                message = NativeStatus.toIndonesianMessage(NativeStatus.ERR_PANIC)
            )
        }
    }

    fun safeInvertRgba(rgba: ByteArray, width: Int, height: Int): EngineResult<Unit> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        val status = runCatching { nativeInvertRgba(rgba, width, height) }
            .getOrElse { NativeStatus.ERR_JNI_ACCESS }
        return if (status == NativeStatus.OK) {
            EngineResult.Success(Unit)
        } else {
            EngineResult.Failure(status, NativeStatus.toIndonesianMessage(status))
        }
    }

    fun safeCreateCancelToken(): Long {
        if (!isLibraryLoaded) return 0L
        return runCatching { nativeCreateCancelToken() }.getOrDefault(0L)
    }

    fun safeCancel(tokenId: Long) {
        if (!isLibraryLoaded || tokenId <= 0L) return
        runCatching { nativeCancel(tokenId) }
    }

    fun safeReleaseCancelToken(tokenId: Long) {
        if (!isLibraryLoaded || tokenId <= 0L) return
        runCatching { nativeReleaseCancelToken(tokenId) }
    }

    fun safeDetectAndCleanBubble(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int = 32,
        seal: Int = 0,
        cleanMode: BubbleCleanMode = BubbleCleanMode.STANDARD,
        repairMethod: RepairMethod = RepairMethod.AUTO,
        cancelToken: Long = 0L
    ): EngineResult<DetectAndCleanResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!pageDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeDetectAndCleanBubble(
                    pageDirect, width, height, tapX, tapY, tolerance, seal,
                    cleanMode.code, repairMethod.code, cancelToken
                )
            },
            parser = NativeJsonParser::parseDetectAndClean
        )
    }

    fun safeRepairRoi(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        mode: RepairTargetMode = RepairTargetMode.ALL,
        method: RepairMethod = RepairMethod.AUTO,
        threshold: Float = 42f,
        spread: Int = 0,
        seal: Int = 5,
        refCanvasW: Int = 0,
        cancelToken: Long = 0L
    ): EngineResult<RepairRoiResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!roiDirect.isDirect || !maskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeRepairRoi(
                    roiDirect, maskDirect, roiW, roiH,
                    mode.code, method.code, threshold, spread, seal, refCanvasW, cancelToken
                )
            },
            parser = NativeJsonParser::parseRepairRoi
        )
    }

    fun safeAutoInkBubble(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int = 32,
        seal: Int = 0,
        margin: Int = 100,
        outMaskDirect: ByteBuffer,
        cancelToken: Long = 0L
    ): EngineResult<AutoInkResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!pageDirect.isDirect || !outMaskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeAutoInkBubble(
                    pageDirect, width, height, tapX, tapY, tolerance, seal, margin,
                    outMaskDirect, cancelToken
                )
            },
            parser = NativeJsonParser::parseAutoInk
        )
    }

    fun safeScanBalloons(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        boxX: Double,
        boxY: Double,
        boxW: Double,
        boxH: Double,
        tolerance: Int = 32,
        rtl: Boolean = false,
        cancelToken: Long = 0L
    ): EngineResult<ScanBalloonsResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!pageDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeScanBalloons(
                    pageDirect, width, height, boxX, boxY, boxW, boxH, tolerance, rtl, cancelToken
                )
            },
            parser = NativeJsonParser::parseScanBalloons
        )
    }

    fun safeWarpPlan(
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kind: WarpKind,
        bend: Double,
        quad: DoubleArray? = null
    ): EngineResult<WarpPlanDto> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        return callJson(
            invoke = {
                nativeWarpPlan(width, contentHeight, size, strokeSize, kind.code, bend, quad)
            },
            parser = NativeJsonParser::parseWarpPlan
        )
    }

    fun safeWarpPremultiplied(
        srcDirect: ByteBuffer,
        srcW: Int,
        srcH: Int,
        outDirect: ByteBuffer,
        outW: Int,
        outH: Int,
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kind: WarpKind,
        bend: Double,
        quad: DoubleArray? = null
    ): EngineResult<WarpOutputMeta> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!srcDirect.isDirect || !outDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeWarpPremultiplied(
                    srcDirect, srcW, srcH, outDirect, outW, outH,
                    width, contentHeight, size, strokeSize, kind.code, bend, quad
                )
            },
            parser = NativeJsonParser::parseWarpOutput
        )
    }

    fun safeBatchClean(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        jobs: List<BatchCleanJob>,
        cancelToken: Long = 0L
    ): EngineResult<BatchCleanResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!pageDirect.isDirect) return nonDirectBufferFailure()
        val types = IntArray(jobs.size)
        val params = DoubleArray(jobs.size * 4)
        jobs.forEachIndexed { idx, job ->
            val base = idx * 4
            when (job) {
                is BatchCleanJob.Seed -> {
                    types[idx] = 0
                    params[base] = job.x
                    params[base + 1] = job.y
                    params[base + 2] = job.tolerance.toDouble()
                    params[base + 3] = job.seal.toDouble()
                }
                is BatchCleanJob.ManualRect -> {
                    types[idx] = 1
                    params[base] = job.x
                    params[base + 1] = job.y
                    params[base + 2] = job.w
                    params[base + 3] = job.h
                }
            }
        }
        return callJson(
            invoke = {
                nativeBatchClean(pageDirect, width, height, types, params, cancelToken)
            },
            parser = NativeJsonParser::parseBatchClean
        )
    }

    fun safeCleanGradientPanel(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        protectFrame: Boolean = true,
        maxIters: Int = 110,
        cancelToken: Long = 0L
    ): EngineResult<RepairRoiResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!roiDirect.isDirect || !maskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeCleanGradientPanel(roiDirect, maskDirect, roiW, roiH, protectFrame, maxIters, cancelToken)
            },
            parser = NativeJsonParser::parseRepairRoi
        )
    }

    fun safeSmartRepairAdvanced(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        mode: RepairTargetMode = RepairTargetMode.ALL,
        threshold: Float = 42f,
        spread: Int = 0,
        seal: Int = 5,
        searchRadius: Int = 48,
        directionAngleDeg: Float? = null,
        featherPx: Int = 3,
        protectFrame: Boolean = false,
        refCanvasW: Int = 0,
        cancelToken: Long = 0L
    ): EngineResult<RepairRoiResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!roiDirect.isDirect || !maskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeSmartRepairAdvanced(
                    roiDirect = roiDirect,
                    maskDirect = maskDirect,
                    roiW = roiW,
                    roiH = roiH,
                    modeCode = mode.code,
                    threshold = threshold,
                    spread = spread,
                    seal = seal,
                    searchRadius = searchRadius,
                    hasDirection = directionAngleDeg != null && directionAngleDeg.isFinite(),
                    directionAngleDeg = directionAngleDeg ?: 0f,
                    featherPx = featherPx,
                    protectFrame = protectFrame,
                    refCanvasW = refCanvasW,
                    cancelToken = cancelToken
                )
            },
            parser = NativeJsonParser::parseRepairRoi
        )
    }

    fun safeExtractAutoInkAdaptive(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        windowRadius: Int = 12,
        contrastThreshold: Float = 34f,
        protectFrame: Boolean = true,
        outMaskDirect: ByteBuffer,
        cancelToken: Long = 0L
    ): EngineResult<MaskSelectionResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!roiDirect.isDirect || !outMaskDirect.isDirect) return nonDirectBufferFailure()
        if (selectionMaskDirect != null && !selectionMaskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeExtractAutoInkAdaptive(
                    roiDirect,
                    selectionMaskDirect,
                    roiW,
                    roiH,
                    windowRadius,
                    contrastThreshold,
                    protectFrame,
                    outMaskDirect,
                    cancelToken
                )
            },
            parser = NativeJsonParser::parseMaskSelection
        )
    }

    fun safeExtractColorKeyMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        seedR: Int,
        seedG: Int,
        seedB: Int,
        tolerance: Float = 0.18f,
        edgeFeather: Int = 1,
        expandAa: Boolean = true,
        protectFrame: Boolean = true,
        outMaskDirect: ByteBuffer,
        cancelToken: Long = 0L
    ): EngineResult<MaskSelectionResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!roiDirect.isDirect || !outMaskDirect.isDirect) return nonDirectBufferFailure()
        if (selectionMaskDirect != null && !selectionMaskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeExtractColorKeyMask(
                    roiDirect,
                    selectionMaskDirect,
                    roiW,
                    roiH,
                    seedR,
                    seedG,
                    seedB,
                    tolerance,
                    edgeFeather,
                    expandAa,
                    protectFrame,
                    outMaskDirect,
                    cancelToken
                )
            },
            parser = NativeJsonParser::parseMaskSelection
        )
    }

    fun safeMorphMaskRgba(
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        deltaPx: Int
    ): EngineResult<MaskMorphResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!maskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = { nativeMorphMaskRgba(maskDirect, roiW, roiH, deltaPx) },
            parser = NativeJsonParser::parseMaskMorph
        )
    }

    fun safeExtractOutlinedTextMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        brightThresh: Int = 185,
        darkThresh: Int = 85,
        expandPx: Int = 1,
        protectFrame: Boolean = true,
        outMaskDirect: ByteBuffer,
        cancelToken: Long = 0L
    ): EngineResult<MaskSelectionResult> {
        if (!isLibraryLoaded) return libraryNotLoadedFailure()
        if (!roiDirect.isDirect || !outMaskDirect.isDirect) return nonDirectBufferFailure()
        if (selectionMaskDirect != null && !selectionMaskDirect.isDirect) return nonDirectBufferFailure()
        return callJson(
            invoke = {
                nativeExtractOutlinedTextMask(
                    roiDirect,
                    selectionMaskDirect,
                    roiW,
                    roiH,
                    brightThresh,
                    darkThresh,
                    expandPx,
                    protectFrame,
                    outMaskDirect,
                    cancelToken
                )
            },
            parser = NativeJsonParser::parseMaskSelection
        )
    }

    private inline fun <T> callJson(
        invoke: () -> String?,
        parser: (String) -> EngineResult<T>
    ): EngineResult<T> {
        val raw = runCatching { invoke() }.getOrNull()
            ?: return EngineResult.Failure(
                code = NativeStatus.ERR_PANIC,
                message = NativeStatus.toIndonesianMessage(NativeStatus.ERR_PANIC)
            )
        return parser(raw)
    }

    private fun libraryNotLoadedFailure(includeDetail: Boolean = false): EngineResult.Failure {
        val base = NativeStatus.toIndonesianMessage(NativeStatus.ERR_LIBRARY_NOT_LOADED)
        val msg = if (includeDetail) "$base (${loadFailureMessage ?: "unknown"})" else base
        return EngineResult.Failure(NativeStatus.ERR_LIBRARY_NOT_LOADED, msg)
    }

    private fun nonDirectBufferFailure(): EngineResult.Failure = EngineResult.Failure(
        code = NativeStatus.ERR_JNI_ACCESS,
        message = "Buffer piksel harus berupa direct ByteBuffer untuk transfer JNI tanpa salinan ganda."
    )
}
