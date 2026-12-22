package id.impura.inkora.nativebridge

/**
 * Kode status terstruktur yang selaras 1:1 dengan konstanta di `rust_core/src/lib.rs`.
 */
object NativeStatus {
    const val OK: Int = 0
    const val ERR_INVALID_DIMENSIONS: Int = -1
    const val ERR_BUFFER_LENGTH_MISMATCH: Int = -2
    const val ERR_NULL_INPUT: Int = -3
    const val ERR_JNI_ACCESS: Int = -4
    const val ERR_PANIC: Int = -99
    const val ERR_LIBRARY_NOT_LOADED: Int = -100

    fun toIndonesianMessage(code: Int): String = when (code) {
        OK -> "Berhasil."
        ERR_INVALID_DIMENSIONS -> "Ukuran gambar tidak valid untuk diproses."
        ERR_BUFFER_LENGTH_MISMATCH -> "Ukuran buffer piksel RGBA tidak sesuai dengan dimensi gambar."
        ERR_NULL_INPUT -> "Data gambar kosong saat dikirim ke mesin pemroses."
        ERR_JNI_ACCESS -> "Gagal membaca atau menulis memori gambar di jembatan JNI."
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

    @JvmStatic
    external fun nativeVersion(): String?

    @JvmStatic
    external fun nativeInvertRgba(rgba: ByteArray, width: Int, height: Int): Int

    fun safeVersion(): EngineResult<String> {
        if (!isLibraryLoaded) {
            return EngineResult.Failure(
                code = NativeStatus.ERR_LIBRARY_NOT_LOADED,
                message = "${NativeStatus.toIndonesianMessage(NativeStatus.ERR_LIBRARY_NOT_LOADED)} (${loadFailureMessage ?: "unknown"})"
            )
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
        if (!isLibraryLoaded) {
            return EngineResult.Failure(
                code = NativeStatus.ERR_LIBRARY_NOT_LOADED,
                message = NativeStatus.toIndonesianMessage(NativeStatus.ERR_LIBRARY_NOT_LOADED)
            )
        }
        val status = runCatching { nativeInvertRgba(rgba, width, height) }
            .getOrElse { NativeStatus.ERR_JNI_ACCESS }

        return if (status == NativeStatus.OK) {
            EngineResult.Success(Unit)
        } else {
            EngineResult.Failure(
                code = status,
                message = NativeStatus.toIndonesianMessage(status)
            )
        }
    }
}
