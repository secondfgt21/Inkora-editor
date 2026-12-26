package id.impura.inkora.engine

import android.graphics.Bitmap
import id.impura.inkora.nativebridge.BatchCleanJob
import id.impura.inkora.nativebridge.BatchCleanResult
import id.impura.inkora.nativebridge.BubbleCleanMode
import id.impura.inkora.nativebridge.DetectAndCleanResult
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.InkoraNativeBridge
import id.impura.inkora.nativebridge.RepairMethod
import id.impura.inkora.nativebridge.RepairRoiResult
import id.impura.inkora.nativebridge.RepairTargetMode
import id.impura.inkora.nativebridge.ScanBalloonsResult
import id.impura.inkora.nativebridge.WarpKind
import id.impura.inkora.nativebridge.WarpPlanDto
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Implementasi [ImageEngine] berbasis crate Rust (`libinkora_core.so`) melalui JNI.
 *
 * Semua pemanggilan native dipaksa berjalan di [Dispatchers.Default] dan pembatalan coroutine
 * diteruskan ke `CancelToken` (`AtomicBool`) di sisi Rust secara aman.
 */
class RustImageEngine(
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ImageEngine {

    private companion object {
        const val DEFAULT_HARVEST_MAX_PIXELS = 1_900_000
    }

    override suspend fun getEngineVersion(): EngineResult<String> = withContext(computeDispatcher) {
        InkoraNativeBridge.safeVersion()
    }

    override suspend fun invertRgbaBuffer(buffer: RgbaBuffer): EngineResult<RgbaBuffer> =
        withContext(computeDispatcher) {
            val copy = buffer.bytes.copyOf()
            when (val res = InkoraNativeBridge.safeInvertRgba(copy, buffer.width, buffer.height)) {
                is EngineResult.Success -> EngineResult.Success(
                    RgbaBuffer(buffer.width, buffer.height, copy)
                )
                is EngineResult.Failure -> res
            }
        }

    override suspend fun invertPreviewBitmap(source: Bitmap): EngineResult<Bitmap> =
        withContext(computeDispatcher) {
            val rgbaBuffer = RgbaBuffer.fromBitmap(source)
            when (val res = InkoraNativeBridge.safeInvertRgba(
                rgbaBuffer.bytes,
                rgbaBuffer.width,
                rgbaBuffer.height
            )) {
                is EngineResult.Success -> EngineResult.Success(rgbaBuffer.toBitmap())
                is EngineResult.Failure -> res
            }
        }

    override suspend fun detectAndCleanBubble(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int,
        seal: Int,
        cleanMode: BubbleCleanMode,
        repairMethod: RepairMethod
    ): EngineResult<DetectAndCleanResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeDetectAndCleanBubble(
            pageDirect = pageDirect,
            width = width,
            height = height,
            tapX = tapX,
            tapY = tapY,
            tolerance = tolerance,
            seal = seal,
            cleanMode = cleanMode,
            repairMethod = repairMethod,
            cancelToken = token
        )
    }

    override suspend fun repairRoi(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        mode: RepairTargetMode,
        method: RepairMethod,
        threshold: Float,
        spread: Int,
        seal: Int,
        refCanvasW: Int
    ): EngineResult<RepairRoiResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeRepairRoi(
            roiDirect = roiDirect,
            maskDirect = maskDirect,
            roiW = roiW,
            roiH = roiH,
            mode = mode,
            method = method,
            threshold = threshold,
            spread = spread,
            seal = seal,
            refCanvasW = refCanvasW,
            cancelToken = token
        )
    }

    override suspend fun extractAutoInk(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        tapX: Double,
        tapY: Double,
        tolerance: Int,
        seal: Int,
        margin: Int
    ): EngineResult<AutoInkMaskOutput> = withCancellableToken { token ->
        val maxPixels = minOf(width.toLong() * height.toLong(), DEFAULT_HARVEST_MAX_PIXELS.toLong()).toInt()
        val maskBuf = ByteBuffer.allocateDirect(maxPixels * 4).order(ByteOrder.nativeOrder())
        when (
            val res = InkoraNativeBridge.safeAutoInkBubble(
                pageDirect = pageDirect,
                width = width,
                height = height,
                tapX = tapX,
                tapY = tapY,
                tolerance = tolerance,
                seal = seal,
                margin = margin,
                outMaskDirect = maskBuf,
                cancelToken = token
            )
        ) {
            is EngineResult.Success -> {
                val info = res.data
                if (!info.found || info.roi == null) {
                    EngineResult.Success(AutoInkMaskOutput(info, null))
                } else {
                    val usedBytes = info.roi.w * info.roi.h * 4
                    maskBuf.position(0)
                    maskBuf.limit(usedBytes.coerceAtMost(maskBuf.capacity()))
                    EngineResult.Success(AutoInkMaskOutput(info, maskBuf.slice()))
                }
            }
            is EngineResult.Failure -> res
        }
    }

    override suspend fun scanBalloons(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        boxX: Double,
        boxY: Double,
        boxW: Double,
        boxH: Double,
        tolerance: Int,
        rtl: Boolean
    ): EngineResult<ScanBalloonsResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeScanBalloons(
            pageDirect = pageDirect,
            width = width,
            height = height,
            boxX = boxX,
            boxY = boxY,
            boxW = boxW,
            boxH = boxH,
            tolerance = tolerance,
            rtl = rtl,
            cancelToken = token
        )
    }

    override suspend fun planWarp(
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kind: WarpKind,
        bend: Double,
        quad: DoubleArray?
    ): EngineResult<WarpPlanDto> = withContext(computeDispatcher) {
        InkoraNativeBridge.safeWarpPlan(width, contentHeight, size, strokeSize, kind, bend, quad)
    }

    override suspend fun warpPremultiplied(
        source: PremultipliedRgbaBuffer,
        plan: WarpPlanDto,
        width: Double,
        contentHeight: Double,
        size: Double,
        strokeSize: Double,
        kind: WarpKind,
        bend: Double,
        quad: DoubleArray?
    ): EngineResult<WarpRenderResult> = withContext(computeDispatcher) {
        val outBuf = PremultipliedRgbaBuffer.allocate(plan.outW, plan.outH)
        when (
            val res = InkoraNativeBridge.safeWarpPremultiplied(
                srcDirect = source.directBuffer,
                srcW = source.width,
                srcH = source.height,
                outDirect = outBuf.directBuffer,
                outW = outBuf.width,
                outH = outBuf.height,
                width = width,
                contentHeight = contentHeight,
                size = size,
                strokeSize = strokeSize,
                kind = kind,
                bend = bend,
                quad = quad
            )
        ) {
            is EngineResult.Success -> EngineResult.Success(WarpRenderResult(outBuf, res.data))
            is EngineResult.Failure -> res
        }
    }

    override suspend fun batchClean(
        pageDirect: ByteBuffer,
        width: Int,
        height: Int,
        jobs: List<BatchCleanJob>
    ): EngineResult<BatchCleanResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeBatchClean(pageDirect, width, height, jobs, token)
    }

    override suspend fun cleanGradientPanel(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        protectFrame: Boolean,
        maxIters: Int
    ): EngineResult<RepairRoiResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeCleanGradientPanel(roiDirect, maskDirect, roiW, roiH, protectFrame, maxIters, token)
    }

    override suspend fun smartRepairAdvanced(
        roiDirect: ByteBuffer,
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        mode: RepairTargetMode,
        threshold: Float,
        spread: Int,
        seal: Int,
        searchRadius: Int,
        directionAngleDeg: Float?,
        featherPx: Int,
        protectFrame: Boolean,
        refCanvasW: Int
    ): EngineResult<RepairRoiResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeSmartRepairAdvanced(
            roiDirect = roiDirect,
            maskDirect = maskDirect,
            roiW = roiW,
            roiH = roiH,
            mode = mode,
            threshold = threshold,
            spread = spread,
            seal = seal,
            searchRadius = searchRadius,
            directionAngleDeg = directionAngleDeg,
            featherPx = featherPx,
            protectFrame = protectFrame,
            refCanvasW = refCanvasW,
            cancelToken = token
        )
    }

    override suspend fun extractAutoInkAdaptive(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        windowRadius: Int,
        contrastThreshold: Float,
        protectFrame: Boolean,
        outMaskDirect: ByteBuffer
    ): EngineResult<id.impura.inkora.nativebridge.MaskSelectionResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeExtractAutoInkAdaptive(
            roiDirect = roiDirect,
            selectionMaskDirect = selectionMaskDirect,
            roiW = roiW,
            roiH = roiH,
            windowRadius = windowRadius,
            contrastThreshold = contrastThreshold,
            protectFrame = protectFrame,
            outMaskDirect = outMaskDirect,
            cancelToken = token
        )
    }

    override suspend fun extractColorKeyMask(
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
        outMaskDirect: ByteBuffer
    ): EngineResult<id.impura.inkora.nativebridge.MaskSelectionResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeExtractColorKeyMask(
            roiDirect = roiDirect,
            selectionMaskDirect = selectionMaskDirect,
            roiW = roiW,
            roiH = roiH,
            seedR = seedR,
            seedG = seedG,
            seedB = seedB,
            tolerance = tolerance,
            edgeFeather = edgeFeather,
            expandAa = expandAa,
            protectFrame = protectFrame,
            outMaskDirect = outMaskDirect,
            cancelToken = token
        )
    }

    override suspend fun morphMaskRgba(
        maskDirect: ByteBuffer,
        roiW: Int,
        roiH: Int,
        deltaPx: Int
    ): EngineResult<id.impura.inkora.nativebridge.MaskMorphResult> = withContext(computeDispatcher) {
        InkoraNativeBridge.safeMorphMaskRgba(maskDirect, roiW, roiH, deltaPx)
    }

    override suspend fun extractOutlinedTextMask(
        roiDirect: ByteBuffer,
        selectionMaskDirect: ByteBuffer?,
        roiW: Int,
        roiH: Int,
        brightThresh: Int,
        darkThresh: Int,
        expandPx: Int,
        protectFrame: Boolean,
        outMaskDirect: ByteBuffer
    ): EngineResult<id.impura.inkora.nativebridge.MaskSelectionResult> = withCancellableToken { token ->
        InkoraNativeBridge.safeExtractOutlinedTextMask(
            roiDirect = roiDirect,
            selectionMaskDirect = selectionMaskDirect,
            roiW = roiW,
            roiH = roiH,
            brightThresh = brightThresh,
            darkThresh = darkThresh,
            expandPx = expandPx,
            protectFrame = protectFrame,
            outMaskDirect = outMaskDirect,
            cancelToken = token
        )
    }

    /**
     * Mengaitkan pembatalan `Job` coroutine Kotlin ke `CancelToken` Rust (`AtomicBool`),
     * lalu melepas token di blok `finally` agar bebas kebocoran memori.
     */
    private suspend inline fun <T> withCancellableToken(
        crossinline block: (tokenId: Long) -> EngineResult<T>
    ): EngineResult<T> = withContext(computeDispatcher) {
        val token = InkoraNativeBridge.safeCreateCancelToken()
        val handle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                InkoraNativeBridge.safeCancel(token)
            }
        }
        try {
            block(token)
        } finally {
            handle?.dispose()
            InkoraNativeBridge.safeReleaseCancelToken(token)
        }
    }
}
