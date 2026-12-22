package id.impura.inkora.engine

import android.graphics.Bitmap
import id.impura.inkora.nativebridge.EngineResult
import id.impura.inkora.nativebridge.InkoraNativeBridge
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Implementasi [ImageEngine] berbasis crate Rust (`libinkora_core.so`) melalui JNI.
 * Semua pemanggilan native dipaksa berjalan di [Dispatchers.Default].
 */
class RustImageEngine(
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ImageEngine {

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
}
