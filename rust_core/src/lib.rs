//! Inkora Core Engine (Rust + JNI).
//!
//! Seluruh fungsi `extern "system"` JNI wajib dibungkus `std::panic::catch_unwind`
//! agar panic di sisi Rust tidak pernah melintasi batas FFI dan tidak memicu `SIGABRT`.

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
pub const ERR_PANIC: jint = -99;

/// Error terstruktur untuk fungsi inti Rust (mudah diuji lewat `cargo test` tanpa JVM).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EngineError {
    InvalidDimensions,
    BufferLengthMismatch,
}

impl EngineError {
    pub const fn to_status_code(self) -> jint {
        match self {
            EngineError::InvalidDimensions => ERR_INVALID_DIMENSIONS,
            EngineError::BufferLengthMismatch => ERR_BUFFER_LENGTH_MISMATCH,
        }
    }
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
pub fn invert_rgba_preview(rgba: &mut [u8], width: u32, height: u32) -> Result<(), EngineError> {
    if width == 0 || height == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    let expected_len = (width as usize)
        .checked_mul(height as usize)
        .and_then(|px| px.checked_mul(4))
        .ok_or(EngineError::InvalidDimensions)?;

    if rgba.len() != expected_len {
        return Err(EngineError::BufferLengthMismatch);
    }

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

        // Salin kembali buffer hasil olahan ke JByteArray milik Kotlin.
        // reinterpret `&[u8]` sebagai `&[i8]` (`jbyte`) tanpa alokasi tambahan.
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
                207, 160, 14, 255, // RGB terbalik, alpha tetap 255
                0, 0, 0, 128, // RGB terbalik, alpha tetap 128
                255, 255, 255, 0, // RGB terbalik, alpha tetap 0
                228, 220, 201, 200, // RGB terbalik, alpha tetap 200
            ]
        );

        // Invert kedua kali wajib mengembalikan piksel identik 100%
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
    fn test_jni_guard_catches_panic_without_abort() {
        let code = run_jni_guarded(ERR_PANIC, || -> jint {
            panic!("simulasi panic internal Rust");
        });
        assert_eq!(code, ERR_PANIC);
    }

    #[test]
    fn test_color_luminance_helpers() {
        assert!((colors::luminance_bt601(255, 255, 255) - 255.0).abs() < 0.01);
        assert_eq!(colors::luminance_fast(255, 255, 255), 255);
        assert_eq!(colors::luminance_fast(0, 0, 0), 0);
    }
}
