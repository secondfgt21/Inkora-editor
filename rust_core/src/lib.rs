//! Inkora Core Engine (Rust + JNI).
//!
//! Seluruh fungsi `extern "system"` JNI wajib dibungkus `std::panic::catch_unwind`
//! agar panic di sisi Rust tidak pernah melintasi batas FFI dan tidak memicu `SIGABRT`.
//!
//! ## Kontrak Format Piksel
//! - `cleaner` dan `repair` beroperasi secara eksklusif pada buffer **`Straight RGBA8`**
//!   (`[R, G, B, A]` tak-terpremultiplikasi, `4 * width * height` byte), selaras 1:1
//!   dengan `ImageData.data` pada HTML5 Canvas di Inkora Web V5.
//! - Penanganan `Premultiplied RGBA8` dikhususkan untuk modul `effects` (`Warp`) pada Fase 2B.

use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JByteArray, JClass};
use jni::sys::{jint, jstring};
use jni::JNIEnv;

pub mod batch;
pub mod bubbles;
pub mod cleaner;
pub mod colors;
pub mod effects;
pub mod repair;

/// Kode status standar yang dikembalikan dari JNI ke Kotlin.
pub const STATUS_OK: jint = 0;
pub const ERR_INVALID_DIMENSIONS: jint = -1;
pub const ERR_BUFFER_LENGTH_MISMATCH: jint = -2;
pub const ERR_NULL_INPUT: jint = -3;
pub const ERR_JNI_ACCESS: jint = -4;
pub const ERR_ROI_OUT_OF_BOUNDS: jint = -5;
pub const ERR_ROI_TOO_LARGE: jint = -6;
pub const ERR_PANIC: jint = -99;

/// Error terstruktur untuk fungsi inti Rust (mudah diuji lewat `cargo test` tanpa JVM).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EngineError {
    InvalidDimensions,
    BufferLengthMismatch,
    RoiOutOfBounds,
    RoiTooLarge,
}

impl EngineError {
    pub const fn to_status_code(self) -> jint {
        match self {
            EngineError::InvalidDimensions => ERR_INVALID_DIMENSIONS,
            EngineError::BufferLengthMismatch => ERR_BUFFER_LENGTH_MISMATCH,
            EngineError::RoiOutOfBounds => ERR_ROI_OUT_OF_BOUNDS,
            EngineError::RoiTooLarge => ERR_ROI_TOO_LARGE,
        }
    }
}

/// Validasi dimensi `(width, height)` terhadap panjang buffer `Straight RGBA8` (`w * h * 4`)
/// menggunakan `checked_mul` agar bebas integer overflow.
#[inline]
pub fn validate_rgba_buffer(
    rgba_len: usize,
    width: u32,
    height: u32,
    max_pixels: Option<usize>,
) -> Result<usize, EngineError> {
    if width == 0 || height == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    let pixels = (width as usize)
        .checked_mul(height as usize)
        .ok_or(EngineError::InvalidDimensions)?;

    if let Some(limit) = max_pixels {
        if pixels > limit {
            return Err(EngineError::RoiTooLarge);
        }
    }

    let expected_bytes = pixels
        .checked_mul(4)
        .ok_or(EngineError::InvalidDimensions)?;

    if rgba_len != expected_bytes {
        return Err(EngineError::BufferLengthMismatch);
    }
    Ok(pixels)
}

/// Mengembalikan string versi engine Rust.
pub fn engine_version() -> &'static str {
    concat!("inkora_core v", env!("CARGO_PKG_VERSION"), " (Rust JNI Active)")
}

/// Membalikkan warna RGB pada buffer piksel `RGBA8` (`4 * width * height` byte)
/// dengan tetap mempertahankan kanal Alpha (`A`).
///
/// Digunakan pada Fase 1 untuk memverifikasi alur penuh Kotlin <-> JNI <-> Rust
/// di latar (`Dispatchers.Default`) tanpa risiko crash atau salah format kanal.
#[allow(clippy::chunks_exact_to_as_chunks)]
pub fn invert_rgba_preview(rgba: &mut [u8], width: u32, height: u32) -> Result<(), EngineError> {
    validate_rgba_buffer(rgba.len(), width, height, None)?;

    for pixel in rgba.chunks_exact_mut(4) {
        pixel[0] = 255 - pixel[0]; // R
        pixel[1] = 255 - pixel[1]; // G
        pixel[2] = 255 - pixel[2]; // B
        // pixel[3] (Alpha) sengaja dipertahankan utuh
    }
    Ok(())
}

/// Pembungkus aman `catch_unwind` untuk semua titik masuk JNI.
#[inline]
fn run_jni_guarded<T, F>(on_panic: T, f: F) -> T
where
    F: FnOnce() -> T,
{
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(value) => value,
        Err(_) => on_panic,
    }
}

/// JNI: `id.impura.inkora.nativebridge.InkoraNativeBridge.nativeVersion(): String`
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeVersion<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || match env.new_string(engine_version()) {
        Ok(jstr) => jstr.into_raw(),
        Err(_) => std::ptr::null_mut(),
    })
}

/// JNI: `id.impura.inkora.nativebridge.InkoraNativeBridge.nativeInvertRgba(rgba: ByteArray, width: Int, height: Int): Int`
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeInvertRgba<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    rgba_array: JByteArray<'local>,
    width: jint,
    height: jint,
) -> jint {
    run_jni_guarded(ERR_PANIC, || {
        if rgba_array.is_null() {
            return ERR_NULL_INPUT;
        }
        if width <= 0 || height <= 0 {
            return ERR_INVALID_DIMENSIONS;
        }

        let mut bytes = match env.convert_byte_array(&rgba_array) {
            Ok(vec) => vec,
            Err(_) => return ERR_JNI_ACCESS,
        };

        if let Err(err) = invert_rgba_preview(&mut bytes, width as u32, height as u32) {
            return err.to_status_code();
        }

        let jbytes: &[jni::sys::jbyte] =
            unsafe { std::slice::from_raw_parts(bytes.as_ptr() as *const jni::sys::jbyte, bytes.len()) };

        match env.set_byte_array_region(&rgba_array, 0, jbytes) {
            Ok(()) => STATUS_OK,
            Err(_) => ERR_JNI_ACCESS,
        }
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_engine_version_contains_crate_info() {
        let ver = engine_version();
        assert!(ver.contains("inkora_core"));
        assert!(ver.contains("0.1.0"));
    }

    #[test]
    fn test_invert_rgba_preserves_alpha_and_inverts_rgb() {
        let mut buf = vec![
            48, 95, 241, 255, // Biru Inkora (#305FF1), opaque
            255, 255, 255, 128, // Putih semi-transparan
            0, 0, 0, 0, // Transparan penuh
            27, 35, 54, 200, // Teks gelap (#1B2336)
        ];
        let original = buf.clone();

        let res = invert_rgba_preview(&mut buf, 2, 2);
        assert_eq!(res, Ok(()));
        assert_eq!(
            buf,
            vec![
                207, 160, 14, 255,
                0, 0, 0, 128,
                255, 255, 255, 0,
                228, 220, 201, 200,
            ]
        );

        invert_rgba_preview(&mut buf, 2, 2).expect("second invert should succeed");
        assert_eq!(buf, original);
    }

    #[test]
    fn test_invert_rgba_rejects_invalid_dimensions_and_mismatched_buffer() {
        let mut buf = vec![0u8; 16];
        assert_eq!(
            invert_rgba_preview(&mut buf, 0, 4),
            Err(EngineError::InvalidDimensions)
        );
        assert_eq!(
            invert_rgba_preview(&mut buf, 4, 0),
            Err(EngineError::InvalidDimensions)
        );
        assert_eq!(
            invert_rgba_preview(&mut buf, 3, 3),
            Err(EngineError::BufferLengthMismatch)
        );
    }

    #[test]
    fn test_validate_rgba_buffer_enforces_overflow_and_max_pixels() {
        assert_eq!(
            validate_rgba_buffer(0, u32::MAX, u32::MAX, Some(4_000_000)),
            Err(EngineError::InvalidDimensions).or(Err(EngineError::RoiTooLarge))
        );
        // 2001 x 2000 = 4,002,000 piksel > batas 4,000,000
        assert_eq!(
            validate_rgba_buffer(4_002_000 * 4, 2001, 2000, Some(4_000_000)),
            Err(EngineError::RoiTooLarge)
        );
    }

    #[test]
    fn test_jni_guard_catches_panic_without_abort() {
        let code = run_jni_guarded(ERR_PANIC, || -> jint {
            panic!("simulasi panic internal Rust");
        });
        assert_eq!(code, ERR_PANIC);
    }
}
