//! Engine V2 untuk Panel Sistem Transparan, Auto-Ink Adaptif Lokal,
//! Color-Keyed Removal, Morfologi Masker, dan Multi-Scale Directional Smart Repair.
//!
//! ## Kontrak Buffer & Keamanan
//! - Beroperasi pada buffer **`Straight RGBA8`** (`[R, G, B, A]`, `4 * width * height` byte).
//! - Seluruh fungsi memvalidasi dimensi via `validate_rgba_buffer` (`checked_mul`, batas
//!   [`MAX_REPAIR_ROI_PIXELS`]), aman terhadap ROI sempit/pinggir gambar (`1x1`, tepi kanvas),
//!   dan memeriksa `CancelToken` (`AtomicBool`) secara periodik tanpa memutasi buffer sebagian
//!   ketika dibatalkan.

use std::sync::atomic::AtomicBool;

use crate::batch::check_cancel;
use crate::colors::{f32_to_u8_clamped, luminance_bt601};
use crate::repair::{RepairOptions, RepairTargetMode, MAX_REPAIR_ROI_PIXELS};
use crate::{validate_rgba_buffer, EngineError};

/// Warna penanda mask `Straight RGBA8` (`#FF345E`, alpha `170` > ambang `60`).
pub const MASK_MARK_RGBA: [u8; 4] = [255, 52, 94, 170];

/// Opsi lengkap untuk `smart_repair_advanced`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct AdvancedRepairOptions {
    pub target_mode: RepairTargetMode,
    pub threshold: f32,
    pub spread: u32,
    pub seal: u32,
    /// Radius pencarian patch lokal (`12..=160` px, default `48` px) agar tidak menarik tekstur wajah jauh.
    pub search_radius: u32,
    /// Opsional sudut arah aliran efek/speedlines dalam derajat (`0..360`).
    pub direction_angle_deg: Option<f32>,
    /// Lebar transisi blending tepi halus (`0..=6` px, default `3` px).
    pub feather_px: u32,
    /// Lindungi garis bingkai lurus ber-kontras tinggi (*Protect Frame*).
    pub protect_frame: bool,
    /// Lebar kanvas penuh referensi untuk skala kernel `Dark`/`Light`.
    pub reference_canvas_width: Option<u32>,
}

impl Default for AdvancedRepairOptions {
    fn default() -> Self {
        Self {
            target_mode: RepairTargetMode::All,
            threshold: 42.0,
            spread: 0,
            seal: 5,
            search_radius: 48,
            direction_angle_deg: None,
            feather_px: 3,
            protect_frame: false,
            reference_canvas_width: None,
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 1. Konversi Warna Perseptual Ringan (OKLab) & Integral Image 2D
// ---------------------------------------------------------------------------------------------

#[inline]
fn srgb_to_linear(c: u8) -> f32 {
    let x = (c as f32) * (1.0 / 255.0);
    if x <= 0.04045 {
        x * (1.0 / 12.92)
    } else {
        ((x + 0.055) * (1.0 / 1.055)).powf(2.4)
    }
}

/// Konversi cepat `RGB8` ke ruang perseptual **OKLab** `(L, a, b)` (`L in 0..1`, `a,b in ~-0.4..0.4`).
#[inline]
pub fn rgb_to_oklab(rgb: [u8; 3]) -> [f32; 3] {
    let r = srgb_to_linear(rgb[0]);
    let g = srgb_to_linear(rgb[1]);
    let b = srgb_to_linear(rgb[2]);

    let l = (0.41222146 * r + 0.53633255 * g + 0.051445995 * b).cbrt();
    let m = (0.2119035 * r + 0.6806995 * g + 0.10739696 * b).cbrt();
    let s = (0.08830246 * r + 0.28171885 * g + 0.6299787 * b).cbrt();

    [
        0.21045426 * l + 0.7936178 * m - 0.004072047 * s,
        1.9779985 * l - 2.4285922 * m + 0.4505937 * s,
        0.025904037 * l + 0.78277177 * m - 0.80867577 * s,
    ]
}

/// Jarak warna perseptual ternormalisasi (`~0.0..1.0`) dengan bobot kroma ekstra
/// agar huruf berwarna (emas, putih, sian, merah neon) terpisah tajam dari aura/api latar.
#[inline]
pub fn perceptual_color_distance(lab1: [f32; 3], lab2: [f32; 3]) -> f32 {
    let dl = lab1[0] - lab2[0];
    let da = lab1[1] - lab2[1];
    let db = lab1[2] - lab2[2];
    // Kroma OKLab memiliki rentang ~[-0.35..0.35]; bobot 2.1 menyeimbangkan sensitivitas hue/chroma terhadap L.
    (dl * dl + 4.41 * (da * da + db * db)).sqrt().min(1.5)
}

/// Tabel integral 2D (`(w + 1) * (h + 1)`) untuk rata-rata kotak lokal `O(1)`.
struct IntegralRgb {
    stride: usize,
    w: usize,
    h: usize,
    sum_r: Vec<u64>,
    sum_g: Vec<u64>,
    sum_b: Vec<u64>,
    sum_cnt: Vec<u32>,
}

impl IntegralRgb {
    fn build(rgba: &[u8], w: usize, h: usize, exclude: Option<&[u8]>) -> Self {
        let stride = w + 1;
        let len = stride * (h + 1);
        let mut sum_r = vec![0u64; len];
        let mut sum_g = vec![0u64; len];
        let mut sum_b = vec![0u64; len];
        let mut sum_cnt = vec![0u32; len];

        for y in 0..h {
            let mut row_r = 0u64;
            let mut row_g = 0u64;
            let mut row_b = 0u64;
            let mut row_c = 0u32;
            let dst_row = (y + 1) * stride;
            let prev_row = y * stride;
            for x in 0..w {
                let p = y * w + x;
                let skip = exclude.map(|ex| ex[p] != 0).unwrap_or(false);
                if !skip {
                    let k = p * 4;
                    row_r += rgba[k] as u64;
                    row_g += rgba[k + 1] as u64;
                    row_b += rgba[k + 2] as u64;
                    row_c += 1;
                }
                sum_r[dst_row + x + 1] = sum_r[prev_row + x + 1] + row_r;
                sum_g[dst_row + x + 1] = sum_g[prev_row + x + 1] + row_g;
                sum_b[dst_row + x + 1] = sum_b[prev_row + x + 1] + row_b;
                sum_cnt[dst_row + x + 1] = sum_cnt[prev_row + x + 1] + row_c;
            }
        }
        Self {
            stride,
            w,
            h,
            sum_r,
            sum_g,
            sum_b,
            sum_cnt,
        }
    }

    #[inline]
    fn box_mean(&self, cx: usize, cy: usize, radius: usize) -> Option<[f32; 3]> {
        let x0 = cx.saturating_sub(radius);
        let y0 = cy.saturating_sub(radius);
        let x1 = (cx + radius + 1).min(self.w);
        let y1 = (cy + radius + 1).min(self.h);

        let a = y0 * self.stride + x0;
        let b = y0 * self.stride + x1;
        let c = y1 * self.stride + x0;
        let d = y1 * self.stride + x1;

        let cnt = (self.sum_cnt[d] + self.sum_cnt[a]).saturating_sub(self.sum_cnt[b] + self.sum_cnt[c]);
        if cnt == 0 {
            return None;
        }
        let inv = 1.0 / (cnt as f32);
        let sr = (self.sum_r[d] + self.sum_r[a]).saturating_sub(self.sum_r[b] + self.sum_r[c]);
        let sg = (self.sum_g[d] + self.sum_g[a]).saturating_sub(self.sum_g[b] + self.sum_g[c]);
        let sb = (self.sum_b[d] + self.sum_b[a]).saturating_sub(self.sum_b[b] + self.sum_b[c]);
        Some([(sr as f32) * inv, (sg as f32) * inv, (sb as f32) * inv])
    }
}

// ---------------------------------------------------------------------------------------------
// 2. Deteksi Garis Bingkai / Border Panel (*Protect Frame*)
// ---------------------------------------------------------------------------------------------

#[inline]
fn rgb_max_diff(rgba: &[u8], p: usize, q: usize) -> u8 {
    let kp = p * 4;
    let kq = q * 4;
    let dr = rgba[kp].abs_diff(rgba[kq]);
    let dg = rgba[kp + 1].abs_diff(rgba[kq + 1]);
    let db = rgba[kp + 2].abs_diff(rgba[kq + 2]);
    dr.max(dg).max(db)
}

/// Mendeteksi piksel garis bingkai lurus ber-kontras tinggi (horizontal, vertikal, serta sudut
/// *bevel* ~45° di sekitar tepi seleksi/panel) agar garis neon/border tipis tidak terkikis.
///
/// Mengembalikan mask biner `Vec<u8>` (`1` = piksel bingkai yang dilindungi, `0` = bukan bingkai).
pub fn detect_frame_pixels(rgba: &[u8], active_mask: Option<&[u8]>, w: usize, h: usize) -> Vec<u8> {
    let n = w * h;
    let mut frame = vec![0u8; n];
    if w < 6 || h < 6 || rgba.len() < n * 4 {
        return frame;
    }

    // Tentukan kotak batas area kerja (dari active_mask bila ada, atau seluruh ROI)
    let (mut bx0, mut by0, mut bx1, mut by1) = (w, h, 0usize, 0usize);
    if let Some(m) = active_mask {
        for y in 0..h {
            for x in 0..w {
                if m[y * w + x] != 0 {
                    bx0 = bx0.min(x);
                    by0 = by0.min(y);
                    bx1 = bx1.max(x);
                    by1 = by1.max(y);
                }
            }
        }
    }
    if bx1 <= bx0 || by1 <= by0 {
        bx0 = 0;
        by0 = 0;
        bx1 = w - 1;
        by1 = h - 1;
    }
    let box_w = (bx1 - bx0 + 1).max(1);
    let box_h = (by1 - by0 + 1).max(1);

    // Kandidat piksel tepi lokal yang tajam secara ortogonal:
    // Untuk garis horizontal, kontras vertikal (atas/bawah) tinggi sementara gradien horizontal rendah.
    let mut cand_h = vec![0u8; n];
    let mut cand_v = vec![0u8; n];
    let mut cand_d1 = vec![0u8; n]; // arah (1, 1), normal (-1, 1)
    let mut cand_d2 = vec![0u8; n]; // arah (1, -1), normal (1, 1)

    for y in 0..h {
        for x in 0..w {
            let p = y * w + x;

            // Kontras ortogonal vertikal (untuk garis horizontal, dukung ketebalan border 1-3 px)
            let up1 = y.saturating_sub(1) * w + x;
            let up2 = y.saturating_sub(2) * w + x;
            let up3 = y.saturating_sub(3) * w + x;
            let dn1 = (y + 1).min(h - 1) * w + x;
            let dn2 = (y + 2).min(h - 1) * w + x;
            let dn3 = (y + 3).min(h - 1) * w + x;
            let ortho_v = rgb_max_diff(rgba, p, up1)
                .max(rgb_max_diff(rgba, p, up2))
                .max(rgb_max_diff(rgba, p, up3))
                .max(rgb_max_diff(rgba, p, dn1))
                .max(rgb_max_diff(rgba, p, dn2))
                .max(rgb_max_diff(rgba, p, dn3));
            let along_h = if x > 0 && x + 1 < w {
                rgb_max_diff(rgba, p, p - 1).min(rgb_max_diff(rgba, p, p + 1))
            } else if x + 1 < w {
                rgb_max_diff(rgba, p, p + 1)
            } else {
                rgb_max_diff(rgba, p, p - 1)
            };
            if ortho_v >= 26 && along_h <= 28 {
                cand_h[p] = 1;
            }

            // Kontras ortogonal horizontal (untuk garis vertikal, dukung ketebalan border 1-3 px)
            let lf1 = y * w + x.saturating_sub(1);
            let lf2 = y * w + x.saturating_sub(2);
            let lf3 = y * w + x.saturating_sub(3);
            let rt1 = y * w + (x + 1).min(w - 1);
            let rt2 = y * w + (x + 2).min(w - 1);
            let rt3 = y * w + (x + 3).min(w - 1);
            let ortho_h = rgb_max_diff(rgba, p, lf1)
                .max(rgb_max_diff(rgba, p, lf2))
                .max(rgb_max_diff(rgba, p, lf3))
                .max(rgb_max_diff(rgba, p, rt1))
                .max(rgb_max_diff(rgba, p, rt2))
                .max(rgb_max_diff(rgba, p, rt3));
            let along_v = if y > 0 && y + 1 < h {
                rgb_max_diff(rgba, p, p - w).min(rgb_max_diff(rgba, p, p + w))
            } else if y + 1 < h {
                rgb_max_diff(rgba, p, p + w)
            } else {
                rgb_max_diff(rgba, p, p - w)
            };
            if ortho_h >= 26 && along_v <= 28 {
                cand_v[p] = 1;
            }

            // Bevel ~45° hanya relevan di zona sudut kotak kerja (28% tepi luar)
            let near_outer_x = x <= bx0 + (box_w * 30) / 100 || x + (box_w * 30) / 100 >= bx1;
            let near_outer_y = y <= by0 + (box_h * 30) / 100 || y + (box_h * 30) / 100 >= by1;
            if near_outer_x && near_outer_y && x >= 2 && x + 2 < w && y >= 2 && y + 2 < h {
                // d1: garis sepanjang (1, 1), normal (-1, 1)
                let n1a = (y - 2) * w + (x + 2);
                let n1b = (y + 2) * w + (x - 2);
                let ortho_d1 = rgb_max_diff(rgba, p, n1a).max(rgb_max_diff(rgba, p, n1b));
                let along_d1 = rgb_max_diff(rgba, p, (y - 1) * w + (x - 1))
                    .min(rgb_max_diff(rgba, p, (y + 1) * w + (x + 1)));
                if ortho_d1 >= 28 && along_d1 <= 28 {
                    cand_d1[p] = 1;
                }

                // d2: garis sepanjang (1, -1), normal (1, 1)
                let n2a = (y - 2) * w + (x - 2);
                let n2b = (y + 2) * w + (x + 2);
                let ortho_d2 = rgb_max_diff(rgba, p, n2a).max(rgb_max_diff(rgba, p, n2b));
                let along_d2 = rgb_max_diff(rgba, p, (y + 1) * w + (x - 1))
                    .min(rgb_max_diff(rgba, p, (y - 1) * w + (x + 1)));
                if ortho_d2 >= 28 && along_d2 <= 28 {
                    cand_d2[p] = 1;
                }
            }
        }
    }

    // Panjang minimum segmen lurus agar huruf di tengah panel (T, H, L, I, /) tidak ikut terlindungi
    let min_h_run = ((box_w * 45) / 100).max(8).min(w);
    let min_v_run = ((box_h * 45) / 100).max(8).min(h);
    let min_diag_run = (box_w.min(box_h) / 5).clamp(5, 18);

    // 1) Scan run horizontal
    for y in 0..h {
        let mut x = 0usize;
        while x < w {
            if cand_h[y * w + x] == 0 {
                x += 1;
                continue;
            }
            let start = x;
            let anchor = y * w + start;
            x += 1;
            while x < w && cand_h[y * w + x] != 0 && rgb_max_diff(rgba, anchor, y * w + x) <= 45 {
                x += 1;
            }
            if x - start >= min_h_run {
                for xx in start..x {
                    frame[y * w + xx] = 1;
                }
            }
        }
    }

    // 2) Scan run vertikal
    for x in 0..w {
        let mut y = 0usize;
        while y < h {
            if cand_v[y * w + x] == 0 {
                y += 1;
                continue;
            }
            let start = y;
            let anchor = start * w + x;
            y += 1;
            while y < h && cand_v[y * w + x] != 0 && rgb_max_diff(rgba, anchor, y * w + x) <= 45 {
                y += 1;
            }
            if y - start >= min_v_run {
                for yy in start..y {
                    frame[yy * w + x] = 1;
                }
            }
        }
    }

    // 3) Scan run bevel ~45° (arah +1, +1)
    for sy in 0..h {
        let sx_iter: &[usize] = if sy == 0 {
            &(0..w).collect::<Vec<_>>()
        } else {
            &[0usize]
        };
        for &sx in sx_iter {
            let (mut x, mut y) = (sx, sy);
            while x < w && y < h {
                if cand_d1[y * w + x] == 0 {
                    x += 1;
                    y += 1;
                    continue;
                }
                let (rx0, ry0) = (x, y);
                let anchor = ry0 * w + rx0;
                let mut len = 0usize;
                while x < w
                    && y < h
                    && cand_d1[y * w + x] != 0
                    && rgb_max_diff(rgba, anchor, y * w + x) <= 45
                {
                    x += 1;
                    y += 1;
                    len += 1;
                }
                if len >= min_diag_run {
                    for k in 0..len {
                        frame[(ry0 + k) * w + (rx0 + k)] = 1;
                    }
                }
            }
        }
    }

    // 4) Scan run bevel ~45° (arah +1, -1)
    for sy in 0..h {
        let sx_iter: &[usize] = if sy == h - 1 {
            &(0..w).collect::<Vec<_>>()
        } else {
            &[0usize]
        };
        for &sx in sx_iter {
            let (mut x, mut y) = (sx, sy);
            loop {
                if cand_d2[y * w + x] == 0 {
                    if x + 1 >= w || y == 0 {
                        break;
                    }
                    x += 1;
                    y -= 1;
                    continue;
                }
                let (rx0, ry0) = (x, y);
                let anchor = ry0 * w + rx0;
                let mut len = 0usize;
                loop {
                    if cand_d2[y * w + x] == 0 || rgb_max_diff(rgba, anchor, y * w + x) > 45 {
                        break;
                    }
                    len += 1;
                    if x + 1 >= w || y == 0 {
                        x += 1;
                        break;
                    }
                    x += 1;
                    y -= 1;
                }
                if len >= min_diag_run {
                    for k in 0..len {
                        frame[(ry0 - k) * w + (rx0 + k)] = 1;
                    }
                }
                if x >= w || y == 0 {
                    break;
                }
            }
        }
    }

    frame
}

// ---------------------------------------------------------------------------------------------
// 3. Pembersihan Panel Gradasi 2D + Protect Frame (`clean_gradient_panel`)
// ---------------------------------------------------------------------------------------------

/// Pembersihan panel sistem transparan bergradasi 2D menggunakan relaksasi Laplace / Gauss-Seidel SOR
/// dengan kondisi batas Dirichlet dari piksel kaca valid serta proteksi bingkai (*Protect Frame*).
///
/// Mengembalikan jumlah piksel yang dipulihkan. Piksel di luar mask (dan piksel bingkai saat
/// `protect_frame = true`) dijamin **0 perubahan**.
pub fn clean_gradient_panel(
    roi_rgba: &mut [u8],
    mask_rgba: &[u8],
    roi_w: u32,
    roi_h: u32,
    protect_frame: bool,
    max_iters: Option<u32>,
    cancel: Option<&AtomicBool>,
) -> Result<usize, EngineError> {
    check_cancel(cancel)?;
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_REPAIR_ROI_PIXELS))?;
    if mask_rgba.len() != roi_rgba.len() {
        return Err(EngineError::BufferLengthMismatch);
    }

    let mut mask_alpha = vec![0u8; n];
    for i in 0..n {
        mask_alpha[i] = if mask_rgba[i * 4 + 3] > 60 { 1 } else { 0 };
    }
    clean_gradient_panel_with_binary_mask(
        roi_rgba,
        &mask_alpha,
        roi_w,
        roi_h,
        protect_frame,
        max_iters,
        cancel,
    )
}

pub fn clean_gradient_panel_with_binary_mask(
    roi_rgba: &mut [u8],
    mask_bits: &[u8],
    roi_w: u32,
    roi_h: u32,
    protect_frame: bool,
    max_iters: Option<u32>,
    cancel: Option<&AtomicBool>,
) -> Result<usize, EngineError> {
    check_cancel(cancel)?;
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_REPAIR_ROI_PIXELS))?;
    if mask_bits.len() != n {
        return Err(EngineError::BufferLengthMismatch);
    }

    let w = roi_w as usize;
    let h = roi_h as usize;

    let frame = if protect_frame {
        detect_frame_pixels(roi_rgba, Some(mask_bits), w, h)
    } else {
        vec![0u8; n]
    };

    let mut todo = vec![0u8; n];
    let mut todo_indices = Vec::new();
    let mut valid_non_frame_count = 0usize;
    let mut sum_valid = [0.0f64; 3];

    for p in 0..n {
        if mask_bits[p] != 0 && frame[p] == 0 {
            todo[p] = 1;
            todo_indices.push(p);
        } else if frame[p] == 0 {
            valid_non_frame_count += 1;
            sum_valid[0] += roi_rgba[p * 4] as f64;
            sum_valid[1] += roi_rgba[p * 4 + 1] as f64;
            sum_valid[2] += roi_rgba[p * 4 + 2] as f64;
        }
    }

    if todo_indices.is_empty() || valid_non_frame_count == 0 {
        return Ok(0);
    }

    // Jika piksel bingkai bersebelahan dengan todo, kita perlakukan piksel bingkai sebagai batas
    // Neumann (terisolasi) selama masih ada piksel kaca non-frame valid agar warna neon border
    // tidak bocor/luntur ke bidang kaca di dalamnya!
    let insulate_frame = protect_frame && valid_non_frame_count > 0;

    let mean_rgb = [
        (sum_valid[0] / (valid_non_frame_count as f64)) as f32,
        (sum_valid[1] / (valid_non_frame_count as f64)) as f32,
        (sum_valid[2] / (valid_non_frame_count as f64)) as f32,
    ];

    let mut fr = vec![0.0f32; n];
    let mut fg = vec![0.0f32; n];
    let mut fb = vec![0.0f32; n];

    for p in 0..n {
        if todo[p] == 0 {
            fr[p] = roi_rgba[p * 4] as f32;
            fg[p] = roi_rgba[p * 4 + 1] as f32;
            fb[p] = roi_rgba[p * 4 + 2] as f32;
        }
    }

    // Inisialisasi bilinear cepat per-baris & per-kolom dari batas kaca valid terdekat
    // agar SOR konvergen halus dalam sedikit iterasi bahkan pada panel lebar.
    let mut row_init = vec![mean_rgb; n];
    for y in 0..h {
        let row_off = y * w;
        let mut last_valid: Option<(usize, [f32; 3])> = None;
        let mut x = 0usize;
        while x < w {
            let p = row_off + x;
            if todo[p] == 0 && (!insulate_frame || frame[p] == 0) {
                last_valid = Some((x, [fr[p], fg[p], fb[p]]));
                x += 1;
                continue;
            }
            if todo[p] == 0 {
                x += 1;
                continue;
            }
            let seg_start = x;
            while x < w && (todo[row_off + x] != 0 || (insulate_frame && frame[row_off + x] != 0)) {
                x += 1;
            }
            let right_valid = if x < w {
                let rp = row_off + x;
                Some((x, [fr[rp], fg[rp], fb[rp]]))
            } else {
                None
            };
            for xx in seg_start..x {
                let q = row_off + xx;
                if todo[q] == 0 {
                    continue;
                }
                row_init[q] = match (last_valid, right_valid) {
                    (Some((lx, lc)), Some((rx, rc))) if rx > lx => {
                        let t = ((xx - lx) as f32) / ((rx - lx) as f32);
                        [
                            lc[0] + (rc[0] - lc[0]) * t,
                            lc[1] + (rc[1] - lc[1]) * t,
                            lc[2] + (rc[2] - lc[2]) * t,
                        ]
                    }
                    (Some((_, lc)), _) => lc,
                    (_, Some((_, rc))) => rc,
                    _ => mean_rgb,
                };
            }
        }
    }

    for x in 0..w {
        let mut last_valid: Option<(usize, [f32; 3])> = None;
        let mut y = 0usize;
        while y < h {
            let p = y * w + x;
            if todo[p] == 0 && (!insulate_frame || frame[p] == 0) {
                last_valid = Some((y, [fr[p], fg[p], fb[p]]));
                y += 1;
                continue;
            }
            if todo[p] == 0 {
                y += 1;
                continue;
            }
            let seg_start = y;
            while y < h && (todo[y * w + x] != 0 || (insulate_frame && frame[y * w + x] != 0)) {
                y += 1;
            }
            let bot_valid = if y < h {
                let bp = y * w + x;
                Some((y, [fr[bp], fg[bp], fb[bp]]))
            } else {
                None
            };
            for yy in seg_start..y {
                let q = yy * w + x;
                if todo[q] == 0 {
                    continue;
                }
                let col_c = match (last_valid, bot_valid) {
                    (Some((ty, tc)), Some((by, bc))) if by > ty => {
                        let t = ((yy - ty) as f32) / ((by - ty) as f32);
                        [
                            tc[0] + (bc[0] - tc[0]) * t,
                            tc[1] + (bc[1] - tc[1]) * t,
                            tc[2] + (bc[2] - tc[2]) * t,
                        ]
                    }
                    (Some((_, tc)), _) => tc,
                    (_, Some((_, bc))) => bc,
                    _ => row_init[q],
                };
                let rc = row_init[q];
                fr[q] = 0.5 * (rc[0] + col_c[0]);
                fg[q] = 0.5 * (rc[1] + col_c[1]);
                fb[q] = 0.5 * (rc[2] + col_c[2]);
            }
        }
    }

    // Relaksasi Gauss-Seidel SOR (Successive Over-Relaxation) dengan kondisi batas Dirichlet/Neumann
    let iters = max_iters.unwrap_or(110).clamp(12, 320);
    let omega: f32 = 1.72;

    for iter in 0..iters {
        if (iter & 15) == 0 {
            check_cancel(cancel)?;
        }
        let mut max_delta = 0.0f32;
        for &p in &todo_indices {
            let x = p % w;
            let y = p / w;

            let mut sr = 0.0f32;
            let mut sg = 0.0f32;
            let mut sb = 0.0f32;
            let mut cnt = 0.0f32;

            if x > 0 {
                let nb = p - 1;
                if !insulate_frame || todo[nb] != 0 || frame[nb] == 0 {
                    sr += fr[nb];
                    sg += fg[nb];
                    sb += fb[nb];
                    cnt += 1.0;
                }
            }
            if x + 1 < w {
                let nb = p + 1;
                if !insulate_frame || todo[nb] != 0 || frame[nb] == 0 {
                    sr += fr[nb];
                    sg += fg[nb];
                    sb += fb[nb];
                    cnt += 1.0;
                }
            }
            if y > 0 {
                let nb = p - w;
                if !insulate_frame || todo[nb] != 0 || frame[nb] == 0 {
                    sr += fr[nb];
                    sg += fg[nb];
                    sb += fb[nb];
                    cnt += 1.0;
                }
            }
            if y + 1 < h {
                let nb = p + w;
                if !insulate_frame || todo[nb] != 0 || frame[nb] == 0 {
                    sr += fr[nb];
                    sg += fg[nb];
                    sb += fb[nb];
                    cnt += 1.0;
                }
            }

            if cnt > 0.0 {
                let inv = 1.0 / cnt;
                let nr = fr[p] + omega * (sr * inv - fr[p]);
                let ng = fg[p] + omega * (sg * inv - fg[p]);
                let nb_v = fb[p] + omega * (sb * inv - fb[p]);
                let d = (nr - fr[p]).abs().max((ng - fg[p]).abs()).max((nb_v - fb[p]).abs());
                if d > max_delta {
                    max_delta = d;
                }
                fr[p] = nr.clamp(0.0, 255.0);
                fg[p] = ng.clamp(0.0, 255.0);
                fb[p] = nb_v.clamp(0.0, 255.0);
            }
        }
        if iter >= 12 && max_delta < 0.06 {
            break;
        }
    }

    check_cancel(cancel)?;
    // Tulis balik eksklusif ke piksel todo == 1 (0 perubahan di luar mask & pada frame!)
    for &p in &todo_indices {
        let k = p * 4;
        roi_rgba[k] = f32_to_u8_clamped(fr[p]);
        roi_rgba[k + 1] = f32_to_u8_clamped(fg[p]);
        roi_rgba[k + 2] = f32_to_u8_clamped(fb[p]);
    }

    Ok(todo_indices.len())
}

// ---------------------------------------------------------------------------------------------
// 4. Auto Ink Adaptif Lokal + Morfologi Masker (`dilate_mask` / `erode_mask`)
// ---------------------------------------------------------------------------------------------

/// Morfologi pelebaran mask biner/alpha (`radius` 1..=4 px) memakai kernel cakram Euclidean halus.
pub fn dilate_mask(mask: &[u8], w: u32, h: u32, radius: u32) -> Result<Vec<u8>, EngineError> {
    if w == 0 || h == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    let wu = w as usize;
    let hu = h as usize;
    let n = wu.checked_mul(hu).ok_or(EngineError::InvalidDimensions)?;
    if n > MAX_REPAIR_ROI_PIXELS {
        return Err(EngineError::RoiTooLarge);
    }
    if mask.len() != n {
        return Err(EngineError::BufferLengthMismatch);
    }
    let r = radius.clamp(0, 8) as isize;
    if r == 0 {
        return Ok(mask.to_vec());
    }
    let r2 = r * r + 1;
    let mut out = vec![0u8; n];
    for y in 0..hu {
        for x in 0..wu {
            let mut best = 0u8;
            let dy_min = -(y as isize).min(r);
            let dy_max = ((hu - 1 - y) as isize).min(r);
            let dx_min = -(x as isize).min(r);
            let dx_max = ((wu - 1 - x) as isize).min(r);
            for dy in dy_min..=dy_max {
                for dx in dx_min..=dx_max {
                    if dx * dx + dy * dy <= r2 {
                        let q = ((y as isize + dy) as usize) * wu + ((x as isize + dx) as usize);
                        let v = mask[q];
                        if v > best {
                            best = v;
                            if best == 255 {
                                break;
                            }
                        }
                    }
                }
                if best == 255 {
                    break;
                }
            }
            out[y * wu + x] = best;
        }
    }
    Ok(out)
}

/// Morfologi penyempitan mask biner/alpha (`radius` 1..=4 px) memakai kernel cakram Euclidean.
pub fn erode_mask(mask: &[u8], w: u32, h: u32, radius: u32) -> Result<Vec<u8>, EngineError> {
    if w == 0 || h == 0 {
        return Err(EngineError::InvalidDimensions);
    }
    let wu = w as usize;
    let hu = h as usize;
    let n = wu.checked_mul(hu).ok_or(EngineError::InvalidDimensions)?;
    if n > MAX_REPAIR_ROI_PIXELS {
        return Err(EngineError::RoiTooLarge);
    }
    if mask.len() != n {
        return Err(EngineError::BufferLengthMismatch);
    }
    let r = radius.clamp(0, 8) as isize;
    if r == 0 {
        return Ok(mask.to_vec());
    }
    let r2 = r * r + 1;
    let mut out = vec![0u8; n];
    for y in 0..hu {
        for x in 0..wu {
            // Piksel di tepi ROI yang terpotong batas dianggap memiliki luar 0 jika menyentuh luar?
            // Tidak: kita hanya mengecek tetangga valid di dalam batas ROI agar aman di tepi gambar!
            let mut min_v = 255u8;
            let dy_min = -(y as isize).min(r);
            let dy_max = ((hu - 1 - y) as isize).min(r);
            let dx_min = -(x as isize).min(r);
            let dx_max = ((wu - 1 - x) as isize).min(r);
            for dy in dy_min..=dy_max {
                for dx in dx_min..=dx_max {
                    if dx * dx + dy * dy <= r2 {
                        let q = ((y as isize + dy) as usize) * wu + ((x as isize + dx) as usize);
                        let v = mask[q];
                        if v < min_v {
                            min_v = v;
                            if min_v == 0 {
                                break;
                            }
                        }
                    }
                }
                if min_v == 0 {
                    break;
                }
            }
            out[y * wu + x] = min_v;
        }
    }
    Ok(out)
}

/// Terapkan morfologi (`delta_px`: positif = `dilate`, negatif = `erode`) in-place pada buffer
/// mask `Straight RGBA8` (`#FF345E`), mengembalikan jumlah piksel aktif (`alpha > 60`).
pub fn morph_mask_rgba_in_place(
    mask_rgba: &mut [u8],
    w: u32,
    h: u32,
    delta_px: i32,
) -> Result<usize, EngineError> {
    let n = validate_rgba_buffer(mask_rgba.len(), w, h, Some(MAX_REPAIR_ROI_PIXELS))?;
    let mut alpha = vec![0u8; n];
    for i in 0..n {
        alpha[i] = mask_rgba[i * 4 + 3];
    }
    let morphed = if delta_px > 0 {
        dilate_mask(&alpha, w, h, delta_px.unsigned_abs().min(4))?
    } else if delta_px < 0 {
        erode_mask(&alpha, w, h, delta_px.unsigned_abs().min(4))?
    } else {
        alpha
    };

    let mut active = 0usize;
    for (i, &a) in morphed.iter().enumerate() {
        let k = i * 4;
        if a > 60 {
            mask_rgba[k] = MASK_MARK_RGBA[0];
            mask_rgba[k + 1] = MASK_MARK_RGBA[1];
            mask_rgba[k + 2] = MASK_MARK_RGBA[2];
            mask_rgba[k + 3] = a.max(MASK_MARK_RGBA[3]);
            active += 1;
        } else {
            mask_rgba[k] = 0;
            mask_rgba[k + 1] = 0;
            mask_rgba[k + 2] = 0;
            mask_rgba[k + 3] = 0;
        }
    }
    Ok(active)
}

/// Ekstraksi `Auto Ink` adaptif lokal menggunakan estimasi latar 2-tahap berbasis Integral Image
/// (jendela default `~25x25` px / radius `12` px) sehingga akurat di atas panel kaca transparan
/// bergradasi dan tetap mengangkat tepi *anti-aliasing* huruf.
///
/// Jika `selection_mask_rgba` diberikan dan memiliki minimal 1 piksel aktif (`alpha > 60`),
/// pencarian tinta dibatasi hanya di dalam area seleksi tersebut.
pub fn extract_auto_ink_adaptive(
    roi_rgba: &[u8],
    selection_mask_rgba: Option<&[u8]>,
    roi_w: u32,
    roi_h: u32,
    window_radius: u32,
    contrast_threshold: f32,
    protect_frame: bool,
    out_mask_rgba: &mut [u8],
    cancel: Option<&AtomicBool>,
) -> Result<usize, EngineError> {
    check_cancel(cancel)?;
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_REPAIR_ROI_PIXELS))?;
    if out_mask_rgba.len() != roi_rgba.len() {
        return Err(EngineError::BufferLengthMismatch);
    }
    if let Some(sel) = selection_mask_rgba {
        if sel.len() != roi_rgba.len() {
            return Err(EngineError::BufferLengthMismatch);
        }
    }

    let w = roi_w as usize;
    let h = roi_h as usize;
    let radius = (window_radius.clamp(6, 28)) as usize;
    let thresh = contrast_threshold.clamp(8.0, 140.0);

    // Cek apakah selection_mask_rgba memiliki area aktif
    let mut scope = vec![1u8; n];
    if let Some(sel) = selection_mask_rgba {
        let mut any = false;
        for i in 0..n {
            if sel[i * 4 + 3] > 60 {
                any = true;
                break;
            }
        }
        if any {
            for i in 0..n {
                scope[i] = if sel[i * 4 + 3] > 60 { 1 } else { 0 };
            }
        }
    }

    let frame = if protect_frame {
        detect_frame_pixels(roi_rgba, Some(&scope), w, h)
    } else {
        vec![0u8; n]
    };

    // Tahap 1: estimasi latar lokal kasar via box filter O(1)
    let sat1 = IntegralRgb::build(roi_rgba, w, h, if protect_frame { Some(&frame) } else { None });
    let mut rough_outlier = vec![0u8; n];
    for y in 0..h {
        if (y & 31) == 0 {
            check_cancel(cancel)?;
        }
        for x in 0..w {
            let p = y * w + x;
            if frame[p] != 0 {
                rough_outlier[p] = 1;
                continue;
            }
            if let Some(bg) = sat1.box_mean(x, y, radius) {
                let k = p * 4;
                let dr = (roi_rgba[k] as f32 - bg[0]).abs();
                let dg = (roi_rgba[k + 1] as f32 - bg[1]).abs();
                let db = (roi_rgba[k + 2] as f32 - bg[2]).abs();
                let dl = (luminance_bt601(roi_rgba[k], roi_rgba[k + 1], roi_rgba[k + 2])
                    - (0.299 * bg[0] + 0.587 * bg[1] + 0.114 * bg[2]))
                    .abs();
                if dl >= thresh * 0.85 || dr.max(dg).max(db) >= thresh * 1.15 {
                    rough_outlier[p] = 1;
                }
            }
        }
    }

    check_cancel(cancel)?;
    // Tahap 2: estimasi latar lokal bersih (mengecualikan piksel teks kasar agar rata-rata kaca tidak bias)
    let sat2 = IntegralRgb::build(roi_rgba, w, h, Some(&rough_outlier));
    let mut core_ink = vec![0u8; n];
    let mut soft_diff = vec![0.0f32; n];

    for y in 0..h {
        if (y & 31) == 0 {
            check_cancel(cancel)?;
        }
        for x in 0..w {
            let p = y * w + x;
            if scope[p] == 0 || frame[p] != 0 {
                continue;
            }
            let bg = sat2
                .box_mean(x, y, radius)
                .or_else(|| sat1.box_mean(x, y, radius))
                .unwrap_or([128.0, 128.0, 128.0]);

            let k = p * 4;
            let px_rgb = [roi_rgba[k], roi_rgba[k + 1], roi_rgba[k + 2]];
            let bg_rgb = [
                f32_to_u8_clamped(bg[0]),
                f32_to_u8_clamped(bg[1]),
                f32_to_u8_clamped(bg[2]),
            ];
            let dl = (luminance_bt601(px_rgb[0], px_rgb[1], px_rgb[2])
                - (0.299 * bg[0] + 0.587 * bg[1] + 0.114 * bg[2]))
                .abs();
            let d_perc = perceptual_color_distance(rgb_to_oklab(px_rgb), rgb_to_oklab(bg_rgb)) * 255.0;
            let score = dl.max(d_perc * 0.82);
            soft_diff[p] = score;
            if score >= thresh {
                core_ink[p] = 1;
            }
        }
    }

    // Angkat anti-aliasing / halo tipis 1 px di sekeliling piksel tinta inti
    let halo_thresh = thresh * 0.36;
    let mut final_mask = core_ink.clone();
    for y in 0..h {
        for x in 0..w {
            let p = y * w + x;
            if final_mask[p] != 0 || scope[p] == 0 || frame[p] != 0 || soft_diff[p] < halo_thresh {
                continue;
            }
            let mut touches_core = false;
            let y0 = y.saturating_sub(1);
            let y1 = (y + 1).min(h - 1);
            let x0 = x.saturating_sub(1);
            let x1 = (x + 1).min(w - 1);
            for yy in y0..=y1 {
                for xx in x0..=x1 {
                    if core_ink[yy * w + xx] != 0 {
                        touches_core = true;
                        break;
                    }
                }
                if touches_core {
                    break;
                }
            }
            if touches_core {
                final_mask[p] = 1;
            }
        }
    }

    out_mask_rgba.fill(0);
    let mut count = 0usize;
    for (p, &m) in final_mask.iter().enumerate() {
        if m != 0 {
            let k = p * 4;
            out_mask_rgba[k] = MASK_MARK_RGBA[0];
            out_mask_rgba[k + 1] = MASK_MARK_RGBA[1];
            out_mask_rgba[k + 2] = MASK_MARK_RGBA[2];
            out_mask_rgba[k + 3] = MASK_MARK_RGBA[3];
            count += 1;
        }
    }
    Ok(count)
}

// ---------------------------------------------------------------------------------------------
// 5. Color-Keyed Removal (`extract_color_key_mask`)
// ---------------------------------------------------------------------------------------------

/// Menyeleksi piksel di dalam ROI berdasarkan kedekatan warna perseptual (OKLab) terhadap
/// `seed_rgb` dengan toleransi `0.0..=1.0`, ekspansi tipis 1 px untuk mengangkat *anti-aliasing*
/// huruf (`expand_aa`), pelembutan pinggir `edge_feather` (`0..=2` px), dan proteksi bingkai.
#[allow(clippy::too_many_arguments)]
pub fn extract_color_key_mask(
    roi_rgba: &[u8],
    selection_mask_rgba: Option<&[u8]>,
    roi_w: u32,
    roi_h: u32,
    seed_rgb: [u8; 3],
    tolerance: f32,
    edge_feather: u8,
    expand_aa: bool,
    protect_frame: bool,
    out_mask_rgba: &mut [u8],
    cancel: Option<&AtomicBool>,
) -> Result<usize, EngineError> {
    check_cancel(cancel)?;
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_REPAIR_ROI_PIXELS))?;
    if out_mask_rgba.len() != roi_rgba.len() {
        return Err(EngineError::BufferLengthMismatch);
    }
    if let Some(sel) = selection_mask_rgba {
        if sel.len() != roi_rgba.len() {
            return Err(EngineError::BufferLengthMismatch);
        }
    }

    let w = roi_w as usize;
    let h = roi_h as usize;
    let tol = tolerance.clamp(0.01, 1.0);
    let seed_lab = rgb_to_oklab(seed_rgb);

    let mut scope = vec![1u8; n];
    if let Some(sel) = selection_mask_rgba {
        let any = (0..n).any(|i| sel[i * 4 + 3] > 60);
        if any {
            for i in 0..n {
                scope[i] = if sel[i * 4 + 3] > 60 { 1 } else { 0 };
            }
        }
    }

    let frame = if protect_frame {
        detect_frame_pixels(roi_rgba, Some(&scope), w, h)
    } else {
        vec![0u8; n]
    };

    let mut dists = vec![f32::INFINITY; n];
    let mut core = vec![0u8; n];

    for y in 0..h {
        if (y & 31) == 0 {
            check_cancel(cancel)?;
        }
        for x in 0..w {
            let p = y * w + x;
            if scope[p] == 0 || frame[p] != 0 {
                continue;
            }
            let k = p * 4;
            let lab = rgb_to_oklab([roi_rgba[k], roi_rgba[k + 1], roi_rgba[k + 2]]);
            let d = perceptual_color_distance(seed_lab, lab);
            dists[p] = d;
            if d <= tol {
                core[p] = 1;
            }
        }
    }

    let mut alpha = vec![0u8; n];
    for p in 0..n {
        if core[p] != 0 {
            alpha[p] = 255;
        }
    }

    // Ekspansi 1 px tipis untuk mengangkat tepian anti-aliasing huruf
    if expand_aa {
        let aa_limit = (tol * 1.65 + 0.055).min(1.15);
        for y in 0..h {
            for x in 0..w {
                let p = y * w + x;
                if alpha[p] != 0 || scope[p] == 0 || frame[p] != 0 || dists[p] > aa_limit {
                    continue;
                }
                let mut adj = false;
                for yy in y.saturating_sub(1)..=(y + 1).min(h - 1) {
                    for xx in x.saturating_sub(1)..=(x + 1).min(w - 1) {
                        if core[yy * w + xx] != 0 {
                            adj = true;
                            break;
                        }
                    }
                    if adj {
                        break;
                    }
                }
                if adj {
                    alpha[p] = 210;
                }
            }
        }
    }

    // Edge feather opsional (1..=2 px) di batas luar seleksi
    let feather = edge_feather.min(2);
    if feather > 0 {
        let prev = alpha.clone();
        for r in 1..=feather {
            let expanded = dilate_mask(&prev, roi_w, roi_h, r as u32)?;
            let ring_alpha: u8 = if r == 1 { 150 } else { 105 };
            for p in 0..n {
                if alpha[p] == 0 && expanded[p] > 0 && scope[p] != 0 && frame[p] == 0 {
                    alpha[p] = ring_alpha;
                }
            }
        }
    }

    out_mask_rgba.fill(0);
    let mut selected = 0usize;
    for (p, &a) in alpha.iter().enumerate() {
        if a > 60 {
            let k = p * 4;
            out_mask_rgba[k] = MASK_MARK_RGBA[0];
            out_mask_rgba[k + 1] = MASK_MARK_RGBA[1];
            out_mask_rgba[k + 2] = MASK_MARK_RGBA[2];
            out_mask_rgba[k + 3] = a;
            selected += 1;
        }
    }
    Ok(selected)
}

// ---------------------------------------------------------------------------------------------
// 5b. Detektor `Teks Outline` (Huruf Terang Ber-Outline Gelap pada Panel Sistem / Judul Skill)
// ---------------------------------------------------------------------------------------------

/// Mendeteksi teks terang/putih yang dikelilingi *outline* gelap di dalam ROI (mis. teks pada
/// panel sistem transparan atau judul skill di atas ilustrasi).
///
/// - Mencari piksel inti terang (`luma >= bright_thresh`, saturasi rendah/sedang) yang berada
///   dalam jarak `1..6 px` dari piksel outline gelap (`luma <= dark_thresh`).
/// - Menggabungkan piksel outline gelap yang menempel (`1..5 px`) dengan komponen inti terang,
///   serta piksel transisi AA tipis di antaranya.
/// - Mengecualikan segmen garis lurus bingkai panel (`detect_frame_pixels`) bila `protect_frame`.
/// - Membersihkan *noise* komponen kecil (< 8 px) dan menerapkan ekspansi tipis `expand_px` (0..=3).
#[allow(clippy::too_many_arguments)]
pub fn extract_outlined_text_mask(
    roi_rgba: &[u8],
    selection_mask_rgba: Option<&[u8]>,
    roi_w: u32,
    roi_h: u32,
    bright_thresh: u8,
    dark_thresh: u8,
    expand_px: u8,
    protect_frame: bool,
    out_mask_rgba: &mut [u8],
    cancel: Option<&AtomicBool>,
) -> Result<usize, EngineError> {
    check_cancel(cancel)?;
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_REPAIR_ROI_PIXELS))?;
    if out_mask_rgba.len() != roi_rgba.len() {
        return Err(EngineError::BufferLengthMismatch);
    }
    if let Some(sel) = selection_mask_rgba {
        if sel.len() != roi_rgba.len() {
            return Err(EngineError::BufferLengthMismatch);
        }
    }

    let w = roi_w as usize;
    let h = roi_h as usize;
    let b_thresh = bright_thresh.max(120) as f32;
    let d_thresh = dark_thresh.min(160) as f32;

    let mut scope = vec![1u8; n];
    let mut scope_count = n;
    if let Some(sel) = selection_mask_rgba {
        let any = (0..n).any(|i| sel[i * 4 + 3] > 60);
        if any {
            scope_count = 0;
            for i in 0..n {
                if sel[i * 4 + 3] > 60 {
                    scope[i] = 1;
                    scope_count += 1;
                } else {
                    scope[i] = 0;
                }
            }
        }
    }

    let frame = if protect_frame {
        detect_frame_pixels(roi_rgba, Some(&scope), w, h)
    } else {
        vec![0u8; n]
    };

    let mut is_bright = vec![0u8; n];
    let mut is_dark = vec![0u8; n];
    for y in 0..h {
        if (y & 31) == 0 {
            check_cancel(cancel)?;
        }
        for x in 0..w {
            let p = y * w + x;
            if scope[p] == 0 || frame[p] != 0 {
                continue;
            }
            let k = p * 4;
            let r = roi_rgba[k];
            let g = roi_rgba[k + 1];
            let b = roi_rgba[k + 2];
            let luma = 0.299 * (r as f32) + 0.587 * (g as f32) + 0.114 * (b as f32);
            let max_c = r.max(g).max(b);
            let min_c = r.min(g).min(b);
            let chroma = max_c - min_c;
            let sat = if max_c > 0 {
                (chroma as f32) / (max_c as f32)
            } else {
                0.0
            };

            // Inti huruf putih/terang bersaturasi rendah/sedang (menghindari sinar warna pekat).
            if luma >= b_thresh && (sat <= 0.42 || chroma <= 78) {
                is_bright[p] = 1;
            } else if luma <= d_thresh {
                is_dark[p] = 1;
            }
        }
    }

    // 1. Cari inti terang yang dekat (1..6 px) dengan piksel outline gelap.
    check_cancel(cancel)?;
    let near_dark = dilate_mask(&is_dark, roi_w, roi_h, 6)?;

    // Validasi per komponen terang agar bagian tengah stroke huruf tebal tetap terangkat,
    // sambil menolak blok putih raksasa (> 35% area scope).
    let max_bright_comp = ((scope_count as f32) * 0.35).max(400.0) as usize;
    let mut valid_bright = vec![0u8; n];
    let mut visited = vec![0u8; n];
    let mut queue = Vec::with_capacity(256);
    let mut comp = Vec::with_capacity(256);

    for start in 0..n {
        if is_bright[start] == 0 || visited[start] != 0 {
            continue;
        }
        queue.clear();
        comp.clear();
        visited[start] = 1;
        queue.push(start);
        let mut near_hits = 0usize;
        let mut head = 0usize;
        while head < queue.len() {
            let p = queue[head];
            head += 1;
            comp.push(p);
            if near_dark[p] != 0 {
                near_hits += 1;
            }
            let x = p % w;
            let y = p / w;
            for yy in y.saturating_sub(1)..=(y + 1).min(h - 1) {
                for xx in x.saturating_sub(1)..=(x + 1).min(w - 1) {
                    let q = yy * w + xx;
                    if is_bright[q] != 0 && visited[q] == 0 {
                        visited[q] = 1;
                        queue.push(q);
                    }
                }
            }
        }
        if near_hits > 0 && comp.len() <= max_bright_comp {
            for &p in &comp {
                valid_bright[p] = 1;
            }
        }
    }

    // 2. Gabungkan piksel outline gelap yang menempel langsung (1..5 px) dengan inti terang.
    check_cancel(cancel)?;
    let near_bright = dilate_mask(&valid_bright, roi_w, roi_h, 5)?;
    let mut attached_dark = vec![0u8; n];
    for p in 0..n {
        if is_dark[p] != 0 && near_bright[p] != 0 {
            attached_dark[p] = 1;
        }
    }

    // Gabungkan inti terang + outline gelap + piksel transisi AA 1 px di antara keduanya.
    let mut combined = vec![0u8; n];
    for p in 0..n {
        if valid_bright[p] != 0 || attached_dark[p] != 0 {
            combined[p] = 1;
        }
    }
    for y in 0..h {
        for x in 0..w {
            let p = y * w + x;
            if combined[p] != 0 || scope[p] == 0 || frame[p] != 0 {
                continue;
            }
            let mut has_b = false;
            let mut has_d = false;
            for yy in y.saturating_sub(1)..=(y + 1).min(h - 1) {
                for xx in x.saturating_sub(1)..=(x + 1).min(w - 1) {
                    let q = yy * w + xx;
                    if valid_bright[q] != 0 {
                        has_b = true;
                    }
                    if attached_dark[q] != 0 {
                        has_d = true;
                    }
                }
            }
            if has_b && has_d {
                combined[p] = 1;
            }
        }
    }

    // 3. Bersihkan noise komponen kecil (< 8 px).
    check_cancel(cancel)?;
    visited.fill(0);
    let mut cleaned = vec![0u8; n];
    for start in 0..n {
        if combined[start] == 0 || visited[start] != 0 {
            continue;
        }
        queue.clear();
        comp.clear();
        visited[start] = 1;
        queue.push(start);
        let mut head = 0usize;
        while head < queue.len() {
            let p = queue[head];
            head += 1;
            comp.push(p);
            let x = p % w;
            let y = p / w;
            for yy in y.saturating_sub(1)..=(y + 1).min(h - 1) {
                for xx in x.saturating_sub(1)..=(x + 1).min(w - 1) {
                    let q = yy * w + xx;
                    if combined[q] != 0 && visited[q] == 0 {
                        visited[q] = 1;
                        queue.push(q);
                    }
                }
            }
        }
        if comp.len() >= 8 {
            for &p in &comp {
                cleaned[p] = 1;
            }
        }
    }

    // 4. Ekspansi tipis opsional (`expand_px` default 1) untuk mengangkat anti-aliasing.
    let exp = expand_px.min(3);
    let final_mask = if exp > 0 {
        dilate_mask(&cleaned, roi_w, roi_h, exp as u32)?
    } else {
        cleaned.clone()
    };

    out_mask_rgba.fill(0);
    let mut selected = 0usize;
    for p in 0..n {
        if final_mask[p] != 0 && scope[p] != 0 && frame[p] == 0 {
            let k = p * 4;
            out_mask_rgba[k] = MASK_MARK_RGBA[0];
            out_mask_rgba[k + 1] = MASK_MARK_RGBA[1];
            out_mask_rgba[k + 2] = MASK_MARK_RGBA[2];
            out_mask_rgba[k + 3] = if cleaned[p] != 0 { 255 } else { 205 };
            selected += 1;
        }
    }
    Ok(selected)
}

// ---------------------------------------------------------------------------------------------
// 6. Multi-Scale + Local Search Radius + Directional Inpaint (`smart_repair_advanced`)
// ---------------------------------------------------------------------------------------------

/// Downsample 2x kotak rata-rata untuk piksel valid (`todo == 0`), atau rata-rata semua piksel jika semua `todo`.
fn downsample_2x(rgba: &[u8], todo: &[u8], w: usize, h: usize) -> (Vec<u8>, Vec<u8>, usize, usize) {
    let cw = (w / 2).max(1);
    let ch = (h / 2).max(1);
    let mut c_rgba = vec![0u8; cw * ch * 4];
    let mut c_todo = vec![0u8; cw * ch];

    for cy in 0..ch {
        for cx in 0..cw {
            let x0 = (cx * 2).min(w - 1);
            let y0 = (cy * 2).min(h - 1);
            let x1 = (x0 + 1).min(w - 1);
            let y1 = (y0 + 1).min(h - 1);
            let pts = [y0 * w + x0, y0 * w + x1, y1 * w + x0, y1 * w + x1];

            let mut vr = 0u32;
            let mut vg = 0u32;
            let mut vb = 0u32;
            let mut va = 0u32;
            let mut vcnt = 0u32;

            let mut ar = 0u32;
            let mut ag = 0u32;
            let mut ab = 0u32;
            let mut aa = 0u32;

            for &p in &pts {
                let k = p * 4;
                ar += rgba[k] as u32;
                ag += rgba[k + 1] as u32;
                ab += rgba[k + 2] as u32;
                aa += rgba[k + 3] as u32;
                if todo[p] == 0 {
                    vr += rgba[k] as u32;
                    vg += rgba[k + 1] as u32;
                    vb += rgba[k + 2] as u32;
                    va += rgba[k + 3] as u32;
                    vcnt += 1;
                }
            }

            let dst = (cy * cw + cx) * 4;
            if vcnt >= 2 {
                c_rgba[dst] = (vr / vcnt) as u8;
                c_rgba[dst + 1] = (vg / vcnt) as u8;
                c_rgba[dst + 2] = (vb / vcnt) as u8;
                c_rgba[dst + 3] = (va / vcnt) as u8;
                c_todo[cy * cw + cx] = 0;
            } else {
                c_rgba[dst] = (ar / 4) as u8;
                c_rgba[dst + 1] = (ag / 4) as u8;
                c_rgba[dst + 2] = (ab / 4) as u8;
                c_rgba[dst + 3] = (aa / 4) as u8;
                c_todo[cy * cw + cx] = 1;
            }
        }
    }
    (c_rgba, c_todo, cw, ch)
}

/// Upsample bilinear dari level kasar `(cw, ch)` ke piksel `todo == 1` pada level halus `(fw, fh)`.
fn upsample_into_todo(
    coarse_rgba: &[u8],
    cw: usize,
    ch: usize,
    fine_rgba: &mut [u8],
    fine_todo: &[u8],
    fw: usize,
    fh: usize,
) {
    let sx = (cw as f32) / (fw.max(1) as f32);
    let sy = (ch as f32) / (fh.max(1) as f32);
    for fy in 0..fh {
        let gy = ((fy as f32 + 0.5) * sy - 0.5).clamp(0.0, (ch.saturating_sub(1)) as f32);
        let y0 = (gy.floor() as usize).min(ch - 1);
        let y1 = (y0 + 1).min(ch - 1);
        let wy = gy - (y0 as f32);
        for fx in 0..fw {
            let p = fy * fw + fx;
            if fine_todo[p] == 0 {
                continue;
            }
            let gx = ((fx as f32 + 0.5) * sx - 0.5).clamp(0.0, (cw.saturating_sub(1)) as f32);
            let x0 = (gx.floor() as usize).min(cw - 1);
            let x1 = (x0 + 1).min(cw - 1);
            let wx = gx - (x0 as f32);

            let c00 = (y0 * cw + x0) * 4;
            let c10 = (y0 * cw + x1) * 4;
            let c01 = (y1 * cw + x0) * 4;
            let c11 = (y1 * cw + x1) * 4;
            let dst = p * 4;
            for ch_i in 0..3 {
                let top = (coarse_rgba[c00 + ch_i] as f32) * (1.0 - wx)
                    + (coarse_rgba[c10 + ch_i] as f32) * wx;
                let bot = (coarse_rgba[c01 + ch_i] as f32) * (1.0 - wx)
                    + (coarse_rgba[c11 + ch_i] as f32) * wx;
                fine_rgba[dst + ch_i] = f32_to_u8_clamped(top * (1.0 - wy) + bot * wy);
            }
        }
    }
}

/// Propagasi garis/tekstur terarah di satu level skala dengan radius pencarian lokal terbatas
/// (`search_radius`) dan bias arah (`dir_vec = Option<(cos, sin)>`).
fn solve_single_scale_directional(
    rgba: &mut [u8],
    todo: &[u8],
    w: usize,
    h: usize,
    search_radius: usize,
    dir_vec: Option<(f32, f32)>,
    seed_from_smooth: bool,
    cancel: Option<&AtomicBool>,
) -> Result<(), EngineError> {
    let n = w * h;
    if todo.iter().all(|&t| t == 0) || todo.iter().all(|&t| t != 0) {
        return Ok(());
    }

    if seed_from_smooth {
        let _ = clean_gradient_panel_with_binary_mask(
            rgba,
            todo,
            w as u32,
            h as u32,
            false,
            Some(64),
            cancel,
        )?;
    }

    // Jika sudut arah diberikan, lakukan ray-bridging sepanjang vektor `(ux, uy)` terlebih dahulu
    // agar speedlines / efek searah menyambung lurus melintasi lubang teks!
    if let Some((ux, uy)) = dir_vec {
        let max_ray = (search_radius * 2).clamp(16, w.max(h));
        for y in 0..h {
            if (y & 31) == 0 {
                check_cancel(cancel)?;
            }
            for x in 0..w {
                let p = y * w + x;
                if todo[p] == 0 {
                    continue;
                }
                // Telusuri maju (+u) dan mundur (-u) hingga menemukan piksel valid di luar todo
                let mut fwd: Option<(usize, f32)> = None;
                let mut bwd: Option<(usize, f32)> = None;

                for step in 1..=max_ray {
                    let fx = (x as f32 + ux * (step as f32)).round() as isize;
                    let fy = (y as f32 + uy * (step as f32)).round() as isize;
                    if fx < 0 || fy < 0 || fx >= w as isize || fy >= h as isize {
                        break;
                    }
                    let fp = (fy as usize) * w + (fx as usize);
                    if todo[fp] == 0 {
                        fwd = Some((fp, step as f32));
                        break;
                    }
                }
                for step in 1..=max_ray {
                    let bx = (x as f32 - ux * (step as f32)).round() as isize;
                    let by = (y as f32 - uy * (step as f32)).round() as isize;
                    if bx < 0 || by < 0 || bx >= w as isize || by >= h as isize {
                        break;
                    }
                    let bp = (by as usize) * w + (bx as usize);
                    if todo[bp] == 0 {
                        bwd = Some((bp, step as f32));
                        break;
                    }
                }

                let dst = p * 4;
                match (bwd, fwd) {
                    (Some((bp, db)), Some((fp, df))) => {
                        let t = db / (db + df).max(1.0);
                        // Blend 82% ray directional + 18% guide halus agar bebas artefak aliasing tangga
                        for c in 0..3 {
                            let ray_v = (rgba[bp * 4 + c] as f32) * (1.0 - t)
                                + (rgba[fp * 4 + c] as f32) * t;
                            let cur_v = rgba[dst + c] as f32;
                            rgba[dst + c] = f32_to_u8_clamped(ray_v * 0.82 + cur_v * 0.18);
                        }
                    }
                    (Some((bp, db)), None) if db <= (search_radius as f32) => {
                        let w_ray = (1.0 - db / ((search_radius + 1) as f32)) * 0.65;
                        for c in 0..3 {
                            let v = (rgba[bp * 4 + c] as f32) * w_ray
                                + (rgba[dst + c] as f32) * (1.0 - w_ray);
                            rgba[dst + c] = f32_to_u8_clamped(v);
                        }
                    }
                    (None, Some((fp, df))) if df <= (search_radius as f32) => {
                        let w_ray = (1.0 - df / ((search_radius + 1) as f32)) * 0.65;
                        for c in 0..3 {
                            let v = (rgba[fp * 4 + c] as f32) * w_ray
                                + (rgba[dst + c] as f32) * (1.0 - w_ray);
                            rgba[dst + c] = f32_to_u8_clamped(v);
                        }
                    }
                    _ => {}
                }
            }
        }
    }

    // Urutan pengisian wavefront dari tepi luar masuk ke dalam (onion-peel BFS)
    let mut dist = vec![u16::MAX; n];
    let mut order = Vec::new();
    let mut frontier = Vec::new();

    for y in 0..h {
        for x in 0..w {
            let p = y * w + x;
            if todo[p] == 0 {
                dist[p] = 0;
                continue;
            }
            let touches_valid = (x > 0 && todo[p - 1] == 0)
                || (x + 1 < w && todo[p + 1] == 0)
                || (y > 0 && todo[p - w] == 0)
                || (y + 1 < h && todo[p + w] == 0);
            if touches_valid {
                dist[p] = 1;
                frontier.push(p);
            }
        }
    }

    let mut head = 0usize;
    while head < frontier.len() {
        let p = frontier[head];
        head += 1;
        order.push(p);
        let d_next = dist[p].saturating_add(1);
        let x = p % w;
        let y = p / w;
        if x > 0 && dist[p - 1] == u16::MAX {
            dist[p - 1] = d_next;
            frontier.push(p - 1);
        }
        if x + 1 < w && dist[p + 1] == u16::MAX {
            dist[p + 1] = d_next;
            frontier.push(p + 1);
        }
        if y > 0 && dist[p - w] == u16::MAX {
            dist[p - w] = d_next;
            frontier.push(p - w);
        }
        if y + 1 < h && dist[p + w] == u16::MAX {
            dist[p + w] = d_next;
            frontier.push(p + w);
        }
    }

    if order.is_empty() || w < 5 || h < 5 {
        return Ok(());
    }

    // Pencocokan patch 5x5 dalam radius lokal `search_radius` (mencegah mengambil mata/wajah jauh!)
    let rad = search_radius.clamp(6, 96);
    let step = (rad / 7).clamp(1, 5);
    let tap_offsets: [(isize, isize); 9] = [
        (-2, -2),
        (0, -2),
        (2, -2),
        (-2, 0),
        (0, 0),
        (2, 0),
        (-2, 2),
        (0, 2),
        (2, 2),
    ];

    let mut next_rgb = vec![0u8; order.len() * 3];
    for (idx, &p) in order.iter().enumerate() {
        if (idx & 255) == 0 {
            check_cancel(cancel)?;
        }
        let px = (p % w) as isize;
        let py = (p / w) as isize;

        let dy0 = (-(rad as isize)).max(2 - py);
        let dy1 = (rad as isize).min((h as isize - 3) - py);
        let dx0 = (-(rad as isize)).max(2 - px);
        let dx1 = (rad as isize).min((w as isize - 3) - px);

        let mut best_cost = f32::INFINITY;
        let mut best_q: Option<usize> = None;

        let mut dy = dy0;
        while dy <= dy1 {
            let mut dx = dx0;
            while dx <= dx1 {
                let qx = (px + dx) as usize;
                let qy = (py + dy) as usize;
                let q = qy * w + qx;
                // Hanya ambil patch dari area sumber asli yang valid (`todo == 0`)
                if todo[q] == 0
                    && todo[(qy - 1) * w + qx] == 0
                    && todo[(qy + 1) * w + qx] == 0
                    && todo[qy * w + qx - 1] == 0
                    && todo[qy * w + qx + 1] == 0
                {
                    let mut sad = 0.0f32;
                    let mut taps = 0.0f32;
                    for &(ox, oy) in &tap_offsets {
                        let tx = px + ox;
                        let ty = py + oy;
                        let sx = qx as isize + ox;
                        let sy = qy as isize + oy;
                        if tx >= 0
                            && ty >= 0
                            && tx < w as isize
                            && ty < h as isize
                            && sx >= 0
                            && sy >= 0
                            && sx < w as isize
                            && sy < h as isize
                        {
                            let tp = (ty as usize) * w + (tx as usize);
                            let sp = (sy as usize) * w + (sx as usize);
                            if todo[sp] != 0 {
                                continue;
                            }
                            let w_tap = if todo[tp] == 0 { 1.5 } else { 0.75 };
                            let kt = tp * 4;
                            let ks = sp * 4;
                            let diff = (rgba[kt] as f32 - rgba[ks] as f32).abs()
                                + (rgba[kt + 1] as f32 - rgba[ks + 1] as f32).abs()
                                + (rgba[kt + 2] as f32 - rgba[ks + 2] as f32).abs();
                            sad += diff * w_tap;
                            taps += w_tap;
                        }
                    }

                    if taps >= 3.0 {
                        let dist_len = ((dx * dx + dy * dy) as f32).sqrt();
                        // Penalti jarak lokal + penalti deviasi terhadap garis arah bila aktif
                        let dir_penalty = if let Some((ux, uy)) = dir_vec {
                            // Cross-product |(dx, dy) x (ux, uy)| mengukur jarak tegak lurus dari garis arah
                            let cross = ((dx as f32) * uy - (dy as f32) * ux).abs();
                            (cross / (dist_len + 1.0)) * 22.0
                        } else {
                            0.0
                        };
                        let cost = (sad / taps) + dist_len * 0.14 + dir_penalty;
                        if cost < best_cost {
                            best_cost = cost;
                            best_q = Some(q);
                        }
                    }
                }
                dx += step as isize;
            }
            dy += step as isize;
        }

        let kp = p * 4;
        if let Some(q) = best_q {
            // Campur tekstur patch lokal dengan struktur guide agar halus pada kabut/gradasi
            // sekaligus tajam pada garis/screentone
            let kq = q * 4;
            let tex_weight = if best_cost < 36.0 { 0.72 } else { 0.35 };
            for c in 0..3 {
                let v = (rgba[kq + c] as f32) * tex_weight
                    + (rgba[kp + c] as f32) * (1.0 - tex_weight);
                next_rgb[idx * 3 + c] = f32_to_u8_clamped(v);
            }
        } else {
            next_rgb[idx * 3] = rgba[kp];
            next_rgb[idx * 3 + 1] = rgba[kp + 1];
            next_rgb[idx * 3 + 2] = rgba[kp + 2];
        }
    }

    for (idx, &p) in order.iter().enumerate() {
        let kp = p * 4;
        rgba[kp] = next_rgb[idx * 3];
        rgba[kp + 1] = next_rgb[idx * 3 + 1];
        rgba[kp + 2] = next_rgb[idx * 3 + 2];
    }

    Ok(())
}

/// Eksekusi **Smart Repair Advanced** (`Smart+`):
/// - Multi-skala (*coarse-to-fine*, hingga 3 level piramida)
/// - Radius pencarian lokal (`search_radius`)
/// - *Directional Inpaint* (`direction_angle_deg`)
/// - Proteksi bingkai opsional (`protect_frame`) dan *feather* tepi halus (`2..4` px) yang bebas bayangan tinta.
pub fn smart_repair_advanced(
    roi_rgba: &mut [u8],
    mask_rgba: &[u8],
    roi_w: u32,
    roi_h: u32,
    opts: &AdvancedRepairOptions,
    cancel: Option<&AtomicBool>,
) -> Result<usize, EngineError> {
    check_cancel(cancel)?;
    let n = validate_rgba_buffer(roi_rgba.len(), roi_w, roi_h, Some(MAX_REPAIR_ROI_PIXELS))?;
    if mask_rgba.len() != roi_rgba.len() {
        return Err(EngineError::BufferLengthMismatch);
    }

    let w = roi_w as usize;
    let h = roi_h as usize;

    // Jika target_mode bukan All (mis. OutlineWhite / Dark / Light), kita manfaatkan ekstraksi
    // piksel target yang sudah teruji di `repair` pada salinan awal, atau gunakan mask langsung saat All.
    let mut todo = vec![0u8; n];
    if opts.target_mode == RepairTargetMode::All {
        for i in 0..n {
            if mask_rgba[i * 4 + 3] > 60 {
                todo[i] = 1;
            }
        }
        if opts.spread > 0 {
            todo = dilate_mask(&todo, roi_w, roi_h, opts.spread.min(6))?;
        }
    } else {
        let mut probe = roi_rgba.to_vec();
        let base_opts = RepairOptions {
            mode: opts.target_mode,
            method: crate::repair::RepairMethod::Gradient,
            threshold: opts.threshold,
            spread: opts.spread,
            seal: opts.seal,
            reference_canvas_width: opts.reference_canvas_width,
            max_roi_pixels: MAX_REPAIR_ROI_PIXELS,
        };
        let changed = crate::repair::repair_roi_rgba_in_place_cancellable(
            &mut probe,
            mask_rgba,
            roi_w,
            roi_h,
            &base_opts,
            cancel,
        )?;
        if changed == 0 {
            return Ok(0);
        }
        for i in 0..n {
            let k = i * 4;
            if probe[k] != roi_rgba[k]
                || probe[k + 1] != roi_rgba[k + 1]
                || probe[k + 2] != roi_rgba[k + 2]
            {
                todo[i] = 1;
            } else if mask_rgba[k + 3] > 60 {
                // Tangkap piksel target yang kebetulan bernilai sama dengan hasil interpolasi
                todo[i] = 0;
            }
        }
    }

    if opts.protect_frame {
        let frame = detect_frame_pixels(roi_rgba, Some(&todo), w, h);
        for i in 0..n {
            if frame[i] != 0 {
                todo[i] = 0;
            }
        }
    }

    let active_count = todo.iter().filter(|&&v| v != 0).count();
    if active_count == 0 || active_count == n {
        return Ok(0);
    }

    let dir_vec = opts.direction_angle_deg.filter(|a| a.is_finite()).map(|deg| {
        let rad = deg.to_radians();
        (rad.cos(), rad.sin())
    });
    let search_rad = (opts.search_radius.clamp(12, 160)) as usize;

    // Salin ke buffer kerja agar bila CancelToken aktif di tengah jalan, `roi_rgba` tetap utuh!
    let mut work = roi_rgba.to_vec();

    // Bangun piramida multi-skala (hingga 3 level: 1/4 -> 1/2 -> 1/1)
    let min_dim = w.min(h);
    if min_dim >= 48 {
        let (mut l1_rgba, l1_todo, l1_w, l1_h) = downsample_2x(&work, &todo, w, h);
        if l1_w.min(l1_h) >= 24 {
            let (mut l2_rgba, l2_todo, l2_w, l2_h) = downsample_2x(&l1_rgba, &l1_todo, l1_w, l1_h);
            solve_single_scale_directional(
                &mut l2_rgba,
                &l2_todo,
                l2_w,
                l2_h,
                (search_rad / 4).max(6),
                dir_vec,
                true,
                cancel,
            )?;
            upsample_into_todo(&l2_rgba, l2_w, l2_h, &mut l1_rgba, &l1_todo, l1_w, l1_h);
            solve_single_scale_directional(
                &mut l1_rgba,
                &l1_todo,
                l1_w,
                l1_h,
                (search_rad / 2).max(8),
                dir_vec,
                false,
                cancel,
            )?;
        } else {
            solve_single_scale_directional(
                &mut l1_rgba,
                &l1_todo,
                l1_w,
                l1_h,
                (search_rad / 2).max(8),
                dir_vec,
                true,
                cancel,
            )?;
        }
        upsample_into_todo(&l1_rgba, l1_w, l1_h, &mut work, &todo, w, h);
        solve_single_scale_directional(&mut work, &todo, w, h, search_rad, dir_vec, false, cancel)?;
    } else if min_dim >= 20 {
        let (mut l1_rgba, l1_todo, l1_w, l1_h) = downsample_2x(&work, &todo, w, h);
        solve_single_scale_directional(
            &mut l1_rgba,
            &l1_todo,
            l1_w,
            l1_h,
            (search_rad / 2).max(6),
            dir_vec,
            true,
            cancel,
        )?;
        upsample_into_todo(&l1_rgba, l1_w, l1_h, &mut work, &todo, w, h);
        solve_single_scale_directional(&mut work, &todo, w, h, search_rad, dir_vec, false, cancel)?;
    } else {
        solve_single_scale_directional(&mut work, &todo, w, h, search_rad, dir_vec, true, cancel)?;
    }

    // Blending tepi halus (feather 2..4 px) yang sadar-kontras (content-aware):
    // melembutkan batas pada kabut/aura tanpa memunculkan kembali bayangan tinta ber-kontras tinggi.
    let feather = opts.feather_px.min(6) as usize;
    if feather > 0 && opts.target_mode == RepairTargetMode::All {
        let mut ring_dist = vec![usize::MAX; n];
        let mut q = std::collections::VecDeque::new();
        for p in 0..n {
            if todo[p] == 0 {
                ring_dist[p] = 0;
                q.push_back(p);
            }
        }
        while let Some(p) = q.pop_front() {
            let nd = ring_dist[p] + 1;
            if nd > feather {
                continue;
            }
            let x = p % w;
            let y = p / w;
            for nb in [
                if x > 0 { Some(p - 1) } else { None },
                if x + 1 < w { Some(p + 1) } else { None },
                if y > 0 { Some(p - w) } else { None },
                if y + 1 < h { Some(p + w) } else { None },
            ]
            .into_iter()
            .flatten()
            {
                if ring_dist[nb] == usize::MAX {
                    ring_dist[nb] = nd;
                    q.push_back(nb);
                }
            }
        }

        for p in 0..n {
            if todo[p] == 0 || ring_dist[p] > feather {
                continue;
            }
            let k = p * 4;
            let max_c_diff = work[k]
                .abs_diff(roi_rgba[k])
                .max(work[k + 1].abs_diff(roi_rgba[k + 1]))
                .max(work[k + 2].abs_diff(roi_rgba[k + 2])) as f32;
            // Hanya blend dengan tepi asli jika piksel tepi adalah kabut/latar serupa (bukan tinta keras!)
            if max_c_diff < 34.0 {
                let t_inpaint = ((ring_dist[p] as f32) / ((feather + 1) as f32)).clamp(0.25, 1.0);
                let sim = (1.0 - max_c_diff / 34.0).clamp(0.0, 1.0);
                let w_orig = (1.0 - t_inpaint) * sim;
                for c in 0..3 {
                    let blended =
                        (work[k + c] as f32) * (1.0 - w_orig) + (roi_rgba[k + c] as f32) * w_orig;
                    work[k + c] = f32_to_u8_clamped(blended);
                }
            }
        }
    }

    check_cancel(cancel)?;
    // Tulis balik eksklusif ke piksel `todo == 1` (dijamin 0 perubahan di luar mask!)
    for p in 0..n {
        if todo[p] != 0 {
            let k = p * 4;
            roi_rgba[k] = work[k];
            roi_rgba[k + 1] = work[k + 1];
            roi_rgba[k + 2] = work[k + 2];
        }
    }
    Ok(active_count)
}

// ---------------------------------------------------------------------------------------------
// Unit Tests Fase A
// ---------------------------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::Ordering;

    fn make_synthetic_gradient_panel(w: usize, h: usize) -> (Vec<u8>, Vec<u8>, Vec<usize>) {
        // Latar panel kaca biru-tua bergradasi 2D + border sian neon 2 px + teks putih di tengah
        let mut rgba = vec![0u8; w * h * 4];
        for y in 0..h {
            for x in 0..w {
                let k = (y * w + x) * 4;
                let gx = (x as f32) / (w as f32);
                let gy = (y as f32) / (h as f32);
                rgba[k] = f32_to_u8_clamped(18.0 + 30.0 * gx + 15.0 * gy);
                rgba[k + 1] = f32_to_u8_clamped(42.0 + 55.0 * gx + 25.0 * gy);
                rgba[k + 2] = f32_to_u8_clamped(96.0 + 70.0 * gx + 30.0 * gy);
                rgba[k + 3] = 255;
            }
        }

        // Gambar bingkai neon sian 2 px di sekeliling kotak (6..w-6, 6..h-6)
        let mut border_pixels = Vec::new();
        for y in 6..(h - 6) {
            for x in 6..(w - 6) {
                let on_h = (y == 6 || y == 7 || y == h - 8 || y == h - 7) && x >= 6 && x < w - 6;
                let on_v = (x == 6 || x == 7 || x == w - 8 || x == w - 7) && y >= 6 && y < h - 6;
                if on_h || on_v {
                    let p = y * w + x;
                    let k = p * 4;
                    rgba[k] = 0;
                    rgba[k + 1] = 245;
                    rgba[k + 2] = 255;
                    border_pixels.push(p);
                }
            }
        }

        // Gambar blok "huruf" putih kecil terputus-putus di tengah panel
        for y in 24..36 {
            for x in [22usize, 23, 28, 29, 35, 36, 42, 43, 48, 49] {
                if x < w && y < h {
                    let k = (y * w + x) * 4;
                    rgba[k] = 250;
                    rgba[k + 1] = 252;
                    rgba[k + 2] = 255;
                }
            }
        }

        // Mask kotak besar yang sengaja ikut menyapu sebagian bingkai atas/kiri & area teks!
        let mut mask = vec![0u8; w * h * 4];
        for y in 5..(h - 10) {
            for x in 5..(w - 10) {
                // Sisakan tepi kaca valid di kanan/bawah & di luar bingkai sebagai jangkar
                if (16..54).contains(&x) && (16..44).contains(&y)
                    || ((y == 6 || y == 7) && (12..56).contains(&x))
                {
                    let k = (y * w + x) * 4;
                    mask[k] = 255;
                    mask[k + 1] = 52;
                    mask[k + 2] = 94;
                    mask[k + 3] = 200;
                }
            }
        }

        (rgba, mask, border_pixels)
    }

    #[test]
    fn clean_gradient_panel_protects_border_and_reconstructs_smooth_2d_gradient() {
        let (w, h) = (72usize, 60usize);
        let (orig, mask, border_pixels) = make_synthetic_gradient_panel(w, h);
        let mut img = orig.clone();

        let repaired = clean_gradient_panel(
            &mut img,
            &mask,
            w as u32,
            h as u32,
            true,
            Some(120),
            None,
        )
        .expect("clean_gradient_panel succeeds");
        assert!(repaired > 100);

        // 1) Seluruh piksel border neon yang ikut tersapu mask wajib terlindungi utuh!
        let overlapped_borders: Vec<usize> = border_pixels
            .iter()
            .copied()
            .filter(|&p| mask[p * 4 + 3] > 60)
            .collect();
        assert!(!overlapped_borders.is_empty());
        let preserved = overlapped_borders
            .iter()
            .filter(|&&p| {
                img[p * 4] == orig[p * 4]
                    && img[p * 4 + 1] == orig[p * 4 + 1]
                    && img[p * 4 + 2] == orig[p * 4 + 2]
            })
            .count();
        assert!(
            preserved * 100 / overlapped_borders.len() >= 90,
            "Minimal 90% piksel border harus terlindungi, aktual {preserved}/{}",
            overlapped_borders.len()
        );

        // 2) Teks putih di tengah (x=28, y=30) terhapus menjadi gradasi kaca halus (MAE rendah terhadap ground-truth)
        let mut total_err = 0.0f32;
        let mut samples = 0usize;
        for y in 22..38 {
            for x in 20..50 {
                let k = (y * w + x) * 4;
                let gx = (x as f32) / (w as f32);
                let gy = (y as f32) / (h as f32);
                let gt_r = 18.0 + 30.0 * gx + 15.0 * gy;
                let gt_g = 42.0 + 55.0 * gx + 25.0 * gy;
                let gt_b = 96.0 + 70.0 * gx + 30.0 * gy;
                total_err += (img[k] as f32 - gt_r).abs()
                    + (img[k + 1] as f32 - gt_g).abs()
                    + (img[k + 2] as f32 - gt_b).abs();
                samples += 3;
            }
        }
        let mae = total_err / (samples as f32);
        assert!(mae < 3.5, "Gradasi panel 2D harus sangat halus (MAE={mae:.2} < 3.5)");

        // 3) 0 perubahan di luar mask
        for p in 0..(w * h) {
            if mask[p * 4 + 3] <= 60 {
                assert_eq!(&img[p * 4..p * 4 + 4], &orig[p * 4..p * 4 + 4]);
            }
        }
    }

    #[test]
    fn extract_color_key_mask_selects_skill_color_and_spares_contrasting_aura() {
        let (w, h) = (48usize, 48usize);
        let mut rgba = vec![0u8; w * h * 4];
        // Latar aura biru-ungu gelap + efek api merah, sedangkan huruf nama skill berwarna emas (#FFD54B)
        for y in 0..h {
            for x in 0..w {
                let k = (y * w + x) * 4;
                if x < 16 {
                    // Api merah-oranye tua
                    rgba[k] = 210;
                    rgba[k + 1] = 35;
                    rgba[k + 2] = 30;
                } else {
                    // Aura biru-ungu
                    rgba[k] = 35;
                    rgba[k + 1] = 45;
                    rgba[k + 2] = 155;
                }
                rgba[k + 3] = 255;
            }
        }
        // Gambar huruf emas di (20..28, 18..30)
        for y in 18..30 {
            for x in 20..28 {
                let k = (y * w + x) * 4;
                rgba[k] = 255;
                rgba[k + 1] = 213;
                rgba[k + 2] = 75;
            }
        }

        let mut out_mask = vec![0u8; w * h * 4];
        let count = extract_color_key_mask(
            &rgba,
            None,
            w as u32,
            h as u32,
            [255, 213, 75],
            0.18,
            1,
            true,
            false,
            &mut out_mask,
            None,
        )
        .expect("color key mask succeeds");

        assert!(count >= 8 * 12, "Seluruh piksel emas harus terpilih");
        // Pastikan piksel emas terpilih
        assert!(out_mask[(24 * w + 24) * 4 + 3] > 200);
        // Pastikan piksel api merah (x=6, y=24) dan aura biru (x=40, y=24) sama sekali TIDAK terpilih!
        assert_eq!(out_mask[(24 * w + 6) * 4 + 3], 0);
        assert_eq!(out_mask[(24 * w + 40) * 4 + 3], 0);
    }

    #[test]
    fn adaptive_auto_ink_morphology_edge_rois_and_cancel_token_safety() {
        let (w, h) = (64usize, 48usize);
        let (rgba, _, _) = make_synthetic_gradient_panel(w, h);
        let mut auto_mask = vec![0u8; w * h * 4];

        let ink_cnt = extract_auto_ink_adaptive(
            &rgba,
            None,
            w as u32,
            h as u32,
            10,
            34.0,
            true,
            &mut auto_mask,
            None,
        )
        .expect("adaptive auto ink succeeds");
        assert!(ink_cnt > 30, "Teks di atas gradasi harus terangkat");
        // Piksel huruf putih terangkat, sedangkan border sian terlindungi
        assert!(auto_mask[(30 * w + 28) * 4 + 3] > 60);
        assert_eq!(auto_mask[(6 * w + 30) * 4 + 3], 0);

        // Morfologi +2 lalu -1
        let dilated = morph_mask_rgba_in_place(&mut auto_mask, w as u32, h as u32, 2).unwrap();
        assert!(dilated > ink_cnt);
        let eroded = morph_mask_rgba_in_place(&mut auto_mask, w as u32, h as u32, -1).unwrap();
        assert!(eroded < dilated && eroded > 0);

        // Smart Repair Advanced (dengan & tanpa direction_angle_deg)
        let mut img_dir = rgba.clone();
        let opts_dir = AdvancedRepairOptions {
            search_radius: 28,
            direction_angle_deg: Some(35.0),
            feather_px: 3,
            protect_frame: true,
            ..Default::default()
        };
        let rep_cnt = smart_repair_advanced(
            &mut img_dir,
            &auto_mask,
            w as u32,
            h as u32,
            &opts_dir,
            None,
        )
        .expect("directional smart repair succeeds");
        assert!(rep_cnt > 0);

        // ROI super kecil / tepi gambar (1x1 dan 3x3) tidak boleh panic!
        let mut tiny_img = vec![100u8; 3 * 3 * 4];
        let mut tiny_mask = vec![0u8; 3 * 3 * 4];
        tiny_mask[4 * 4 + 3] = 255; // 1 piksel tengah pada 3x3
        let tiny_rep = smart_repair_advanced(
            &mut tiny_img,
            &tiny_mask,
            3,
            3,
            &AdvancedRepairOptions::default(),
            None,
        )
        .expect("tiny 3x3 ROI safe");
        assert_eq!(tiny_rep, 1);

        let mut px1 = [10u8, 20, 30, 255];
        let m1 = [255u8, 0, 0, 255];
        assert_eq!(
            clean_gradient_panel(&mut px1, &m1, 1, 1, true, Some(20), None).unwrap(),
            0
        );

        // CancelToken aktif -> wajib segera mengembalikan Err(EngineError::Cancelled) tanpa memutasi buffer
        let cancel = AtomicBool::new(true);
        assert_eq!(cancel.load(Ordering::Relaxed), true);
        let before = rgba.clone();
        let mut attempt = before.clone();
        let err = smart_repair_advanced(
            &mut attempt,
            &auto_mask,
            w as u32,
            h as u32,
            &opts_dir,
            Some(&cancel),
        );
        assert_eq!(err, Err(EngineError::Cancelled));
        assert_eq!(attempt, before);
    }

    #[test]
    fn test_extract_outlined_text_mask_preserves_border_and_red_beam() {
        let w = 140usize;
        let h = 100usize;
        let mut rgba = vec![0u8; w * h * 4];

        // 1. Latar kaca biru transparan bergradasi
        for y in 0..h {
            for x in 0..w {
                let k = (y * w + x) * 4;
                rgba[k] = (28 + x / 6) as u8;
                rgba[k + 1] = (72 + y / 3) as u8;
                rgba[k + 2] = (155 + y / 4).min(240) as u8;
                rgba[k + 3] = 255;
            }
        }

        // 2. Sinar merah diagonal pekat (harus tetap bersih di luar huruf)
        for y in 6..h - 6 {
            let cx = 12 + (y * 3) / 4;
            for dx in -2isize..=2 {
                let x = (cx as isize + dx).clamp(0, (w - 1) as isize) as usize;
                let k = (y * w + x) * 4;
                rgba[k] = 245;
                rgba[k + 1] = 40;
                rgba[k + 2] = 50;
            }
        }

        // 3. Bingkai/border panel hitam tipis 2 px di sekeliling panel (y=4..5, y=94..95, x=4..5, x=134..135)
        for x in 4..w - 4 {
            for &y in &[4usize, 5, h - 6, h - 5] {
                let k = (y * w + x) * 4;
                rgba[k] = 12;
                rgba[k + 1] = 14;
                rgba[k + 2] = 20;
            }
        }
        for y in 4..h - 4 {
            for &x in &[4usize, 5, w - 6, w - 5] {
                let k = (y * w + x) * 4;
                rgba[k] = 12;
                rgba[k + 1] = 14;
                rgba[k + 2] = 20;
            }
        }

        // 4. Gambar huruf putih 'T' ber-outline hitam tebal di sisi kanan (x=72..112, y=28..72)
        let mut text_white = vec![false; w * h];
        for y in 32..39 {
            for x in 76..108 {
                text_white[y * w + x] = true;
            }
        }
        for y in 39..68 {
            for x in 89..95 {
                text_white[y * w + x] = true;
            }
        }
        // Outline hitam 2 px mengelilingi huruf putih
        for y in 28..72 {
            for x in 72..112 {
                if text_white[y * w + x] {
                    continue;
                }
                let mut adj = false;
                for yy in y.saturating_sub(2)..=(y + 2).min(h - 1) {
                    for xx in x.saturating_sub(2)..=(x + 2).min(w - 1) {
                        if text_white[yy * w + xx] {
                            adj = true;
                        }
                    }
                }
                if adj {
                    let k = (y * w + x) * 4;
                    rgba[k] = 15;
                    rgba[k + 1] = 16;
                    rgba[k + 2] = 22;
                }
            }
        }
        for y in 0..h {
            for x in 0..w {
                if text_white[y * w + x] {
                    let k = (y * w + x) * 4;
                    rgba[k] = 250;
                    rgba[k + 1] = 250;
                    rgba[k + 2] = 252;
                }
            }
        }

        let mut out_mask = vec![0u8; w * h * 4];
        let count = extract_outlined_text_mask(
            &rgba,
            None,
            w as u32,
            h as u32,
            185,
            85,
            1,
            true,
            &mut out_mask,
            None,
        )
        .expect("extract_outlined_text_mask succeeds");
        assert!(count > 300, "huruf + outline harus ter-masker, got {count}");

        // Pastikan inti huruf putih & outline hitamnya ter-masker
        assert!(out_mask[(35 * w + 92) * 4 + 3] > 60, "inti huruf putih harus terpilih");
        assert!(out_mask[(30 * w + 92) * 4 + 3] > 60, "outline hitam di atas huruf harus terpilih");

        // Pastikan garis border hitam panel tetap aman (tidak ter-masker)
        assert_eq!(out_mask[(4 * w + 70) * 4 + 3], 0, "border panel atas harus terlindungi");
        assert_eq!(out_mask[(50 * w + 4) * 4 + 3], 0, "border panel kiri harus terlindungi");

        // Pastikan sinar merah diagonal di luar huruf tetap bersih
        assert_eq!(out_mask[(30 * w + 34) * 4 + 3], 0, "sinar merah diagonal tidak boleh terpilih");
    }
}
