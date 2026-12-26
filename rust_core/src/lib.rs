//! Inkora Core Engine (Rust + JNI).
//!
//! Seluruh fungsi `extern "system"` JNI wajib dibungkus `std::panic::catch_unwind`
//! agar panic di sisi Rust tidak pernah melintasi batas FFI dan tidak memicu `SIGABRT`.
//!
//! ## Kontrak Format Piksel
//! - `cleaner`, `repair`, `bubbles`, dan `batch` beroperasi pada buffer **`Straight RGBA8`**
//!   (`[R, G, B, A]` tak-terpremultiplikasi, `4 * width * height` byte), selaras 1:1
//!   dengan `ImageData.data` pada HTML5 Canvas di Inkora Web V5.
//! - `effects` (`Warp`) beroperasi secara eksplisit pada **`Premultiplied RGBA8`**
//!   (`[R, G, B, A]` terpremultiplikasi, `R, G, B <= A`), selaras langsung dengan
//!   `Bitmap.Config.ARGB_8888` Android (`copyPixelsToBuffer`) tanpa konversi bolak-balik.

use std::fmt::Write as _;
use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JByteArray, JByteBuffer, JClass, JDoubleArray, JIntArray};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring, JNI_TRUE};
use jni::JNIEnv;

pub mod batch;
pub mod bubbles;
pub mod cleaner;
pub mod colors;
pub mod effects;
pub mod panel_v2;
pub mod repair;

/// Kode status standar yang dikembalikan dari JNI ke Kotlin.
pub const STATUS_OK: jint = 0;
pub const ERR_INVALID_DIMENSIONS: jint = -1;
pub const ERR_BUFFER_LENGTH_MISMATCH: jint = -2;
pub const ERR_NULL_INPUT: jint = -3;
pub const ERR_JNI_ACCESS: jint = -4;
pub const ERR_ROI_OUT_OF_BOUNDS: jint = -5;
pub const ERR_ROI_TOO_LARGE: jint = -6;
pub const ERR_CANCELLED: jint = -7;
pub const ERR_INVALID_PARAMETER: jint = -8;
pub const ERR_NOT_FOUND: jint = -9;
pub const ERR_PANIC: jint = -99;

/// Error terstruktur untuk fungsi inti Rust (mudah diuji lewat `cargo test` tanpa JVM).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EngineError {
    InvalidDimensions,
    BufferLengthMismatch,
    RoiOutOfBounds,
    RoiTooLarge,
    /// Operasi dibatalkan lewat `CancelToken` (kode `-7`).
    Cancelled,
    /// Parameter di luar jangkauan/tidak valid, mis. quad Warp non-konveks (kode `-8`).
    InvalidParameter,
}

impl EngineError {
    pub const fn to_status_code(self) -> jint {
        match self {
            EngineError::InvalidDimensions => ERR_INVALID_DIMENSIONS,
            EngineError::BufferLengthMismatch => ERR_BUFFER_LENGTH_MISMATCH,
            EngineError::RoiOutOfBounds => ERR_ROI_OUT_OF_BOUNDS,
            EngineError::RoiTooLarge => ERR_ROI_TOO_LARGE,
            EngineError::Cancelled => ERR_CANCELLED,
            EngineError::InvalidParameter => ERR_INVALID_PARAMETER,
        }
    }
}

/// Validasi dimensi `(width, height)` terhadap panjang buffer `RGBA8` (`w * h * 4`)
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

// ---------------------------------------------------------------------------------------------
// Helper JNI aman (catch_unwind, direct ByteBuffer, serialisasi JSON ringkas tanpa crate)
// ---------------------------------------------------------------------------------------------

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

fn to_jstring<'local>(env: &JNIEnv<'local>, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(jstr) => jstr.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn status_json(code: jint) -> String {
    format!("{{\"status\":{code}}}")
}

fn push_f64(out: &mut String, v: f64) {
    if v.is_finite() {
        let _ = write!(out, "{v:.4}");
    } else {
        out.push('0');
    }
}

fn push_roi_opt(out: &mut String, roi: Option<cleaner::RoiRect>) {
    match roi {
        Some(r) => {
            let _ = write!(out, "[{},{},{},{}]", r.x, r.y, r.w, r.h);
        }
        None => out.push_str("null"),
    }
}

fn push_region_meta_fields(out: &mut String, m: &bubbles::RegionMeta) {
    let shape_code = match m.shape {
        bubbles::BubbleShape::Oval => 0,
        bubbles::BubbleShape::Rect => 1,
    };
    let _ = write!(out, "\"kind\":{},\"shape\":{},\"x\":", m.kind.code(), shape_code);
    push_f64(out, m.x);
    out.push_str(",\"y\":");
    push_f64(out, m.y);
    out.push_str(",\"w\":");
    push_f64(out, m.w);
    out.push_str(",\"h\":");
    push_f64(out, m.h);
    let _ = write!(
        out,
        ",\"r\":{},\"g\":{},\"b\":{},\"cleanable\":{},\"fallback\":{},\"profile\":",
        m.color[0], m.color[1], m.color[2], m.cleanable, m.fallback
    );
    match &m.profile {
        Some(prof) => {
            out.push('[');
            for (i, &v) in prof.iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                let _ = write!(out, "{v}");
            }
            out.push(']');
        }
        None => out.push_str("null"),
    }
    out.push_str(",\"outline\":");
    match &m.outline {
        Some(pts) => {
            out.push('[');
            for (i, p) in pts.iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                push_f64(out, p[0]);
                out.push(',');
                push_f64(out, p[1]);
            }
            out.push(']');
        }
        None => out.push_str("null"),
    }
}

/// Membaca slice `&[u8]` dari `java.nio.ByteBuffer` direct tanpa menyalin buffer.
///
/// # Safety
/// Pemanggil harus memastikan buffer tidak dimodifikasi secara konkuren oleh thread lain
/// selama panggilan JNI berlangsung.
unsafe fn direct_buffer_slice<'a>(
    env: &JNIEnv<'a>,
    buf: &JByteBuffer<'a>,
    expected_len: usize,
) -> Result<&'a [u8], jint> {
    if buf.is_null() {
        return Err(ERR_NULL_INPUT);
    }
    let ptr = env.get_direct_buffer_address(buf).map_err(|_| ERR_JNI_ACCESS)?;
    let cap = env.get_direct_buffer_capacity(buf).map_err(|_| ERR_JNI_ACCESS)?;
    if ptr.is_null() {
        return Err(ERR_NULL_INPUT);
    }
    if cap < expected_len {
        return Err(ERR_BUFFER_LENGTH_MISMATCH);
    }
    Ok(std::slice::from_raw_parts(ptr, expected_len))
}

/// Membaca slice `&mut [u8]` dari `java.nio.ByteBuffer` direct tanpa menyalin buffer.
unsafe fn direct_buffer_slice_mut<'a>(
    env: &JNIEnv<'a>,
    buf: &JByteBuffer<'a>,
    expected_len: usize,
) -> Result<&'a mut [u8], jint> {
    if buf.is_null() {
        return Err(ERR_NULL_INPUT);
    }
    let ptr = env.get_direct_buffer_address(buf).map_err(|_| ERR_JNI_ACCESS)?;
    let cap = env.get_direct_buffer_capacity(buf).map_err(|_| ERR_JNI_ACCESS)?;
    if ptr.is_null() {
        return Err(ERR_NULL_INPUT);
    }
    if cap < expected_len {
        return Err(ERR_BUFFER_LENGTH_MISMATCH);
    }
    Ok(std::slice::from_raw_parts_mut(ptr, expected_len))
}

fn expected_rgba_bytes(width: jint, height: jint) -> Result<(u32, u32, usize), jint> {
    if width <= 0 || height <= 0 {
        return Err(ERR_INVALID_DIMENSIONS);
    }
    let w = width as u32;
    let h = height as u32;
    let bytes = (w as usize)
        .checked_mul(h as usize)
        .and_then(|px| px.checked_mul(4))
        .ok_or(ERR_INVALID_DIMENSIONS)?;
    Ok((w, h, bytes))
}

fn repair_mode_from_code(code: jint) -> Result<repair::RepairTargetMode, jint> {
    match code {
        0 => Ok(repair::RepairTargetMode::All),
        1 => Ok(repair::RepairTargetMode::OutlineWhite),
        2 => Ok(repair::RepairTargetMode::OutlineBlack),
        3 => Ok(repair::RepairTargetMode::Dark),
        4 => Ok(repair::RepairTargetMode::Light),
        _ => Err(ERR_INVALID_PARAMETER),
    }
}

fn repair_method_from_code(code: jint) -> Result<repair::RepairMethod, jint> {
    match code {
        0 => Ok(repair::RepairMethod::Auto),
        1 => Ok(repair::RepairMethod::Texture),
        2 => Ok(repair::RepairMethod::Line),
        3 => Ok(repair::RepairMethod::Gradient),
        _ => Err(ERR_INVALID_PARAMETER),
    }
}

fn read_optional_quad<'local>(
    env: &JNIEnv<'local>,
    quad_arr: &JDoubleArray<'local>,
) -> Result<Option<effects::Quad>, jint> {
    if quad_arr.is_null() {
        return Ok(None);
    }
    let len = env.get_array_length(quad_arr).map_err(|_| ERR_JNI_ACCESS)?;
    if len == 0 {
        return Ok(None);
    }
    if len != 8 {
        return Err(ERR_INVALID_PARAMETER);
    }
    let mut vals = [0.0_f64; 8];
    env.get_double_array_region(quad_arr, 0, &mut vals)
        .map_err(|_| ERR_JNI_ACCESS)?;
    Ok(Some([
        [vals[0], vals[1]],
        [vals[2], vals[3]],
        [vals[4], vals[5]],
        [vals[6], vals[7]],
    ]))
}

// ---------------------------------------------------------------------------------------------
// JNI Fase 1 (tetap utuh & kompatibel 100%)
// ---------------------------------------------------------------------------------------------

/// JNI: `id.impura.inkora.nativebridge.InkoraNativeBridge.nativeVersion(): String`
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeVersion<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || to_jstring(&env, engine_version()))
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

        let jbytes: &[jni::sys::jbyte] = unsafe {
            std::slice::from_raw_parts(bytes.as_ptr() as *const jni::sys::jbyte, bytes.len())
        };

        match env.set_byte_array_region(&rgba_array, 0, jbytes) {
            Ok(()) => STATUS_OK,
            Err(_) => ERR_JNI_ACCESS,
        }
    })
}

// ---------------------------------------------------------------------------------------------
// JNI Fase 2B — CancelToken, Bubble Detect/Clean, Repair, AutoInk, Scan, Warp, BatchClean
// ---------------------------------------------------------------------------------------------

/// JNI: `nativeCreateCancelToken(): Long`
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeCreateCancelToken(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jlong {
    run_jni_guarded(0, || batch::create_cancel_token() as jlong)
}

/// JNI: `nativeCancel(tokenId: Long)`
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeCancel(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    token_id: jlong,
) {
    run_jni_guarded((), || {
        if token_id > 0 {
            batch::signal_cancel_token(token_id as u64);
        }
    });
}

/// JNI: `nativeReleaseCancelToken(tokenId: Long)`
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeReleaseCancelToken(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    token_id: jlong,
) {
    run_jni_guarded((), || {
        if token_id > 0 {
            batch::release_cancel_token(token_id as u64);
        }
    });
}

/// JNI: Deteksi & opsional bersihkan 1 balon (`Balloons.find` + fallback `Cleaner.bubble` + Smart Repair).
///
/// `cleanMode`: `0` = deteksi saja, `1` = pembersihan standar (`apply`), `2` = smart repair (`auto_ink` + `repair`).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeDetectAndCleanBubble<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    page_buf: JByteBuffer<'local>,
    width: jint,
    height: jint,
    tap_x: jdouble,
    tap_y: jdouble,
    tolerance: jint,
    seal: jint,
    clean_mode: jint,
    repair_method: jint,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(width, height)?;
            if !(0..=255).contains(&tolerance) || seal < 0 || !(0..=2).contains(&clean_mode) {
                return Err(ERR_INVALID_PARAMETER);
            }
            let method = repair_method_from_code(repair_method)?;
            let page = unsafe { direct_buffer_slice_mut(&env, &page_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let cancel = cancel_arc.as_deref();

            let maybe = bubbles::find_region_cancellable(
                page,
                w,
                h,
                tap_x,
                tap_y,
                tolerance as u8,
                seal as u32,
                cancel,
            )
            .map_err(EngineError::to_status_code)?;

            let Some(region) = maybe else {
                return Ok("{\"status\":0,\"found\":false}".to_string());
            };

            let meta = region.meta();
            let mut dirty_roi: Option<cleaner::RoiRect> = None;
            let mut repaired_pixels: usize = 0;

            if clean_mode == 1 {
                let patches = match &region {
                    bubbles::Region::Balloon(b) => {
                        bubbles::clean_patches_cancellable(page, w, h, &[], b, cancel)
                    }
                    bubbles::Region::Plain(_) => region.clean_patches(page, w, h, &[]),
                }
                .map_err(EngineError::to_status_code)?;
                for p in &patches {
                    p.apply_to(page, w, h)
                        .map_err(EngineError::to_status_code)?;
                    dirty_roi = match dirty_roi {
                        None => Some(p.roi),
                        Some(prev) => {
                            let x0 = prev.x.min(p.roi.x);
                            let y0 = prev.y.min(p.roi.y);
                            let x1 = (prev.x + prev.w).max(p.roi.x + p.roi.w);
                            let y1 = (prev.y + prev.h).max(p.roi.y + p.roi.h);
                            Some(cleaner::RoiRect {
                                x: x0,
                                y: y0,
                                w: x1 - x0,
                                h: y1 - y0,
                            })
                        }
                    };
                }
            } else if clean_mode == 2 {
                let maybe_auto = match &region {
                    bubbles::Region::Balloon(b) => {
                        let tiles = bubbles::ink_tiles_cancellable(page, w, h, b, cancel)
                            .map_err(EngineError::to_status_code)?;
                        let refs: Vec<repair::InkMaskTile<'_>> = tiles
                            .iter()
                            .map(|t| repair::InkMaskTile {
                                x: t.roi.x,
                                y: t.roi.y,
                                w: t.roi.w,
                                h: t.roi.h,
                                bits: &t.bits,
                                interior: Some(&t.interior),
                            })
                            .collect();
                        repair::build_auto_ink_roi(
                            w,
                            h,
                            &refs,
                            repair::DEFAULT_REPAIR_MARGIN_PX,
                            repair::DEFAULT_HARVEST_MAX_PIXELS,
                        )
                        .map_err(EngineError::to_status_code)?
                    }
                    bubbles::Region::Plain(d) => repair::auto_ink_from_detected_bubble(
                        d,
                        w,
                        h,
                        repair::DEFAULT_REPAIR_MARGIN_PX,
                        repair::DEFAULT_HARVEST_MAX_PIXELS,
                    )
                    .map_err(EngineError::to_status_code)?,
                };
                if let Some(auto) = maybe_auto {
                    let roi = auto.roi;
                    let fw = w as usize;
                    let (rw, rh, ox, oy) = (roi.w as usize, roi.h as usize, roi.x as usize, roi.y as usize);
                    let mut crop = vec![0u8; rw * rh * 4];
                    for ry in 0..rh {
                        let s = ((oy + ry) * fw + ox) * 4;
                        crop[ry * rw * 4..(ry + 1) * rw * 4].copy_from_slice(&page[s..s + rw * 4]);
                    }
                    let opts = repair::RepairOptions {
                        mode: repair::RepairTargetMode::All,
                        method,
                        threshold: 42.0,
                        spread: 0,
                        seal: 5,
                        reference_canvas_width: Some(w),
                        max_roi_pixels: repair::DEFAULT_HARVEST_MAX_PIXELS,
                    };
                    repaired_pixels = repair::repair_roi_rgba_in_place_cancellable(
                        &mut crop,
                        &auto.mask_rgba,
                        roi.w,
                        roi.h,
                        &opts,
                        cancel,
                    )
                    .map_err(EngineError::to_status_code)?;
                    if repaired_pixels > 0 {
                        for ry in 0..rh {
                            let d = ((oy + ry) * fw + ox) * 4;
                            page[d..d + rw * 4].copy_from_slice(&crop[ry * rw * 4..(ry + 1) * rw * 4]);
                        }
                        dirty_roi = Some(roi);
                    }
                }
            }

            let mut out = String::with_capacity(512);
            out.push_str("{\"status\":0,\"found\":true,");
            push_region_meta_fields(&mut out, &meta);
            let _ = write!(out, ",\"repairedPixels\":{repaired_pixels},\"roi\":");
            push_roi_opt(&mut out, dirty_roi);
            out.push('}');
            Ok(out)
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Smart Repair manual pada potongan ROI `Straight RGBA8` (mendukung pembatalan).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeRepairRoi<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    roi_buf: JByteBuffer<'local>,
    mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    mode_code: jint,
    method_code: jint,
    threshold: jfloat,
    spread: jint,
    seal: jint,
    ref_canvas_w: jint,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            if spread < 0 || seal < 0 || !threshold.is_finite() {
                return Err(ERR_INVALID_PARAMETER);
            }
            let mode = repair_mode_from_code(mode_code)?;
            let method = repair_method_from_code(method_code)?;
            let roi = unsafe { direct_buffer_slice_mut(&env, &roi_buf, expected)? };
            let mask = unsafe { direct_buffer_slice(&env, &mask_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let opts = repair::RepairOptions {
                mode,
                method,
                threshold,
                spread: spread as u32,
                seal: seal as u32,
                reference_canvas_width: if ref_canvas_w > 0 {
                    Some(ref_canvas_w as u32)
                } else {
                    None
                },
                max_roi_pixels: repair::MAX_REPAIR_ROI_PIXELS,
            };
            let repaired = repair::repair_roi_rgba_in_place_cancellable(
                roi,
                mask,
                w,
                h,
                &opts,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"repairedPixels\":{repaired}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Ekstraksi mask tinta otomatis (`autoInk`) dari balon di titik `(tapX, tapY)`.
/// Menulis mask `Straight RGBA8` ke `outMaskBuf` (ukuran `roi.w * roi.h * 4` byte) bila muat.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeAutoInkBubble<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    page_buf: JByteBuffer<'local>,
    width: jint,
    height: jint,
    tap_x: jdouble,
    tap_y: jdouble,
    tolerance: jint,
    seal: jint,
    margin: jint,
    out_mask_buf: JByteBuffer<'local>,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(width, height)?;
            if !(0..=255).contains(&tolerance) || seal < 0 || margin < 0 {
                return Err(ERR_INVALID_PARAMETER);
            }
            let page = unsafe { direct_buffer_slice(&env, &page_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let cancel = cancel_arc.as_deref();

            let Some(region) = bubbles::find_region_cancellable(
                page,
                w,
                h,
                tap_x,
                tap_y,
                tolerance as u8,
                seal as u32,
                cancel,
            )
            .map_err(EngineError::to_status_code)?
            else {
                return Ok("{\"status\":0,\"found\":false}".to_string());
            };

            let maybe_auto = match &region {
                bubbles::Region::Balloon(b) => {
                    let tiles = bubbles::ink_tiles_cancellable(page, w, h, b, cancel)
                        .map_err(EngineError::to_status_code)?;
                    let refs: Vec<repair::InkMaskTile<'_>> = tiles
                        .iter()
                        .map(|t| repair::InkMaskTile {
                            x: t.roi.x,
                            y: t.roi.y,
                            w: t.roi.w,
                            h: t.roi.h,
                            bits: &t.bits,
                            interior: Some(&t.interior),
                        })
                        .collect();
                    repair::build_auto_ink_roi(
                        w,
                        h,
                        &refs,
                        margin as u32,
                        repair::DEFAULT_HARVEST_MAX_PIXELS,
                    )
                    .map_err(EngineError::to_status_code)?
                }
                bubbles::Region::Plain(d) => repair::auto_ink_from_detected_bubble(
                    d,
                    w,
                    h,
                    margin as u32,
                    repair::DEFAULT_HARVEST_MAX_PIXELS,
                )
                .map_err(EngineError::to_status_code)?,
            };

            let Some(auto) = maybe_auto else {
                return Ok("{\"status\":0,\"found\":false}".to_string());
            };

            let dst = unsafe { direct_buffer_slice_mut(&env, &out_mask_buf, auto.mask_rgba.len())? };
            dst.copy_from_slice(&auto.mask_rgba);

            let mut out = String::with_capacity(160);
            let _ = write!(
                out,
                "{{\"status\":0,\"found\":true,\"inkPixels\":{},\"roi\":",
                auto.ink_pixels
            );
            push_roi_opt(&mut out, Some(auto.roi));
            out.push_str(",\"inkBounds\":");
            push_roi_opt(&mut out, Some(auto.ink_bounds));
            out.push('}');
            Ok(out)
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Pemindaian multi-balon (`Balloons.scan`) terurut sesuai arah baca `ltr`/`rtl`.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeScanBalloons<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    page_buf: JByteBuffer<'local>,
    width: jint,
    height: jint,
    box_x: jdouble,
    box_y: jdouble,
    box_w: jdouble,
    box_h: jdouble,
    tolerance: jint,
    rtl: jboolean,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(width, height)?;
            if !(0..=255).contains(&tolerance)
                || !box_x.is_finite()
                || !box_y.is_finite()
                || !box_w.is_finite()
                || !box_h.is_finite()
                || box_w <= 0.0
                || box_h <= 0.0
            {
                return Err(ERR_INVALID_PARAMETER);
            }
            let page = unsafe { direct_buffer_slice(&env, &page_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let scan_box = bubbles::ScanBox {
                x: box_x,
                y: box_y,
                w: box_w,
                h: box_h,
            };
            let mut found = bubbles::scan_cancellable(
                page,
                w,
                h,
                scan_box,
                tolerance as u8,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;

            batch::sort_balloons_reading_order(&mut found, rtl == JNI_TRUE);

            let mut out = String::with_capacity(256 + found.len() * 256);
            out.push_str("{\"status\":0,\"items\":[");
            for (i, b) in found.into_iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                let meta = bubbles::Region::Balloon(Box::new(b)).meta();
                out.push('{');
                push_region_meta_fields(&mut out, &meta);
                out.push('}');
            }
            out.push_str("]}");
            Ok(out)
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Hitung rencana ukuran bitmap sumber & keluaran untuk `Warp` (`effects::plan`).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeWarpPlan<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    width: jdouble,
    content_height: jdouble,
    size: jdouble,
    stroke_size: jdouble,
    kind_code: jint,
    bend: jdouble,
    quad_arr: JDoubleArray<'local>,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let kind = effects::WarpKind::from_code(kind_code).ok_or(ERR_INVALID_PARAMETER)?;
            let quad = read_optional_quad(&env, &quad_arr)?;
            let layout = effects::WarpLayout {
                width,
                content_height,
                size,
                stroke_size,
                kind,
                bend,
                quad,
            };
            let p = effects::plan(&layout).map_err(EngineError::to_status_code)?;
            let mut out = String::with_capacity(200);
            out.push_str("{\"status\":0,\"boxW\":");
            push_f64(&mut out, p.box_w);
            out.push_str(",\"boxH\":");
            push_f64(&mut out, p.box_h);
            out.push_str(",\"factor\":");
            push_f64(&mut out, p.factor);
            let _ = write!(
                out,
                ",\"srcW\":{},\"srcH\":{},\"left\":{},\"top\":{},\"width\":{},\"height\":{},\"outW\":{},\"outH\":{}}}",
                p.src_w, p.src_h, p.left, p.top, p.width, p.height, p.out_w, p.out_h
            );
            Ok(out)
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Jalankan `Warp` pada buffer **`Premultiplied RGBA8`** langsung (zero-copy direct ByteBuffer).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeWarpPremultiplied<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    src_buf: JByteBuffer<'local>,
    src_w: jint,
    src_h: jint,
    out_buf: JByteBuffer<'local>,
    out_w: jint,
    out_h: jint,
    width: jdouble,
    content_height: jdouble,
    size: jdouble,
    stroke_size: jdouble,
    kind_code: jint,
    bend: jdouble,
    quad_arr: JDoubleArray<'local>,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (sw, sh, src_bytes) = expected_rgba_bytes(src_w, src_h)?;
            let (ow, oh, out_bytes) = expected_rgba_bytes(out_w, out_h)?;
            let kind = effects::WarpKind::from_code(kind_code).ok_or(ERR_INVALID_PARAMETER)?;
            let quad = read_optional_quad(&env, &quad_arr)?;
            let layout = effects::WarpLayout {
                width,
                content_height,
                size,
                stroke_size,
                kind,
                bend,
                quad,
            };
            let plan = effects::plan(&layout).map_err(EngineError::to_status_code)?;
            if plan.src_w != sw || plan.src_h != sh || plan.out_w != ow || plan.out_h != oh {
                return Err(ERR_INVALID_DIMENSIONS);
            }
            let src = unsafe { direct_buffer_slice(&env, &src_buf, src_bytes)? };
            let dst = unsafe { direct_buffer_slice_mut(&env, &out_buf, out_bytes)? };
            let warped =
                effects::warp_premultiplied(src, &layout, &plan).map_err(EngineError::to_status_code)?;
            if warped.pixels.len() != dst.len() {
                return Err(ERR_BUFFER_LENGTH_MISMATCH);
            }
            dst.copy_from_slice(&warped.pixels);
            let mut out = String::with_capacity(160);
            let _ = write!(
                out,
                "{{\"status\":0,\"outW\":{},\"outH\":{},\"left\":",
                warped.out_w, warped.out_h
            );
            push_f64(&mut out, warped.left);
            out.push_str(",\"top\":");
            push_f64(&mut out, warped.top);
            out.push_str(",\"width\":");
            push_f64(&mut out, warped.width);
            out.push_str(",\"height\":");
            push_f64(&mut out, warped.height);
            out.push('}');
            Ok(out)
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Pembersihan multi-balon dalam 1 panggilan (`batch_clean_specs_in_place` + pool `rayon` terbatas).
///
/// `jobTypes[i]`: `0` = Seed `(x, y, tol, seal)`, `1` = ManualRect `(cx, cy, w, h)`.
/// `jobParams`: `4 * jobTypes.len()` nilai `Double`.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeBatchClean<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    page_buf: JByteBuffer<'local>,
    width: jint,
    height: jint,
    job_types: JIntArray<'local>,
    job_params: JDoubleArray<'local>,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(width, height)?;
            if job_types.is_null() || job_params.is_null() {
                return Err(ERR_NULL_INPUT);
            }
            let n_jobs = env.get_array_length(&job_types).map_err(|_| ERR_JNI_ACCESS)? as usize;
            let n_params = env.get_array_length(&job_params).map_err(|_| ERR_JNI_ACCESS)? as usize;
            if n_params != n_jobs.checked_mul(4).ok_or(ERR_INVALID_PARAMETER)? {
                return Err(ERR_INVALID_PARAMETER);
            }
            let mut types = vec![0i32; n_jobs];
            let mut params = vec![0.0_f64; n_params];
            if n_jobs > 0 {
                env.get_int_array_region(&job_types, 0, &mut types)
                    .map_err(|_| ERR_JNI_ACCESS)?;
                env.get_double_array_region(&job_params, 0, &mut params)
                    .map_err(|_| ERR_JNI_ACCESS)?;
            }

            let mut specs = Vec::with_capacity(n_jobs);
            for i in 0..n_jobs {
                let p = &params[i * 4..i * 4 + 4];
                match types[i] {
                    0 => specs.push(batch::BatchJobSpec::Seed {
                        x: p[0],
                        y: p[1],
                        tol: p[2].round().clamp(0.0, 255.0) as u8,
                        seal: p[3].round().max(0.0) as u32,
                    }),
                    1 => specs.push(batch::BatchJobSpec::ManualRect {
                        x: p[0],
                        y: p[1],
                        w: p[2],
                        h: p[3],
                    }),
                    _ => return Err(ERR_INVALID_PARAMETER),
                }
            }

            let page = unsafe { direct_buffer_slice_mut(&env, &page_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };

            let summary = batch::batch_clean_specs_in_place(
                page,
                w,
                h,
                &specs,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;

            let mut out = String::with_capacity(128);
            let _ = write!(
                out,
                "{{\"status\":0,\"cleanedCount\":{},\"patchCount\":{},\"dirtyRoi\":",
                summary.cleaned_count, summary.patch_count
            );
            push_roi_opt(&mut out, summary.dirty_roi);
            out.push('}');
            Ok(out)
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

// ---------------------------------------------------------------------------------------------
// JNI Engine V2 — Panel Gradasi 2D, Smart Repair Advanced, Auto-Ink Lokal, Color-Key, Morfologi
// ---------------------------------------------------------------------------------------------

/// JNI: Pembersihan Panel Gradasi 2D + *Protect Frame* (`panel_v2::clean_gradient_panel`).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeCleanGradientPanel<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    roi_buf: JByteBuffer<'local>,
    mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    protect_frame: jboolean,
    max_iters: jint,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            let roi = unsafe { direct_buffer_slice_mut(&env, &roi_buf, expected)? };
            let mask = unsafe { direct_buffer_slice(&env, &mask_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let iters_opt = if max_iters > 0 {
                Some(max_iters as u32)
            } else {
                None
            };
            let repaired = panel_v2::clean_gradient_panel(
                roi,
                mask,
                w,
                h,
                protect_frame == JNI_TRUE,
                iters_opt,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"repairedPixels\":{repaired}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Smart Repair Advanced (`Smart+`: multi-skala, radius lokal, directional inpaint, feather).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeSmartRepairAdvanced<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    roi_buf: JByteBuffer<'local>,
    mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    mode_code: jint,
    threshold: jfloat,
    spread: jint,
    seal: jint,
    search_radius: jint,
    has_direction: jboolean,
    direction_angle_deg: jfloat,
    feather_px: jint,
    protect_frame: jboolean,
    ref_canvas_w: jint,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            if spread < 0 || seal < 0 || search_radius <= 0 || feather_px < 0 || !threshold.is_finite() {
                return Err(ERR_INVALID_PARAMETER);
            }
            let target_mode = repair_mode_from_code(mode_code)?;
            let roi = unsafe { direct_buffer_slice_mut(&env, &roi_buf, expected)? };
            let mask = unsafe { direct_buffer_slice(&env, &mask_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let dir_opt = if has_direction == JNI_TRUE && direction_angle_deg.is_finite() {
                Some(direction_angle_deg)
            } else {
                None
            };
            let opts = panel_v2::AdvancedRepairOptions {
                target_mode,
                threshold,
                spread: spread as u32,
                seal: seal as u32,
                search_radius: search_radius as u32,
                direction_angle_deg: dir_opt,
                feather_px: feather_px as u32,
                protect_frame: protect_frame == JNI_TRUE,
                reference_canvas_width: if ref_canvas_w > 0 {
                    Some(ref_canvas_w as u32)
                } else {
                    None
                },
            };
            let repaired = panel_v2::smart_repair_advanced(
                roi,
                mask,
                w,
                h,
                &opts,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"repairedPixels\":{repaired}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: `Auto Ink` Adaptif Lokal pada ROI (`panel_v2::extract_auto_ink_adaptive`).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeExtractAutoInkAdaptive<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    roi_buf: JByteBuffer<'local>,
    sel_mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    window_radius: jint,
    contrast_threshold: jfloat,
    protect_frame: jboolean,
    out_mask_buf: JByteBuffer<'local>,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            if window_radius <= 0 || !contrast_threshold.is_finite() {
                return Err(ERR_INVALID_PARAMETER);
            }
            let roi = unsafe { direct_buffer_slice(&env, &roi_buf, expected)? };
            let sel_opt = if sel_mask_buf.is_null() {
                None
            } else {
                Some(unsafe { direct_buffer_slice(&env, &sel_mask_buf, expected)? })
            };
            let out_mask = unsafe { direct_buffer_slice_mut(&env, &out_mask_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let selected = panel_v2::extract_auto_ink_adaptive(
                roi,
                sel_opt,
                w,
                h,
                window_radius as u32,
                contrast_threshold,
                protect_frame == JNI_TRUE,
                out_mask,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"selectedPixels\":{selected}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: *Color-Keyed Removal* (`panel_v2::extract_color_key_mask`).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeExtractColorKeyMask<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    roi_buf: JByteBuffer<'local>,
    sel_mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    seed_r: jint,
    seed_g: jint,
    seed_b: jint,
    tolerance: jfloat,
    edge_feather: jint,
    expand_aa: jboolean,
    protect_frame: jboolean,
    out_mask_buf: JByteBuffer<'local>,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            if !(0..=255).contains(&seed_r)
                || !(0..=255).contains(&seed_g)
                || !(0..=255).contains(&seed_b)
                || !tolerance.is_finite()
                || !(0..=2).contains(&edge_feather)
            {
                return Err(ERR_INVALID_PARAMETER);
            }
            let roi = unsafe { direct_buffer_slice(&env, &roi_buf, expected)? };
            let sel_opt = if sel_mask_buf.is_null() {
                None
            } else {
                Some(unsafe { direct_buffer_slice(&env, &sel_mask_buf, expected)? })
            };
            let out_mask = unsafe { direct_buffer_slice_mut(&env, &out_mask_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let selected = panel_v2::extract_color_key_mask(
                roi,
                sel_opt,
                w,
                h,
                [seed_r as u8, seed_g as u8, seed_b as u8],
                tolerance,
                edge_feather as u8,
                expand_aa == JNI_TRUE,
                protect_frame == JNI_TRUE,
                out_mask,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"selectedPixels\":{selected}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Morfologi cepat (`dilate` / `erode`) in-place pada buffer mask `Straight RGBA8`.
#[no_mangle]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeMorphMaskRgba<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    delta_px: jint,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            if !(-4..=4).contains(&delta_px) {
                return Err(ERR_INVALID_PARAMETER);
            }
            let mask = unsafe { direct_buffer_slice_mut(&env, &mask_buf, expected)? };
            let active = panel_v2::morph_mask_rgba_in_place(mask, w, h, delta_px)
                .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"activePixels\":{active}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
    })
}

/// JNI: Detektor `Teks Outline` (`panel_v2::extract_outlined_text_mask`).
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_id_impura_inkora_nativebridge_InkoraNativeBridge_nativeExtractOutlinedTextMask<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    roi_buf: JByteBuffer<'local>,
    sel_mask_buf: JByteBuffer<'local>,
    roi_w: jint,
    roi_h: jint,
    bright_thresh: jint,
    dark_thresh: jint,
    expand_px: jint,
    protect_frame: jboolean,
    out_mask_buf: JByteBuffer<'local>,
    cancel_token: jlong,
) -> jstring {
    run_jni_guarded(std::ptr::null_mut(), || {
        let json = (|| -> Result<String, jint> {
            let (w, h, expected) = expected_rgba_bytes(roi_w, roi_h)?;
            if !(0..=255).contains(&bright_thresh)
                || !(0..=255).contains(&dark_thresh)
                || !(0..=3).contains(&expand_px)
            {
                return Err(ERR_INVALID_PARAMETER);
            }
            let roi = unsafe { direct_buffer_slice(&env, &roi_buf, expected)? };
            let sel_opt = if sel_mask_buf.is_null() {
                None
            } else {
                Some(unsafe { direct_buffer_slice(&env, &sel_mask_buf, expected)? })
            };
            let out_mask = unsafe { direct_buffer_slice_mut(&env, &out_mask_buf, expected)? };
            let cancel_arc = if cancel_token > 0 {
                batch::lookup_cancel_token(cancel_token as u64)
            } else {
                None
            };
            let selected = panel_v2::extract_outlined_text_mask(
                roi,
                sel_opt,
                w,
                h,
                bright_thresh as u8,
                dark_thresh as u8,
                expand_px as u8,
                protect_frame == JNI_TRUE,
                out_mask,
                cancel_arc.as_deref(),
            )
            .map_err(EngineError::to_status_code)?;
            Ok(format!("{{\"status\":0,\"selectedPixels\":{selected}}}"))
        })()
        .unwrap_or_else(status_json);

        to_jstring(&env, &json)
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

    #[test]
    fn test_error_status_codes_match_kotlin_contract() {
        assert_eq!(EngineError::InvalidDimensions.to_status_code(), -1);
        assert_eq!(EngineError::BufferLengthMismatch.to_status_code(), -2);
        assert_eq!(EngineError::RoiOutOfBounds.to_status_code(), -5);
        assert_eq!(EngineError::RoiTooLarge.to_status_code(), -6);
        assert_eq!(EngineError::Cancelled.to_status_code(), -7);
        assert_eq!(EngineError::InvalidParameter.to_status_code(), -8);
    }
}
